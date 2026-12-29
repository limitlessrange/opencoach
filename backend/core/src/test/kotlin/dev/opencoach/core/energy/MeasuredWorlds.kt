package dev.opencoach.core.energy

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Made-up people for ADR 0034 section 21: four measured series and the scores of the three parts, over the 182 days and the 28 before them. */
internal object MeasuredWorlds {
    val TODAY: LocalDate = LocalDate.parse("2026-12-07")
    val FROM: LocalDate = TODAY.minusDays(181)
    val DAYS: List<LocalDate> = (209L downTo 0L).map { TODAY.minusDays(it) }

    fun world(
        scores: Map<Battery, Map<LocalDate, Int>>,
        sleep: Map<LocalDate, Int> = emptyMap(),
        wake: Map<LocalDate, Int> = emptyMap(),
        stress: Map<LocalDate, Int> = emptyMap(),
        lowest: Map<LocalDate, Int> = emptyMap(),
        medication: Boolean = false,
    ) = PatternsWorld(
        TODAY, FROM, emptyList(), emptyList(), emptySet(), emptyMap(), emptyMap(), wake, lowest, emptyList(), emptyList(), emptySet(),
        batteryScores = scores, sleepSeconds = sleep, stressAvg = stress, heartRateMedication = medication,
    )

    /** A path with spread 1 that hangs together from day to day by [phi]. */
    private fun path(r: Random, phi: Double): DoubleArray {
        val x = DoubleArray(DAYS.size)
        x[0] = r.nextGaussian()
        for (t in 1 until x.size) x[t] = phi * x[t - 1] + sqrt(1 - phi * phi) * r.nextGaussian()
        return x
    }

    /** [size] paths that share half of their variance. */
    private fun family(r: Random, size: Int, phi: Double): List<DoubleArray> {
        val common = path(r, phi)
        return List(size) { path(r, phi).let { own -> DoubleArray(DAYS.size) { t -> sqrt(0.5) * (common[t] + own[t]) } } }
    }

    /**
     * One page of 26 weeks: [link] = how well the state of Lichaam follows the length of the night (0 = nothing follows anything), [linkOfMind] the same for Hoofd, [weekend] = how many
     * spreads everything stands higher at the weekend, [filledIn] = the share of the days with answers. A score is three five-step sentences that each follow
     * the state for 0.8.
     */
    fun page(r: Random, phi: Double, link: Double = 0.0, weekend: Double = 0.0, filledIn: Double = 6.0 / 7, linkOfMind: Double = 0.0): PatternsWorld {
        val measured = family(r, 4, phi)
        val states = family(r, 3, phi)
        for (t in DAYS.indices) {
            states[0][t] = link * measured[0][t] + sqrt(1 - link * link) * states[0][t]
            states[2][t] = linkOfMind * measured[0][t] + sqrt(1 - linkOfMind * linkOfMind) * states[2][t]
        }
        for (series in measured + states) for (t in DAYS.indices) {
            series[t] += if (DAYS[t].dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)) weekend * 5 / 7 else -weekend * 2 / 7
        }
        fun series(k: Int, middle: Int, spread: Int) =
            DAYS.indices.filter { r.nextDouble() >= 0.06 }.associate { t -> DAYS[t] to (middle + spread * measured[k][t]).roundToInt().coerceAtLeast(0) }
        val sleep = series(0, 27_000, 3_600)
        val wake = series(1, 60, 12)
        val stress = series(2, 35, 10)
        val lowest = series(3, 40, 12)
        val filled = DAYS.indices.filter { r.nextDouble() < filledIn }
        fun sentence(state: Double) = (2.4 + 0.8 * state + 0.6 * r.nextGaussian()).roundToInt().coerceIn(0, 4)
        val scores = Battery.entries.withIndex().associate { (k, part) ->
            part to filled.associate { t -> DAYS[t] to (List(3) { sentence(states[k][t]) }.average() * 25).roundToInt() }
        }
        return world(scores, sleep, wake, stress, lowest)
    }
}

/**
 * ADR 0034 section 21.2 to 21.6 written a second time, straight from the text and without production arithmetic; the bar comes from the published 0.1% table
 * of Student's t. Only a pair whose |d| / se lies within 0.03 of the bar, or between two rows of the table, is left undecided.
 */
internal object MeasuredOracle {
    private val table = listOf(8 to 5.041, 10 to 4.587, 20 to 3.850, 30 to 3.646, 60 to 3.460, 120 to 3.373)

    enum class Verdict { PASSES, FAILS, UNDECIDED }

    class PairResult(val part: Battery, val verdict: Verdict, val d: Double, val lowDays: Int, val highDays: Int)

