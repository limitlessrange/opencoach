package dev.garmincoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.random.Random

/** ADR 0034 section 3.6 (EnergyCurve) and invariant EB2, over pure inputs. */
class EnergyCurveTest {
    private val utc = ZoneOffset.UTC
    private val day = LocalDate.parse("2026-12-07")
    private val endOfDay = day.plusDays(1).atStartOfDay(utc).toInstant()

    private fun at(hhmm: String): Instant = Instant.parse("${day}T$hhmm:00Z")

    private fun p(hhmm: String, level: Int) = CurvePoint(at(hhmm), level)

    private fun every(minutes: Int, from: String, to: String, level: (Int) -> Int = { 50 }): List<CurvePoint> {
        val out = mutableListOf<CurvePoint>()
        var t = at(from)
        var i = 0
        while (!t.isAfter(at(to))) {
            out += CurvePoint(t, level(i++))
            t = t.plusSeconds(minutes * 60L)
        }
        return out
    }

    // ------------------------------------------------------------------------------------------------ behaviour

    @Test
    fun `a fine Garmin curve is used with the newest own point appended`() {
        val garmin = every(15, "06:00", "10:00") { 80 - it }
        val own = listOf(p("10:02", 40), p("10:20", 39), p("10:30", 38))

        val result = EnergyCurve.build(garmin, own, endOfDay, utc)

        assertThat(result.source).isEqualTo(CurveSource.GARMIN)
        assertThat(result.line).isEqualTo(garmin + p("10:30", 38))
        assertThat(result.now).isEqualTo(p("10:30", 38))
    }

    @Test
    fun `a fine Garmin curve ignores an own point that is less than five minutes newer or older than its last point`() {
        val garmin = every(15, "06:00", "10:00")

        assertThat(EnergyCurve.build(garmin, listOf(p("10:04", 30)), endOfDay, utc).line).isEqualTo(garmin)
        assertThat(EnergyCurve.build(garmin, listOf(p("09:30", 30)), endOfDay, utc).line).isEqualTo(garmin)
        assertThat(EnergyCurve.build(garmin, listOf(p("10:05", 30)), endOfDay, utc).line).isEqualTo(garmin + p("10:05", 30))
    }

    @Test
    fun `a coarse curve keeps the night from Garmin and the day from own samples`() {
        val garmin = listOf(p("00:00", 90), p("03:00", 95), p("06:30", 99), p("09:00", 70), p("12:00", 50), p("15:00", 30))
        val own = listOf(p("08:15", 75), p("09:30", 66), p("13:10", 41))

        val result = EnergyCurve.build(garmin, own, endOfDay, utc)

        assertThat(result.source).isEqualTo(CurveSource.MIXED)
        assertThat(result.line).containsExactly(p("00:00", 90), p("03:00", 95), p("06:30", 99), p("08:15", 75), p("09:30", 66), p("13:10", 41))
    }

    @Test
    fun `a coarse curve without own samples is Garmin's points as they are`() {
        val garmin = listOf(p("00:00", 90), p("06:30", 99), p("12:00", 50))

        val result = EnergyCurve.build(garmin, emptyList(), endOfDay, utc)

        assertThat(result.source).isEqualTo(CurveSource.MIXED)
        assertThat(result.line).isEqualTo(garmin)
    }

    @Test
    fun `two Garmin points are never fine, and a median gap over an hour is coarse`() {
        assertThat(EnergyCurve.build(every(15, "06:00", "06:15"), emptyList(), endOfDay, utc).source).isEqualTo(CurveSource.MIXED)
        val sparse = listOf(p("06:00", 90), p("07:10", 85), p("08:20", 80), p("09:30", 75))
        assertThat(EnergyCurve.build(sparse, listOf(p("09:00", 70)), endOfDay, utc).line).describedAs("coarse: own from 09:00").isEqualTo(
            listOf(p("06:00", 90), p("07:10", 85), p("08:20", 80), p("09:00", 70)),
        )
        val borderline = listOf(p("06:00", 90), p("07:00", 85), p("08:00", 80), p("09:00", 75))
        assertThat(EnergyCurve.build(borderline, emptyList(), endOfDay, utc).source).describedAs("a median gap of exactly 60 minutes is fine").isEqualTo(CurveSource.GARMIN)
    }

    @Test
    fun `one point per quarter hour at most, the last of the slot`() {
        val own = every(1, "09:00", "10:00") { it }

        val result = EnergyCurve.build(emptyList(), own, endOfDay, utc)

        assertThat(result.points.map { it.at }).containsExactly(at("09:14"), at("09:29"), at("09:44"), at("09:59"), at("10:00"))
        assertThat(result.line).hasSize(61)
    }

