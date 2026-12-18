package dev.opencoach.core.dashboard

/** The five effect metrics, in output order (ADR 0008 §1). [fallbackMargin] is the ADR 0004 R22 fixed margin. */
enum class EffectMetric(val betterWhenUp: Boolean, val fallbackMargin: Double) {
    HRV(true, 3.0),
    RESTING_HR(false, 2.0),
    SLEEP_SCORE(true, 2.0),
    SLEEP_DURATION(true, 1200.0),
    BODY_BATTERY_AT_WAKE(true, 5.0),
}
