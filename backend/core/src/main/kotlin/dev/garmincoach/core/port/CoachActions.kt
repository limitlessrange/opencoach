package dev.garmincoach.core.port

import dev.garmincoach.core.coach.ActionStatus
import dev.garmincoach.core.coach.CoachAction
import dev.garmincoach.core.model.UserId
import java.time.Instant

fun interface NestedTransaction {
    /**
     * Runs [block] in a savepoint of the surrounding transaction: when it throws, everything it wrote is rolled back to the
     * savepoint and the exception goes on; the outer transaction stays usable (ADR 0025 A6: a FOOD_LOG tap writes all or none).
     */
    fun run(block: () -> Unit)
}

/**
 * `coach_action` (V26, ADR 0025 section 4). Every call names the user (ADR 0019): another user's id answers like an id
 * nobody has. New cards are written by [ChatTurnStore] in the turn's transaction; the tap runs in one transaction that
 * starts with [lock].
 */
interface CoachActionRepository {
    /** The cards of the given messages, oldest first per message. */
    fun forMessages(userId: UserId, messageIds: Collection<Long>): Map<Long, List<CoachAction>>

    /** The card, locked for update until the transaction ends; null when it does not exist (or is another user's). Needs a transaction. */
    fun lock(userId: UserId, id: Long): CoachAction?

    /** Sets the status once decided. Needs the transaction of [lock]. */
    fun decide(userId: UserId, id: Long, status: ActionStatus, errorCode: String?, now: Instant)
}
