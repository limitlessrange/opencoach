package dev.opencoach.mobile.text

/**
 * ADR 0046 section 2.4: where the line of a drawn route is broken. The server cuts 200 m around the start and the end, also from the middle of a loop
 * that passes its door, so a straight line across the hole would show a road nobody took. No line between two points whose `t` differs by more than the
 * larger of 20 s and 3 times the median step of that route (an even number of steps: the lower one of the two in the middle).
 */
object RouteBreaks {
    private const val MIN_GAP_SECONDS = 20.0
    private const val MEDIAN_FACTOR = 3.0

    /** The indexes `i` with no line between point `i` and point `i + 1`. */
    fun breaks(t: List<Double>): Set<Int> {
        if (t.size < 2) return emptySet()
        val steps = (0 until t.size - 1).map { t[it + 1] - t[it] }
        val median = steps.sorted()[(steps.size - 1) / 2]
        val limit = maxOf(MIN_GAP_SECONDS, MEDIAN_FACTOR * median)
        return steps.indices.filter { steps[it] > limit }.toSet()
    }
}
