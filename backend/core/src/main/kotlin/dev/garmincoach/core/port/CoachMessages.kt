package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import java.time.Instant

enum class ChatRole { USER, COACH }

/** `TOOL_LIMIT`: the turn ended because the model kept calling tools (ADR 0021 R5); clients render their own words and ignore the text. */
enum class ChatKind { TEXT, TOOL_LIMIT }

/** One message of the user's rolling conversation with the coach (ADR 0021 section 5, R20.3). Tool calls are never stored. */
data class CoachMessage(
    val id: Long,
    val role: ChatRole,
    val text: String,
    val kind: ChatKind,
    val proposalIds: List<Long>,
    val createdAt: Instant,
    /** ADR 0025 section 3: the routes of the reply's navigation buttons (already checked), at most 3. */
    val links: List<String> = emptyList(),
    /** ADR 0025 A10.6: [CHECKIN_OPENING] for the check-in opening, null for every other message. */
    val opening: String? = null,
) {
    /** ADR 0029 section 5: a USER message sent with a photo; the photo itself is never stored, only the marker in [text]. */
    val photo: Boolean get() = role == ChatRole.USER && MARKERS.any { text == it || text.startsWith("$it ") }

    companion object {
        const val CHECKIN_OPENING = "CHECKIN"
        private val MARKERS = listOf("[foto]", "[photo]")

        /** The stored text of a user message sent with a photo: `[foto] <text>` (nl) or `[photo] <text>`; just the marker when there is no text. */
        fun photoMarker(language: String, text: String): String = (if (language == "en") "[photo]" else "[foto]").let { if (text.isEmpty()) it else "$it $text" }
    }
}

/** The coach's side of a finished turn. */
data class CoachReplyDraft(val text: String, val kind: ChatKind, val proposalIds: List<Long>, val links: List<String> = emptyList())

/**
 * What a finished chat turn writes (ADR 0021 R29.1, ADR 0025 section 4): in ONE transaction, under the conversation lock
 * first, the proposals the model made (their ids go into the reply), the language when it changed, and the user's message with
 * the reply, its [links] and the [actions] (cards, status OPEN) the model prepared. The profile is NOT written here any more:
 * `update_profile` becomes a PROFILE card the person taps. Returns the reply. Everything or nothing, so a failed turn leaves
 * no trace (R8).
 */
interface ChatTurnStore {
    @Suppress("LongParameterList")
    fun write(
        userId: UserId, userText: String, replyText: String, kind: ChatKind, proposals: List<dev.garmincoach.core.planner.Proposal>,
        actions: List<dev.garmincoach.core.coach.ActionPayload>, links: List<String>, language: String?, now: Instant,
    ): CoachMessage

    /**
     * ADR 0021 R37.4: stores ONLY the coach reply (`TEXT`), and the [language] when given, but only if the user still has no
     * messages; checked and written in one transaction under a per-user lock. Returns the stored message, or null (nothing stored).
     * [onlyIfEmpty] false (ADR 0025 A10.1, the check-in opening): the same lock and write, but also in a conversation that has messages.
     * [checkinSince] non-null (ADR 0025 A10.6 d): the message is marked as a check-in opening, and nothing is stored (null) when the
     * newest message is already a check-in opening created at or after [checkinSince] (the start of today): no second one until the person wrote.
     */
    fun writeOpening(
        userId: UserId, replyText: String, language: String?, now: Instant, onlyIfEmpty: Boolean = true, checkinSince: Instant? = null,
    ): CoachMessage?
}

/** `coach_message` (V17): one rolling conversation per user. Every call names the user (ADR 0019). SQL only in the adapter. */
interface CoachMessageRepository {
    /** At most [limit] messages with an id below [before] (all when null), the newest ones, oldest first. */
    fun page(userId: UserId, before: Long?, limit: Int): List<CoachMessage>

    /** The last [limit] messages, oldest first (the context of the next turn). */
    fun recent(userId: UserId, limit: Int): List<CoachMessage>

    /** The USER messages stored in `[from, to)` (the daily chat limit). */
    fun countUserMessages(userId: UserId, from: Instant, to: Instant): Int

    /** The newest USER message stored in `[from, to)` (ADR 0027 N3: the daily note is stale after it), or null. */
    fun latestUserMessageAt(userId: UserId, from: Instant, to: Instant): Instant?

    /** At most [limit] messages of kind `TEXT` stored in `[from, to)`, the newest ones, oldest first (ADR 0027 N3: today's conversation). */
    fun between(userId: UserId, from: Instant, to: Instant, limit: Int): List<CoachMessage>

    /** The user's message and the coach's reply in ONE transaction (a failed turn stores nothing, R8). Returns the reply. */
    fun appendTurn(userId: UserId, userText: String, reply: CoachReplyDraft, now: Instant): CoachMessage
}
