package dev.garmincoach.core.weight

import dev.garmincoach.core.food.TargetCalculator
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/** ADR 0022 F24.1-2: the Theil-Sen slope of the 28-day window, its uncertainty and the grip. */
class WeightSlopeTest {
    private val today = LocalDate.parse("2026-12-02")
    private val close = Offset.offset(1e-9)

    /** One value per day, keyed by days before today. */
    private fun daily(vararg values: Pair<Int, Double>): Map<LocalDate, Double> = values.associate { (back, kg) -> today.minusDays(back.toLong()) to kg }

    private fun kcal(slope: WeightSlope) = 7700.0 * checkNotNull(slope.seKgPerDay)

    @Test
    fun `a weekly weigher over four weeks with small noise has grip OK and the slope of the line`() {
        // 80 kg losing 0.5 kg a week, weighed every Wednesday, +-0.2 kg day to day
        val weekly = daily(28 to 80.1, 21 to 80.3, 14 to 78.9, 7 to 78.6)

        val slope = WeightSlopes.before(today, weekly)

        assertThat(slope.grip).isEqualTo(WeightGrip.OK)
        assertThat(slope.weighIns).isEqualTo(4)
        assertThat(checkNotNull(slope.kgPerDay) * 7).isCloseTo(-0.5, Offset.offset(0.2))
        assertThat(kcal(slope)).describedAs("sigma 0.6 over 0, 7, 14, 21: under 300").isCloseTo(7700 * 0.6 / sqrt(245.0), close).isLessThanOrEqualTo(300.0)
    }

    @Test
    fun `five weigh-in days in four weeks are OK as well`() {
        val slope = WeightSlopes.before(today, daily(27 to 80.0, 20 to 79.9, 13 to 79.5, 6 to 79.6, 1 to 79.3))

        assertThat(slope.grip).isEqualTo(WeightGrip.OK)
        assertThat(slope.weighIns).isEqualTo(5)
    }

    // F24.8.1 amended F24.2: the old test "three weigh-in days spanning 14 days are NOISY" now reads SPARSE (no scatter was seen).

    @Test
    fun `weekly weighers with four weigh-ins over 20 days have grip OK, the limit is 350 kcal a day (F24 point 9 point 1)`() {
        for (days in listOf(listOf(20, 13, 6, 0), listOf(20, 14, 7, 0))) { // offsets 0/7/14/20 and 0/6/13/20
            val slope = WeightSlopes.of(daily(*days.map { it to 80.0 }.toTypedArray()), today.minusDays(20), today)
            assertThat(slope.grip).describedAs("weigh-in days back $days").isEqualTo(WeightGrip.OK)
            assertThat(kcal(slope)).describedAs("sigma 0.6 floor: between 300 and 350").isGreaterThan(300.0).isLessThanOrEqualTo(350.0)
            val tiny = WeightSlopes.of(daily(*days.mapIndexed { i, d -> d to 80.0 + 0.05 * (i % 2) }.toTypedArray()), today.minusDays(20), today)
            assertThat(tiny.grip).describedAs("tiny noise $days").isEqualTo(WeightGrip.OK)
        }
    }

    @Test
    fun `weigh-ins at days 0, 6, 12 and 17 are SPARSE, over the 350 limit with no scatter seen`() {
        val slope = WeightSlopes.of(daily(17 to 80.0, 11 to 80.0, 5 to 80.0, 0 to 80.0), today.minusDays(17), today)

        assertThat(slope.grip).isEqualTo(WeightGrip.SPARSE)
        assertThat(kcal(slope)).isGreaterThan(350.0)
    }

    @Test
    fun `three equal weigh-ins 14 days apart are SPARSE, a line but no grip`() {
        val slope = WeightSlopes.before(today, daily(20 to 80.0, 13 to 80.0, 6 to 80.0))

        assertThat(slope.grip).isEqualTo(WeightGrip.SPARSE)
        assertThat(slope.kgPerDay).isCloseTo(0.0, close)
        // fewer than 4 days: sigma is the 0.6 floor, sum (t - mean)^2 = 49 + 0 + 49: 7700 * se = 467 > 350, but no scatter seen
        assertThat(slope.seKgPerDay).isCloseTo(0.6 / sqrt(98.0), close)
    }

