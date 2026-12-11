package dev.garmincoach.stub

import dev.garmincoach.garmin.model.DailyWeightSummary
import dev.garmincoach.garmin.model.DateWeightDTO
import dev.garmincoach.garmin.model.UserGoalDTO
import dev.garmincoach.garmin.model.UserGoalsRangeDTO
import dev.garmincoach.garmin.model.WeightRangeDTO
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Synthetic weigh-ins and weight goal (ADR 0021 section 12): the last [HISTORY_DAYS] days, slowly falling, in grams like
 * real Garmin responses (D8; the official spec says kilograms), as is the goal. Like [Days] a pure function of the seed, the date and "today": some days
 * have no weigh-in, some have two. A weigh-in that lies after [now] is not in Garmin yet.
 */
internal class Weights(seed: Long, private val zone: ZoneId, private val today: LocalDate, private val now: Instant) {
    private val noise = Noise(seed)

    private class Entry(val instant: Instant, val date: LocalDate, val kg: Double)

    private fun relOf(date: LocalDate) = date.toEpochDay() - today.toEpochDay()

    private fun entriesOn(date: LocalDate): List<Entry> {
        val rel = relOf(date)
        // The gap week is a Garmin outage: no endpoint has data in it (StubScenarioTest), the weight neither.
        if (rel !in -(HISTORY_DAYS - 1)..0 || Scenarios.gap(rel) || noise.unit(date, "weigh-skip") < SKIP_SHARE) return emptyList()
        val kg = TODAY_KG - rel * FALL_KG_PER_DAY + DAY_SPREAD_KG * noise.signed(date, "weigh")
        val first = date.atTime(LocalTime.of(6, 20).plusMinutes((noise.unit(date, "weigh-time") * 60).toLong())).atZone(zone).toInstant()
        val entries = mutableListOf(Entry(first, date, rounded(kg)))
        if (noise.unit(date, "weigh-twice") < TWICE_SHARE) {
            // A second step on the scale a few minutes later.
            entries += Entry(first.plusSeconds(SECOND_WEIGH_DELAY_SECONDS), date, rounded(kg + REWEIGH_SPREAD_KG * noise.signed(date, "reweigh")))
        }
        return entries.filter { !it.instant.isAfter(now) }
    }

    /** A kitchen-scale step of 100 g. */
    private fun rounded(kg: Double) = (kg * 10).roundToInt() / 10.0

    /** D8: Garmin reports the weights in grams although the spec says kilograms; the stub does as Garmin does. */
    private fun grams(kg: Double) = (kg * GRAMS_PER_KG).roundToInt().toDouble()

    /** ADR 0036 section 10: a body fat percentage that falls slowly with the weight; the same for both weigh-ins of a day. */
    private fun bodyFatPercent(date: LocalDate): Double =
        ((FAT_PCT_TODAY - relOf(date) * FAT_PCT_FALL_PER_DAY + FAT_SPREAD_PCT * noise.signed(date, "fat")) * 10).roundToInt() / 10.0

    /** Muscle mass in GRAMS (an int in the spec, no unit named; real responses are grams): a share of the lean mass, with some scatter. */
    private fun muscleGrams(e: Entry, bodyFat: Double): Int {
        val leanKg = e.kg * (1 - bodyFat / PERCENT)
        return ((leanKg * MUSCLE_SHARE_OF_LEAN + MUSCLE_SPREAD_KG * noise.signed(e.date, "muscle")) * GRAMS_PER_KG).roundToInt()
    }

    /** ADR 0037 C3: body water as a percentage (about 57 at 22 % fat); the same for both weigh-ins of a day, like [bodyFatPercent]. */
    private fun bodyWaterPercent(date: LocalDate, bodyFat: Double): Double =
        ((WATER_SHARE_OF_LEAN * (PERCENT - bodyFat) + WATER_SPREAD_PCT * noise.signed(date, "water")) * 10).roundToInt() / 10.0

