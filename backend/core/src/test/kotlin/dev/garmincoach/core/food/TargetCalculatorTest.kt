package dev.garmincoach.core.food

import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.WeightDirection
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.data.Offset
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.random.Random

/** S2 (ADR 0022 section 2): named cases from the ADR, and a property test against an oracle that does not call [TargetCalculator]. */
class TargetCalculatorTest {
    private fun input(
        e: Double? = 2600.0,
        pace: Double = 0.5,
        weight: Double? = 90.0,
        avg7: Double? = weight,
        goal: Double? = null,
        bmr: Double? = null,
        intensity: Intensity? = null,
        direction: WeightDirection? = if (pace == 0.0) WeightDirection.HOLD else WeightDirection.LOSE,
    ) = TargetInput(e, if (e == null) ExpenditureSource.NONE else ExpenditureSource.GARMIN, pace, direction, weight, avg7, goal, bmr, intensity)

    @Test
    fun `the ADR example works out to 2250 kcal and 144 g protein`() {
        val t = TargetCalculator.calculate(input(e = 2600.0, weight = 90.0, goal = 80.0, intensity = Intensity.NORMAL))

        assertThat(t.kcal).isEqualTo(2250)
        assertThat(t.deficitKcal).isEqualTo(550.0)
        assertThat(t.trainingAdjustKcal).isEqualTo(200)
        assertThat(t.proteinG).isEqualTo(144)
        assertThat(t.floorApplied).isFalse()
        assertThat(t.source).isEqualTo(ExpenditureSource.GARMIN)
    }

    @Test
    fun `the floor lifts a target that would be too low and says so`() {
        val t = TargetCalculator.calculate(input(e = 1500.0, pace = 0.75, weight = 80.0))

        assertThat(t.kcal).isEqualTo(1200)
        assertThat(t.floorApplied).isTrue()
    }

    @Test
    fun `the Garmin resting expenditure is the floor when it is above 1200`() {
        val t = TargetCalculator.calculate(input(e = 1900.0, pace = 0.75, weight = 80.0, bmr = 1650.4))

        assertThat(t.kcal).isEqualTo(1651)
        assertThat(t.floorApplied).isTrue()
    }

    @Test
    fun `a reached goal means no deficit`() {
        val t = TargetCalculator.calculate(input(e = 2400.0, weight = 78.0, avg7 = 78.0, goal = 80.0))

        assertThat(t.deficitKcal).isEqualTo(0.0)
        assertThat(t.kcal).isEqualTo(2400)
    }

    @Test
    fun `pace zero holds the weight`() {
        val t = TargetCalculator.calculate(input(e = 2400.0, pace = 0.0))

        assertThat(t.deficitKcal).isEqualTo(0.0)
        assertThat(t.kcal).isEqualTo(2400)
    }

    @Test
    fun `a light person is capped at one percent of the weight per week`() {
        // 0.75 kg a week would be 825 kcal a day; 1 percent of 60 kg is 660.
        val t = TargetCalculator.calculate(input(e = 2400.0, pace = 0.75, weight = 60.0))

        assertThat(t.deficitKcal).isEqualTo(660.0)
        assertThat(t.kcal).isEqualTo(1740)
    }

    @Test
    fun `a HARD day adds 300 and an EASY day 100, rest and no plan nothing`() {
        fun kcal(i: Intensity?) = TargetCalculator.calculate(input(e = 2600.0, pace = 0.0, intensity = i)).kcal
        assertThat(kcal(Intensity.HARD)).isEqualTo(2900)
        assertThat(kcal(Intensity.NORMAL)).isEqualTo(2800)
        assertThat(kcal(Intensity.EASY)).isEqualTo(2700)
        assertThat(kcal(Intensity.REST)).isEqualTo(2600)
        assertThat(kcal(null)).isEqualTo(2600)
    }

    @Test
    fun `without an expenditure there is no target and the source is NONE`() {
        val t = TargetCalculator.calculate(input(e = null, goal = 80.0, intensity = Intensity.HARD))

        assertThat(t.kcal).isNull()
        assertThat(t.source).isEqualTo(ExpenditureSource.NONE)
        assertThat(t.proteinG).isEqualTo(144)
    }

