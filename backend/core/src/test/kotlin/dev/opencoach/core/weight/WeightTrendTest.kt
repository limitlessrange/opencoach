package dev.opencoach.core.weight

import dev.opencoach.core.weight.port.WeightReading
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class WeightTrendTest {
    private val today = LocalDate.parse("2026-11-29")
    private val close = Offset.offset(1e-9)

    private fun day(offsetFromToday: Long) = today.plusDays(offsetFromToday)

    private fun reading(offsetFromToday: Long, kg: Double, time: LocalTime = LocalTime.of(7, 0)) =
        WeightReading(day(offsetFromToday).atTime(time).toInstant(ZoneOffset.UTC), day(offsetFromToday), kg)

    /** [garminGoalGrams] is in grams: the official spec's goal unit, while weigh-ins are kg (ADR 0021 R1). */
    private fun compute(vararg readings: WeightReading, garminGoalGrams: Double? = null, profileGoal: Double? = null) =
        WeightTrend.compute(readings.toList(), today, garminGoalGrams, profileGoal)

    @Test
    fun `no readings gives null scalars and no points`() {
        val result = compute()

        assertThat(result).isEqualTo(WeightTrendResult(null, null, null, null, NoTrend.FEW, null, null, null, emptyList()))
    }

    @Test
    fun `fewer than three daily values in the week means no average`() {
        val result = compute(reading(0, 84.0), reading(-1, 84.2))

        assertThat(result.avg7Kg).isNull()
        assertThat(result.points.map { it.avg7Kg }).containsOnlyNulls()
        assertThat(result.latestKg).isEqualTo(84.0)
        assertThat(result.latestDate).isEqualTo(today)
    }

    @Test
    fun `three daily values in the week are enough for an average`() {
        val result = compute(reading(0, 84.0), reading(-3, 85.0), reading(-6, 86.0))

        assertThat(result.avg7Kg).isCloseTo(85.0, close)
    }

    @Test
    fun `a value seven days back is outside the window of today`() {
        val result = compute(reading(0, 84.0), reading(-1, 84.0), reading(-7, 90.0))

        assertThat(result.avg7Kg).isNull() // only two values inside today-6..today
    }

    @Test
    fun `two entries on the same day, the latest one is the daily value and the earlier one does not count`() {
        val result = compute(
            reading(0, 90.0, LocalTime.of(6, 30)),
            reading(0, 84.0, LocalTime.of(19, 10)),
            reading(-1, 84.0),
            reading(-2, 84.0),
        )

        assertThat(result.latestKg).isEqualTo(84.0)
        assertThat(result.avg7Kg).isCloseTo(84.0, close)
        assertThat(result.points.last().kg).isEqualTo(84.0)
        assertThat(result.points).hasSize(3)
    }

    @Test
    fun `the latest entry wins by time, not by the order of the list`() {
        val late = reading(0, 84.0, LocalTime.of(19, 0))
        val early = reading(0, 90.0, LocalTime.of(6, 0))

        assertThat(WeightTrend.compute(listOf(late, early), today, null, null).latestKg).isEqualTo(84.0)
        assertThat(WeightTrend.compute(listOf(early, late), today, null, null).latestKg).isEqualTo(84.0)
    }

    // ADR 0022 F24.4 replaced "(avg7 today - avg7 28 days ago) / 4" (and its two null cases) by the slope of the last 28 days.

    @Test
    fun `change per week is the slope through the weigh-ins of the last 28 days times 7, so a weekly weigher sees one`() {
        val weekly = listOf(0L, -7L, -14L, -21L).map { reading(it, 84.0 - 0.05 * it) }

        val result = WeightTrend.compute(weekly, today, null, null)

        assertThat(result.avg7Kg).describedAs("one weigh-in a week has no 7-day average").isNull()
        assertThat(result.changePerWeekKg).isCloseTo(-0.35, Offset.offset(1e-9))
    }

    @Test
    fun `change per week is the Theil-Sen slope, one outlier barely moves it`() {
        val daily = (0L..27L).map { reading(-it, 84.0 + 0.02 * it) }
        val outlier = daily.map { if (it.date == day(0)) it.copy(weightKg = it.weightKg + 2.0) else it }

        assertThat(WeightTrend.compute(daily, today, null, null).changePerWeekKg).isCloseTo(-0.14, Offset.offset(1e-9))
        assertThat(WeightTrend.compute(outlier, today, null, null).changePerWeekKg).isCloseTo(-0.14, Offset.offset(0.01))
    }

    @Test
    fun `change per week is null without a slope, weigh-ins under 14 days apart or older than the 28 days`() {
        val recent = listOf(0L, -1L, -2L, -13L).map { reading(it, 84.0) }
        val old = listOf(-28L, -29L, -30L).map { reading(it, 85.4) }

        val result = WeightTrend.compute(recent + old, today, null, null)

        assertThat(result.avg7Kg).isNotNull()
        assertThat(result.changePerWeekKg).isNull()
    }

    @Test
    fun `F24 8 3 change per week is null unless the grip of its window is OK, SPARSE and NOISY show none`() {
        // two weigh-ins 14 days apart: a line, but grip SPARSE (before F24.8 this showed -0.7)
        assertThat(WeightTrend.compute(listOf(reading(0, 84.0), reading(-14, 85.4)), today, null, null).changePerWeekKg).isNull()
        // a two-weekly weigher: three days, SPARSE
        assertThat(WeightTrend.compute(listOf(0L, -13L, -26L).map { reading(it, 84.0 - 0.05 * it) }, today, null, null).changePerWeekKg).isNull()
        // scatter: NOISY
        val scatter = (0L..18L step 2).mapIndexed { i, back -> reading(-back, if (i % 2 == 0) 86.25 else 81.75) }
        assertThat(WeightTrend.compute(scatter, today, null, null).changePerWeekKg).isNull()
    }

    private fun noTrend(vararg backToKg: Pair<Long, Double>) =
        WeightTrend.compute(backToKg.map { (back, kg) -> reading(-back, kg) }, today, null, null).noTrend

    @Test
    fun `F24 10 fewer than four weigh-in days in the 28 days is FEW, whatever their spread`() {
        assertThat(noTrend(0L to 84.0, 13L to 84.0, 27L to 84.0)).isEqualTo(NoTrend.FEW)
        assertThat(noTrend(0L to 84.0, 1L to 84.0, 2L to 84.0, 28L to 84.0)).describedAs("the fourth is outside the window").isEqualTo(NoTrend.FEW)
    }

    @Test
    fun `F24 10 enough days over too short a period is SHORT, with or without a line`() {
        assertThat(noTrend(0L to 84.0, 1L to 84.0, 2L to 84.0, 13L to 84.0)).describedAs("13 days apart: no line").isEqualTo(NoTrend.SHORT)
        assertThat(noTrend(0L to 84.0, 5L to 84.0, 11L to 84.0, 17L to 84.0)).describedAs("a line, 362 kcal without scatter").isEqualTo(NoTrend.SHORT)
    }

    @Test
    fun `F24 10 scatter over too short a period is still SHORT, seven weigh-ins in 15 days`() {
        // Residual SD 0.65, above the 0.6 floor, so the grip is NOISY; but the same days without scatter (359 kcal) would show no trend either.
        val readings = listOf(0L to 80.0, 3L to 80.65, 5L to 79.35, 8L to 80.65, 10L to 79.35, 12L to 80.65, 15L to 80.0)
        assertThat(WeightSlopes.through(today, readings.associate { (back, kg) -> day(-back) to kg }).grip).isEqualTo(WeightGrip.NOISY)

        assertThat(noTrend(*readings.toTypedArray())).isEqualTo(NoTrend.SHORT)
        assertThat(noTrend(*readings.map { (back, kg) -> back + 1 to kg }.toTypedArray(), 0L to 80.0)).describedAs("one more weigh-in, a day later").isNull()
    }

    @Test
    fun `F24 10 scatter over a long enough period is NOISY, and a trend has no reason`() {
        assertThat(noTrend(0L to 86.25, 7L to 81.75, 14L to 86.25, 21L to 81.75)).isEqualTo(NoTrend.NOISY)
        assertThat(noTrend(0L to 82.0, 7L to 78.0, 14L to 82.0, 18L to 78.0)).describedAs("336 kcal without scatter, just under the limit").isEqualTo(NoTrend.NOISY)
        assertThat(noTrend(0L to 84.0, 7L to 84.0, 14L to 84.0, 21L to 84.0)).isNull()
    }

    @Test
    fun `F24 10 there is a reason exactly when there is no change per week`() {
        val random = java.util.Random(24)
        val seen = mutableSetOf<NoTrend?>()
        repeat(2000) {
            val days = (0L..29L).shuffled(random).take(random.nextInt(12))
            val scatter = random.nextDouble() * 3
            val result = WeightTrend.compute(days.map { reading(-it, 84.0 + scatter * random.nextGaussian()) }, today, null, null)
            assertThat(result.noTrend == null).describedAs("days $days").isEqualTo(result.changePerWeekKg != null)
            seen += result.noTrend
        }
        assertThat(seen).containsExactlyInAnyOrder(null, NoTrend.FEW, NoTrend.SHORT, NoTrend.NOISY)
    }

    @Test
    fun `points are the last 90 days with a weigh-in, oldest first, each with the average of its own week`() {
        val readings = (0L..120L).map { reading(-it, 84.0 + it * 0.01) }

        val result = WeightTrend.compute(readings, today, null, null)

        assertThat(result.points).hasSize(90)
        assertThat(result.points.first().date).isEqualTo(day(-89))
        assertThat(result.points.last().date).isEqualTo(today)
        assertThat(result.points.map { it.date }).isSorted()
        // the oldest point still has its full week behind it, from the readings before the 90 days
        assertThat(result.points.first().avg7Kg).isCloseTo(84.0 + 0.01 * (89 + 90 + 91 + 92 + 93 + 94 + 95) / 7.0, close)
    }

    @Test
    fun `days without a weigh-in are not points`() {
        val result = compute(reading(0, 84.0), reading(-3, 84.1))

        assertThat(result.points.map { it.date }).containsExactly(day(-3), day(0))
    }

    @Test
    fun `readings after today are ignored`() {
        val result = compute(reading(1, 70.0), reading(0, 84.0))

        assertThat(result.latestKg).isEqualTo(84.0)
        assertThat(result.latestDate).isEqualTo(today)
    }

    @Test
    fun `the latest weigh-in can be older than today and then average and change look at today`() {
        val result = compute(reading(-10, 84.0), reading(-11, 84.0), reading(-12, 84.0))

        assertThat(result.latestDate).isEqualTo(day(-10))
        assertThat(result.avg7Kg).isNull()
        assertThat(result.points).hasSize(3)
    }

    @Test
    fun `a latest weigh-in older than the readings is still reported, with no points, average or change (R13)`() {
        val old = reading(-150, 91.3)

        val result = WeightTrend.compute(emptyList(), today, null, null, latestOverall = old)

        assertThat(result.latestKg).isEqualTo(91.3)
        assertThat(result.latestDate).isEqualTo(day(-150))
        assertThat(result.points).isEmpty()
        assertThat(result.avg7Kg).isNull()
        assertThat(result.changePerWeekKg).isNull()
    }

    @Test
    fun `the given latest weigh-in wins over the window's own newest day`() {
        val result = WeightTrend.compute(listOf(reading(-1, 84.0)), today, null, null, latestOverall = reading(0, 83.5))

        assertThat(result.latestKg).isEqualTo(83.5)
        assertThat(result.latestDate).isEqualTo(today)
    }

    @Test
    fun `with both goals the profile goal wins (ADR 0037 G1)`() {
        val result = compute(garminGoalGrams = 80000.0, profileGoal = 75.0)

        assertThat(result.goalKg).isEqualTo(75.0)
        assertThat(result.goalSource).isEqualTo(GoalSource.PROFILE)
    }

    @Test
    fun `with both goals Garmin's goal is still reported next to the winning profile goal (ADR 0040 R1)`() {
        val result = compute(garminGoalGrams = 93000.0, profileGoal = 80.0)

        assertThat(result.garminGoalKg).isEqualTo(93.0)
        assertThat(result.goalKg).isEqualTo(80.0)
        assertThat(result.goalSource).isEqualTo(GoalSource.PROFILE)
    }

    @Test
    fun `with only a Garmin goal garminGoalKg equals the goal (ADR 0040 R1)`() {
        val result = compute(garminGoalGrams = 93000.0, profileGoal = null)

        assertThat(result.garminGoalKg).isEqualTo(93.0)
        assertThat(result.goalKg).isEqualTo(93.0)
        assertThat(result.goalSource).isEqualTo(GoalSource.GARMIN)
    }

    @Test
    fun `without a Garmin goal garminGoalKg is null even with a profile goal (ADR 0040 R1)`() {
        assertThat(compute(garminGoalGrams = null, profileGoal = 80.0).garminGoalKg).isNull()
        assertThat(compute().garminGoalKg).isNull()
    }

    @Test
    fun `with only a Garmin goal it is used, converted from grams`() {
        val result = compute(garminGoalGrams = 80000.0, profileGoal = null)

        assertThat(result.goalKg).isEqualTo(80.0)
        assertThat(result.goalSource).isEqualTo(GoalSource.GARMIN)
    }

    @Test
    fun `without a Garmin goal the profile goal is used`() {
        val result = compute(garminGoalGrams = null, profileGoal = 75.0)

        assertThat(result.goalKg).isEqualTo(75.0)
        assertThat(result.goalSource).isEqualTo(GoalSource.PROFILE)
    }

    @Test
    fun `without any goal both goal fields are null`() {
        val result = compute()

        assertThat(result.goalKg).isNull()
        assertThat(result.goalSource).isNull()
    }

    @Test
    fun `earliestNeeded reaches back far enough for the first point and the 28 days ago window`() {
        assertThat(WeightTrend.earliestNeeded(today)).isEqualTo(day(-(89 + 6)))
    }

    @Test
    fun `an Instant is only used to order entries of one day`() {
        // The calendar date of a reading is Garmin's, not derived from the instant: 23:30 UTC stays on its date.
        val r = WeightReading(Instant.parse("2026-11-28T23:30:00Z"), LocalDate.parse("2026-11-29"), 84.0)

        assertThat(WeightTrend.compute(listOf(r), today, null, null).latestDate).isEqualTo(today)
    }
}
