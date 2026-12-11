package dev.garmincoach.app.support

import dev.garmincoach.core.model.ActivityDetail
import dev.garmincoach.core.model.ActivityFile
import dev.garmincoach.core.model.ActivitySummary
import dev.garmincoach.core.model.BodyBatteryEvent
import dev.garmincoach.core.model.BodyBatteryRecord
import dev.garmincoach.core.model.BodyBatterySample
import dev.garmincoach.core.model.DailySummary
import dev.garmincoach.core.model.HeartRateSample
import dev.garmincoach.core.model.HrvRecord
import dev.garmincoach.core.model.RawJson
import dev.garmincoach.core.model.SleepRecord
import java.time.Instant
import java.time.LocalDate

fun rawJson(vararg fields: Pair<String, Any>) =
    RawJson(fields.joinToString(prefix = "{", postfix = "}") { (k, v) -> "\"$k\":" + if (v is String) "\"$v\"" else "$v" })

fun dailySummary(date: LocalDate, steps: Int? = 1000, bbMax: Int? = null, bbMin: Int? = null) = DailySummary(
    date = date, restingHeartRate = 50, minHeartRate = 45, maxHeartRate = 150, steps = steps, stepGoal = 10000,
    intensityMinutesModerate = 10, intensityMinutesVigorous = 5, intensityMinutesGoal = 150,
    stressAvg = 30, stressMax = 80, bodyBatteryMin = bbMin, bodyBatteryMax = bbMax,
    bodyBatteryCharged = 60, bodyBatteryDrained = 55,
    stressRestSeconds = 30000, stressLowSeconds = 12000, stressMediumSeconds = 4000, stressHighSeconds = 900, raw = rawJson("calendarDate" to date.toString()),
)

fun sleepRecord(date: LocalDate, score: Int? = 80, seconds: Int? = 28800) = SleepRecord(
    date = date, sleepSeconds = seconds, deepSleepSeconds = 5000, lightSleepSeconds = 15000, remSleepSeconds = 6000,
    awakeSleepSeconds = 800, scoreOverall = score, scoreQualifier = "GOOD", avgSleepStress = 20.5,
    avgHeartRate = 48.0, sleepEnd = Instant.parse("2026-03-10T06:30:00Z"), sleepNeedMinutes = 480,
    sleepNeedBaselineMinutes = 500, raw = rawJson("calendarDate" to date.toString()),
)

fun hrvRecord(date: LocalDate, lastNightAvg: Int? = 55, status: String? = "BALANCED") = HrvRecord(
    date = date, lastNightAvg = lastNightAvg, lastNight5MinHigh = 80, weeklyAvg = 52, status = status,
    baselineLowUpper = 40, baselineBalancedLow = 42, baselineBalancedUpper = 60, feedbackPhrase = "OK",
    raw = rawJson("calendarDate" to date.toString()),
)

fun bodyBattery(
    date: LocalDate,
    highest: Int? = 90,
    lowest: Int? = 20,
    samples: List<BodyBatterySample> = emptyList(),
    events: List<BodyBatteryEvent> = emptyList(),
) = BodyBatteryRecord(
    date = date, charged = 60, drained = 50, highest = highest, lowest = lowest, samples = samples,
    raw = rawJson("calendarDate" to date.toString()), events = events,
)

fun activitySummary(
    id: Long,
    startTime: Instant? = Instant.parse("2026-03-10T08:00:00Z"),
    name: String? = "Run $id",
    averageHeartRate: Double? = 140.0,
) = ActivitySummary(
    activityId = id, name = name, typeKey = "running",
    startTimeLocal = startTime?.let { java.time.LocalDateTime.ofInstant(it, java.time.ZoneOffset.ofHours(1)) },
    startTime = startTime, durationSeconds = 1800.0, distanceMeters = 5000.0,
    averageHeartRate = averageHeartRate, maxHeartRate = 170.0, calories = 400.0,
    aerobicTrainingEffect = 3.2, anaerobicTrainingEffect = 0.5, trainingLoad = 90.0,
    hrTimeInZoneSeconds = listOf(60.0, 600.0, null, 300.0, 0.0), raw = rawJson("activityId" to id),
)

fun activityDetail(id: Long) = ActivityDetail(
    activityId = id, recoveryHeartRate = 30, trainingEffectLabel = "TEMPO", bodyBatteryDifference = -12.0,
    raw = rawJson("activityId" to id),
)

fun activityFile(id: Long, vararg bpms: Int, start: Instant = Instant.parse("2026-03-10T08:00:00Z")) = ActivityFile(
    activityId = id,
    fitBytes = byteArrayOf(1, 2, 3),
    heartRate = bpms.mapIndexed { i, bpm -> HeartRateSample(start.plusSeconds(i.toLong()), bpm) },
)