    @Test
    fun `a value outside 0 to 100 and a point after now are ignored`() {
        val own = listOf(p("09:00", 120), p("09:05", -1), p("09:10", 55), p("09:20", 101), p("11:00", 40))

        val result = EnergyCurve.build(emptyList(), own, at("10:00"), utc)

        assertThat(result.line).containsExactly(p("09:10", 55))
        assertThat(EnergyCurve.build(listOf(p("09:00", 0), p("09:10", 100)), emptyList(), endOfDay, utc).line).describedAs("0 and 100 are valid").hasSize(2)
    }

    @Test
    fun `no points at all is an empty line without a source`() {
        val result = EnergyCurve.build(emptyList(), emptyList(), endOfDay, utc)

        assertThat(result.source).isNull()
        assertThat(result.line).isEmpty()
        assertThat(result.points).isEmpty()
        assertThat(result.now).isNull()
    }

    // ------------------------------------------------------------------------------------------------ EB2

    /** One world: the inputs plus what the independent oracle says about them. */
    private class World(val garmin: List<CurvePoint>, val own: List<CurvePoint>, val asOf: Instant, val zone: ZoneId)

    private fun randomWorld(random: Random): World {
        val zone = if (random.nextBoolean()) ZoneId.of("Europe/Amsterdam") else ZoneOffset.UTC
        val date = listOf(LocalDate.parse("2026-12-07"), LocalDate.parse("2026-03-29"), LocalDate.parse("2026-10-25"))[random.nextInt(3)]
        val start = date.atStartOfDay(zone).toInstant()
        val dayMinutes = Duration.between(start, date.plusDays(1).atStartOfDay(zone).toInstant()).toMinutes().toInt()
        fun level(): Int = when (random.nextInt(12)) {
            0 -> random.nextInt(101, 200)
            1 -> -random.nextInt(1, 50)
            else -> random.nextInt(0, 101)
        }
        fun points(count: Int, step: Int?): List<CurvePoint> = List(count) { i ->
            val minute = if (step != null) (i * step + random.nextInt(0, 4)) % dayMinutes else random.nextInt(0, dayMinutes)
            CurvePoint(start.plusSeconds(minute * 60L + random.nextInt(0, 60)), level())
        }
        val garmin = when (random.nextInt(4)) {
            0 -> emptyList()
            1 -> points(random.nextInt(1, 6), step = random.nextInt(60, 400))
            else -> points(random.nextInt(3, 96), step = random.nextInt(5, 61))
        }
        val own = if (random.nextInt(3) == 0) emptyList() else points(random.nextInt(1, 70), step = null)
        val asOf = start.plusSeconds(random.nextLong(dayMinutes * 60L / 2, dayMinutes * 60L))
        return World(garmin.shuffled(random), own.shuffled(random), asOf, zone)
    }

    private fun slotKey(at: Instant, zone: ZoneId): Triple<LocalDate, Int, Int> {
        val z = ZonedDateTime.ofInstant(at, zone)
        return Triple(z.toLocalDate(), z.hour, z.minute / 15)
    }