    @Test
    fun `two weigh-ins 14 days apart are SPARSE`() {
        assertThat(WeightSlopes.before(today, daily(1 to 80.0, 15 to 80.5)).grip).isEqualTo(WeightGrip.SPARSE)
        assertThat(WeightSlopes.before(today, daily(1 to 80.0, 28 to 80.5)).grip).describedAs("27 days apart, se under 350: still 2 days").isEqualTo(WeightGrip.SPARSE)
    }

    @Test
    fun `80, 80 and 82 at days 0, 13 and 26 are SPARSE, three days never make NOISY however they scatter`() {
        val slope = WeightSlopes.before(today, daily(27 to 80.0, 14 to 80.0, 1 to 82.0))

        assertThat(slope.weighIns).isEqualTo(3)
        assertThat(slope.grip).isEqualTo(WeightGrip.SPARSE)
    }

    @Test
    fun `four weigh-ins whose se is over 350 only because of the 0 point 6 floor are SPARSE, not NOISY`() {
        // a perfect line at days 0, 5, 9, 14 of the window: residual 0, sum (t - mean)^2 = 106, 7700 * 0.6 / sqrt(106) = 449
        val slope = WeightSlopes.before(today, daily(15 to 80.0, 10 to 79.75, 6 to 79.55, 1 to 79.3))

        assertThat(kcal(slope)).isGreaterThan(350.0)
        assertThat(slope.grip).isEqualTo(WeightGrip.SPARSE)
    }

    @Test
    fun `a weight that jumps around is NOISY even with many weigh-ins`() {
        val jumps = daily(*(1..28 step 3).mapIndexed { i, back -> back to if (i % 2 == 0) 82.5 else 78.0 }.toTypedArray())

        val slope = WeightSlopes.before(today, jumps)

        assertThat(slope.weighIns).isEqualTo(10)
        assertThat(slope.grip).isEqualTo(WeightGrip.NOISY)
        assertThat(kcal(slope)).isGreaterThan(350.0)
    }

    @Test
    fun `the residual standard deviation around the line counts from four weigh-in days, never under 0 point 6`() {
        // on the line 80 - 0.1 t except one day 2 kg off; Theil-Sen keeps the line, the residuals are 0, 0, 2, 0
        val slope = WeightSlopes.before(today, daily(28 to 80.0, 21 to 79.3, 14 to 80.6, 7 to 77.9))

        assertThat(slope.kgPerDay).isCloseTo(-0.1, close)
        assertThat(slope.seKgPerDay).describedAs("sigma = sqrt(4 / (4 - 2))").isCloseTo(sqrt(2.0) / sqrt(245.0), close)
        assertThat(slope.grip).isEqualTo(WeightGrip.NOISY)
        val exact = WeightSlopes.before(today, daily(28 to 80.0, 21 to 79.3, 14 to 78.6, 7 to 77.9))
        assertThat(exact.seKgPerDay).describedAs("a perfect line still has sigma 0.6").isCloseTo(0.6 / sqrt(245.0), close)
    }

    @Test
    fun `fewer than two weigh-in days or under 14 days apart is SPARSE, without a slope`() {
        assertThat(WeightSlopes.before(today, emptyMap())).isEqualTo(WeightSlope(null, null, WeightGrip.SPARSE, 0))
        assertThat(WeightSlopes.before(today, daily(10 to 80.0))).isEqualTo(WeightSlope(null, null, WeightGrip.SPARSE, 1))
        assertThat(WeightSlopes.before(today, daily(1 to 80.0, 2 to 80.1, 7 to 80.2, 14 to 80.0))).describedAs("13 days apart")
            .isEqualTo(WeightSlope(null, null, WeightGrip.SPARSE, 4))
        assertThat(WeightSlopes.before(today, daily(1 to 80.0, 15 to 80.5)).kgPerDay).describedAs("14 days apart: a line, still SPARSE").isCloseTo(-0.5 / 14, close)
    }

