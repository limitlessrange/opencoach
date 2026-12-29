package dev.opencoach.core.onboarding

import java.time.Instant
import java.time.LocalDate

/** The answer to "Heb je een Garmin?" (`user_onboarding.garmin_answer`, ADR 0033 section 8). Null = not answered. */
enum class GarminAnswer { YES, NO }

/**
 * The switchable functions (ADR 0033 section 3.1, ADR 0034 section 1): Weekplan, Eten, Gewicht and Energie. The coach is not one of them.
 * [ENERGY] is never part of what the coach is told (ADR 0034 section 2.4), so the coach's lists use [COACH_SCOPED].
 */
enum class FunctionName {
    WEEK, FOOD, WEIGHT, ENERGY;

    companion object {
        /** The three functions the coach's consent list and context follow (ADR 0033 sections 3.3, 3.4); Energie is not one of them. */
        val COACH_SCOPED: List<FunctionName> = listOf(WEEK, FOOD, WEIGHT)
    }
}

/**
 * The value every consumer reads, once per request or job (ADR 0033 section 3.1). [energy] (ADR 0034 section 1.1) is off unless the person
 * switched it on with the current consent; it defaults to off in every constructor and in [ALL_ON].
 */
data class ActiveFunctions(val week: Boolean, val food: Boolean, val weight: Boolean, val energy: Boolean = false) {
    fun isOn(function: FunctionName): Boolean = when (function) {
        FunctionName.WEEK -> week
        FunctionName.FOOD -> food
        FunctionName.WEIGHT -> weight
        FunctionName.ENERGY -> energy
    }

    companion object {
        /**
         * Weekplan, Eten and Gewicht on: existing users, and the reading where nothing of ADR 0033 may be hidden. Energie stays off here: it
         * needs the person's consent (ADR 0034 section 1.1), so no default and no fallback may switch it on.
         */
        val ALL_ON = ActiveFunctions(week = true, food = true, weight = true)
    }
}

/** Where the defaults of a fixed row came from (ADR 0033 section 3.2). */
enum class DefaultsFrom { EXISTING, EVIDENCE, PLAIN }

/**
 * One `user_functions` row (ADR 0033 sections 3.1, 8). `*Chosen` = the person touched that switch. Switches change only
 * through [dev.opencoach.core.onboarding.port.FunctionsRepository.set] (invariant I3).
 */
data class StoredFunctions(
    val active: ActiveFunctions,
    val weekChosen: Boolean,
    val foodChosen: Boolean,
    val weightChosen: Boolean,
    val defaultsFrom: DefaultsFrom,
    val fixedAt: Instant,
    val updatedAt: Instant,
    /** ADR 0034 section 1.1: the person touched the Energie switch (V50). */
    val energyChosen: Boolean = false,
    /** ADR 0051 H1 (V70): the answer to "Hulp bij plannen". Not a [FunctionName]: it is no switch of [active] and no count (H3). */
    val planningOn: Boolean = false,
    /** When the person last answered; null = never answered. */
    val planningChosenAt: Instant? = null,
    /** The Friday of the one weekend in which the question was on a screen (H1, H8). */
    val planningAskedOn: LocalDate? = null,
    /** ADR 0051 H20 (V71): since when the job sends no proposals, because three in a row were ignored; null = not paused. */
    val planningPausedAt: Instant? = null,
)

/** The step the person is on (ADR 0033 section 2). Declared in the flow's order. */
enum class OnboardingStep { WELCOME, GARMIN, FUNCTIONS, COACH }

/** How the flow ended (`user_onboarding.completed_via`): DONE from step 3, LATER from Welkom, EXISTING by V46 or bootstrap. */
enum class CompletedVia { DONE, LATER, EXISTING }

/** One `user_onboarding` row. [completedAt] and [completedVia] are both set or both null (CHECK in V46). */
data class StoredOnboarding(
    val step: OnboardingStep,
    val garminAnswer: GarminAnswer?,
    val completedAt: Instant?,
    val completedVia: CompletedVia?,
    val updatedAt: Instant,
) {
    val completed: Boolean get() = completedAt != null
}

/** A count of days with Garmin evidence and whether "none" is already certain (ADR 0033 section 3.2: positive evidence is known at once). */
data class Evidence(val days: Int, val known: Boolean)
