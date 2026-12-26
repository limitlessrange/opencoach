package dev.opencoach.core.planner

import dev.opencoach.core.checkin.Tier
import dev.opencoach.core.checkin.YouVsGarmin
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WorkoutStatus

/** What the triggers read: the guardrail input (today's call, spots, calendar) and today's check-in energy. */
class AdjustInput(val g: GuardrailInput, val energyToday: Int?)

/**
 * ADR 0021 section 4.3. A trigger asks whether a PLANNED workout of today or tomorrow still fits. Pure.
 * Triggers watch PLANNED and MOVED items. T1 intensity above today's call; T2 overlap with a busy interval (calendar changed); T3 low-tier check-in energy
 * and a NORMAL or HARD workout today; T4 an open REST/GENTLE spot that conflicts with the workout (G3).
 */
object AdjustTriggers {
    /** The triggers that hold for [w], in the order they are offered when several do. */
    fun hits(w: PlanWorkout, input: AdjustInput): List<ProposalTrigger> {
        val g = input.g
        // A MOVED item (a change the user accepted) is still to be done, so it is watched like a PLANNED one.
        if ((w.status != WorkoutStatus.PLANNED && w.status != WorkoutStatus.MOVED) || w.intensity == Intensity.REST) return emptyList()
        val tomorrow = g.today.plusDays(1)
        if (w.date != g.today && w.date != tomorrow) return emptyList()
        if (w.date == g.today && w.start <= g.nowLocal) return emptyList() // started: nothing to change any more (R26.2)
        return buildList {
            val call = g.callLevel
            if (w.date == g.today && call != null && w.intensity > call.toIntensity()) add(ProposalTrigger.T1)
            if (Guardrails.clashesBusy(w, g)) add(ProposalTrigger.T2)
            val energy = input.energyToday
            if (w.date == g.today && energy != null && YouVsGarmin.energyTier(energy) == Tier.LOW && w.intensity >= Intensity.NORMAL) add(ProposalTrigger.T3)
            if ("G3" in Guardrails.cap(w, g).second) add(ProposalTrigger.T4)
        }
    }

    /**
     * The deterministic change for [trigger] (ADR 0021 section 3.3 step 4 reused): lower the intensity to what the
     * guardrails and the trigger allow, or for T2 move to the nearest free slot that day. Below EASY (or without a free
     * slot) the answer is a rest day.
     */
    fun fallbackChange(w: PlanWorkout, trigger: ProposalTrigger, input: AdjustInput, others: List<PlanWorkout>): ProposalChange {
        val g = input.g
        val cap = Guardrails.cap(w, g).first
        return when (trigger) {
            ProposalTrigger.T2 -> {
                val slot = PlanFixer.nearestSlot(w, others.filter { it.id != w.id && it.date == w.date }, g)
                if (slot != null) ProposalChange(start = slot) else ProposalChange(rest = true)
            }
            ProposalTrigger.T1, ProposalTrigger.T4, ProposalTrigger.CHAT -> lowered(minOf(cap, w.intensity))
            ProposalTrigger.USER -> ProposalChange() // R44.2: a USER proposal is made by the person's move, never lowered by a trigger
            ProposalTrigger.T3 -> lowered(minOf(cap, Intensity.EASY, w.intensity))
        }
    }

    private fun lowered(to: Intensity) = if (to == Intensity.REST) ProposalChange(rest = true) else ProposalChange(intensity = to)

    /**
     * [w] with [change] applied. `rest` is only that: intensity REST, nothing else changes (R25.1). A changed start makes the
     * item MOVED, and so does a changed date (R44.2); a fixed session that moved says so with `G7` in `adjustedBy` (R25.2), as the draft fixer does.
     */
    fun apply(w: PlanWorkout, change: ProposalChange): PlanWorkout {
        if (change.rest) return w.copy(intensity = Intensity.REST)
        val moved = (change.start != null && change.start != w.start) || (change.date != null && change.date != w.date)
        val open = w.status == WorkoutStatus.PLANNED || w.status == WorkoutStatus.MOVED
        return w.copy(
            date = change.date ?: w.date,
            intensity = change.intensity ?: w.intensity,
            kind = change.kind ?: w.kind,
            start = change.start ?: w.start,
            minutes = change.minutes ?: w.minutes,
            status = if (moved && open) WorkoutStatus.MOVED else w.status,
            moved = w.moved || moved,
            adjustedBy = if (moved && w.fixed) (w.adjustedBy + "G7").distinct() else w.adjustedBy,
        )
    }

}
