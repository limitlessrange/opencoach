package dev.opencoach.stub

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The chance bar of ADR 0034 section 19.1 and the weekday step of ADR 0008 amendment #337 point 3, written out a second time: the stub may not depend on
 * `core`, and a copy that shared its code would agree with any mistake in it. A reading is a date and its z.
 */
internal object StubChance {
    /** Null: the difference does not count. Else true when it may also be the weekday (`fixedDays`). */
    fun verdict(with: List<Pair<LocalDate, Double>>, without: List<Pair<LocalDate, Double>>, up: Boolean): Boolean? {
        if (!proven(with, without, up)) return null
        val all = with + without
        val total = all.map { it.second }.average()
        fun flat(group: List<Pair<LocalDate, Double>>) = group.map { (date, z) ->
            date to z - all.filter { it.first.dayOfWeek == date.dayOfWeek }.map { it.second }.average() + total
        }
        if (proven(flat(with), flat(without), up)) return false
        if (proven(flat(with), flat(without), !up)) return null // without the weekday the opposite is proven
        val withDays = with.map { it.first.dayOfWeek }.filter { day -> with.count { it.first.dayOfWeek == day } >= without.count { it.first.dayOfWeek == day } }.toSet()
        val onTheirOwnSide = with.count { it.first.dayOfWeek in withDays } >= 0.8 * with.size && without.count { it.first.dayOfWeek !in withDays } >= 0.8 * without.size
        return if (onTheirOwnSide) true else null
    }

    private fun proven(with: List<Pair<LocalDate, Double>>, without: List<Pair<LocalDate, Double>>, up: Boolean): Boolean {
        if (with.size < 5 || without.size < 5) return false
        val means = listOf(with, without).map { group -> group.map { it.second }.average() }
        val difference = means[0] - means[1]
        if ((difference > 0) != up || abs(difference) < 0.45) return false

        // every reading as (group, distance to its group's mean) in date order, cut into stretches of one group
        val stretches = mutableListOf<MutableList<Pair<Int, Double>>>()
        (with.map { Triple(it.first, 0, it.second - means[0]) } + without.map { Triple(it.first, 1, it.second - means[1]) }).sortedBy { it.first }
            .forEach { (_, group, off) -> if (stretches.lastOrNull()?.last()?.first == group) stretches.last() += group to off else stretches += mutableListOf(group to off) }
        val counts = listOf(0, 1).map { g -> stretches.count { it.first().first == g } }
        if (counts.any { it < 5 }) return false

        val plain = sqrt(stretches.flatten().sumOf { it.second.pow(2) } / (with.size + without.size - 2) * (1.0 / with.size + 1.0 / without.size))
        val clustered = sqrt(
            listOf(0 to with.size, 1 to without.size).sumOf { (g, n) ->
                val sums = stretches.filter { it.first().first == g }.map { s -> s.sumOf { it.second } }
                sums.sumOf { it.pow(2) } * sums.size / (sums.size - 1) / n.toDouble().pow(2)
            },
        )
        return abs(difference) >= studentT(counts.sum() - 2) * maxOf(plain, clustered)
    }

    /** The two-sided 0.2% value of Student's t for [df] degrees of freedom, from a printed table; between two rows the stricter one. */
    private fun studentT(df: Int): Double = T_TABLE.last { it.first <= df }.second

    private val T_TABLE = listOf(
        8 to 4.501, 9 to 4.297, 10 to 4.144, 11 to 4.025, 12 to 3.930, 13 to 3.852, 14 to 3.787, 15 to 3.733, 16 to 3.686, 17 to 3.646, 18 to 3.610, 19 to 3.579,
        20 to 3.552, 21 to 3.527, 22 to 3.505, 23 to 3.485, 24 to 3.467, 25 to 3.450, 26 to 3.435, 27 to 3.421, 28 to 3.408, 29 to 3.396, 30 to 3.385, 40 to 3.307,
        60 to 3.232, 120 to 3.160,
    )
}
