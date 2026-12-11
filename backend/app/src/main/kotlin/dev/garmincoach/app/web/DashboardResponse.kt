package dev.garmincoach.app.web

import dev.garmincoach.core.dashboard.ActivitySection
import dev.garmincoach.core.dashboard.Baseline
import dev.garmincoach.core.dashboard.BodyBatterySection
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.Factor
import dev.garmincoach.core.dashboard.FactorKey
import dev.garmincoach.core.dashboard.FactorRange
import dev.garmincoach.core.dashboard.KeyedRange
import dev.garmincoach.core.dashboard.Trend
import dev.garmincoach.core.dashboard.FactorReference
import dev.garmincoach.core.dashboard.HrvSection
import dev.garmincoach.core.dashboard.Load
import dev.garmincoach.core.dashboard.Metric
import dev.garmincoach.core.dashboard.Readiness
import dev.garmincoach.core.dashboard.SleepSection
import dev.garmincoach.core.dashboard.StressSection
import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * ADR 0004 section 4. Web-only DTOs: core types are never serialized. Nulls are written as explicit `null`
 * (the Jackson default; do not add NON_NULL inclusion), enums by name, units are added here.
 */
data class DashboardResponse(
    val date: LocalDate,
    val lastSyncedAt: Instant?,
    val readiness: ReadinessResponse,
    val sleep: SleepResponse,
    val hrv: HrvResponse,
    val bodyBattery: BodyBatteryResponse,
    val restingHeartRate: MetricResponse,
    val stress: StressResponse,
    val activity: DashboardActivityResponse,
    val load: LoadResponse,
    /** ADR 0007 day link: workouts whose local start date is [date], oldest first. */
    val workouts: List<DashboardWorkoutResponse>,
    /** ADR 0008 section 4: the check-in OF [date]; null when none. */
    val checkin: CheckInResponse?,
    /** ADR 0009 section 7: that date's body-log rows, catalogue order, `[]` when none (read-only here). */
    val body: List<TodayEntryResponse>,
    /** ADR 0008 section 4: exactly 14 entries, oldest first, the last one is [date]. */
    val youVsGarmin: List<YouVsGarminDayResponse>,
    /** ADR 0008 section 4 / I5: top effect cards when [date] is today, `null` for any other date, `[]` when none. */
    val insights: List<InsightCardResponse>?,
    /** ADR 0011 section 2: always 5 entries. */
    val trends: List<TrendResponse>,
)

/** ADR 0011 section 1. */
data class RangeResponse(val status: String, val low: Double?, val high: Double?, val source: String?, val nightsNeeded: Int?)

data class TrendWindowResponse(val mean: Double?, val n: Int)
data class TrendResponse(
    val metric: String,
    val status: String,
    val recent: TrendWindowResponse,
    val longTerm: TrendWindowResponse,
    val delta: Double?,
    val direction: String?,
    val threshold: Double?,
)

data class SleepFeedbackResponse(val score: String?, val insight: String?)

data class ReadinessResponse(
    val status: String,
    val score: Int?,
    val band: String?,
    val coverage: Double,
    val factors: List<FactorResponse>,
)

data class FactorResponse(
    val key: String,
    val status: String,
    val missingReason: String?,
    val weight: Double,
    val effectiveWeight: Double,
    /** An int for SLEEP, HRV, RESTING_HR and BODY_BATTERY; the 2-decimal ratio for LOAD. */
    val value: Number?,
    val unit: String,
    val reference: FactorReferenceResponse?,
    val subScore: Double?,
    val contribution: Double?,
    /** ADR 0011 section 1. */
    val range: RangeResponse,
)

/** The three reference shapes of ADR 0004 section 4; serialized as plain objects (no type discriminator). */
sealed interface FactorReferenceResponse

data class HrvReferenceResponse(val lowUpper: Int, val balancedLow: Int, val balancedUpper: Int) : FactorReferenceResponse
data class RestingHrReferenceResponse(val baseline7d: Double) : FactorReferenceResponse
data class LoadReferenceResponse(val acute7d: Double, val chronic28dWeekly: Double, val safeMax: Double) : FactorReferenceResponse

data class BaselineResponse(val mean: Double?, val sampleDays: Int, val valid: Boolean)

/** The 28-day baseline additionally carries `sd` (ADR 0004 P1); an explicit `null` while the baseline is not valid. */
data class Baseline28Response(val mean: Double?, val sampleDays: Int, val valid: Boolean, val sd: Double?)
data class DailyValueResponse(val date: LocalDate, val value: Int?)
data class MetricResponse(
    val value: Int?,
    val unit: String,
    val baseline7d: BaselineResponse,
    val baseline28d: Baseline28Response,
    val deltaVs7d: Double?,
    val last7Days: List<DailyValueResponse>,
)

data class SleepStagesResponse(val deepSeconds: Int?, val lightSeconds: Int?, val remSeconds: Int?, val awakeSeconds: Int?)
data class SleepNeedResponse(val actual: Int?, val baseline: Int?)
data class SleepResponse(
    val score: MetricResponse,
    val duration: MetricResponse,
    val qualifier: String?,
    val stages: SleepStagesResponse,
    val needMinutes: SleepNeedResponse,
    /** ADR 0011 section 4; null when Garmin gave no feedback code. */
    val feedback: SleepFeedbackResponse?,
)

data class HrvBandResponse(val lowUpper: Int?, val balancedLow: Int?, val balancedUpper: Int?)
data class HrvResponse(val lastNight: MetricResponse, val weeklyAvg: Int?, val status: String?, val band: HrvBandResponse)

data class BodyBatteryResponse(val atWake: MetricResponse, val charged: Int?, val drained: Int?, val highest: Int?, val lowest: Int?)

