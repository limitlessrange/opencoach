package dev.opencoach.core.status

import dev.opencoach.core.dashboard.Rounding
import dev.opencoach.core.model.Availability
import dev.opencoach.core.model.AvailabilityUnit
import dev.opencoach.core.model.Percentiles
import dev.opencoach.core.status.port.StatusSession
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * ADR 0014 S3 (Presteren): the current rolling week against the user's normal week. Activities count on their local
 * start date; a missing load counts as 0 (and is surfaced as `sessionsWithoutLoad7d`, never corrected).
 */
object PerformingRules {
    const val PAST_WEEKS = 8
    const val MIN_USABLE_WEEKS = 3
    /** The normal week is at least +-15 % of its median wide. */
    const val FLOOR_LOW = 0.85
    const val FLOOR_HIGH = 1.15
    const val NO_TRAINING_DAYS = 28L
    /** ADR 0004 R6: 28 stored days. */
    const val LEARNING_DAYS = 28

    /** Rolling week k ends on `date - 7k`; [load] is rounded to 1 decimal. */
    data class Week(val k: Int, val end: LocalDate, val load: Double, val sessions: Int, val sessionsWithoutLoad: Int)

    data class Result(
        val state: PerformingState?,
        val availability: Availability,
        val normalWeek: NormalWeek?,
        /** k = 8 .. 0, oldest first. */
        val weeks: List<Week>,
    ) {
        val current: Week get() = weeks.last()
    }

    fun evaluate(date: LocalDate, sessions: List<StatusSession>, firstStoredDay: LocalDate?): Result {
        val weeks = (PAST_WEEKS downTo 0).map { k -> week(date, k, sessions) }
        val usable = weeks.filter { it.k >= 1 && firstStoredDay != null && !it.end.minusDays(6).isBefore(firstStoredDay) }
        if (usable.size < MIN_USABLE_WEEKS) {
            val have = firstStoredDay?.let { (ChronoUnit.DAYS.between(it, date) + 1).toInt() } ?: 0
            return Result(null, Availability.learning(have, LEARNING_DAYS, AvailabilityUnit.DAYS), null, weeks)
        }
        val normal = normalWeek(usable.map { it.load })
        val trained = sessions.any { it.typeKey != null && it.startTimeLocal.toLocalDate() in date.minusDays(NO_TRAINING_DAYS - 1)..date }
        val w0 = weeks.last().load
        val state = when {
            !trained -> PerformingState.NO_TRAINING
            else -> word(w0, normal)
        }
        return Result(state, Availability.OK, normal, weeks)
    }

    /** First match: MUCH_MORE beyond one band width above, BUILDING above, LOWER below, else HOLDING. */
    fun word(current: Double, normal: NormalWeek): PerformingState = when {
        normal.high > 0 && current > normal.high + (normal.high - normal.low) -> PerformingState.MUCH_MORE
        current > normal.high -> PerformingState.BUILDING
        current < normal.low -> PerformingState.LOWER
        else -> PerformingState.HOLDING
    }

    /** P25 / P50 / P75 (nearest rank) of the usable weeks, widened to at least +-15 % of the median; 1 decimal. */
    fun normalWeek(loads: List<Double>): NormalWeek {
        val median = Percentiles.nearestRank(loads, 50)
        val low = minOf(Percentiles.nearestRank(loads, 25), FLOOR_LOW * median)
        val high = maxOf(Percentiles.nearestRank(loads, 75), FLOOR_HIGH * median)
        return NormalWeek(Rounding.round(low, 1), Rounding.round(median, 1), Rounding.round(high, 1), loads.size)
    }

    fun week(date: LocalDate, k: Int, sessions: List<StatusSession>): Week {
        val end = date.minusDays(7L * k)
        val from = end.minusDays(6)
        val inWeek = sessions.filter { it.startTimeLocal.toLocalDate() in from..end }
        val load = inWeek.sumOf { it.trainingLoad ?: 0.0 }
        return Week(k, end, Rounding.round(load, 1), inWeek.size, inWeek.count { it.trainingLoad == null })
    }
}
