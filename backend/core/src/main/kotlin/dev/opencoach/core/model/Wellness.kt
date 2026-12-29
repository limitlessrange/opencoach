package dev.opencoach.core.model

import java.time.Instant
import java.time.LocalDate

/** Daily summary (`/usersummary-service/v2/dailysummaries`). Nullable = Garmin did not report it. */
data class DailySummary(
    val date: LocalDate,
    val restingHeartRate: Int?,
    val minHeartRate: Int?,
    val maxHeartRate: Int?,
    val steps: Int?,
    val stepGoal: Int?,
    val intensityMinutesModerate: Int?,
    val intensityMinutesVigorous: Int?,
    val intensityMinutesGoal: Int?,
    val stressAvg: Int?,
    val stressMax: Int?,
    val bodyBatteryMin: Int?,
    val bodyBatteryMax: Int?,
    val bodyBatteryCharged: Int?,
    val bodyBatteryDrained: Int?,
    /** Seconds per stress level, from `stress.*DurationInMillis` / 1000 (truncated). */
    val stressRestSeconds: Int?,
    val stressLowSeconds: Int?,
    val stressMediumSeconds: Int?,
    val stressHighSeconds: Int?,
    val raw: RawJson,
    /** Garmin's burned calories of the day (`calories.burnedTotal`, `burnedActive`, `burnedResting`); a partial value for today. */
    val totalKcal: Int? = null,
    val activeKcal: Int? = null,
    /** The resting part, i.e. the basal metabolic rate (`calories.burnedResting`). */
    val bmrKcal: Int? = null,
    /** `bodyBattery.latestValue`: Body Battery now (for today) or at the end of the day; null = not reported. */
    val bodyBatteryLatest: Int? = null,
)

/** Nightly sleep (`/sleep-service/sleep/dailySleepSummariesByDate`). `date` = the day the sleep ended. */
data class SleepRecord(
    val date: LocalDate,
    val sleepSeconds: Int?,
    val deepSleepSeconds: Int?,
    val lightSleepSeconds: Int?,
    val remSleepSeconds: Int?,
    val awakeSleepSeconds: Int?,
    /** `sleepScores["overall"].value`, 0-100. */
    val scoreOverall: Int?,
    /** `sleepScores["overall"].qualifierKey`: EXCELLENT, GOOD, FAIR, POOR. */
    val scoreQualifier: String?,
    val avgSleepStress: Double?,
    val avgHeartRate: Double?,
    /** `sleepEndTimestampGMT` (epoch ms, UTC): the wake time. */
    val sleepEnd: Instant?,
    /** `sleepNeed.actual`, in minutes (ADR 0004 evidence). */
    val sleepNeedMinutes: Int?,
    /** `sleepNeed.baseline`, in minutes. */
    val sleepNeedBaselineMinutes: Int?,
    val raw: RawJson,
    /** `sleepScoreFeedback` (ADR 0011 section 4): its own column since V64, because `raw` is cleared after 90 days (ADR 0046 section 2.2). */
    val scoreFeedback: String? = null,
    /** `sleepScoreInsight`, stored like [scoreFeedback]. */
    val scoreInsight: String? = null,
)

/** HRV summary (`/hrv-service/hrv/daily/{from}/{to}` -> `hrvSummaries[]`). */
data class HrvRecord(
    val date: LocalDate,
    val lastNightAvg: Int?,
    val lastNight5MinHigh: Int?,
    val weeklyAvg: Int?,
    /** NONE, POOR, LOW, UNBALANCED, BALANCED, INVALID. */
    val status: String?,
    val baselineLowUpper: Int?,
    val baselineBalancedLow: Int?,
    val baselineBalancedUpper: Int?,
    val feedbackPhrase: String?,
    val raw: RawJson,
)

/** Body Battery report (`/wellness-service/wellness/bodyBattery/reports/daily`). High/low derived from the values array. */
data class BodyBatteryRecord(
    val date: LocalDate,
    val charged: Int?,
    val drained: Int?,
    val highest: Int?,
    val lowest: Int?,
    /** Readings in time order, one per timestamp. */
    val samples: List<BodyBatterySample>,
    val raw: RawJson,
    /** Garmin's own Body Battery events of the day (ADR 0010 section 4). */
    val events: List<BodyBatteryEvent> = emptyList(),
)

/**
 * One `bodyBatteryActivityEvent` (ADR 0010 section 4). [type] is an open Garmin string (ACTIVITY, SLEEP, STRESS,
 * RECOVERY, NAP, others as is); [start] is `eventStartTimeGmt` as UTC; [durationSeconds] is milliseconds / 1000, truncated.
 */
