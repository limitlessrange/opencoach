package dev.opencoach.core.planner

import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.PlanningHelp
import dev.opencoach.core.onboarding.PlanningHelpReader
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.planner.port.WeekMessageKind
import dev.opencoach.core.planner.port.WeekMessageRepository
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.shared.TransactionRunner
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class SundayOutcome {
    /** A proposal stands ready, with its message. */
    DRAFTED,
    SKIPPED_HELP_OFF,
    SKIPPED_WEEK_OFF,

    /** This week already has a message that counts: a second run sends nothing. */
    SKIPPED_MESSAGE_EXISTS,
    SKIPPED_PLAN_EXISTS,
    SKIPPED_PAUSED,

    /** Three proposals in a row were ignored: this run set the pause. */
    PAUSED,

    /** Nothing to plan with, and only fixed sessions: a message without a plan (ADR 0051 H19). */
    EMPTY,
    FIXED,
    DISCARDED_HELP_OFF,
    DISCARDED_NO_WORKOUTS,

    /** The plan was no longer GENERATING when its content was finished: nothing is stored. */
    PLAN_GONE,
    FAILED,
}

/**
 * ADR 0021 section 3.4 and ADR 0051 H13, H17 to H20: on Sunday 18:00 (sync zone) a proposal for next week, with its message, for every user for whom help is
 * on ([PlanningHelpReader]: said yes, Weekplan on, answered before the run's tick) and who has no plan for that week yet; [runMonday] once more on Monday for
 * whom Sunday left nothing. No coach and no profile are needed: the plan is MODEL only when the user's model is AVAILABLE, else FALLBACK with its reason
 * ([WeekPlannerService.draft]). The job never accepts a plan (invariant I3). The app runs it per user inside that user's scope on the coach executor.
 */
class SundayDraftJob(
    private val planner: WeekPlannerService,
    private val plans: WeekPlanRepository,
    private val rows: WeekMessageRepository,
    /** ADR 0051 H13: the one reader of the answer. Required: no default, because a default would mean "on". */
    private val help: PlanningHelpReader,
    /** H20: stops the sending at a moment, unless the person answered again since the answer that was judged. False when they did. */
    private val pause: (userId: UserId, answeredAt: Instant, at: Instant) -> Boolean,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val zone: ZoneId,
    /** ADR 0033 section 3.3: the user's functions; null = Weekplan on. */
    private val contexts: PlannerContexts? = null,
) {
    /**
     * [tick] is the moment of the cron tick, not of this person's turn in the queue (H13): who says yes after it reads "Volgende zondag", and a queue that
     * passes midnight still plans the week after the tick.
     */
    fun run(userId: UserId, tick: Instant): SundayOutcome = run(userId, IsoWeeks.mondayOf(day(tick)).plusDays(7), answeredBefore = tick)

    /** H18: the second try, for this week, only for who had answered before the Sunday 18:00 before it. */
    fun runMonday(userId: UserId, tick: Instant): SundayOutcome {
        val sunday = day(tick).with(TemporalAdjusters.previous(DayOfWeek.SUNDAY))
        return run(userId, IsoWeeks.mondayOf(day(tick)), answeredBefore = sunday.atTime(PlanningHelp.SUNDAY_TICK).atZone(zone).toInstant())
    }

    private fun day(tick: Instant): LocalDate = tick.atZone(zone).toLocalDate()

    private fun run(userId: UserId, week: LocalDate, answeredBefore: Instant): SundayOutcome {
        val state = help.state(userId, answeredBefore)
        val answeredAt = state.answeredAt
        if (!state.on || answeredAt == null) return SundayOutcome.SKIPPED_HELP_OFF
        if (contexts?.active(userId)?.week == false) return SundayOutcome.SKIPPED_WEEK_OFF
        if (rows.find(userId, week)?.let(WeekMessage::counts) == true) return SundayOutcome.SKIPPED_MESSAGE_EXISTS
        planner.failStale(userId) // a plan whose work was lost with the server is not a plan the person made
        if (plans.plansOfWeek(userId, week).any { it.status == PlanStatus.GENERATING || it.status == PlanStatus.DRAFT || it.status == PlanStatus.ACCEPTED }) {
            return SundayOutcome.SKIPPED_PLAN_EXISTS
        }
        if (state.pausedAt != null) return SundayOutcome.SKIPPED_PAUSED
        if (PlanningPause.due(rows.inRange(userId, week.minusWeeks(PlanningPause.WEEKS.toLong()), week.minusWeeks(1)), week, answeredAt)) {
            return if (pause(userId, answeredAt, clock.instant())) SundayOutcome.PAUSED else SundayOutcome.SKIPPED_HELP_OFF // a newer answer came after the tick
        }
        if (planner.nothingToPlanWith(userId, coachCounts = true)) {
            return if (rows.save(userId, week, WeekMessageKind.EMPTY, null, clock.instant())) SundayOutcome.EMPTY else SundayOutcome.SKIPPED_MESSAGE_EXISTS
        }
        val id = start(userId, week) ?: return SundayOutcome.SKIPPED_PLAN_EXISTS // a draft appeared in the meantime
        var outcome = SundayOutcome.FAILED // what stays when `generate` breaks, before or while it is stored
        planner.generate(userId, id) { content -> outcome = transactions.run { finish(userId, week, id, content) } }
        return outcome
    }

    /** H17.7, one transaction: the row exists before the draft does, so no moment and no crash leaves a draft that no message knows (H21). */
    private fun start(userId: UserId, week: LocalDate): Long? = try {
        transactions.run {
            val id = planner.startDraft(userId, week, null)
            if (!rows.save(userId, week, WeekMessageKind.PROPOSAL, id, clock.instant())) throw PlannerException(PlannerError.DRAFT_EXISTS)
            id
        }
    } catch (_: PlannerException) {
        null
    }

    /** H17.9, inside one transaction, in place of "it becomes the draft": the model call is slow, so the switches are read again first. */
    private fun finish(userId: UserId, week: LocalDate, id: Long, content: PlanContent): SundayOutcome {
        val now = clock.instant()
        // The plan was wanted when the run started; only a "no" (or Weekplan off) since then withdraws it, a repeated "yes" does not.
        val instead = when {
            !help.isOn(userId) -> SundayOutcome.DISCARDED_HELP_OFF
            content.workouts.isEmpty() ->
                if (content.source == PlanSource.FALLBACK && planner.nothingToPlanWith(userId, coachCounts = false)) SundayOutcome.EMPTY else SundayOutcome.DISCARDED_NO_WORKOUTS
            content.meals.isEmpty() && content.workouts.all { it.fixed } -> SundayOutcome.FIXED
            else -> null
        }
        if (instead == null) {
            if (!plans.complete(userId, id, content, now)) return SundayOutcome.PLAN_GONE
            rows.made(userId, id, now)
            return SundayOutcome.DRAFTED
        }
        if (!plans.discardGenerating(userId, id, now)) return SundayOutcome.PLAN_GONE
        if (instead == SundayOutcome.EMPTY) rows.save(userId, week, WeekMessageKind.EMPTY, null, now)
        if (instead == SundayOutcome.FIXED) rows.save(userId, week, WeekMessageKind.FIXED, null, now)
        return instead
    }
}
