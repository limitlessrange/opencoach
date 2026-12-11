package dev.garmincoach.core.food

import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.WeightDirection
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.math.ceil
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * The S2 amendment of ADR 0022 F22 (proposal B5 section 4): the long-day kcal change applies ONLY with the guide on. Off, the
 * result is exactly the old calculation (proved here against a copy of the old formula, written out in this file).
 */
class TargetLongDayTest {
    private val paces = listOf(0.0, 0.25, 0.5, 0.75)

    /** LOSE and HOLD are the old formula (ADR 0022 F23). */
    private fun dir(pace: Double) = if (pace == 0.0) WeightDirection.HOLD else WeightDirection.LOSE

    /** The formula as it was before F22, with its own deficit rule; shares nothing with [TargetCalculator]. */
    private data class Old(val kcal: Int?, val training: Int, val floorApplied: Boolean, val deficit: Double)

    private fun old(i: TargetInput): Old {
        val floor = maxOf(1200, i.bmrKcal?.let { ceil(it).toInt() } ?: 0)
        val e = i.expenditureKcal ?: return Old(null, 0, false, 0.0)
        val reached = i.goalKg != null && i.avg7Kg != null && i.avg7Kg <= i.goalKg
        val deficit = when {
            i.paceKgPerWeek == 0.0 || reached -> 0.0
            else -> minOf(i.paceKgPerWeek * 7700.0 / 7.0, 1000.0, (i.weightKg?.let { 0.01 * it * 7700.0 / 7.0 } ?: Double.MAX_VALUE))
        }
        val t = when (i.intensity) { Intensity.EASY -> 100; Intensity.NORMAL -> 200; Intensity.HARD -> 300; else -> 0 }
        val wanted = e - deficit + t
        return Old(maxOf(floor, ((wanted / 10.0).roundToLong() * 10L).toInt()), t, wanted < floor, deficit)
    }

    private fun dayOf(r: Random): TrainingDayResult {
        val c = DayClass.entries[r.nextInt(DayClass.entries.size)]
        val minutes = if (c == DayClass.LONG) 90 + r.nextInt(250) else r.nextInt(150)
        return TrainingDayResult(c, minutes.toDouble(), minutes, if (c == DayClass.LONG) minutes else null, listOf(null, Intensity.EASY, Intensity.NORMAL, Intensity.HARD)[r.nextInt(4)])
    }

    private fun random(r: Random, carbGuide: Boolean): TargetInput {
        val weight = if (r.nextInt(10) == 0) null else 45.0 + r.nextDouble() * 110.0
        val day = dayOf(r)
        val pace = paces[r.nextInt(paces.size)]
        return TargetInput(
            expenditureKcal = if (r.nextInt(12) == 0) null else 1000.0 + r.nextDouble() * 3500.0,
            source = ExpenditureSource.GARMIN,
            paceKgPerWeek = pace,
            direction = dir(pace),
            weightKg = weight,
            avg7Kg = weight?.takeIf { r.nextInt(5) != 0 },
            goalKg = if (r.nextInt(3) == 0) null else 45.0 + r.nextDouble() * 110.0,
            bmrKcal = if (r.nextInt(4) == 0) null else 900.0 + r.nextDouble() * 1500.0,
            intensity = day.strongest,
            day = day,
            carbGuide = carbGuide,
            priorLongKcal = r.nextInt(0, 7001),
        )
    }

    @Test
    fun `property - with the guide off the target is exactly the old calculation, whatever the day and the week before`() {
        val r = Random(20261202)
        var longDays = 0
        var withSpread = 0
        repeat(20_000) {
            val i = random(r, carbGuide = false)
            val expected = old(i)
            val t = TargetCalculator.calculate(i)

            assertThat(t.kcal).`as`("kcal, $i").isEqualTo(expected.kcal)
            if (i.expenditureKcal != null) {
                assertThat(t.trainingAdjustKcal).`as`("training add, $i").isEqualTo(expected.training)
                assertThat(t.floorApplied).`as`("floor flag, $i").isEqualTo(expected.floorApplied)
                assertThat(t.deficitKcal).`as`("deficit, $i").isEqualTo(expected.deficit)
            }
            assertThat(t.longSpreadKcal).isZero()
            assertThat(t.carbs).isNull()
            assertThat(t.carbsNone).isNull()
            assertThat(t.carbGuide).isEqualTo(CarbGuideState.OFF)
            if (i.day?.dayClass == DayClass.LONG && i.expenditureKcal != null) longDays++
            if (i.priorLongKcal > 0 && i.expenditureKcal != null) withSpread++
        }
        assertThat(longDays).`as`("non-vacuity: long days were generated").isGreaterThan(1_000)
        assertThat(withSpread).isGreaterThan(1_000)
    }

