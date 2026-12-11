package dev.garmincoach.mobile.api

import kotlinx.serialization.Serializable

// ADR 0033 section 9 (client batch O5): the onboarding flow's three calls. Fixtures: `docs/adr/0033-fixtures/onboarding-*.json`.

/** `WELCOME | GARMIN | FUNCTIONS | COACH`. A code this app does not know reads as [UNKNOWN] and is shown as Welkom (never a blank step). */
@Serializable(with = OnboardingStep.S::class)
enum class OnboardingStep(val key: String, /** The `{n}` of "Stap {n} van 3"; null for Welkom. */ val number: Int?) {
    WELCOME("welcome", null), GARMIN("garmin", 1), FUNCTIONS("functions", 2), COACH("coach", 3), UNKNOWN("welcome", null);

    object S : LenientEnumSerializer<OnboardingStep>("OnboardingStep", entries, UNKNOWN)

    /** The step the screens draw: an unknown code is Welkom. */
    val shown: OnboardingStep get() = if (this == UNKNOWN) WELCOME else this

    /** The step before this one (Terug); Welkom has none. */
    val previous: OnboardingStep? get() = when (shown) {
        GARMIN -> WELCOME
        FUNCTIONS -> GARMIN
        COACH -> FUNCTIONS
        else -> null
    }

    companion object {
        /** The step of a route argument (`welcome`, `garmin`, `functions`, `coach`); anything else is Welkom. */
        fun ofKey(key: String): OnboardingStep = entries.firstOrNull { it != UNKNOWN && it.key == key } ?: WELCOME
    }
}

/**
 * `GET /api/onboarding`, `PUT /api/onboarding {step}` and `POST /api/onboarding/finish {via}` answer this (ADR 0033 section 9). `show` is the
 * only thing the shell decides on; any answer that is not a 200 with a `show` boolean is "no flow".
 */
@Serializable
data class OnboardingView(
    val show: Boolean,
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val completedAt: String? = null,
    val completedVia: String? = null,
)

/** `PUT /api/onboarding`: every navigation writes the step it lands on. */
@Serializable
data class OnboardingStepInput(val step: String)

/** `POST /api/onboarding/finish`: `LATER` from Welkom, `DONE` from step 3. */
@Serializable
data class OnboardingFinishInput(val via: String)