    private fun metrics(e: Entry, previous: Double?): DateWeightDTO {
        val bodyFat = bodyFatPercent(e.date)
        return DateWeightDTO(
            date = BigDecimal(e.date.atStartOfDay(zone).toInstant().toEpochMilli()),
            calendarDate = e.date.toString(),
            weight = grams(e.kg),
            bmi = ((e.kg / HEIGHT_M_SQUARED) * 10).roundToInt() / 10.0,
            bodyFat = bodyFat,
            muscleMass = muscleGrams(e, bodyFat),
            bodyWater = bodyWaterPercent(e.date, bodyFat),
            timestampGMT = BigDecimal(e.instant.toEpochMilli()),
            weightDelta = previous?.let { grams(e.kg - it) },
        )
    }

    /** `GET /weight-service/weight/range`: the summaries of the days in [dates] that have at least one weigh-in. */
    fun range(dates: List<LocalDate>): WeightRangeDTO {
        var previous: Double? = entriesOn(dates.firstOrNull()?.minusDays(1) ?: today).lastOrNull()?.kg
        val summaries = dates.mapNotNull { date ->
            val entries = entriesOn(date).ifEmpty { return@mapNotNull null }
            val all = entries.map { e -> metrics(e, previous).also { previous = e.kg } }
            DailyWeightSummary(
                summaryDate = date.toString(),
                numOfWeightEntries = all.size,
                minWeight = grams(entries.minOf { it.kg }),
                maxWeight = grams(entries.maxOf { it.kg }),
                latestWeight = all.last(),
                allWeightMetrics = all,
            )
        }
        return WeightRangeDTO(dailyWeightSummaries = summaries)
    }

    /** `GET /goal-service/goal/user/effective/weightgoal`: one manual goal that started [GOAL_STARTED_DAYS_AGO] days ago. */
    fun goals(): UserGoalsRangeDTO {
        val started = today.minusDays(GOAL_STARTED_DAYS_AGO)
        return UserGoalsRangeDTO(
            userGoals = listOf(
                UserGoalDTO(
                    userGoalCategory = UserGoalDTO.UserGoalCategory.MANUAL,
                    userGoalType = UserGoalDTO.UserGoalType.WEIGHT_GRAMS,
                    // D9: the dates are strings (a date, and date-times) like in real responses.
                    startDate = started.toString(),
                    goalName = "Target weight",
                    goalValue = GOAL_GRAMS,
                    updateDate = started.atTime(8, 0).toString(),
                    createDate = started.atTime(8, 0).toString(),
                    trackingPeriodType = UserGoalDTO.TrackingPeriodType.OPEN,
                ),
            ),
            userGoalRanges = emptyList(),
        )
    }

    companion object {
        const val HISTORY_DAYS = 90L
        private const val GRAMS_PER_KG = 1000.0
        const val GOAL_GRAMS = 80_000.0
        const val TODAY_KG = 84.0
        const val FALL_KG_PER_DAY = 0.035
        private const val DAY_SPREAD_KG = 0.4
        private const val REWEIGH_SPREAD_KG = 0.1
        private const val SKIP_SHARE = 0.12
        private const val TWICE_SHARE = 0.15
        private const val SECOND_WEIGH_DELAY_SECONDS = 300L
        private const val GOAL_STARTED_DAYS_AGO = 120L
        private const val HEIGHT_M_SQUARED = 1.80 * 1.80
        private const val FAT_PCT_TODAY = 22.0
        private const val FAT_PCT_FALL_PER_DAY = 0.025
        private const val FAT_SPREAD_PCT = 0.4
        private const val MUSCLE_SHARE_OF_LEAN = 0.53
        private const val MUSCLE_SPREAD_KG = 0.15
        private const val WATER_SHARE_OF_LEAN = 0.73
        private const val WATER_SPREAD_PCT = 0.3
        private const val PERCENT = 100.0
    }
}
