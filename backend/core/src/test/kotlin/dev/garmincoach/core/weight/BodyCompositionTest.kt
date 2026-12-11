package dev.garmincoach.core.weight

import dev.garmincoach.core.planner.WeightDirection
import dev.garmincoach.core.port.WeightReading
import dev.garmincoach.core.port.WeightSource
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.nextDown

/** ADR 0036 sections 2-4: the composition days, the verdict on 28-day slopes, the grip, and the course table. */
class BodyCompositionTest {
    private val today = LocalDate.parse("2026-12-07")
    private val close = Offset.offset(1e-6)

    private fun at(date: LocalDate, time: String) = date.atTime(LocalTime.parse(time)).toInstant(ZoneOffset.UTC) as Instant

    /** A Garmin reading [back] days before today whose fat mass and muscle mass are given in kg (the percentage and grams follow). */
    private fun garmin(back: Long, weightKg: Double, fatKg: Double, muscleKg: Double, time: String = "07:00"): WeightReading {
        val date = today.minusDays(back)
        return WeightReading(at(date, time), date, weightKg, WeightSource.GARMIN, fatKg / weightKg * 100.0, muscleKg * 1000.0)
    }

    /** Fourteen composition days, every 2 days from 26 days back to today, each series a straight line with the given kg per week. */
    private fun line(fatPerWeek: Double, leanPerWeek: Double, musclePerWeek: Double = 0.0): List<WeightReading> =
        (0L..26L step 2).map { back ->
            val fat = 25.0 - fatPerWeek / 7 * back
            val lean = 65.0 - leanPerWeek / 7 * back
            garmin(back, fat + lean, fat, 38.0 - musclePerWeek / 7 * back)
        }

    private fun verdictOf(fat: Double, lean: Double, muscle: Double = 0.0) = BodyComposition.compute(line(fat, lean, muscle), today, null)?.verdict

    @Test
    fun `each verdict code comes from the series built for it`() {
        assertThat(verdictOf(0.0, 0.5)).isEqualTo(CompositionVerdict.GAIN_MOSTLY_LEAN)
        assertThat(verdictOf(0.25, 0.25)).isEqualTo(CompositionVerdict.GAIN_MIXED)
        assertThat(verdictOf(0.5, 0.0)).isEqualTo(CompositionVerdict.GAIN_MOSTLY_FAT)
        assertThat(verdictOf(-0.5, 0.0)).isEqualTo(CompositionVerdict.LOSS_MOSTLY_FAT)
        assertThat(verdictOf(-0.25, -0.25)).isEqualTo(CompositionVerdict.LOSS_MIXED)
        assertThat(verdictOf(0.0, -0.5)).isEqualTo(CompositionVerdict.LOSS_MOSTLY_LEAN)
        assertThat(verdictOf(0.0, 0.0)).isEqualTo(CompositionVerdict.STEADY)
        assertThat(verdictOf(-0.3, 0.3)).isEqualTo(CompositionVerdict.STEADY_FAT_DOWN)
        assertThat(verdictOf(0.3, -0.3)).isEqualTo(CompositionVerdict.STEADY_FAT_UP)
    }

    @Test
    fun `a clear verdict carries the latest day and the slopes in kg per week`() {
        val c = checkNotNull(BodyComposition.compute(line(0.25, 0.25, 0.1), today, WeightDirection.LOSE))

        assertThat(c.latestDate).isEqualTo(today)
        assertThat(c.fatKg).isCloseTo(25.0, close)
        assertThat(c.fatPct).isCloseTo(25.0 / 90.0 * 100, close)
        assertThat(c.muscleKg).isCloseTo(38.0, close)
        assertThat(checkNotNull(c.fatChangePerWeekKg)).isCloseTo(0.25, close)
        assertThat(checkNotNull(c.leanChangePerWeekKg)).isCloseTo(0.25, close)
        assertThat(checkNotNull(c.muscleChangePerWeekKg)).isCloseTo(0.1, close)
        assertThat(c.course).isEqualTo(CompositionCourse.DIFFERS)
    }

