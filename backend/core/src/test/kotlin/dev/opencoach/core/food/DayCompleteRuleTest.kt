package dev.opencoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.random.Random

/** ADR 0022 F38, pure: when a logged day is complete (the guess held to the usual burn, the person's word, the reason a day gets). */
class DayCompleteRuleTest {
    private val date = LocalDate.of(2026, 12, 10)

    private fun facts(
        total: Double? = 2600.0,
        usual: Double? = 2600.0,
        intake: Double? = 1400.0,
        incomplete: Boolean = false,
        complete: Boolean = false,
    ) = DayFacts(date, total, 1700.0, intake, incomplete, complete, usual)

    /** The rule of ADR 0022 section 3 before F38, written out again so the property below does not lean on the code under test. */
    private fun oldRule(day: DayFacts): Boolean {
        if (day.incomplete) return false
        val intake = day.intakeKcal ?: return false
        val threshold = day.garminTotalKcal?.takeIf { it > 0.0 }?.let { 0.5 * it } ?: 1200.0
        return intake >= threshold
    }

    @Test
    fun `a hard training day does not ask for more food than a usual day`() {
        // burned 4085, usual 2700: half of the lower is 1350, not 2042.5
        val hard = facts(total = 4085.0, usual = 2700.0, intake = 1760.0)

        assertThat(ExpenditureEstimator.isComplete(hard)).isTrue()
        assertThat(ExpenditureEstimator.logStatus(hard)).isEqualTo(LogStatus.ENOUGH)
        assertThat(ExpenditureEstimator.isComplete(hard.copy(intakeKcal = 1349.0))).isFalse()
        assertThat(ExpenditureEstimator.isComplete(hard.copy(intakeKcal = 1350.0))).isTrue()
    }

    @Test
    fun `a day that burned less than usual is held to its own total`() {
        val light = facts(total = 2000.0, usual = 2700.0, intake = 999.0)

        assertThat(ExpenditureEstimator.logStatus(light)).isEqualTo(LogStatus.LOW)
        assertThat(ExpenditureEstimator.isComplete(light.copy(intakeKcal = 1000.0))).isTrue()
    }

    @Test
    fun `every day that was complete before stays complete`() {
        val random = Random(38)
        repeat(5_000) {
            val total = listOf(null, 0.0, random.nextDouble(500.0, 6000.0)).random(random)
            val day = DayFacts(
                date, total, 1700.0, listOf(null, random.nextDouble(0.0, 5000.0)).random(random),
                incomplete = random.nextInt(5) == 0, complete = false, usualBurnKcal = listOf(null, random.nextDouble(1200.0, 5000.0)).random(random),
            )
            if (oldRule(day)) assertThat(ExpenditureEstimator.isComplete(day)).describedAs("$day").isTrue()
        }
    }

    @Test
    fun `under four days with a Garmin total the day's own total counts`() {
        fun usual(known: Int) = ExpenditureEstimator.usualBurn(List(28) { if (it < known) 2700.0 else null })

        assertThat(usual(3)).isNull()
        assertThat(usual(4)).isEqualTo(2700.0)
        // no usual burn: the day's own total alone, as before F38
        val own = facts(total = 4085.0, usual = usual(3), intake = 1760.0)
        assertThat(ExpenditureEstimator.logStatus(own)).isEqualTo(LogStatus.LOW)
        assertThat(ExpenditureEstimator.logStatus(own.copy(usualBurnKcal = usual(4)))).isEqualTo(LogStatus.ENOUGH)
    }

    @Test
    fun `a Garmin total of 0 counts as unknown, in the usual burn too`() {
        assertThat(ExpenditureEstimator.usualBurn(listOf(0.0, 0.0, 2600.0, 2600.0, 2600.0, 2800.0))).describedAs("zeros are not days").isEqualTo(2650.0)
        assertThat(ExpenditureEstimator.usualBurn(listOf(0.0, 2600.0, 2600.0, 2600.0))).isNull()
        assertThat(ExpenditureEstimator.logStatus(facts(total = 0.0, usual = 2700.0, intake = 1199.0))).isEqualTo(LogStatus.LOW)
        assertThat(ExpenditureEstimator.logStatus(facts(total = 0.0, usual = 2700.0, intake = 1200.0))).isEqualTo(LogStatus.ENOUGH)
    }

    @Test
    fun `a day with a Garmin total missing keeps 1200 whatever the usual burn`() {
        val missing = facts(total = null, usual = 4000.0, intake = 1199.0)

        assertThat(ExpenditureEstimator.logStatus(missing)).isEqualTo(LogStatus.LOW)
        assertThat(ExpenditureEstimator.logStatus(missing.copy(intakeKcal = 1200.0))).isEqualTo(LogStatus.ENOUGH)
    }

    @Test
    fun `said complete wins over the guess`() {
        val said = facts(intake = 300.0, complete = true)

        assertThat(ExpenditureEstimator.isComplete(said)).isTrue()
        assertThat(ExpenditureEstimator.logStatus(said)).isEqualTo(LogStatus.CONFIRMED)
    }

    @Test
    fun `said incomplete wins over the guess`() {
        val said = facts(intake = 5000.0, incomplete = true)

        assertThat(ExpenditureEstimator.isComplete(said)).isFalse()
        assertThat(ExpenditureEstimator.logStatus(said)).isEqualTo(LogStatus.MARKED)
    }

    @Test
    fun `a day without food is never complete, whatever was said`() {
        listOf(facts(intake = null), facts(intake = null, complete = true), facts(intake = null, incomplete = true)).forEach {
            assertThat(ExpenditureEstimator.isComplete(it)).isFalse()
            assertThat(ExpenditureEstimator.logStatus(it)).isNull()
        }
    }

    @Test
    fun `the two statements exclude each other`() {
        assertThatThrownBy { facts(incomplete = true, complete = true) }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
