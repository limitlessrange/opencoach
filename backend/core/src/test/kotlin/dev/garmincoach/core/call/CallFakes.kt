package dev.garmincoach.core.call

import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.BodySource
import dev.garmincoach.core.body.OpenPart
import dev.garmincoach.core.dashboard.ActivitySection
import dev.garmincoach.core.dashboard.Baseline
import dev.garmincoach.core.dashboard.BodyBatterySection
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.HrvBand
import dev.garmincoach.core.dashboard.HrvSection
import dev.garmincoach.core.dashboard.IntensityBreakdown
import dev.garmincoach.core.dashboard.Load
import dev.garmincoach.core.dashboard.Metric
import dev.garmincoach.core.dashboard.Readiness
import dev.garmincoach.core.dashboard.ReadinessBand
import dev.garmincoach.core.dashboard.ReadinessStatus
import dev.garmincoach.core.dashboard.SleepNeed
import dev.garmincoach.core.dashboard.SleepSection
import dev.garmincoach.core.dashboard.SleepStages
import dev.garmincoach.core.dashboard.StressDurations
import dev.garmincoach.core.dashboard.StressSection
import dev.garmincoach.core.fitness.WeekCall
import dev.garmincoach.core.insights.EffectMetric
import java.time.LocalDate

val TODAY: LocalDate = LocalDate.of(2026, 11, 20)

/** A metric whose verdict is IN_LINE (delta 0). */
fun metric(value: Int? = 60, mean: Double? = 60.0, delta: Double? = 0.0, valid: Boolean = true, sd: Double? = null) = Metric(
    value = value,
    baseline7d = Baseline(mean, if (valid) 7 else 2, valid),
    baseline28d = Baseline(mean, 28, valid, sd),
    deltaVs7d = delta,
    last7Days = emptyList(),
)

fun noData() = metric(value = null, mean = null, delta = null, valid = false)

/** A metric that is WORSE for [m] against its fixed margin. */
fun worseMetric(m: EffectMetric): Metric = when (m) {
    EffectMetric.HRV -> metric(50, 58.0, -8.0)
    EffectMetric.RESTING_HR -> metric(55, 50.0, 5.0)
    EffectMetric.SLEEP_SCORE -> metric(60, 75.0, -15.0)
    EffectMetric.SLEEP_DURATION -> metric(22320, 28800.0, -6480.0)
    EffectMetric.BODY_BATTERY_AT_WAKE -> metric(40, 60.0, -20.0)
}

fun readiness(band: ReadinessBand?, score: Int? = 85) =
    if (band == null) {
        Readiness(ReadinessStatus.INSUFFICIENT_DATA, null, null, 0.0, emptyList())
    } else {
        Readiness(ReadinessStatus.OK, score, band, 1.0, emptyList())
    }

/** All five metrics IN_LINE unless overridden. */
fun dashboard(
    band: ReadinessBand? = ReadinessBand.READY,
    hrv: Metric = metric(),
    restingHr: Metric = metric(),
    sleepScore: Metric = metric(),
    sleepDuration: Metric = metric(),
    bodyBattery: Metric = metric(),
    ratio: Double? = 1.0,
    hrvBand: HrvBand = HrvBand(null, null, null),
) = Dashboard(
    date = TODAY,
    lastSyncedAt = null,
    readiness = readiness(band),
    sleep = SleepSection(sleepScore, sleepDuration, null, SleepStages(null, null, null, null), SleepNeed(null, null)),
    hrv = HrvSection(hrv, null, null, hrvBand),
    bodyBattery = BodyBatterySection(bodyBattery, null, null, null, null),
    restingHeartRate = restingHr,
    stress = StressSection(metric(), null, StressDurations(null, null, null, null)),
    activity = ActivitySection(metric(), null, metric(), IntensityBreakdown(null, null, null)),
    load = Load(10.0, 10.0, ratio),
)

/** [worse] metrics get a WORSE value, the rest are IN_LINE. */
fun dashboardWith(worse: Set<EffectMetric> = emptySet(), band: ReadinessBand? = ReadinessBand.READY, ratio: Double? = 1.0) =
    dashboard(
        band = band,
        hrv = if (EffectMetric.HRV in worse) worseMetric(EffectMetric.HRV) else metric(),
        restingHr = if (EffectMetric.RESTING_HR in worse) worseMetric(EffectMetric.RESTING_HR) else metric(),
        sleepScore = if (EffectMetric.SLEEP_SCORE in worse) worseMetric(EffectMetric.SLEEP_SCORE) else metric(),
        sleepDuration = if (EffectMetric.SLEEP_DURATION in worse) worseMetric(EffectMetric.SLEEP_DURATION) else metric(),
        bodyBattery = if (EffectMetric.BODY_BATTERY_AT_WAKE in worse) worseMetric(EffectMetric.BODY_BATTERY_AT_WAKE) else metric(),
        ratio = ratio,
    )

fun open(
    part: BodyPart = BodyPart.LOWER_BACK,
    kind: BodyKind = BodyKind.SORE,
    severity: BodySeverity = BodySeverity.MODERATE,
    trend: BodyAnswer? = null,
) = OpenPart(part, kind, severity, LocalDate.of(2026, 11, 19), LocalDate.of(2026, 11, 19), trend, BodySource.USER, emptyList(), emptyList())

fun input(
    dashboard: Dashboard = dashboard(),
    openParts: List<OpenPart> = emptyList(),
    worsenedToday: Set<BodyPart> = emptySet(),
    energy: Int? = null,
    yesterday: List<YesterdayActivity> = emptyList(),
    yesterdayBand: ReadinessBand? = null,
    week: WeekCall? = null,
) = CallInput(dashboard, openParts, worsenedToday, energy, yesterday, yesterdayBand, week)

fun hardRun(id: Long = 1, aerobic: Double? = 4.2, anaerobic: Double? = null) = YesterdayActivity(id, "running", aerobic, anaerobic)
