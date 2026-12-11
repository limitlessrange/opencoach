package dev.garmincoach.core.dashboard

import dev.garmincoach.core.insights.EffectMetric
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.sqrt

/** ADR 0011 section 1. */
enum class RangeStatus { IN_RANGE, BELOW, ABOVE, WARMING_UP, NO_DATA }

enum class RangeSource { SD28, GARMIN_BALANCED, SAFE_RANGE }

/** [low], [high] and [source] are null exactly when WARMING_UP; [nightsNeeded] is set exactly then (>= 1). */
data class FactorRange(
    val status: RangeStatus,
    val low: Double?,
    val high: Double?,
    val source: RangeSource?,
    val nightsNeeded: Int?,
)

data class KeyedRange(val key: FactorKey, val range: FactorRange)

/** ADR 0011 section 2. */
enum class TrendStatus { OK, NOT_ENOUGH_DATA }

enum class TrendDirection { UP, DOWN, STABLE }

data class TrendWindow(val mean: Double?, val n: Int)

data class Trend(
    val metric: EffectMetric,
    val status: TrendStatus,
    val recent: TrendWindow,
    val longTerm: TrendWindow,
    val delta: Double?,
    val direction: TrendDirection?,
    val threshold: Double?,
)

/** ADR 0011 section 4: raw Garmin codes, null when absent, NONE or INVALID. */
data class SleepFeedback(val score: String?, val insight: String?)

internal object Ranges {
    fun sd28(metric: Metric): FactorRange {
        val b = metric.baseline28d
        val mean = b.mean
        val sd = b.sd
        if (!b.valid || mean == null || sd == null) return warming(ReadinessModel.BASELINE_28D_MIN_DAYS - b.sampleDays)
        return judged(metric.value?.toDouble(), Rounding.round(mean - sd, 1), Rounding.round(mean + sd, 1), RangeSource.SD28)
    }

    /** Garmin's balanced band when complete and valid (ADR 0004 R5, plus low <= high), else the 28-day band. */
    fun hrv(metric: Metric, band: HrvBand): FactorRange {
        val lowUpper = band.lowUpper
        val low = band.balancedLow
        val upper = band.balancedUpper
        if (lowUpper != null && low != null && upper != null && lowUpper > 0 && lowUpper < low && low <= upper) {
            return judged(metric.value?.toDouble(), low.toDouble(), upper.toDouble(), RangeSource.GARMIN_BALANCED)
        }
        return sd28(metric)
    }

    fun load(ratio: Double?, enoughHistory: Boolean, daysSinceFirst: Long?): FactorRange {
        if (!enoughHistory) {
            val have = daysSinceFirst ?: 0L
            return warming((ReadinessModel.MIN_LOAD_HISTORY_DAYS - have).toInt())
        }
        return judged(ratio, SAFE_LOW, ReadinessModel.SAFE_LOAD_MAX, RangeSource.SAFE_RANGE)
    }

    private const val SAFE_LOW = 0.8

    private fun warming(needed: Int) = FactorRange(RangeStatus.WARMING_UP, null, null, null, max(1, needed))

    fun judged(value: Double?, low: Double, high: Double, source: RangeSource): FactorRange {
        val status = when {
            value == null -> RangeStatus.NO_DATA
            value < low -> RangeStatus.BELOW
            value > high -> RangeStatus.ABOVE
            else -> RangeStatus.IN_RANGE
        }
        return FactorRange(status, low, high, source, null)
    }
}

internal object Trends {
    const val RECENT_DAYS = 30
    const val LONG_DAYS = 180
    const val MIN_RECENT = 20
    const val MIN_LONG = 90
    const val THRESHOLD_SD = 0.3

    /** ADR 0011 section 2 order (not the EffectMetric order). */
    val ORDER = listOf(
        EffectMetric.RESTING_HR, EffectMetric.HRV, EffectMetric.SLEEP_SCORE, EffectMetric.SLEEP_DURATION,
        EffectMetric.BODY_BATTERY_AT_WAKE,
    )

    fun of(date: LocalDate, series: Map<EffectMetric, Map<LocalDate, Int>>): List<Trend> =
        ORDER.map { metric -> trend(metric, date, series[metric].orEmpty()) }

    private fun trend(metric: EffectMetric, date: LocalDate, series: Map<LocalDate, Int>): Trend {
        val recent = (0 until RECENT_DAYS).mapNotNull { series[date.minusDays(it.toLong())] }
        val long = (0 until LONG_DAYS).mapNotNull { series[date.minusDays(it.toLong())] }
        if (recent.size < MIN_RECENT || long.size < MIN_LONG) {
            return Trend(metric, TrendStatus.NOT_ENOUGH_DATA, TrendWindow(null, recent.size), TrendWindow(null, long.size), null, null, null)
        }
        val recentMean = recent.sumOf { it.toLong() }.toDouble() / recent.size
        val longMean = long.sumOf { it.toLong() }.toDouble() / long.size
        val sd = sqrt(long.sumOf { (it - longMean) * (it - longMean) } / (long.size - 1))
        val threshold = THRESHOLD_SD * sd
        val delta = recentMean - longMean
        val direction = when {
            delta >= threshold && delta > 0 -> TrendDirection.UP
            delta <= -threshold && delta < 0 -> TrendDirection.DOWN
            else -> TrendDirection.STABLE
        }
        return Trend(
            metric, TrendStatus.OK,
            TrendWindow(Rounding.round(recentMean, 1), recent.size), TrendWindow(Rounding.round(longMean, 1), long.size),
            Rounding.round(delta, 1), direction, Rounding.round(threshold, 1),
        )
    }
}
