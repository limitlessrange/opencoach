package dev.garmincoach.core.status

import dev.garmincoach.core.call.RecoverySigns
import dev.garmincoach.core.call.SignVerdict
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.FactorKey
import dev.garmincoach.core.dashboard.FactorRange
import dev.garmincoach.core.dashboard.Metric
import dev.garmincoach.core.dashboard.RangeSource
import dev.garmincoach.core.dashboard.RangeStatus
import dev.garmincoach.core.insights.EffectMetric

/**
 * ADR 0014 S4 (Herstel) over HRV, resting HR and Body Battery at wake. A metric is off on the bad side of its ADR 0011
 * range OR with an ADR 0009 WORSE sign (so `SIGN_WORSE` never sits next to RECOVERED); far off beyond the second mark.
 */
object RecoveryRules {
    const val MIN_JUDGED = 2
    const val FAR_OFF_SD = 2.0
    /** ADR 0011 U5: the 28-day baseline needs 14 nights. */
    const val LEARNING_NIGHTS = 14

    val METRICS = listOf(EffectMetric.HRV, EffectMetric.RESTING_HR, EffectMetric.BODY_BATTERY_AT_WAKE)

    data class Result(
        /** Null below [MIN_JUDGED] judged metrics. */
        val state: RecoveryState?,
        val metrics: List<RecoveryMetric>,
        val judged: Int,
        val keyMetric: EffectMetric?,
        /** S7a: the 2nd-smallest nights still needed among the three (0 for a metric that is not warming up); null when none warms up. */
        val nightsStillNeeded: Int?,
    )

    fun evaluate(dashboard: Dashboard): Result {
        val signs = RecoverySigns.of(dashboard).associate { it.metric to it.verdict }
        val metrics = METRICS.map { m -> metric(m, dashboard, signs.getValue(m)) }
        val judged = metrics.filter { judged(it.range) }
        val offs = metrics.count { it.off }
        val state = when {
            judged.size < MIN_JUDGED -> null
            offs == 0 -> RecoveryState.RECOVERED
            offs == METRICS.size || metrics.any { it.farOff } -> RecoveryState.BEHIND
            else -> RecoveryState.IN_PROGRESS
        }
        val anyWarming = metrics.any { it.range.status == RangeStatus.WARMING_UP }
        // S7a: recovery is OK once 2 metrics are judged, so the nights still needed are the 2nd-smallest (0 = ready).
        val needed = metrics.map { m -> if (m.range.status == RangeStatus.WARMING_UP) m.range.nightsNeeded ?: LEARNING_NIGHTS else 0 }.sorted()
        return Result(state, metrics, judged.size, judged.firstOrNull()?.metric, if (anyWarming) needed[MIN_JUDGED - 1] else null)
    }

    fun judged(range: FactorRange) = range.status == RangeStatus.IN_RANGE || range.status == RangeStatus.BELOW || range.status == RangeStatus.ABOVE

    private fun metric(m: EffectMetric, dashboard: Dashboard, sign: SignVerdict): RecoveryMetric {
        val (data, key) = when (m) {
            EffectMetric.HRV -> dashboard.hrv.lastNight to FactorKey.HRV
            EffectMetric.RESTING_HR -> dashboard.restingHeartRate to FactorKey.RESTING_HR
            else -> dashboard.bodyBattery.atWake to FactorKey.BODY_BATTERY
        }
        val range = rangeOf(dashboard, key)
        val isJudged = judged(range)
        val badSide = if (m == EffectMetric.RESTING_HR) RangeStatus.ABOVE else RangeStatus.BELOW
        val off = (isJudged && range.status == badSide) || sign == SignVerdict.WORSE
        val farOff = isJudged && farOff(m, data, range, dashboard.hrv.band.lowUpper)
        return RecoveryMetric(m, data.value, range, sign, off, farOff, data.last7Days)
    }

    /** The ADR 0011 range of [key]; NO_DATA when the dashboard carries none (it always does once computed by the service). */
    fun rangeOf(dashboard: Dashboard, key: FactorKey): FactorRange =
        dashboard.ranges.firstOrNull { it.key == key }?.range ?: FactorRange(RangeStatus.NO_DATA, null, null, null, null)

    /** HRV on Garmin's band: below `lowUpper`; otherwise beyond `mean -+ 2 sd` of the serialized 28-day baseline. */
    private fun farOff(m: EffectMetric, data: Metric, range: FactorRange, hrvLowUpper: Int?): Boolean {
        val value = data.value ?: return false
        if (m == EffectMetric.HRV && range.source == RangeSource.GARMIN_BALANCED) {
            return hrvLowUpper != null && value < hrvLowUpper
        }
        val mean = data.baseline28d.mean ?: return false
        val sd = data.baseline28d.sd ?: return false
        return if (m == EffectMetric.RESTING_HR) value > mean + FAR_OFF_SD * sd else value < mean - FAR_OFF_SD * sd
    }
}
