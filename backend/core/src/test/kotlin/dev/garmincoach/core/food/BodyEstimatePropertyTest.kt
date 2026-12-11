package dev.garmincoach.core.food

import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.WeightDirection
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.random.Random

/**
 * Invariant I1 of ADR 0033 section 6: the calorie start from body data stays inside ADR 0022's S2. The function is the chain
 * [BodyEstimate.of] -> [ExpenditureEstimator.estimate] -> [TargetCalculator.calculate], composed exactly as `TargetService.computeToday`
 * composes it. The oracle below writes the Mifflin constants, the PAL table, the order of `E`, the clamp, the seed and the floor as literals
 * and never calls the code under test.
 */
class BodyEstimatePropertyTest {
    private val today = LocalDate.of(2026, 12, 5)

    // ------------------------------------------------------------------------------------------------- the oracle (section 5.4, literals)

    private val sexTerm = mapOf(BodySex.MALE to 5.0, BodySex.FEMALE to -161.0, BodySex.UNSAID to -78.0)
    private val palOf = mapOf(BodyActivity.SITTING to 1.3, BodyActivity.STANDING to 1.5, BodyActivity.HEAVY to 1.7)

    private fun oracleRmr(w: Double, heightCm: Int, age: Int, sex: BodySex): Double = 10.0 * w + 6.25 * heightCm - 5.0 * age + sexTerm.getValue(sex)

    private fun oracleEb(rmr: Double, activity: BodyActivity): Double = minOf(5000.0, rmr * palOf.getValue(activity))

    /** One world of the predicate: everything the chain reads, plus what the oracle knows about it by construction. */
    private class World(
        val heightCm: Int,
        val age: Int,
        val sex: BodySex,
        val activity: BodyActivity,
        /** S2's W as `TargetService` would pass it (the latest weigh-in here). */
        val weightKg: Double,
        val weighInAgeDays: Int,
        /** Daily weigh-ins on an exact straight line over days 0..28 before today (grip OK, slope [kgPerDay]); else one weigh-in (grip SPARSE). */
        val line: Boolean,
        val kgPerDay: Double,
        val garminTotals: Map<Int, Double>,
        val garminBmrs: Map<Int, Double>,
        val intakes: Map<Int, Double>,
        val previousAdaptive: Double?,
        val direction: WeightDirection?,
        val pace: Double,
        val goalKg: Double?,
        val intensity: Intensity?,
        val carbGuide: Boolean,
    ) {
        override fun toString() =
            "World(h=$heightCm, age=$age, $sex, $activity, W=$weightKg, weighIn=$weighInAgeDays d, line=$line, slope=$kgPerDay, garmin=${garminTotals.size} days, " +
                "bmr=${garminBmrs.size} days, complete=${intakes.size}, prev=$previousAdaptive, $direction $pace, goal=$goalKg, $intensity, guide=$carbGuide)"
    }

    private val pairs = listOf(null to 0.0, WeightDirection.HOLD to 0.0, WeightDirection.LOSE to 0.25, WeightDirection.LOSE to 0.5, WeightDirection.LOSE to 0.75, WeightDirection.GAIN to 0.25, WeightDirection.GAIN to 0.5)

    private fun world(r: Random): World {
        val line = r.nextInt(3) == 0
        val weight = Math.round((30.0 + r.nextDouble() * 270.0) * 10) / 10.0
        val garminDays = listOf(0, 0, 0, 2, 3, 4, 5, 7)[r.nextInt(8)]
        val bmrDays = if (r.nextInt(3) == 0) 0 else r.nextInt(1, 8)
        val completeDays = listOf(0, 10, 13, 14, 18, 28)[r.nextInt(6)]
        val (direction, pace) = pairs[r.nextInt(pairs.size)]
        return World(
            heightCm = r.nextInt(120, 231),
            age = r.nextInt(18, 101),
            sex = BodySex.entries[r.nextInt(3)],
            activity = BodyActivity.entries[r.nextInt(3)],
            weightKg = weight,
            weighInAgeDays = if (line) 0 else r.nextInt(0, 61),
            line = line,
            kgPerDay = if (line) (r.nextDouble() - 0.5) * 0.1 else 0.0,
            garminTotals = (1..garminDays).associateWith { 1500.0 + r.nextDouble() * 1100.0 },
            garminBmrs = (1..bmrDays).associateWith { 1000.0 + r.nextDouble() * 1200.0 },
            // At least 1300 kcal, and Garmin totals are at most 2600, so every logged day is complete (half of Garmin's total, else 1200).
            intakes = (1..completeDays).associateWith { 1300.0 + r.nextDouble() * 3200.0 },
            previousAdaptive = if (r.nextInt(3) == 0) 1500.0 + r.nextDouble() * 2000.0 else null,
            direction = direction,
            pace = pace,
            goalKg = if (r.nextInt(3) == 0) null else 30.0 + r.nextDouble() * 270.0,
            intensity = listOf(null, Intensity.REST, Intensity.EASY, Intensity.NORMAL, Intensity.HARD)[r.nextInt(5)],
            carbGuide = r.nextBoolean(),
        )
    }

