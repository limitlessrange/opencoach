package dev.opencoach.core.planner

import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.PlanningHelpReader
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.WeekPlan
import dev.opencoach.core.planner.port.PlanOverrideRepository
import dev.opencoach.core.planner.port.ProposalAnswer
import dev.opencoach.core.planner.port.ReopenResult
import dev.opencoach.core.planner.port.WeekMessageRepository
import dev.opencoach.core.planner.port.WeekMessageRow
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.port.CoachProfileQueries
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * The Sunday message for the screens (ADR 0051 H16 to H25): what is served, and the three answers of the person that only a proposal has. The rules are
 * [WeekMessage]'s; this reads what they need. Taking a proposal is Week's own accept ([WeekPlannerService.accept]).
 */
class WeekMessageService(
    private val rows: WeekMessageRepository,
    private val plans: WeekPlanRepository,
    private val help: PlanningHelpReader,
    private val profiles: CoachProfileQueries,
    private val overrides: PlanOverrideRepository,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /** What a week view needs: [message], and the plan any row of the week points at, whether it counts or not (`sunday` of the plans). */
    data class OfWeek(val message: WeekMessage?, val sundayPlanId: Long?)

    /** [ofWeek] and [items] are what the same answer shows, so the message is never about a plan that is not in it. */
    fun of(userId: UserId, weekStart: LocalDate, ofWeek: List<WeekPlan>, items: () -> List<PlanWorkout>): OfWeek {
        val row = rows.find(userId, weekStart)
        return OfWeek(served(userId, weekStart, row, ofWeek, items), row?.plan?.id)
    }

    /** H21: on a Sunday the evening note stays away while the week would serve this person a message. False on every other day. */
    fun replacesNote(userId: UserId): Boolean {
        val today = today()
        val weekStart = WeekMessage.weekOf(today)?.takeIf { it > today } ?: return false
        return served(userId, weekStart, rows.find(userId, weekStart), plans.plansOfWeek(userId, weekStart)) { ownSessions(userId, weekStart, today) } != null
    }

    private fun served(userId: UserId, weekStart: LocalDate, row: WeekMessageRow?, ofWeek: List<WeekPlan>, items: () -> List<PlanWorkout>): WeekMessage? {
        val today = today()
        if (weekStart != WeekMessage.weekOf(today)) return null // the other weeks need no further read
        val state = help.state(userId)
        return WeekMessage.served(
            MessageFacts(weekStart, today, zone, state, row, ofWeek, earlier = { kind -> state.answeredAt?.let { rows.count(userId, kind, weekStart, it) } ?: 0 }, items),
        )
    }

    /** The sessions of a week without a plan, as the week view shows them; only asked when there is no plan. */
    private fun ownSessions(userId: UserId, weekStart: LocalDate, today: LocalDate): List<PlanWorkout> =
        PlanSessions.effective(profiles.find(userId) ?: CoachProfile(), weekStart, null, overrides.inRange(userId, weekStart, weekStart.plusDays(6)), today)

    /**
     * H24 "Niet deze week": discards the proposal while it is a DRAFT, never a plan that was taken on another device. True when this call discarded it
     * (the caller then removes its Mealie entries); false when it was discarded already.
     * @throws PlannerException PLAN_NOT_FOUND, NOT_A_DRAFT
     */
    fun skip(userId: UserId, planId: Long): Boolean {
        proposal(userId, planId)
        if (plans.discardDraft(userId, planId, clock.instant())) return true
        if (plans.plan(userId, planId)?.status == PlanStatus.DISCARDED) return false
        throw PlannerException(PlannerError.NOT_A_DRAFT)
    }

    /** H24 "Bekijk in Week": the proposal was not ignored. @throws PlannerException PLAN_NOT_FOUND */
    fun looked(userId: UserId, planId: Long) {
        proposal(userId, planId)
        rows.tapped(userId, planId, clock.instant())
    }

    /**
     * H25: takes back "Neem dit plan" or "Niet deze week" ([answer], the line the person tapped) on the local day of the answer. NOT_A_DRAFT when the plan
     * has the other answer by now. [Reopened.changed] is false when the plan was open already.
     * @throws PlannerException PLAN_NOT_FOUND, NOT_A_DRAFT, UNDO_OVER, DRAFT_EXISTS, PLAN_IN_USE
     */
    fun reopen(userId: UserId, planId: Long, answer: ProposalAnswer): Reopened {
        val weekStart = proposal(userId, planId).weekStart
        val today = today()
        val result = plans.reopen(userId, planId, answer, today.atStartOfDay(zone).toInstant(), today.plusDays(1).atStartOfDay(zone).toInstant(), clock.instant())
        return when (result) {
            ReopenResult.REOPENED -> Reopened(weekStart, changed = true)
            ReopenResult.ALREADY_OPEN -> Reopened(weekStart, changed = false)
            ReopenResult.NOT_FOUND -> throw PlannerException(PlannerError.PLAN_NOT_FOUND)
            ReopenResult.ANSWERED_AGAIN -> throw PlannerException(PlannerError.NOT_A_DRAFT)
            ReopenResult.UNDO_OVER -> throw PlannerException(PlannerError.UNDO_OVER)
            ReopenResult.DRAFT_EXISTS -> throw PlannerException(PlannerError.DRAFT_EXISTS)
            ReopenResult.PLAN_IN_USE -> throw PlannerException(PlannerError.PLAN_IN_USE)
        }
    }

    data class Reopened(val weekStart: LocalDate, val changed: Boolean)

    /** The row of a proposal that counts; the three calls know no other plan. */
    private fun proposal(userId: UserId, planId: Long): WeekMessageRow =
        rows.ofPlan(userId, planId)?.takeIf { WeekMessage.counts(it) } ?: throw PlannerException(PlannerError.PLAN_NOT_FOUND)

    private fun today(): LocalDate = LocalDate.now(clock.withZone(zone))
}
