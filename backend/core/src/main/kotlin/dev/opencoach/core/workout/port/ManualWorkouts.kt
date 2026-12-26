package dev.opencoach.core.workout.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.workout.ManualWorkout
import dev.opencoach.core.workout.ManualWorkoutDraft
import java.time.Instant
import java.time.LocalDate

/** The reads other features take: the typed workouts without the right to change them (ADR 0045 section 7). */
interface ManualWorkoutQueries {
    /** The user's workout [id], or null. */
    fun find(userId: UserId, id: Long): ManualWorkout?

    /** The user's workouts with a date in [from]..[to] (inclusive), newest first (date, then id), at most [limit]. */
    fun list(userId: UserId, from: LocalDate, to: LocalDate, limit: Int): List<ManualWorkout>
}

/** V47 `manual_workout` (ADR 0033 section 5.5). SQL only in the adapter; every call names the user. The service checks the mode and the ranges first. */
interface ManualWorkouts : ManualWorkoutQueries {
    /** Stores [draft] (its `planItem` included) and returns the row with its new id; [at] is `createdAt` and `updatedAt`. */
    fun insert(userId: UserId, draft: ManualWorkoutDraft, at: Instant): ManualWorkout

    /** Replaces the fields of workout [id] except `planItem` (ignored on edit, section 9); null when the user has no such workout (also another user's id). */
    fun update(userId: UserId, id: Long, draft: ManualWorkoutDraft, at: Instant): ManualWorkout?

    /** Clears the plan link of workout [id] (ADR 0033 E27: an edit that changes the date unlinks); a no-op when the user has no such workout. */
    fun unlink(userId: UserId, id: Long)

    /** Deletes workout [id] and returns the row it had (the service reverts its linked plan item); null when there was none, also another user's id. */
    fun delete(userId: UserId, id: Long): ManualWorkout?
}
