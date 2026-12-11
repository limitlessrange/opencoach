package dev.garmincoach.core.port

import dev.garmincoach.core.food.GarminFoodDay
import dev.garmincoach.core.food.ValidatedGarminFood
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.model.ActivityDetail
import dev.garmincoach.core.model.ActivityFile
import dev.garmincoach.core.model.ActivitySummary
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.model.BodyBatteryRecord
import dev.garmincoach.core.model.DailyHeartRate
import dev.garmincoach.core.model.DailySummary
import dev.garmincoach.core.model.FitnessAgeRecord
import dev.garmincoach.core.model.HeartRateZones
import dev.garmincoach.core.model.HrvRecord
import dev.garmincoach.core.model.ProgressSnapshot
import dev.garmincoach.core.model.RoutePoint
import dev.garmincoach.core.model.RouteStatus
import dev.garmincoach.core.model.SleepRecord
import dev.garmincoach.core.model.StressRecord
import dev.garmincoach.core.model.Vo2MaxRecord
import dev.garmincoach.core.model.WeightEntry
import dev.garmincoach.core.model.WeightGoal
import dev.garmincoach.core.sync.SyncRun
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncState
import dev.garmincoach.core.sync.SyncStream
import dev.garmincoach.core.sync.SyncTrigger
import java.time.Instant
import java.time.LocalDate

/**
 * Outbound persistence ports. Every write is an UPSERT on the natural key, so re-syncing the
 * same data is a no-op apart from refreshed values and `synced_at`. This is what makes sync idempotent.
 * Every call names the [UserId] whose rows it reads or writes (ADR 0019): keys are per user.
 */
interface WellnessRepository {
    fun upsertDailySummaries(userId: UserId, records: List<DailySummary>)
    fun upsertSleep(userId: UserId, records: List<SleepRecord>)
    fun upsertHrv(userId: UserId, records: List<HrvRecord>)
    fun upsertBodyBattery(userId: UserId, records: List<BodyBatteryRecord>)
    fun upsertStress(userId: UserId, records: List<StressRecord>)
    fun upsertVo2Max(userId: UserId, records: List<Vo2MaxRecord>)
    fun upsertDailyHeartRate(userId: UserId, records: List<DailyHeartRate>)
    fun upsertFitnessAge(userId: UserId, records: List<FitnessAgeRecord>)
    fun upsertHeartRateZones(userId: UserId, records: List<HeartRateZones>)
    fun upsertWeight(userId: UserId, records: List<WeightEntry>)

    /**
     * Stores one fetched WEIGHT chunk (ADR 0021 R11): the user's weigh-ins with a calendar date in [range] that are not in
     * [records] are deleted (the user removed them in Garmin), the others upserted, in one transaction.
     */
    fun replaceWeight(userId: UserId, range: DateRange, records: List<WeightEntry>)

    /** Stores the user's weight goal, replacing the previous one; null (Garmin has no goal) deletes it. */
    fun replaceWeightGoal(userId: UserId, goal: WeightGoal?)

    /**
     * Stores one fetched FOOD_LOG day (ADR 0022 section 4), in one transaction: the user's GARMIN entries of [date] whose
     * logId is not in [entries] are deleted (removed at Garmin, like ADR 0021 R11), the others upserted on
     * `(user, GARMIN, logId)`; `hidden` is the user's alone and never touched here; an [ValidatedGarminFood.invalid] one is stored with `invalid = true`.
     * [day] holds Garmin's totals; null (Garmin reported none) deletes the day's totals row.
     */
    fun replaceFoodLog(userId: UserId, date: LocalDate, day: GarminFoodDay?, entries: List<ValidatedGarminFood>)

    /**
     * ADR 0001 A2.4: the greatest date among the user's `garmin_food_day` rows and `GARMIN` `food_entry` rows; null when there are none.
     * One indexed read; the sync asks it once per run, only for the food log.
     */
    fun latestGarminFoodDate(userId: UserId): LocalDate?
}

