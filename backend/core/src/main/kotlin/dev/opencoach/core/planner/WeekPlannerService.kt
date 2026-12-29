package dev.opencoach.core.planner

import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.shared.LanguageModel
import dev.opencoach.core.shared.LanguageModels
import dev.opencoach.core.shared.ModelException
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.FallbackReason
import dev.opencoach.core.plan.MealieSync
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.profile.CoachProfiles
import dev.opencoach.core.planner.port.MealPlanWriter
import dev.opencoach.core.planner.port.WeekPlanRepository
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/**
 * ADR 0021 sections 3.3 and 3.4: the draft workflow (model, repair, deterministic fix, FALLBACK) and the plan
 * lifecycle. Slow work ([generate], [afterAccept], [syncMeals]) is meant to run on the coach executor; the app starts
 * it, core never spawns a thread. Nothing here logs request text, model text or a Mealie address.
 */
class WeekPlannerService(
    private val plans: WeekPlanRepository,
    private val profiles: CoachProfiles,
    private val contexts: PlannerContexts,
    private val models: LanguageModels,
    private val mealWriter: MealPlanWriter,
    private val clock: Clock,
    private val zone: ZoneId,
    /** A plan whose generation started this long ago and never finished lost its work (ADR 0021 R25.5: 3 x model timeout + 2 min). */
    private val staleAfter: Duration = DEFAULT_STALE_AFTER,
) {
    // ------------------------------------------------------------------------------------------------ draft

    /**
     * Creates the GENERATING plan (the 202 of `POST /api/week/draft`). [language] is stored on the profile (R5).
     * @throws PlannerException PAST_WEEK, DRAFT_EXISTS, INVALID_LANGUAGE
     */
    fun startDraft(userId: UserId, weekStart: LocalDate, language: String?): Long {
        if (weekStart.plusDays(6) < contexts.today()) throw PlannerException(PlannerError.PAST_WEEK)
        failStale(userId) // a plan whose work was lost must not block the week for ever
        if (language != null) {
            if (language !in CoachProfile.LANGUAGES) throw PlannerException(PlannerError.INVALID_LANGUAGE)
            profiles.saveLanguage(userId, language, clock.instant())
        }
        return plans.createGenerating(userId, weekStart, clock.instant()) ?: throw PlannerException(PlannerError.DRAFT_EXISTS)
    }

    /** A plan whose generation started more than [staleAfter] ago and never finished became FAILED. Returns how many. */
    fun failStale(userId: UserId): Int = plans.failStale(userId, clock.instant().minus(staleAfter), clock.instant())

    /**
     * Fills a GENERATING plan: DRAFT with the result, or FAILED when something unexpected broke. Throws only when that failure itself cannot
     * be stored; a restart then fails the plan. [finish] is what happens with the finished content; by default it becomes the draft, and the Sunday job
     * (ADR 0051 H17.9) may withdraw the plan instead.
     */
    fun generate(userId: UserId, planId: Long, finish: (PlanContent) -> Unit = { plans.complete(userId, planId, it, clock.instant()) }) {
        // The first two calls too: a plan that is never marked started is never stale, so an error there would block its week until a restart.
        try {
            val plan = plans.plan(userId, planId) ?: return
            // A task that was queued while its plan was failed (restart, stale) or discarded must not call the model at all.
            if (!plans.markStarted(userId, planId, clock.instant())) return
            finish(draft(userId, plan.weekStart))
        } catch (e: Exception) {
            log.warn("Week plan {} of user {} failed unexpectedly ({})", planId, userId.value, e.javaClass.simpleName)
            plans.fail(userId, planId, clock.instant())
        }
    }

    /** The workflow of section 3.3 without storing anything. */
    fun draft(userId: UserId, weekStart: LocalDate): PlanContent {
        val profile = profiles.find(userId) ?: CoachProfile()
        val ctx = contexts.context(userId, weekStart, profile)
        val model = models.forUser(userId)
        val reason = withoutCoach(profile, model)
        val content = if (reason != null) FallbackPlanner.plan(ctx, reason) else modelDraft(model, ctx) ?: FallbackPlanner.plan(ctx, FallbackReason.FAILED)
        // ADR 0033 section 3.3: with Eten off the plan holds no meals (the context has no recipes or meal slots either).
        return if (ctx.functions.food) content else content.copy(meals = emptyList())
    }

    /** Why the coach cannot make the plan, or null when it can (on, and its model available). */
    private fun withoutCoach(profile: CoachProfile, model: LanguageModel): FallbackReason? = when {
        !profile.enabled -> FallbackReason.OFF
        model.status != ModelStatus.AVAILABLE -> FallbackReason.NOT_CONFIGURED
        else -> null
    }

    /**
     * ADR 0051 H17.6: no fixed sessions, no usual sport by the rules planner's own filter, and, only while the coach can make the plan and [coachCounts],
     * also no "trainingen per week" of 1 or more (the coach can fill those; the rules place only what somebody does).
     */
    fun nothingToPlanWith(userId: UserId, coachCounts: Boolean): Boolean {
        val profile = profiles.find(userId) ?: CoachProfile()
        if (profile.fixedSessions.isNotEmpty() || FallbackPlanner.usualSports(contexts.usual(userId)).isNotEmpty()) return false
        val wanted = profile.sessionsPerWeek ?: 0
        return !coachCounts || wanted < 1 || withoutCoach(profile, models.forUser(userId)) != null
    }

    private fun modelDraft(model: LanguageModel, ctx: CoachContext): PlanContent? {
        val g = ctx.rules
        val system = PlannerPrompts.withScope(PlannerPrompts.draftSystem(g.profile.language), ctx)
        var messages: List<ModelMessage> = listOf(ModelMessage.User(PlannerPrompts.draftUser(ctx)))
        var purpose = ModelPurpose.DRAFT_WEEK
        var last: PlanContent? = null
        var lastScore = Int.MAX_VALUE
        for (round in 0..MAX_REPAIRS) {
            val reply = try {
                model.complete(ModelRequest(purpose, system, messages, responseSchema = PlannerPrompts.DRAFT_SCHEMA))
            } catch (e: ModelException) {
                log.info("Model call failed for a draft ({}: {})", e.javaClass.simpleName, e.message) // fixed adapter text (R38)
                return last?.let { finalise(it, g) }
            }
            val text = reply.text?.takeIf { reply.stop == ModelStop.END || reply.stop == ModelStop.LENGTH }
            val parsed = text?.let { PlanParser.parse(it, g) } ?: ParsedPlan(null, listOf("the reply was empty or refused"))
            val violations = parsed.plan?.let { Guardrails.check(it, g) }.orEmpty()
            // Keep the best reply of the rounds (fewest problems), not just the latest one.
            parsed.plan?.let { if (parsed.issues.size + violations.size <= lastScore) { last = it; lastScore = parsed.issues.size + violations.size } }
            if (parsed.plan != null && parsed.issues.isEmpty() && violations.isEmpty()) return finalise(parsed.plan, g)
            if (round == MAX_REPAIRS) break
            messages = messages + ModelMessage.Assistant(reply.text) + ModelMessage.User(PlannerPrompts.repairUser(parsed.issues, violations))
            purpose = ModelPurpose.REPAIR_WEEK
        }
        return last?.let { finalise(it, g) }
    }

    /** Step 4: the deterministic fixes; meals get their recipe names from the list. */
    private fun finalise(plan: PlanContent, g: GuardrailInput): PlanContent = PlanFixer.fix(plan, g)

    // --------------------------------------------------------------------------------------------- lifecycle

    /**
     * DRAFT to ACCEPTED. Returns what [afterAccept] has to do.
     * @throws PlannerException PLAN_NOT_FOUND, NOT_A_DRAFT
     */
    fun accept(userId: UserId, planId: Long): AcceptedPlan {
        val plan = plans.plan(userId, planId) ?: throw PlannerException(PlannerError.PLAN_NOT_FOUND)
        if (plan.status != PlanStatus.DRAFT) throw PlannerException(PlannerError.NOT_A_DRAFT)
        val result = plans.accept(userId, planId, clock.instant()) ?: throw PlannerException(PlannerError.NOT_A_DRAFT)
        return AcceptedPlan(plan.weekStart, result.archivedPlanIds)
    }

    /**
     * After the accept, on the coach executor: deletes the Mealie entries of the plans this one replaced (their ids are read
     * NOW, after any sync of those plans that was queued before this task), then writes this plan's meals.
     */
    fun afterAccept(userId: UserId, planId: Long, archivedPlanIds: List<Long>) {
        archivedPlanIds.forEach { deleteEntriesOf(userId, it) }
        syncMeals(userId, planId)
    }

    /**
     * Discards a plan (only the status changes here). The Mealie entries OpenCoach created for it are deleted by the
     * caller with [deleteEntriesOf] on the coach executor, never in the request.
     * @throws PlannerException PLAN_NOT_FOUND
     */
    fun discard(userId: UserId, planId: Long) {
        if (!plans.discard(userId, planId, clock.instant())) throw PlannerException(PlannerError.PLAN_NOT_FOUND)
    }

    /**
     * Deletes the Mealie entries recorded for plan [planId] AT THIS MOMENT. Run on the coach executor after a discard or an undo: a
     * sync of that plan queued earlier has ended (FIFO) and stops writing once the plan is not ACCEPTED any more.
     *
     * ADR 0051 H25: a meal forgets its entry only when Mealie no longer has it. A failed delete keeps the id, and [syncMeals] then creates nothing for that
     * meal, so Mealie being down during an undo never gives a meal twice. A plan that was taken again in the meantime keeps its entries.
     */
    fun deleteEntriesOf(userId: UserId, planId: Long) {
        for (m in plans.meals(userId, planId)) {
            val entryId = m.mealieEntryId ?: continue
            if (plans.plan(userId, planId)?.status == PlanStatus.ACCEPTED) return
            try {
                mealWriter.deleteEntry(userId, entryId)
            } catch (e: Exception) {
                log.info("Mealie delete for user {} failed ({})", userId.value, e.javaClass.simpleName)
                continue
            }
            plans.saveMeal(userId, m.copy(mealieEntryId = null, mealieStatus = MealieSync.NONE))
        }
    }

    /** R7: marks the meals that are not yet in Mealie PENDING; the caller runs [syncMeals]. @throws PlannerException PLAN_NOT_FOUND, NOT_ACCEPTED */
    fun prepareMealieRetry(userId: UserId, planId: Long) {
        val plan = plans.plan(userId, planId) ?: throw PlannerException(PlannerError.PLAN_NOT_FOUND)
        if (plan.status != PlanStatus.ACCEPTED) throw PlannerException(PlannerError.NOT_ACCEPTED)
        // Runs beside a sync on the coach executor: nothing read here is written back, or an entry id stored in between would be lost and the meal made twice.
        if (plans.markMealsPending(userId, planId)) plans.setMealieSync(userId, planId, MealieSync.PENDING)
    }

    /** Writes every meal that is not yet DONE into Mealie (ADR 0021 R7). The plan ends DONE, or FAILED when any meal failed. */
    fun syncMeals(userId: UserId, planId: Long) {
        val plan = plans.plan(userId, planId)
        if (plan == null || plan.status != PlanStatus.ACCEPTED) return
        // ADR 0033 section 3.3: with Eten off nothing is written to Mealie; stored planned meals stay as they are.
        if (!contexts.active(userId).food) return
        val meals = plans.meals(userId, planId)
        if (meals.isEmpty()) {
            plans.setMealieSync(userId, planId, MealieSync.NONE)
            return
        }
        var failed = false
        for (m in meals.filter { it.mealieStatus != MealieSync.DONE }) {
            // The plan may have been discarded or replaced while we write: stop, nothing new may reach Mealie then.
            if (plans.plan(userId, planId)?.status != PlanStatus.ACCEPTED) return
            if (m.mealieEntryId != null) { // still in Mealie since before an undo whose delete failed (ADR 0051 H25)
                plans.saveMeal(userId, m.copy(mealieStatus = MealieSync.DONE))
                continue
            }
            try {
                val entryId = mealWriter.createEntry(userId, m.date, m.slot, m.recipeId)
                plans.saveMeal(userId, m.copy(mealieEntryId = entryId, mealieStatus = MealieSync.DONE))
            } catch (e: Exception) {
                failed = true
                log.info("Mealie write for plan {} of user {} failed ({})", planId, userId.value, e.javaClass.simpleName)
                plans.saveMeal(userId, m.copy(mealieStatus = MealieSync.FAILED))
            }
        }
        plans.setMealieSync(userId, planId, if (failed) MealieSync.FAILED else MealieSync.DONE)
    }

    // ------------------------------------------------------------------------------------------------- items

    /**
     * R9: the user sets DONE, SKIPPED or PLANNED by hand: [PlanWorkout.statusManual] becomes true and PLANNED clears the
     * activity. @throws PlannerException PLANNED_WORKOUT_NOT_FOUND, INVALID_STATUS, NOT_ACCEPTED
     */
    fun setWorkoutStatus(userId: UserId, workoutId: Long, status: WorkoutStatus): PlanWorkout {
        val stored = plans.workout(userId, workoutId) ?: throw PlannerException(PlannerError.PLANNED_WORKOUT_NOT_FOUND)
        if (status == WorkoutStatus.MOVED) throw PlannerException(PlannerError.INVALID_STATUS)
        if (stored.planStatus != PlanStatus.ACCEPTED) throw PlannerException(PlannerError.NOT_ACCEPTED)
        val activityId = if (status == WorkoutStatus.PLANNED) null else stored.workout.activityId
        // An undo of the plan at this very moment wins or waits (ADR 0051 H25): a status never lands on a plan that is only a proposal again.
        if (!plans.setWorkoutStatus(userId, workoutId, status)) throw PlannerException(PlannerError.NOT_ACCEPTED)
        // The user decided about this item: a suggestion for it is moot.
        plans.proposalsOfWorkout(userId, workoutId).filter { it.status == ProposalStatus.OPEN }
            .forEach { plans.resolveProposal(userId, it.id, ProposalStatus.EXPIRED, clock.instant()) }
        return stored.workout.copy(status = status, statusManual = true, activityId = activityId)
    }

    class AcceptedPlan(val weekStart: LocalDate, val archivedPlanIds: List<Long>)

    companion object {
        private const val MAX_REPAIRS = 2
        val DEFAULT_STALE_AFTER: Duration = Duration.ofSeconds(3 * 90L).plusMinutes(2)
        private val log = LoggerFactory.getLogger(WeekPlannerService::class.java)
    }
}
