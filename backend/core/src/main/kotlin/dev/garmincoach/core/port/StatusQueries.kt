package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.model.Vo2MaxSport
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** One `vo2_max` row; both values as stored (nullable). */
data class Vo2Point(val date: LocalDate, val sport: Vo2MaxSport, val value: Double?, val preciseValue: Double?)

/** One `fitness_age` snapshot ("as of" [date]). */
data class FitnessAgePoint(val date: LocalDate, val fitnessAge: Double?, val chronologicalAge: Int?, val achievableFitnessAge: Double?)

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
interface StatusQueries {
    /** `sleep.first_synced_at` by calendar date in [range]; dates without a value are absent (V9, S20). */
    fun sleepArrivals(userId: UserId, range: DateRange): Map<LocalDate, Instant>

    /** VO2 max rows in [range], ascending by date, then sport. */
    fun vo2Max(userId: UserId, range: DateRange): List<Vo2Point>

    /** Fitness-age snapshots in [range], ascending by date. */
    fun fitnessAge(userId: UserId, range: DateRange): List<FitnessAgePoint>

    /** Activities with a start time whose LOCAL start date is in [range], ascending by start, then id. */
    fun sessions(userId: UserId, range: DateRange): List<StatusSession>

    /** Snapshots of the dates in [range] with a non-null `stress_avg`, ascending by observed time. */
    fun progressSnapshots(userId: UserId, range: DateRange): List<ProgressPoint>
}
