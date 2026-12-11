package dev.garmincoach.app.coach

import dev.garmincoach.app.auth.Role
import dev.garmincoach.core.onboarding.ActiveFunctions
import dev.garmincoach.core.onboarding.GarminMode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0033 section 3.3 "Aan de slag": which steps exist for each function and Garmin mode (pure, no database). */
class SetupStepsTest {
    private val allOn = ActiveFunctions.ALL_ON

    private fun ids(role: Role = Role.ADMIN, mode: GarminMode = GarminMode.CONNECTED, active: ActiveFunctions = allOn, modelLinked: Boolean = true): List<SetupStepId> =
        SetupSteps.of(
            role, mode, active, garminKey = true, goal = false, mealieServer = false, mealieToken = false, calendar = false, modelLinked = modelLinked, coachOn = false,
        ).map { it.id }

    @Test
    fun `all on and connected keeps today's list in today's order`() {
        assertThat(ids()).containsExactly(
            SetupStepId.GARMIN_KEY, SetupStepId.GOAL, SetupStepId.MEALIE_SERVER, SetupStepId.MEALIE_TOKEN, SetupStepId.CALENDAR, SetupStepId.COACH_MODEL, SetupStepId.COACH_ON,
        )
        assertThat(ids(role = Role.USER, modelLinked = false)).containsExactly(
            SetupStepId.GARMIN_KEY, SetupStepId.GOAL, SetupStepId.MEALIE_TOKEN, SetupStepId.CALENDAR, SetupStepId.COACH_MODEL,
        )
    }

    @Test
    fun `Weekplan off drops the calendar step`() {
        assertThat(ids(active = allOn.copy(week = false))).doesNotContain(SetupStepId.CALENDAR).contains(SetupStepId.MEALIE_TOKEN, SetupStepId.GOAL)
    }

    @Test
    fun `Eten off drops the Mealie steps, the goal stays while Gewicht is on`() {
        val steps = ids(active = allOn.copy(food = false))
        assertThat(steps).doesNotContain(SetupStepId.MEALIE_SERVER, SetupStepId.MEALIE_TOKEN).contains(SetupStepId.GOAL, SetupStepId.CALENDAR)
    }

    @Test
    fun `the goal step exists only while Eten or Gewicht is on`() {
        assertThat(ids(active = allOn.copy(weight = false))).contains(SetupStepId.GOAL)
        assertThat(ids(active = allOn.copy(food = false))).contains(SetupStepId.GOAL)
        assertThat(ids(active = allOn.copy(food = false, weight = false))).doesNotContain(SetupStepId.GOAL)
    }

    @Test
    fun `the Garmin key step is dropped for NONE and kept for PENDING and CONNECTED`() {
        assertThat(ids(mode = GarminMode.NONE)).doesNotContain(SetupStepId.GARMIN_KEY)
        assertThat(ids(mode = GarminMode.PENDING)).contains(SetupStepId.GARMIN_KEY)
        assertThat(ids(mode = GarminMode.CONNECTED)).contains(SetupStepId.GARMIN_KEY)
    }

    @Test
    fun `everything off and no Garmin leaves only the coach steps`() {
        val off = ActiveFunctions(week = false, food = false, weight = false)

        assertThat(ids(mode = GarminMode.NONE, active = off)).containsExactly(SetupStepId.COACH_MODEL, SetupStepId.COACH_ON)
        assertThat(ids(mode = GarminMode.NONE, active = off, modelLinked = false)).containsExactly(SetupStepId.COACH_MODEL)
    }

    @Test
    fun `done flags follow the facts of each step`() {
        val steps = SetupSteps.of(
            Role.ADMIN, GarminMode.CONNECTED, allOn, garminKey = true, goal = true, mealieServer = false, mealieToken = true, calendar = false, modelLinked = true, coachOn = true,
        )

        assertThat(steps.associate { it.id to it.done }).containsEntry(SetupStepId.GARMIN_KEY, true).containsEntry(SetupStepId.GOAL, true)
            .containsEntry(SetupStepId.MEALIE_SERVER, false).containsEntry(SetupStepId.MEALIE_TOKEN, true).containsEntry(SetupStepId.CALENDAR, false)
            .containsEntry(SetupStepId.COACH_MODEL, true).containsEntry(SetupStepId.COACH_ON, true)
    }
}
