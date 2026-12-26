package dev.opencoach.app.calendar

import dev.opencoach.core.planner.port.BusyInterval
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

/** ADR 0021 section 6.2: what blocks time, how it is expanded, and what is never read. */
class IcsParserTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val parser = IcsParser(zone)

    /** Monday 2026-11-30 00:00 Amsterdam, three weeks long. */
    private val from = Instant.parse("2026-11-29T23:00:00Z")
    private val to = from.plusSeconds(21L * 24 * 3600)

    private fun ics(vararg events: String) =
        ("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//test//EN\r\n" + events.joinToString("") + "END:VCALENDAR\r\n").toByteArray()

    private fun event(uid: String, vararg lines: String) =
        "BEGIN:VEVENT\r\nUID:$uid\r\nDTSTAMP:20261101T000000Z\r\n" + lines.joinToString("") { "$it\r\n" } + "END:VEVENT\r\n"

    private fun busy(vararg events: String) = parser.busy(ics(*events), from, to)

    private fun at(text: String) = Instant.parse(text)

    @Test
    fun `a plain event blocks its own time, in UTC exactly`() {
        val result = busy(event("a", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z", "SUMMARY:Secret title"))

        assertThat(result).containsExactly(BusyInterval(at("2026-12-01T09:00:00Z"), at("2026-12-01T10:00:00Z"), false))
    }

    @Test
    fun `a weekly rule is expanded and an EXDATE removes one occurrence`() {
        val result = busy(
            event(
                "work", "DTSTART;TZID=Europe/Amsterdam:20261130T090000", "DTEND;TZID=Europe/Amsterdam:20261130T173000",
                "RRULE:FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", "EXDATE;TZID=Europe/Amsterdam:20261202T090000",
            ),
        )

        // 3 weeks x 5 days, minus the excluded Wednesday.
        assertThat(result).hasSize(14)
        assertThat(result.first()).isEqualTo(BusyInterval(at("2026-11-30T08:00:00Z"), at("2026-11-30T16:30:00Z"), false))
        assertThat(result.map { it.start }).doesNotContain(at("2026-12-02T08:00:00Z"))
        assertThat(result.map { it.start }).contains(at("2026-12-03T08:00:00Z"), at("2026-12-18T08:00:00Z"))
    }

    @Test
    fun `a TZID in another zone is converted exactly, also across a different daylight saving date`() {
        val result = busy(event("ny", "DTSTART;TZID=America/New_York:20261201T150000", "DTEND;TZID=America/New_York:20261201T160000"))

        assertThat(result).containsExactly(BusyInterval(at("2026-12-01T20:00:00Z"), at("2026-12-01T21:00:00Z"), false))
    }

    @Test
    fun `a floating time is read in the sync zone`() {
        val result = busy(event("f", "DTSTART:20261201T090000", "DTEND:20261201T100000"))

        assertThat(result).containsExactly(BusyInterval(at("2026-12-01T08:00:00Z"), at("2026-12-01T09:00:00Z"), false))
    }

    @Test
    fun `a cancelled event does not block`() {
        assertThat(busy(event("c", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z", "STATUS:CANCELLED"))).isEmpty()
    }

    @Test
    fun `a transparent event does not block, an explicitly opaque one does`() {
        assertThat(busy(event("t", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z", "TRANSP:TRANSPARENT"))).isEmpty()
        assertThat(busy(event("o", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z", "TRANSP:OPAQUE"))).hasSize(1)
        assertThat(busy(event("n", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z", "STATUS:TENTATIVE"))).hasSize(1)
    }

    @Test
    fun `an all-day event blocks only with an explicit TRANSP OPAQUE, as whole days in the sync zone`() {
        val holiday = event("h", "DTSTART;VALUE=DATE:20261205", "DTEND;VALUE=DATE:20261206", "SUMMARY:Feestdag")
        val opaque = event("p", "DTSTART;VALUE=DATE:20261205", "DTEND;VALUE=DATE:20261206", "TRANSP:OPAQUE")
        val transparent = event("q", "DTSTART;VALUE=DATE:20261205", "DTEND;VALUE=DATE:20261206", "TRANSP:TRANSPARENT")

        assertThat(busy(holiday)).isEmpty()
        assertThat(busy(transparent)).isEmpty()
        assertThat(busy(opaque)).containsExactly(BusyInterval(at("2026-12-04T23:00:00Z"), at("2026-12-05T23:00:00Z"), true))
    }

    @Test
    fun `an all-day event without an end lasts one day`() {
        val result = busy(event("p", "DTSTART;VALUE=DATE:20261205", "TRANSP:OPAQUE"))

        assertThat(result).containsExactly(BusyInterval(at("2026-12-04T23:00:00Z"), at("2026-12-05T23:00:00Z"), true))
    }

    @Test
    fun `events outside the window are left out and one touching it is kept`() {
        val result = busy(
            event("before", "DTSTART:20261120T090000Z", "DTEND:20261120T100000Z"),
            event("after", "DTSTART:20270101T090000Z", "DTEND:20270101T100000Z"),
            event("overlap", "DTSTART:20261129T220000Z", "DTEND:20261130T010000Z"),
        )

        assertThat(result.map { it.start }).containsExactly(at("2026-11-29T22:00:00Z"))
    }

    @Test
    fun `a changed instance replaces the master's occurrence of that day`() {
        val result = busy(
            event("series", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z", "RRULE:FREQ=WEEKLY;COUNT=2"),
            event(
                "series", "RECURRENCE-ID:20261208T090000Z", "DTSTART:20261208T130000Z", "DTEND:20261208T140000Z",
            ),
        )

        assertThat(result.map { it.start }).containsExactly(at("2026-12-01T09:00:00Z"), at("2026-12-08T13:00:00Z"))
    }

    @Test
    fun `a cancelled changed instance removes that occurrence`() {
        val result = busy(
            event("series", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z", "RRULE:FREQ=WEEKLY;COUNT=2"),
            event("series", "RECURRENCE-ID:20261208T090000Z", "DTSTART:20261208T090000Z", "DTEND:20261208T100000Z", "STATUS:CANCELLED"),
        )

        assertThat(result.map { it.start }).containsExactly(at("2026-12-01T09:00:00Z"))
    }

    @Test
    fun `identical intervals from two events are kept once and the result is sorted`() {
        val result = busy(
            event("b", "DTSTART:20261203T090000Z", "DTEND:20261203T100000Z"),
            event("a", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z"),
            event("a2", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z"),
        )

        assertThat(result.map { it.start }).containsExactly(at("2026-12-01T09:00:00Z"), at("2026-12-03T09:00:00Z"))
    }

    @Test
    fun `a secondly or minutely recurrence never blocks time and is not expanded, an hourly one is`() {
        val result = busy(
            event("s", "DTSTART:20261201T090000Z", "DTEND:20261201T090001Z", "RRULE:FREQ=SECONDLY"),
            event("m", "DTSTART:20261201T090000Z", "DTEND:20261201T090100Z", "RRULE:FREQ=MINUTELY"),
            event("h", "DTSTART:20261201T100000Z", "DTEND:20261201T103000Z", "RRULE:FREQ=HOURLY;COUNT=3"),
        )

        assertThat(result.map { it.start }).containsExactly(at("2026-12-01T10:00:00Z"), at("2026-12-01T11:00:00Z"), at("2026-12-01T12:00:00Z"))
    }

    @Test
    fun `a recurrence that expands to millions through BY lists is skipped like a minutely one, before it is expanded`() {
        val result = busy(
            event("a", "DTSTART:20261201T090000Z", "DTEND:20261201T090001Z", "RRULE:FREQ=HOURLY;BYMINUTE=" + (0..59).joinToString(",") + ";BYSECOND=" + (0..59).joinToString(",")),
            event("b", "DTSTART:20261201T090000Z", "DTEND:20261201T090100Z", "RRULE:FREQ=HOURLY;BYMINUTE=" + (0..59).joinToString(",")),
            event("c", "DTSTART:20261201T090000Z", "DTEND:20261201T090100Z", "RRULE:FREQ=DAILY;BYSECOND=0"),
            event("ok", "DTSTART:20261203T100000Z", "DTEND:20261203T110000Z", "RRULE:FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR;COUNT=5"),
        )

        assertThat(result.map { it.start }).doesNotContain(at("2026-12-01T09:00:00Z")).contains(at("2026-12-04T10:00:00Z"))
        assertThat(result.size).isLessThan(20)
    }

    @Test
    fun `more intervals than the cap is TooManyIntervals, never a silently cut calendar, and exactly the cap is fine`() {
        val ten = ics(*(1..10).map { event("e$it", "DTSTART:202612${"%02d".format(it)}T090000Z", "DTEND:202612${"%02d".format(it)}T100000Z") }.toTypedArray())

        assertThat(IcsParser(zone, maxIntervals = 10).busy(ten, from, to)).hasSize(10)
        assertThatThrownBy { IcsParser(zone, maxIntervals = 9).busy(ten, from, to) }.isInstanceOf(TooManyIntervalsException::class.java)
    }

    @Test
    fun `an empty calendar is no busy time, not an error`() {
        assertThat(busy()).isEmpty()
    }

    @Test
    fun `anything that is not an iCalendar file is NotIcs`() {
        listOf("<html><body>Please log in</body></html>", "", "{\"events\":[]}", "BEGIN:VCALENDAR\r\nthis is broken").forEach { text ->
            assertThatThrownBy { parser.busy(text.toByteArray(), from, to) }.describedAs(text).isInstanceOf(NotIcsException::class.java)
        }
    }

    @Test
    fun `no title, location or attendee reaches the result`() {
        val result = busy(
            event(
                "x", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z", "SUMMARY:Tandarts Jansen", "LOCATION:Kerkstraat 1",
                "ATTENDEE:mailto:someone@example.com", "DESCRIPTION:Bring the secret file",
            ),
        )

        assertThat(result.toString()).doesNotContain("Tandarts", "Kerkstraat", "someone@example.com", "secret file")
    }
}
