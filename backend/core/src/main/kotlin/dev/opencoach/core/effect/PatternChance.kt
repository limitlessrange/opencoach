package dev.opencoach.core.effect

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * ADR 0034 section 19.1: the chance bar of one item and one metric. Pure arithmetic on the z values of the WITH and WITHOUT observations: [passes] compares
 * two groups, [awayFromZero] asks it of one. The stretches (a longest row of neighbours of the same group in date order) count as the proofs, so two holiday
 * weeks are two proofs, not fourteen. The Energie page and, since #337, every card of "Wat werkt voor jou" use it ([ChanceRule]).
 * The observations are health data: nothing here is logged or printed.
 */
internal object PatternChance {
    const val MIN_OBSERVATIONS = EffectStats.MIN_OBSERVATIONS
    const val MIN_STRETCHES = 5
    private const val MIN_SE = 1e-9

    /** How unlikely chance has to be, by the two-sided normal value [z]: 0.2% for the items (section 19.1), 0.1% for what the watch measured (section 21.5). */
    enum class Bar(val z: Double) { ITEM(3.090232), MEASURED(3.290527) }

    /** One observation: the item's date and the z of the metric on it. */
    class Reading(val date: LocalDate, val z: Double)

    /** True when the metric passes the bar of section 19.1 for [with] against [without]. */
    fun passes(with: List<Reading>, without: List<Reading>, bar: Bar = Bar.ITEM): Boolean {
        val n1 = with.size
        val n2 = without.size
        if (n1 < MIN_OBSERVATIONS || n2 < MIN_OBSERVATIONS) return false
        val mean1 = with.sumOf { it.z } / n1
        val mean2 = without.sumOf { it.z } / n2

        // stretches: in date order, a new one starts whenever the group changes
        val sums = mutableListOf<DoubleArray>() // per stretch: [group (0 or 1), the sum of (z - the group's mean)]
        val ordered = (with.map { 0 to it } + without.map { 1 to it }).sortedBy { it.second.date }
        var lastGroup = -1
        for ((group, reading) in ordered) {
            if (group != lastGroup) sums += doubleArrayOf(group.toDouble(), 0.0)
            sums.last()[1] += reading.z - if (group == 0) mean1 else mean2
            lastGroup = group
        }
        val stretches1 = sums.filter { it[0] == 0.0 }
        val stretches2 = sums.filter { it[0] == 1.0 }
        val g1 = stretches1.size
        val g2 = stretches2.size
        if (g1 < MIN_STRETCHES || g2 < MIN_STRETCHES) return false

        val d = mean1 - mean2
        if (!EffectStats.isClear(d)) return false

        val ss = with.sumOf { (it.z - mean1) * (it.z - mean1) } + without.sumOf { (it.z - mean2) * (it.z - mean2) }
        val pooled = sqrt(ss / (n1 + n2 - 2))
        val se1 = pooled * sqrt(1.0 / n1 + 1.0 / n2)
        fun variance(stretches: List<DoubleArray>, n: Int): Double =
            stretches.size.toDouble() / (stretches.size - 1) * stretches.sumOf { it[1] * it[1] } / (n.toDouble() * n)
        val se2 = sqrt(variance(stretches1, n1) + variance(stretches2, n2))
        val se = maxOf(se1, se2)
        if (!(se > MIN_SE)) return false
        return abs(d) / se >= threshold(g1 + g2 - 2, bar)
    }

    /** ADR 0034 section 19.10: the mean of [values], one per date, lies further from 0 than chance explains. Values without any spread are no proof. */
    fun awayFromZero(values: List<Double>): Boolean {
        val n = values.size
        if (n < MIN_OBSERVATIONS) return false
        val mean = values.sum() / n
        val se = sqrt(values.sumOf { (it - mean) * (it - mean) } / (n - 1)) / sqrt(n.toDouble())
        return se > MIN_SE && abs(mean) / se >= threshold(n - 1)
    }

    /** The two-sided value of Student's t at [bar] by the closed expansion of section 19.1 (df is at least 8 in [passes], at least 4 in [awayFromZero]). */
    fun threshold(df: Int, bar: Bar = Bar.ITEM): Double {
        val z = bar.z
        val z3 = z * z * z
        val z5 = z3 * z * z
        val z7 = z5 * z * z
        val d = df.toDouble()
        return z + (z3 + z) / (4 * d) + (5 * z5 + 16 * z3 + 3 * z) / (96 * d * d) + (3 * z7 + 19 * z5 + 17 * z3 - 15 * z) / (384 * d * d * d)
    }
}
