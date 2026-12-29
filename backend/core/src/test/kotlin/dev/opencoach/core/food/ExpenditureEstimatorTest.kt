package dev.opencoach.core.food

import dev.opencoach.core.weight.WeightGrip
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0022 section 3 and F24, pure: the Garmin estimate, the complete log day, the adaptive estimate with the weight grip, clamp and smoothing. */
class ExpenditureEstimatorTest {
    private val today = LocalDate.of(2026, 11, 30)

    private fun day(back: Int, garmin: Double? = 2600.0, bmr: Double? = 1700.0, intake: Double? = 2600.0, incomplete: Boolean = false) =
        DayFacts(today.minusDays(back.toLong()), garmin, bmr, intake, incomplete)

    private fun days(range: IntRange, build: (Int) -> DayFacts = { day(it) }): Map<LocalDate, DayFacts> = range.map(build).associateBy { it.date }

    /**
     * Four weigh-ins on the straight line from [start] on the first day of the 28-day window to [end] on its last (days 28, 19,
     * 10 and 1 before today: a slope of (end - start) / 27 with grip OK, 7700 * 0.6 / sqrt(405) = 230 kcal), the same numbers
     * the old avg7 difference gave. With one end null only the other weigh-in (grip SPARSE).
     */
    private fun weights(start: Double?, end: Double?): Map<LocalDate, Double> = when {
        start != null && end != null -> listOf(28, 19, 10, 1).associate { today.minusDays(it.toLong()) to start + (end - start) * (28 - it) / 27.0 }
        start != null -> mapOf(today.minusDays(28) to start)
        end != null -> mapOf(today.minusDays(1) to end)
        else -> emptyMap()
    }

    /** F24.8.2: four weekly weigh-ins on [firstBack], +7, +14 and +21 days before today: their window was OK on days firstBack - 7 to firstBack - 1. */
    private fun weeklyFrom(firstBack: Int, kg: Double = 80.0): Map<LocalDate, Double> =
        (0..3).associate { today.minusDays(firstBack + 7L * it) to kg }

    /** Scatter in the current window: 10 weigh-ins on days 1, 3, ... 19, alternating 82.25 and 77.75 kg (grip NOISY). */
    private val scatter: Map<LocalDate, Double> = (0 until 10).associate { today.minusDays(1L + 2 * it) to if (it % 2 == 0) 82.25 else 77.75 }

    private val flat = weights(80.0, 80.0)

    @Test
    fun `fewer than 4 Garmin days in the last 7 give no estimate`() {
        val e = ExpenditureEstimator.estimate(today, days(1..3), flat, null)

        assertThat(e.source).isEqualTo(ExpenditureSource.NONE)
        assertThat(e.expenditureKcal).isNull()
    }

    @Test
    fun `4 Garmin days give their mean as the Garmin estimate, today excluded`() {
        val facts = days(1..4) { day(it, garmin = 2000.0 + it * 100) } + (today to DayFacts(today, 9999.0, 1700.0, null, false))

        val e = ExpenditureEstimator.estimate(today, facts, flat, null)

        assertThat(e.source).isEqualTo(ExpenditureSource.GARMIN)
        assertThat(e.expenditureKcal).isEqualTo(2250.0)
        assertThat(e.bmrKcal).isEqualTo(1700.0)
    }

    @Test
    fun `a reported resting expenditure of 0 is ignored like a missing one (ADR 0022 F8)`() {
        val facts = days(1..6) { day(it, bmr = if (it <= 2) 0.0 else 1800.0) } + (today.minusDays(7) to DayFacts(today.minusDays(7), 2600.0, 0.0, null, false))

        assertThat(ExpenditureEstimator.estimate(today, facts, flat, null).bmrKcal).isEqualTo(1800.0)
        assertThat(ExpenditureEstimator.estimate(today, days(1..5) { day(it, bmr = 0.0) }, flat, null).bmrKcal).isNull()
    }

