package dev.garmincoach.core.fitness

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.dashboard.DashboardInputs
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.port.StatusQueries
import dev.garmincoach.core.status.RecoveryRules
import java.time.LocalDate

/**
 * ADR 0020: reads the inputs of the weekly verdict ONCE and evaluates the judged week, the early warning and the
 * history of past Sundays. The caller owns `today` (one clock read per request, ADR 0009 B19); nothing is stored.
 */
class WeekVerdictService(
    private val dashboards: DashboardService,
    private val inputs: DashboardInputs,
    private val queries: StatusQueries,
) {
    /** Dashboards of `[oldest E - 55, today]`, the VO2 series and fitness-age rows of the last year, the first stored day. */
    fun read(userId: UserId, today: LocalDate, historyWeeks: Int = 1): WeekInputs {
        require(historyWeeks >= 1) { "historyWeeks must be at least 1" }
        val oldest = settledEnd(today).minusDays(WEEK_DAYS * (historyWeeks - 1L))
        val dates = DateRange(oldest.minusDays(WINDOW_DAYS), today).dates().toList()
        // The status cards (Cijfers, Verloop, then-vs-now) read the last 56 days out of this same map.
        check(dates.size >= MIN_CARD_DAYS) { "the week window must cover the status cards' 56 days" }
        val (sport, vo2) = Vo2Series.of(queries.vo2Max(userId, DateRange(today.minusDays(FITNESS_DAYS), today)))
        val fitnessAge = queries.fitnessAge(userId, DateRange(today.minusDays(FITNESS_DAYS), today)).sortedBy { it.date }
        val first = inputs.firstStoredDay(userId)
        return WeekInputs(dashboards.dashboards(userId, dates, first), sport, vo2, fitnessAge, first)
    }

    /** Evaluate from inputs that [read] returned for the same [today] and at least [historyWeeks]. */
    fun evaluate(today: LocalDate, inputs: WeekInputs, historyWeeks: Int = 1): WeekVerdicts {
        val s = settledEnd(today)
        val history = (0 until historyWeeks).map { WeekVerdictRules.evaluate(s.minusDays(WEEK_DAYS * it), inputs) }
        val settled = history.first()
        // Today's served recovery state: the morning counts only once the night is in (ADR 0014 S4), as in the status.
        val todayDashboard = inputs.dashboards[today]
        val served = todayDashboard?.takeIf { it.sleep.duration.value != null }?.let { RecoveryRules.evaluate(it).state }
        val rolling = WeekVerdictRules.evaluate(today, inputs, TodayRecovery(today, served))
        val early = rolling.takeIf { it.verdict == WeekVerdict.WATCH && settled.verdict != WeekVerdict.WATCH }
        return WeekVerdicts(today, settled, rolling, early, history)
    }

    /** The verdicts of the judged week and the early warning, nothing else (home, strength). */
    fun current(userId: UserId, today: LocalDate): WeekVerdicts = evaluate(today, read(userId, today))

    companion object {
        const val WEEK_DAYS = 7L
        /** Rows 3 and 4 look back 55 days from E. */
        const val WINDOW_DAYS = 55L
        const val FITNESS_DAYS = 365L
        /** StatusService reads its cards from the week window, so the window may never be shorter than this. */
        const val MIN_CARD_DAYS = 56

        /** ADR 0020 section 1: the Sunday before today's ISO week (on a Monday, today - 1). */
        fun settledEnd(today: LocalDate): LocalDate = today.minusDays(today.dayOfWeek.value.toLong())
    }
}
