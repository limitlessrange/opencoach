package dev.opencoach.core.feedback

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.feedback.port.FeedbackRepository
import dev.opencoach.core.feedback.port.IssueResult
import dev.opencoach.core.feedback.port.IssueTracker
import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.TransactionRunner
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** ADR 0032 sections 2, 4, 5, 6 and 7 with in-memory fakes: what is sent, the limit, the order of the writes and the issue's text. */
class FeedbackServiceTest {

    private class Row(val userId: UserId, val id: UUID, val createdAt: Instant, var issueNumber: Int?, val screenshot: FeedbackScreenshot?)

    private class FakeRepository : FeedbackRepository {
        val rows = mutableListOf<Row>()
        override fun lockAndCountSince(userId: UserId, since: Instant) = rows.count { it.userId == userId && !it.createdAt.isBefore(since) }
        override fun insert(userId: UserId, id: UUID, createdAt: Instant, screenshot: FeedbackScreenshot?) {
            rows += Row(userId, id, createdAt, null, screenshot)
        }
        override fun setIssueNumber(userId: UserId, id: UUID, number: Int) {
            rows.single { it.userId == userId && it.id == id }.issueNumber = number
        }
        override fun delete(userId: UserId, id: UUID) {
            rows.removeAll { it.userId == userId && it.id == id }
        }
        override fun screenshot(userId: UserId, id: UUID) = rows.firstOrNull { it.userId == userId && it.id == id }?.screenshot
        override fun deleteOlderThan(userId: UserId, cutoff: Instant) = rows.count { it.userId == userId && it.createdAt.isBefore(cutoff) }.also {
            rows.removeAll { r -> r.userId == userId && r.createdAt.isBefore(cutoff) }
        }
    }

    private class Created(val title: String, val body: String, val labels: List<String>)

    private class FakeTracker(var result: () -> IssueResult = { IssueResult.Created(7) }) : IssueTracker {
        val calls = mutableListOf<Created>()
        override fun create(title: String, body: String, labels: List<String>): IssueResult {
            calls += Created(title, body, labels)
            return result()
        }
    }

    private class MutableClock(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = now
    }

    private val direct = object : TransactionRunner {
        override fun <T> run(block: () -> T): T = block()
    }

    private val amsterdam = ZoneId.of("Europe/Amsterdam")
    private val context = FeedbackContext("alice", "app", amsterdam, "0.1.0 3f2a9c1")
    private val repository = FakeRepository()
    private val tracker = FakeTracker()
    private val clock = MutableClock(Instant.parse("2026-12-04T13:03:00Z"))

    private fun service(settings: FeedbackSettings = FeedbackSettings(available = true, publicUrl = "https://garmin.example.org")) =
        FeedbackService(repository, tracker, direct, clock, settings)

    private fun send(
        text: String? = "The week page is slow",
        page: String? = "today/herstel",
        version: String? = "0.1.0 (1)",
        screenshot: (() -> FeedbackScreenshot)? = null,
        service: FeedbackService = service(),
        user: UserId = TEST_USER,
    ) = service.send(user, context, FeedbackRequest(text, page, version, screenshot))

    private fun refused(block: () -> Unit): FeedbackError {
        val e = assertThatThrownBy(block).isInstanceOf(FeedbackException::class.java).actual() as FeedbackException
        return e.error
    }

    @Test
    fun `creates one issue with the typed text, username, client, version, page, local time and server version and nothing else`() {
        send()

        val issue = tracker.calls.single()
        assertThat(issue.title).isEqualTo("Feedback: The week page is slow")
        assertThat(issue.labels).containsExactly("feedback")
        assertThat(issue.body).isEqualTo(
            """
            ```text
            The week page is slow
            ```

            | | |
            |---|---|
            | From | `alice` |
            | Client | `app 0.1.0 (1)` |
            | Page | `today/herstel` |
            | Sent | 2026-12-04 14:03 Europe/Amsterdam |
            | Server | 0.1.0 3f2a9c1 |
            | Screenshot | none |

            <sub>Sent with the OpenCoach feedback form. Nothing else is attached automatically.</sub>
            """.trimIndent(),
        )
        assertThat(repository.rows.single().issueNumber).isEqualTo(7)
        assertThat(repository.rows.single().screenshot).isNull()
    }

