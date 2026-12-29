package dev.opencoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Random
import kotlin.math.roundToInt

/**
 * ADR 0034 section 22.6, EB14 Looking ahead (the property). Seeded worlds: fine and mixed lines, days with holes and without a reference, DST days (the day's
 * minutes are counted from its start, so an hour repeats or is skipped), limits 5 to 60, readings of every age. The oracle below writes points 1 to 3 again
 * and calls neither [EnergyLookAhead], [DayLowest] nor [EnergyCurve]: not the line, not the display series, not the coverage rule, not the percentiles.
 */
class EnergyLookAheadPropertyTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val amsterdam: ZoneId = ZoneId.of("Europe/Amsterdam")
    private val clockDays = setOf(LocalDate.parse("2026-03-29"), LocalDate.parse("2026-10-25"))

    private class World(
        val zone: ZoneId, val today: LocalDate, val now: Instant, val readingAt: Instant, val level: Int, val threshold: Int, val stale: Boolean,
        val report: List<CurvePoint>, val own: List<CurvePoint>,
    )

    private enum class Cond { STALE, AT_OR_BELOW, FEW_DAYS, NO_P75, SPREAD, TOO_FAR, OUTSIDE_HOURS }

    private class Verdict(val failed: Set<Cond>, val said: LookAhead?, val used: Set<LocalDate>, val spread: Int?, val ahead: Int?)

    // ------------------------------------------------------------------------------------------------ the oracle

    private fun minuteOf(at: Instant, zone: ZoneId): Int = LocalDateTime.ofInstant(at, zone).let { it.hour * 60 + it.minute }

    private fun dateOf(at: Instant, zone: ZoneId): LocalDate = LocalDateTime.ofInstant(at, zone).toLocalDate()

    private fun cleaned(points: List<CurvePoint>): List<CurvePoint> =
        points.filter { it.level in 0..100 }.sortedBy { it.at }.groupBy { it.at }.map { (_, same) -> same.last() }

    /**
     * Section 3.6 written again: fine = at least 3 report points and a median gap of at most 60 minutes; a fine line ends with the newest own sample when that
     * is 5 minutes or more after the last report point. [withLateOwn] false leaves that sample out: only to count the worlds it decides.
     */
    private fun line(report: List<CurvePoint>, own: List<CurvePoint>, withLateOwn: Boolean): List<CurvePoint> {
        val g = cleaned(report)
        val o = cleaned(own)
        val gaps = g.zipWithNext { a, b -> b.at.epochSecond - a.at.epochSecond }.sorted()
        val fine = g.size >= 3 && (if (gaps.size % 2 == 1) gaps[gaps.size / 2] <= 3600 else gaps[gaps.size / 2 - 1] + gaps[gaps.size / 2] <= 7200)
        return when {
            fine && withLateOwn && o.isNotEmpty() && o.last().at.epochSecond - g.last().at.epochSecond >= 300 -> g + o.last()
            fine || o.isEmpty() -> g
            else -> g.filter { it.at < o.first().at } + o
        }
    }

    private fun slots(line: List<CurvePoint>, zone: ZoneId): List<CurvePoint> {
        val bySlot = LinkedHashMap<LocalDateTime, CurvePoint>()
        for (p in line) {
            val local = LocalDateTime.ofInstant(p.at, zone).withSecond(0).withNano(0)
            bySlot[local.minusMinutes((local.minute % 15).toLong())] = p
        }
        return bySlot.values.sortedBy { it.at }
    }

    /** A point at least every 2 hours between 08:00 and 20:00 local: one by 10:00, one from 18:00, no gap over 2 hours. */
    private fun covered(line: List<CurvePoint>, date: LocalDate, zone: ZoneId): Boolean {
        val window = line.filter { val t = LocalDateTime.ofInstant(it.at, zone).toLocalTime(); !t.isBefore(LocalTime.of(8, 0)) && !t.isAfter(LocalTime.of(20, 0)) }
        if (window.isEmpty()) return false
        val open = ZonedDateTime.of(date, LocalTime.of(8, 0), zone).toEpochSecond()
        val close = ZonedDateTime.of(date, LocalTime.of(20, 0), zone).toEpochSecond()
        if (window.first().at.epochSecond - open > 7200 || close - window.last().at.epochSecond > 7200) return false
        return window.zipWithNext().none { (a, b) -> b.at.epochSecond - a.at.epochSecond > 7200 }
    }

    private fun rank(sorted: List<Int>, percentile: Int): Int = sorted[((percentile * sorted.size + 99) / 100).coerceAtLeast(1) - 1]

    private fun oracle(w: World, withLateOwn: Boolean = true): Verdict {
        val reports = w.report.groupBy { dateOf(it.at, w.zone) }
        val owns = w.own.groupBy { dateOf(it.at, w.zone) }
        val r = minuteOf(w.readingAt, w.zone)
        val nowMinute = minuteOf(w.now, w.zone)
        val never = Int.MAX_VALUE
        val crossings = ArrayList<Int>()
        val used = HashSet<LocalDate>()
        for (back in 1..28) {
            val date = w.today.minusDays(back.toLong())
            val day = line(reports[date].orEmpty(), owns[date].orEmpty(), withLateOwn)
            val ref = day.lastOrNull { minuteOf(it.at, w.zone) <= r && r - minuteOf(it.at, w.zone) <= 60 } ?: continue
            if (!covered(day, date, w.zone)) continue
            val hit = slots(day, w.zone).firstOrNull { val m = minuteOf(it.at, w.zone); m > r && m <= 1320 && w.level + (it.level - ref.level) <= w.threshold }
            crossings += hit?.let { minuteOf(it.at, w.zone) } ?: never
            used += date
        }
        val failed = mutableSetOf<Cond>()
        if (w.stale) failed += Cond.STALE
        if (w.level <= w.threshold) failed += Cond.AT_OR_BELOW
        if (nowMinute < 480 || nowMinute >= 1320) failed += Cond.OUTSIDE_HOURS
        if (crossings.size < 14) failed += Cond.FEW_DAYS
        var spread: Int? = null
        var ahead: Int? = null
        var time = 0
        if (crossings.isNotEmpty()) {
            val sorted = crossings.sorted()
            val p25 = rank(sorted, 25)
            val p50 = rank(sorted, 50)
            val p75 = rank(sorted, 75)
            if (p75 == never) failed += Cond.NO_P75 else {
                spread = p75 - p25
                if (spread > 120) failed += Cond.SPREAD
                time = (p50 + 15) / 30 * 30
                ahead = time - nowMinute
                if (ahead > 240) failed += Cond.TOO_FAR
            }
        }
        val said = when {
            failed.isNotEmpty() -> null
            (ahead ?: 0) < 60 -> LookAhead(null)
            else -> LookAhead(time)
        }
        return Verdict(failed, said, used, spread, ahead)
    }

    private fun run(w: World, level: Int = w.level): LookAhead? {
        val lines = DayLines.of(w.report, w.own, w.today, w.now, w.zone)
        return EnergyLookAhead.of(lines, w.today, w.now, NowReading(level, w.readingAt, 0, w.stale), w.threshold, w.zone)
    }

    // ------------------------------------------------------------------------------------------------ the worlds

    private fun startOf(date: LocalDate, zone: ZoneId): Instant = date.atStartOfDay(zone).toInstant()

    private fun at(date: LocalDate, zone: ZoneId, elapsedMinutes: Int): Instant = startOf(date, zone).plusSeconds(elapsedMinutes * 60L)

    private fun <T> Random.pick(vararg values: T): T = values[nextInt(values.size)]

    /** [easy] = whole days, steady falls, a young reading in the morning or the afternoon: most of these worlds say something. */
    private fun randomWorld(r: Random, easy: Boolean = false): World {
        val zone = if (r.nextInt(3) == 0) utc else amsterdam
        val today = if (zone == utc) LocalDate.parse("2026-12-07") else r.pick("2026-12-07", "2026-04-12", "2026-11-08", "2026-03-29", "2026-10-25").let { LocalDate.parse(it) }
        val e = if (easy) 480 + r.nextInt(420) else 420 + r.nextInt(880)
        val age = if (easy) r.nextInt(31) else when (r.nextInt(5)) { 0, 1, 2 -> r.nextInt(46); 3 -> 46 + r.nextInt(15); else -> 61 + r.nextInt(60) }
        val readingAt = at(today, zone, e)
        val threshold = if (easy) 5 * (1 + r.nextInt(5)) else 5 * (1 + r.nextInt(12))
        val level = if (easy) threshold + 4 + r.nextInt(10) else (threshold + r.nextInt(46) - 5).coerceIn(1, 100)
        val pace = if (easy) r.pick(0.8, 1.0) else r.pick(0.3, 0.6, 1.0, 1.5)
        val variation = if (easy) 0.05 else r.pick(0.02, 0.1, 0.3)
        val holeChance = if (easy) 0 else r.pick(0, 10, 40)
        val coarseChance = if (easy) 0 else r.pick(0, 30)
        val noRefChance = if (easy) 0 else r.pick(0, 10, 30)
        // a fine report that stops in the late afternoon, then own samples: only the newest one is part of the line
        val lateOwnChance = if (easy) r.pick(0, 60) else 0
        val report = ArrayList<CurvePoint>()
        val own = ArrayList<CurvePoint>()
        for (back in 1..28) {
            val date = today.minusDays(back.toLong())
            if (r.nextInt(100) < holeChance / 2) continue
            val w = if (easy) 90 + r.nextInt(11) else 45 + r.nextInt(56)
            val p = (pace * (1 + variation * r.nextGaussian())).coerceAtLeast(0.05)
            val noise = r.nextDouble() * 2
            fun levelAt(minute: Int) = (w - p * minute / 15.0 + noise * r.nextGaussian()).roundToInt().coerceIn(0, 100)
            val shift = r.nextInt(5)
            val grid = (330 + shift..1425 step 15).toMutableList()
            if (r.nextInt(100) < holeChance) {
                val from = 600 + r.nextInt(500)
                val length = 100 + r.nextInt(100)
                grid.removeAll { it in from..from + length }
            }
            if (r.nextInt(100) < noRefChance) grid.removeAll { it in e - 75..e }
            if (lateOwnChance > 0 && r.nextInt(100) < lateOwnChance) {
                val stop = 1000 + r.nextInt(120)
                for (m in grid.filter { it <= stop }) report += CurvePoint(at(date, zone, m), levelAt(m))
                own += CurvePoint(at(date, zone, 700), 1) // an older own sample is never part of a fine line
                val late = stop + r.nextInt(130)
                own += CurvePoint(at(date, zone, late), levelAt(late))
            } else if (r.nextInt(100) < coarseChance) {
                for (m in 0..1425 step 120 + 15 * r.nextInt(3)) report += CurvePoint(at(date, zone, m), levelAt(m))
                val ownFrom = 400 + r.nextInt(400)
                for (m in grid.filter { it >= ownFrom }) own += CurvePoint(at(date, zone, m), levelAt(m))
            } else {
                for (m in grid) report += CurvePoint(at(date, zone, m), levelAt(m))
            }
            if (r.nextInt(100) == 0) report += CurvePoint(at(date, zone, 700 + r.nextInt(100) * 5 + 2), if (r.nextBoolean()) 101 else -3)
        }
        return World(zone, today, readingAt.plusSeconds(age * 60L), readingAt, level, threshold, age > 60, report, own)
    }

    /** 28 days that cross exactly at [c1] (7 days), [c2] (7) and [c3] (14), planted with the helper of the named cases, aimed at the boundaries 120 and 240. */
    private fun plantedWorld(r: Random): World? {
        val today = LocalDate.parse("2026-12-07")
        val threshold = 5 * (1 + r.nextInt(12))
        val level = threshold + 1 + r.nextInt(40)
        val spread = r.pick(0, 60, 119, 120, 120, 121, 122, 180)
        val time = 30 * (22 + r.nextInt(25)) // 11:00 to 23:00 on the half hour
        val c2 = time - 15 + r.nextInt(30)
        val c1 = c2 - r.nextInt(spread + 1)
        val c3 = c1 + spread
        val ahead = r.pick(239, 240, 240, 241, 60, 59, r.nextInt(300))
        val nowMinute = time - ahead
        val readingMinute = nowMinute - r.nextInt(46)
        if (readingMinute < 360 || c1 <= readingMinute || c3 > 1320 || nowMinute < 480 || nowMinute >= 1320) return null
        val crossings = List(28) { i -> if (i < 7) c1 else if (i < 14) c2 else c3 }
        val report = LookAheadDays.report(today, crossings, level - threshold, utc)
        return World(utc, today, at(today, utc, nowMinute), at(today, utc, readingMinute), level, threshold, false, report, emptyList())
    }

    private fun worlds(): Sequence<World> = sequence {
        val r = Random(20261228L)
        repeat(6_000) { yield(randomWorld(r)) }
        var planted = 0
        while (planted < 6_000) plantedWorld(r)?.let { planted++; yield(it) }
        val steady = Random(11L)
        repeat(3_000) { yield(randomWorld(steady, easy = true)) }
    }

    // ------------------------------------------------------------------------------------------------ the tests

    @Test
    fun `a higher level never gives an earlier time`() {
        val r = Random(7L)
        var pairs = 0
        var later = 0
        for (w in worlds()) {
            val higher = w.level + 1 + r.nextInt(30)
            if (higher > 100) continue
            val low = run(w)?.minute ?: continue
            val high = run(w, higher)?.minute ?: continue
            pairs++
            assertThat(high).describedAs("level %d gives %d, level %d gives %d", w.level, low, higher, high).isGreaterThanOrEqualTo(low)
            if (high > low) later++
        }
        assertThat(pairs).describedAs("pairs that both give a time").isGreaterThan(500)
        assertThat(later).describedAs("pairs where the higher level really is later").isGreaterThan(50)
    }

    @Test
    fun `a look-ahead exists exactly when point 3 holds, with the time of points 1 and 2, in every world, and every line of point 3 silences some`() {
        var count = 0
        var clockChangesToday = 0
        var clockChangedBefore = 0
        var lateOwnDecides = 0
        val alone = Cond.entries.associateWith { 0 }.toMutableMap()
        var times = 0
        var soon = 0
        var spread120Said = 0
        var spread121Silent = 0
        var ahead240Said = 0
        var ahead241Silent = 0
        for (w in worlds()) {
            val v = oracle(w)
            assertThat(run(w)).describedAs("world %d: level %d, limit %d, now %s, stale %s, zone %s", count, w.level, w.threshold, w.now, w.stale, w.zone).isEqualTo(v.said)
            count++
            if (v.said?.minute != null && w.zone == amsterdam) {
                if (w.today in clockDays) clockChangesToday++
                if (v.used.any { it in clockDays }) clockChangedBefore++
            }
            if (w.own.isNotEmpty() && oracle(w, withLateOwn = false).said != v.said) lateOwnDecides++
            val only = v.failed.singleOrNull()
            if (only != null) alone[only] = alone.getValue(only) + 1
            v.said?.let { if (it.minute == null) soon++ else times++ }
            if (v.said != null && v.spread == 120) spread120Said++
            if (only == Cond.SPREAD && v.spread == 121) spread121Silent++
            if (v.said != null && v.ahead == 240) ahead240Said++
            if (only == Cond.TOO_FAR && v.ahead == 241) ahead241Silent++
        }
        println("EB14 non-vacuity: silenced only by one line $alone; with a time $times; within the hour $soon; 120 said $spread120Said, 121 silent $spread121Silent; 240 said $ahead240Said, 241 silent $ahead241Silent; a time on a clock change day $clockChangesToday, with one among the used days $clockChangedBefore; decided by the late own sample $lateOwnDecides")
        assertThat(count).isEqualTo(15_000)
        assertThat(clockChangesToday).describedAs("a time on a day the clock changes").isGreaterThan(0)
        assertThat(clockChangedBefore).describedAs("a time with a clock change day among the used days").isGreaterThan(0)
        assertThat(lateOwnDecides).describedAs("worlds the newest own sample after a fine report decides").isGreaterThan(0)
        for (c in Cond.entries) assertThat(alone.getValue(c)).describedAs("worlds silenced only by %s", c).isGreaterThan(0)
        assertThat(times).describedAs("worlds with a time").isGreaterThan(100)
        assertThat(soon).describedAs("worlds within the hour").isGreaterThan(100)
        assertThat(spread120Said).describedAs("spread 120 says").isGreaterThan(0)
        assertThat(spread121Silent).describedAs("spread 121 is silent only because of it").isGreaterThan(0)
        assertThat(ahead240Said).describedAs("240 minutes ahead says").isGreaterThan(0)
        assertThat(ahead241Silent).describedAs("241 minutes ahead is silent only because of it").isGreaterThan(0)
    }

    @Test
    fun `a day without a point, a day with one point and 28 empty days say nothing and do not fail`() {
        val today = LocalDate.parse("2026-12-07")
        val now = at(today, utc, 800)
        val world = World(utc, today, now, now, 50, 25, false, emptyList(), emptyList())

        assertThat(run(world)).isNull()
        assertThat(run(World(utc, today, now, now, 50, 25, false, listOf(CurvePoint(at(today.minusDays(1), utc, 780), 50)), emptyList()))).isNull()
    }
}
