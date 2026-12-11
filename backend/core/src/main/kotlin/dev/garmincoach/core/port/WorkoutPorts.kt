package dev.garmincoach.core.port

import dev.garmincoach.core.builder.Focus
import dev.garmincoach.core.builder.Workout
import dev.garmincoach.core.model.UserId
import java.time.Instant

/** `workout_template` (V28, ADR 0026 section 2). Every call names the user (ADR 0019): another user's id answers like an id nobody has. */
interface WorkoutRepository {
    /** The user's workouts, newest first. */
    fun list(userId: UserId): List<Workout>

    fun find(userId: UserId, id: Long): Workout?

    /** Like [find], the row locked until the transaction ends (a schedule and a delete meet here). Needs a transaction. */
    fun lock(userId: UserId, id: Long): Workout?

    /** Stores [workout] (its id is ignored) and returns it with the id. */
    fun insert(userId: UserId, workout: Workout): Workout

    /** Replaces name, kind, minutes, focus and steps of the stored workout and sets `updated_at`; false when there is no such workout. */
    fun update(userId: UserId, workout: Workout): Boolean

    /** Deletes the workout and clears `workout_id` of the planned workouts that point to it; false when there is no such workout. */
    fun delete(userId: UserId, id: Long): Boolean
}

/** `coach_focus` (V28, ADR 0026 section 3). Every call names the user. */
interface FocusRepository {
    /** Every focus of the user, ACTIVE ones first (earliest review first), then CLOSED ones (newest first). */
    fun list(userId: UserId): List<Focus>

    fun find(userId: UserId, id: Long): Focus?

    /** Stores [focus] (its id is ignored); [actionId] is the card that made it (a workout of the same turn finds it there). */
    fun insert(userId: UserId, focus: Focus, actionId: Long?): Focus

    /** The focus the card [actionId] made, null when it was not tapped. */
    fun byAction(userId: UserId, actionId: Long): Focus?

    /** ACTIVE to CLOSED with the outcome; null when there is no such focus or it is closed already. */
    fun close(userId: UserId, id: Long, outcome: String?, now: Instant): Focus?
}
