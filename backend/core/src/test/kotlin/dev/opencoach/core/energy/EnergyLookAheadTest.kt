package dev.opencoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Planted days for the look-ahead tests: a day whose crossing is exactly where the test says. */
internal object LookAheadDays {
    const val TOP = 60

    fun minute(hhmm: String): Int = hhmm.substringBefore(':').toInt() * 60 + hhmm.substringAfter(':').toInt()

    fun instant(date: LocalDate, minute: Int, zone: ZoneId = ZoneOffset.UTC): Instant = date.atTime(minute / 60, minute % 60).atZone(zone).toInstant()

    /**
     * One day's line: a point at every quarter hour from 06:00 to 23:45 at level [TOP], and from [crossing] (a local minute; its own point) on at `TOP - drop`.
     * So a reading of `L` with `L - drop == threshold` reaches the threshold exactly at [crossing]. Null = the day never gets there. Quarter points inside
     * [drop] ... [skip] are left out, to make holes.
     */
    fun day(date: LocalDate, crossing: Int?, drop: Int, zone: ZoneId = ZoneOffset.UTC, skip: IntRange = IntRange.EMPTY, extra: List<Int> = emptyList()): List<CurvePoint> {
        val slot = crossing?.let { it - it % 15 }
        val quarters = (360..1425 step 15).filter { it !in skip }.mapNotNull { m ->
            when {
                slot == null || m < slot -> CurvePoint(instant(date, m, zone), TOP)
                m == slot -> null
                else -> CurvePoint(instant(date, m, zone), TOP - drop)
            }
        }
        val own = crossing?.let { listOf(CurvePoint(instant(date, it, zone), TOP - drop)) }.orEmpty()
        val more = extra.map { CurvePoint(instant(date, it, zone), TOP) }
        return (quarters + own + more).sortedBy { it.at }
    }

    /** The 28 days before [today] from [crossings] (newest first, cycled); a day with [holes] set gets nothing at all. */
    fun report(today: LocalDate, crossings: List<Int?>, drop: Int, zone: ZoneId = ZoneOffset.UTC, holes: Set<Int> = emptySet()): List<CurvePoint> =
        (1..28).flatMap { back ->
            if (back in holes) emptyList() else day(today.minusDays(back.toLong()), crossings[(back - 1) % crossings.size], drop, zone)
        }
}

/** ADR 0034 section 22 (the rule of looking ahead): every line of point 3 has a case that is silent only because of it. Planted days, zone UTC. */
class EnergyLookAheadTest {
    private val today = LocalDate.parse("2026-12-07")
    private val zone = ZoneOffset.UTC
    private val threshold = 25
    private val drop = 16 // 41 against 25

    private fun m(hhmm: String) = LookAheadDays.minute(hhmm)

    /** [crossings] cycled over the 28 days; [readingAt] and [nowAt] are local `HH:mm`; the reading is [level]. Null = nothing is said. */
    private fun say(
        crossings: List<Int?>,
        readingAt: String = "13:00",
        nowAt: String = readingAt,
        level: Int = 41,
        stale: Boolean = false,
        holes: Set<Int> = emptySet(),
        points: List<CurvePoint>? = null,
    ): LookAhead? {
        val report = points ?: LookAheadDays.report(today, crossings, drop, zone, holes)
        val lines = DayLines.of(report, emptyList(), today, LookAheadDays.instant(today, m(nowAt)), zone)
        val reading = NowReading(level, LookAheadDays.instant(today, m(readingAt)), (m(nowAt) - m(readingAt)).toLong(), stale)
        return EnergyLookAhead.of(lines, today, LookAheadDays.instant(today, m(nowAt)), reading, threshold, zone)
    }

    private fun at(hhmm: String) = LookAhead(m(hhmm))

    // ------------------------------------------------------------------------------------------------ liveness

    @Test
    fun `28 equal days falling one a quarter, 41 at 13_00 with the limit 25 says 17_00, exactly 240 minutes ahead`() {
        val ramp = (1..28).flatMap { back ->
            val d = today.minusDays(back.toLong())
            (0..95).map { q -> CurvePoint(LookAheadDays.instant(d, q * 15), 100 - q) }
        }

        assertThat(say(emptyList(), points = ramp)).isEqualTo(at("17:00"))
        assertThat(say(emptyList(), readingAt = "12:45", level = 42, points = ramp)).describedAs("255 minutes ahead").isNull()
    }

