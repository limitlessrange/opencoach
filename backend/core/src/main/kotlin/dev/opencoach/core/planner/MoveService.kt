package dev.opencoach.core.planner

import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.port.CoachProfileQueries
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * ADR 0021 R44: "Verplaats naar...". The person picks a day; this stores one OPEN proposal with trigger USER that carries only the
 * new date. Nothing is applied here: accepting it ([ProposalService.accept]) re-validates and writes the date (MOVED). The coach's
 * `propose_change` cannot move a day; this is the only writer of a proposal date. Deterministic, no model.
 */
class MoveService(
    private val plans: WeekPlanRepository,
    private val profiles: CoachProfileQueries,
    private val contexts: PlannerContexts,
    private val signals: PlannerSignalSource,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /**
     * The order is fixed (R44.3): the item of the user's ACCEPTED plan, an OPEN proposal on it, then the validity of the move.
     * Returns the week start of the plan (the caller renders that week).
     * @throws PlannerException PLANNED_WORKOUT_NOT_FOUND, NOT_ACCEPTED, PROPOSAL_OPEN, MOVE_NOT_VALID
     */
    fun move(userId: UserId, workoutId: Long, date: LocalDate): LocalDate {
        val now = clock.instant()
        if (workoutId < 0) throw PlannerException(PlannerError.NOT_ACCEPTED) // an occurrence (fixed session, one-off) is not a plan row
        val stored = plans.workout(userId, workoutId) ?: throw PlannerException(PlannerError.PLANNED_WORKOUT_NOT_FOUND)
        val plan = plans.plan(userId, stored.planId) ?: throw PlannerException(PlannerError.PLANNED_WORKOUT_NOT_FOUND)
        if (plan.status != PlanStatus.ACCEPTED) throw PlannerException(PlannerError.NOT_ACCEPTED)
        if (plans.proposalsOfWorkout(userId, workoutId).any { it.status == ProposalStatus.OPEN }) throw PlannerException(PlannerError.PROPOSAL_OPEN)

        val w = stored.workout
        if (w.fixed) throw PlannerException(PlannerError.MOVE_NOT_VALID) // R44.10.1: a fixed session sits on its day (G8)
        val local = now.atZone(zone).toLocalDateTime()
        val valid = (w.status == WorkoutStatus.PLANNED || w.status == WorkoutStatus.MOVED) &&
            w.intensity != Intensity.REST &&
            date >= plan.weekStart && date <= plan.weekStart.plusDays(WEEK_LAST_DAY) &&
            date >= local.toLocalDate() && date != w.date &&
            w.date.atTime(w.start).isAfter(local) && date.atTime(w.start).isAfter(local)
        if (!valid) throw PlannerException(PlannerError.MOVE_NOT_VALID)
        val change = ProposalChange(date = date)
        val input = contexts.adjustInput(userId, plan.weekStart, profiles.find(userId) ?: CoachProfile(), signals.signals(userId))
        if (!ProposalValidator.isValid(plans.workouts(userId, plan.id), workoutId, change, "", input, allowDate = true)) {
            throw PlannerException(PlannerError.MOVE_NOT_VALID)
        }
        val proposal = Proposal(0, plan.id, workoutId, ProposalTrigger.USER, ProposalStatus.OPEN, PlanSource.FALLBACK, change, "", now)
        plans.insertProposal(userId, proposal) ?: throw PlannerException(PlannerError.PROPOSAL_OPEN) // lost the unique race
        return plan.weekStart
    }

    private companion object {
        const val WEEK_LAST_DAY = 6L
    }
}