    @Test
    fun `a missing page and version show a dash and the bare client`() {
        send(page = null, version = null)

        assertThat(tracker.calls.single().body).contains("| Client | `app` |", "| Page | — |")
    }

    @Test
    fun `a client that looks like a link is a code span, so it never renders as a link`() {
        val evil = FeedbackContext("alice", "www.evil-login.example", amsterdam, "0.1.0 3f2a9c1")
        service().send(TEST_USER, evil, FeedbackRequest("hi", null, "1.0", null))

        assertThat(tracker.calls.single().body).contains("| Client | `www.evil-login.example 1.0` |")
    }

    @Test
    fun `an at or hash before a letter or digit in the title gets a zero-width space after it`() {
        send(text = "@bob see #12 and a@b # x @ y")

        assertThat(tracker.calls.single().title).isEqualTo("Feedback: @​bob see #​12 and a@​b # x @ y")
    }

    @Test
    fun `an emoji spanning code units 72 and 73 is kept whole or cut whole, never split`() {
        send(text = "a".repeat(71) + "😀" + "z".repeat(10))

        assertThat(tracker.calls.single().title).isEqualTo("Feedback: " + "a".repeat(71) + "😀…")
    }

    @Test
    fun `a blank text, a text over 2000 characters, a bad page or a bad version is INVALID_PARAMETER and calls nothing`() {
        val bad = listOf<() -> Unit>(
            { send(text = "   \n\t ") },
            { send(text = null) },
            { send(text = "x".repeat(2001)) },
            { send(page = "Today") },
            { send(page = "a".repeat(41)) },
            { send(page = "") },
            { send(version = "1.0 <b>") },
            { send(version = "v".repeat(41)) },
        )
        for (attempt in bad) assertThat(refused(attempt)).isEqualTo(FeedbackError.INVALID_PARAMETER)

        assertThat(tracker.calls).isEmpty()
        assertThat(repository.rows).isEmpty()
        send(text = "x".repeat(2000)) // the limit itself is fine
        assertThat(tracker.calls).hasSize(1)
    }

    @Test
    fun `the sixth feedback of a local day is refused and the next local day is allowed`() {
        // 22:30 UTC on Dec 4 is 23:30 in Amsterdam: still Dec 4 locally.
        clock.now = Instant.parse("2026-12-04T22:30:00Z")
        repeat(5) { send() }
        clock.now = Instant.parse("2026-12-04T22:59:00Z")
        assertThat(refused { send() }).isEqualTo(FeedbackError.FEEDBACK_DAILY_LIMIT)
        assertThat(tracker.calls).hasSize(5)
        // Another user's day is their own.
        send(user = OTHER_USER)

        // 23:01 UTC is 00:01 on Dec 5 in Amsterdam: a new local day.
        clock.now = Instant.parse("2026-12-04T23:01:00Z")
        send()
        assertThat(tracker.calls).hasSize(7)
    }

    @Test
    fun `a failed issue deletes its row and does not count`() {
        tracker.result = { IssueResult.Failed(503) }
        repeat(6) { assertThat(refused { send() }).isEqualTo(FeedbackError.FEEDBACK_FAILED) }
        assertThat(repository.rows).isEmpty()

        tracker.result = { IssueResult.Created(9) }
        send() // the sixth try is not a 429: failures never counted
        assertThat(repository.rows.single().issueNumber).isEqualTo(9)
    }

    @Test
    fun `a tracker that throws is a failure too and leaves no row`() {
        tracker.result = { throw IllegalStateException("boom") }

        assertThat(refused { send() }).isEqualTo(FeedbackError.FEEDBACK_FAILED)
        assertThat(repository.rows).isEmpty()
    }

    @Test
    fun `the title is the first non-blank line cut at 72 characters with an ellipsis`() {
        send(text = "\n  \n  First real line  \nsecond line")
        assertThat(tracker.calls.last().title).isEqualTo("Feedback: First real line")

        send(text = "a".repeat(72))
        assertThat(tracker.calls.last().title).isEqualTo("Feedback: " + "a".repeat(72))

        send(text = "b".repeat(100) + "\nnext")
        assertThat(tracker.calls.last().title).isEqualTo("Feedback: " + "b".repeat(72) + "…")
    }

