package dev.garmincoach.core.call

import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.HrvBand
import dev.garmincoach.core.dashboard.Metric
import dev.garmincoach.core.insights.EffectMetric
import kotlin.math.abs

/**
 * ADR 0009 section 5.2 (B7): verdicts from the SERIALIZED (rounded) values of the dashboard, the same rule as Day
 * details (ADR 0004 P1/P2/R16/R22). Parity with `frontend/lib/verdict.ts` via `0009-verdict-cases.json`.
 */
object RecoverySigns {
    fun of(dashboard: Dashboard): List<RecoverySign> = EffectMetric.entries.map { sign(it, dashboard) }

    fun verdict(metric: EffectMetric, data: Metric, hrvBand: HrvBand?): SignVerdict {
        val value = data.value
        val delta = data.deltaVs7d
        if (value == null || delta == null || !data.baseline7d.valid) return SignVerdict.NO_DATA
        if (metric == EffectMetric.HRV && hrvBand != null) {
            val low = hrvBand.balancedLow
            val upper = hrvBand.balancedUpper
            if (low != null && upper != null && value in low..upper) return SignVerdict.IN_LINE
        }
        val sd = data.baseline28d.sd
        val margin = if (sd != null && sd > 0.0) sd else metric.fallbackMargin
        if (abs(delta) < margin) return SignVerdict.IN_LINE
        val up = delta > 0
        return if (up == metric.betterWhenUp) SignVerdict.BETTER else SignVerdict.WORSE
    }

    private fun sign(metric: EffectMetric, dashboard: Dashboard): RecoverySign {
        val data = when (metric) {
            EffectMetric.HRV -> dashboard.hrv.lastNight
            EffectMetric.RESTING_HR -> dashboard.restingHeartRate
            EffectMetric.SLEEP_SCORE -> dashboard.sleep.score
            EffectMetric.SLEEP_DURATION -> dashboard.sleep.duration
            EffectMetric.BODY_BATTERY_AT_WAKE -> dashboard.bodyBattery.atWake
        }
        val hrvBand = if (metric == EffectMetric.HRV) dashboard.hrv.band else null
        val verdict = verdict(metric, data, hrvBand)
        if (verdict == SignVerdict.NO_DATA) return RecoverySign(metric, verdict, null, null, null)
        return RecoverySign(metric, verdict, data.value, data.baseline7d.mean, data.deltaVs7d)
    }
}
