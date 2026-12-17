package dev.opencoach.core.food

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sign

/**
 * ADR 0022 F23 (design D77 section 4): the 7-day line after an over-target day. [kcal] is the sum of (eaten - target) over the
 * [countedDays] counted days of the window of 7 days ending [through], rounded to 10: negative = under the targets, positive = over.
 * The client picks "even" itself when |kcal| < 100, so the words follow one rule on both clients.
 */
data class WeekBalance(val kcal: Int, val countedDays: Int, val through: LocalDate) {
    companion object {
        const val WINDOW_DAYS = 7
        const val MIN_COUNTED_DAYS = 4
        private const val ROUND_TO = 10L

        /**
         * The line of [date], or null when the client shows none. It is shown when [date] is over its target (window ends [date]), or when
         * [date] is [today], is not over, and yesterday was over (the morning after: window ends yesterday). A counted day has a stored
         * target (in [targets]) and is complete (the expenditure rule of section 3); fewer than [MIN_COUNTED_DAYS] counted days say
         * nothing about a week, so the line is hidden. [days] holds the facts of the days it knows.
         */
        fun of(date: LocalDate, today: LocalDate, days: Map<LocalDate, DayFacts>, targets: Map<LocalDate, Int?>): WeekBalance? {
            fun over(day: LocalDate): Boolean {
                val target = targets[day] ?: return false
                return (days[day]?.intakeKcal ?: 0.0) > target
            }
            val through = when {
                date.isAfter(today) -> return null
                over(date) -> date
                date == today && over(date.minusDays(1)) -> date.minusDays(1)
                else -> return null
            }
            val counted = (0 until WINDOW_DAYS).map { through.minusDays(it.toLong()) }.filter { day ->
                targets[day] != null && days[day]?.let { ExpenditureEstimator.isComplete(it) } == true
            }
            if (counted.size < MIN_COUNTED_DAYS) return null
            val sum = counted.sumOf { (days.getValue(it).intakeKcal ?: 0.0) - (targets[it] ?: 0) }
            return WeekBalance(roundedToTen(sum), counted.size, through)
        }

        /** Rounds to 10, half away from zero, so -105 -> -110 and 105 -> 110 (roundToLong would round halves up: -105 -> -100). Shared with [BurnedAndEaten]. */
        fun roundedToTen(value: Double): Int {
            val tens = sign(value) * floor(abs(value) / ROUND_TO + 0.5)
            return (tens.toLong() * ROUND_TO).toInt()
        }
    }
}