    @Test
    fun `EB2 the curve is in time order with at most one point per quarter hour, levels 0 to 100, the source and now as section 3_6 says`() {
        val random = Random(34)
        var fine = 0
        var coarse = 0
        var empty = 0
        var ownAppended = 0
        var ownOlderThanFineGarmin = 0
        var outOfRangeSeen = 0
        var coarseNightFromGarmin = 0
        var firstOwnSet = 0
        var coarseWithoutOwn = 0

        repeat(2_000) {
            val w = randomWorld(random)
            val result = EnergyCurve.build(w.garmin, w.own, w.asOf, w.zone)

            // Oracle: the valid points of each source, written without the production helpers.
            fun valid(points: List<CurvePoint>) =
                points.filter { it.level in 0..100 && it.at <= w.asOf }.sortedBy { it.at }.groupBy { it.at }.values.map { sameInstant -> sameInstant.last() }
            val g = valid(w.garmin)
            val o = valid(w.own)
            if ((w.garmin + w.own).any { it.level !in 0..100 }) outOfRangeSeen++
            val gaps = (1 until g.size).map { Duration.between(g[it - 1].at, g[it].at).toSeconds() }.sorted()
            val medianSeconds = when {
                gaps.isEmpty() -> Double.MAX_VALUE
                gaps.size % 2 == 1 -> gaps[gaps.size / 2].toDouble()
                else -> (gaps[gaps.size / 2 - 1] + gaps[gaps.size / 2]) / 2.0
            }
            val isFine = g.size >= 3 && medianSeconds <= 3600.0

            val line = result.line
            // Every level 0..100, strictly increasing time, nothing after now.
            assertThat(line).allSatisfy { assertThat(it.level).isBetween(0, 100) }
            assertThat(line.zipWithNext().all { (a, b) -> a.at < b.at }).describedAs("time order of the line").isTrue()
            assertThat(line.all { it.at <= w.asOf }).isTrue()
            assertThat(result.points.zipWithNext().all { (a, b) -> a.at < b.at }).describedAs("time order of the display series").isTrue()
            assertThat(result.points.map { slotKey(it.at, w.zone) }).describedAs("one point per slot").doesNotHaveDuplicates()
            assertThat(result.points.size).isLessThanOrEqualTo(96)
            // Display: exactly the last line point of each slot.
            val expectedDisplay = line.groupBy { slotKey(it.at, w.zone) }.values.map { slot -> slot.maxBy { it.at } }.sortedBy { it.at }
            assertThat(result.points).isEqualTo(expectedDisplay)
            // Every point is a valid input point.
            assertThat(line).allSatisfy { assertThat(g + o).contains(it) }

            // firstOwnAt: null iff a fine (Garmin) line or no own point in the line; else the earliest own point the line kept.
            val ownKept = line.filter { it in o }
            if (isFine || ownKept.isEmpty()) {
                assertThat(result.firstOwnAt).describedAs("firstOwnAt of a Garmin line or a line without own points").isNull()
                if (!isFine && line.isNotEmpty()) coarseWithoutOwn++
            } else {
                assertThat(result.firstOwnAt).isEqualTo(ownKept.minOf { it.at })
                firstOwnSet++
            }
            // now = last point; source per the rule.
            assertThat(result.now).isEqualTo(line.lastOrNull())
            assertThat(result.points.lastOrNull()).isEqualTo(line.lastOrNull())
            when {
                line.isEmpty() -> {
                    empty++
                    assertThat(result.source).isNull()
                    assertThat(g + o).isEmpty()
                }
                isFine -> {
                    fine++
                    assertThat(result.source).isEqualTo(CurveSource.GARMIN)
                    // With fine G: all of G, and no own point older than the last G point.
                    val lastG = g.last()
                    assertThat(line.filter { it in g }).isEqualTo(g)
                    val ownInLine = line.filter { it !in g }
                    assertThat(ownInLine.size).isLessThanOrEqualTo(1)
                    assertThat(ownInLine).allSatisfy { assertThat(it.at).isAfterOrEqualTo(lastG.at.plusSeconds(300)) }
                    val newest = o.lastOrNull()
                    if (newest != null && newest.at >= lastG.at.plusSeconds(300)) {
                        ownAppended++
                        assertThat(ownInLine).containsExactly(newest)
                    } else {
                        assertThat(ownInLine).isEmpty()
                    }
                    if (o.any { it.at < lastG.at }) ownOlderThanFineGarmin++
                }
                else -> {
                    coarse++
                    assertThat(result.source).isEqualTo(CurveSource.MIXED)
                    // Own samples all in; Garmin only before the first own sample.
                    assertThat(line.filter { it in o }).isEqualTo(o)
                    val firstOwn = o.firstOrNull()
                    val garminInLine = line.filter { it in g && it !in o }
                    assertThat(garminInLine).isEqualTo(if (firstOwn == null) g else g.filter { it.at < firstOwn.at })
                    if (firstOwn != null && garminInLine.isNotEmpty()) coarseNightFromGarmin++
                }
            }
        }

        // Non-vacuity: every branch of the rule, the append, the drop, the out-of-range filter and an empty day were exercised.
        assertThat(fine).describedAs("worlds with a fine Garmin curve").isGreaterThan(100)
        assertThat(coarse).describedAs("worlds with a coarse Garmin curve").isGreaterThan(100)
        assertThat(empty).describedAs("worlds without any point").isGreaterThan(10)
        assertThat(ownAppended).describedAs("fine worlds where the newest own point was appended").isGreaterThan(50)
        assertThat(ownOlderThanFineGarmin).describedAs("fine worlds with an own point older than Garmin's last").isGreaterThan(50)
        assertThat(outOfRangeSeen).describedAs("worlds with a value outside 0..100").isGreaterThan(100)
        assertThat(coarseNightFromGarmin).describedAs("coarse worlds with a Garmin night before own samples").isGreaterThan(50)
        assertThat(firstOwnSet).describedAs("worlds with a firstOwnAt").isGreaterThan(100)
        assertThat(coarseWithoutOwn).describedAs("coarse worlds without an own point (firstOwnAt null)").isGreaterThan(10)
    }
}