    @Test
    fun `the time is the median crossing rounded to the half hour, 15 minutes goes up`() {
        assertThat(say(listOf(m("16:14")))).isEqualTo(at("16:00"))
        assertThat(say(listOf(m("16:15")))).isEqualTo(at("16:30"))
        assertThat(say(listOf(m("16:44")))).isEqualTo(at("16:30"))
        assertThat(say(listOf(m("16:45")))).isEqualTo(at("17:00"))
    }

    // ------------------------------------------------------------------------------------------------ point 3, one line each

    @Test
    fun `a stale reading says nothing, a fresh one with the same days says the time`() {
        assertThat(say(listOf(m("16:30")), readingAt = "12:00", nowAt = "13:00", stale = false)).isEqualTo(at("16:30"))
        assertThat(say(listOf(m("16:30")), readingAt = "12:00", nowAt = "13:00", stale = true)).isNull()
    }

    @Test
    fun `a level at the limit says nothing, one above it does`() {
        assertThat(say(listOf(m("16:30")), level = 26)).isEqualTo(at("16:30"))
        assertThat(say(listOf(m("16:30")), level = 25)).describedAs("L = T").isNull()
        assertThat(say(listOf(m("16:30")), level = 20)).isNull()
    }

    @Test
    fun `a crossing that just reaches the limit counts, the line only needs to be at or under it`() {
        assertThat(say(listOf(m("16:30")), level = 41)).describedAs("41 - 16 = 25 = T").isEqualTo(at("16:30"))
        assertThat(say(listOf(m("16:30")), level = 42)).describedAs("42 - 16 = 26 > 25 never gets there").isNull()
    }

    @Test
    fun `14 usable days say, 13 do not`() {
        val fourteen = (15..28).toSet()
        val thirteen = (14..28).toSet()

        assertThat(say(listOf(m("16:30")), holes = fourteen)).describedAs("14 usable").isEqualTo(at("16:30"))
        assertThat(say(listOf(m("16:30")), holes = thirteen)).describedAs("13 usable").isNull()
    }

    @Test
    fun `a day with a hole of more than 2 hours between 08_00 and 20_00 is not used, also when it has a reference`() {
        val gap = LookAheadDays.minute("14:15")..LookAheadDays.minute("16:00") // 14:00 to 16:15 is 135 minutes
        val holey = (1..14).flatMap { back -> LookAheadDays.day(today.minusDays(back.toLong()), m("16:30"), drop, zone, skip = gap) }
        val good = (15..27).flatMap { back -> LookAheadDays.day(today.minusDays(back.toLong()), m("16:30"), drop, zone) }

        assertThat(say(emptyList(), points = holey + good)).describedAs("13 good days, the 14 holey ones do not count").isNull()

        val goodToo = LookAheadDays.day(today.minusDays(28), m("16:30"), drop, zone)
        assertThat(say(emptyList(), points = holey + good + goodToo)).describedAs("14 good days").isEqualTo(at("16:30"))
    }

    @Test
    fun `a gap of exactly 2 hours is allowed`() {
        val gap = LookAheadDays.minute("14:15")..LookAheadDays.minute("15:45") // 14:00 to 16:00
        val days = (1..28).flatMap { back -> LookAheadDays.day(today.minusDays(back.toLong()), m("16:30"), drop, zone, skip = gap) }

        assertThat(say(emptyList(), points = days)).isEqualTo(at("16:30"))
    }

    @Test
    fun `the reference is the last point at most 60 minutes before the reading, 60 counts and 61 does not`() {
        val none = (m("11:45")..m("13:00"))
        fun days(refAt: Int) = (1..28).flatMap { back -> LookAheadDays.day(today.minusDays(back.toLong()), m("16:30"), drop, zone, skip = none, extra = listOf(refAt)) }

        assertThat(say(emptyList(), points = days(m("12:00")))).describedAs("60 minutes before 13:00").isEqualTo(at("16:30"))
        assertThat(say(emptyList(), points = days(m("11:59")))).describedAs("61 minutes before").isNull()
    }