    @Test
    fun `property - with the guide on tLong is 0 off a long day and at most 1000, the cut stays within 1000, the floor holds, the pace order holds`() {
        val r = Random(20261203)
        var longDays = 0
        var cutCapped = 0
        repeat(20_000) {
            val i = random(r, carbGuide = true)
            val t = TargetCalculator.calculate(i)
            val e = i.expenditureKcal
            if (e == null) {
                assertThat(t.kcal).isNull()
            } else {
                val day = checkNotNull(i.day)
                val o = old(i)
                val tLong = t.trainingAdjustKcal - o.training
                if (day.dayClass == DayClass.LONG) {
                    longDays++
                    assertThat(tLong).`as`("tLong = min(1000, 5 x (M - 60)), $i").isEqualTo(minOf(1000, 5 * maxOf(0, day.minutes - 60)))
                } else {
                    assertThat(tLong).`as`("no long add off a long day, $i").isZero()
                }
                assertThat(tLong).isBetween(0, 1000)
                val spread = i.priorLongKcal / 7.0
                // What is reported is what was taken off the cut: the spread, less whatever the 1000 cap refused.
                assertThat(t.longSpreadKcal).isEqualTo((minOf(1000.0, o.deficit + spread) - o.deficit).roundToLong().toInt())
                val floor = maxOf(1200, i.bmrKcal?.let { ceil(it).toInt() } ?: 0)
                val kcal = checkNotNull(t.kcal)
                assertThat(kcal).`as`("floor, $i").isGreaterThanOrEqualTo(floor)
                val cut = minOf(1000.0, o.deficit + spread)
                if (o.deficit + spread > 1000.0) cutCapped++
                // target = max(floor, round10(E - cut + t + tLong)): exactly, from the independent cut.
                val wanted = e - cut + o.training + tLong
                assertThat(kcal).`as`("kcal, $i").isEqualTo(maxOf(floor, ((wanted / 10.0).roundToLong() * 10L).toInt()))
                assertThat(kcal.toDouble()).`as`("never more than 1000 kcal below E plus the day's own adds, $i").isGreaterThanOrEqualTo(e - 1000.0 + o.training + tLong - 5.0)
                val targets = paces.map { p -> checkNotNull(TargetCalculator.calculate(i.copy(paceKgPerWeek = p, direction = dir(p))).kcal) }
                assertThat(targets).`as`("non-increasing in pace, $i").isSortedAccordingTo(Comparator.reverseOrder())
            }
        }
        assertThat(longDays).isGreaterThan(1_000)
        assertThat(cutCapped).`as`("non-vacuity: the 1000 cap on the cut was reached").isGreaterThan(100)
    }

    @Test
    fun `property - on a repeating weekly schedule the long days and the spread cancel, the week keeps its total within 70 kcal`() {
        val r = Random(7)
        var weeks = 0
        repeat(3_000) {
            val longDays = r.nextInt(0, 3)
            val schedule = (0 until 7).map { d ->
                if (d < longDays) {
                    val m = 90 + r.nextInt(150)
                    TrainingDayResult(DayClass.LONG, m.toDouble(), m, m, Intensity.NORMAL)
                } else {
                    val m = r.nextInt(70)
                    TrainingDayResult(if (m == 0) DayClass.REST else DayClass.MODERATE, m.toDouble(), m, null, if (m == 0) null else Intensity.NORMAL)
                }
            }.shuffled(r)
            val sum = schedule.sumOf { TrainingDay.longKcal(it) }
            val pace = paces[r.nextInt(3)]
            val base = TargetInput(2900.0 + r.nextDouble() * 600.0, ExpenditureSource.GARMIN, pace, dir(pace), 80.0, 80.0, null, 1500.0, null, carbGuide = true, priorLongKcal = sum)

            val withGuide = schedule.map { TargetCalculator.calculate(base.copy(intensity = it.strongest, day = it)) }
            val withoutGuide = schedule.map { TargetCalculator.calculate(base.copy(intensity = it.strongest, day = it.copy(dayClass = DayClass.HARD, longestLongMinutes = null), carbGuide = false)) }

            assertThat(withGuide.none { it.floorApplied }).isTrue()
            assertThat(withGuide.sumOf { checkNotNull(it.kcal) }).`as`("week total, long days $longDays").isCloseTo(withoutGuide.sumOf { checkNotNull(it.kcal) }, org.assertj.core.data.Offset.offset(70))
            if (longDays > 0) weeks++
        }
        assertThat(weeks).isGreaterThan(1_500)
    }

