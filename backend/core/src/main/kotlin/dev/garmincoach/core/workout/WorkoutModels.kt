package dev.garmincoach.core.workout

import dev.garmincoach.core.dashboard.HrvBand
import dev.garmincoach.core.dashboard.Metric
import dev.garmincoach.core.dashboard.Readiness
import dev.garmincoach.core.dashboard.ReadinessBand
import dev.garmincoach.core.route.Route
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** One stored activity as the workout queries return it: raw column values, nothing rounded. */
data class WorkoutActivity(
    val id: Long,
    val name: String?,
    val typeKey: String?,
    val startTime: Instant,
    val startTimeLocal: LocalDateTime?,
    val durationSeconds: Double?,
    val distanceMeters: Double?,
    val averageHeartRate: Double?,
    val maxHeartRate: Double?,
    val calories: Double?,
    val aerobicTrainingEffect: Double?,
    val anaerobicTrainingEffect: Double?,
    val trainingEffectLabel: String?,
    val trainingLoad: Double?,
    val bodyBatteryDifference: Double?,
    val recoveryHeartRate: Int?,
    /** Seconds in zone 1..5 as stored; null when the column is null. */
    val hrTimeInZoneSeconds: List<Double?>?,
    val hasHeartRate: Boolean,
    /** `route_status = DONE` (ADR 0009 §6). */
    val hasRoute: Boolean = false,
)

/** Only non-null `type_key` values are counted (ADR 0007 W1). */
data class TypeCount(val typeKey: String, val count: Int)

/**
 * Keyset position in the workout list, ordered `start_time DESC, activity_id DESC` (ADR 0007 W3). A null [id] is a
 * bare instant: everything strictly before [startTime]. The wire form is `<instant>_<id>`.
 */
data class WorkoutCursor(val startTime: Instant, val id: Long?) {
    /** `<instant>_<id>`; a bare instant (null [id]) encodes as the instant alone, which [parse] accepts. */
    fun encode(): String = if (id == null) "$startTime" else "${startTime}_$id"

    companion object {
        /** Accepts `<instant>_<id>` or a bare ISO instant; null when malformed. */
        fun parse(text: String): WorkoutCursor? {
            val parts = text.split('_')
            return try {
                when (parts.size) {
                    1 -> instant(parts[0])?.let { WorkoutCursor(it, null) }
                    2 -> instant(parts[0])?.let { WorkoutCursor(it, parts[1].toLongOrNull() ?: return null) }
                    else -> null
                }
            } catch (_: java.time.DateTimeException) {
                null
            }
        }

        /** Years outside 1..9999 parse fine but are not a plausible start time and can overflow downstream. */
        private fun instant(text: String): Instant? =
            Instant.parse(text).takeIf { it.atOffset(java.time.ZoneOffset.UTC).year in 1..9999 }
    }
}

/** A `heart_rate_zones` row, floors for zones 1..5. */
data class HeartRateZoneRow(val sport: String, val floors: List<Int?>)

/** ADR 0007 §3 `WorkoutSummary`: everything already rounded. */
data class WorkoutSummary(
    val id: Long,
    val name: String?,
    val typeKey: String?,
    val startTime: Instant,
    val startTimeLocal: LocalDateTime?,
    val durationSeconds: Int?,
    val distanceMeters: Int?,
    val averageHeartRate: Int?,
    val maxHeartRate: Int?,
    val aerobicTrainingEffect: Double?,
    val anaerobicTrainingEffect: Double?,
    val trainingEffectLabel: String?,
    val trainingLoad: Double?,
    val hasHeartRate: Boolean,
    val hasRoute: Boolean,
)

data class WorkoutPage(val workouts: List<WorkoutSummary>, val nextBefore: WorkoutCursor?, val types: List<TypeCount>)

data class HeartRatePoint(val t: Int, val bpm: Int)
data class ZoneFloors(val sport: String, val floors: List<Int?>)
data class HeartRateView(
    val points: List<HeartRatePoint>,
    val sampleCount: Int,
    val zones: ZoneFloors?,
    val timeInZoneSeconds: List<Int?>?,
)

data class Recovery(val garminRecoveryHeartRate: Int?, val drop60s: Int?, val drop120s: Int?)

data class OverlapView(val id: Long, val typeKey: String?, val name: String?, val startTime: Instant, val startTimeLocal: LocalDateTime?)

enum class MorningStatus { OK, NOT_YET }

/** All dashboard-derived members are null on a [MorningStatus.NOT_YET] morning; [overlaps] is always filled. */
data class MorningView(
    val index: Int,
    val date: LocalDate,
    val status: MorningStatus,
    val readiness: Readiness?,
    val sleepScore: Metric?,
    val sleepDuration: Metric?,
    val hrv: Metric?,
    val hrvBand: HrvBand?,
    val restingHeartRate: Metric?,
    val bodyBatteryAtWake: Metric?,
    val overlaps: List<OverlapView>,
)

data class ResponseWindow(val start: Instant, val end: Instant)
/** ADR 0007 W7: the readiness of the morning before the session; [readiness] is null only when [date] is after today. */
data class BeforeView(val date: LocalDate, val readiness: Readiness?)

data class ResponseView(val window: ResponseWindow, val before: BeforeView, val mornings: List<MorningView>)

data class NextMorning(val date: LocalDate, val status: MorningStatus, val readinessScore: Int?, val readinessBand: ReadinessBand?)

data class ComparisonSession(
    val id: Long,
    val startTimeLocal: LocalDateTime?,
    val current: Boolean,
    val durationSeconds: Int?,
    val averageHeartRate: Int?,
    val maxHeartRate: Int?,
    val timeInZoneSeconds: List<Int?>?,
    val aerobicTrainingEffect: Double?,
    val anaerobicTrainingEffect: Double?,
    val trainingLoad: Double?,
    val nextMorning: NextMorning,
)

/** Means over the other sessions, 1 decimal; each null when fewer than [WorkoutRules.MIN_TYPICAL_VALUES] values. */
data class Typical(
    val durationSeconds: Double?,
    val averageHeartRate: Double?,
    val maxHeartRate: Double?,
    val aerobicTrainingEffect: Double?,
    val anaerobicTrainingEffect: Double?,
    val trainingLoad: Double?,
    val nextMorningReadinessScore: Double?,
)

data class Comparison(val typeKey: String?, val sessions: List<ComparisonSession>, val typical: Typical?)

data class WorkoutDetail(
    val workout: WorkoutSummary,
    val endTime: Instant,
    val calories: Int?,
    val bodyBatteryDifference: Int?,
    val heartRate: HeartRateView,
    val recovery: Recovery,
    val response: ResponseView,
    val comparison: Comparison,
    /** Projected GPS route; null unless the stored route is DONE with points. */
    val route: Route?,
)
