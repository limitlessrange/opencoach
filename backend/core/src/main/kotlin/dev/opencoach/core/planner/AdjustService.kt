package dev.opencoach.core.planner

import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.shared.LanguageModels
import dev.opencoach.core.shared.ModelException
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WeekPlan
import dev.opencoach.core.plan.Words
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.profile.port.CoachProfileQueries
import dev.opencoach.core.plan.port.MealieRecipe
import dev.opencoach.core.planner.port.WeekPlanRepository
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * ADR 0021 sections 4.2 and 4.3: evaluates the adjust triggers T1-T4 for the accepted plan, opens one proposal per
 * item (never applied without the user), and expires an OPEN proposal whose trigger no longer holds. Runs on the coach
 * executor after a check-in, a sync run and a calendar refresh; [evaluate] never throws.
 */
class AdjustService(
    private val plans: WeekPlanRepository,
    private val profiles: CoachProfileQueries,
    private val contexts: PlannerContexts,
    private val signals: PlannerSignalSource,
    private val models: LanguageModels,
    private val clock: Clock,
    private val zone: ZoneId,
    /** ADR 0021 R43.5 (backlog B12): count the days on which an open card disagrees with today's call. Off: no judgement, no write, no log. */
    private val oneVoiceCheck: Boolean = false,
) {
    /** Returns the number of proposals opened; the number expired is only logged. */
    fun evaluate(userId: UserId): Int = try {
        run(userId)
    } catch (e: Exception) {
        log.warn("Adjust evaluation of user {} failed unexpectedly ({})", userId.value, e.javaClass.simpleName)
        0
    }

    private fun run(userId: UserId): Int {
        // ADR 0033 section 3.3: with Weekplan off no adjust proposal is made (the open ones stay as they are).
        if (!contexts.active(userId).week) return 0
        val now = clock.instant()
        val today = now.atZone(zone).toLocalDate()
        val tomorrow = today.plusDays(1)
        val accepted = setOf(IsoWeeks.mondayOf(today), IsoWeeks.mondayOf(tomorrow))
            .mapNotNull { w -> plans.plansOfWeek(userId, w).firstOrNull { it.status == PlanStatus.ACCEPTED } }
        if (accepted.isEmpty()) return 0
        val itemsOf = accepted.associate { it.id to plans.workouts(userId, it.id) }
        val workouts = accepted.flatMap { p -> itemsOf.getValue(p.id).filter { it.date == today || it.date == tomorrow }.map { it to p } }
        val open = accepted.flatMap { plans.proposals(userId, it.id, ProposalStatus.OPEN) }
        if (workouts.isEmpty() && open.isEmpty()) return 0

        val profile = profiles.find(userId) ?: CoachProfile()
        val sig = signals.signals(userId)
        // Each item is judged with the input of ITS week (on a Sunday, tomorrow is in next week: its calendar, its context).
        // The recipes do not depend on the week: the first input reads them, the next one reuses them.
        var recipes: Map<String, MealieRecipe>? = null
        val inputs = accepted.associate { p ->
            val input = contexts.adjustInput(userId, p.weekStart, profile, sig, recipes)
            recipes = input.g.recipes
            p.weekStart to input
        }
        fun inputOf(plan: WeekPlan) = inputs.getValue(plan.weekStart)
        val hits = workouts.associate { (w, plan) -> w.id to AdjustTriggers.hits(w, inputOf(plan)) }

        val survivors = mutableListOf<Proposal>()
        for (p in open) {
            // A chat proposal (R28.1) lives until the end of its local day: no trigger has to keep holding for it.
            val expired = if (p.trigger.lastsItsDay) p.createdAt.atZone(zone).toLocalDate() != today else p.trigger !in hits[p.workoutId].orEmpty()
            if (expired) plans.resolveProposal(userId, p.id, ProposalStatus.EXPIRED, now) else survivors += p
        }
        if (oneVoiceCheck) judgeOneVoice(userId, sig.callLevel, today, survivors, itemsOf.values.flatten())
        var opened = 0
        for ((w, plan) in workouts) {
            val history = plans.proposalsOfWorkout(userId, w.id)
            // An item with any OPEN proposal (of any trigger, a chat one too) gets no model call and no new proposal (R29.2).
            if (history.any { it.status == ProposalStatus.OPEN }) continue
            // "Keep the plan" (R24.3): no new proposal for that item on the day it was dismissed.
            if (history.any { it.status == ProposalStatus.DISMISSED && it.resolvedAt?.atZone(zone)?.toLocalDate() == today }) continue
            val trigger = hits[w.id].orEmpty().firstOrNull() ?: continue
            val (change, why, source) = propose(userId, profile, w, trigger, inputOf(plan), itemsOf.getValue(plan.id)) {
                contexts.context(userId, plan.weekStart, profile, sig)
            } ?: continue // not even the deterministic change is valid: no proposal (R26.4)
            if (plans.insertProposal(userId, Proposal(0, plan.id, w.id, trigger, ProposalStatus.OPEN, source, change, why, now)) != null) opened++
        }
        return opened
    }

    /**
     * ADR 0021 R43 (backlog B12): for each OPEN proposal that survived the expiry pass, on an item of [today] that is still PLANNED,
     * stores how it stands to today's call [level]. Codes only: the one INFO line, when a disagreement is newly set, holds the kind and
     * the trigger code and nothing else (no user, date, level, intensity, why text, body part or title).
     */
    private fun judgeOneVoice(userId: UserId, level: CallLevel?, today: LocalDate, open: List<Proposal>, items: List<PlanWorkout>) {
        val byId = items.associateBy { it.id }
        try {
            for (p in open) {
                if (p.trigger == ProposalTrigger.USER) continue // R44.10.4: the person's own move asks nothing about effort
                val item = byId[p.workoutId]?.takeIf { it.date == today && it.status == WorkoutStatus.PLANNED } ?: continue
                val kind = OneVoice.judge(level, item, p) ?: continue
                if (plans.markOneVoice(userId, p.id, kind)) {
                    log.info("one-voice: an open card disagrees with today's call (kind={}, trigger={})", kind.name, p.trigger.name)
                }
            }
        } catch (e: RuntimeException) {
            // A measurement must never stop the adjust evaluation (no new proposal would open): codes only in the log.
            log.warn("One-voice check failed ({})", e.javaClass.simpleName)
        }
    }

    private fun propose(
        userId: UserId,
        profile: CoachProfile,
        w: PlanWorkout,
        trigger: ProposalTrigger,
        input: AdjustInput,
        week: List<PlanWorkout>,
        context: () -> CoachContext,
    ): Triple<ProposalChange, String, PlanSource>? {
        val model = models.forUser(userId)
        if (profile.enabled && model.status == ModelStatus.AVAILABLE) {
            try {
                val ctx = context()
                val reply = model.complete(
                    ModelRequest(
                        ModelPurpose.ADJUST, PlannerPrompts.withScope(PlannerPrompts.adjustSystem(profile.language), ctx),
                        listOf(ModelMessage.User(PlannerPrompts.adjustUser(ctx, w, trigger))), responseSchema = PlannerPrompts.ADJUST_SCHEMA,
                    ),
                )
                val parsed = reply.text?.takeIf { reply.stop == ModelStop.END }?.let { PlanParser.parseChange(it) }
                if (parsed != null && parsed.why.isNotBlank() && ProposalValidator.isValid(week, w.id, parsed.change, parsed.why, input) &&
                    trigger !in AdjustTriggers.hits(AdjustTriggers.apply(w, parsed.change).copy(status = WorkoutStatus.PLANNED), input)
                ) {
                    return Triple(parsed.change, parsed.why, PlanSource.MODEL)
                }
            } catch (e: ModelException) {
                log.info("Model call failed for an adjustment ({}: {})", e.javaClass.simpleName, e.message) // fixed adapter text (R38)
            }
        }
        val fallback = AdjustTriggers.fallbackChange(w, trigger, input, week)
        val why = Words.proposalWhy(trigger, profile.language)
        return Triple(fallback, why, PlanSource.FALLBACK).takeIf { ProposalValidator.isValid(week, w.id, fallback, why, input, relaxed = true) } // ADR 0048 R8: the fallback may lower a session that breaks another rule
    }

    private companion object {
        val log = LoggerFactory.getLogger(AdjustService::class.java)
    }
}