    @Test
    fun `protein follows the goal weight, else the weight, and is unknown without either`() {
        assertThat(TargetCalculator.calculate(input(weight = 90.0, goal = 80.0)).proteinG).isEqualTo(144)
        assertThat(TargetCalculator.calculate(input(weight = 90.0, goal = null)).proteinG).isEqualTo(162)
        assertThat(TargetCalculator.calculate(input(weight = null, goal = null)).proteinG).isNull()
    }

    @Test
    fun `without a weight the deficit follows the pace, the 1 percent cap is skipped (ADR 0022 F7)`() {
        assertThat(TargetCalculator.calculate(input(e = 2400.0, pace = 0.75, weight = null)).deficitKcal).isEqualTo(825.0)
        assertThat(TargetCalculator.calculate(input(e = 2400.0, pace = 0.75, weight = null)).kcal).isEqualTo(1580)
        assertThat(TargetCalculator.calculate(input(e = 2400.0, pace = 0.0, weight = null)).deficitKcal).isEqualTo(0.0)
    }

    @Test
    fun `a pace that is not allowed is refused`() {
        assertThatThrownBy { TargetCalculator.calculate(input(pace = 1.5)) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `a pair of direction and pace that does not go together is refused`() {
        assertThatThrownBy { TargetCalculator.calculate(input(pace = 0.5, direction = WeightDirection.HOLD)) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { TargetCalculator.calculate(input(pace = 0.75, direction = WeightDirection.GAIN)) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { TargetCalculator.calculate(input(pace = 0.5, direction = null)) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { TargetCalculator.calculate(input(pace = 0.0, direction = WeightDirection.LOSE)) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    // ------------------------------------------------------------------------------------------------- property

    /**
     * The oracle: exact decimal arithmetic written out here, sharing nothing with the function under test. ADR 0033 section 5.4.2: the floor's
     * B is the Garmin BMR when Garmin reported one, else the body data's RMR.
     */
    private class Oracle(val i: TargetInput) {
        val b: Double? = i.bmrKcal ?: i.bodyRestingKcal
        val floor: BigDecimal = BigDecimal.valueOf(1200).max(b?.let { BigDecimal.valueOf(it).setScale(0, RoundingMode.CEILING) } ?: BigDecimal.ZERO)
        val kcalPerKgDay = BigDecimal(7700).divide(BigDecimal(7), 20, RoundingMode.HALF_UP)
        val paceCap: BigDecimal = BigDecimal.valueOf(i.paceKgPerWeek).multiply(kcalPerKgDay)
        val weightCap: BigDecimal? = i.weightKg?.let { BigDecimal.valueOf(it).multiply(BigDecimal("0.01")).multiply(kcalPerKgDay) }
        val goalReached = i.goalKg != null && i.avg7Kg != null && i.avg7Kg <= i.goalKg
        val maxDeficit: BigDecimal = when {
            i.paceKgPerWeek == 0.0 || goalReached -> BigDecimal.ZERO
            weightCap == null -> paceCap.min(BigDecimal(1000)) // no weight: the 1 % cap needs W (ruling F7.3)
            else -> paceCap.min(BigDecimal(1000)).min(weightCap)
        }
        val training = when (i.intensity) { Intensity.EASY -> 100; Intensity.NORMAL -> 200; Intensity.HARD -> 300; else -> 0 }
    }

    private fun random(r: Random): TargetInput {
        val paces = listOf(0.0, 0.25, 0.5, 0.75)
        val weight = if (r.nextInt(10) == 0) null else 45.0 + r.nextDouble() * 110.0
        val pace = paces[r.nextInt(paces.size)]
        // ADR 0033 section 5.4: a third of the worlds have body data, whose RMR (from W 30-300, 120-230 cm, 18-100 y) can reach 4350.
        val body = r.nextInt(3) == 0
        return TargetInput(
            expenditureKcal = if (r.nextInt(12) == 0) null else 1000.0 + r.nextDouble() * 3500.0,
            source = if (body) ExpenditureSource.BODY else ExpenditureSource.GARMIN,
            paceKgPerWeek = pace,
            // ADR 0022 F23: LOSE and HOLD are the old formula, which this oracle is a copy of.
            direction = if (pace == 0.0) WeightDirection.HOLD else WeightDirection.LOSE,
            weightKg = weight,
            avg7Kg = weight?.takeIf { r.nextInt(5) != 0 },
            goalKg = if (r.nextInt(3) == 0) null else 45.0 + r.nextDouble() * 110.0,
            bmrKcal = if (r.nextInt(4) == 0) null else 900.0 + r.nextDouble() * 1500.0,
            intensity = listOf(null, Intensity.REST, Intensity.EASY, Intensity.NORMAL, Intensity.HARD)[r.nextInt(5)],
            bodyRestingKcal = if (body) 400.0 + r.nextDouble() * 3950.0 else null,
        )
    }

    @Test
    fun `property - whatever the inputs the target respects the floor, the caps, the pace order and the 1000 kcal bound`() {
        val r = Random(2026_11_29)
        var floored = 0
        var capByWeight = 0
        var capByPace = 0
        var reached = 0
        var noExpenditure = 0
        var hard = 0
        var weightless = 0
        var flooredByRmr = 0
        repeat(20_000) {
            val i = random(r)
            val o = Oracle(i)
            val t = TargetCalculator.calculate(i)

            if (i.expenditureKcal == null) {
                noExpenditure++
                assertThat(t.kcal).`as`("null only when E is null").isNull()
                assertThat(t.source).isEqualTo(ExpenditureSource.NONE)
            } else {
                val kcal = BigDecimal(checkNotNull(t.kcal) { "a target is missing for $i" })
                val e = BigDecimal.valueOf(i.expenditureKcal)
                assertThat(kcal).`as`("floor, $i").isGreaterThanOrEqualTo(o.floor)
                assertThat(kcal).`as`("never more than 1000 below E, $i").isGreaterThanOrEqualTo(e.subtract(BigDecimal(1000)))
                assertThat(BigDecimal.valueOf(t.deficitKcal)).`as`("deficit cap, $i").isLessThanOrEqualTo(o.maxDeficit.add(BigDecimal("0.0001")))
                assertThat(BigDecimal.valueOf(t.deficitKcal)).`as`("deficit is exactly the smallest applicable cap, $i").isCloseTo(o.maxDeficit, Offset.offset(BigDecimal("0.0001")))
                if (i.weightKg != null) {
                    assertThat(BigDecimal.valueOf(t.deficitKcal)).`as`("1 percent cap when W is known, $i")
                        .isLessThanOrEqualTo(BigDecimal.valueOf(i.weightKg).multiply(BigDecimal("0.01")).multiply(o.kcalPerKgDay).add(BigDecimal("0.0001")))
                }
                // Exactness: a multiple of 10 within 5 of base + training, unless the floor took over.
                val wanted = e.subtract(BigDecimal.valueOf(t.deficitKcal)).add(BigDecimal(o.training))
                if (kcal > o.floor) {
                    assertThat(kcal.remainder(BigDecimal(10))).`as`("multiple of 10, $i").isEqualByComparingTo(BigDecimal.ZERO)
                    assertThat(kcal.subtract(wanted).abs()).`as`("rounding, $i").isLessThanOrEqualTo(BigDecimal(5))
                }
                // The whole result, floor cases included, from the oracle's own deficit.
                val oracleWanted = e.subtract(o.maxDeficit).add(BigDecimal(o.training))
                val oracleKcal = o.floor.max(oracleWanted.divide(BigDecimal.TEN).setScale(0, RoundingMode.HALF_UP).multiply(BigDecimal.TEN))
                assertThat(kcal).`as`("kcal == max(floor, round10(E - deficit + training)), $i").isEqualByComparingTo(oracleKcal)
                assertThat(t.floorApplied).`as`("floorApplied, $i").isEqualTo(wanted < o.floor)
                assertThat(t.trainingAdjustKcal).isEqualTo(o.training)
                if (t.floorApplied) floored++
                if (t.floorApplied && i.bmrKcal == null && (i.bodyRestingKcal ?: 0.0) > 1200.0) flooredByRmr++
                if (i.source == ExpenditureSource.BODY) assertThat(t.source).`as`("BODY stays BODY, $i").isEqualTo(ExpenditureSource.BODY)
                if (o.weightCap != null && o.weightCap < o.paceCap && o.maxDeficit > BigDecimal.ZERO) capByWeight++
                if (o.maxDeficit > BigDecimal.ZERO && o.maxDeficit.compareTo(o.paceCap) == 0) capByPace++
                if (o.goalReached) reached++
                if (i.intensity == Intensity.HARD) hard++
                if (i.weightKg == null && t.deficitKcal > 0.0) weightless++

                // Non-increasing in pace: the same person, every faster pace never eats more.
                val targets = listOf(0.0, 0.25, 0.5, 0.75).map { p ->
                    checkNotNull(TargetCalculator.calculate(i.copy(paceKgPerWeek = p, direction = if (p == 0.0) WeightDirection.HOLD else WeightDirection.LOSE)).kcal)
                }
                assertThat(targets).`as`("non-increasing in pace, $i").isSortedAccordingTo(Comparator.reverseOrder())
            }
            val base = i.goalKg ?: i.weightKg
            if (base == null) assertThat(t.proteinG).isNull() else assertThat(t.proteinG).`as`("protein, $i").isGreaterThan(0)
        }

        // Non-vacuity: every branch the invariant is about was actually reached.
        assertThat(floored).isGreaterThan(300)
        assertThat(capByWeight).isGreaterThan(300)
        assertThat(capByPace).isGreaterThan(300)
        assertThat(reached).isGreaterThan(300)
        assertThat(noExpenditure).isGreaterThan(300)
        assertThat(hard).isGreaterThan(300)
        assertThat(weightless).isGreaterThan(300)
        assertThat(flooredByRmr).`as`("ADR 0033: floor-applied worlds whose floor is the body data's RMR").isGreaterThan(300)
    }

    @Test
    fun `the body data's resting expenditure is the floor when Garmin reported no BMR (ADR 0033 section 5_4_2)`() {
        val t = TargetCalculator.calculate(input(e = 2100.0, pace = 0.75, weight = 80.0).copy(source = ExpenditureSource.BODY, bodyRestingKcal = 1615.2))

        assertThat(t.kcal).isEqualTo(1616)
        assertThat(t.floorApplied).isTrue()
        assertThat(t.source).isEqualTo(ExpenditureSource.BODY)
    }

    @Test
    fun `the floor basis names what set the floor, GARMIN, BODY or NONE (ADR 0033 E35)`() {
        val base = input(e = 2100.0, pace = 0.75, weight = 80.0)

        assertThat(TargetCalculator.calculate(base.copy(bmrKcal = 1300.0, bodyRestingKcal = 1615.2)).floorBasis).isEqualTo(FloorBasis.GARMIN)
        assertThat(TargetCalculator.calculate(base.copy(bodyRestingKcal = 1615.2)).floorBasis).isEqualTo(FloorBasis.BODY)
        assertThat(TargetCalculator.calculate(base).floorBasis).isEqualTo(FloorBasis.NONE)
        // A B that does not rise above the 1200 minimum did not set the floor.
        assertThat(TargetCalculator.calculate(base.copy(bmrKcal = 1100.0)).floorBasis).isEqualTo(FloorBasis.NONE)
        assertThat(TargetCalculator.calculate(base.copy(bodyRestingKcal = 1200.0)).floorBasis).isEqualTo(FloorBasis.NONE)
        // Without any expenditure there is no target, and its basis follows the same rule.
        assertThat(TargetCalculator.calculate(base.copy(expenditureKcal = null, source = ExpenditureSource.NONE, bmrKcal = 1500.0)).floorBasis).isEqualTo(FloorBasis.GARMIN)
    }

    @Test
    fun `a Garmin BMR is the floor's B even when the body data's RMR is higher, and 1200 stays the lowest floor`() {
        val garmin = TargetCalculator.calculate(input(e = 2100.0, pace = 0.75, weight = 80.0, bmr = 1300.0).copy(bodyRestingKcal = 1615.2))
        val low = TargetCalculator.calculate(input(e = 1500.0, pace = 0.75, weight = 80.0).copy(source = ExpenditureSource.BODY, bodyRestingKcal = 1000.0))

        // 2100 - 825 = 1275 rounds to 1280, under the Garmin floor of 1300 (the RMR of 1615 is not used while Garmin reports a BMR).
        assertThat(garmin.kcal).isEqualTo(1300)
        assertThat(low.kcal).isEqualTo(1200)
    }
}
