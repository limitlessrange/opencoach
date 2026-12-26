package dev.opencoach.app.account

import dev.opencoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** ADR 0049 section 1.3: the one-use ticket, for one session, for 60 seconds, and the bounds around the download. */
class ExportTicketsTest {

    private val start = Instant.parse("2026-12-22T10:00:00Z")
    private val clock = MutableClock(start)
    private var counter = 0
    private val tickets = ExportTickets(clock, generate = { "ticket-${++counter}" }, hash = { "hash($it)" })

    private fun issue(user: Long = 1, session: Long = 10): ExportTickets.Issue.Issued =
        tickets.issue(user, session, ExportLanguage.NL) as ExportTickets.Issue.Issued

    private fun started(result: ExportTickets.Start) = result as ExportTickets.Start.Started

    @Test
    fun `a ticket opens one download of the session that asked, and carries the language`() {
        val issued = tickets.issue(1, 10, ExportLanguage.EN) as ExportTickets.Issue.Issued
        assertThat(issued.expiresAt).isEqualTo(start.plusSeconds(60))
        val opened = started(tickets.start(issued.ticket, 1, 10))
        assertThat(opened.language).isEqualTo(ExportLanguage.EN)
        opened.slot.close()
        assertThat(tickets.start(issued.ticket, 1, 10)).describedAs("used").isEqualTo(ExportTickets.Start.Gone)
    }

    @Test
    fun `a ticket of another session or another person is gone for them and still works for its own session`() {
        val issued = issue(user = 1, session = 10)
        assertThat(tickets.start(issued.ticket, 1, 11)).describedAs("another session of the same person").isEqualTo(ExportTickets.Start.Gone)
        assertThat(tickets.start(issued.ticket, 2, 10)).describedAs("another person").isEqualTo(ExportTickets.Start.Gone)
        started(tickets.start(issued.ticket, 1, 10)).slot.close()
    }

    @Test
    fun `a ticket is valid for 60 seconds, and an unknown one is the same answer`() {
        val issued = issue()
        clock.now = start.plusSeconds(59)
        val inTime = issue(user = 2, session = 20)
        started(tickets.start(inTime.ticket, 2, 20)).slot.close()
        clock.now = start.plusSeconds(60)
        assertThat(tickets.start(issued.ticket, 1, 10)).describedAs("60 seconds have passed").isEqualTo(ExportTickets.Start.Gone)
        assertThat(tickets.start("nonsense", 1, 10)).isEqualTo(ExportTickets.Start.Gone)
    }

    @Test
    fun `only the hash of a ticket is kept`() {
        val issued = issue()
        assertThat(tickets.start("hash(${issued.ticket})", 1, 10)).describedAs("the stored hash is not a key").isEqualTo(ExportTickets.Start.Gone)
        started(tickets.start(issued.ticket, 1, 10)).slot.close()
    }

    @Test
    fun `a person has one download at a time, and a busy answer does not use the ticket up`() {
        val first = issue()
        val second = issue()
        val running = started(tickets.start(first.ticket, 1, 10))
        assertThat(tickets.start(second.ticket, 1, 10)).isEqualTo(ExportTickets.Start.Busy)
        assertThat(tickets.issue(1, 10, ExportLanguage.NL)).describedAs("a new ticket while a download runs").isEqualTo(ExportTickets.Issue.Busy)
        running.slot.close()
        started(tickets.start(second.ticket, 1, 10)).slot.close()
    }

    @Test
    fun `the server has two downloads at once`() {
        val a = started(tickets.start(issue(user = 1, session = 10).ticket, 1, 10))
        val b = started(tickets.start(issue(user = 2, session = 20).ticket, 2, 20))
        val third = tickets.issue(3, 30, ExportLanguage.NL)
        assertThat(third).isEqualTo(ExportTickets.Issue.Busy)
        a.slot.close()
        val issued = issue(user = 3, session = 30)
        started(tickets.start(issued.ticket, 3, 30)).slot.close()
        b.slot.close()
    }

    @Test
    fun `closing a slot twice frees it once`() {
        val a = started(tickets.start(issue(user = 1, session = 10).ticket, 1, 10))
        a.slot.close()
        val b = started(tickets.start(issue(user = 1, session = 10).ticket, 1, 10))
        a.slot.close()
        assertThat(tickets.issue(1, 10, ExportLanguage.NL)).describedAs("b's slot is still taken").isEqualTo(ExportTickets.Issue.Busy)
        b.slot.close()
    }

    @Test
    fun `five tickets in 24 hours, then the wait until the oldest leaves the window`() {
        repeat(5) {
            issue()
            clock.now = clock.now.plus(Duration.ofHours(1))
        }
        // now is start + 5 h; the oldest ticket was made at start.
        assertThat(tickets.issue(1, 10, ExportLanguage.NL)).isEqualTo(ExportTickets.Issue.Limit(Duration.ofHours(19).seconds))
        assertThat(tickets.issue(2, 20, ExportLanguage.NL)).describedAs("another person has their own five").isInstanceOf(ExportTickets.Issue.Issued::class.java)
        clock.now = start.plus(Duration.ofHours(24))
        issue()
    }

    @Test
    fun `the limit is judged before the busy check, and the wait is at least a second`() {
        repeat(5) { started(tickets.start(issue().ticket, 1, 10)).slot.close() }
        val running = started(tickets.start(issue(user = 2, session = 20).ticket, 2, 20))
        assertThat(tickets.issue(1, 10, ExportLanguage.NL)).isInstanceOf(ExportTickets.Issue.Limit::class.java)
        running.slot.close()
        clock.now = start.plus(Duration.ofHours(24)).minusMillis(10)
        assertThat(tickets.issue(1, 10, ExportLanguage.NL)).isEqualTo(ExportTickets.Issue.Limit(1))
    }

    @Test
    fun `forgetting a person drops their tickets and their count`() {
        val issued = issue()
        repeat(4) { issue() }
        tickets.forget(1)
        assertThat(tickets.start(issued.ticket, 1, 10)).isEqualTo(ExportTickets.Start.Gone)
        issue()
    }

    @Test
    fun `a ticket answers toString without itself`() {
        val issued = issue()
        assertThat(issued.toString()).doesNotContain(issued.ticket).contains("redacted")
    }
}
