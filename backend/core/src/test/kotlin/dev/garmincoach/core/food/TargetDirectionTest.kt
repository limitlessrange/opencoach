package dev.garmincoach.core.food

import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.WeightDirection
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.math.ceil
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * The S2 amendment of ADR 0022 F23 (design D77 section 1): lose, maintain or gain. LOSE and HOLD (and "not chosen", computed as HOLD) are
 * exactly the old formula, proved against a copy of it written out in this file; GAIN stays within 500 kcal a day and 0.5 % of body weight a
 * week; a deficit and a surplus are never both non-zero; the floor holds; the goal is reached per direction; a binding cap is reported.
 */
class TargetDirectionTest {
    /** The formula as it was before F23 (and F22), with its own deficit rule; shares nothing with [TargetCalculator]. */
    private data class Old(val kcal: Int?, val deficit: Double, val training: Int, val floorApplied: Boolean)

    private fun old(i: TargetInput, pace: Double): Old {
        val floor = maxOf(1200, i.bmrKcal?.let { ceil(it).toInt() } ?: 0)
        val e = i.expenditureKcal ?: return Old(null, 0.0, 0, false)
        val reached = i.goalKg != null && i.avg7Kg != null && i.avg7Kg <= i.goalKg
        val deficit = when {
            pace == 0.0 || reached -> 0.0
            else -> minOf(pace * 7700.0 / 7.0, 1000.0, (i.weightKg?.let { 0.01 * it * 7700.0 / 7.0 } ?: Double.MAX_VALUE))
        }
        val t = when (i.intensity) { Intensity.EASY -> 100; Intensity.NORMAL -> 200; Intensity.HARD -> 300; else -> 0 }
        val wanted = e - deficit + t
        return Old(maxOf(floor, ((wanted / 10.0).roundToLong() * 10L).toInt()), deficit, t, wanted < floor)
    }

    private val pairs: List<Pair<WeightDirection?, Double>> = listOf(
        null to 0.0,
        WeightDirection.HOLD to 0.0,
        WeightDirection.LOSE to 0.25, WeightDirection.LOSE to 0.5, WeightDirection.LOSE to 0.75,
        WeightDirection.GAIN to 0.25, WeightDirection.GAIN to 0.5,
    )

    private fun random(r: Random, pair: Pair<WeightDirection?, Double>): TargetInput {
        val weight = if (r.nextInt(10) == 0) null else 45.0 + r.nextDouble() * 110.0
        return TargetInput(
            expenditureKcal = if (r.nextInt(12) == 0) null else 1000.0 + r.nextDouble() * 3500.0,
            source = ExpenditureSource.GARMIN,
            paceKgPerWeek = pair.second,
            direction = pair.first,
            weightKg = weight,
            avg7Kg = weight?.takeIf { r.nextInt(5) != 0 },
            goalKg = if (r.nextInt(3) == 0) null else 45.0 + r.nextDouble() * 110.0,
            bmrKcal = if (r.nextInt(4) == 0) null else 900.0 + r.nextDouble() * 1500.0,
            intensity = listOf(null, Intensity.REST, Intensity.EASY, Intensity.NORMAL, Intensity.HARD)[r.nextInt(5)],
        )
    }

    private fun input(
        direction: WeightDirection?,
        pace: Double,
        weight: Double? = 80.0,
        avg7: Double? = weight,
        goal: Double? = null,
        e: Double = 2700.0,
    ) = TargetInput(e, ExpenditureSource.GARMIN, pace, direction, weight, avg7, goal, bmrKcal = null, intensity = null)

