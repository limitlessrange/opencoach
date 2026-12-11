package dev.garmincoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** S3 (ADR 0022 F22, proposal B5 section 3): named cases from the proposal and a property test against an oracle that does not call [CarbGuide]. */
class CarbGuideTest {
    private fun day(c: DayClass, longest: Int? = null) = TrainingDayResult(c, 0.0, 0, longest, null)

    private fun of(
        c: DayClass = DayClass.LONG, kcal: Int? = 3160, protein: Int? = 126, refKg: Double? = 70.0, longest: Int? = 120, enabled: Boolean = true, ref: RefWeight = RefWeight.WEIGHT,
    ) = CarbGuide.of(enabled, day(c, longest), kcal, protein, refKg, ref)

    @Test
    fun `Pieter's long day is 7 g per kilo, 490 g, not capped`() {
        val target = checkNotNull(of(kcal = 3160, protein = 126, refKg = 70.0).target)

        assertThat(target).isEqualTo(CarbTarget(490, 7, 490, false, DayClass.LONG, RefWeight.WEIGHT))
    }

    @Test
    fun `Emma's 3 hour ride asks 8 g per kilo, 520 g, and is capped to 455 g by the kcal target`() {
        val target = checkNotNull(of(kcal = 2870, protein = 117, refKg = 65.0, longest = 210).target)

        assertThat(target.gPerKg).isEqualTo(8)
        assertThat(target.guideG).isEqualTo(520)
        assertThat(target.g).isEqualTo(455)
        assertThat(target.capped).isTrue()
    }

    @Test
    fun `Sanne's rest day on goal weight is capped to 180 g`() {
        val target = checkNotNull(of(c = DayClass.REST, kcal = 1550, protein = 126, refKg = 70.0, longest = null, ref = RefWeight.GOAL).target)

        assertThat(target.g).isEqualTo(180)
        assertThat(target.guideG).isEqualTo(210)
        assertThat(target.capped).isTrue()
        assertThat(target.refKg).isEqualTo(RefWeight.GOAL)
    }

    @Test
    fun `a long day under 180 minutes asks 7 and from 180 minutes 8 g per kilo`() {
        assertThat(CarbGuide.gPerKg(DayClass.LONG, 179)).isEqualTo(7)
        assertThat(CarbGuide.gPerKg(DayClass.LONG, 180)).isEqualTo(8)
        assertThat(DayClass.entries.filter { it != DayClass.LONG }.map { CarbGuide.gPerKg(it, 400) }).containsExactly(3, 4, 5, 6)
    }

    @Test
    fun `off, no kcal target, no weight and no room each give no number for their own reason`() {
        assertThat(of(enabled = false)).isEqualTo(CarbOutcome(null, null))
        assertThat(of(kcal = null)).isEqualTo(CarbOutcome(null, null))
        assertThat(of(refKg = null, protein = null)).isEqualTo(CarbOutcome(null, CarbNone.NO_WEIGHT))
        assertThat(of(kcal = 1500, protein = 216, refKg = 120.0)).isEqualTo(CarbOutcome(null, CarbNone.NO_ROOM))
    }

    @Test
    fun `a light person on a rest day is lifted to the 130 g minimum when the kcal target has the room`() {
        val target = checkNotNull(of(c = DayClass.REST, kcal = 1800, protein = 72, refKg = 40.0, longest = null).target)

        assertThat(target.guideG).isEqualTo(120)
        assertThat(target.g).isEqualTo(130)
        assertThat(target.capped).isFalse()
    }

    // ------------------------------------------------------------------------------------------------- property

