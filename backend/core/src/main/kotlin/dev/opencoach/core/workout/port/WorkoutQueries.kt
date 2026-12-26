package dev.opencoach.core.workout.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.HeartRateSample
import dev.opencoach.core.model.HeartRateZoneRow
import dev.opencoach.core.model.RoutePoint
import dev.opencoach.core.workout.TypeCount
import dev.opencoach.core.workout.WorkoutCursor
import dev.opencoach.core.workout.WorkoutActivity
import java.time.Instant
import java.time.LocalDate

/**
 * Read port for the workout response view (ADR 0007 §2). SQL only in the adapter; the window, overlap, drop,
 * downsampling and comparison logic is core's. Activities without a `start_time` are never returned.
 */
interface WorkoutQueries {
    fun activity(userId: UserId, id: Long): WorkoutActivity?

    /**
     * `start_time DESC, activity_id DESC`; [type] is an exact `type_key`. [before] is a keyset position: rows with
     * `start_time < t OR (start_time = t AND id < cursor.id)`; a cursor without id is an exclusive instant.
     */
    fun activities(userId: UserId, type: String?, before: WorkoutCursor?, limit: Int): List<WorkoutActivity>

    /** Non-null type keys only, all time, count descending, then type key ascending. */
    fun typeCounts(userId: UserId): List<TypeCount>

    /**
     * Activities of [typeKey] earlier than the activity (start [before], id [beforeId]), newest first. ADR 0048 R12: earlier means
     * ordered by (start, id): `start_time < before OR (start_time = before AND id < beforeId)`.
     */
    fun earlierOfType(userId: UserId, typeKey: String, before: Instant, beforeId: Long, limit: Int): List<WorkoutActivity>

    /** Activities with `from <= start_time < toExclusive`, oldest first. */
    fun startingBetween(userId: UserId, from: Instant, toExclusive: Instant): List<WorkoutActivity>

    /** Activities whose `start_time_local` falls on [date], oldest first. */
    fun startingOnLocalDate(userId: UserId, date: LocalDate): List<WorkoutActivity>

    /**
     * ADR 0027 N4 (d): the latest of an activity's first arrival here (`first_synced_at`) and the time its feel was last saved
     * (`activity_feel.updated_at`), over the user's activities of local [date]. [from] until [toExclusive] is that date in the sync
     * zone, used for rows without a local start time. Null when there is no activity or no such time (a row from before V44 has no
     * arrival time and never counts).
     */
    fun latestChangeOn(userId: UserId, date: LocalDate, from: Instant, toExclusive: Instant): Instant?

    /** Ordered by timestamp; empty if none. */
    fun heartRate(userId: UserId, activityId: Long): List<HeartRateSample>

    /** The last stored sample per activity; activities without samples are absent. */
    fun lastHeartRateTimestamps(userId: UserId, activityIds: Collection<Long>): Map<Long, Instant>

    /** Stored route points in time order (lat/lon in degrees; core-internal); empty when none. */
    fun routePoints(userId: UserId, activityId: Long): List<RoutePoint>

    fun heartRateZones(userId: UserId, sport: String): HeartRateZoneRow?

    /** `sleep_end` per wake date in `[from, to]`; dates without a row or without `sleep_end` are absent. */
    fun sleepEnds(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, Instant>
}
