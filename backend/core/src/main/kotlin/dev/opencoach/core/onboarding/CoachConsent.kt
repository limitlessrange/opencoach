package dev.opencoach.core.onboarding

import dev.opencoach.core.garmin.GarminMode

/** The twelve parts of "what the coach gets" (ADR 0033 section 3.4), declared in the order the server returns them. */
enum class ConsentPart { RECOVERY, FEEL, WORKOUTS, WEIGHT, SPOTS, JOURNAL, GOALS, FREE_TIME, RECIPES, FOOD, ESTIMATES, CHAT }

/** ADR 0033 section 3.4 with the removals of section 3.3: the consent list follows the switches and the Garmin mode. Pure. */
object CoachConsent {
    /** All twelve parts minus those of every off function, and RECOVERY when the mode is not CONNECTED. */
    fun sends(active: ActiveFunctions, mode: GarminMode): List<ConsentPart> {
        val removed = buildSet {
            if (!active.week) add(ConsentPart.FREE_TIME)
            if (!active.food) addAll(listOf(ConsentPart.RECIPES, ConsentPart.FOOD, ConsentPart.ESTIMATES))
            if (!active.weight) add(ConsentPart.WEIGHT)
            if (mode != GarminMode.CONNECTED) add(ConsentPart.RECOVERY)
        }
        return ConsentPart.entries.filter { it !in removed }
    }

    /** The off functions in the order WEEK, FOOD, WEIGHT. */
    fun off(active: ActiveFunctions): List<FunctionName> = FunctionName.COACH_SCOPED.filter { !active.isOn(it) }
}
