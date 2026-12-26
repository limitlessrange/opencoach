package dev.opencoach.app.coach

import dev.opencoach.app.support.transactionsWithoutDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.BackgroundWork
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.transaction.TransactionStatus

/** ADR 0025 A11: the draft's generation is queued only after the tap's transaction committed, never on a rollback. */
class AfterCommitWorkTest {
    private class Recording(private val answer: Boolean = true) : BackgroundWork {
        val queued = mutableListOf<String>()

        override fun later(userId: UserId, what: String, work: () -> Unit): Boolean {
            queued += what
            work()
            return answer
        }
    }

    private val user = UserId(1)
    private val tx = transactionsWithoutDatabase()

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
