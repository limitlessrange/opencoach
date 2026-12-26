package dev.opencoach.core.status.port

import dev.opencoach.core.fitness.port.FitnessQueries
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.DateRange
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * One stored activity as the status needs it (ADR 0014 section 6). [lastHeartRate] is only filled when
 * [durationSeconds] is null (the ADR 0007 section 1 end fallback).
 */
data class StatusSession(
    val id: Long,
    val typeKey: String?,
    val name: String?,
    val startTime: Instant,
    val startTimeLocal: LocalDateTime,
    val durationSeconds: Double?,
    val lastHeartRate: Instant?,
    val aerobicTrainingEffect: Double?,
    val anaerobicTrainingEffect: Double?,
    val trainingLoad: Double?,
    val trainingEffectLabel: String?,
    /** `activity.distance_meters` (ADR 0014 S16c); null when Garmin did not report one. */
    val distanceMeters: Double? = null,
)

/** One `daily_progress` snapshot with a stress value (ADR 0005). */
data class ProgressPoint(val date: LocalDate, val observedAt: Instant, val stressAvg: Int)

/** Read port of `GET /api/status` (ADR 0014 section 6). SQL only in the adapter; every rule is core's. */
interface StatusQueries : FitnessQueries {
    /** `sleep.first_synced_at` by calendar date in [range]; dates without a value are absent (V9, S20). */
    fun sleepArrivals(userId: UserId, range: DateRange): Map<LocalDate, Instant>

    /** Activities with a start time whose LOCAL start date is in [range], ascending by start, then id. */
    fun sessions(userId: UserId, range: DateRange): List<StatusSession>

    /** Snapshots of the dates in [range] with a non-null `stress_avg`, ascending by observed time. */
    fun progressSnapshots(userId: UserId, range: DateRange): List<ProgressPoint>
}