    @Test
    fun `property - LOSE, HOLD and not chosen are exactly the old formula, whatever the inputs`() {
        val r = Random(20261203)
        var losing = 0
        var holding = 0
        var unchosen = 0
        repeat(30_000) {
            val pair = pairs[r.nextInt(5)] // null, HOLD, LOSE x3
            val i = random(r, pair)
            val expected = old(i, pair.second)
            val t = TargetCalculator.calculate(i)

            assertThat(t.kcal).`as`("kcal, $i").isEqualTo(expected.kcal)
            if (i.expenditureKcal != null) {
                assertThat(t.deficitKcal).`as`("deficit, $i").isEqualTo(expected.deficit)
                assertThat(t.trainingAdjustKcal).`as`("training, $i").isEqualTo(expected.training)
                assertThat(t.floorApplied).`as`("floor flag, $i").isEqualTo(expected.floorApplied)
                assertThat(t.surplusKcal).`as`("no surplus, $i").isZero()
                if (pair.first == WeightDirection.LOSE && expected.deficit > 0.0) losing++
                if (pair.first == WeightDirection.HOLD) holding++
                if (pair.first == null) unchosen++
            }
            assertThat(t.direction).isEqualTo(pair.first)
            assertThat(t.paceKgPerWeek).isEqualTo(pair.second)
        }
        assertThat(losing).`as`("non-vacuity: deficits were generated").isGreaterThan(2_000)
        assertThat(holding).isGreaterThan(1_000)
        assertThat(unchosen).isGreaterThan(1_000)
    }

    @Test
    fun `property - GAIN stays within 500 kcal and 0,5 percent of the weight a week, the floor holds, and never a deficit with a surplus`() {
        val r = Random(20261204)
        var surplusCases = 0
        var weightCapped = 0
        var kcalCapped = 0
        var reached = 0
        var floored = 0
        repeat(30_000) {
            val pair = pairs[r.nextInt(pairs.size)]
            val guide = r.nextBoolean()
            val day = if (guide) TrainingDayResult(DayClass.LONG, 150.0, 150, 150, Intensity.NORMAL) else null
            val i = random(r, pair).copy(carbGuide = guide, day = day, priorLongKcal = if (guide) r.nextInt(0, 3000) else 0)
            val t = TargetCalculator.calculate(i)
            val e = i.expenditureKcal

            // never both
            assertThat(t.deficitKcal == 0.0 || t.surplusKcal == 0.0).`as`("never both a deficit and a surplus, $i").isTrue()
            assertThat(t.deficitKcal).isGreaterThanOrEqualTo(0.0)
            assertThat(t.surplusKcal).isGreaterThanOrEqualTo(0.0)
            if (pair.first != WeightDirection.GAIN) {
                assertThat(t.surplusKcal).`as`("a surplus only when GAIN, $i").isZero()
                return@repeat
            }
            if (e == null) return@repeat
            assertThat(t.deficitKcal).`as`("GAIN has no deficit, $i").isZero()

            val wantedKcal = pair.second * 7700.0 / 7.0
            val weightCap = i.weightKg?.let { 0.005 * it * 7700.0 / 7.0 }
            val goalReached = i.goalKg != null && i.avg7Kg != null && i.avg7Kg >= i.goalKg
            val expectedSurplus = if (goalReached) 0.0 else minOf(wantedKcal, 500.0, weightCap ?: Double.MAX_VALUE)
            assertThat(t.surplusKcal).`as`("surplus, $i").isEqualTo(expectedSurplus)
            assertThat(t.surplusKcal).`as`("<= 500, $i").isLessThanOrEqualTo(500.0)
            if (weightCap != null) assertThat(t.surplusKcal).`as`("<= 0.5 % a week, $i").isLessThanOrEqualTo(weightCap)

            // the whole target, from the independent surplus
            val training = when (i.intensity) { Intensity.EASY -> 100; Intensity.NORMAL -> 200; Intensity.HARD -> 300; else -> 0 }
            val tLong = if (guide) minOf(1000, 5 * maxOf(0, 150 - 60)) else 0
            val spread = if (guide) i.priorLongKcal / 7.0 else 0.0
            val floor = maxOf(1200, i.bmrKcal?.let { ceil(it).toInt() } ?: 0)
            val wanted = e - minOf(1000.0, spread) + expectedSurplus + training + tLong
            val kcal = checkNotNull(t.kcal)
            assertThat(kcal).`as`("kcal, $i").isEqualTo(maxOf(floor, ((wanted / 10.0).roundToLong() * 10L).toInt()))
            assertThat(kcal).`as`("floor, $i").isGreaterThanOrEqualTo(floor)
            val ceiling = maxOf(floor, (((e - minOf(1000.0, spread) + 500.0 + training + tLong) / 10.0).roundToLong() * 10L).toInt())
            assertThat(kcal).`as`("never more than 500 above E (less the spread) plus the day's adds, $i").isLessThanOrEqualTo(ceiling)

            if (expectedSurplus > 0.0) surplusCases++
            if (!goalReached && weightCap != null && weightCap < wantedKcal && weightCap < 500.0) weightCapped++
            if (!goalReached && 500.0 < wantedKcal && (weightCap == null || 500.0 <= weightCap)) kcalCapped++
            if (goalReached) reached++
            if (t.floorApplied) floored++
        }
        assertThat(surplusCases).isGreaterThan(2_000)
        assertThat(weightCapped).`as`("non-vacuity: the weight cap bound").isGreaterThan(300)
        assertThat(kcalCapped).`as`("non-vacuity: the 500 kcal cap bound").isGreaterThan(300)
        assertThat(reached).isGreaterThan(300)
        assertThat(floored).`as`("non-vacuity: the floor bound").isGreaterThan(100)
    }