    @Test
    fun `Pieter's Thursday run of 120 minutes is 3160 kcal with his spread, 490 g of carbs`() {
        // 70 kg, pace 0, E 2700 (the 7-day mean that holds the run), t 200, tLong 300, spread 43 (300 / 7).
        val day = TrainingDayResult(DayClass.LONG, 120.0, 120, 120, Intensity.NORMAL)
        val input = TargetInput(2700.0, ExpenditureSource.GARMIN, 0.0, WeightDirection.HOLD, 70.0, 70.0, null, 1700.0, Intensity.NORMAL, day = day, carbGuide = true, priorLongKcal = 300)

        val t = TargetCalculator.calculate(input)

        assertThat(t.kcal).isEqualTo(3160)
        assertThat(t.longSpreadKcal).isEqualTo(43)
        assertThat(t.trainingAdjustKcal).isEqualTo(500)
        assertThat(t.carbs?.g).isEqualTo(490)
        assertThat(t.carbs?.capped).isFalse()
    }

    @Test
    fun `Emma's Sunday ride of 210 minutes is 2870 kcal and 455 g, capped`() {
        // 65 kg, pace 0.25 (deficit 275), E 2300, t 200, tLong 750, spread 107 (750 / 7).
        val day = TrainingDayResult(DayClass.LONG, 210.0, 210, 210, Intensity.NORMAL)
        val input = TargetInput(2300.0, ExpenditureSource.GARMIN, 0.25, WeightDirection.LOSE, 65.0, 65.0, null, 1500.0, Intensity.NORMAL, day = day, carbGuide = true, priorLongKcal = 750)

        val t = TargetCalculator.calculate(input)

        assertThat(t.kcal).isEqualTo(2870)
        assertThat(t.carbs?.g).isEqualTo(455)
        assertThat(t.carbs?.guideG).isEqualTo(520)
        assertThat(t.carbs?.capped).isTrue()
    }

    @Test
    fun `when the cut cap binds the reported spread is only what was taken and the ledger adds up`() {
        // deficit 825 (pace 0.75 at 80 kg is capped by 1 %: 880 -> pace 825), spread 214 (1500 / 7): cut 1000, only 175 taken.
        val input = TargetInput(3000.0, ExpenditureSource.GARMIN, 0.75, WeightDirection.LOSE, 150.0, 150.0, null, 1500.0, null, carbGuide = true, priorLongKcal = 1500)

        val t = TargetCalculator.calculate(input)

        assertThat(t.deficitKcal).isEqualTo(825.0)
        assertThat(t.longSpreadKcal).isEqualTo(175)
        val ledger = 3000.0 - t.deficitKcal - t.longSpreadKcal + t.trainingAdjustKcal
        assertThat(checkNotNull(t.kcal).toDouble()).isCloseTo(ledger, org.assertj.core.data.Offset.offset(5.0))
    }

    @Test
    fun `without the guide Emma's ride changes nothing about her kcal`() {
        val day = TrainingDayResult(DayClass.LONG, 210.0, 210, 210, Intensity.NORMAL)
        val input = TargetInput(2300.0, ExpenditureSource.GARMIN, 0.25, WeightDirection.LOSE, 65.0, 65.0, null, 1500.0, Intensity.NORMAL, day = day, carbGuide = false, priorLongKcal = 750)

        assertThat(TargetCalculator.calculate(input).kcal).isEqualTo(2230) // 2300 - 275 + 200 = 2225 -> 2230
    }
}
