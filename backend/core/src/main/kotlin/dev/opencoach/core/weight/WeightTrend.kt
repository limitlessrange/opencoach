package dev.opencoach.core.weight

import dev.opencoach.core.weight.port.WeightReading
import dev.opencoach.core.weight.port.WeightSource
import java.time.LocalDate

enum class GoalSource { GARMIN, PROFILE }

/** One day with a weigh-in: its value and the mean of the daily values of the 7 days ending that day (null: fewer than 3). */
data class WeightPoint(val date: LocalDate, val kg: Double, val avg7Kg: Double?, val source: WeightSource = WeightSource.GARMIN)

data class WeightTrendResult(
    val latestKg: Double?,
    val latestDate: LocalDate?,
    /** [WeightTrend.avg7] of today. */
    val avg7Kg: Double?,
    /** ADR 0022 F24.4, F24.8.3: the [WeightSlopes.through] slope of today times 7; null unless that window's grip is OK. */
    val changePerWeekKg: Double?,
    /** ADR 0022 F24.10: why there is no [changePerWeekKg]; null exactly when there is one. */
    val noTrend: NoTrend?,
    val goalKg: Double?,
    val goalSource: GoalSource?,
    /** ADR 0040 R1: Garmin's own goal in kg (`garminGoalGrams / 1000`), reported whatever [goalKg] and [goalSource] hold; null without one. */
    val garminGoalKg: Double?,
    /** The last [WeightTrend.POINT_DAYS] days with a weigh-in, oldest first. */
    val points: List<WeightPoint>,
    /**
     * ADR 0033 section 5.3: the person may enter a weight by hand (mode is not CONNECTED). Only [WeightService] opens it, from the mode;
     * closed by default, as [WeightService] without modes (CONNECTED).
     */
    val canEnter: Boolean = false,
    /** ADR 0036: where the 28-day change sits; null without a composition day in the last [WeightTrend.POINT_DAYS] days. Only [WeightService] sets it. */
    val composition: Composition? = null,
    /** ADR 0048 R35: distance to the goal and whether it is reached; null without a goal or a weigh-in. Only [WeightService] sets it (it knows the direction). */
    val goalProgress: GoalProgress? = null,
)

/** Pure weight maths (ADR 0021 section 7). Weigh-ins are kilograms (ADR 0021 R1); only Garmin's goal is in grams. */
object WeightTrend {
    const val POINT_DAYS = 90
    const val AVG_WINDOW_DAYS = 7
    const val MIN_VALUES_FOR_AVG = 3
    private const val GRAMS_PER_KG = 1000.0
    private const val DAYS_PER_WEEK = 7

    /** The oldest date [compute] needs readings from: the first point's 7-day window, and the 28 days of the change per week. */
    fun earliestNeeded(today: LocalDate): LocalDate =
        today.minusDays(maxOf(POINT_DAYS - 1L + AVG_WINDOW_DAYS - 1, WeightSlopes.WINDOW_DAYS - 1L))

    /**
     * ADR 0037 G1: [profileGoalKg] (the coach profile's `weight_goal_kg`, ADR 0021 section 5; null until the profile exists) wins
     * over [garminGoalGrams], which is the fallback; ADR 0040 R1: [WeightTrendResult.garminGoalKg] carries Garmin's goal in both cases. Readings after [today] are ignored.
     */
    fun compute(
        readings: List<WeightReading>,
        today: LocalDate,
        garminGoalGrams: Double?,
        profileGoalKg: Double?,
        latestOverall: WeightReading? = null,
    ): WeightTrendResult {
        val winners = dailyReadings(readings.filter { !it.date.isAfter(today) })
        val daily = winners.mapValues { it.value.weightKg }
        // R13: the latest weigh-in may be older than the readings window; without one given, the window's latest.
        val latest = latestOverall?.let { it.date to it.weightKg } ?: daily.maxByOrNull { it.key }?.let { it.key to it.value }
        val firstPoint = today.minusDays(POINT_DAYS - 1L)
        val points = winners.entries
            .filter { !it.key.isBefore(firstPoint) }
            .sortedBy { it.key }
            .map { (date, reading) -> WeightPoint(date, reading.weightKg, avg7(daily, date), reading.source) }
        val avgToday = avg7(daily, today)
        val (goalKg, source) = when {
            profileGoalKg != null -> profileGoalKg to GoalSource.PROFILE
            garminGoalGrams != null -> garminGoalGrams / GRAMS_PER_KG to GoalSource.GARMIN
            else -> null to null
        }
        // ADR 0022 F24.4: the trend line through the weigh-ins of the last 28 days, so a weekly weigher sees a change too;
        // F24.8.3: only with grip OK (never a trend built on too few or too scattered weigh-ins).
        val slope = WeightSlopes.through(today, daily)
        return WeightTrendResult(
            latestKg = latest?.second,
            latestDate = latest?.first,
            avg7Kg = avgToday,
            changePerWeekKg = slope.takeIf { it.grip == WeightGrip.OK }?.kgPerDay?.let { it * DAYS_PER_WEEK },
            noTrend = slope.noTrend(),
            goalKg = goalKg,
            goalSource = source,
            garminGoalKg = garminGoalGrams?.let { it / GRAMS_PER_KG },
            points = points,
        )
    }

    /** The 7-day average of any date, from [readings] (ADR 0022 section 3 needs it at the ends of its window). */
    fun avg7Lookup(readings: List<WeightReading>): (LocalDate) -> Double? {
        val daily = dailyValues(readings)
        return { day -> avg7(daily, day) }
    }

    /**
     * The reading that stands for each day (ADR 0033 section 5.3): on a date with a Garmin reading the latest Garmin reading wins, otherwise
     * the latest manual one.
     */
    fun dailyReadings(readings: List<WeightReading>): Map<LocalDate, WeightReading> =
        readings.groupBy { it.date }.mapValues { (_, day) ->
            val garmin = day.filter { it.source == WeightSource.GARMIN }
            (garmin.ifEmpty { day }).maxBy { it.timestamp }
        }

    /** The value of [dailyReadings] of each day, in kg (also the input of [WeightSlopes]). */
    fun dailyValues(readings: List<WeightReading>): Map<LocalDate, Double> = dailyReadings(readings).mapValues { it.value.weightKg }

    /** Mean (kg) of the daily values in the 7 days ending [day]; null with fewer than [MIN_VALUES_FOR_AVG] values. */
    private fun avg7(daily: Map<LocalDate, Double>, day: LocalDate): Double? {
        val values = (0 until AVG_WINDOW_DAYS).mapNotNull { daily[day.minusDays(it.toLong())] }
        return if (values.size < MIN_VALUES_FOR_AVG) null else values.average()
    }
}
