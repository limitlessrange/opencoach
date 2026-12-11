package dev.garmincoach.mobile.api

import kotlinx.serialization.Serializable

// Mirrors of ADR 0026 section 5 (the workout builder and the coach's focus). Ids are numbers. An unknown code decodes to UNKNOWN.
// The words are client copy (i18n/BuilderDict.kt); the server sends codes and the person's own texts only.

@Serializable(with = TemplateKind.S::class)
enum class TemplateKind {
    STRENGTH, MOBILITY, PLYOMETRIC, RUN, MIXED, UNKNOWN;
    object S : LenientEnumSerializer<TemplateKind>("TemplateKind", entries, UNKNOWN)
}

@Serializable(with = FocusStatus.S::class)
enum class FocusStatus {
    ACTIVE, CLOSED, UNKNOWN;
    object S : LenientEnumSerializer<FocusStatus>("FocusStatus", entries, UNKNOWN)
}

/**
 * One step of a workout (ADR 0026 section 2). Exactly one of [reps], [holdSeconds], [durationSeconds] is set. A step with an
 * [exerciseId] is a library step (photos and instructions come from the library, enriched on the single read); without one it is the
 * coach's own, shown with [how] and without photos. [photos] and [instructions] are read-only: they never go back in a PATCH.
 */
@Serializable
data class WorkoutStep(
    val exerciseId: String? = null,
    val name: String,
    val garmin: String? = null,
    val sets: Int = 1,
    val reps: Int? = null,
    val holdSeconds: Int? = null,
    val durationSeconds: Int? = null,
    val perSide: Boolean = false,
    val weightKg: Double? = null,
    val restSeconds: Int = 0,
    val how: String? = null,
    val why: String = "",
    /** Library steps only (GET one): how many photos the exercise has. */
    val photos: Int? = null,
    /** Library steps only (GET one): the instruction steps in the request language. */
    val instructions: List<String>? = null,
    /** Ruling B13 (GET only, read-only): the part word of the open spot this step loads, in the request language; null = none. */
    val loadsSpot: String? = null,
) {
    val library: Boolean get() = exerciseId != null
}

/** A step as the PATCH sends it: the stored fields only (no photos, no instructions). */
@Serializable
data class WorkoutStepInput(
    val exerciseId: String?,
    val name: String,
    val garmin: String?,
    val sets: Int,
    val reps: Int?,
    val holdSeconds: Int?,
    val durationSeconds: Int?,
    val perSide: Boolean,
    val weightKg: Double?,
    val restSeconds: Int,
    val how: String?,
    val why: String,
)

fun WorkoutStep.toInput() = WorkoutStepInput(exerciseId, name, garmin, sets, reps, holdSeconds, durationSeconds, perSide, weightKg, restSeconds, how, why)

/** One of the person's own workouts (GET /api/workouts/templates and .../{id}). */
@Serializable
data class WorkoutTemplate(
    val id: Long,
    val name: String,
    val kind: TemplateKind = TemplateKind.UNKNOWN,
    val minutes: Int = 0,
    val focusId: Long? = null,
    /** ADR 0026 ruling B1: the focus it serves (id and topic), so the page needs no second read; null = none. */
    val focus: FocusRef? = null,
    val steps: List<WorkoutStep> = emptyList(),
    /** B1: the fixed sessions that point to this workout (weekday and start). */
    val schedule: List<ScheduleSlot> = emptyList(),
    val createdAt: String? = null,
    val updatedAt: String? = null,
)

@Serializable
data class FocusRef(val id: Long, val topic: String)

@Serializable
data class ScheduleSlot(val weekday: Weekday, val start: String)

@Serializable
data class WorkoutTemplates(val workouts: List<WorkoutTemplate> = emptyList())

/** What the coach and the person agreed to work on (GET /api/coach/focus). [outcome] is null until it is closed. */
@Serializable
data class CoachFocus(
    val id: Long,
    val topic: String,
    val conclusion: String = "",
    val status: FocusStatus = FocusStatus.UNKNOWN,
    val reviewOn: String? = null,
    val createdAt: String? = null,
    val outcome: String? = null,
)

@Serializable
data class CoachFocusList(val focus: List<CoachFocus> = emptyList())
