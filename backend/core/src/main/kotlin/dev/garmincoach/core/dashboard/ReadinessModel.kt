package dev.garmincoach.core.dashboard

import java.math.BigDecimal
import java.math.MathContext
import java.time.Duration

/** What a factor evaluated to, before weighting. */
internal sealed interface FactorEval {
    data class Present(val value: Double, val reference: FactorReference?, val subScore: Double) : FactorEval
    data class Missing(val reason: MissingReason) : FactorEval
}

/**
 * The tunable part of ADR 0004 §2 in one place: weights, thresholds and formulas. Weights are integer hundredths so
 * coverage is exact and 0.60 counts as sufficient (R10).
 */
internal object ReadinessModel {
    const val BASELINE_7D_DAYS = 7
    const val BASELINE_7D_MIN_DAYS = 4
    const val BASELINE_28D_DAYS = 28
    const val BASELINE_28D_MIN_DAYS = 14

    val WAKE_WINDOW_BEFORE: Duration = Duration.ofMinutes(30)
    val WAKE_WINDOW_AFTER: Duration = Duration.ofMinutes(60)

    const val MIN_COVERAGE_HUNDREDTHS = 60
    const val SAFE_LOAD_MAX = 1.3
    /** LOAD needs `D - firstStoredDay >= 27`, i.e. 28 stored days (R6). */
    const val MIN_LOAD_HISTORY_DAYS = 27L
    const val READY_MIN_SCORE = 75
    const val MODERATE_MIN_SCORE = 50

    private val weightHundredths = mapOf(
        FactorKey.SLEEP to 30,
        FactorKey.HRV to 25,
        FactorKey.RESTING_HR to 20,
        FactorKey.BODY_BATTERY to 15,
        FactorKey.LOAD to 10,
    )

    fun weightOf(key: FactorKey): Int = weightHundredths.getValue(key)

    /** Requires `0 < lowUpper < balancedLow` (R5); values above balancedUpper simply score 100. */
    fun hrvSubScore(x: Int, lowUpper: Int, balancedLow: Int): Double = when {
        x >= balancedLow -> 100.0
        x >= lowUpper -> 60.0 + 40.0 * (x - lowUpper) / (balancedLow - lowUpper)
        else -> maxOf(0.0, 60.0 * x / lowUpper)
    }

    fun restingHrSubScore(value: Int, baselineMean: Double): Double {
        val delta = value - baselineMean
        return if (delta <= 0) 100.0 else maxOf(0.0, 100.0 - 10.0 * delta)
    }

    fun loadSubScore(ratio: Double): Double =
        if (ratio <= SAFE_LOAD_MAX) 100.0 else maxOf(0.0, 100.0 - 200.0 * (ratio - SAFE_LOAD_MAX))

    fun bandOf(score: Int): ReadinessBand = when {
        score >= READY_MIN_SCORE -> ReadinessBand.READY
        score >= MODERATE_MIN_SCORE -> ReadinessBand.MODERATE
        else -> ReadinessBand.TAKE_IT_EASY
    }

    /** Re-normalises over the present factors (R2, R10); [evals] must hold every [FactorKey]. */
    fun assess(evals: Map<FactorKey, FactorEval>): Readiness {
        val present = evals.filterValues { it is FactorEval.Present }.keys
        val coverageHundredths = present.sumOf { weightOf(it) }
        val factors = FactorKey.entries.map { factor(it, evals.getValue(it), coverageHundredths) }
        val sufficient = coverageHundredths >= MIN_COVERAGE_HUNDREDTHS &&
            (FactorKey.SLEEP in present || FactorKey.HRV in present)
        val score = if (sufficient) {
            Rounding.roundToInt(factors.mapNotNull { it.contribution }.fold(BigDecimal.ZERO) { a, c -> a + BigDecimal.valueOf(c) })
        } else {
            null
        }
        return Readiness(
            status = if (sufficient) ReadinessStatus.OK else ReadinessStatus.INSUFFICIENT_DATA,
            score = score,
            band = score?.let { bandOf(it) },
            coverage = coverageHundredths / 100.0,
            factors = factors,
        )
    }

    private fun factor(key: FactorKey, eval: FactorEval, coverageHundredths: Int): Factor {
        val weight = weightOf(key)
        return when (eval) {
            is FactorEval.Missing -> Factor(
                key, FactorStatus.MISSING, eval.reason, weight / 100.0, 0.0, null, null, null, null,
            )
            is FactorEval.Present -> {
                val share = BigDecimal(weight).divide(BigDecimal(coverageHundredths), MathContext.DECIMAL128)
                Factor(
                    key = key,
                    status = FactorStatus.OK,
                    missingReason = null,
                    weight = weight / 100.0,
                    effectiveWeight = Rounding.round(share, 2).toDouble(),
                    value = eval.value,
                    reference = eval.reference,
                    subScore = Rounding.round(eval.subScore, 1),
                    contribution = Rounding.round(share.multiply(BigDecimal.valueOf(eval.subScore)), 1).toDouble(),
                )
            }
        }
    }
}
