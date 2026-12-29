package dev.opencoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.math.abs

/**
 * ADR 0033 section 5.4.1 and 5.4.4 (ADR 0022 F30): `E_b` in the order of `E`, the hand-over to the adaptive estimate without a jump, the
 * clamp to +-25 % of `E_b`, and a Garmin `E_g` taking over once it has 4 of 7 days.
 */
class ExpenditureEstimatorBodyTest {
    private val today = LocalDate.of(2026, 12, 5)
    private val eb = 2000.0

    private fun day(back: Int, garmin: Double? = null, bmr: Double? = null, intake: Double? = null) =
        DayFacts(today.minusDays(back.toLong()), garmin, bmr, intake, incomplete = false)

    private fun days(range: IntRange, build: (Int) -> DayFacts): Map<LocalDate, DayFacts> = range.map(build).associateBy { it.date }

    /** A flat weight with grip OK: four weigh-ins on days 28, 19, 10 and 1 before today, all 80 kg (slope 0, so measured = mean intake). */
    private val flat: Map<LocalDate, Double> = listOf(28, 19, 10, 1).associate { today.minusDays(it.toLong()) to 80.0 }

    /** One weigh-in: grip SPARSE here and in every earlier window, so a kept `E_a` has expired (F24.8.2). */
    private val sparse: Map<LocalDate, Double> = mapOf(today.minusDays(1) to 80.0)

    /** [complete] fully logged days of [intake] kcal (days 1..complete), no Garmin. */
    private fun logged(complete: Int, intake: Double) = days(1..28) { day(it, intake = if (it <= complete) intake else null) }

    @Test
    fun `without a Garmin E_b is the expenditure, source BODY`() {
        val e = ExpenditureEstimator.estimate(today, logged(5, 2200.0), flat, null, eb)

        assertThat(e.source).isEqualTo(ExpenditureSource.BODY)
        assertThat(e.expenditureKcal).isEqualTo(eb)
        assertThat(e.garminKcal).isNull()
        assertThat(e.adaptiveKcal).isNull()
        assertThat(e.bodyKcal).isEqualTo(eb)
    }

    @Test
    fun `without body data and without a Garmin there is no expenditure, as before`() {
        val e = ExpenditureEstimator.estimate(today, logged(5, 2200.0), flat, null, null)

        assertThat(e.source).isEqualTo(ExpenditureSource.NONE)
        assertThat(e.expenditureKcal).isNull()
    }

    @Test
    fun `the hand-over day is seeded from E_b - no jump from the BODY target to the first adaptive one`() {
        val dayBefore = ExpenditureEstimator.estimate(today, logged(13, 2600.0), flat, null, eb)
        val handOver = ExpenditureEstimator.estimate(today, logged(14, 2600.0), flat, null, eb)

        assertThat(dayBefore.source).isEqualTo(ExpenditureSource.BODY)
        assertThat(handOver.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        // measured 2600 is clamped to 1.25 * 2000 = 2500; seeded: 0.8 * 2000 + 0.2 * 2500 = 2100.
        assertThat(handOver.adaptiveKcal).isCloseTo(2100.0, within(1e-9))
        assertThat(abs(checkNotNull(handOver.expenditureKcal) - checkNotNull(dayBefore.expenditureKcal))).isLessThanOrEqualTo(0.2 * 0.25 * eb + 1e-9)
    }

    @Test
    fun `a newly learned value is clamped to 75 to 125 percent of E_b before smoothing`() {
        val high = ExpenditureEstimator.estimate(today, logged(20, 4000.0), flat, null, eb)
        val low = ExpenditureEstimator.estimate(today, logged(20, 1250.0), flat, null, eb)
        val inside = ExpenditureEstimator.estimate(today, logged(20, 2100.0), flat, null, eb)

        assertThat(high.adaptiveKcal).isCloseTo(0.8 * eb + 0.2 * 2500.0, within(1e-9))
        assertThat(low.adaptiveKcal).isCloseTo(0.8 * eb + 0.2 * 1500.0, within(1e-9))
        assertThat(inside.adaptiveKcal).isCloseTo(0.8 * eb + 0.2 * 2100.0, within(1e-9))
    }

    @Test
    fun `a stored E_a is the seed when there is one, and the clamp still follows E_b`() {
        val e = ExpenditureEstimator.estimate(today, logged(20, 4000.0), flat, 2300.0, eb)

        assertThat(e.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(e.adaptiveKcal).isCloseTo(0.8 * 2300.0 + 0.2 * 2500.0, within(1e-9))
    }

    @Test
    fun `a Garmin with 3 of 7 days leaves E_b in place, with 4 of 7 days E_g takes over and E_b is not used`() {
        val three = ExpenditureEstimator.estimate(today, days(1..28) { day(it, garmin = if (it <= 3) 2800.0 else null) }, flat, null, eb)
        val four = ExpenditureEstimator.estimate(today, days(1..28) { day(it, garmin = if (it <= 4) 2800.0 else null) }, flat, null, eb)

        assertThat(three.source).isEqualTo(ExpenditureSource.BODY)
        assertThat(three.expenditureKcal).isEqualTo(eb)
        assertThat(four.source).isEqualTo(ExpenditureSource.GARMIN)
        assertThat(four.expenditureKcal).isEqualTo(2800.0)
    }

    @Test
    fun `with E_g the clamp and the seed follow E_g and E_b is never the seed`() {
        val facts = days(1..28) { day(it, garmin = if (it <= 7) 2800.0 else null, intake = if (it <= 20) 4000.0 else null) }

        val e = ExpenditureEstimator.estimate(today, facts, flat, null, eb)

        // clamped to 1.25 * 2800 = 3500, then seeded from E_g: 0.8 * 2800 + 0.2 * 3500 = 2940 (from E_b it would be 2300)
        assertThat(e.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(e.adaptiveKcal).isCloseTo(2940.0, within(1e-9))
    }

    @Test
    fun `a kept E_a that expired falls back to E_g, else E_b`() {
        val withoutGarmin = ExpenditureEstimator.estimate(today, logged(20, 2600.0), sparse, 2300.0, eb)
        val withGarmin = ExpenditureEstimator.estimate(today, days(1..28) { day(it, garmin = if (it <= 7) 2800.0 else null, intake = if (it <= 20) 2600.0 else null) }, sparse, 2300.0, eb)

        assertThat(withoutGarmin.source).isEqualTo(ExpenditureSource.BODY)
        assertThat(withoutGarmin.expenditureKcal).isEqualTo(eb)
        assertThat(withGarmin.source).isEqualTo(ExpenditureSource.GARMIN)
    }

    @Test
    fun `a complete day without Garmin kcal still needs 1200 kcal logged`() {
        assertThat(ExpenditureEstimator.isComplete(day(1, intake = 1199.0))).isFalse()
        assertThat(ExpenditureEstimator.isComplete(day(1, intake = 1200.0))).isTrue()
    }
}
