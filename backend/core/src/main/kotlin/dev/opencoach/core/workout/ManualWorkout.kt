package dev.opencoach.core.workout

import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlannedKind
import java.time.Instant
import java.time.LocalDate

/**
 * The fields of a manual workout (ADR 0033 section 5.5), before it has an id. [intensity] is EASY, NORMAL or HARD (REST is not a workout);
 * [planItem] is the Week id as the API gives it (a positive plan row or a negative occurrence number, ADR 0025 A17), only used on create.
 * The [title] is the person's own words: it never goes to the coach (section 7).
 */
data class ManualWorkoutDraft(
    val date: LocalDate,
    val kind: PlannedKind,
    val title: String?,
    val minutes: Int,
    val intensity: Intensity,
    val distanceKm: Double?,
    val planItem: Long?,
) {
    /** ADR 0048 R2: the title and the numbers are the person's own; a log line or an exception message cannot leak them. */
    override fun toString(): String = "ManualWorkoutDraft(redacted)"
}

/** One stored V47 `manual_workout`. Never an `activity`, never sent to Garmin. */
data class ManualWorkout(
    val id: Long,
    val date: LocalDate,
    val kind: PlannedKind,
    val title: String?,
    val minutes: Int,
    val intensity: Intensity,
    val distanceKm: Double?,
    val planItem: Long?,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    /** ADR 0048 R2. */
    override fun toString(): String = "ManualWorkout(redacted)"
}