/** Activity ids that still need detail and/or FIT processing (a `PENDING` status, not yet FAILED or UNAVAILABLE). */
data class PendingActivity(val activityId: Long, val needsDetail: Boolean, val needsFile: Boolean)

interface ActivityRepository {
    /**
     * Inserts new activities with detail + file PENDING; updates summary columns of known ones without resetting their status.
     * Returns the ids that were INSERTED (not stored before), for the activity poll (ADR 0001 A1.7); callers that do not care ignore it.
     */
    fun upsertSummaries(userId: UserId, records: List<ActivitySummary>): List<Long>

    /** Newest first (by start time), at most [limit]. */
    fun findPending(userId: UserId, limit: Int): List<PendingActivity>

    /** Stores the detail and marks it DONE. */
    fun saveDetail(userId: UserId, detail: ActivityDetail)

    /** Garmin has no (accessible) detail for this activity: UNAVAILABLE, never retried. */
    fun markDetailUnavailable(userId: UserId, activityId: Long, reason: String)

    /** Increments the attempt counter; sets FAILED once [maxAttempts] is reached. */
    fun recordDetailFailure(userId: UserId, activityId: Long, reason: String, maxAttempts: Int)

    /**
     * Stores the FIT bytes and REPLACES the HR samples and the route points of that activity; marks file DONE and
     * the route DONE (at least two points) or NONE. Atomic.
     */
    fun saveFile(userId: UserId, file: ActivityFile)
    fun markFileUnavailable(userId: UserId, activityId: Long, reason: String)

    /** Increments the attempt counter; sets FAILED once [maxAttempts] is reached. */
    fun recordFileFailure(userId: UserId, activityId: Long, reason: String, maxAttempts: Int)
}

/** Route backfill over stored FIT files (ADR 0009 §6). Reads and writes the local DB only. */
interface RouteBackfillRepository {
    /** Ids with `route_status = 'PENDING' AND file_status = 'DONE'`, newest first, at most [limit]. */
    fun pendingRouteIds(userId: UserId, limit: Int): List<Long>

    /** The stored FIT bytes; null when none are stored. */
    fun fitBytes(userId: UserId, activityId: Long): ByteArray?

    /** REPLACES the route points (delete + insert, one transaction) and sets route_status DONE. */
    fun saveRoute(userId: UserId, activityId: Long, points: List<RoutePoint>)

    /** Sets route_status to NONE or FAILED and removes any points. */
    fun markRoute(userId: UserId, activityId: Long, status: RouteStatus)
}

/** Decodes the route of a FIT file; implemented in app/garmin with the garmin-client decoder. Throws on a corrupt file. */
fun interface RouteDecoder {
    /** At most 500 points in time order; empty when fewer than two positioned records. */
    fun decode(fit: ByteArray): List<RoutePoint>
}

interface SyncStateRepository {
    fun find(userId: UserId, stream: SyncStream): SyncState?
    fun findAll(userId: UserId): List<SyncState>
    fun save(userId: UserId, state: SyncState)
}

interface SyncRunRepository {
    fun start(userId: UserId, trigger: SyncTrigger, at: Instant): SyncRun
    fun finish(userId: UserId, runId: Long, status: SyncRunStatus, at: Instant, error: String?)
    fun latest(userId: UserId): SyncRun?

    /** ADR 0001 A2.9: the newest run with status SUCCEEDED or PARTIAL and a `finished_at`; RUNNING and FAILED never count. */
    fun latestCompleted(userId: UserId): SyncRun?

    /** Marks every run still RUNNING as FAILED with [error] (a previous process died mid-run). Returns how many. */
    fun failStaleRuns(userId: UserId, at: Instant, error: String): Int
}

/** Intraday snapshots of today's running totals (ADR 0005). Append-only. */
interface ProgressSnapshotRepository {
    /** The snapshot of [date] with the greatest `observedAt`, if any. */
    fun latest(userId: UserId, date: LocalDate): ProgressSnapshot?

    /**
     * Idempotent per (user, date, observedAt): an existing row is left untouched. Returns true when a row was written,
     * false when the key already existed.
     */
    fun insert(userId: UserId, snapshot: ProgressSnapshot): Boolean
}