    @Test
    fun `the steady threshold is exactly 0,1 kg a week, below it weight is steady and at it the weight moves`() {
        val below = 0.1.nextDown()
        assertThat(BodyComposition.verdict(below, 0.0, below)).isEqualTo(CompositionVerdict.STEADY)
        assertThat(BodyComposition.verdict(below, 0.1, -0.1)).isEqualTo(CompositionVerdict.STEADY_FAT_UP)
        assertThat(BodyComposition.verdict(below, below, 0.0)).isEqualTo(CompositionVerdict.STEADY)
        assertThat(BodyComposition.verdict(-below, -0.1, 0.1)).isEqualTo(CompositionVerdict.STEADY_FAT_DOWN)
        assertThat(BodyComposition.verdict(-below, -below, 0.0)).isEqualTo(CompositionVerdict.STEADY)
        // weight at exactly 0.1 is moving: the fat share decides
        assertThat(BodyComposition.verdict(0.1, 0.1, 0.0)).isEqualTo(CompositionVerdict.GAIN_MOSTLY_FAT)
        assertThat(BodyComposition.verdict(-0.1, -0.1, 0.0)).isEqualTo(CompositionVerdict.LOSS_MOSTLY_FAT)
    }

    @Test
    fun `the fat share is mostly fat at exactly 0,75 and mostly lean at exactly 0,25, in between mixed`() {
        assertThat(BodyComposition.verdict(1.0, 0.75, 0.25)).isEqualTo(CompositionVerdict.GAIN_MOSTLY_FAT)
        assertThat(BodyComposition.verdict(1.0, 0.7499, 0.2501)).isEqualTo(CompositionVerdict.GAIN_MIXED)
        assertThat(BodyComposition.verdict(1.0, 0.25, 0.75)).isEqualTo(CompositionVerdict.GAIN_MOSTLY_LEAN)
        assertThat(BodyComposition.verdict(1.0, 0.2501, 0.7499)).isEqualTo(CompositionVerdict.GAIN_MIXED)
        assertThat(BodyComposition.verdict(-1.0, -0.75, -0.25)).isEqualTo(CompositionVerdict.LOSS_MOSTLY_FAT)
        assertThat(BodyComposition.verdict(-1.0, -0.25, -0.75)).isEqualTo(CompositionVerdict.LOSS_MOSTLY_LEAN)
    }

    @Test
    fun `a share beyond 1 or below 0 is mostly fat or mostly lean (the other part moves the other way)`() {
        assertThat(BodyComposition.verdict(0.5, 0.75, -0.25)).isEqualTo(CompositionVerdict.GAIN_MOSTLY_FAT)
        assertThat(BodyComposition.verdict(0.5, -0.25, 0.75)).isEqualTo(CompositionVerdict.GAIN_MOSTLY_LEAN)
        assertThat(BodyComposition.verdict(-0.5, 0.25, -0.75)).isEqualTo(CompositionVerdict.LOSS_MOSTLY_LEAN)
    }

    @Test
    fun `fat plus lean at exactly 0,1 is judged, below it and with another sign than the weight the lines do not agree (UNCLEAR)`() {
        assertThat(BodyComposition.verdict(0.2, 0.05, 0.05)).isEqualTo(CompositionVerdict.GAIN_MIXED)
        assertThat(BodyComposition.verdict(0.2, 0.05, 0.0499)).isEqualTo(CompositionVerdict.UNCLEAR)
        assertThat(BodyComposition.verdict(0.3, 0.1, -0.5)).isEqualTo(CompositionVerdict.UNCLEAR)
        assertThat(BodyComposition.verdict(-0.3, -0.1, 0.5)).isEqualTo(CompositionVerdict.UNCLEAR)
    }

