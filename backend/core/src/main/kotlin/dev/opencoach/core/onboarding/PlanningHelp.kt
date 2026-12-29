package dev.opencoach.core.onboarding

import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.port.FunctionsRepository
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * ADR 0051 H3, H5, H13 and invariant I1: "help is on" = help said yes AND Weekplan is on. The ONE function every caller uses (the Sunday job, later
 * the week message and the evening note); nothing else reads `planningOn`. A missing row, an "all on" fallback or a Weekplan that is off never turn it on.
 * [answeredBefore] (H13): the job passes the moment of its tick, so an answer given after it (yes at 18:01, the person's turn at 18:03) does not count yet.
 */
object PlanningHelp {
    /** Sunday 18:00 local: the moment the Sunday job ticks (`garmincoach.coach.sunday-cron` default). */
    val SUNDAY_TICK: LocalTime = LocalTime.of(18, 0)

    fun isOn(stored: StoredFunctions?, answeredBefore: Instant? = null): Boolean {
        if (stored == null || !stored.planningOn || !stored.active.week) return false
        val answeredAt = stored.planningChosenAt ?: return false
        return answeredBefore == null || answeredAt < answeredBefore
    }

    /** ADR 0051 section 6.1 `nextOn`: the date of the next Sunday 18:00 local strictly after [now] (at 18:00:00 itself: a week later). */
    fun nextOn(now: Instant, zone: ZoneId): LocalDate {
        val today = now.atZone(zone).toLocalDate()
        val sunday = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        return if (ZonedDateTime.of(sunday, SUNDAY_TICK, zone).toInstant() > now) sunday else sunday.plusWeeks(1)
    }
}

/** Help as the planner reads it: [on] is [PlanningHelp.isOn], [answeredAt] the last answer, [pausedAt] when the job stopped sending (ADR 0051 H20; null = not paused). */
data class PlanningHelpState(val on: Boolean, val answeredAt: Instant?, val pausedAt: Instant?)

/** Reads the stored row of a user and asks [PlanningHelp.isOn]: the help reader of the Sunday job, the message and the note (ADR 0051 H13, H16). One read per call, never cached. */
class PlanningHelpReader(private val functions: FunctionsRepository) {
    fun isOn(userId: UserId, answeredBefore: Instant? = null): Boolean = state(userId, answeredBefore).on

    fun state(userId: UserId, answeredBefore: Instant? = null): PlanningHelpState {
        val stored = functions.find(userId)
        return PlanningHelpState(PlanningHelp.isOn(stored, answeredBefore), stored?.planningChosenAt, stored?.planningPausedAt)
    }
}

/**
 * ADR 0051 H7 to H9 and invariant I2: whether the question is asked once on Vandaag, and whether a report that it was on a screen counts.
 * The ONE function for `planning.ask` and for the `PUT .../planning/asked` write; the days are local to [zone].
 */
object PlanningAsk {
    /** Days after the setup was completed (local date) before the question may come: day 6 no, day 7 yes. */
    const val DAYS_AFTER_SETUP = 7L

    /** The Friday of the weekend [today] belongs to, or of the last one when [today] is Monday to Thursday. */
    fun weekendFriday(today: LocalDate): LocalDate = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.FRIDAY))

    /** H7: all six conditions. [weekOn] is the Weekplan switch the server applies; [demo] is demo mode (its PUTs are refused). */
    fun of(stored: StoredFunctions?, weekOn: Boolean, onboarding: StoredOnboarding?, now: Instant, zone: ZoneId, demo: Boolean): Boolean {
        if (demo || !weekOn) return false
        val today = now.atZone(zone).toLocalDate()
        val completed = onboarding?.completedAt?.atZone(zone)?.toLocalDate() ?: return false
        if (completed.plusDays(DAYS_AFTER_SETUP) > today) return false
        if (today.dayOfWeek != DayOfWeek.FRIDAY && today.dayOfWeek != DayOfWeek.SATURDAY && today.dayOfWeek != DayOfWeek.SUNDAY) return false
        if (stored?.planningChosenAt != null) return false
        val asked = stored?.planningAskedOn
        return asked == null || asked == weekendFriday(today)
    }

    /**
     * H8: the server stores [friday] only where the column is null, the person never answered and it is this or an earlier weekend's Friday,
     * on any day of the week. A Friday that is still to come, one already stored and one after an answer change nothing.
     */
    fun reportable(stored: StoredFunctions?, friday: LocalDate, now: Instant, zone: ZoneId): Boolean {
        if (stored?.planningChosenAt != null || stored?.planningAskedOn != null) return false
        return friday <= weekendFriday(now.atZone(zone).toLocalDate())
    }
}
