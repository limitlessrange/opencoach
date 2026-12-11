package dev.garmincoach.core.weight

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.food.DayFacts
import dev.garmincoach.core.food.ExpenditureEstimator
import dev.garmincoach.core.food.TargetCalculator
import dev.garmincoach.core.food.TargetInput
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.WeightDirection
import dev.garmincoach.core.port.WeightQueries
import dev.garmincoach.core.port.WeightReading
import dev.garmincoach.core.port.WeightSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.sqrt

/** ADR 0036 section 2 (the direction reaches the course), section 14 (L1: composition never changes a slope, an estimate or a target), and the component slope parameters. */
class WeightServiceCompositionTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC)
    private val today = LocalDate.parse("2026-12-07")

    private class Readings(val rows: List<WeightReading>) : WeightQueries {
        override fun readings(userId: UserId, from: LocalDate, to: LocalDate) = rows.filter { it.date in from..to }
        override fun latest(userId: UserId, upTo: LocalDate) = rows.filter { !it.date.isAfter(upTo) }.maxByOrNull { it.date }
        override fun garminGoalGrams(userId: UserId): Double? = null
    }

    /** 14 days to today, weight +0.5 kg a week of which fat +0.25; [composition] false strips fat and muscle from the same weigh-ins. */
    private fun rows(composition: Boolean) = (0L..26L step 2).map { back ->
        val date = today.minusDays(back)
        val weight = 90.0 - 0.5 / 7 * back
        val fat = 25.0 - 0.25 / 7 * back
        WeightReading(
            date.atTime(7, 0).toInstant(ZoneOffset.UTC), date, weight, WeightSource.GARMIN,
            fatPct = (fat / weight * 100.0).takeIf { composition }, muscleGrams = (38_000.0 - 20.0 * back).takeIf { composition },
            // ADR 0037 S1: body water rides along on the same readings (a rising water share must change nothing below).
            waterPct = (55.0 + 0.3 * back).takeIf { composition },
        )
    }

    private fun trend(direction: WeightDirection?, composition: Boolean = true) =
        WeightService(Readings(rows(composition)), clock, ZoneOffset.UTC, direction = { direction }).trend(TEST_USER)

    @Test
    fun `the direction of the profile reaches the course of the composition`() {
        assertThat(trend(WeightDirection.LOSE).composition?.course).isEqualTo(CompositionCourse.DIFFERS)
        assertThat(trend(WeightDirection.GAIN).composition?.course).isEqualTo(CompositionCourse.FITS)
        assertThat(trend(null).composition?.course).isNull()
        assertThat(trend(WeightDirection.GAIN).composition?.verdict).isEqualTo(CompositionVerdict.GAIN_MIXED)
    }

    @Test
    fun `readings without fat and muscle give no composition and the rest of the trend is the same`() {
        val without = trend(WeightDirection.LOSE, composition = false)
        val with = trend(WeightDirection.LOSE)

        assertThat(without.composition).isNull()
        assertThat(with.copy(composition = null)).isEqualTo(without)
    }

    @Test
    fun `composition never changes the weight slope, the expenditure estimate or the target (L1)`() {
        val withRows = rows(true)
        val withoutRows = rows(false)
        val dailyWith = WeightTrend.dailyValues(withRows)
        val dailyWithout = WeightTrend.dailyValues(withoutRows)
        assertThat(WeightSlopes.before(today, dailyWith)).isEqualTo(WeightSlopes.before(today, dailyWithout))
        assertThat(WeightSlopes.through(today, dailyWith)).isEqualTo(WeightSlopes.through(today, dailyWithout))

        val days = (1L..28L).associate { today.minusDays(it) to DayFacts(today.minusDays(it), 2800.0, 1700.0, 2500.0, false) }
        fun target(daily: Map<LocalDate, Double>, trend: WeightTrendResult): Pair<Any, Any> {
            val estimate = ExpenditureEstimator.estimate(today, days, daily, null)
            val input = TargetInput(
                estimate.expenditureKcal, estimate.source, 0.5, WeightDirection.LOSE, trend.avg7Kg ?: trend.latestKg, trend.avg7Kg, null, estimate.bmrKcal, null,
            )
            return estimate to TargetCalculator.calculate(input)
        }
        val trendWith = WeightTrend.compute(withRows, today, null, null)
        val trendWithout = WeightTrend.compute(withoutRows, today, null, null)
        assertThat(target(dailyWith, trendWith)).isEqualTo(target(dailyWithout, trendWithout))
        assertThat(trendWith).isEqualTo(trendWithout)
    }

    // ---------------------------------------------------------------------------------------------- WeightSlopes component parameters

    private fun series(days: List<Long>, value: (Int) -> Double): Map<LocalDate, Double> =
        days.mapIndexed { i, back -> today.minusDays(back) to value(i) }.toMap()

    private val fortnight = (0L..26L step 2).toList()

    @Test
    fun `the defaulted slope is the weight slope as before, with the 0,6 floor and the kcal rule`() {
        val daily = series(fortnight) { 80.0 + 0.05 * it + if (it % 2 == 0) 0.3 else -0.3 }
        val from = today.minusDays(27)

        assertThat(WeightSlopes.of(daily, from, today)).isEqualTo(WeightSlopes.of(daily, from, today, WeightSlopes.SIGMA_FLOOR_KG, null))
        assertThat(WeightSlopes.through(today, daily)).isEqualTo(WeightSlopes.of(daily, from, today))
        val slope = WeightSlopes.of(daily, from, today)
        assertThat(slope.grip).isEqualTo(WeightGrip.OK)
        assertThat(checkNotNull(slope.seKgPerDay)).isEqualTo(WeightSlopes.SIGMA_FLOOR_KG / sqrt(910.0))
    }

    @Test
    fun `a component floor sets the uncertainty and a component limit in kg a week replaces the kcal rule`() {
        val straight = series(fortnight) { 25.0 }
        val sd = sqrt(910.0)

        val floor03 = WeightSlopes.through(today, straight, 0.3, 0.16)
        assertThat(checkNotNull(floor03.seKgPerDay)).isEqualTo(0.3 / sd)
        assertThat(floor03.grip).describedAs("0.3 / 30.2 * 7 = 0.07 kg a week").isEqualTo(WeightGrip.OK)

        // the same line with a floor of 0.9: 0.21 kg a week is over 0.16; no scatter was seen, so SPARSE
        assertThat(WeightSlopes.through(today, straight, 0.9, 0.16).grip).isEqualTo(WeightGrip.SPARSE)

        // scatter of +-1 kg: under the weight's kcal rule (7700 * 1 / 30.2 = 255 < 350) but over a limit of 0.16 kg a week
        val scattered = series(fortnight) { 25.0 + if (it % 2 == 0) 1.0 else -1.0 }
        assertThat(WeightSlopes.through(today, scattered).grip).isEqualTo(WeightGrip.OK)
        assertThat(WeightSlopes.through(today, scattered, 0.3, 0.16).grip).isEqualTo(WeightGrip.NOISY)
    }

    @Test
    fun `a manual weigh-in is not a composition day in the service either`() {
        val manual = rows(true).map { it.copy(source = WeightSource.MANUAL) }

        val result = WeightService(Readings(manual), clock, ZoneOffset.UTC, direction = { WeightDirection.LOSE }).trend(TEST_USER)

        assertThat(result.composition).isNull()
    }
}
