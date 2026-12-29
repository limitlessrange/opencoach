package dev.opencoach.core.plan

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0021 section 3.1. The planner maps it 1:1 onto the level of the call (HARD is GO); enum order is the order of effort. */
enum class Intensity {
    REST, EASY, NORMAL, HARD;

    /** One step lower, null below EASY (that is a rest day). */
    fun lowered(): Intensity? = when (this) {
        HARD -> NORMAL
        NORMAL -> EASY
        else -> null
    }
}

/** ADR 0021 section 3.1: the Garmin `typeKey`s that count as doing it (DONE matching, section 4.1). */
enum class PlannedKind(val typeKeys: Set<String>, val defaultMinutes: Int) {
    STRENGTH(setOf("strength_training"), 45),
    RUN(setOf("running", "treadmill_running", "trail_running"), 40),
    BASKETBALL(setOf("basketball"), 60),
    YOGA(setOf("yoga"), 40),
    CYCLING(setOf("cycling", "indoor_cycling", "road_biking", "mountain_biking"), 60),
    WALK(setOf("walking", "hiking"), 30),

    /** Also matched by any STRETCHING journal entry (ADR 0016). */
    MOBILITY(setOf("yoga", "pilates", "breathwork"), 20),
    SWIM(setOf("lap_swimming", "open_water_swimming"), 40),

    /** Never auto-matches. */
    OTHER(emptySet(), 30);

    companion object {
        /** The first kind whose type keys contain [typeKey]; YOGA before MOBILITY for `yoga`. Null for an unmapped key. */
        fun ofTypeKey(typeKey: String?): PlannedKind? = typeKey?.let { key -> entries.firstOrNull { key in it.typeKeys } }
    }
}

enum class WorkoutStatus { PLANNED, DONE, SKIPPED, MOVED }

enum class PlanStatus { GENERATING, DRAFT, FAILED, ACCEPTED, ARCHIVED, DISCARDED }

enum class PlanSource { MODEL, FALLBACK }

/** Why a plan is a FALLBACK (ADR 0021 R5): the coach is off, has no model, or gave no usable answer. */
enum class FallbackReason { OFF, NOT_CONFIGURED, FAILED }

/** `week_plan.mealie_sync` and `planned_meal.mealie_status`. */
enum class MealieSync { NONE, PENDING, DONE, FAILED }

/** One planned workout. [id] is 0 until stored. [adjustedBy] holds guardrail ids (`G1`...) of deterministic changes. */
data class PlanWorkout(
    val id: Long = 0,
    val date: LocalDate,
    val kind: PlannedKind,
    val title: String,
    val intensity: Intensity,
    val start: LocalTime,
    val minutes: Int,
    val why: String?,
    val status: WorkoutStatus = WorkoutStatus.PLANNED,
    val statusManual: Boolean = false,
    val activityId: Long? = null,
    val adjustedBy: List<String> = emptyList(),
    val fixed: Boolean = false,
    /** The time was changed by an accepted proposal (the status MOVED may be replaced by DONE and must come back, R25.6). */
    val moved: Boolean = false,
    /** ADR 0026 section 4: the person's own workout this session follows (from a fixed session with a `workoutId`); null otherwise. */
    val workoutId: Long? = null,
    /** ADR 0025 A15: set only for an item that is not a plan row (`fx:<date>:<HH:mm>` a derived fixed session, `ov:<id>` a one-off); [id] is 0 then. */
    val occurrenceId: String? = null,
)

/** One planned meal; [recipeName] and [kcalPerServing] are snapshots of the Mealie recipe at draft time. */
data class PlanMeal(
    val id: Long = 0,
    val date: LocalDate,
    val slot: MealSlot,
    val recipeId: String,
    val recipeName: String,
    val kcalPerServing: Double?,
    val servings: Int,
    val mealieEntryId: String? = null,
    val mealieStatus: MealieSync = MealieSync.NONE,
)

data class WeekPlan(
    val id: Long,
    val weekStart: LocalDate,
    val status: PlanStatus,
    val source: PlanSource?,
    val fallbackReason: FallbackReason?,
    val focus: String,
    val mealieSync: MealieSync,
    val createdAt: Instant,
    val acceptedAt: Instant?,
    /** The last change of the plan's status; of a DISCARDED plan the moment it was discarded (ADR 0051 H25). */
    val updatedAt: Instant,
)

/** What a finished draft stores. */
data class PlanContent(
    val source: PlanSource,
    val fallbackReason: FallbackReason?,
    val focus: String,
    val workouts: List<PlanWorkout>,
    val meals: List<PlanMeal>,
)

/** T1-T4 are the adjust triggers; CHAT is a proposal the model made in a chat turn (ADR 0021 R28.1): no trigger has to keep holding for it. */
enum class ProposalTrigger {
    T1, T2, T3, T4, CHAT,

    /** ADR 0021 R44: the person's own "Verplaats naar..."; the only trigger whose proposal may carry a [ProposalChange.date]. */
    USER,
    ;

    /** CHAT and USER proposals live until the end of their local day; no trigger has to keep holding for them (R28.1, R44.5). */
    val lastsItsDay: Boolean get() = this == CHAT || this == USER
}

enum class ProposalStatus { OPEN, ACCEPTED, DISMISSED, EXPIRED }

/** ADR 0021 section 4.2: a suggested change to one item. A null field is "unchanged". */
data class ProposalChange(
    val intensity: Intensity? = null,
    val kind: PlannedKind? = null,
    val start: LocalTime? = null,
    val minutes: Int? = null,
    val rest: Boolean = false,
    /** ADR 0021 R44: the new day; only a [ProposalTrigger.USER] proposal carries one. */
    val date: LocalDate? = null,
)

data class Proposal(
    val id: Long,
    val planId: Long,
    val workoutId: Long,
    val trigger: ProposalTrigger,
    val status: ProposalStatus,
    val source: PlanSource,
    val change: ProposalChange,
    val why: String,
    val createdAt: Instant,
    /** When it was dismissed, accepted or expired; null while OPEN. */
    val resolvedAt: Instant? = null,
)

/** The errors of the planner endpoints; [code] is the ProblemDetail `code`. */
class PlannerException(val error: PlannerError) : RuntimeException(error.message)

enum class PlannerError(val message: String) {
    DRAFT_EXISTS("A draft for this week exists already"),
    PAST_WEEK("This week is over"),
    NOT_A_DRAFT("This plan is not a draft"),
    NOT_ACCEPTED("This plan is not accepted"),

    /** ADR 0051 H25: an answer to the Sunday proposal is taken back only on the local day it was given. */
    UNDO_OVER("This can no longer be undone"),

    /** ADR 0051 H25: something happened to the plan since, and undo never throws that away. */
    PLAN_IN_USE("The plan is already in use"),
    PLAN_NOT_FOUND("No such plan"),
    PLANNED_WORKOUT_NOT_FOUND("No such planned workout"),
    PROPOSAL_OPEN("This workout has an open proposal already"),
    MOVE_NOT_VALID("This workout cannot be moved to that day"),
    PROPOSAL_NOT_FOUND("No such proposal"),
    PROPOSAL_CLOSED("This proposal is closed"),
    INVALID_STATUS("The status must be DONE, SKIPPED or PLANNED"),
    INVALID_ANSWER("The answer must be TAKEN or SKIPPED"),
    INVALID_WEEK("The week must look like 2026-W49"),
    INVALID_LANGUAGE("The language must be nl or en"),
}
