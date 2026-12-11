package dev.garmincoach.core.calendar

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DevicePushTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val from = LocalDate.parse("2026-12-01")
    private val to = LocalDate.parse("2026-12-20")

    // Amsterdam is UTC+1 in December: the day before `from` starts at 2026-11-29T23:00Z, the day after `to` ends 2026-12-21T23:00Z.
    private val lowest = Instant.parse("2026-11-29T23:00:00Z")
    private val highest = Instant.parse("2026-12-21T23:00:00Z")

    private fun timed(start: Instant, end: Instant) = RawInterval(start, end, null)
    private fun ok(start: String = "2026-12-05T09:00:00Z", end: String = "2026-12-05T10:00:00Z") = timed(Instant.parse(start), Instant.parse(end))

    private fun validate(
        label: String? = "iPhone",
        from: LocalDate? = this.from,
        to: LocalDate? = this.to,
        intervals: List<RawInterval>? = listOf(ok()),
    ) = DevicePush.validate(label, from, to, intervals, zone)

    private fun rejected(field: PushField, block: () -> Unit) {
        assertThatThrownBy(block).isInstanceOf(InvalidIntervalsException::class.java).extracting { (it as InvalidIntervalsException).field }.isEqualTo(field)
    }

    @Test
    fun `a valid push becomes busy intervals with UTC instants and the label trimmed`() {
        val pushed = validate(label = "  iPad ", intervals = listOf(ok(), RawInterval(null, null, LocalDate.parse("2026-12-05"))))
        assertThat(pushed.label).isEqualTo("iPad")
        assertThat(pushed.intervals).hasSize(2)
        assertThat(pushed.intervals[0].allDay).isFalse()
        assertThat(pushed.intervals[1].allDay).isTrue()
    }

    @Test
    fun `an all-day date covers that day in the sync zone`() {
        val day = validate(intervals = listOf(RawInterval(null, null, LocalDate.parse("2026-12-05")))).intervals.single()
        assertThat(day.start).isEqualTo(Instant.parse("2026-12-04T23:00:00Z"))
        assertThat(day.end).isEqualTo(Instant.parse("2026-12-05T23:00:00Z"))
    }

    @Test
    fun `the label must be 1 to 40 characters after trimming`() {
        rejected(PushField.LABEL) { validate(label = null) }
        rejected(PushField.LABEL) { validate(label = "   ") }
        rejected(PushField.LABEL) { validate(label = "a".repeat(41)) }
        rejected(PushField.LABEL) { validate(label = "bad\nlabel") }
        assertThat(validate(label = "a".repeat(40)).label).hasSize(40)
        assertThat(validate(label = " " + "a".repeat(40) + " ").label).hasSize(40)
    }

    @Test
    fun `a window of 31 days passes and 32 days is refused`() {
        assertThat(validate(from = from, to = from.plusDays(31), intervals = emptyList()).to).isEqualTo(from.plusDays(31))
        rejected(PushField.WINDOW) { validate(from = from, to = from.plusDays(32), intervals = emptyList()) }
    }

    @Test
    fun `a window needs both dates and from not after to`() {
        assertThat(validate(from = from, to = from, intervals = emptyList()).from).isEqualTo(from)
        rejected(PushField.WINDOW) { validate(from = from, to = from.minusDays(1)) }
        rejected(PushField.WINDOW) { validate(from = null) }
        rejected(PushField.WINDOW) { validate(to = null) }
    }

    @Test
    fun `dates at the LocalDate limits or outside 2000-2100 are a window error, never an overflow`() {
        rejected(PushField.WINDOW) { validate(from = LocalDate.MAX, to = LocalDate.MAX, intervals = emptyList()) }
        rejected(PushField.WINDOW) { validate(from = LocalDate.MIN, to = LocalDate.MIN, intervals = emptyList()) }
        rejected(PushField.WINDOW) { validate(from = LocalDate.parse("1999-12-31"), to = LocalDate.parse("2000-01-02"), intervals = emptyList()) }
        rejected(PushField.WINDOW) { validate(from = LocalDate.parse("2100-12-30"), to = LocalDate.parse("2101-01-01"), intervals = emptyList()) }
    }

    @Test
    fun `2000 intervals pass and 2001 are refused`() {
        val many = { n: Int -> List(n) { ok("2026-12-05T09:00:00Z", "2026-12-05T10:00:00Z") } }
        assertThat(validate(intervals = many(2000)).intervals).hasSize(2000)
        rejected(PushField.COUNT) { validate(intervals = many(2001)) }
        rejected(PushField.COUNT) { validate(intervals = null) }
    }

    @Test
    fun `an interval of exactly 7 days passes and one second more is refused`() {
        validate(intervals = listOf(ok("2026-12-05T09:00:00Z", "2026-12-12T09:00:00Z")))
        rejected(PushField.INTERVAL) { validate(intervals = listOf(ok("2026-12-05T09:00:00Z", "2026-12-12T09:00:01Z"))) }
    }

    @Test
    fun `end must be after start`() {
        rejected(PushField.INTERVAL) { validate(intervals = listOf(ok("2026-12-05T09:00:00Z", "2026-12-05T09:00:00Z"))) }
        rejected(PushField.INTERVAL) { validate(intervals = listOf(ok("2026-12-05T10:00:00Z", "2026-12-05T09:00:00Z"))) }
    }

    @Test
    fun `instants must lie inside from minus one day to the end of to plus one day`() {
        validate(intervals = listOf(timed(lowest, lowest.plusSeconds(60))))
        validate(intervals = listOf(timed(highest.minusSeconds(60), highest)))
        rejected(PushField.INTERVAL) { validate(intervals = listOf(timed(lowest.minusSeconds(1), lowest.plusSeconds(60)))) }
        rejected(PushField.INTERVAL) { validate(intervals = listOf(timed(highest.minusSeconds(60), highest.plusSeconds(1)))) }
    }

    @Test
    fun `a date must lie inside from and to`() {
        validate(intervals = listOf(RawInterval(null, null, from), RawInterval(null, null, to)))
        rejected(PushField.INTERVAL) { validate(intervals = listOf(RawInterval(null, null, from.minusDays(1)))) }
        rejected(PushField.INTERVAL) { validate(intervals = listOf(RawInterval(null, null, to.plusDays(1)))) }
    }

    @Test
    fun `an interval needs start and end together or a date alone`() {
        rejected(PushField.INTERVAL) { validate(intervals = listOf(RawInterval(null, null, null))) }
        rejected(PushField.INTERVAL) { validate(intervals = listOf(RawInterval(Instant.parse("2026-12-05T09:00:00Z"), null, null))) }
        rejected(PushField.INTERVAL) { validate(intervals = listOf(RawInterval(Instant.parse("2026-12-05T09:00:00Z"), null, from))) }
    }

    @Test
    fun `a timed interval keeps its sport and a plain one has none`() {
        val busy = validate(intervals = listOf(RawInterval(Instant.parse("2026-12-05T18:00:00Z"), Instant.parse("2026-12-05T19:00:00Z"), null, "YOGA"), ok())).intervals
        assertThat(busy.map { it.sport }).containsExactly(dev.garmincoach.core.planner.PlannedKind.YOGA, null)
    }

    @Test
    fun `an unknown sport or a sport on an all-day date is an invalid interval`() {
        val s = Instant.parse("2026-12-05T18:00:00Z")
        val e = Instant.parse("2026-12-05T19:00:00Z")
        rejected(PushField.INTERVAL) { validate(intervals = listOf(RawInterval(s, e, null, "yoga"))) }
        rejected(PushField.INTERVAL) { validate(intervals = listOf(RawInterval(s, e, null, "CURLING"))) }
        rejected(PushField.INTERVAL) { validate(intervals = listOf(RawInterval(s, e, null, ""))) }
        rejected(PushField.INTERVAL) { validate(intervals = listOf(RawInterval(null, null, LocalDate.parse("2026-12-05"), "YOGA"))) }
    }

    @Test
    fun `the checks run in the order label window count interval`() {
        rejected(PushField.LABEL) { validate(label = "", from = null, intervals = null) }
        rejected(PushField.WINDOW) { validate(from = null, intervals = null) }
        rejected(PushField.COUNT) { validate(intervals = List(2001) { RawInterval(null, null, null) }) }
    }
}