    @Test
    fun `the text sits in a fence longer than its longest backtick run, so an at-mention, a link and html stay literal`() {
        val text = "@octocat see [x](http://evil.example) <img src=x onerror=1>\n````\nclosing ``` tries\n````"

        send(text = text)

        val body = tracker.calls.single().body
        // The longest run in the text is 4, so the fence is 5 and nothing inside can close it.
        assertThat(body).startsWith("`````text\n$text\n`````\n\n| | |")
        assertThat(body.lines().count { it.startsWith("`````") }).isEqualTo(2)

        send(text = "no backticks here")
        assertThat(tracker.calls.last().body).startsWith("```text\nno backticks here\n```\n")
    }

    @Test
    fun `the username sits in a code span that survives a backtick`() {
        val tick = FeedbackContext("a`b``c", "web", amsterdam, "dev")

        service().send(TEST_USER, tick, FeedbackRequest("hello", null, null))

        // Delimiter of 3 backticks: longer than the run of 2 inside.
        assertThat(tracker.calls.single().body).contains("| From | ```a`b``c``` |")
        val edge = FeedbackContext("`x`", "web", amsterdam, "dev")
        service().send(TEST_USER, edge, FeedbackRequest("hello", null, null))
        assertThat(tracker.calls.last().body).contains("| From | `` `x` `` |")
    }

    @Test
    fun `a crlf text becomes lf and control characters are removed`() {
        send(text = "line one\r\nline\u0000 two\u0007\r\n\tindented\rend")

        assertThat(tracker.calls.single().body).startsWith("```text\nline one\nline two\n\tindentedend\n```")
    }

    @Test
    fun `unavailable without a token or with an invalid repo, and nothing is called`() {
        val off = service(FeedbackSettings(available = false, publicUrl = "https://garmin.example.org"))

        assertThat(refused { send(service = off) }).isEqualTo(FeedbackError.FEEDBACK_UNAVAILABLE)
        assertThat(off.available).isFalse()
        assertThat(off.screenshots).isFalse()
        assertThat(tracker.calls).isEmpty()
        assertThat(repository.rows).isEmpty()
    }

    @Test
    fun `screenshot rows carry the link with user id and row id and the 30-day line, without a public url a screenshot is INVALID_PARAMETER`() {
        val jpeg = FeedbackScreenshot(byteArrayOf(1, 2, 3))

        send(screenshot = { jpeg }, service = service(FeedbackSettings(available = true, publicUrl = "https://garmin.example.org/")))

        val row = repository.rows.single()
        assertThat(row.screenshot?.jpeg).containsExactly(1, 2, 3)
        assertThat(tracker.calls.single().body).contains(
            "| Screenshot | [open in OpenCoach](https://garmin.example.org/settings/feedback/screenshot/${TEST_USER.value}/${row.id}) (admin login; deleted after 30 days) |",
        )

        val noUrl = service(FeedbackSettings(available = true, publicUrl = null))
        var supplierCalled = false
        assertThat(refused { send(screenshot = { supplierCalled = true; jpeg }, service = noUrl) }).isEqualTo(FeedbackError.INVALID_PARAMETER)
        assertThat(supplierCalled).isFalse()
        assertThat(tracker.calls).hasSize(1)
        assertThat(noUrl.screenshots).isFalse()
        send(service = noUrl) // text only still works
        assertThat(tracker.calls).hasSize(2)
    }

    @Test
    fun `the screenshot is checked after the fields and before the limit`() {
        // A bad field wins over a bad screenshot; a bad screenshot wins over the limit.
        assertThat(refused { send(text = " ", screenshot = { error("not called") }) }).isEqualTo(FeedbackError.INVALID_PARAMETER)
        repeat(5) { send() }
        assertThatThrownBy { send(screenshot = { throw IllegalArgumentException("photo") }) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThat(refused { send() }).isEqualTo(FeedbackError.FEEDBACK_DAILY_LIMIT)
    }

    @Test
    fun `the screenshot read is by sender id and row id and purge deletes rows older than 30 days`() {
        val jpeg = FeedbackScreenshot(byteArrayOf(9))
        send(screenshot = { jpeg })
        val id = repository.rows.single().id

        assertThat(service().screenshot(TEST_USER, id)?.jpeg).containsExactly(9)
        assertThat(service().screenshot(OTHER_USER, id)).isNull()

        clock.now = Instant.parse("2027-01-03T13:04:00Z") // 30 days and a minute later
        assertThat(service().purge(TEST_USER)).isEqualTo(1)
        assertThat(service().screenshot(TEST_USER, id)).isNull()
    }
}