    fun pairs(w: PatternsWorld, value: MeasuredValue, takeWeekdayOff: Boolean = true): List<PairResult> {
        val yesterday = w.today.minusDays(1)
        val (readings, last, spread) = when (value) {
            MeasuredValue.SLEEP -> Triple(w.sleepSeconds, w.today, 1200.0)
            MeasuredValue.WAKE -> Triple(w.bodyBatteryAtWake, w.today, 5.0)
            MeasuredValue.STRESS -> Triple(w.stressAvg.filter { it.value > -1 }, yesterday, 5.0)
            MeasuredValue.LOWEST -> Triple(w.lowest, yesterday, 5.0)
        }
        val usable = readings.filter { it.key <= last }
        return Battery.entries.map { part ->
            val rows = mutableListOf<Triple<LocalDate, Double, Double>>() // the day, z of the value, z of the score
            var day = w.from
            while (day <= last) {
                val a = z(usable, day, 14, spread)
                val b = z(w.batteryScores[part].orEmpty(), day, 4, 25.0)
                if (a != null && b != null) rows += Triple(day, a, b)
                day = day.plusDays(1)
            }
            verdict(part, rows, takeWeekdayOff)
        }
    }

    /** Whether a pair of [value] gets as far as a comparison at all: 30 days with both z's and five of each kind. */
    fun isCompared(w: PatternsWorld, value: MeasuredValue): Boolean = pairs(w, value).any { it.lowDays >= 5 && it.highDays >= 5 }

    private fun z(series: Map<LocalDate, Int>, day: LocalDate, atLeast: Int, spread: Double): Double? {
        val own = series[day] ?: return null
        val others = series.filter { (d, _) -> d != day && d >= day.minusDays(14) && d <= day.plusDays(14) }.values.map { it.toDouble() }
        if (others.size < atLeast) return null
        val mean = others.sum() / others.size
        var squares = 0.0
        for (o in others) squares += (o - mean) * (o - mean)
        val sd = sqrt(squares / (others.size - 1))
        return (own - mean) / if (sd == 0.0) spread else sd
    }

    private fun verdict(part: Battery, rows: List<Triple<LocalDate, Double, Double>>, takeWeekdayOff: Boolean): PairResult {
        fun no(low: Int = 0, high: Int = 0) = PairResult(part, Verdict.FAILS, 0.0, low, high)
        if (rows.size < 30) return no()
        val all = rows.sumOf { it.third } / rows.size
        val grouped = rows.mapNotNull { (day, value, score) ->
            val same = rows.filter { it.first.dayOfWeek == day.dayOfWeek }
            val corrected = if (takeWeekdayOff) score - same.sumOf { it.third } / same.size + all else score
            if (value <= -0.5) true to corrected else if (value >= 0.5) false to corrected else null
        }
        val low = grouped.filter { it.first }.map { it.second }
        val high = grouped.filter { !it.first }.map { it.second }
        if (low.size < 5 || high.size < 5) return no(low.size, high.size)
        val meanLow = low.sum() / low.size
        val meanHigh = high.sum() / high.size
        val lowSums = mutableListOf<Double>()
        val highSums = mutableListOf<Double>()
        for ((i, row) in grouped.withIndex()) {
            val sums = if (row.first) lowSums else highSums
            if (i == 0 || grouped[i - 1].first != row.first) sums += 0.0
            sums[sums.lastIndex] = sums.last() + row.second - if (row.first) meanLow else meanHigh
        }
        val d = meanLow - meanHigh
        if (lowSums.size < 5 || highSums.size < 5 || abs(d) < 0.449) return no(low.size, high.size)
        if (abs(d) < 0.451) return PairResult(part, Verdict.UNDECIDED, d, low.size, high.size)
        val squares = low.sumOf { (it - meanLow) * (it - meanLow) } + high.sumOf { (it - meanHigh) * (it - meanHigh) }
        val perDay = squares / (low.size + high.size - 2) * (1.0 / low.size + 1.0 / high.size)
        fun perStretch(sums: List<Double>, n: Int) = sums.size / (sums.size - 1.0) * sums.sumOf { it * it } / n / n
        val t = abs(d) / sqrt(maxOf(perDay, perStretch(lowSums, low.size) + perStretch(highSums, high.size)))
        val df = lowSums.size + highSums.size - 2
        val least = (table.firstOrNull { it.first >= df }?.second ?: 3.290527) - 0.03
        val most = table.last { it.first <= df }.second + 0.03
        return PairResult(part, if (t >= most) Verdict.PASSES else if (t < least) Verdict.FAILS else Verdict.UNDECIDED, d, low.size, high.size)
    }
}