    @Test
    fun `scatter in the fat series alone makes the verdict UNCLEAR and hides all three changes`() {
        // weight and muscle lines are straight; fat swings 3 kg up and down with lean taking the opposite swing
        val readings = (0L..26L step 2).mapIndexed { i, back ->
            val swing = if (i % 2 == 0) 1.5 else -1.5
            garmin(back, 90.0 - 0.05 * back, 25.0 + swing, 38.0)
        }

        val c = checkNotNull(BodyComposition.compute(readings, today, WeightDirection.LOSE))

        assertThat(c.verdict).isEqualTo(CompositionVerdict.UNCLEAR)
        assertThat(c.fatChangePerWeekKg).isNull()
        assertThat(c.leanChangePerWeekKg).isNull()
        assertThat(c.muscleChangePerWeekKg).isNull()
        assertThat(c.course).isNull()
    }

    @Test
    fun `scatter in the muscle series alone makes the verdict UNCLEAR`() {
        val readings = (0L..26L step 2).mapIndexed { i, back -> garmin(back, 90.0, 25.0, if (i % 2 == 0) 39.0 else 37.0) }

        assertThat(checkNotNull(BodyComposition.compute(readings, today, null)).verdict).isEqualTo(CompositionVerdict.UNCLEAR)
    }

    @Test
    fun `scatter in the weight series alone makes the verdict UNCLEAR`() {
        // the weight swings 6 kg while fat mass and muscle stay on straight lines
        val readings = (0L..26L step 2).mapIndexed { i, back -> garmin(back, if (i % 2 == 0) 93.0 else 87.0, 25.0, 38.0) }

        assertThat(checkNotNull(BodyComposition.compute(readings, today, null)).verdict).isEqualTo(CompositionVerdict.UNCLEAR)
    }

    @Test
    fun `fewer than four composition days or a span under 14 days is UNCLEAR, with the latest day still shown`() {
        val three = listOf(garmin(27, 90.0, 25.0, 38.0), garmin(14, 90.1, 25.1, 38.0), garmin(0, 90.2, 25.2, 38.0))
        val shortSpan = listOf(garmin(12, 90.0, 25.0, 38.0), garmin(8, 90.0, 25.0, 38.0), garmin(4, 90.0, 25.0, 38.0), garmin(0, 90.0, 25.0, 38.0))

        val a = checkNotNull(BodyComposition.compute(three, today, WeightDirection.HOLD))
        val b = checkNotNull(BodyComposition.compute(shortSpan, today, WeightDirection.HOLD))

        assertThat(a.verdict).isEqualTo(CompositionVerdict.UNCLEAR)
        assertThat(b.verdict).isEqualTo(CompositionVerdict.UNCLEAR)
        assertThat(a.course).isNull()
        assertThat(a.latestDate).isEqualTo(today)
        assertThat(a.fatKg).isCloseTo(25.2, close)
    }

    // ---------------------------------------------------------------------------------------------- ADR 0037: points, water, lines

    private fun withWater(r: WeightReading, water: Double?) = r.copy(waterPct = water)

    @Test
    fun `points hold every composition day oldest first, water from the same reading, a null water kept`() {
        val rows = line(-0.25, -0.25).mapIndexed { i, r -> withWater(r, if (i == 3) null else 55.0 + i) }

        val c = checkNotNull(BodyComposition.compute(rows.reversed(), today, null))

        assertThat(c.points).hasSize(14)
        assertThat(c.points.map { it.date }).isSorted()
        assertThat(c.points.first().date).isEqualTo(today.minusDays(26))
        assertThat(c.points.last().date).isEqualTo(today)
        assertThat(c.points.map { it.waterPct }).containsExactly(*(0 until 14).map { if (it == 3) null else 55.0 + it }.reversed().toTypedArray())
        assertThat(c.points.last().fatKg).isCloseTo(c.fatKg, close)
        assertThat(c.points.last().muscleKg).isCloseTo(c.muscleKg, close)
    }

