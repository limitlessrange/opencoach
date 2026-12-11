package dev.garmincoach.core.builder

import java.time.Instant
import java.time.LocalDate

/** ADR 0026 section 2: what a workout of the builder is about. */
enum class WorkoutKind { STRENGTH, MOBILITY, PLYOMETRIC, RUN, MIXED }

/**
 * One step of a workout (ADR 0026 section 2). Exactly one of [reps], [holdSeconds] and [durationSeconds] is set. A step with an
 * [exerciseId] takes its name, photos, instructions and [garmin] key from the curated library (ADR 0016); a step without one is
 * the coach's own and carries [how].
 */
data class WorkoutStep(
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

/** The person's own workout template (`workout_template`, V28). [id] is 0 until stored. */
data class Workout(
    val id: Long,
    val name: String,
    val kind: WorkoutKind,
    val minutes: Int,
    val focusId: Long?,
    val steps: List<WorkoutStep>,
    val createdAt: Instant,
    val updatedAt: Instant,
)

enum class FocusStatus { ACTIVE, CLOSED }

/** What the coach and the person agreed to work on (`coach_focus`, V28, ADR 0026 section 3). */
data class Focus(
    val id: Long,
    val topic: String,
    val conclusion: String,
    val status: FocusStatus,
    val reviewOn: LocalDate,
    val createdAt: Instant,
    val closedAt: Instant? = null,
    val outcome: String? = null,
)

/** The limits of ADR 0026 sections 2 and 3, in one place. */
object BuilderLimits {
    const val NAME_MAX = 80
    const val MINUTES_MIN = 5
    const val MINUTES_MAX = 180
    const val STEPS_MIN = 1
    const val STEPS_MAX = 30
    const val SETS_MIN = 1
    const val SETS_MAX = 10
    const val REPS_MIN = 1
    const val REPS_MAX = 100
    const val HOLD_MIN = 5
    const val HOLD_MAX = 600
    const val DURATION_MIN = 10
    const val DURATION_MAX = 3600
    const val WEIGHT_MAX = 400.0
    const val REST_MAX = 600
    const val HOW_MAX = 400
    const val WHY_MAX = 200
    const val TOPIC_MAX = 200
    const val CONCLUSION_MAX = 500
    const val OUTCOME_MAX = 200
    const val REVIEW_DAYS_MIN = 3
    const val REVIEW_DAYS_MAX = 60
    const val REVIEW_DAYS_DEFAULT = 14
}
