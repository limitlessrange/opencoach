package dev.opencoach.core.energy

import dev.opencoach.core.dashboard.DayInputs
import dev.opencoach.core.dashboard.MetricSeries
import dev.opencoach.core.dashboard.EffectMetric
import java.time.LocalDate

/** ADR 0034 section 10.1: the four signals of the morning outlook, in output order. */
enum class OutlookSignal(val higherIsBetter: Boolean) {
    SLEEP(true),
    HRV(true),
    RESTING_HR(false),
    BODY_BATTERY_AT_WAKE(true),
}

enum class OutlookState { WAITING, LEARNING, READY }

/** Valence-free: the person's morning compared with their own usual, never good or bad. */
enum class OutlookLevel { LOWER, USUAL, HIGHER }

/**
 * One signal of the outlook. [cmp] says on which side of the person's usual the value itself lies, never what is better (a raised resting HR is `ABOVE`);
 * null without a z (no value or no valid baseline) and for an [excluded] signal.
 */
data class OutlookSignalReading(val key: OutlookSignal, val cmp: EnergyComparison?, val excluded: Boolean)

/** "On mornings like this ..." (section 10.1): [lowestAtMedian] is the local `HH:mm`. */
data class LikeToday(val days: Int, val lowestMedian: Int, val lowestAtMedian: String)

/** The morning outlook of one date. [level] only when READY, [learningDays] only when LEARNING, [likeToday] only when READY with enough days. */
data class Outlook(
    val state: OutlookState,
    val level: OutlookLevel?,
    val signals: List<OutlookSignalReading>,
    val likeToday: LikeToday?,
    val learningDays: Int?,
)

/**
 * One signal's raw input for one morning: the [value] of that morning and the person's own 28-day baseline BEFORE it ([mean] null until the baseline is
 * valid, ADR 0004: 14 of 28 days; [sd] the 28-day sample SD, [days] how many days it has). [fallbackMargin] is the ADR 0008 section 1 fixed margin.
 */
data class SignalInput(
    val signal: OutlookSignal,
    val value: Int?,
    val mean: Double?,
    val sd: Double?,
    val days: Int,
    val fallbackMargin: Double,
)

/**
 * ADR 0034 section 10.1 (pure): the morning outlook from the person's OWN baselines and the fixed margins only; no population norm. `z = (value - mean) /
 * margin`; margin = the 28-day SD when valid and above 0, else the fixed one. The word of a signal comes from z: `BELOW` at z <= -0.5, `ABOVE` at z >= 0.5.
 * `level` = the mean over the counted signals of z signed so that positive is better (resting HR: -z). With medication yes, HRV and resting HR are excluded
 * and never counted.
 */
object EnergyOutlook {
    const val CMP_THRESHOLD = 0.5

    /** [inputs]: one per signal (a missing one reads as no value). */
    fun of(inputs: List<SignalInput>, heartRateMedication: Boolean?): Outlook {
        val medicated = heartRateMedication == true
        val byKey = inputs.associateBy { it.signal }
        val readings = OutlookSignal.entries.map { key ->
            val input = byKey[key] ?: SignalInput(key, null, null, null, 0, 1.0)
            Reading(input, excluded = medicated && (key == OutlookSignal.HRV || key == OutlookSignal.RESTING_HR), z = z(input))
        }
        val signals = readings.map { OutlookSignalReading(it.input.signal, if (it.excluded) null else it.z?.let(::cmpOf), it.excluded) }
        fun at(key: OutlookSignal) = readings.first { it.input.signal == key }
        val sleep = at(OutlookSignal.SLEEP)
        val wake = at(OutlookSignal.BODY_BATTERY_AT_WAKE)
        val others = readings.filter { !it.excluded && (it.input.signal == OutlookSignal.HRV || it.input.signal == OutlookSignal.RESTING_HR) }

        if (sleep.input.value == null || wake.input.value == null || (others.isNotEmpty() && others.all { it.input.value == null })) {
            return Outlook(OutlookState.WAITING, null, signals.map { it.copy(cmp = null) }, null, null) // D15: cmp only when READY
        }
        val ready = sleep.z != null && wake.z != null && (others.isEmpty() || others.any { it.z != null })
        if (!ready) {
            val needing = listOf(sleep, wake) + (if (others.none { it.z != null }) others else emptyList())
            val days = needing.filter { it.z == null && it.input.value != null }.minOfOrNull { it.input.days } ?: 0
            return Outlook(OutlookState.LEARNING, null, signals.map { it.copy(cmp = null) }, null, days)
        }
        val counted = readings.filter { !it.excluded }.mapNotNull { it.better }
        val mean = counted.sum() / counted.size
        val level = when {
            mean <= -CMP_THRESHOLD -> OutlookLevel.LOWER
            mean >= CMP_THRESHOLD -> OutlookLevel.HIGHER
            else -> OutlookLevel.USUAL
        }
        return Outlook(OutlookState.READY, level, signals, null, null)
    }

    /** [z] is above 0 when the value is above the usual; [better] is above 0 when the value is better than the usual. */
    private class Reading(val input: SignalInput, val excluded: Boolean, val z: Double?) {
        val better: Double? = z?.let { if (input.signal.higherIsBetter) it else -it }
    }

    private fun z(input: SignalInput): Double? {
        val value = input.value ?: return null
        val mean = input.mean ?: return null
        val margin = input.sd?.takeIf { it > 0.0 } ?: input.fallbackMargin
        return (value - mean) / margin
    }

    private fun cmpOf(z: Double): EnergyComparison = when {
        z <= -CMP_THRESHOLD -> EnergyComparison.BELOW
        z >= CMP_THRESHOLD -> EnergyComparison.ABOVE
        else -> EnergyComparison.WITHIN
    }
}

/**
 * The four daily series of the outlook, read once for many mornings. SLEEP is the sleep score; the duration when that morning has no score (each against
 * its own series and margin).
 */
internal class OutlookSeries(days: List<DayInputs>, bodyBatteryAtWake: Map<LocalDate, Int>) {
    private val score = MetricSeries.series(days) { it.sleepScore }
    private val duration = MetricSeries.series(days) { it.sleepSeconds }
    private val hrv = MetricSeries.series(days) { it.hrvLastNight }
    private val restingHr = MetricSeries.series(days) { it.restingHeartRate }
    private val wake = bodyBatteryAtWake

    fun inputs(date: LocalDate): List<SignalInput> {
        val sleep = if (score[date] != null) input(OutlookSignal.SLEEP, score, date, EffectMetric.SLEEP_SCORE) else input(OutlookSignal.SLEEP, duration, date, EffectMetric.SLEEP_DURATION)
        return listOf(
            sleep,
            input(OutlookSignal.HRV, hrv, date, EffectMetric.HRV),
            input(OutlookSignal.RESTING_HR, restingHr, date, EffectMetric.RESTING_HR),
            input(OutlookSignal.BODY_BATTERY_AT_WAKE, wake, date, EffectMetric.BODY_BATTERY_AT_WAKE),
        )
    }

    private fun input(signal: OutlookSignal, series: Map<LocalDate, Int>, date: LocalDate, metric: EffectMetric): SignalInput {
        val baseline = MetricSeries.stats(series, date).baseline28d
        return SignalInput(signal, series[date], baseline.mean, baseline.sd, baseline.sampleDays, metric.fallbackMargin)
    }
}
