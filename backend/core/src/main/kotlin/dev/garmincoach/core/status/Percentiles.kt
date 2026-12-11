package dev.garmincoach.core.status

import java.time.LocalTime

/** Nearest-rank percentiles (ADR 0014 S3, S15, S18, S20): the value at rank `ceil(p/100 * n)` of the sorted values. */
internal object Percentiles {
    fun <T : Comparable<T>> nearestRank(values: List<T>, percent: Int): T {
        require(values.isNotEmpty()) { "no values" }
        val sorted = values.sorted()
        val rank = (percent * sorted.size + 99) / 100
        return sorted[(rank - 1).coerceIn(0, sorted.size - 1)]
    }

    /** The nearest-rank median of local times of day, as seconds of day. */
    fun medianSecondOfDay(times: List<LocalTime>): Int = nearestRank(times.map { it.toSecondOfDay() }, 50)

    /** Seconds of day rounded HALF_UP to [stepSeconds], wrapped to 00:00..23:59. */
    fun roundTo(secondOfDay: Int, stepSeconds: Int): LocalTime {
        val rounded = (secondOfDay + stepSeconds / 2) / stepSeconds * stepSeconds
        return LocalTime.ofSecondOfDay(Math.floorMod(rounded, SECONDS_PER_DAY).toLong())
    }

    private const val SECONDS_PER_DAY = 86_400
}
