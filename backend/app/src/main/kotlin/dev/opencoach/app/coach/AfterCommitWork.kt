package dev.opencoach.app.coach

import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.BackgroundWork
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * A [BackgroundWork] that queues [delegate]'s work only once the running transaction has committed (at once when there is none).
 * A coach card that starts slow work (ADR 0025 A11, the week draft) creates its rows in the tap's transaction; the executor must not
 * look for them before they exist, and must not run at all when the transaction rolls back. The same for what [CoachTriggers] starts.
 */
class AfterCommitWork(private val delegate: BackgroundWork) : BackgroundWork {
    /**
     * Without a transaction: [delegate]'s answer. Inside one: true means "registered for after the commit" (the delegate's own answer is
     * not known yet and a rollback drops the work).
     */
    override fun later(userId: UserId, what: String, work: () -> Unit): Boolean {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return delegate.later(userId, what, work)
        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                override fun afterCommit() {
                    delegate.later(userId, what, work)
                }
            },
        )
        return true
    }
}
