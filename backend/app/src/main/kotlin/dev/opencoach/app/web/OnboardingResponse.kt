package dev.opencoach.app.web

import dev.opencoach.core.onboarding.FunctionState
import dev.opencoach.core.onboarding.FunctionsView
import dev.opencoach.core.onboarding.OnboardingView
import dev.opencoach.core.onboarding.Why
import java.time.Instant
import java.time.LocalDate

/** ADR 0033 section 9 `GET /api/onboarding`: own DTO, never the core type. */
data class OnboardingResponse(val show: Boolean, val step: String, val completedAt: Instant?, val completedVia: String?)

fun OnboardingView.toResponse() = OnboardingResponse(show, step.name, completedAt, completedVia?.name)

data class WhyResponse(val code: String, val n: Int?)

data class FunctionResponse(val on: Boolean, val why: WhyResponse?)

data class CoachFunctionResponse(val on: Boolean)

/** ADR 0033 section 9 `GET /api/functions`. [garmin] is the section 1 mode, [garminAnswer] `YES | NO | null`. */
data class FunctionsResponse(
    val garmin: String,
    val garminAnswer: String?,
    val fixed: Boolean,
    val week: FunctionResponse,
    val food: FunctionResponse,
    val weight: FunctionResponse,
    val coach: CoachFunctionResponse,
    val energy: EnergyFunctionResponse,
    val onCount: Int,
    val onCountAll: Int,
    val coachSends: List<String>,
    val coachOff: List<String>,
    val planning: PlanningResponse,
)

/** ADR 0051 section 6.1: the answer to "Hulp bij plannen", no function and no part of the counts. [nextOn] is a date; [paused] = three proposals in a row were ignored (H20). */
data class PlanningResponse(val on: Boolean, val chosen: Boolean, val ask: Boolean, val nextOn: LocalDate, val paused: Boolean)

private fun Why.toResponse() = WhyResponse(code.name, n)

private fun FunctionState.toResponse() = FunctionResponse(on, why?.toResponse())

fun FunctionsView.toResponse() = FunctionsResponse(
    garmin = garmin.name,
    garminAnswer = garminAnswer?.name,
    fixed = fixed,
    week = week.toResponse(),
    food = food.toResponse(),
    weight = weight.toResponse(),
    coach = CoachFunctionResponse(coachOn),
    energy = EnergyFunctionResponse(energy.on, energy.why?.toResponse(), energyConsent.name),
    onCount = onCount,
    onCountAll = onCountAll,
    coachSends = coachSends.map { it.name },
    coachOff = coachOff.map { it.name },
    planning = PlanningResponse(planning.on, planning.chosen, planning.ask, planning.nextOn, planning.paused),
)