    private fun weighIns(w: World): Map<LocalDate, Double> =
        if (w.line) (0..28).associate { today.minusDays(it.toLong()) to w.weightKg - w.kgPerDay * it } else mapOf(today.minusDays(w.weighInAgeDays.toLong()) to w.weightKg)

    private fun facts(w: World): Map<LocalDate, DayFacts> = (1..28).associate { back ->
        val date = today.minusDays(back.toLong())
        date to DayFacts(date, w.garminTotals[back], w.garminBmrs[back], w.intakes[back], incomplete = false)
    }

    private class Run(val body: BodyEstimateResult?, val estimate: ExpenditureEstimate, val target: Target)

    /** The chain as `TargetService.computeToday` runs it. The estimator's weigh-ins exclude today, as `TargetService.weighIns` does. */
    private fun run(w: World, direction: WeightDirection? = w.direction, pace: Double = w.pace): Run {
        val profile = BodyProfile(w.heightCm, today.year - w.age, w.sex, w.activity, Instant.EPOCH)
        val body = BodyEstimate.of(profile, w.weightKg, today.minusDays(w.weighInAgeDays.toLong()), today)
        val estimate = ExpenditureEstimator.estimate(today, facts(w), weighIns(w).filterKeys { it.isBefore(today) }, w.previousAdaptive, body?.expenditureKcal)
        val target = TargetCalculator.calculate(
            TargetInput(
                expenditureKcal = estimate.expenditureKcal, source = estimate.source, paceKgPerWeek = pace, direction = direction,
                weightKg = w.weightKg, avg7Kg = w.weightKg, goalKg = w.goalKg, bmrKcal = estimate.bmrKcal, intensity = w.intensity,
                carbGuide = w.carbGuide, bodyRestingKcal = body?.restingKcal,
            ),
        )
        return Run(body, estimate, target)
    }