data class StressDurationsResponse(val restSeconds: Int?, val lowSeconds: Int?, val mediumSeconds: Int?, val highSeconds: Int?)
data class StressResponse(val average: MetricResponse, val max: Int?, val durations: StressDurationsResponse)

data class IntensityBreakdownResponse(val moderate: Int?, val vigorous: Int?, val goal: Int?)
data class DashboardActivityResponse(
    val steps: MetricResponse,
    val stepGoal: Int?,
    val intensityMinutes: MetricResponse,
    val intensityMinutesBreakdown: IntensityBreakdownResponse,
)

data class LoadResponse(val acute7d: Double, val chronic28dWeekly: Double, val ratio: Double?)

private const val UNIT_SCORE = "score"
private const val UNIT_SECONDS = "seconds"
private const val UNIT_MS = "ms"
private const val UNIT_BPM = "bpm"
private const val UNIT_LEVEL = "level"
private const val UNIT_STEPS = "steps"
private const val UNIT_MINUTES = "minutes"
private const val UNIT_RATIO = "ratio"

fun Dashboard.toResponse(
    workouts: List<DashboardWorkoutResponse>,
    checkin: CheckInResponse?,
    body: List<TodayEntryResponse>,
    youVsGarmin: List<YouVsGarminDayResponse>,
    insights: List<InsightCardResponse>?,
) = DashboardResponse(
    date = date,
    lastSyncedAt = lastSyncedAt,
    readiness = readiness.toResponse(ranges),
    sleep = sleep.toResponse(),
    hrv = hrv.toResponse(),
    bodyBattery = bodyBattery.toResponse(),
    restingHeartRate = restingHeartRate.toResponse(UNIT_BPM),
    stress = stress.toResponse(),
    activity = activity.toResponse(),
    load = load.toResponse(),
    workouts = workouts,
    checkin = checkin,
    body = body,
    youVsGarmin = youVsGarmin,
    insights = insights,
    trends = trends.map { it.toResponse() },
)

private fun Readiness.toResponse(ranges: List<KeyedRange>) = ReadinessResponse(
    status.name, score, band?.name, coverage,
    factors.map { f -> f.toResponse(ranges.first { it.key == f.key }.range.toResponse()) },
)

internal fun FactorRange.toResponse() = RangeResponse(status.name, low, high, source?.name, nightsNeeded)

private fun Trend.toResponse() = TrendResponse(
    metric.name, status.name, TrendWindowResponse(recent.mean, recent.n), TrendWindowResponse(longTerm.mean, longTerm.n),
    delta, direction?.name, threshold,
)

private fun Factor.toResponse(range: RangeResponse) = FactorResponse(
    key = key.name,
    status = status.name,
    missingReason = missingReason?.name,
    weight = weight,
    effectiveWeight = effectiveWeight,
    value = value?.let { if (key == FactorKey.LOAD) it else it.roundToInt() },
    unit = when (key) {
        FactorKey.SLEEP -> UNIT_SCORE
        FactorKey.HRV -> UNIT_MS
        FactorKey.RESTING_HR -> UNIT_BPM
        FactorKey.BODY_BATTERY -> UNIT_LEVEL
        FactorKey.LOAD -> UNIT_RATIO
    },
    reference = reference?.toResponse(),
    subScore = subScore,
    contribution = contribution,
    range = range,
)

private fun FactorReference.toResponse(): FactorReferenceResponse = when (this) {
    is FactorReference.Hrv -> HrvReferenceResponse(lowUpper, balancedLow, balancedUpper)
    is FactorReference.RestingHr -> RestingHrReferenceResponse(baseline7d)
    is FactorReference.LoadRatio -> LoadReferenceResponse(acute7d, chronic28dWeekly, safeMax)
}

private fun Baseline.toResponse() = BaselineResponse(mean, sampleDays, valid)

private fun Baseline.toResponse28() = Baseline28Response(mean, sampleDays, valid, sd)

internal fun Metric.toResponse(unit: String) = MetricResponse(
    value, unit, baseline7d.toResponse(), baseline28d.toResponse28(), deltaVs7d,
    last7Days.map { DailyValueResponse(it.date, it.value) },
)

private fun SleepSection.toResponse() = SleepResponse(
    score.toResponse(UNIT_SCORE),
    duration.toResponse(UNIT_SECONDS),
    qualifier,
    SleepStagesResponse(stages.deepSeconds, stages.lightSeconds, stages.remSeconds, stages.awakeSeconds),
    SleepNeedResponse(needMinutes.actual, needMinutes.baseline),
    feedback?.let { SleepFeedbackResponse(it.score, it.insight) },
)

private fun HrvSection.toResponse() =
    HrvResponse(lastNight.toResponse(UNIT_MS), weeklyAvg, status, HrvBandResponse(band.lowUpper, band.balancedLow, band.balancedUpper))

private fun BodyBatterySection.toResponse() = BodyBatteryResponse(atWake.toResponse(UNIT_LEVEL), charged, drained, highest, lowest)

private fun StressSection.toResponse() = StressResponse(
    average.toResponse(UNIT_LEVEL),
    max,
    StressDurationsResponse(durations.restSeconds, durations.lowSeconds, durations.mediumSeconds, durations.highSeconds),
)

private fun ActivitySection.toResponse() = DashboardActivityResponse(
    steps.toResponse(UNIT_STEPS),
    stepGoal,
    intensityMinutes.toResponse(UNIT_MINUTES),
    IntensityBreakdownResponse(intensityMinutesBreakdown.moderate, intensityMinutesBreakdown.vigorous, intensityMinutesBreakdown.goal),
)

private fun Load.toResponse() = LoadResponse(acute7d, chronic28dWeekly, ratio)
