package dev.opencoach.core.status

import dev.opencoach.core.body.Usual
import dev.opencoach.core.recovery.RecoveryRules
import dev.opencoach.core.recovery.RecoverySigns
import dev.opencoach.core.recovery.SignVerdict
import dev.opencoach.core.dashboard.Dashboard
import dev.opencoach.core.dashboard.FactorKey
import dev.opencoach.core.dashboard.RangeStatus
import dev.opencoach.core.dashboard.EffectMetric
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** ADR 0014 S5 (Slaap & stress). */
object SleepStressRules {
    const val SHORT_PERCENT = 85
    const val NEARLY_ENOUGH_PERCENT = 90
    const val LEARNING_NIGHTS = 14
    const val USUAL_DAYS = 14L
    const val USUAL_MIN_DAYS = 5
    val USUAL_WINDOW: Duration = Duration.ofMinutes(60)
    const val MIN_SD = 1.0

    /** [state] null: either no night ([learningHave] null) or no need and no valid duration baseline (LEARNING). */
    data class Morning(val state: SleepStressState?, val learningHave: Int?)

    /** The morning rule (MORNING / AFTER_SESSION), first match. Integer comparisons: `100 * s < k * need * 60`. */
    fun morning(dashboard: Dashboard): Morning {
        val seconds = dashboard.sleep.duration.value ?: return Morning(null, null)
        val signs = RecoverySigns.of(dashboard).associate { it.metric to it.verdict }
        val scoreWorse = signs[EffectMetric.SLEEP_SCORE] == SignVerdict.WORSE
        val durationWorse = signs[EffectMetric.SLEEP_DURATION] == SignVerdict.WORSE
        val restless = RecoveryRules.rangeOf(dashboard, FactorKey.SLEEP).status == RangeStatus.BELOW || scoreWorse
        val need = dashboard.sleep.needMinutes.actual?.takeIf { it > 0 }
        if (need != null) {
            val s100 = 100L * seconds
            val needSeconds = need * 60L
            val state = when {
                s100 < SHORT_PERCENT * needSeconds -> SleepStressState.SHORT
                restless -> SleepStressState.RESTLESS
                s100 < NEARLY_ENOUGH_PERCENT * needSeconds || durationWorse -> SleepStressState.NEARLY_ENOUGH
                else -> SleepStressState.GOOD
            }
            return Morning(state, null)
        }
        val baseline = dashboard.sleep.duration.baseline28d
        val mean = baseline.mean
        val sd = baseline.sd
        if (!baseline.valid || mean == null || sd == null) return Morning(null, baseline.sampleDays)
        val state = when {
            seconds < mean - sd -> SleepStressState.SHORT
            restless -> SleepStressState.RESTLESS
            durationWorse -> SleepStressState.NEARLY_ENOUGH
            else -> SleepStressState.GOOD
        }
        return Morning(state, null)
    }

    /** EVENING: BUSY when today's stress is above the usual at this time; otherwise the morning word stays. */
    fun evening(morning: SleepStressState?, usual: StressUsual?): SleepStressState? =
        if (usual == StressUsual.ABOVE) SleepStressState.BUSY else morning

    fun stressLevel(value: Int): StressLevel = when {
        value <= 25 -> StressLevel.REST
        value <= 50 -> StressLevel.LOW
        value <= 75 -> StressLevel.MEDIUM
        else -> StressLevel.HIGH
    }

    data class Usual(val usual: StressUsual, val n: Int)

    /**
     * Today's [avgSoFar] at local time [at] vs, for each of the [USUAL_DAYS] days before [today], the snapshot nearest
     * to that local time within +-60 min (the later on a tie). Needs [USUAL_MIN_DAYS] such days; sample SD floored at 1.
     */
    fun usual(avgSoFar: Int, at: LocalTime, today: LocalDate, zone: ZoneId, snapshots: List<Pair<Instant, Int>>): Usual {
        val values = (1..USUAL_DAYS).mapNotNull { back ->
            val target = today.minusDays(back).atTime(at).atZone(zone).toInstant()
            snapshots
                .filter { abs(Duration.between(target, it.first).toMillis()) <= USUAL_WINDOW.toMillis() }
                .minWithOrNull(compareBy<Pair<Instant, Int>> { abs(Duration.between(target, it.first).toMillis()) }.thenByDescending { it.first })
                ?.second
        }
        if (values.size < USUAL_MIN_DAYS) return Usual(StressUsual.NOT_ENOUGH_DATA, values.size)
        val mean = values.average()
        val sd = max(MIN_SD, sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)))
        val usual = when {
            avgSoFar >= mean + sd -> StressUsual.ABOVE
            avgSoFar <= mean - sd -> StressUsual.BELOW
            else -> StressUsual.IN_LINE
        }
        return Usual(usual, values.size)
    }

    /** `sum(max(0, need - slept))` in minutes over nights with both values; null below 4 such nights. */
    fun debt(nights: List<SleepDay>): Int? {
        val both = nights.mapNotNull { n -> n.needMinutes?.let { need -> n.sleepMinutes?.let { need to it } } }
        if (both.size < MIN_DEBT_NIGHTS) return null
        return both.sumOf { (need, slept) -> max(0, need - slept) }
    }

    const val MIN_DEBT_NIGHTS = 4
}
