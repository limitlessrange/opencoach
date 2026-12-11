package dev.garmincoach.app.coach

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.BackgroundWork
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus
import org.springframework.transaction.support.TransactionTemplate

/** ADR 0025 A11: the draft's generation is queued only after the tap's transaction committed, never on a rollback. */
class AfterCommitWorkTest {
    /** A transaction manager with no resource: only the synchronisation callbacks of Spring run. */
    private class NoResourceManager : AbstractPlatformTransactionManager() {
        override fun doGetTransaction(): Any = Any()

        override fun doBegin(transaction: Any, definition: TransactionDefinition) = Unit

        override fun doCommit(status: DefaultTransactionStatus) = Unit

        override fun doRollback(status: DefaultTransactionStatus) = Unit
    }

    private class Recording(private val answer: Boolean = true) : BackgroundWork {
        val queued = mutableListOf<String>()

        override fun later(userId: UserId, what: String, work: () -> Unit): Boolean {
            queued += what
            work()
            return answer
        }
    }

    private val user = UserId(1)
    private val tx = TransactionTemplate(NoResourceManager())

    @Test
    fun `inside a transaction the work is queued once, after the commit and not before`() {
        val delegate = Recording()
        val work = AfterCommitWork(delegate)
        var ran = 0

        val answer = tx.execute {
            val registered = work.later(user, "week draft") { ran++ }
            assertThat(delegate.queued).describedAs("not queued before the commit").isEmpty()
            registered
        }

        assertThat(answer).describedAs("true means registered for after the commit").isTrue()
        assertThat(delegate.queued).containsExactly("week draft")
        assertThat(ran).isEqualTo(1)
    }

    @Test
    fun `a rolled back transaction never queues the work`() {
        val delegate = Recording()
        val work = AfterCommitWork(delegate)

        assertThatThrownBy { tx.execute { work.later(user, "week draft") { }; throw IllegalStateException("boom") } }.isInstanceOf(IllegalStateException::class.java)
        tx.execute { status: TransactionStatus -> work.later(user, "week draft") { }; status.setRollbackOnly() }

        assertThat(delegate.queued).isEmpty()
    }

    @Test
    fun `without a transaction the work is queued at once and the delegate's answer is returned`() {
        val delegate = Recording(answer = false)

        val answer = AfterCommitWork(delegate).later(user, "week draft") { }

        assertThat(delegate.queued).containsExactly("week draft")
        assertThat(answer).isFalse()
    }
}
