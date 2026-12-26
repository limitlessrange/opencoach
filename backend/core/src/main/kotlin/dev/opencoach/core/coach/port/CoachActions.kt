package dev.opencoach.core.coach.port

import dev.opencoach.core.coach.ActionStatus
import dev.opencoach.core.coach.CoachAction
import dev.opencoach.core.model.UserId
import java.time.Instant

/** The read other features take: the cards without the right to decide them (ADR 0045 section 7). */
interface CoachActionQueries {
    /** The cards of the given messages, oldest first per message. */
    fun forMessages(userId: UserId, messageIds: Collection<Long>): Map<Long, List<CoachAction>>
}

/**
 * `coach_action` (V26, ADR 0025 section 4). Every call names the user (ADR 0019): another user's id answers like an id
 * nobody has. New cards are written by `ChatTurnStore` in the turn's transaction; the tap runs in one transaction that
 * starts with [lock].
 */
interface CoachActionRepository : CoachActionQueries {
    /** The card, locked for update until the transaction ends; null when it does not exist (or is another user's). Needs a transaction. */
    fun lock(userId: UserId, id: Long): CoachAction?

    /** Sets the status once decided. Needs the transaction of [lock]. */
    fun decide(userId: UserId, id: Long, status: ActionStatus, errorCode: String?, now: Instant)
}
