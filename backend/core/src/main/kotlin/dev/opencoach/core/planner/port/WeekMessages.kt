package dev.opencoach.core.planner.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import java.time.Instant
import java.time.LocalDate

/** What the Sunday message is about (ADR 0051 section 6.3). [PAUSE] is never a stored row: it is read from `planning_paused_at`. */
enum class WeekMessageKind { PROPOSAL, EMPTY, FIXED, PAUSE }

/** The plan a `PROPOSAL` row points at, as it is now. [source] stays null until a plan becomes a draft. [updatedAt] is the moment of a discard. */
data class MessagePlan(val id: Long, val status: PlanStatus, val source: PlanSource?, val updatedAt: Instant)

/** One `week_message` row (V71) with the plan it points at; [plan] is null for `EMPTY` and `FIXED`. Whether it counts: `WeekMessage.counts`. */
data class WeekMessageRow(
    val weekStart: LocalDate,
    val kind: WeekMessageKind,
    val plan: MessagePlan?,
    val madeAt: Instant,
    /** The person looked at the proposal, or took back an answer to it: it is not "ignored" (ADR 0051 H20). */
    val tappedAt: Instant? = null,
)

/** `week_message` of V71 (ADR 0051 section 7). Only the Sunday job makes rows. SQL only in the adapter; every call names the user. */
interface WeekMessageRepository {
    fun find(userId: UserId, weekStart: LocalDate): WeekMessageRow?

    /** The row that points at [planId], whether it counts or not. */
    fun ofPlan(userId: UserId, planId: Long): WeekMessageRow?

    /** The rows of the weeks from [from] up to and including [to], oldest first. */
    fun inRange(userId: UserId, from: LocalDate, to: LocalDate): List<WeekMessageRow>

    /** How many rows of [kind] there are for weeks before [weekStart] that were made after [madeAfter]. */
    fun count(userId: UserId, kind: WeekMessageKind, weekStart: LocalDate, madeAfter: Instant): Int

    /** Writes the week's row, over one that does not count (a plan that never became a draft). False, and nothing changes, when the stored row counts. */
    fun save(userId: UserId, weekStart: LocalDate, kind: WeekMessageKind, planId: Long?, madeAt: Instant): Boolean

    /** The proposal became a draft: its row is from [madeAt] now. */
    fun made(userId: UserId, planId: Long, madeAt: Instant)

    /** Stamps `tapped_at` the first time only. */
    fun tapped(userId: UserId, planId: Long, at: Instant)
}
