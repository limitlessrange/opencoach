package dev.garmincoach.core.weight

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.sqrt

/** ADR 0022 F24.2 as amended by F24.8.1: whether the weigh-ins of a window say enough about the weight's direction to learn from. */
enum class WeightGrip {
    /** At least 4 weigh-in days and 7700 * se <= 350 kcal/day (F24.9.1): the only state that feeds the adaptive estimate or shows a trend. */
    OK,

    /**
     * Too little to go on: fewer than 4 weigh-in days, under 14 days apart, or an se above 350 that comes only from the 0.6 kg
     * floor (no scatter was seen). Solved by weighing once a week.
     */
    SPARSE,

    /** Scatter that was seen: at least 4 weigh-in days, a residual SD above the 0.6 kg floor and 7700 * se > 350 kcal/day. */
    NOISY,
}

/** ADR 0022 F24.10: why the weight shows no trend, so the words can name the real remedy. */
enum class NoTrend {
    /** Fewer than 4 weigh-in days in the window. */
    FEW,

    /** Enough days, but over too short a period: even without any scatter the line would be too uncertain. */
    SHORT,

    /** Enough days over a long enough period; the scatter around the line is what makes it too uncertain. */
    NOISY,
}

/**
 * The trend line through the weigh-ins of a window (ADR 0022 F24.1-2, F24.8.1). [kgPerDay] is the Theil-Sen slope and
 * [seKgPerDay] its uncertainty; both are null when there is no line (fewer than 2 weigh-in days or under 14 days apart), and
 * they are only to be used when [grip] is [WeightGrip.OK]. [weighIns] is the number of days with a weigh-in in the window.
 */
data class WeightSlope(
    val kgPerDay: Double?,
    val seKgPerDay: Double?,
    val grip: WeightGrip,
    val weighIns: Int,
    /** ADR 0037 section 3: the first weigh-in day of the window and the line's value (kg) on it; null on every SPARSE early return. */
    val firstDay: LocalDate? = null,
    val interceptKg: Double? = null,
    /** F24.10: what [seKgPerDay] would be without scatter above the sigma floor; null when there is no line. */
    val floorSeKgPerDay: Double? = null,
) {
    /** F24.10: null exactly when [grip] is OK. For the weight itself only: it judges by the weight's own kcal limit. */
    fun noTrend(): NoTrend? = when {
        grip == WeightGrip.OK -> null
        weighIns < WeightSlopes.MIN_DAYS_FOR_GRIP -> NoTrend.FEW
        floorSeKgPerDay == null || WeightSlopes.tooUncertain(floorSeKgPerDay) -> NoTrend.SHORT
        else -> NoTrend.NOISY
    }
}

/**
 * ADR 0022 F24, pure. The input is one value per day (that day's latest reading, [WeightTrend.dailyValues]).
 *
 * Theil-Sen (the median of the pairwise slopes) is robust to one water-retention outlier; a weekly weigher over 4 weeks has
 * a slope too, where the old rule needed 3 weigh-ins in a 7-day window at both ends. The uncertainty is
 * `se = sigma / sqrt(sum (t - mean t)^2)` with `sigma = max(0.6 kg, residual standard deviation around the Theil-Sen line)`;
 * the residual one only counts from 4 weigh-in days (with fewer the line fits them too well to say anything).
 */
object WeightSlopes {
    const val WINDOW_DAYS = 28
    const val MIN_WEIGH_IN_DAYS = 2
    const val MIN_SPAN_DAYS = 14L
    const val MIN_DAYS_FOR_RESIDUAL = 4

    /** F24.8.1: OK and NOISY both need 4 weigh-in days (a weekly weigher has 4 in 28 days). */
    const val MIN_DAYS_FOR_GRIP = 4
    const val SIGMA_FLOOR_KG = 0.6

    /** The same energy per kilogram as `TargetCalculator.KCAL_PER_KG` (a test holds them equal). */
    const val KCAL_PER_KG = 7700.0
    const val NOISY_ABOVE_KCAL_PER_DAY = 350.0
    private const val DAYS_PER_WEEK = 7.0

    /** The window of the expenditure estimate: the 28 days BEFORE [today] (today is not over; ADR 0022 section 3). */
    fun before(today: LocalDate, daily: Map<LocalDate, Double>): WeightSlope =
        of(daily, today.minusDays(WINDOW_DAYS.toLong()), today.minusDays(1))

    /** The weight screen (F24.4): the last 28 days, today included. */
    fun through(
        today: LocalDate,
        daily: Map<LocalDate, Double>,
        sigmaFloorKg: Double = SIGMA_FLOOR_KG,
        maxSeKgPerWeek: Double? = null,
    ): WeightSlope = of(daily, today.minusDays(WINDOW_DAYS - 1L), today, sigmaFloorKg, maxSeKgPerWeek)

    /**
     * The slope of the daily values from [from] to [to], both included. [sigmaFloorKg] and [maxSeKgPerWeek] (ADR 0036 section 2) are for
     * series that are not the weight: with a null [maxSeKgPerWeek] the weight's own kcal rule applies, word for word.
     */
    fun of(
        daily: Map<LocalDate, Double>,
        from: LocalDate,
        to: LocalDate,
        sigmaFloorKg: Double = SIGMA_FLOOR_KG,
        maxSeKgPerWeek: Double? = null,
    ): WeightSlope {
        val points = daily.filterKeys { !it.isBefore(from) && !it.isAfter(to) }.toSortedMap()
        val n = points.size
        if (n < MIN_WEIGH_IN_DAYS || ChronoUnit.DAYS.between(points.firstKey(), points.lastKey()) < MIN_SPAN_DAYS) {
            return WeightSlope(null, null, WeightGrip.SPARSE, n)
        }
        val first = points.firstKey()
        val t = points.keys.map { ChronoUnit.DAYS.between(first, it).toDouble() }
        val y = points.values.toList()
        val slope = median((0 until n).flatMap { i -> (i + 1 until n).map { j -> (y[j] - y[i]) / (t[j] - t[i]) } })
        val intercept = median(t.indices.map { y[it] - slope * t[it] })
        val residualSd = if (n >= MIN_DAYS_FOR_RESIDUAL) {
            sqrt(t.indices.sumOf { val r = y[it] - (intercept + slope * t[it]); r * r } / (n - 2))
        } else {
            0.0
        }
        val sigma = max(sigmaFloorKg, residualSd)
        val meanT = t.average()
        val spread = sqrt(t.sumOf { (it - meanT) * (it - meanT) })
        val se = sigma / spread
        val wide = if (maxSeKgPerWeek == null) tooUncertain(se) else se * DAYS_PER_WEEK > maxSeKgPerWeek
        // F24.8.1: OK needs 4 weigh-in days; NOISY only for scatter that was seen (a residual SD above the floor).
        val grip = when {
            n < MIN_DAYS_FOR_GRIP -> WeightGrip.SPARSE
            !wide -> WeightGrip.OK
            residualSd > sigmaFloorKg -> WeightGrip.NOISY
            else -> WeightGrip.SPARSE
        }
        return WeightSlope(slope, se, grip, n, first, intercept, sigmaFloorKg / spread)
    }

    /** The weight's own limit (F24.9.1): [seKgPerDay] is worth more than [NOISY_ABOVE_KCAL_PER_DAY]. */
    internal fun tooUncertain(seKgPerDay: Double): Boolean = KCAL_PER_KG * seKgPerDay > NOISY_ABOVE_KCAL_PER_DAY

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }
}
