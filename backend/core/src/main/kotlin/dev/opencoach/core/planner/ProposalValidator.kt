package dev.opencoach.core.planner

import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.ProposalChange

/**
 * ADR 0021 R26: the ONE rule a proposal has to pass, when it is created (model or fallback) and again when it is
 * accepted. The change is applied to the current accepted week (current busy intervals and clock, both in [AdjustInput]),
 * and the full [Guardrails.check] then decides.
 *
 * A proposal is valid only when
 * - the changed item has no violation of any guardrail (ADR 0048 R8: the rules' own fallback may keep the same one, id and message, it already had),
 * - no other part of the week has a violation it did not have before (a multiset of guardrail id and message, week-level
 *   counts by guardrail id, R27),
 * - the intensity is not raised and the date is unchanged (unless `allowDate`, R44.4: the person's own move; then the week also
 *   has no more HARD days than before, R44.10.3),
 * - a MOBILITY session on a day without a real workout stays MOBILITY and at most 20 minutes (R25.3),
 * - the reason does not talk about weights (G4).
 *
 * A pure rest change is valid under the same conditions: REST items are exempt from the placement rules (G5-G9), so
 * [Guardrails.check] does not count them.
 */
object ProposalValidator {

    /**
     * [allowDate]: the date may change (R44.4); only the person's own move (trigger USER) passes true, never the coach or a trigger.
     *
     * [relaxed] (ADR 0048 R8, amends R26.1 and R27 for [PlanSource.FALLBACK] only): the rules' own fallback may lower a session that already
     * breaks another rule. The changed item may then keep THE SAME violation (guardrail id and message) it had before the change; anything
     * else on it refuses, as before. (A non-rest change of an item that has started refuses under both rules.) Only `AdjustService`'s fallback and the
     * accept of a FALLBACK proposal whose trigger is not USER pass true: a model's change, the chat's and the person's move stay strict.
     */
    fun isValid(
        week: List<PlanWorkout>, workoutId: Long, change: ProposalChange, why: String, input: AdjustInput, allowDate: Boolean = false, relaxed: Boolean = false,
    ): Boolean {
        val index = week.indexOfFirst { it.id == workoutId }
        if (index < 0 || Guardrails.mentionsWeights(why)) return false
        val w = week[index]
        // ADR 0048 R8 (R26.2): a session that has started changes only to rest, whichever rule judges it: the G9 text "in the past" is the same
        // before and after a lowering, and a move of the person's own to a later day does not repair a session that has begun.
        // Started = start <= now (R26.2, like AdjustTriggers), while G9's "in the past" is start < now: the start minute itself counts as started.
        if (!change.rest && (w.date < input.g.today || (w.date == input.g.today && w.start <= input.g.nowLocal))) return false
        val changed = AdjustTriggers.apply(w, change)
        if (changed.date != w.date && !allowDate) return false
        if (!change.rest) {
            if (change.intensity != null && change.intensity > w.intensity) return false
            if (w.kind == PlannedKind.MOBILITY && Guardrails.isFreeDay(week, w.date) &&
                (changed.minutes > Guardrails.MOBILITY_FREE_MINUTES || changed.kind != PlannedKind.MOBILITY)
            ) {
                return false
            }
        }
        // Defence in depth next to G7: a changed item overlaps no other item that trains (REST items take no slot).
        if (changed.intensity != Intensity.REST && week.any { it.id != w.id && it.intensity != Intensity.REST && Guardrails.overlaps(it, changed) }) return false
        val after = week.toMutableList().also { it[index] = changed }
        // R44.10.3 (G5 at week level): a move never leaves the week with more HARD days than it had, also when it already had too many.
        if (changed.date != w.date && hardDayCount(after) > hardDayCount(week)) return false
        val afterViolations = Guardrails.check(PlanContent(PlanSource.MODEL, null, "", after, emptyList()), input.g)
        val beforeViolations = Guardrails.check(PlanContent(PlanSource.MODEL, null, "", week, emptyList()), input.g)
        val onItem = afterViolations.filter { it.workout == index }
        if (onItem.isNotEmpty()) {
            if (!relaxed) return false
            // Never kept: G1 (more than today's call allows). On such a day the lowering comes first, so a card that only shifts the time expires once the call dropped.
            if (onItem.any { it.id == "G1" }) return false
            // The SAME violation (id and message), not only the id: a lowered item whose message changes (another intensity, another
            // start) breaks the rule again, in the way the proposal was meant to repair.
            val hadBefore = beforeViolations.filter { it.workout == index }.map { it.id + ":" + it.message }.toSet()
            if (onItem.any { (it.id + ":" + it.message) !in hadBefore }) return false
        }
        // Outside the changed item, against all the old ones: a multiset of (guardrail, message), no item id (a violation may
        // move from the changed item to another one when it is lowered, R27).
        val before = beforeViolations.map(::key).groupingBy { it }.eachCount()
        val now = afterViolations.filter { it.workout != index }.map(::key).groupingBy { it }.eachCount()
        return now.none { (k, n) -> n > (before[k] ?: 0) }
    }

    private fun hardDayCount(week: List<PlanWorkout>): Int = week.filter { it.intensity == Intensity.HARD }.map { it.date }.distinct().size

    /**
     * Week-level counts (G5 "n HARD days", G6) are keyed by guardrail alone: a smaller count is not a new violation. A change
     * never raises an intensity; a move (`allowDate`) may fill a free day, which G6 then reports as a new violation, and may
     * spread HARD items over more days, which [isValid] refuses by counting the HARD days itself (R44.10.3).
     */
    private fun key(v: Violation): String = if (v.workout == null && (v.id == "G5" || v.id == "G6")) v.id else v.id + ":" + v.message
}