    /** The oracle: the largest multiple of 5 that fits the guideline and the kcal budget, found by counting up. */
    private fun oracle(c: DayClass, longest: Int?, kcal: Int, protein: Int, refKg: Double): Int? {
        val perKg = mapOf(DayClass.REST to 3, DayClass.LIGHT to 4, DayClass.MODERATE to 5, DayClass.HARD to 6).getOrElse(c) { if ((longest ?: 0) >= 180) 8 else 7 }
        val guide = perKg * refKg
        var fatFloor = 0
        while (9 * fatFloor < 0.20 * kcal) fatFloor++ // smallest whole number of fat grams that holds 20 % of the kcal
        val fits = { carbs: Int -> 4 * protein + 4 * carbs + 9 * fatFloor <= kcal }
        if (!fits(130)) return null
        var best = 130
        var g = 135
        while (g <= guide && fits(g)) { best = g; g += 5 }
        return best
    }

    @Test
    fun `property - null in exactly the four cases, else within 130 and the guideline, inside the kcal budget, a multiple of 5, monotone in class and kcal`() {
        val r = Random(2026_12_02)
        var capped = 0
        var lifted = 0
        var noRoom = 0
        var given = 0
        repeat(20_000) {
            val c = DayClass.entries[r.nextInt(DayClass.entries.size)]
            val longest = if (c == DayClass.LONG) 90 + r.nextInt(250) else null
            val kcal = 1200 + r.nextInt(3500)
            val refKg = 40.0 + r.nextDouble() * 100.0
            val protein = Math.round(1.8 * refKg).toInt()
            val out = of(c = c, kcal = kcal, protein = protein, refKg = refKg, longest = longest)
            val expected = oracle(c, longest, kcal, protein, refKg)

            if (expected == null) {
                noRoom++
                assertThat(out).`as`("no room: kcal $kcal protein $protein").isEqualTo(CarbOutcome(null, CarbNone.NO_ROOM))
            } else {
                given++
                val t = checkNotNull(out.target) { "a number is missing for $c $kcal $refKg" }
                val fat = Math.ceil(0.20 * kcal / 9.0).toInt()
                assertThat(t.g).`as`("oracle, $c $kcal $protein $refKg").isEqualTo(expected)
                assertThat(t.g).isBetween(130, maxOf(130, t.guideG + 2)) // guideG is the rounded guideline
                assertThat(4 * protein + 4 * t.g + 9 * fat).`as`("carbs never push kcal over").isLessThanOrEqualTo(kcal)
                assertThat(t.g % 5).isZero()
                if (t.capped) capped++
                if (t.g == 130 && t.gPerKg * refKg < 130) lifted++
                // Non-decreasing in the class with the same kcal and weight, and in kcal with the same class.
                val byClass = listOf(DayClass.REST, DayClass.LIGHT, DayClass.MODERATE, DayClass.HARD, DayClass.LONG).map { k ->
                    of(c = k, kcal = kcal, protein = protein, refKg = refKg, longest = 120).target?.g ?: 0
                }
                assertThat(byClass).`as`("monotone in the class").isSorted()
                val more = of(c = c, kcal = kcal + 100, protein = protein, refKg = refKg, longest = longest).target?.g ?: 0
                assertThat(more).`as`("monotone in kcal").isGreaterThanOrEqualTo(t.g)
            }
        }
        // Non-vacuity: every branch was reached.
        assertThat(given).isGreaterThan(5_000)
        assertThat(capped).isGreaterThan(500)
        assertThat(lifted).isGreaterThan(20)
        assertThat(noRoom).isGreaterThan(500)
    }

    @Test
    fun `gPerKg stays inside the ACSM range of its class`() {
        val ranges = mapOf(DayClass.REST to 3..5, DayClass.LIGHT to 3..5, DayClass.MODERATE to 5..7, DayClass.HARD to 6..10, DayClass.LONG to 6..12)
        for (c in DayClass.entries) for (longest in listOf(null, 90, 179, 180, 400)) {
            assertThat(CarbGuide.gPerKg(c, longest)).`as`("$c $longest").isBetween(ranges.getValue(c).first, ranges.getValue(c).last)
        }
    }
}
