package dev.garmincoach.app.web

import dev.garmincoach.core.dashboard.HrvBand
import dev.garmincoach.core.dashboard.Metric
import dev.garmincoach.core.dashboard.Readiness
import dev.garmincoach.core.route.Route
import dev.garmincoach.core.workout.Comparison
import dev.garmincoach.core.workout.ComparisonSession
import dev.garmincoach.core.workout.HeartRateView
import dev.garmincoach.core.workout.MorningView
import dev.garmincoach.core.workout.NextMorning
import dev.garmincoach.core.workout.OverlapView
import dev.garmincoach.core.workout.Recovery
import dev.garmincoach.core.workout.Typical
import dev.garmincoach.core.workout.WorkoutDetail
import dev.garmincoach.core.workout.WorkoutPage
import dev.garmincoach.core.workout.WorkoutSummary
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** ADR 0007 section 3. Web-only DTOs; nulls are explicit `null`. */
data class WorkoutSummaryResponse(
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

data class TypeCountResponse(val typeKey: String, val count: Int)
data class WorkoutListResponse(val workouts: List<WorkoutSummaryResponse>, val nextBefore: String?, val types: List<TypeCountResponse>)

/** The summary plus the detail-only members, flattened as the contract shows. */
data class WorkoutDetailHeaderResponse(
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
    val endTime: Instant,
    val calories: Int?,
    val bodyBatteryDifference: Int?,
)

data class HeartRatePointResponse(val t: Int, val bpm: Int)
data class ZonesResponse(val sport: String, val floors: List<Int?>)
data class WorkoutHeartRateResponse(
    val points: List<HeartRatePointResponse>,
    val sampleCount: Int,
    val zones: ZonesResponse?,
    val timeInZoneSeconds: List<Int?>?,
)
data class RecoveryResponse(val garminRecoveryHeartRate: Int?, val drop60s: Int?, val drop120s: Int?)
data class WindowResponse(val start: Instant, val end: Instant)
data class MorningReadinessResponse(val status: String, val score: Int?, val band: String?)
data class OverlapResponse(val id: Long, val typeKey: String?, val name: String?, val startTime: Instant, val startTimeLocal: LocalDateTime?)
data class MorningResponse(
    val index: Int,
    val date: LocalDate,
    val status: String,
    val readiness: MorningReadinessResponse?,
    val sleepScore: MetricResponse?,
    val sleepDuration: MetricResponse?,
    val hrv: MetricResponse?,
    val hrvBand: HrvBandResponse?,
    val restingHeartRate: MetricResponse?,
    val bodyBatteryAtWake: MetricResponse?,
    val overlaps: List<OverlapResponse>,
)
data class BeforeResponse(val date: LocalDate, val readiness: MorningReadinessResponse?)
data class WorkoutResponseSectionResponse(val window: WindowResponse, val before: BeforeResponse, val mornings: List<MorningResponse>)
data class NextMorningResponse(val date: LocalDate, val status: String, val readinessScore: Int?, val readinessBand: String?)
data class ComparisonSessionResponse(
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
    val nextMorning: NextMorningResponse,
)
data class TypicalResponse(
    val durationSeconds: Double?,
    val averageHeartRate: Double?,
    val maxHeartRate: Double?,
    val aerobicTrainingEffect: Double?,
    val anaerobicTrainingEffect: Double?,
    val trainingLoad: Double?,
    val nextMorningReadinessScore: Double?,
)
data class ComparisonResponse(val typeKey: String?, val sessions: List<ComparisonSessionResponse>, val typical: TypicalResponse?)
data class WorkoutDetailResponse(
    val workout: WorkoutDetailHeaderResponse,
    val heartRate: WorkoutHeartRateResponse,
    val recovery: RecoveryResponse,
    val response: WorkoutResponseSectionResponse,
    val comparison: ComparisonResponse,
    val route: RouteResponse?,
    /** ADR 0031 section 6: the stored feel, or null. */
    val feel: FeelResponse? = null,
)

/** ADR 0009 section 7 `Route`: metres relative to the bounding box, never coordinates. */
data class RoutePointResponse(val x: Double, val y: Double, val t: Int, val bpm: Int?, val zone: Int?, val speedMps: Double?)
data class RouteResponse(val pointCount: Int, val widthMeters: Double, val heightMeters: Double, val points: List<RoutePointResponse>)

fun Route.toResponse() = RouteResponse(pointCount, widthMeters, heightMeters, points.map { RoutePointResponse(it.x, it.y, it.t, it.bpm, it.zone, it.speedMps) })

data class DashboardWorkoutResponse(
    val id: Long,
    val typeKey: String?,
    val name: String?,
    val startTimeLocal: LocalDateTime?,
    val durationSeconds: Int?,
)

fun WorkoutSummary.toDashboardResponse() = DashboardWorkoutResponse(id, typeKey, name, startTimeLocal, durationSeconds)

fun WorkoutSummary.toResponse() = WorkoutSummaryResponse(
    id, name, typeKey, startTime, startTimeLocal, durationSeconds, distanceMeters, averageHeartRate, maxHeartRate,
    aerobicTrainingEffect, anaerobicTrainingEffect, trainingEffectLabel, trainingLoad, hasHeartRate, hasRoute,
)

fun WorkoutPage.toResponse() = WorkoutListResponse(workouts.map { it.toResponse() }, nextBefore?.encode(), types.map { TypeCountResponse(it.typeKey, it.count) })

fun WorkoutDetail.toResponse(feel: FeelResponse? = null) = WorkoutDetailResponse(
    workout = WorkoutDetailHeaderResponse(
        workout.id, workout.name, workout.typeKey, workout.startTime, workout.startTimeLocal, workout.durationSeconds,
        workout.distanceMeters, workout.averageHeartRate, workout.maxHeartRate, workout.aerobicTrainingEffect,
        workout.anaerobicTrainingEffect, workout.trainingEffectLabel, workout.trainingLoad, workout.hasHeartRate, workout.hasRoute,
        endTime, calories, bodyBatteryDifference,
    ),
    heartRate = heartRate.toResponse(),
    recovery = recovery.toResponse(),
    response = WorkoutResponseSectionResponse(
        WindowResponse(response.window.start, response.window.end),
        BeforeResponse(response.before.date, response.before.readiness?.toMorningReadiness()),
        response.mornings.map { it.toResponse() },
    ),
    comparison = comparison.toResponse(),
    route = route?.toResponse(),
    feel = feel,
)

private fun HeartRateView.toResponse() = WorkoutHeartRateResponse(
    points.map { HeartRatePointResponse(it.t, it.bpm) }, sampleCount, zones?.let { ZonesResponse(it.sport, it.floors) }, timeInZoneSeconds,
)

private fun Recovery.toResponse() = RecoveryResponse(garminRecoveryHeartRate, drop60s, drop120s)

private fun MorningView.toResponse() = MorningResponse(
    index = index,
    date = date,
    status = status.name,
    readiness = readiness?.toMorningReadiness(),
    sleepScore = sleepScore?.toResponse("score"),
    sleepDuration = sleepDuration?.toResponse("seconds"),
    hrv = hrv?.toResponse("ms"),
    hrvBand = hrvBand?.let { HrvBandResponse(it.lowUpper, it.balancedLow, it.balancedUpper) },
    restingHeartRate = restingHeartRate?.toResponse("bpm"),
    bodyBatteryAtWake = bodyBatteryAtWake?.toResponse("level"),
    overlaps = overlaps.map { it.toResponse() },
)

private fun Readiness.toMorningReadiness() = MorningReadinessResponse(status.name, score, band?.name)

private fun OverlapView.toResponse() = OverlapResponse(id, typeKey, name, startTime, startTimeLocal)

private fun Comparison.toResponse() = ComparisonResponse(typeKey, sessions.map { it.toResponse() }, typical?.toResponse())

private fun ComparisonSession.toResponse() = ComparisonSessionResponse(
    id, startTimeLocal, current, durationSeconds, averageHeartRate, maxHeartRate, timeInZoneSeconds,
    aerobicTrainingEffect, anaerobicTrainingEffect, trainingLoad, nextMorning.toResponse(),
)

private fun NextMorning.toResponse() = NextMorningResponse(date, status.name, readinessScore, readinessBand?.name)

private fun Typical.toResponse() = TypicalResponse(
    durationSeconds, averageHeartRate, maxHeartRate, aerobicTrainingEffect, anaerobicTrainingEffect, trainingLoad,
    nextMorningReadinessScore,
)
