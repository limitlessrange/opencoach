package dev.garmincoach.core.planner

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.CoachProfileRepository
import dev.garmincoach.core.port.WeekPlanRepository
import java.time.Clock
import java.time.LocalDate

/** Accept or keep (dismiss) a proposal of the adjust triggers (ADR 0021 section 4.2). Nothing is applied without the user. */
class ProposalService(
    private val plans: WeekPlanRepository,
    private val profiles: CoachProfileRepository,
    private val contexts: PlannerContexts,
    private val signals: PlannerSignalSource,
    private val clock: Clock,
    private val zone: java.time.ZoneId,
) {

    /**
     * Applies the change (MOVED when the time changed) and closes the proposal. Returns the week of the plan.
     * @throws PlannerException PROPOSAL_NOT_FOUND, PROPOSAL_CLOSED (also when its plan is no longer the accepted one)
     */
    fun accept(userId: UserId, proposalId: Long): LocalDate {
        val p = plans.proposal(userId, proposalId) ?: throw PlannerException(PlannerError.PROPOSAL_NOT_FOUND)
        if (p.status != ProposalStatus.OPEN) throw PlannerException(PlannerError.PROPOSAL_CLOSED)
        val stored = plans.workout(userId, p.workoutId) ?: throw PlannerException(PlannerError.PROPOSAL_CLOSED)
        val plan = plans.plan(userId, stored.planId) ?: throw PlannerException(PlannerError.PROPOSAL_CLOSED)
        if (plan.status != PlanStatus.ACCEPTED) throw PlannerException(PlannerError.PROPOSAL_CLOSED) // its plan was replaced or discarded
        if (stored.workout.status != WorkoutStatus.PLANNED && stored.workout.status != WorkoutStatus.MOVED) {
            // The item is done or skipped: the suggestion is moot (R25.6).
            plans.resolveProposal(userId, proposalId, ProposalStatus.EXPIRED, clock.instant())
            throw PlannerException(PlannerError.PROPOSAL_CLOSED)
        }
        if (p.trigger.lastsItsDay && p.createdAt.atZone(zone).toLocalDate() != clock.instant().atZone(zone).toLocalDate()) {
            plans.resolveProposal(userId, proposalId, ProposalStatus.EXPIRED, clock.instant()) // R28.1: a chat proposal lasts one local day
            throw PlannerException(PlannerError.PROPOSAL_CLOSED)
        }
        // The week and the calendar may have changed since the proposal was made: the same validator decides again (R26.4).
        val sig = signals.signals(userId)
        val input = contexts.adjustInput(userId, plan.weekStart, profiles.find(userId) ?: CoachProfile(), sig)
        if (!ProposalValidator.isValid(plans.workouts(userId, plan.id), p.workoutId, p.change, p.why, input, allowDate = p.trigger == ProposalTrigger.USER)) {
            plans.resolveProposal(userId, proposalId, ProposalStatus.EXPIRED, clock.instant())
            throw PlannerException(PlannerError.PROPOSAL_CLOSED)
        }
        if (!plans.acceptProposal(userId, proposalId, AdjustTriggers.apply(stored.workout, p.change), clock.instant())) {
            throw PlannerException(PlannerError.PROPOSAL_CLOSED)
        }
        return plan.weekStart
    }

    /** "Keep the plan": an OPEN proposal becomes DISMISSED; a proposal that is already closed stays as it is. @throws PlannerException PROPOSAL_NOT_FOUND */
    fun dismiss(userId: UserId, proposalId: Long) {
        val p = plans.proposal(userId, proposalId) ?: throw PlannerException(PlannerError.PROPOSAL_NOT_FOUND)
        if (p.status == ProposalStatus.OPEN) plans.resolveProposal(userId, proposalId, ProposalStatus.DISMISSED, clock.instant())
    }
}
