package dev.opencoach.core.energy

import dev.opencoach.core.effect.ChanceRule
import dev.opencoach.core.effect.EffectStats
import dev.opencoach.core.effect.PatternChance
import java.time.LocalDate
import kotlin.math.sqrt

/**
 * ADR 0034 section 21.1: what the watch measured, in output order. [fallback] stands in for a spread of 0; [today] = the value of today counts (the night is
 * over, the day is not); [namesHighDays] = the sentence is about the days on which it was high.
 */
enum class MeasuredValue(internal val fallback: Double, internal val today: Boolean, internal val namesHighDays: Boolean) {
    SLEEP(1200.0, true, false),
    WAKE(5.0, true, false),
    STRESS(5.0, false, true),
    LOWEST(5.0, false, false),
}

/** How the score of the part was on the days the sentence names, against the other group. */
enum class MeasuredDirection { LOWER, HIGHER }

/** One link: on the days the sentence of [value] names, [part] was filled in [direction]. Health data: redacted. */
class MeasuredCard(val value: MeasuredValue, val part: Battery, val direction: MeasuredDirection, val lowDays: Int, val highDays: Int) {
    override fun toString(): String = "MeasuredCard(redacted)"
}

/**
 * ADR 0034 section 21: whether the scores of Lichaam, Gevoel and Hoofd go together with what the watch measured that day. [days] = the days with a score of
 * one part and a reading of one value, for the pair that has the most of them; [unclear] = the values with [NEEDED_DAYS] days of their own and no card. Health data: redacted.
 */
class MeasuredLinks internal constructor(
    val days: Int,
    val excluded: List<MeasuredValue>,
    val cards: List<MeasuredCard>,
    val unclear: List<MeasuredValue>,
) {
    override fun toString(): String = "MeasuredLinks(redacted)"

    companion object {
        const val NEEDED_DAYS = 30
        private const val NEIGHBOUR_DAYS = 14L
        private const val MIN_NEIGHBOURS_VALUE = 14

        /** One day a week has four, so nearly everybody who gets to [NEEDED_DAYS] days inside the 26 weeks is compared (section 21.3; the rest in 21.11). */
        private const val MIN_NEIGHBOURS_SCORE = 4
        private const val SCORE_FALLBACK = BatteryRules.SCALE.toDouble()
        private const val GROUP_AT = 0.5

        /** Null when no value that is compared has a reading in the window: then there is no part to show. */
        internal fun of(world: PatternsWorld): MeasuredLinks? {
            val excluded = if (world.heartRateMedication) listOf(MeasuredValue.STRESS) else emptyList()
            val window = generateSequence(world.from) { it.plusDays(1) }.takeWhile { !it.isAfter(world.today) }.toList()
            val series = (MeasuredValue.entries - excluded).associateWith { seriesOf(world, it) }
            if (series.values.none { readings -> window.any { it in readings } }) return null

            // per part, because a part is what gets compared: ten days of each of the three are ten days, not thirty
            val daysOf = series.mapValues { (_, readings) -> world.batteryScores.values.maxOfOrNull { scores -> window.count { it in readings && it in scores } } ?: 0 }
            val cards = series.mapNotNull { (value, readings) -> card(value, readings, world.batteryScores, window) }
            val withCard = cards.map { it.value }
            return MeasuredLinks(
                daysOf.values.max(), excluded, cards,
                daysOf.filter { (value, days) -> days >= NEEDED_DAYS && value !in withCard }.keys.toList(),
            )
        }

        /** A value of today that is not finished is no reading at all, so it is no neighbour either (section 21.2). */
        private fun seriesOf(world: PatternsWorld, value: MeasuredValue): Map<LocalDate, Int> = when (value) {
            MeasuredValue.SLEEP -> world.sleepSeconds
            MeasuredValue.WAKE -> world.bodyBatteryAtWake
            MeasuredValue.STRESS -> world.stressAvg.filterValues { it >= 0 } // below 0 is Garmin's "no reading"
            MeasuredValue.LOWEST -> world.lowest
        }.filterKeys { value.today || it < world.today }

        private class Compared(val part: Battery, val low: List<PatternChance.Reading>, val high: List<PatternChance.Reading>) {
            val difference = low.map { it.z }.average() - high.map { it.z }.average()
        }

        /** Section 21.6: the part with the largest difference of those that pass the bar; the order of the parts breaks a tie. */
        private fun card(value: MeasuredValue, readings: Map<LocalDate, Int>, scores: Map<Battery, Map<LocalDate, Int>>, window: List<LocalDate>): MeasuredCard? {
            val valueZ = window.mapNotNull { day -> zAround(readings, day, MIN_NEIGHBOURS_VALUE, value.fallback)?.let { day to it } }.toMap()
            val passing = Battery.entries.mapNotNull { part -> compare(part, valueZ, scores[part].orEmpty()) }
                .filter { PatternChance.passes(it.low, it.high, PatternChance.Bar.MEASURED) }
            val best = EffectStats.bestMetric(passing) { it.difference } ?: return null
            val lowerOnNamedDays = if (value.namesHighDays) best.difference > 0 else best.difference < 0
            return MeasuredCard(value, best.part, if (lowerOnNamedDays) MeasuredDirection.LOWER else MeasuredDirection.HIGHER, best.low.size, best.high.size)
        }

        /** Section 21.4 and 21.5: the score's z without its weekday, on the low days and on the high days of the value; null below [NEEDED_DAYS] days. */
        private fun compare(part: Battery, valueZ: Map<LocalDate, Double>, scores: Map<LocalDate, Int>): Compared? {
            val days = valueZ.keys.mapNotNull { day -> zAround(scores, day, MIN_NEIGHBOURS_SCORE, SCORE_FALLBACK)?.let { PatternChance.Reading(day, it) } }
            if (days.size < NEEDED_DAYS) return null
            val corrected = ChanceRule.withoutWeekday(days)
            return Compared(part, corrected.filter { valueZ.getValue(it.date) <= -GROUP_AT }, corrected.filter { valueZ.getValue(it.date) >= GROUP_AT })
        }

        /** Section 21.3: the reading of [day] against the 14 days before and the 14 days after it, itself left out. */
        private fun zAround(readings: Map<LocalDate, Int>, day: LocalDate, minNeighbours: Int, fallback: Double): Double? {
            val reading = readings[day] ?: return null
            val neighbours = (-NEIGHBOUR_DAYS..NEIGHBOUR_DAYS).filter { it != 0L }.mapNotNull { readings[day.plusDays(it)] }
            if (neighbours.size < minNeighbours) return null
            val mean = neighbours.average()
            val sd = sqrt(neighbours.sumOf { (it - mean) * (it - mean) } / (neighbours.size - 1))
            return (reading - mean) / (if (sd > 0) sd else fallback)
        }
    }
}