    @Test
    fun `waterPct is the latest composition day's own reading, a later reading with water does not replace a null`() {
        val noWater = garmin(0, 90.0, 24.0, 38.0, time = "07:00")
        val laterWithWater = WeightReading(at(today, "18:00"), today, 91.5, WeightSource.GARMIN, waterPct = 56.0)
        val onlyWater = checkNotNull(BodyComposition.compute(listOf(withWater(noWater, 55.2)), today, null))
        val replaced = checkNotNull(BodyComposition.compute(listOf(noWater, laterWithWater), today, null))

        assertThat(onlyWater.waterPct).isEqualTo(55.2)
        assertThat(replaced.waterPct).isNull()
        assertThat(replaced.points.single().waterPct).isNull()
    }

    @Test
    fun `the lines exist exactly when the verdict is clear and carry fromKg and toKg from the intercept and slope`() {
        val clear = checkNotNull(BodyComposition.compute(line(-0.25, -0.25, 0.1), today, null))
        val fat = checkNotNull(clear.fatLine)
        val muscle = checkNotNull(clear.muscleLine)

        assertThat(fat.fromDate).isEqualTo(today.minusDays(26))
        assertThat(fat.toDate).isEqualTo(today)
        assertThat(fat.fromKg).describedAs("the series is exactly a line: 25 + 0.25/7 * 26").isCloseTo(25.0 + 0.25 / 7 * 26, close)
        assertThat(fat.toKg).isCloseTo(25.0, close)
        val days = 26.0
        assertThat((fat.toKg - fat.fromKg) / days * 7).isCloseTo(checkNotNull(clear.fatChangePerWeekKg), close)
        assertThat((muscle.toKg - muscle.fromKg) / days * 7).isCloseTo(checkNotNull(clear.muscleChangePerWeekKg), close)

        val unclear = checkNotNull(BodyComposition.compute(line(-0.25, -0.25).take(3), today, null))
        assertThat(unclear.verdict).isEqualTo(CompositionVerdict.UNCLEAR)
        assertThat(unclear.fatLine).isNull()
        assertThat(unclear.muscleLine).isNull()
        assertThat(unclear.points).hasSize(3)
    }

    @Test
    fun `an unclear verdict has no line even when the slope itself exists (three days over 20 days, no grip)`() {
        val rows = listOf(garmin(20, 90.0, 25.0, 38.0), garmin(10, 90.2, 25.1, 38.0), garmin(0, 90.4, 25.2, 38.0))

        val c = checkNotNull(BodyComposition.compute(rows, today, null))

        assertThat(c.verdict).isEqualTo(CompositionVerdict.UNCLEAR)
        assertThat(c.fatChangePerWeekKg).isNull()
        assertThat(c.fatLine).describedAs("the chart never draws a line the readout does not state (S4)").isNull()
        assertThat(c.muscleLine).isNull()
    }

    @Test
    fun `a line ends on the last composition day of the window, not on today`() {
        val rows = line(-0.25, -0.25).filter { it.date != today }

        val c = checkNotNull(BodyComposition.compute(rows, today, null))

        assertThat(c.latestDate).isEqualTo(today.minusDays(2))
        assertThat(checkNotNull(c.fatLine).toDate).isEqualTo(today.minusDays(2))
    }

    @Test
    fun `a manual reading never counts, even on a day without a Garmin reading`() {
        val manual = WeightReading(at(today, "07:00"), today, 91.0, WeightSource.MANUAL, 25.0, 38000.0)

        assertThat(BodyComposition.compute(listOf(manual), today, null)).isNull()
    }

    @Test
    fun `a later Garmin reading without composition does not hide an earlier one with it on the same day`() {
        val withComposition = garmin(0, 90.0, 24.0, 38.0, time = "07:00")
        val later = WeightReading(at(today, "18:00"), today, 91.5, WeightSource.GARMIN)

        val c = checkNotNull(BodyComposition.compute(listOf(withComposition, later), today, null))

        assertThat(c.latestDate).isEqualTo(today)
        assertThat(c.fatKg).isCloseTo(24.0, close)
        assertThat(c.muscleKg).isCloseTo(38.0, close)
    }

