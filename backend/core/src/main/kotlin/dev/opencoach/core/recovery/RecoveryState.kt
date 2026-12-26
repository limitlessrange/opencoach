package dev.opencoach.core.recovery

import dev.opencoach.core.dashboard.DailyValue
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.dashboard.FactorRange

/** ADR 0014 S4; a closed contract set (codes only, copy is the clients'). */
enum class RecoveryState { RECOVERED, IN_PROGRESS, BEHIND }

data class RecoveryMetric(
    val metric: EffectMetric,
    val value: Int?,
    val range: FactorRange,
    val sign: SignVerdict,
    val off: Boolean,
    val farOff: Boolean,
    val last7: List<DailyValue>,
)
