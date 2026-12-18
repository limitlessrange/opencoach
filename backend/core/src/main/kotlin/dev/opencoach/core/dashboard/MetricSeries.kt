package dev.opencoach.core.dashboard

import dev.opencoach.core.model.BodyBatterySample
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs

/** One value of a daily series with its unrounded 7-day and 28-day baselines (ADR 0004 R4). */
internal class SeriesStats(val value: Int?, val baseline7d: ExactBaseline, val baseline28d: ExactBaseline) {
    /** `value - 7d mean`, unrounded; null when the value or the 7-day baseline is missing. */
    val delta: Double? get() = baseline7d.mean?.let { mean -> value?.let { it - mean } }
}

/** Shared by the dashboard and the effect cards (ADR 0008 I9): one definition of delta and of Body Battery at wake. */
internal object MetricSeries {
    fun stats(series: Map<LocalDate, Int>, date: LocalDate): SeriesStats {
        val b7 = Baselines.compute(series, date, ReadinessModel.BASELINE_7D_DAYS, ReadinessModel.BASELINE_7D_MIN_DAYS)
        val b28 = Baselines.compute(series, date, ReadinessModel.BASELINE_28D_DAYS, ReadinessModel.BASELINE_28D_MIN_DAYS, withSd = true)
        return SeriesStats(series[date], b7, b28)
    }

    fun series(days: Collection<DayInputs>, select: (DayInputs) -> Int?): Map<LocalDate, Int> =
        days.mapNotNull { d -> select(d)?.let { d.date to it } }.toMap()

    /** Nearest sample to the wake time within `[wake-30m, wake+60m]`, the later one on a tie (R9). One query for all days. */
    fun bodyBatteryAtWake(days: Collection<DayInputs>, samplesIn: (List<ClosedRange<Instant>>) -> List<BodyBatterySample>): Map<LocalDate, Int> =
        bodyBatteryAtWake(days.mapNotNull { d -> d.sleepEnd?.let { d.date to it } }.toMap(), samplesIn)

    /** The same rule from the wake times alone. */
    fun bodyBatteryAtWake(wakeTimes: Map<LocalDate, Instant>, samplesIn: (List<ClosedRange<Instant>>) -> List<BodyBatterySample>): Map<LocalDate, Int> {
        val wakes = wakeTimes.entries.map { it.key to it.value }
        if (wakes.isEmpty()) return emptyMap()
        val samples = samplesIn(wakes.map { (_, wake) -> wakeWindow(wake) }).sortedBy { it.timestamp }
        val timestamps = samples.map { it.timestamp }
        return wakes.mapNotNull { (date, wake) ->
            val window = wakeWindow(wake)
            val lo = window.start
            val hi = window.endInclusive
            var first = timestamps.binarySearch(lo).let { if (it >= 0) it else -it - 1 }
            while (first > 0 && !timestamps[first - 1].isBefore(lo)) first-- // duplicates of lo
            var nearest: BodyBatterySample? = null
            var i = first
            while (i < samples.size && !samples[i].timestamp.isAfter(hi)) {
                val candidate = samples[i]
                val best = nearest
                if (best == null || compareValues(distanceMillis(candidate.timestamp, wake), distanceMillis(best.timestamp, wake)).let { it < 0 || (it == 0 && candidate.timestamp.isAfter(best.timestamp)) }) {
                    nearest = candidate
                }
                i++
            }
            nearest?.let { date to it.level }
        }.toMap()
    }

    private fun wakeWindow(wake: Instant): ClosedRange<Instant> =
        wake.minus(ReadinessModel.WAKE_WINDOW_BEFORE)..wake.plus(ReadinessModel.WAKE_WINDOW_AFTER)

    private fun distanceMillis(a: Instant, b: Instant): Long = abs(a.toEpochMilli() - b.toEpochMilli())
}