    @Test
    fun `of two Garmin readings with composition on a day the later one stands for it, weight fat and lean from the same reading`() {
        val c = checkNotNull(BodyComposition.compute(listOf(garmin(0, 90.0, 24.0, 38.0, "07:00"), garmin(0, 91.0, 26.0, 39.0, "08:00")), today, null))

        assertThat(c.fatKg).isCloseTo(26.0, close)
        assertThat(c.muscleKg).isCloseTo(39.0, close)
    }

    @Test
    fun `no composition day in the last 90 days is null, the 90th day back still counts`() {
        assertThat(BodyComposition.compute(listOf(garmin(90, 90.0, 25.0, 38.0)), today, null)).isNull()
        assertThat(BodyComposition.compute(listOf(garmin(89, 90.0, 25.0, 38.0)), today, null)?.latestDate).isEqualTo(today.minusDays(89))
        assertThat(BodyComposition.compute(emptyList(), today, null)).isNull()
    }

    @Test
    fun `a composition day only in an old part of the window gives a latest day but no verdict`() {
        val c = checkNotNull(BodyComposition.compute((60L..80L step 4).map { garmin(it, 90.0, 25.0, 38.0) }, today, WeightDirection.LOSE))

        assertThat(c.latestDate).isEqualTo(today.minusDays(60))
        assertThat(c.verdict).isEqualTo(CompositionVerdict.UNCLEAR)
        assertThat(c.course).isNull()
    }

    @Test
    fun `readings after today are ignored`() {
        val tomorrow = today.plusDays(1)
        val future = WeightReading(at(tomorrow, "07:00"), tomorrow, 90.0, WeightSource.GARMIN, 25.0, 38000.0)

        assertThat(BodyComposition.compute(listOf(future), today, null)).isNull()
        assertThat(checkNotNull(BodyComposition.compute(listOf(garmin(3, 90.0, 24.0, 38.0), future), today, null)).latestDate).isEqualTo(today.minusDays(3))
    }

    @Test
    fun `without a direction there is no course, with one a clear verdict has one`() {
        assertThat(checkNotNull(BodyComposition.compute(line(0.25, 0.25), today, null)).course).isNull()
        assertThat(checkNotNull(BodyComposition.compute(line(0.25, 0.25), today, WeightDirection.GAIN)).course).isEqualTo(CompositionCourse.FITS)
    }

    @Test
    fun `the course table, cell by cell, for all 10 verdicts and the 3 directions plus none`() {
        val f = CompositionCourse.FITS
        val p = CompositionCourse.PARTLY
        val d = CompositionCourse.DIFFERS
        val table = mapOf(
            CompositionVerdict.GAIN_MOSTLY_LEAN to listOf(d, p, f),
            CompositionVerdict.GAIN_MIXED to listOf(d, d, f),
            CompositionVerdict.GAIN_MOSTLY_FAT to listOf(d, d, p),
            CompositionVerdict.LOSS_MOSTLY_FAT to listOf(f, p, d),
            CompositionVerdict.LOSS_MIXED to listOf(f, p, d),
            CompositionVerdict.LOSS_MOSTLY_LEAN to listOf(p, p, d),
            CompositionVerdict.STEADY to listOf(d, f, d),
            CompositionVerdict.STEADY_FAT_DOWN to listOf(p, f, p),
            CompositionVerdict.STEADY_FAT_UP to listOf(d, p, d),
            CompositionVerdict.UNCLEAR to listOf(null, null, null),
        )
        assertThat(table.keys).containsExactlyInAnyOrder(*CompositionVerdict.entries.toTypedArray())
        for ((verdict, cells) in table) {
            assertThat(BodyComposition.course(verdict, WeightDirection.LOSE)).describedAs("$verdict LOSE").isEqualTo(cells[0])
            assertThat(BodyComposition.course(verdict, WeightDirection.HOLD)).describedAs("$verdict HOLD").isEqualTo(cells[1])
            assertThat(BodyComposition.course(verdict, WeightDirection.GAIN)).describedAs("$verdict GAIN").isEqualTo(cells[2])
            assertThat(BodyComposition.course(verdict, null)).describedAs("$verdict none").isNull()
        }
    }
}