    @Test
    fun `property - the calorie start from body data follows the order of E, the formula, the floor, the S2 caps, the clamp and the seed`() {
        val r = Random(2026_12_05)
        var bodyWorlds = 0
        var floorFromRmr = 0
        var capped5000 = 0
        var seededHandOvers = 0
        var staleWeighIns = 0
        var garminOverBody = 0
        var adaptiveWorlds = 0
        repeat(20_000) {
            val w = world(r)
            val got = run(w)
            val target = got.target

            // ---- the oracle's own numbers
            val rmr = oracleRmr(w.weightKg, w.heightCm, w.age, w.sex)
            val eb = if (w.weighInAgeDays <= 30) oracleEb(rmr, w.activity) else null
            val reported = (1..7).mapNotNull { w.garminTotals[it] }
            val eg = if (reported.size >= 4) reported.average() else null
            val bmr = (1..7).mapNotNull { w.garminBmrs[it] }.takeIf { it.isNotEmpty() }?.average()
            val learns = w.line && w.intakes.size >= 14
            val reference = eg ?: eb
            val seed = w.previousAdaptive ?: if (eg == null) eb else null
            val measured = if (learns) w.intakes.values.average() - 7700.0 * w.kgPerDay else null
            val clamped = measured?.let { m -> reference?.let { m.coerceIn(0.75 * it, 1.25 * it) } ?: m }
            // A single weigh-in never has grip OK, in this window or in the 28 days before: nothing is learned and nothing is kept.
            val ea = clamped?.let { c -> seed?.let { 0.8 * it + 0.2 * c } ?: c }
            val (source, e) = when {
                ea != null -> ExpenditureSource.ADAPTIVE to ea
                eg != null -> ExpenditureSource.GARMIN to eg
                eb != null -> ExpenditureSource.BODY to eb
                else -> ExpenditureSource.NONE to null
            }

            // (a) the order of E
            assertThat(got.estimate.source).`as`("source, $w").isEqualTo(source)
            assertThat(target.source).`as`("target source, $w").isEqualTo(source)
            // (b) with BODY, E is min(5000, RMR * PAL); every source's E is the oracle's
            if (e == null) assertThat(got.estimate.expenditureKcal).`as`("no E, $w").isNull()
            else assertThat(got.estimate.expenditureKcal).`as`("E, $w").isCloseTo(e, within(1e-6))
            if (source == ExpenditureSource.BODY) assertThat(got.estimate.expenditureKcal).`as`("E_b, $w").isCloseTo(checkNotNull(eb), within(1e-6))
            // (e) a target exactly when there is an E
            assertThat(target.kcal == null).`as`("target null iff no E, $w").isEqualTo(e == null)
            if (e != null) {
                val kcal = checkNotNull(target.kcal)
                // (c) the floor: B = the Garmin BMR mean, else the RMR when body data and a recent W exist
                val b = bmr ?: if (eb != null) rmr else null
                val floor = maxOf(1200.0, b?.let { ceil(it) } ?: 0.0)
                assertThat(kcal.toDouble()).`as`("floor max(1200, ceil(B)), $w").isGreaterThanOrEqualTo(floor)
                // (d) the S2 properties of ADR 0022 section 2
                val kcalPerKgDay = 7700.0 / 7.0
                assertThat(target.deficitKcal).`as`("deficit <= 1000, $w").isLessThanOrEqualTo(1000.0 + 1e-9)
                assertThat(target.deficitKcal).`as`("deficit <= pace, $w").isLessThanOrEqualTo(w.pace * kcalPerKgDay + 1e-9)
                assertThat(target.deficitKcal).`as`("deficit <= 1 % of W a week, $w").isLessThanOrEqualTo(0.01 * w.weightKg * kcalPerKgDay + 1e-9)
                assertThat(target.surplusKcal).`as`("surplus <= 500, $w").isLessThanOrEqualTo(500.0 + 1e-9)
                assertThat(target.surplusKcal).`as`("surplus <= 0.5 % of W a week, $w").isLessThanOrEqualTo(0.005 * w.weightKg * kcalPerKgDay + 1e-9)
                assertThat(kcal.toDouble()).`as`("never more than 1000 below E, $w").isGreaterThanOrEqualTo(e - 1000.0)
                val lose = listOf(0.0, 0.25, 0.5, 0.75).map { p -> checkNotNull(run(w, if (p == 0.0) WeightDirection.HOLD else WeightDirection.LOSE, p).target.kcal) }
                assertThat(lose).`as`("non-increasing in pace for LOSE, $w").isSortedAccordingTo(Comparator.reverseOrder())

                if (source == ExpenditureSource.BODY) bodyWorlds++
                if (target.floorApplied && bmr == null && eb != null && ceil(rmr) > 1200.0) floorFromRmr++
            }
            // (f) a newly learned E_a with E_g null and E_b present lies in [0.75 E_b, 1.25 E_b] before smoothing (back-solved from the result)
            if (learns && eg == null && eb != null) {
                val result = checkNotNull(got.estimate.adaptiveKcal) { "learned, $w" }
                val seedUsed = checkNotNull(w.previousAdaptive ?: eb)
                val beforeSmoothing = (result - 0.8 * seedUsed) / 0.2
                assertThat(beforeSmoothing).`as`("clamped to E_b +-25 %, $w").isBetween(0.75 * eb - 1e-6, 1.25 * eb + 1e-6)
                if (w.previousAdaptive == null) seededHandOvers++
            }
            if (eb != null && rmr * palOf.getValue(w.activity) > 5000.0) capped5000++
            if (w.weighInAgeDays > 30) staleWeighIns++
            if (eg != null && eb != null && ea == null) garminOverBody++
            if (source == ExpenditureSource.ADAPTIVE) adaptiveWorlds++
        }

        // Non-vacuity: every branch the invariant is about was reached.
        assertThat(bodyWorlds).isGreaterThan(1000)
        assertThat(floorFromRmr).`as`("floor-applied BODY worlds whose floor is the RMR").isGreaterThan(100)
        assertThat(capped5000).`as`("worlds capped at 5000").isGreaterThan(10)
        assertThat(seededHandOvers).`as`("hand-overs seeded from E_b").isGreaterThan(100)
        assertThat(staleWeighIns).isGreaterThan(1000)
        assertThat(garminOverBody).`as`("E_g wins over E_b").isGreaterThan(500)
        assertThat(adaptiveWorlds).isGreaterThan(500)
    }