    @Test
    fun `a point after the reading is not a reference`() {
        val none = (m("11:45")..m("13:00"))
        val days = (1..28).flatMap { back -> LookAheadDays.day(today.minusDays(back.toLong()), m("16:30"), drop, zone, skip = none, extra = listOf(m("13:01"))) }

        assertThat(say(emptyList(), points = days)).isNull()
    }

    @Test
    fun `when fewer than three of four days get there the 75th percentile is none and nothing is said`() {
        val twentyOne = List(21) { m("16:30") } + List(7) { null }
        val twenty = List(20) { m("16:30") } + List(8) { null }

        assertThat(say(twentyOne)).describedAs("rank 21 of 28 still gets there").isEqualTo(at("16:30"))
        assertThat(say(twenty)).describedAs("rank 21 of 28 never gets there").isNull()
    }

    @Test
    fun `P75 minus P25 of 120 minutes says, 121 does not`() {
        fun spread(last: String) = List(7) { m("15:00") } + List(7) { m("16:00") } + List(7) { m(last) } + List(7) { m(last) }

        assertThat(say(spread("17:00"))).describedAs("17:00 - 15:00 = 120").isEqualTo(at("16:00"))
        assertThat(say(spread("17:01"))).describedAs("121").isNull()
    }

    @Test
    fun `the time at most 240 minutes after now counts, one more does not`() {
        assertThat(say(listOf(m("17:00")), readingAt = "12:30", nowAt = "13:00")).describedAs("240").isEqualTo(at("17:00"))
        assertThat(say(listOf(m("17:00")), readingAt = "12:30", nowAt = "12:59")).describedAs("241").isNull()
        assertThat(say(listOf(m("17:15")), readingAt = "13:00")).describedAs("17:15 rounds to 17:30, 270").isNull()
    }

    @Test
    fun `now is counted from 08_00 up to and not including 22_00`() {
        assertThat(say(listOf(m("11:00")), readingAt = "07:30", nowAt = "07:59")).describedAs("07:59").isNull()
        assertThat(say(listOf(m("11:00")), readingAt = "07:30", nowAt = "08:00")).describedAs("08:00").isEqualTo(at("11:00"))
        assertThat(say(listOf(m("22:00")), readingAt = "21:30", nowAt = "21:59")).describedAs("21:59, within the hour").isEqualTo(LookAhead(null))
        assertThat(say(listOf(m("22:00")), readingAt = "21:30", nowAt = "22:00")).describedAs("22:00").isNull()
    }

    @Test
    fun `a crossing at 22_00 counts, one minute later is none`() {
        assertThat(say(listOf(m("22:00")), readingAt = "19:00")).isEqualTo(at("22:00"))
        assertThat(say(listOf(m("22:01")), readingAt = "19:00")).describedAs("later than every time").isNull()
    }

    // ------------------------------------------------------------------------------------------------ within the hour

    @Test
    fun `a time less than 60 minutes after now is within the hour, 60 is a time`() {
        assertThat(say(listOf(m("14:00")), readingAt = "13:00", nowAt = "13:00")).describedAs("60 minutes").isEqualTo(at("14:00"))
        assertThat(say(listOf(m("14:00")), readingAt = "13:00", nowAt = "13:01")).describedAs("59 minutes").isEqualTo(LookAhead(null))
    }

    @Test
    fun `a time that has already passed while the reading is still above the limit is within the hour`() {
        assertThat(say(listOf(m("13:00")), readingAt = "12:50", nowAt = "13:20")).isEqualTo(LookAhead(null))
    }

    @Test
    fun `an empty history says nothing and does not fail`() {
        assertThat(say(emptyList(), points = emptyList())).isNull()
        val one = listOf(CurvePoint(LookAheadDays.instant(today.minusDays(1), m("13:00")), 50))
        assertThat(say(emptyList(), points = one)).isNull()
    }

    @Test
    fun `the lookAhead has no value in its text`() {
        assertThat(LookAhead(990).toString()).doesNotContain("990")
    }
}
