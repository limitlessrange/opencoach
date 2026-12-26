package dev.opencoach.core.recovery

import dev.opencoach.core.dashboard.EffectMetric

enum class SignVerdict { NO_DATA, IN_LINE, WORSE, BETTER }

/** One of the five recovery signs; [value], [usual] (baseline7d.mean) and [delta] are null on NO_DATA. */
data class RecoverySign(
    val metric: EffectMetric,
    val verdict: SignVerdict,
    val value: Int?,
    val usual: Double?,
    val delta: Double?,
)
