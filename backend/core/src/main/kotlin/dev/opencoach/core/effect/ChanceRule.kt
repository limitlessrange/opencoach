package dev.opencoach.core.effect

import dev.opencoach.core.effect.PatternChance.Reading

/** What the chance bar and the weekday say of one metric of a card. */
internal enum class Counts {
    YES,

    /** It counts, but it falls on the same weekdays every week, so it may also be those days: the card says so (`fixedDays`). */
    ON_FIXED_DAYS,
    NO,
}

/**
 * ADR 0008 "Amendment 2026-12-28 (#337)", points 2 and 3: when a metric of a session card or a journal card may be called clear. The one place for both.
 * The readings are health data: nothing here is logged or printed.
 */
internal object ChanceRule {
    /** A weekday belongs to the WITH group's days when this share of each group is on its own side; in tenths, so the comparison stays in whole numbers. */
    private const val APART_TENTHS = 8

    /**
     * The metrics of [usable] (those that meet the sample rule of the card) that count, in the same order; no value is [Counts.NO]. [shown] is the
     * `effectSd` of the card, unrounded.
     */
    fun <M> counting(usable: List<M>, shown: (M) -> Double, with: (M) -> List<Reading>, without: (M) -> List<Reading>): Map<M, Counts> =
        usable.filter { EffectStats.isClear(shown(it)) }
            .associateWith { judge(with(it), without(it), up = shown(it) > 0) }
            .filterValues { it != Counts.NO }

    /**
     * The bar, then the same bar without the weekday. Lost by the weekday: it still counts when the days could never be told apart, unless the days that can be
     * prove the opposite. [up] is the side of the effect the card shows: for most cards that is the WITH group's own mean, and a difference to the other side
     * does not prove it.
     */
    fun judge(with: List<Reading>, without: List<Reading>, up: Boolean): Counts {
        if (!passes(with, without, up)) return Counts.NO
        val corrected = withoutWeekday(with + without)
        val withCorrected = corrected.take(with.size)
        val withoutCorrected = corrected.drop(with.size)
        return when {
            passes(withCorrected, withoutCorrected, up) -> Counts.YES
            passes(withCorrected, withoutCorrected, !up) -> Counts.NO
            weekdayTellsApart(with, without) -> Counts.ON_FIXED_DAYS
            else -> Counts.NO
        }
    }

    private fun passes(with: List<Reading>, without: List<Reading>, up: Boolean): Boolean =
        PatternChance.passes(with, without) && (mean(with) > mean(without)) == up

    private fun mean(readings: List<Reading>): Double = readings.map { it.z }.average()

    /** ADR 0034 section 21.4: every reading minus the mean of its weekday, plus the mean of all; in the order of [readings]. */
    fun withoutWeekday(readings: List<Reading>): List<Reading> {
        val all = readings.map { it.z }.average()
        val weekday = readings.groupBy { it.date.dayOfWeek }.mapValues { (_, same) -> same.map { it.z }.average() }
        return readings.map { Reading(it.date, it.z - weekday.getValue(it.date.dayOfWeek) + all) }
    }

    /** A weekday is a WITH day when it holds a WITH reading and at least as many of them as WITHOUT readings; at least 80% of each group on its own side. */
    private fun weekdayTellsApart(with: List<Reading>, without: List<Reading>): Boolean {
        val withPerDay = with.groupingBy { it.date.dayOfWeek }.eachCount()
        val withoutPerDay = without.groupingBy { it.date.dayOfWeek }.eachCount()
        val withDays = withPerDay.filter { (day, count) -> count >= (withoutPerDay[day] ?: 0) }.keys
        val withOnThem = with.count { it.date.dayOfWeek in withDays }
        val withoutElsewhere = without.count { it.date.dayOfWeek !in withDays }
        return withOnThem * 10 >= with.size * APART_TENTHS && withoutElsewhere * 10 >= without.size * APART_TENTHS
    }
}
