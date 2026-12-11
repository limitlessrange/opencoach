package dev.garmincoach.core.dashboard

import java.time.Instant
import java.time.LocalDate

/** The dashboard of ADR 0004 §4, 1:1. Every number is already rounded; units are added by the web layer. */
data class Dashboard(
    val date: LocalDate,
    val lastSyncedAt: Instant?,
    val readiness: Readiness,
    val sleep: SleepSection,
    val hrv: HrvSection,
    val bodyBattery: BodyBatterySection,
    val restingHeartRate: Metric,
    val stress: StressSection,
    val activity: ActivitySection,
    val load: Load,
    /** ADR 0011 section 1: always 5 once computed by the service, factor order. */
    val ranges: List<KeyedRange> = emptyList(),
    /** ADR 0011 section 2: 5 entries from [DashboardService.dashboardWithTrends], empty otherwise. */
    val trends: List<Trend> = emptyList(),
)

enum class ReadinessStatus { OK, INSUFFICIENT_DATA }
enum class ReadinessBand { READY, MODERATE, TAKE_IT_EASY }
enum class FactorKey { SLEEP, HRV, RESTING_HR, BODY_BATTERY, LOAD }
enum class FactorStatus { OK, MISSING }
enum class MissingReason { NO_DATA, BASELINE_NOT_READY, NOT_ENOUGH_HISTORY }

data class Readiness(
    val status: ReadinessStatus,
    val score: Int?,
    val band: ReadinessBand?,
    /** 0..1, 2 decimals. */
    val coverage: Double,
    /** Always 5, in [FactorKey] order. */
    val factors: List<Factor>,
)

data class Factor(
    val key: FactorKey,
    val status: FactorStatus,
    val missingReason: MissingReason?,
    /** 2 decimals. */
    val weight: Double,
    /** 2 decimals; 0 when missing. */
    val effectiveWeight: Double,
    val value: Double?,
    val reference: FactorReference?,
    /** 1 decimal. */
    val subScore: Double?,
    /** 1 decimal. */
    val contribution: Double?,
)

/** Null on a MISSING factor; for SLEEP and BODY_BATTERY always null. */
sealed interface FactorReference {
    /** All members non-null on an OK factor (ADR 0004 §4); [balancedUpper] is shown, not used by the formula (R5). */
    data class Hrv(val lowUpper: Int, val balancedLow: Int, val balancedUpper: Int) : FactorReference
    data class RestingHr(val baseline7d: Double) : FactorReference
    data class LoadRatio(val acute7d: Double, val chronic28dWeekly: Double, val safeMax: Double) : FactorReference
}

/** [sd]: sample SD (n-1), 1 decimal; only set on the 28-day baseline and only when it is valid (ADR 0004 P1). */
data class Baseline(val mean: Double?, val sampleDays: Int, val valid: Boolean, val sd: Double? = null)
data class DailyValue(val date: LocalDate, val value: Int?)

data class Metric(
    val value: Int?,
    val baseline7d: Baseline,
    val baseline28d: Baseline,
    val deltaVs7d: Double?,
    /** Exactly 7 entries, oldest first, the last one is the dashboard date. */
    val last7Days: List<DailyValue>,
)

data class SleepStages(val deepSeconds: Int?, val lightSeconds: Int?, val remSeconds: Int?, val awakeSeconds: Int?)
data class SleepNeed(val actual: Int?, val baseline: Int?)
data class SleepSection(
    val score: Metric,
    val duration: Metric,
    val qualifier: String?,
    val stages: SleepStages,
    val needMinutes: SleepNeed,
    val feedback: SleepFeedback? = null,
)

data class HrvBand(val lowUpper: Int?, val balancedLow: Int?, val balancedUpper: Int?)
data class HrvSection(val lastNight: Metric, val weeklyAvg: Int?, val status: String?, val band: HrvBand)

data class BodyBatterySection(
    val atWake: Metric,
    val charged: Int?,
    val drained: Int?,
    val highest: Int?,
    val lowest: Int?,
)

data class StressDurations(
    val restSeconds: Int?,
    val lowSeconds: Int?,
    val mediumSeconds: Int?,
    val highSeconds: Int?,
)
data class StressSection(val average: Metric, val max: Int?, val durations: StressDurations)

data class IntensityBreakdown(val moderate: Int?, val vigorous: Int?, val goal: Int?)
data class ActivitySection(
    val steps: Metric,
    val stepGoal: Int?,
    val intensityMinutes: Metric,
    val intensityMinutesBreakdown: IntensityBreakdown,
)

/** [acute7d] and [chronic28dWeekly] have 1 decimal and are 0.0 without activities; [ratio] has 2 decimals (R6, R7). */
data class Load(val acute7d: Double, val chronic28dWeekly: Double, val ratio: Double?)
