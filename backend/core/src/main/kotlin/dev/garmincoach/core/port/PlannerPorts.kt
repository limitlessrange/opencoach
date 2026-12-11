package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.CoachProfile
import dev.garmincoach.core.planner.OneVoiceKind
import dev.garmincoach.core.planner.PlanContent
import dev.garmincoach.core.planner.PlanMeal
import dev.garmincoach.core.planner.PlanStatus
import dev.garmincoach.core.planner.PlanWorkout
import dev.garmincoach.core.planner.Proposal
import dev.garmincoach.core.planner.ProposalStatus
import dev.garmincoach.core.planner.WeekPlan
import dev.garmincoach.core.planner.WorkoutStatus
import dev.garmincoach.core.planner.MealieSync
import java.time.Instant
import java.time.LocalDate

/** `coach_profile` (ADR 0021 section 5). One row per user; every call names the user (ADR 0019). */
interface CoachProfileRepository {
    fun find(userId: UserId): CoachProfile?

    /** Insert or replace every field except `setupDismissedAt` (set elsewhere, read-only here). */
    fun save(userId: UserId, profile: CoachProfile, now: Instant)

    /**
     * ADR 0021 R29.1: writes ONLY the [fields] (names from the chat's `update_profile` whitelist) of [profile] to the existing
     * row, in one UPDATE. Never `enabled` (the opt-in is the user's) and never a field the caller did not change, so an edit the
     * user made meanwhile is not overwritten. A field name outside the whitelist is ignored.
     */
    fun patch(userId: UserId, profile: CoachProfile, fields: Set<String>, now: Instant)

    /** Stores only the language (R5); creates the row with defaults when there is none. */
    fun saveLanguage(userId: UserId, language: String, now: Instant)
}

/** A stored workout with the plan it belongs to. */
data class StoredWorkout(val workout: PlanWorkout, val planId: Long, val planStatus: PlanStatus)

/** What accepting a plan leaves to do: the Mealie entries of the plan it replaced, which GarminCoach created itself. */
data class AcceptResult(val staleMealieEntryIds: List<String>, val archivedPlanIds: List<Long> = emptyList())

/** The week plan tables of V16 (ADR 0021 section 3.4, 8). SQL only in the adapter. */
@Suppress("TooManyFunctions")
interface WeekPlanRepository {
    fun plan(userId: UserId, id: Long): WeekPlan?

    /** The plans of the week that are GENERATING, DRAFT, FAILED or ACCEPTED, oldest first. */
    fun plansOfWeek(userId: UserId, weekStart: LocalDate): List<WeekPlan>

    /** A GENERATING plan for the week, or null when a GENERATING or DRAFT one exists. A FAILED one of that week is DISCARDED. */
    fun createGenerating(userId: UserId, weekStart: LocalDate, now: Instant): Long?

    /** GENERATING to DRAFT with its items; false (nothing written) when the plan is no longer GENERATING. */
    fun complete(userId: UserId, planId: Long, content: PlanContent, now: Instant): Boolean

    /** GENERATING to FAILED. */
    fun fail(userId: UserId, planId: Long, now: Instant)

    /** GENERATING to started: stamps `started_at`. False (nothing written) when the plan is no longer GENERATING. */
    fun markStarted(userId: UserId, planId: Long, now: Instant): Boolean

    /** A GENERATING plan whose work STARTED before [startedBefore] and never finished lost it: FAILED. A queued, not yet started plan is left. Returns how many. */
    fun failStale(userId: UserId, startedBefore: Instant, now: Instant): Int

    /** Startup: every GENERATING plan created before [createdBefore] (the boot instant) belongs to a process that is gone: FAILED. Returns how many. */
    fun failUnfinished(userId: UserId, createdBefore: Instant, now: Instant): Int

    /**
     * DRAFT to ACCEPTED in one transaction: the week's previously accepted plan becomes ARCHIVED (its OPEN proposals
     * EXPIRED), a plan with meals gets `mealieSync` PENDING (else NONE). Null when the plan does not exist or is not a DRAFT.
     */
    fun accept(userId: UserId, planId: Long, now: Instant): AcceptResult?

    /**
     * Any open or accepted plan to DISCARDED (its OPEN proposals EXPIRED); false when there is no such plan. The Mealie
     * entries it created are deleted by the caller off the request thread (they are read from the meals then).
     */
    fun discard(userId: UserId, planId: Long, now: Instant): Boolean

    fun workouts(userId: UserId, planId: Long): List<PlanWorkout>
    fun workout(userId: UserId, workoutId: Long): StoredWorkout?

    /** The user's own status (ADR 0021 R9): writes only `status` and `status_manual = true`; PLANNED also clears `activity_id`. */
    fun setWorkoutStatus(userId: UserId, workoutId: Long, status: WorkoutStatus)

    /** The automatic DONE matching: writes only `status` and `activity_id`, and only while the item is not manual. False when it is. */
    fun matchWorkout(userId: UserId, workoutId: Long, status: WorkoutStatus, activityId: Long?): Boolean

    fun meals(userId: UserId, planId: Long): List<PlanMeal>
    fun saveMeal(userId: UserId, meal: PlanMeal)
    fun setMealieSync(userId: UserId, planId: Long, state: MealieSync)

    fun proposals(userId: UserId, planId: Long, status: ProposalStatus?): List<Proposal>
    fun proposal(userId: UserId, id: Long): Proposal?
    fun proposalsOfWorkout(userId: UserId, workoutId: Long): List<Proposal>

    /** The new id, or null when the workout already has an OPEN proposal. */
    fun insertProposal(userId: UserId, proposal: Proposal): Long?

    /** OPEN to [status]; false when the proposal is not OPEN. */
    fun resolveProposal(userId: UserId, id: Long, status: ProposalStatus, now: Instant): Boolean

    /**
     * ADR 0021 R43.3 (backlog B12): stores the one-voice [kind] of a proposal. Sets it from none, or from AGREE to a disagreement,
     * never otherwise. True when a DISAGREEMENT was newly set (the caller logs it once); false for an AGREE and for no change.
     */
    fun markOneVoice(userId: UserId, proposalId: Long, kind: OneVoiceKind): Boolean

    /**
     * OPEN to ACCEPTED and the proposal's fields of [changed] (intensity, kind, start, minutes, and MOVED when its status is
     * MOVED) on the workout, in one transaction; nothing else of the workout is written. False when the proposal is not OPEN.
     */
    fun acceptProposal(userId: UserId, id: Long, changed: PlanWorkout, now: Instant): Boolean
}
