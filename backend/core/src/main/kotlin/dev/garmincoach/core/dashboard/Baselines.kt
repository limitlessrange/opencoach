package dev.garmincoach.core.dashboard

import java.time.LocalDate
import kotlin.math.sqrt

/** Unrounded baseline; deltas and sub-scores use [mean] as is (R4), only the output is rounded. */
internal data class ExactBaseline(val mean: Double?, val sampleDays: Int, val valid: Boolean, val sd: Double? = null) {
    fun toBaseline() = Baseline(mean?.let { Rounding.round(it, 1) }, sampleDays, valid, sd?.let { Rounding.round(it, 1) })
}

internal object Baselines {
    /** Mean over `[date - windowDays, date - 1]`: [date] itself is excluded. Valid with at least [minDays] values.
     * With [withSd] (28d window only) a valid baseline also carries the SAMPLE standard deviation (n-1) of the same
     * values (ADR 0004 P1); an invalid one never does.
     */
    fun compute(series: Map<LocalDate, Int>, date: LocalDate, windowDays: Int, minDays: Int, withSd: Boolean = false): ExactBaseline {
        val values = (1..windowDays).mapNotNull { series[date.minusDays(it.toLong())] }
        val valid = values.size >= minDays
        val mean = if (valid) values.sumOf { it.toLong() }.toDouble() / values.size else null
        val sd = if (withSd && mean != null) sampleSd(values, mean) else null
        return ExactBaseline(mean, values.size, valid, sd)
    }

    /** Needs at least 2 values; [values] is never smaller than the baseline minimum when called. */
    private fun sampleSd(values: List<Int>, mean: Double): Double? {
        if (values.size < 2) return null
        return sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1))
    }
}
