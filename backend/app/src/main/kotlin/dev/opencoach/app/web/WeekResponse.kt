package dev.opencoach.app.web

import dev.opencoach.core.food.FuelAdvice
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.WeekPlan
import dev.opencoach.core.planner.ProposalView
import dev.opencoach.core.planner.WeekMessage
import dev.opencoach.core.planner.WeekView
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val CLOCK_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** Local wall-clock `HH:mm`, the time format of the planner endpoints (ADR 0021 section 9). */
internal fun LocalTime.clockTime(): String = format(CLOCK_TIME)

/** `GET /api/week` (ADR 0021 section 9, R4, R5, R6, R17). Times are local wall-clock `HH:mm` in the sync zone. */
data class PlannedWeekResponse(
    val week: String,
    val from: LocalDate,
    val to: LocalDate,
    val view: String,
    val accepted: PlanResponse?,
    val draft: PlanResponse?,
    val days: List<PlannedDayResponse>,
    val proposals: List<ProposalResponse>,
    val acceptedToday: List<WorkoutResponse>,
    val coach: WeekCoachResponse,
    /** ADR 0051 section 6.3: the Sunday message of this week; null on every other week and moment. */
    val message: WeekMessageResponse?,
)

/** ADR 0051 section 6.3: [kind] PROPOSAL (OPEN, TAKEN or SKIPPED, with [planId]), EMPTY, FIXED (with [fixedCount]) or PAUSE. */
data class WeekMessageResponse(val kind: String, val state: String, val planId: Long?, val fixedCount: Int?, val madeAt: Instant)

/** [fallbackReason] is set for `source=FALLBACK` plans (R5): the clients render `draft.fallback.*` words. */
data class PlanResponse(
    val id: Long,
    val status: String,
    val source: String?,
    val fallbackReason: String?,
    val focus: String,
    val createdAt: Instant,
    val mealieSync: String,
    /** ADR 0051 section 6.3: the Sunday job made this plan, whatever became of its message. */
    val sunday: Boolean,
)

data class BusyResponse(val start: String, val end: String, val sport: String? = null)

data class PlannedDayResponse(
    val date: LocalDate,
    val busy: List<BusyResponse>,
    val allDayBusy: Boolean,
    val workouts: List<WorkoutResponse>,
    /** Plan meals, and the person's fixed meals of that weekday (ADR 0022 F15.5), in slot order. */
    val meals: List<DayMealResponse>,
    val checkinEnergy: Int?,
    val callLevel: String?,
    /**
     * ADR 0022 F25.2: `PLANNED` on a day of the current weigh plan, `DONE` when that day also has a Garmin weigh-in of its local date,
     * null on every other day (a weigh-in on an unplanned day is not shown). Never a weight value.
     */
    val weighIn: String? = null,
)

/** [why] is null in a FALLBACK plan (R18). */
data class WorkoutResponse(
    /** The plan row's id; a stable NEGATIVE number for an item that is not a plan row (see [occurrenceId], ADR 0025 A17 a). */
    val id: Long,
    val kind: String,
    val title: String,
    val intensity: String,
    val start: String,
    val minutes: Int,
    val why: String?,
    val status: String,
    val statusManual: Boolean,
    val adjustedBy: List<String>,
    val activityId: Long?,
    val fixed: Boolean,
    /** ADR 0026 section 4: the person's own workout (`/api/workouts/templates/{id}`) this planned workout follows; null for a plain one. */
    val workoutId: Long?,
    /** ADR 0025 A15: `fx:<date>:<HH:mm>` (a fixed session without a plan row) or `ov:<id>` (a one-off session); null for a plan row. Status changes go to `PATCH /api/week/occurrences/{occurrenceId}`. */
    val occurrenceId: String?,
    /** ADR 0022 F22: food around a long run, ride or swim, only with the carb guide on and a known weight; null otherwise (and on every response but `GET /api/week`). */
    val fuel: FuelResponse? = null,
)

/** Carbs before and after in grams, carbs during in grams per hour, protein after in grams (a guideline for athletes). */
data class FuelResponse(val beforeCarbsG: Int, val duringMinGPerHour: Int, val duringMaxGPerHour: Int, val afterCarbsG: Int, val afterProteinG: Int)

/** An entry of a day's `meals`: a plan meal ([MealResponse]) or a fixed meal ([FixedMealDayResponse]). */
sealed interface DayMealResponse

