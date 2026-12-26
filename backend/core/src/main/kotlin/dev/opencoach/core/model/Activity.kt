package dev.opencoach.core.model

import java.time.Instant
import java.time.LocalDateTime

/** Activity as returned by activity search (`SummarizedActivityDTO`). */
data class ActivitySummary(
    val activityId: Long,
    val name: String?,
    /** `activityType.typeKey`, e.g. `basketball`, `yoga`, `running`. */
    val typeKey: String?,
    val startTimeLocal: LocalDateTime?,
    val startTime: Instant?,
    val durationSeconds: Double?,
    val distanceMeters: Double?,
    val averageHeartRate: Double?,
    val maxHeartRate: Double?,
    val calories: Double?,
    val aerobicTrainingEffect: Double?,
    val anaerobicTrainingEffect: Double?,
    val trainingLoad: Double?,
    /** Seconds in HR zone 1..5 (`hrTimeInZone_1..5`). */
    val hrTimeInZoneSeconds: List<Double?>,
    val raw: RawJson,
)

/** Full activity detail (`/activity-service/activity/{id}` -> `ActivitySummaryDTO`). */
data class ActivityDetail(
    val activityId: Long,
    val recoveryHeartRate: Int?,
    val trainingEffectLabel: String?,
    val bodyBatteryDifference: Double?,
    val raw: RawJson,
)

data class HeartRateSample(val timestamp: Instant, val bpm: Int)

/** The original activity file (FIT, extracted from Garmin's ZIP) and the HR series decoded from it. */
class ActivityFile(
    val activityId: Long,
    val fitBytes: ByteArray,
    val heartRate: List<HeartRateSample>,
    /** Downsampled GPS route (ADR 0009 §6); empty when the file has fewer than two positioned records. */
    val route: List<RoutePoint> = emptyList(),
) {
    override fun toString() =
        "ActivityFile(activityId=$activityId, ${fitBytes.size} bytes, ${heartRate.size} HR samples, ${route.size} route points)"
}

/** A positioned record in degrees. Stays in the DB/core mapping: never logged, never in an error, never in the API. */
class RoutePoint(
    val timestamp: Instant,
    val lat: Double,
    val lon: Double,
    val bpm: Int?,
    val speedMps: Double?,
) {
    override fun toString() = "RoutePoint(timestamp=$timestamp)"
    override fun equals(other: Any?) = other is RoutePoint && timestamp == other.timestamp && lat == other.lat &&
        lon == other.lon && bpm == other.bpm && speedMps == other.speedMps
    override fun hashCode() = java.util.Objects.hash(timestamp, lat, lon, bpm, speedMps)
}

/**
 * Outcome of the route decode of one stored FIT file (`activity.route_status`). [OFF]: the person's routes are off (ADR 0046 section 2.3), the
 * decoder's result was not kept and there are no points.
 */
enum class RouteStatus { PENDING, DONE, NONE, FAILED, OFF }

/** Lifecycle of fetching + decoding the FIT file of one activity. */
enum class ActivityFileStatus {
    PENDING,
    DONE,
    /** Garmin has no original file for this activity (e.g. manual entry). Not retried. */
    UNAVAILABLE,
    /** Gave up after repeated failures. Not retried automatically. */
    FAILED,
}

/** Lifecycle of fetching the detail JSON of one activity. Same states as [ActivityFileStatus]. */
enum class ActivityDetailStatus {
    PENDING,
    DONE,
    /** Garmin has no (accessible) detail for this activity: 404 or 403. Not retried. */
    UNAVAILABLE,
    /** Gave up after repeated failures. Not retried automatically. */
    FAILED,
}
