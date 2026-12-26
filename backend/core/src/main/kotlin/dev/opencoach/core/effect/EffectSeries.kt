package dev.opencoach.core.effect

import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.dashboard.MetricSeries
import dev.opencoach.core.effect.port.EffectDay
import dev.opencoach.core.effect.port.EffectDayQueries
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate

/** Per-session, per-morning value of one metric: unrounded delta vs the 7d mean, the margin it is measured in, and z. */
internal class Observation(val delta: Double, val margin: Double) {
    val z: Double get() = delta / margin
}

/**
 * The five daily series and the stress series, read once for [range]; computes observations with the dashboard's
 * baselines. The insights and the journal cards both load it here.
 */
internal class EffectSeries private constructor(
    private val series: Map<EffectMetric, Map<LocalDate, Int>>,
    val stress: Map<LocalDate, Int>,
    val sleepEnds: Map<LocalDate, Instant>,
    val range: DateRange,
) {
    /** True when this series was read for all of [other]; a series read for less cannot stand in for it. */
    fun covers(other: DateRange): Boolean = !range.start.isAfter(other.start) && !range.end.isBefore(other.end)

    fun observation(metric: EffectMetric, morning: LocalDate): Observation? =
        observationOf(series.getValue(metric), morning, metric.fallbackMargin)

    companion object {
        /** delta vs the 7-day baseline; margin = the 28-day SD when valid and > 0, else [fallbackMargin] (ADR 0008 §1). */
        fun observationOf(series: Map<LocalDate, Int>, date: LocalDate, fallbackMargin: Double): Observation? {
            val stats = MetricSeries.stats(series, date)
            val delta = stats.delta ?: return null
            val sd = stats.baseline28d.sd
            val margin = if (sd != null && sd > 0.0) sd else fallbackMargin
            return Observation(delta, margin)
        }

        /** Reads the days and the Body Battery samples of [range] once and builds the series. */
        fun load(days: EffectDayQueries, inputs: DashboardInputs, userId: UserId, range: DateRange): EffectSeries {
            val rows = days.days(userId, range)
            val sleepEnds = rows.mapNotNull { d -> d.sleepEnd?.let { d.date to it } }.toMap()
            return of(rows, MetricSeries.bodyBatteryAtWake(sleepEnds) { inputs.bodyBatterySamples(userId, it) }, range)
        }

        fun of(days: List<EffectDay>, bodyBatteryAtWake: Map<LocalDate, Int>, range: DateRange): EffectSeries = EffectSeries(
            mapOf(
                EffectMetric.HRV to values(days) { it.hrvLastNight },
                EffectMetric.RESTING_HR to values(days) { it.restingHeartRate },
                EffectMetric.SLEEP_SCORE to values(days) { it.sleepScore },
                EffectMetric.SLEEP_DURATION to values(days) { it.sleepSeconds },
                EffectMetric.BODY_BATTERY_AT_WAKE to bodyBatteryAtWake,
            ),
            values(days) { it.stressAvg },
            days.mapNotNull { d -> d.sleepEnd?.let { d.date to it } }.toMap(),
            range,
        )

        private fun values(days: List<EffectDay>, select: (EffectDay) -> Int?): Map<LocalDate, Int> =
            days.mapNotNull { d -> select(d)?.let { d.date to it } }.toMap()
    }
}