    @Test
    fun `Garmin days older than 7 days do not count`() {
        val facts = days(1..3) + days(8..12)

        assertThat(ExpenditureEstimator.estimate(today, facts, flat, null).source).isEqualTo(ExpenditureSource.NONE)
    }

    @Test
    fun `13 complete days are too few, 14 give the adaptive estimate`() {
        val e13 = ExpenditureEstimator.estimate(today, days(1..28) { day(it, intake = if (it <= 13) 2600.0 else null) }, flat, null)
        val e14 = ExpenditureEstimator.estimate(today, days(1..28) { day(it, intake = if (it <= 14) 2600.0 else null) }, flat, null)

        assertThat(e13.source).isEqualTo(ExpenditureSource.GARMIN)
        assertThat(e13.adaptiveKcal).isNull()
        assertThat(e14.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(e14.completeDays).isEqualTo(14)
        assertThat(e14.adaptiveKcal).isEqualTo(2600.0)
    }

    @Test
    fun `days the user marked incomplete or that reach under half of Garmin's total do not count`() {
        val facts = days(1..28) { i ->
            when {
                i <= 14 -> day(i, intake = 2600.0)
                i <= 21 -> day(i, intake = 5000.0, incomplete = true)
                else -> day(i, intake = 1299.0) // half of 2600 is 1300
            }
        }

        val e = ExpenditureEstimator.estimate(today, facts, flat, null)

        assertThat(e.completeDays).isEqualTo(14)
        assertThat(e.adaptiveKcal).isEqualTo(2600.0) // the 5000 kcal days are not in the mean
    }

    @Test
    fun `without Garmin kcal a day is complete from 1200 kcal`() {
        assertThat(ExpenditureEstimator.isComplete(day(1, garmin = null, intake = 1200.0))).isTrue()
        assertThat(ExpenditureEstimator.isComplete(day(1, garmin = null, intake = 1199.0))).isFalse()
        assertThat(ExpenditureEstimator.isComplete(day(1, intake = null))).isFalse()
    }

    // F24 changed this rule: the old test was "without a weight average at one end there is no adaptive estimate" (3 weigh-ins in
    // the 7 days at both ends); now a slope needs 2 weigh-in days at least 14 days apart (grip SPARSE otherwise).
    @Test
    fun `with a SPARSE weight grip and no stored estimate there is no adaptive estimate, the source is Garmin`() {
        val facts = days(1..28)

        val one = ExpenditureEstimator.estimate(today, facts, weights(null, 80.0), null)
        assertThat(one.source).isEqualTo(ExpenditureSource.GARMIN)
        assertThat(one.weight.grip).isEqualTo(WeightGrip.SPARSE)
        assertThat(one.weight.weighIns).isEqualTo(1)
        assertThat(ExpenditureEstimator.estimate(today, facts, weights(80.0, null), null).source).isEqualTo(ExpenditureSource.GARMIN)
        val thirteenApart = mapOf(today.minusDays(14) to 80.0, today.minusDays(1) to 79.0)
        assertThat(ExpenditureEstimator.estimate(today, facts, thirteenApart, null).adaptiveKcal).isNull()
    }

    @Test
    fun `a weekly weigher learns the expenditure, which the old two 7-day averages never allowed`() {
        val facts = days(1..28) { day(it, garmin = 2600.0, intake = 2400.0) }
        // Wednesdays only, losing 0.35 kg a week: one weigh-in per 7 days never gave a 7-day average
        val weekly = listOf(28L, 21L, 14L, 7L).associate { today.minusDays(it) to 80.0 - 0.05 * (28 - it) }

        val e = ExpenditureEstimator.estimate(today, facts, weekly, null)

        assertThat(e.weight.grip).isEqualTo(WeightGrip.OK)
        assertThat(e.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(e.adaptiveKcal).isCloseTo(0.8 * 2600.0 + 0.2 * (2400.0 + 7700.0 * 0.05), within(1e-6))
    }

    @Test
    fun `with a NOISY weight grip nothing is learned, the stored estimate is kept as it is`() {
        val facts = days(1..28) { day(it, garmin = 2600.0, intake = 2800.0) }
        // scatter now, and an OK window 28 days ago (weekly weigh-ins on days 29 to 50)
        val noisy = scatter + weeklyFrom(29)

        val kept = ExpenditureEstimator.estimate(today, facts, noisy, previousAdaptiveKcal = 2300.0)
        val none = ExpenditureEstimator.estimate(today, facts, noisy, previousAdaptiveKcal = null)

        assertThat(kept.weight.grip).isEqualTo(WeightGrip.NOISY)
        assertThat(kept.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(kept.adaptiveKcal).describedAs("no 0.8 / 0.2 step towards the measured 2800").isEqualTo(2300.0)
        assertThat(kept.expenditureKcal).isEqualTo(2300.0)
        assertThat(none.source).describedAs("nothing stored: Garmin, as before").isEqualTo(ExpenditureSource.GARMIN)
        assertThat(none.adaptiveKcal).isNull()
    }

    @Test
    fun `with a SPARSE weight grip the stored estimate is kept as well`() {
        val facts = days(1..28) { day(it, garmin = 2600.0, intake = 2800.0) }
        // weighed weekly on days 29 to 50 and not since: the window of 22 days ago was the last OK one
        val stopped = weeklyFrom(29)

        val e = ExpenditureEstimator.estimate(today, facts, stopped, previousAdaptiveKcal = 2300.0)

        assertThat(e.weight.grip).isEqualTo(WeightGrip.SPARSE)
        assertThat(ExpenditureEstimator.lastOkDay(today, stopped)).isEqualTo(today.minusDays(22))
        assertThat(e.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(e.adaptiveKcal).isEqualTo(2300.0)
    }

    @Test
    fun `F24 8 2 a kept estimate expires 28 days after the last day whose grip was OK, then the source is Garmin`() {
        val facts = days(1..28) { day(it, garmin = 2600.0, intake = 2800.0) }
        // weekly weigh-ins from day 35 back: OK windows on days 28 to 34 ago; from day 36 back: on days 29 to 35 ago
        val lastOk28 = weeklyFrom(35)
        val lastOk29 = weeklyFrom(36)

        assertThat(ExpenditureEstimator.lastOkDay(today, lastOk28)).isEqualTo(today.minusDays(28))
        assertThat(ExpenditureEstimator.estimate(today, facts, lastOk28, previousAdaptiveKcal = 2300.0).adaptiveKcal).describedAs("day 28: kept").isEqualTo(2300.0)
        assertThat(ExpenditureEstimator.lastOkDay(today, lastOk29)).isNull()
        val expired = ExpenditureEstimator.estimate(today, facts, lastOk29, previousAdaptiveKcal = 2300.0)
        assertThat(expired.source).describedAs("day 29: expired").isEqualTo(ExpenditureSource.GARMIN)
        assertThat(expired.adaptiveKcal).isNull()
        assertThat(expired.expenditureKcal).isEqualTo(2600.0)
        val noisyOnly = ExpenditureEstimator.estimate(today, facts, scatter, previousAdaptiveKcal = 2300.0)
        assertThat(noisyOnly.source).describedAs("NOISY without any OK window in 28 days: Garmin").isEqualTo(ExpenditureSource.GARMIN)
    }

    @Test
    fun `fewer than 14 complete days still fall back to Garmin, also with a stored estimate (unchanged by F24)`() {
        val facts = days(1..28) { day(it, intake = if (it <= 13) 2600.0 else null) }

        val e = ExpenditureEstimator.estimate(today, facts, flat, previousAdaptiveKcal = 2300.0)

        assertThat(e.source).isEqualTo(ExpenditureSource.GARMIN)
        assertThat(e.adaptiveKcal).isNull()
    }

    @Test
    fun `the weight slope of the window is reported with the estimate`() {
        val e = ExpenditureEstimator.estimate(today, days(1..3), weights(80.0, 79.0), null)

        assertThat(e.weight.grip).isEqualTo(WeightGrip.OK)
        assertThat(e.weight.weighIns).isEqualTo(4)
        assertThat(e.weight.kgPerDay).isCloseTo(-1.0 / 27, within(1e-12))
    }

    @Test
    fun `losing weight on the same intake means a higher expenditure, gaining means a lower one`() {
        val facts = days(1..28) { day(it, garmin = 2600.0, intake = 2400.0) }

        val flatE = checkNotNull(ExpenditureEstimator.estimate(today, facts, weights(80.0, 80.0), null).adaptiveKcal)
        val lost = checkNotNull(ExpenditureEstimator.estimate(today, facts, weights(80.0, 79.0), null).adaptiveKcal)
        val gained = checkNotNull(ExpenditureEstimator.estimate(today, facts, weights(80.0, 80.5), null).adaptiveKcal)

        assertThat(flatE).isCloseTo(0.8 * 2600.0 + 0.2 * 2400.0, within(1e-9))
        assertThat(lost).isCloseTo(0.8 * 2600.0 + 0.2 * (2400.0 + 7700.0 / 27), within(1e-9)) // 1 kg over the 27 days of the line
        assertThat(gained).isLessThan(flatE)
    }

    @Test
    fun `a measured value far below Garmin is clamped to 75 percent of it`() {
        // 1400 kcal eaten (complete: over half of 2600) and 4 kg gained: measured is about 260.
        val facts = days(1..28) { day(it, garmin = 2600.0, intake = 1400.0) }

        val e = ExpenditureEstimator.estimate(today, facts, weights(80.0, 84.0), null)

        assertThat(e.adaptiveKcal).isEqualTo(0.8 * 2600.0 + 0.2 * (0.75 * 2600.0))
    }

    @Test
    fun `a measured value far above Garmin is clamped to 125 percent of it`() {
        val facts = days(1..28) { day(it, garmin = 2600.0, intake = 3500.0) }

        val e = ExpenditureEstimator.estimate(today, facts, weights(80.0, 77.0), null)

        assertThat(e.adaptiveKcal).isEqualTo(0.8 * 2600.0 + 0.2 * (1.25 * 2600.0))
    }

    @Test
    fun `the first E_a with a Garmin mean is smoothed towards it, not taken as measured (ADR 0022 F30 3)`() {
        val facts = days(1..28) { day(it, garmin = 2600.0, intake = 2800.0) }

        val e = ExpenditureEstimator.estimate(today, facts, flat, previousAdaptiveKcal = null)

        assertThat(e.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(e.adaptiveKcal).isCloseTo(0.8 * 2600.0 + 0.2 * 2800.0, within(1e-9))
    }

    @Test
    fun `the adaptive estimate is smoothed 80 20 with the stored one of the earlier day`() {
        val facts = days(1..28) { day(it, garmin = 2600.0, intake = 2800.0) }

        val e = ExpenditureEstimator.estimate(today, facts, flat, previousAdaptiveKcal = 2000.0)

        assertThat(e.adaptiveKcal).isEqualTo(0.8 * 2000.0 + 0.2 * 2800.0)
        assertThat(e.expenditureKcal).isEqualTo(e.adaptiveKcal)
    }

    @Test
    fun `the clamp comes before the smoothing`() {
        val facts = days(1..28) { day(it, garmin = 2600.0, intake = 3500.0) }

        val e = ExpenditureEstimator.estimate(today, facts, weights(80.0, 77.0), previousAdaptiveKcal = 2600.0)

        assertThat(e.adaptiveKcal).isEqualTo(0.8 * 2600.0 + 0.2 * 3250.0)
    }

    @Test
    fun `without Garmin kcal the measured value is not clamped`() {
        val facts = days(1..28) { day(it, garmin = null, bmr = null, intake = 1500.0) }

        val e = ExpenditureEstimator.estimate(today, facts, weights(80.0, 84.0), null)

        assertThat(e.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(e.adaptiveKcal).isCloseTo(1500.0 - 7700.0 * 4.0 / 27, within(1e-9))
        assertThat(e.garminKcal).isNull()
    }
}
