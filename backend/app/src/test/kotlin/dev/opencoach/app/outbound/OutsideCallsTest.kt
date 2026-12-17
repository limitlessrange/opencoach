package dev.opencoach.app.outbound

import dev.opencoach.app.support.transactionsWithoutDatabase
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/** BL-219: no call to a system outside while a database transaction is open. */
class OutsideCallsTest {
    private val tx = transactionsWithoutDatabase()

    private fun call() = OutsideCalls.refuseInsideTransaction("Garmin")

    @Test
    fun `a call without a transaction goes through, also after one has ended`() {
        assertThatCode { call() }.doesNotThrowAnyException()
        tx.executeWithoutResult { }
        assertThatCode { call() }.doesNotThrowAnyException()
    }

    @Test
    fun `a call inside a transaction is refused and the message names the system`() {
        assertThatThrownBy { tx.executeWithoutResult { call() } }
            .isInstanceOf(IllegalTransactionStateException::class.java)
            .hasMessageContaining("Garmin")
    }

    @Test
    fun `a call in the callback right after the commit is refused too, because the connection is still held`() {
        var refused = false
        tx.executeWithoutResult {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() {
                        refused = runCatching { call() }.exceptionOrNull() is IllegalTransactionStateException
                    }
                },
            )
        }
        assertThat(refused).isTrue()
    }
}
