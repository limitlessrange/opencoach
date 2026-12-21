package dev.opencoach.core.onboarding

import dev.opencoach.core.garmin.GarminMode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0033 section 3.4: the twelve parts, minus the removals of section 3.3. */
class CoachConsentTest {
    private val all = listOf("RECOVERY", "FEEL", "WORKOUTS", "WEIGHT", "SPOTS", "JOURNAL", "GOALS", "FREE_TIME", "RECIPES", "FOOD", "ESTIMATES", "CHAT")

    private fun sends(active: ActiveFunctions, mode: GarminMode) = CoachConsent.sends(active, mode).map { it.name }

    @Test
    fun `all on and connected is the twelve parts in the ADR order`() {
        assertThat(sends(ActiveFunctions.ALL_ON, GarminMode.CONNECTED)).containsExactlyElementsOf(all)
        assertThat(CoachConsent.off(ActiveFunctions.ALL_ON)).isEmpty()
    }

    @Test
    fun `each off function removes exactly its parts`() {
        assertThat(sends(ActiveFunctions(false, true, true), GarminMode.CONNECTED)).containsExactlyElementsOf(all - "FREE_TIME")
        assertThat(sends(ActiveFunctions(true, false, true), GarminMode.CONNECTED)).containsExactlyElementsOf(all - setOf("RECIPES", "FOOD", "ESTIMATES"))
        assertThat(sends(ActiveFunctions(true, true, false), GarminMode.CONNECTED)).containsExactlyElementsOf(all - "WEIGHT")
    }

    @Test
    fun `a mode other than connected removes RECOVERY`() {
        for (mode in listOf(GarminMode.NONE, GarminMode.PENDING)) {
            assertThat(sends(ActiveFunctions.ALL_ON, mode)).containsExactlyElementsOf(all - "RECOVERY")
        }
    }

    @Test
    fun `off lists the off functions in the order week, food, weight`() {
        assertThat(CoachConsent.off(ActiveFunctions(false, false, false))).containsExactly(FunctionName.WEEK, FunctionName.FOOD, FunctionName.WEIGHT)
        assertThat(CoachConsent.off(ActiveFunctions(true, false, false))).containsExactly(FunctionName.FOOD, FunctionName.WEIGHT)
    }
}
