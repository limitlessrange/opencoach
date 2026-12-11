package dev.garmincoach.core.port

import dev.garmincoach.core.food.BodyProfile
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.weight.ManualWeighIn
import dev.garmincoach.core.workout.ManualWorkout
import dev.garmincoach.core.workout.ManualWorkoutDraft
import java.time.Instant
import java.time.LocalDate

/** V47 `manual_weigh_in` (ADR 0033 section 5.3). SQL only in the adapter; every call names the user (ADR 0019). Never writes `weight_entry`. */
interface ManualWeights {
    /** Stores [weigh] for its date; a second one for the same date replaces it. */
    fun upsert(userId: UserId, weigh: ManualWeighIn)

    /** Removes the weigh-in of [date]; a no-op when there is none. */
    fun delete(userId: UserId, date: LocalDate)

    /** The user's manual weigh-ins with a date in [from]..[to] (inclusive), oldest first. */
    fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<ManualWeighIn>

    /** The user's latest manual weigh-in with a date up to [upTo], however old; null when there is none. */
    fun latest(userId: UserId, upTo: LocalDate): ManualWeighIn?
}

/** V47 `manual_workout` (ADR 0033 section 5.5). SQL only in the adapter; every call names the user. The service checks the mode and the ranges first. */
interface ManualWorkouts {
    /** Stores [draft] (its `planItem` included) and returns the row with its new id; [at] is `createdAt` and `updatedAt`. */
    fun insert(userId: UserId, draft: ManualWorkoutDraft, at: Instant): ManualWorkout

    /** Replaces the fields of workout [id] except `planItem` (ignored on edit, section 9); null when the user has no such workout (also another user's id). */
    fun update(userId: UserId, id: Long, draft: ManualWorkoutDraft, at: Instant): ManualWorkout?

    /** Clears the plan link of workout [id] (ADR 0033 E27: an edit that changes the date unlinks); a no-op when the user has no such workout. */
    fun unlink(userId: UserId, id: Long)

    /** Deletes workout [id] and returns the row it had (the service reverts its linked plan item); null when there was none, also another user's id. */
    fun delete(userId: UserId, id: Long): ManualWorkout?

    /** The user's workout [id], or null. */
    fun find(userId: UserId, id: Long): ManualWorkout?

    /** The user's workouts with a date in [from]..[to] (inclusive), newest first (date, then id), at most [limit]. */
    fun list(userId: UserId, from: LocalDate, to: LocalDate, limit: Int): List<ManualWorkout>
}

/** V47 `body_profile` (ADR 0033 section 5.4): one row per user, all four fields required. Sensitive: never logged (`BodyProfile.toString` redacts). */
interface BodyProfiles {
    /** The user's row, or null without one. */
    fun find(userId: UserId): BodyProfile?

    /** Inserts or replaces the user's row. */
    fun save(userId: UserId, profile: BodyProfile)

    /** Removes the user's row; a no-op when there is none. */
    fun delete(userId: UserId)
}