    @Test
    fun `property - the target never goes down when the signed pace goes up, from lose 0,75 to gain 0,5`() {
        val r = Random(20261205)
        var spanned = 0
        repeat(10_000) {
            val i = random(r, null to 0.0).copy(expenditureKcal = 1500.0 + r.nextDouble() * 3000.0)
            val ladder = listOf(
                WeightDirection.LOSE to 0.75, WeightDirection.LOSE to 0.5, WeightDirection.LOSE to 0.25, WeightDirection.HOLD to 0.0,
                WeightDirection.GAIN to 0.25, WeightDirection.GAIN to 0.5,
            )
            val targets = ladder.map { (d, p) -> checkNotNull(TargetCalculator.calculate(i.copy(direction = d, paceKgPerWeek = p)).kcal) }
            assertThat(targets).`as`("non-decreasing in the signed pace, $i").isSorted()
            if (targets.first() < targets.last()) spanned++
        }
        assertThat(spanned).isGreaterThan(5_000)
    }

    @Test
    fun `an ADR example - gain 0,5 kg a week at 80 kg is capped at 0,5 percent, 440 kcal, and says so`() {
        val t = TargetCalculator.calculate(input(WeightDirection.GAIN, 0.5, weight = 80.0))

        assertThat(t.surplusKcal).isEqualTo(440.0)
        assertThat(t.kcal).isEqualTo(3140)
        assertThat(t.paceCap).isEqualTo(PaceCap.WEIGHT)
        assertThat(t.deficitKcal).isZero()
    }

    @Test
    fun `gain 0,25 kg a week at 80 kg is 275 kcal and no cap is named`() {
        val t = TargetCalculator.calculate(input(WeightDirection.GAIN, 0.25, weight = 80.0))

        assertThat(t.surplusKcal).isEqualTo(275.0)
        assertThat(t.kcal).isEqualTo(2980)
        assertThat(t.paceCap).isNull()
    }

    @Test
    fun `a heavy person gaining 0,5 kg a week is capped at 500 kcal a day, named as the kcal cap`() {
        val t = TargetCalculator.calculate(input(WeightDirection.GAIN, 0.5, weight = 110.0))

        assertThat(t.surplusKcal).isEqualTo(500.0)
        assertThat(t.paceCap).isEqualTo(PaceCap.KCAL)
    }

    @Test
    fun `a light person losing 0,75 kg a week is capped at 1 percent and says so instead of silently showing less`() {
        val t = TargetCalculator.calculate(input(WeightDirection.LOSE, 0.75, weight = 60.0))

        assertThat(t.deficitKcal).isEqualTo(660.0)
        assertThat(t.paceCap).isEqualTo(PaceCap.WEIGHT)
    }

