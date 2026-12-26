package dev.opencoach.core.effect

import dev.opencoach.core.dashboard.Rounding
import dev.opencoach.core.dashboard.TrendDirection
import kotlin.math.abs

enum class Strength { CLEAR, SMALL }
enum class Valence { BETTER, WORSE }

/** The effect arithmetic shared by the workout effect cards (ADR 0008 §1), the journal cards (ADR 0010 §3) and the energy patterns (ADR 0034). */
internal object EffectStats {
    const val CLEAR_THRESHOLD = 0.5
    const val MIN_OBSERVATIONS = 5
    const val BASELINE_SPAN_DAYS = 28L

    /** Mean delta, mean z and the same-direction count; all null below [MIN_OBSERVATIONS]. */
    class Stats(val sampleSize: Int, val delta: Double?, val meanZ: Double?, val sameDirection: Int?)

    fun aggregate(present: List<Observation>): Stats {
        if (present.size < MIN_OBSERVATIONS) return Stats(present.size, null, null, null)
        val meanZ = present.sumOf { it.z } / present.size
        val same = present.count { it.z != 0.0 && meanZ != 0.0 && (it.z > 0) == (meanZ > 0) }
        return Stats(present.size, present.sumOf { it.delta } / present.size, meanZ, same)
    }

    /** On the rounded 1-decimal value, so what is displayed and the strength always agree (0.46 shows 0.5 and is CLEAR). */
    fun isClear(effectSd: Double): Boolean = abs(Rounding.round(effectSd, 1)) >= CLEAR_THRESHOLD

    /** The metric of [usable] (in catalogue order) with the largest absolute [diff]; strictly greater, so the first wins a tie. Null when none is usable. */
    fun <M> bestMetric(usable: List<M>, diff: (M) -> Double): M? {
        var best: M? = null
        for (m in usable) {
            val current = best
            if (current == null || abs(diff(m)) > abs(diff(current))) best = m
        }
        return best
    }

    /** The order of OK cards: |effectSd| descending, sampleSize descending, then catalogue order. */
    fun <C> okOrder(effectSd: (C) -> Double, sampleSize: (C) -> Int, catalogue: (C) -> Int): Comparator<C> =
        compareBy<C>({ -abs(effectSd(it)) }, { -sampleSize(it) }, { catalogue(it) })

    fun valence(betterWhenUp: Boolean, effectSd: Double): Valence? {
        if (!isClear(effectSd)) return null
        return if ((effectSd > 0) == betterWhenUp) Valence.BETTER else Valence.WORSE
    }

    /** The same for a direction that is already decided (then against now, the weekly verdict); null when it is stable or unknown. */
    fun valence(betterWhenUp: Boolean, direction: TrendDirection?): Valence? = when (direction) {
        TrendDirection.UP -> if (betterWhenUp) Valence.BETTER else Valence.WORSE
        TrendDirection.DOWN -> if (betterWhenUp) Valence.WORSE else Valence.BETTER
        else -> null
    }
}
