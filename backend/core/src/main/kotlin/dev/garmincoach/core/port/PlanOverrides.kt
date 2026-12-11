package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.planner.WorkoutStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

enum class OverrideKind { FIXED_SKIPPED, EXTRA }

/** The session of an EXTRA override (stored as `session jsonb`). */
data class OverrideSession(val kind: PlannedKind, val title: String, val intensity: Intensity, val start: LocalTime, val minutes: Int)

/**
 * One row of `plan_override` (V32, ADR 0025 A15). FIXED_SKIPPED has [fixedStart] (the start of the profile's fixed session on
 * [date]) and a [status] of SKIPPED or DONE; EXTRA has a [session] (and the person's [workoutId] when it came from a workout card).
 */
data class PlanOverride(
    val id: Long,
    val date: LocalDate,
    val kind: OverrideKind,
    val fixedStart: LocalTime?,
    val status: WorkoutStatus,
    val session: OverrideSession?,
    val workoutId: Long?,
)

/** `plan_override` (ADR 0025 A15). Every call names the user (ADR 0019); SQL only in the adapter. */
interface PlanOverrideRepository {
    /** The overrides with a date in [from]..[to] (inclusive), oldest first. */
    fun inRange(userId: UserId, from: LocalDate, to: LocalDate): List<PlanOverride>

    fun find(userId: UserId, id: Long): PlanOverride?

    /** Stores (or replaces the status of) the FIXED_SKIPPED row of (date, fixedStart); deletes rows dated before [retainFrom]. */
    fun markFixed(userId: UserId, date: LocalDate, fixedStart: LocalTime, status: WorkoutStatus, now: Instant, retainFrom: LocalDate)

    /** Removes the FIXED_SKIPPED row of (date, fixedStart); true when there was one. */
    fun clearFixed(userId: UserId, date: LocalDate, fixedStart: LocalTime): Boolean

    /** Stores an EXTRA row; deletes rows dated before [retainFrom]. */
    fun addExtra(userId: UserId, date: LocalDate, session: OverrideSession, workoutId: Long?, now: Instant, retainFrom: LocalDate): PlanOverride

    /** Sets the status of an EXTRA row; false when there is none. */
    fun setExtraStatus(userId: UserId, id: Long, status: WorkoutStatus): Boolean
}
