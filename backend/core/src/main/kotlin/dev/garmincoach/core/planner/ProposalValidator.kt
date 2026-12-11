package dev.garmincoach.core.planner

/**
 * ADR 0021 R26: the ONE rule a proposal has to pass, when it is created (model or fallback) and again when it is
 * accepted. The change is applied to the current accepted week (current busy intervals and clock, both in [AdjustInput]),
 * and the full [Guardrails.check] then decides.
 *
 * A proposal is valid only when
 * - the changed item has no violation of any guardrail,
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

    /** [allowDate]: the date may change (R44.4); only the person's own move (trigger USER) passes true, never the coach or a trigger. */
    fun isValid(
        week: List<PlanWorkout>, workoutId: Long, change: ProposalChange, why: String, input: AdjustInput, allowDate: Boolean = false,
    ): Boolean {
        val index = week.indexOfFirst { it.id == workoutId }
        if (index < 0 || Guardrails.mentionsWeights(why)) return false
        val w = week[index]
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
        if (afterViolations.any { it.workout == index }) return false
        val beforeViolations = Guardrails.check(PlanContent(PlanSource.MODEL, null, "", week, emptyList()), input.g)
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
