package dev.opencoach.core.feedback

import dev.opencoach.core.feedback.port.FeedbackRepository
import dev.opencoach.core.feedback.port.IssueResult
import dev.opencoach.core.feedback.port.IssueTracker
import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.TransactionRunner
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Feedback as a GitHub issue (ADR 0032). The order of [send] (section 7): fields are checked (nothing is called on a bad one), then ONE
 * transaction takes the user's lock, counts the local day and inserts the row; then the issue is created with no transaction open; a
 * `Created` sets the number on the row, anything else deletes the row. The text is never stored and never logged. One clock read per send.
 */
class FeedbackService(
    private val repository: FeedbackRepository,
    private val tracker: IssueTracker,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val settings: FeedbackSettings,
) {
    val available: Boolean get() = settings.available
    val screenshots: Boolean get() = settings.screenshots
    val dailyLimit: Int get() = settings.dailyLimit

    /** @throws FeedbackException see [FeedbackError]; the screenshot supplier's own exception (PHOTO_INVALID) passes through. */
    fun send(userId: UserId, context: FeedbackContext, request: FeedbackRequest) {
        if (!settings.available) throw FeedbackException(FeedbackError.FEEDBACK_UNAVAILABLE)
        val text = clean(request.text) ?: throw FeedbackException(FeedbackError.INVALID_PARAMETER)
        val page = request.page
        val version = request.appVersion
        if ((page != null && !PAGE.matches(page)) || (version != null && !VERSION.matches(version))) throw FeedbackException(FeedbackError.INVALID_PARAMETER)
        if (request.screenshot != null && !settings.screenshots) throw FeedbackException(FeedbackError.INVALID_PARAMETER)
        val screenshot = request.screenshot?.invoke()

        val now = clock.instant()
        val zoned = now.atZone(context.zone)
        val dayStart = zoned.toLocalDate().atStartOfDay(context.zone).toInstant()
        val id = UUID.randomUUID()
        transactions.run {
            if (repository.lockAndCountSince(userId, dayStart) >= settings.dailyLimit) throw FeedbackException(FeedbackError.FEEDBACK_DAILY_LIMIT)
            repository.insert(userId, id, now, screenshot)
        }

        val link = screenshot?.let { "${settings.publicUrl?.trimEnd('/')}/settings/feedback/screenshot/${userId.value}/$id" }
        val result = try {
            tracker.create(title(text), body(text, page, version, context, zoned, link), listOf(settings.label))
        } catch (_: RuntimeException) {
            IssueResult.Failed(null)
        }
        when (result) {
            is IssueResult.Created -> {
                log.info("Feedback sent as issue #{}", result.number)
                try {
                    repository.setIssueNumber(userId, id, result.number)
                } catch (e: RuntimeException) {
                    // The issue exists: the row stays without a number (it counts for the day and is purged with the rest, ADR 0032 section 7).
                    log.warn("Feedback issue number could not be stored ({})", e.javaClass.simpleName)
                }
            }
            is IssueResult.Failed -> {
                repository.delete(userId, id)
                throw FeedbackException(FeedbackError.FEEDBACK_FAILED)
            }
        }
    }

    /** ADR 0032 section 6 / ADR 0019 U20: the stored screenshot of ONE row of [userId], or null. Reads nothing else. */
    fun screenshot(userId: UserId, id: UUID): FeedbackScreenshot? = repository.screenshot(userId, id)

    /** ADR 0032 section 7: deletes the user's rows older than [RETENTION]; the number of rows. */
    fun purge(userId: UserId): Int = repository.deleteOlderThan(userId, clock.instant().minus(RETENTION))

    private fun title(text: String): String {
        val line = text.lineSequence().first { it.isNotBlank() }.trim()
        if (line.codePointCount(0, line.length) <= TITLE_MAX) return "Feedback: ${neutralize(line)}"
        val cut = line.offsetByCodePoints(0, TITLE_MAX) // whole code points: never half of a surrogate pair
        return "Feedback: ${neutralize(line.substring(0, cut))}…"
    }

    /** A zero-width space after an `@` or `#` that sits directly before a letter or digit: the title mentions and references nothing (ADR 0032 section 11.1). */
    private fun neutralize(line: String): String = buildString {
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            append(Character.toChars(cp))
            i += Character.charCount(cp)
            if ((cp == '@'.code || cp == '#'.code) && i < line.length && Character.isLetterOrDigit(line.codePointAt(i))) append('​')
        }
    }

    private fun body(text: String, page: String?, version: String?, context: FeedbackContext, sent: ZonedDateTime, link: String?): String {
        val fence = "`".repeat(maxOf(3, longestBacktickRun(text) + 1))
        val client = if (version == null) context.client else "${context.client} $version"
        return buildString {
            append(fence).append("text\n").append(text).append('\n').append(fence).append("\n\n")
            append("| | |\n|---|---|\n")
            append("| From | ").append(codeSpan(context.username)).append(" |\n")
            append("| Client | ").append(codeSpan(client)).append(" |\n")
            append("| Page | ").append(page?.let(::codeSpan) ?: "—").append(" |\n")
            append("| Sent | ").append(SENT.format(sent)).append(' ').append(context.zone.id).append(" |\n")
            append("| Server | ").append(context.serverVersion).append(" |\n")
            append("| Screenshot | ")
                .append(link?.let { "[open in OpenCoach]($it) (admin login; deleted after 30 days)" } ?: "none")
                .append(" |\n\n")
            append("<sub>Sent with the OpenCoach feedback form. Nothing else is attached automatically.</sub>")
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(FeedbackService::class.java)
        val PAGE = Regex("^[a-z0-9/_-]{1,40}$")
        val VERSION = Regex("^[A-Za-z0-9._+() -]{1,40}$")
        val SENT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val RETENTION: Duration = Duration.ofDays(30)
        const val TEXT_MAX = 2000
        const val TITLE_MAX = 72

        /** `\r\n` to `\n`, control characters other than `\n` and `\t` removed, trimmed; null when blank or over [TEXT_MAX] UTF-16 code units. */
        fun clean(raw: String?): String? {
            val text = raw?.replace("\r\n", "\n")?.filter { it == '\n' || it == '\t' || !it.isISOControl() }?.trim() ?: return null
            return text.takeIf { it.isNotEmpty() && it.length <= TEXT_MAX }
        }

        fun longestBacktickRun(text: String): Int {
            var longest = 0
            var run = 0
            for (c in text) {
                run = if (c == '`') run + 1 else 0
                if (run > longest) longest = run
            }
            return longest
        }

        /** A code span whose delimiter is longer than any backtick run inside; padded with a space when the content touches a backtick. A `|` is escaped (the span sits in a table cell). */
        fun codeSpan(value: String): String {
            val content = value.replace('\n', ' ').replace('\r', ' ').replace("|", "\\|")
            val delimiter = "`".repeat(longestBacktickRun(content) + 1)
            val pad = if (content.startsWith('`') || content.endsWith('`')) " " else ""
            return "$delimiter$pad$content$pad$delimiter"
        }
    }
}