    @Test
    fun `property - E_b rises with weight, height and daily life, falls with age, and MALE above UNSAID above FEMALE`() {
        val r = Random(2026_12_06)
        repeat(5_000) {
            val h = r.nextInt(120, 230)
            val age = r.nextInt(19, 101)
            val w = 30.0 + r.nextDouble() * 269.0
            val sex = BodySex.entries[r.nextInt(3)]
            val activity = BodyActivity.entries[r.nextInt(3)]
            fun of(height: Int = h, a: Int = age, kg: Double = w, s: BodySex = sex, act: BodyActivity = activity) =
                checkNotNull(BodyEstimate.of(BodyProfile(height, today.year - a, s, act, Instant.EPOCH), kg, today, today))
            val base = of()
            val what = "h=$h age=$age W=$w $sex $activity"
            assertThat(of(kg = w + 1.0).expenditureKcal).`as`("W, $what").isGreaterThanOrEqualTo(base.expenditureKcal)
            assertThat(of(height = h + 1).expenditureKcal).`as`("height, $what").isGreaterThanOrEqualTo(base.expenditureKcal)
            assertThat(of(a = age - 1).expenditureKcal).`as`("age, $what").isGreaterThanOrEqualTo(base.expenditureKcal)
            val byPal = listOf(BodyActivity.SITTING, BodyActivity.STANDING, BodyActivity.HEAVY).map { of(act = it).expenditureKcal }
            assertThat(byPal).`as`("PAL, $what").isSorted()
            val bySex = listOf(BodySex.FEMALE, BodySex.UNSAID, BodySex.MALE).map { of(s = it) }
            assertThat(bySex.map { it.restingKcal }).`as`("sex strictly on RMR, $what").isSorted().doesNotHaveDuplicates()
            assertThat(bySex.map { it.expenditureKcal }).`as`("sex on E_b, $what").isSorted()
            // The oracle's own formula, with the age the formula judges: year(today) - birthYear.
            assertThat(base.restingKcal).`as`("RMR, $what").isCloseTo(oracleRmr(w, h, age, sex), within(1e-9))
            assertThat(base.expenditureKcal).`as`("E_b, $what").isCloseTo(oracleEb(oracleRmr(w, h, age, sex), activity), within(1e-9))
        }
    }

    @Test
    fun `liveness - 175 cm, 40 years, 75 kg, UNSAID, SITTING and a weigh-in today give a BODY target`() {
        val w = World(
            heightCm = 175, age = 40, sex = BodySex.UNSAID, activity = BodyActivity.SITTING, weightKg = 75.0, weighInAgeDays = 0, line = false,
            kgPerDay = 0.0, garminTotals = emptyMap(), garminBmrs = emptyMap(), intakes = emptyMap(), previousAdaptive = null,
            direction = null, pace = 0.0, goalKg = null, intensity = null, carbGuide = false,
        )

        val got = run(w)

        // RMR = 750 + 1093.75 - 200 - 78 = 1565.75; E_b = 1.3 * RMR = 2035.475; HOLD rounds to 2040.
        assertThat(got.target.source).isEqualTo(ExpenditureSource.BODY)
        assertThat(got.estimate.expenditureKcal).isCloseTo(2035.475, within(1e-9))
        assertThat(got.target.kcal).isEqualTo(2040)
        assertThat(got.target.proteinG).isEqualTo(135)
    }

    @Test
    fun `a weigh-in of 30 days ago still counts, one of 31 days ago does not, and an age under 18 never gives an estimate`() {
        val profile = BodyProfile(175, today.year - 40, BodySex.UNSAID, BodyActivity.SITTING, Instant.EPOCH)

        assertThat(BodyEstimate.of(profile, 75.0, today.minusDays(30), today)).isNotNull()
        assertThat(BodyEstimate.of(profile, 75.0, today.minusDays(31), today)).isNull()
        assertThat(BodyEstimate.of(profile, null, today, today)).isNull()
        assertThat(BodyEstimate.of(profile, 75.0, null, today)).isNull()
        assertThat(BodyEstimate.of(profile.copy(birthYear = today.year - 17), 75.0, today, today)).isNull()
        assertThat(BodyEstimate.of(profile.copy(birthYear = today.year - 18), 75.0, today, today)).isNotNull()
    }

    @Test
    fun `a body profile prints no value`() {
        val profile = BodyProfile(187, 1953, BodySex.FEMALE, BodyActivity.HEAVY, Instant.EPOCH)

        assertThat(profile.toString()).doesNotContain("187", "1953", "FEMALE", "HEAVY")
        assertThat(BodyDraft(187, 1953, "FEMALE", "HEAVY").toString()).doesNotContain("187", "1953", "FEMALE", "HEAVY")
    }
}