    @Test
    fun `no cap is named when the pace is met, when the goal is reached, or without a direction`() {
        assertThat(TargetCalculator.calculate(input(WeightDirection.LOSE, 0.5, weight = 90.0)).paceCap).isNull()
        assertThat(TargetCalculator.calculate(input(WeightDirection.GAIN, 0.5, weight = 80.0, avg7 = 85.0, goal = 85.0)).paceCap).isNull()
        assertThat(TargetCalculator.calculate(input(null, 0.0)).paceCap).isNull()
        assertThat(TargetCalculator.calculate(input(WeightDirection.HOLD, 0.0)).paceCap).isNull()
    }

    @Test
    fun `the gain goal is reached at or above the goal weight and a goal below you counts as reached`() {
        // GAIN: reached when avg7 >= goal.
        assertThat(TargetCalculator.calculate(input(WeightDirection.GAIN, 0.25, avg7 = 85.0, goal = 85.0)).surplusKcal).isZero()
        assertThat(TargetCalculator.calculate(input(WeightDirection.GAIN, 0.25, avg7 = 86.0, goal = 85.0)).surplusKcal).isZero()
        assertThat(TargetCalculator.calculate(input(WeightDirection.GAIN, 0.25, avg7 = 84.9, goal = 85.0)).surplusKcal).isGreaterThan(0.0)
        // a goal below a person who chose GAIN: we never push the other way, and never lose weight for them
        val below = TargetCalculator.calculate(input(WeightDirection.GAIN, 0.25, weight = 80.0, goal = 70.0))
        assertThat(below.surplusKcal).isZero()
        assertThat(below.deficitKcal).isZero()
        assertThat(below.kcal).isEqualTo(2700)
    }

    @Test
    fun `the lose goal is reached at or below the goal weight and a goal above you counts as reached`() {
        assertThat(TargetCalculator.calculate(input(WeightDirection.LOSE, 0.5, avg7 = 80.0, goal = 80.0)).deficitKcal).isZero()
        assertThat(TargetCalculator.calculate(input(WeightDirection.LOSE, 0.5, avg7 = 80.1, goal = 80.0)).deficitKcal).isGreaterThan(0.0)
        val above = TargetCalculator.calculate(input(WeightDirection.LOSE, 0.5, weight = 80.0, goal = 90.0))
        assertThat(above.deficitKcal).isZero()
        assertThat(above.surplusKcal).isZero()
    }

    @Test
    fun `HOLD ignores the goal weight for energy and the unchosen direction is computed as HOLD with the direction kept null`() {
        val hold = TargetCalculator.calculate(input(WeightDirection.HOLD, 0.0, weight = 90.0, goal = 70.0))
        assertThat(hold.kcal).isEqualTo(2700)

        val unset = TargetCalculator.calculate(input(null, 0.0, weight = 90.0, goal = 70.0))
        assertThat(unset.kcal).isEqualTo(2700)
        assertThat(unset.direction).isNull()
        assertThat(unset.deficitKcal).isZero()
        assertThat(unset.surplusKcal).isZero()
        // protein still follows the goal weight (unchanged)
        assertThat(unset.proteinG).isEqualTo(126)
    }

    @Test
    fun `the carb guide (F22) only gets more room from a surplus, never less`() {
        val day = TrainingDayResult(DayClass.HARD, 90.0, 90, null, Intensity.HARD)
        val base = input(WeightDirection.HOLD, 0.0).copy(carbGuide = true, day = day, intensity = Intensity.HARD)
        val gain = base.copy(direction = WeightDirection.GAIN, paceKgPerWeek = 0.25)

        val holdCarbs = checkNotNull(TargetCalculator.calculate(base).carbs)
        val gainCarbs = checkNotNull(TargetCalculator.calculate(gain).carbs)

        assertThat(gainCarbs.guideG).isEqualTo(holdCarbs.guideG)
        assertThat(gainCarbs.g).isGreaterThanOrEqualTo(holdCarbs.g)
    }
}