    @Test
    fun `a full line carries its first day and the line's value on it, every SPARSE early return carries none (ADR 0037)`() {
        // exactly 80 - 0.1 t from 28 days back
        val slope = WeightSlopes.before(today, daily(28 to 80.0, 21 to 79.3, 14 to 78.6, 7 to 77.9))

        assertThat(slope.firstDay).isEqualTo(today.minusDays(28))
        assertThat(checkNotNull(slope.interceptKg)).isCloseTo(80.0, close)
        assertThat(slope.kgPerDay).isCloseTo(-0.1, close)
        for (sparse in listOf(WeightSlopes.before(today, emptyMap()), WeightSlopes.before(today, daily(10 to 80.0)), WeightSlopes.before(today, daily(1 to 80.0, 2 to 80.1, 7 to 80.2)))) {
            assertThat(sparse.firstDay).isNull()
            assertThat(sparse.interceptKg).isNull()
        }
    }

    @Test
    fun `one water-retention outlier barely moves the slope`() {
        val line = (1..28 step 3).map { back -> back to 80.0 - 0.07 * (28 - back) }
        val clean = WeightSlopes.before(today, daily(*line.toTypedArray()))
        val withOutlier = WeightSlopes.before(today, daily(*(line.map { (back, kg) -> back to if (back == 1) kg + 2.5 else kg }).toTypedArray()))

        assertThat(clean.kgPerDay).isCloseTo(-0.07, close)
        // the outlier sits on the last day, where a two-ends method would take all of it (2.5 kg over 27 days = 0.65 kg a week)
        assertThat(abs(checkNotNull(withOutlier.kgPerDay) - checkNotNull(clean.kgPerDay)) * 7).isLessThan(0.05)
    }

    @Test
    fun `the window of the estimate is the 28 days before today, the weight screen's the 28 days ending today`() {
        val values = daily(0 to 70.0, 1 to 80.0, 15 to 80.0, 27 to 80.0, 28 to 80.0, 29 to 90.0)

        assertThat(WeightSlopes.before(today, values).weighIns).describedAs("days 1 to 28").isEqualTo(4)
        assertThat(WeightSlopes.before(today, values).kgPerDay).isCloseTo(0.0, close)
        assertThat(WeightSlopes.through(today, values).weighIns).describedAs("days 0 to 27").isEqualTo(4)
    }

    @Test
    fun `the energy per kilogram is the target calculator's`() {
        assertThat(WeightSlopes.KCAL_PER_KG).isEqualTo(TargetCalculator.KCAL_PER_KG)
    }

    /**
     * F24.3 property: a daily weigher sees practically the same E_a as before. For daily weigh-ins on a straight line plus small
     * noise the Theil-Sen slope is within 0.01 kg/week of the old rule, (avg7(end) - avg7(start)) / 27 days, computed here
     * independently (the old 7-day averages at today - 1 and today - 28).
     */
    @Test
    fun `for a daily weigher the slope is within 0 point 01 kg a week of the old avg7 difference`() {
        var worst = 0.0
        for (seed in 0 until SEEDS) {
            val r = Random(seed)
            val perDay = r.nextDouble(-0.15, 0.1)
            val start = r.nextDouble(55.0, 120.0)
            val values = (1..34).associate { back ->
                today.minusDays(back.toLong()) to start + perDay * (34 - back) + r.nextDouble(-NOISE_KG, NOISE_KG)
            }
            fun avg7(endBack: Int) = (endBack until endBack + 7).map { values.getValue(today.minusDays(it.toLong())) }.average()
            val old = (avg7(1) - avg7(28)) / 27

            val slope = WeightSlopes.before(today, values)

            assertThat(slope.grip).describedAs("seed $seed").isEqualTo(WeightGrip.OK)
            val diff = abs(checkNotNull(slope.kgPerDay) - old) * 7
            worst = maxOf(worst, diff)
            assertThat(diff).describedAs("seed $seed: new ${slope.kgPerDay} old $old per day").isLessThanOrEqualTo(0.01)
        }
        assertThat(worst).describedAs("non-vacuity: the noise moves the two methods apart").isGreaterThan(0.0)
    }

    private companion object {
        const val SEEDS = 300

        /**
         * "Small noise" (F24.3) made concrete: uniform +-0.03 kg a day (worst of 300 seeds 0.0077 kg a week). The gap grows
         * linearly with the noise: +-0.04 kg gives 0.0103, +-0.5 kg (a real body's day-to-day swing) 0.13 at worst, 0.044 rms.
         */
        const val NOISE_KG = 0.03
    }
}
