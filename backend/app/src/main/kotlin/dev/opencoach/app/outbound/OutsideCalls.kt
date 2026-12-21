package dev.opencoach.app.outbound

import org.slf4j.LoggerFactory
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * The first line of every door to a system outside (BL-219): an open transaction holds a database connection and its locks,
 * so a slow answer would keep everyone else waiting, and the other side cannot roll back. Ask first and store the answer
 * after it, or write first and call after the commit (`AfterCommitWork`). Right after a commit Spring still counts the
 * transaction as open, and rightly so: the connection goes back only when all its callbacks are done.
 */
object OutsideCalls {
    /** [what] names the system in plain words; never a URL, a host or a key. */
    fun refuseInsideTransaction(what: String) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) return
        // Logged here too: some callers turn every exception into "it did not work just now", and this is a mistake in our code.
        log.error("A call to {} was refused: a database transaction is open", what)
        throw IllegalTransactionStateException("A call to $what inside a database transaction")
    }

    private val log = LoggerFactory.getLogger(OutsideCalls::class.java)
}