data class BodyBatteryEvent(
    val type: String,
    val start: Instant,
    val durationSeconds: Long?,
    val impact: Int?,
    val feedbackType: String?,
    val shortFeedback: String?,
)

/** Daily stress (`/usersummary-service/stats/stress/daily/{start}/{end}`). Durations in seconds. */
data class StressRecord(
    val date: LocalDate,
    val overallStressLevel: Int?,
    val restSeconds: Int?,
    val lowSeconds: Int?,
    val mediumSeconds: Int?,
    val highSeconds: Int?,
    val raw: RawJson,
)

enum class Vo2MaxSport { GENERIC, CYCLING, ROWING }

/** VO2max per day and sport (`/metrics-service/metrics/maxmet/daily/{start}/{end}`). */
data class Vo2MaxRecord(
    val date: LocalDate,
    val sport: Vo2MaxSport,
    val value: Double?,
    val preciseValue: Double?,
    val raw: RawJson,
)

/** Fitness age as of [date] (`/fitnessage-service/fitnessage/v2/{date}`). */
data class FitnessAgeRecord(
    val date: LocalDate,
    val fitnessAge: Double?,
    val chronologicalAge: Int?,
    val achievableFitnessAge: Double?,
    val raw: RawJson,
)

/** Daily heart rate (`/wellness-service/wellness/dailyHeartRate?date=`). [raw] contains the intraday series. */
data class DailyHeartRate(
    val date: LocalDate,
    val restingHeartRate: Int?,
    val minHeartRate: Int?,
    val maxHeartRate: Int?,
    val lastSevenDaysAvgRestingHeartRate: Int?,
    val raw: RawJson,
)

/** One heart-rate zone configuration (`/biometric-service/heartRateZones/v2`), keyed by [sport]. */
data class HeartRateZones(
    val sport: String,
    val trainingMethod: String?,
    val restingHeartRateUsed: Int?,
    val maxHeartRateUsed: Int?,
    /** Floors of zone 1..5 in bpm. */
    val zoneFloors: List<Int?>,
    val raw: RawJson,
)

/** A `heart_rate_zones` row, floors for zones 1..5. */
data class HeartRateZoneRow(val sport: String, val floors: List<Int?>)

/** One Body Battery reading from a report's `bodyBatteryValuesArray`: `[epochMs, level]` (ADR 0004 §3). */
data class BodyBatterySample(
    val timestamp: Instant,
    /** 0-100. */
    val level: Int,
)

/**
 * Running totals of the current day as Garmin reported them at [observedAt] (ADR 0005). Not a Garmin record: no raw.
 */
data class ProgressSnapshot(
    val date: LocalDate,
    val observedAt: Instant,
    val steps: Int?,
    val intensityModerate: Int?,
    val intensityVigorous: Int?,
    val stressAvg: Int?,
    val bodyBatteryCharged: Int?,
    val bodyBatteryDrained: Int?,
    /** Body Battery's latest value (`bodyBattery.latestValue`) when the snapshot was taken; null = Garmin did not report it (ADR 0034 3.4). */
    val bodyBatteryLatest: Int? = null,
    /** Seconds per stress level so far today, as in [DailySummary] (ADR 0005 "Stress totals"). Stored only: nothing reads them yet. */
    val stressRestSeconds: Int? = null,
    val stressLowSeconds: Int? = null,
    val stressMediumSeconds: Int? = null,
    val stressHighSeconds: Int? = null,
)

/**
 * One weigh-in (an `allWeightMetrics[]` entry of `/weight-service/weight/range/{start}/{end}`), keyed by [timestamp]
 * (the spec has no sample id). [date] is Garmin's own `calendarDate`. [weightKg] is in kilograms (the official spec, ADR 0021 R1);
 * [bodyFatPct] is Garmin's `bodyFat` percentage; [muscleMass] is kept as reported (the spec names no unit).
 */
data class WeightEntry(
    val timestamp: Instant,
    val date: LocalDate,
    val weightKg: Double,
    val bmi: Double?,
    val bodyFatPct: Double?,
    val muscleMass: Double?,
    val raw: RawJson,
    /** Garmin's `bodyWater`, a percentage (ADR 0037 C1); the untouched value stays in [raw]. */
    val bodyWaterPct: Double? = null,
)

/** The effective weight goal (`userGoalType = WEIGHT_GRAMS`) of `/goal-service/goal/user/effective/weightgoal/...`. */
data class WeightGoal(
    val goalGrams: Double,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
    val category: String?,
    val raw: RawJson,
)
