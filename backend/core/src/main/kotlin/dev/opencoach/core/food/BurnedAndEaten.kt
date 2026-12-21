package dev.opencoach.core.food

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/** What Garmin says a day burned, in whole kcal. [restingKcal] and [activeKcal] are both null or both set, and add up to [kcal]. */
data class DayBurned(val kcal: Int, val restingKcal: Int?, val activeKcal: Int?)

/** ADR 0022 F37: the burned side of one day, and the difference [balanceKcal] (eaten minus burned; negative = ate less). */
data class DayBurnedAndEaten(val date: LocalDate, val burned: DayBurned?, val balanceKcal: Int?)

/** ADR 0022 F37.3: one ISO week (Monday [from]) with the days it counts and their mean difference rounded to 10 (null under 4 days). */
data class BalanceWeek(val from: LocalDate, val countedDays: Int, val meanBalanceKcal: Int?)

/**
 * ADR 0022 F37: what a person ate next to what they burned, per day and per ISO week. Pure arithmetic over [DayFacts]; the caller decides
 * who may see it (only mode CONNECTED, F37.4).
 */
object BurnedAndEaten {
    /** The burned numbers of [facts]: burned = Garmin's total (> 0), resting = its BMR (> 0), active = the difference; null when unknown. */
    fun burned(facts: DayFacts): DayBurned? {
        val burned = facts.garminTotalKcal?.takeIf { it > 0.0 }?.roundToInt() ?: return null
        val resting = facts.garminBmrKcal?.takeIf { it > 0.0 }?.roundToInt()?.takeIf { it <= burned } ?: return DayBurned(burned, null, null)
        return DayBurned(burned, resting, burned - resting)
    }

    /**
     * One entry per day of [days]. The difference only for a complete day before [today] with a burned value (F37.2). Yesterday also waits
     * for the watch: its stored value can still be last evening's, so it has a difference only when [watchUploadedToday] (today's
     * `daily_summary` has a measured heart rate). Days before yesterday never wait.
     */
    fun days(days: List<DayFacts>, today: LocalDate, watchUploadedToday: Boolean): List<DayBurnedAndEaten> = days.map { facts ->
        val burned = burned(facts)
        val intake = facts.intakeKcal
        val settled = facts.date != today.minusDays(1) || watchUploadedToday
        val balance = if (burned != null && intake != null && settled && facts.date.isBefore(today) && ExpenditureEstimator.isComplete(facts)) {
            intake.roundToInt() - burned.kcal
        } else {
            null
        }
        DayBurnedAndEaten(facts.date, burned, balance)
    }

    /** Every ISO week whose Monday is in [days] (a week that starts before the range is left out), oldest first, the running one too. */
    fun weeks(days: List<DayBurnedAndEaten>): List<BalanceWeek> {
        val first = days.firstOrNull()?.date ?: return emptyList()
        val byMonday = days.groupBy { it.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
        return byMonday.filterKeys { !it.isBefore(first) }.toSortedMap().map { (monday, inWeek) ->
            val balances = inWeek.mapNotNull { it.balanceKcal }
            val mean = if (balances.size >= WeekBalance.MIN_COUNTED_DAYS) WeekBalance.roundedToTen(balances.sum().toDouble() / balances.size) else null
            BalanceWeek(monday, balances.size, mean)
        }
    }
}
