package dev.opencoach.app.persistence

import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.testUser
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.StretchingJournal
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ADR 0048 R15 on a real Postgres, with two real transactions on two connections: two first STRETCHING marks of one day at the same
 * moment. The first one inserts the entry and holds its transaction open; the second one starts meanwhile.
 */
@PersistenceTest
@Transactional(propagation = Propagation.NOT_SUPPORTED) // two threads, two connections: each transaction commits for real
class StretchingJournalRaceTest @Autowired constructor(
    private val repo: JdbcJournalRepository,
    private val transactions: PlatformTransactionManager,
    private val database: TestDatabase,
    private val jdbc: JdbcTemplate,
) {
    private val day = LocalDate.of(2026, 3, 15)
    private val now = Instant.parse("2026-03-15T10:00:00Z")

    @AfterEach
    fun clean() {
        jdbc.update("DELETE FROM journal_entry") // the extension's owner scope applies; nothing else sees these rows
    }

    @Test
    fun `two first marks at the same moment keep both parts and exactly one of them created the entry`() {
        val journal = StretchingJournal(repo)
        val owner = testUser().value
        val firstInserted = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        fun mark(part: BodyPart, afterAdd: () -> Unit): Boolean? = UserScope.run(owner) {
            TransactionTemplate(transactions).execute {
                journal.add(UserId(owner), day, part, now).also { afterAdd() }
            }
        }
        try {
            val first = pool.submit<Boolean?> {
                mark(BodyPart.NECK_FRONT) {
                    firstInserted.countDown()
                    check(secondStarted.await(20, TimeUnit.SECONDS))
                    awaitSecondSessionWaiting() // the first transaction stays open until the second one waits for its lock
                }
            }
            val second = pool.submit<Boolean?> {
                check(firstInserted.await(20, TimeUnit.SECONDS))
                UserScope.run(owner) {
                    TransactionTemplate(transactions).execute {
                        secondStarted.countDown()
                        journal.add(UserId(owner), day, BodyPart.NECK_BACK, now)
                    }
                }
            }
            val created = listOf(first.get(60, TimeUnit.SECONDS), second.get(60, TimeUnit.SECONDS))

            assertThat(created).describedAs("exactly one of the two created the entry").containsExactlyInAnyOrder(true, false)
        } finally {
            pool.shutdownNow()
        }

        val entry = checkNotNull(repo.find(UserId(owner), day, JournalItem.STRETCHING))
        assertThat(entry.parts).describedAs("both parts are kept").containsExactly(BodyPart.NECK_FRONT, BodyPart.NECK_BACK)
        assertThat(database.owner.queryForObject("SELECT count(*) FROM journal_entry", Long::class.java)).isEqualTo(1)
    }

    /** Waits until a second session waits for an advisory lock (`pg_locks`, not granted), at most 20 s. */
    private fun awaitSecondSessionWaiting() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (System.nanoTime() < deadline) {
            val waiting = database.owner.queryForObject(
                "SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted",
                Long::class.java,
            )
            if (waiting != null && waiting > 0) return
            Thread.sleep(POLL_MS)
        }
        error("The second session never waited for the advisory lock")
    }

    private companion object {
        const val POLL_MS = 20L
    }
}
