package dev.opencoach.core.planner

import dev.opencoach.core.onboarding.PlanningHelpState
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.WeekPlan
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.WeekMessageKind
import dev.opencoach.core.planner.port.WeekMessageRow
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class WeekMessageState { OPEN, TAKEN, SKIPPED }

/** Everything [WeekMessage.served] judges by. The two functions are only asked for the kinds that need them. */
class MessageFacts(
    val weekStart: LocalDate,
    val today: LocalDate,
    val zone: ZoneId,
    val help: PlanningHelpState,
    val row: WeekMessageRow?,
    /** The week's plans that are GENERATING, DRAFT, FAILED or ACCEPTED: the same ones the answer shows. */
    val ofWeek: List<WeekPlan>,
    /** How many earlier weeks had a row of this kind since the last answer (H19). */
    val earlier: (WeekMessageKind) -> Int,
    /** The sessions the week shows. */
    val items: () -> List<PlanWorkout>,
)

/**
 * The Sunday message as `GET /api/week` serves it (ADR 0051 H16, H19, H21 and section 6.3). [counts] and [served] are the ONE place of their rule: the
 * week, the evening note, the job and the calls on a proposal all ask here.
 */
data class WeekMessage(val kind: WeekMessageKind, val state: WeekMessageState, val planId: Long?, val fixedCount: Int?, val madeAt: Instant) {

    companion object {
        /** H19: `EMPTY` and `FIXED` are served in the first two such weeks only. */
        const val TIMES_SERVED = 2

        /** H16: the row of a run that is still busy, failed or was withdrawn does not count: its plan never became a draft, so it has no `source`. */
        fun counts(row: WeekMessageRow): Boolean = row.kind != WeekMessageKind.PROPOSAL || row.plan?.source != null

        /** The week a message can be about on [today]: the next one on a Sunday, this one on a Monday, none on any other day. */
        fun weekOf(today: LocalDate): LocalDate? = when (today.dayOfWeek) {
            DayOfWeek.SUNDAY -> today.plusDays(1)
            DayOfWeek.MONDAY -> today
            else -> null
        }

        /** The table of section 6.3; every combination that is not in it is null. */
        fun served(facts: MessageFacts): WeekMessage? {
            if (facts.weekStart != weekOf(facts.today) || !facts.help.on) return null
            return facts.row?.takeIf(::counts)?.let { ofRow(it, facts) } ?: pause(facts)
        }

        private fun ofRow(row: WeekMessageRow, facts: MessageFacts): WeekMessage? {
            val planned = facts.ofWeek.any { it.status == PlanStatus.GENERATING || it.status == PlanStatus.DRAFT || it.status == PlanStatus.ACCEPTED }
            return when (row.kind) {
                WeekMessageKind.PROPOSAL -> row.plan?.id?.let { id -> state(row, facts, planned)?.let { WeekMessage(row.kind, it, id, null, row.madeAt) } }
                WeekMessageKind.EMPTY, WeekMessageKind.FIXED -> {
                    if (planned || facts.earlier(row.kind) >= TIMES_SERVED) return null
                    val fixed = facts.items().filter { it.fixed }
                    val count = fixed.count { it.status != WorkoutStatus.SKIPPED }
                    when {
                        row.kind == WeekMessageKind.EMPTY && fixed.isEmpty() -> WeekMessage(row.kind, WeekMessageState.OPEN, null, null, row.madeAt)
                        row.kind == WeekMessageKind.FIXED && count > 0 -> WeekMessage(row.kind, WeekMessageState.OPEN, null, count, row.madeAt)
                        else -> null
                    }
                }
                WeekMessageKind.PAUSE -> null // never a row
            }
        }

        /** OPEN and TAKEN are read from the plans the same answer shows (I5), not from the row's own copy, which was read a moment later. */
        private fun state(row: WeekMessageRow, facts: MessageFacts, planned: Boolean): WeekMessageState? {
            val plan = row.plan ?: return null
            val shown = facts.ofWeek.firstOrNull { it.id == plan.id }
            return when {
                shown?.status == PlanStatus.DRAFT -> WeekMessageState.OPEN
                shown?.status == PlanStatus.ACCEPTED -> WeekMessageState.TAKEN.takeIf { shown.acceptedAt?.isOn(facts) == true }
                shown == null && plan.status == PlanStatus.DISCARDED && !planned && plan.updatedAt.isOn(facts) -> WeekMessageState.SKIPPED
                else -> null
            }
        }

        private fun pause(facts: MessageFacts): WeekMessage? =
            facts.help.pausedAt?.takeIf { it.isOn(facts) }?.let { WeekMessage(WeekMessageKind.PAUSE, WeekMessageState.OPEN, null, null, it) }

        private fun Instant.isOn(facts: MessageFacts): Boolean = atZone(facts.zone).toLocalDate() == facts.today
    }
}

/** ADR 0051 H20 and invariant I6: when the job stops sending. Derived from the rows when it runs, never counted up. */
object PlanningPause {
    const val WEEKS = 3

    /** The proposal was left alone: nobody looked, took, skipped or discarded it, and it came after the last answer to "Hulp bij plannen". */
    fun ignored(row: WeekMessageRow, answeredAt: Instant): Boolean =
        row.kind == WeekMessageKind.PROPOSAL && WeekMessage.counts(row) && row.tappedAt == null && row.plan?.status == PlanStatus.DRAFT && row.madeAt > answeredAt

    /** True when each of the [WEEKS] weeks before [weekStart] has an ignored proposal in [rows]; a week without one breaks the row. */
    fun due(rows: List<WeekMessageRow>, weekStart: LocalDate, answeredAt: Instant): Boolean =
        (1..WEEKS).all { back -> rows.any { it.weekStart == weekStart.minusWeeks(back.toLong()) && ignored(it, answeredAt) } }
}