data class MealResponse(
    val id: Long,
    val slot: String,
    val recipeId: String,
    val recipeName: String,
    val servings: Int,
    val kcalPerServing: Double?,
    val mealieStatus: String,
) : DayMealResponse

/** ADR 0022 F15.5: `id` and `recipeId` are null, `fixed` is true; [kcal] is the sum of the meal's items. */
data class FixedMealDayResponse(
    val id: Long?,
    val fixed: Boolean,
    val fixedMealId: String,
    val slot: String,
    val recipeId: String?,
    val recipeName: String,
    val kcal: Double,
) : DayMealResponse

data class ProposalChangeResponse(val intensity: String?, val kind: String?, val start: String?, val minutes: Int?, val rest: Boolean, val date: LocalDate?)

/** R6: [workout] is the accepted item as it is now. */
data class ProposalWorkoutResponse(val date: LocalDate, val start: String, val kind: String, val title: String, val intensity: String, val minutes: Int)

data class ProposalResponse(
    val id: Long,
    val workoutId: Long,
    val trigger: String,
    val status: String,
    val source: String,
    val change: ProposalChangeResponse,
    val why: String,
    val createdAt: Instant,
    val workout: ProposalWorkoutResponse,
)

data class WeekCoachResponse(val available: Boolean, val enabled: Boolean, val providerName: String?)

internal fun PlanWorkout.toResponse(source: PlanSource?, fuel: FuelAdvice? = null) = WorkoutResponse(
    id, kind.name, title, intensity.name, start.clockTime(), minutes, why.takeIf { source != PlanSource.FALLBACK }, status.name, statusManual, adjustedBy, activityId, fixed,
    workoutId, occurrenceId, fuel?.let { FuelResponse(it.beforeCarbsG, it.duringMinGPerHour, it.duringMaxGPerHour, it.afterCarbsG, it.afterProteinG) },
)

internal fun PlanMeal.toResponse() = MealResponse(id, slot.name, recipeId, recipeName, servings, kcalPerServing, mealieStatus.name)

internal fun WeekPlan.toResponse(sunday: Boolean) = PlanResponse(id, status.name, source?.name, fallbackReason?.name, focus, createdAt, mealieSync.name, sunday)

internal fun WeekMessage.toResponse() = WeekMessageResponse(kind.name, state.name, planId, fixedCount, madeAt)

internal fun ProposalView.toResponse(): ProposalResponse = ProposalResponse(
    id = proposal.id, workoutId = proposal.workoutId, trigger = proposal.trigger.name, status = proposal.status.name, source = proposal.source.name,
    change = ProposalChangeResponse(proposal.change.intensity?.name, proposal.change.kind?.name, proposal.change.start?.clockTime(), proposal.change.minutes, proposal.change.rest, proposal.change.date),
    why = proposal.why, createdAt = proposal.createdAt,
    workout = ProposalWorkoutResponse(workout.date, workout.start.clockTime(), workout.kind.name, workout.title, workout.intensity.name, workout.minutes),
)

internal fun WeekView.toResponse(): PlannedWeekResponse {
    val shownSource = (draft ?: accepted)?.source
    val acceptedSource = accepted?.source
    return PlannedWeekResponse(
        week = IsoWeeks.id(weekStart), from = weekStart, to = weekEnd, view = view.name,
        accepted = accepted?.let { it.toResponse(it.id == sundayPlanId) }, draft = draft?.let { it.toResponse(it.id == sundayPlanId) },
        days = days.map { d ->
            PlannedDayResponse(
                d.date, d.busy.map { BusyResponse(it.start.clockTime(), it.end.clockTime(), it.sport?.name) }, d.allDayBusy,
                d.workouts.map { it.toResponse(shownSource, fuel[it.id]) },
                (d.meals.map { it.slot to it.toResponse() } + d.fixedMeals.map { it.slot to FixedMealDayResponse(null, true, it.fixedMealId, it.slot.name, null, it.name, it.kcal) })
                    .sortedBy { it.first }.map { it.second },
                d.checkinEnergy, d.callLevel?.name, d.weighIn?.name,
            )
        },
        proposals = proposals.map { it.toResponse() },
        acceptedToday = acceptedToday.map { it.toResponse(acceptedSource, fuel[it.id]) },
        coach = WeekCoachResponse(coachAvailable, coachEnabled, providerName),
        message = message?.toResponse(),
    )
}
