package dev.opencoach.app.web

import dev.opencoach.app.persistence.AdvisoryLock
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.bodycoach.BodyCoachService
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.JdbcTemplate
import java.sql.Connection
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ADR 0048 R15 on a real Postgres, through [BodyCoachService]: a mark or an undo of an exercise that writes the journal takes the
 * person's journal lock as its FIRST statement, before any `exercise_done` row is read or locked. A STRENGTH exercise never touches
 * the journal, so it never waits for that lock.
 */
@Timeout(120)
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, BodyCoachJournalLockTest.TestConfig::class)
class BodyCoachJournalLockTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun movingClock(): Clock = MutableClock(Instant.parse("2026-11-23T10:00:00Z"))
    }

    @Autowired lateinit var service: BodyCoachService
    @Autowired lateinit var postgres: TestDatabase

    private val jdbc: JdbcTemplate get() = postgres.owner
    private val stretch = "Seated_Floor_Hamstring_Stretch"
    private val other = "Hamstring_Stretch"
    private val strength = "Dumbbell_Incline_Row"
    private val part = "hamstring-inner-right"
    private var held: Connection? = null

    private val owner: Long get() = postgres.ownerId()

    @BeforeEach
    fun reset() {
        jdbc.execute("TRUNCATE body_log, journal_entry, journal_moment, exercise_done CASCADE")
    }

    @AfterEach
    fun release() {
        held?.let { it.rollback(); it.close() }
        held = null
    }

    private fun <T> asOwner(block: (UserId) -> T): T = UserScope.run(owner) { block(UserId(owner)) }

    private fun mark(id: String) = asOwner { service.markDone(it, id, part) }
    private fun undo(id: String) = asOwner { service.undoDone(it, id, part) }

    private fun entries() = jdbc.queryForObject("SELECT count(*) FROM journal_entry WHERE item = 'STRETCHING'", Int::class.java)
    private fun marks() = jdbc.queryForObject("SELECT count(*) FROM exercise_done", Int::class.java)

    /** Another session takes the person's journal lock (`AdvisoryLock.JOURNAL`) and keeps it. */
    private fun holdJournalLock() {
        // Its own connection: `postgres.owner` is ONE shared connection, so a transaction opened on it would swallow every other query.
        val connection = DriverManager.getConnection(postgres.url, postgres.user, postgres.secret)
        connection.autoCommit = false
        connection.prepareStatement("SELECT pg_advisory_xact_lock(?)").use {
            it.setLong(1, AdvisoryLock.JOURNAL.key(owner))
            it.execute()
        }
        held = connection
    }

    private fun releaseJournalLock() {
        held?.let { it.rollback(); it.close() }
        held = null
    }

    private fun awaitWaitingForLock() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (System.nanoTime() < deadline) {
            val waiting = jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted", Long::class.java)
            if (waiting != null && waiting > 0) return
            Thread.sleep(POLL_MS)
        }
        error("Nobody waited for the journal lock")
    }

    @Test
    fun `a double mark of one exercise and then an undo leaves no entry and no mark`() {
        mark(stretch)
        mark(stretch)
        assertThat(entries()).isEqualTo(1)

        undo(stretch)

        assertThat(entries()).isZero()
        assertThat(marks()).isZero()
    }

    @Test
    fun `an undo waits for the journal lock before it touches the done row`() {
        mark(stretch)
        holdJournalLock()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val undoing = pool.submit { undo(stretch) }
            awaitWaitingForLock()

            // Had the undo deleted its row first, it would hold that row's lock while it waits: the root of the deadlock with a mark.
            val rowFree = jdbc.queryForList("SELECT 1 FROM exercise_done FOR UPDATE NOWAIT")
            assertThat(rowFree).describedAs("the waiting undo has not locked the done row").hasSize(1)

            releaseJournalLock()
            undoing.get(30, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
        assertThat(entries()).isZero()
        assertThat(marks()).isZero()
    }

    @Test
    fun `a mark waits for the journal lock before it touches the done row`() {
        mark(stretch)
        holdJournalLock()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val marking = pool.submit { mark(stretch) }
            awaitWaitingForLock()

            assertThat(jdbc.queryForList("SELECT 1 FROM exercise_done FOR UPDATE NOWAIT")).hasSize(1)

            releaseJournalLock()
            marking.get(30, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
        assertThat(entries()).isEqualTo(1)
    }

    @Test
    fun `a double mark that waits for the lock reads the committed creator mark afterwards and keeps its flag (ADR 0048 R15)`() {
        holdJournalLock()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val second = pool.submit { mark(stretch) }
            awaitWaitingForLock()

            // The first mark of the same exercise commits its entry and its creating done row while the second one waits.
            val created = "'2026-11-23 10:00:00+00'"
            checkNotNull(held).createStatement().use {
                it.executeUpdate(
                    "INSERT INTO journal_entry (user_id, calendar_date, item, parts, source, created_at, updated_at) " +
                        "VALUES ($owner, '2026-11-23', 'STRETCHING', ARRAY['$part'], 'USER', $created, $created)",
                )
                it.executeUpdate(
                    "INSERT INTO exercise_done (user_id, calendar_date, exercise_id, part, created_journal, created_at) " +
                        "VALUES ($owner, '2026-11-23', '$stretch', '$part', true, $created)",
                )
            }
            checkNotNull(held).commit()
            releaseJournalLock()
            second.get(30, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }

        assertThat(jdbc.queryForObject("SELECT created_journal FROM exercise_done", Boolean::class.java))
            .describedAs("the second mark must not overwrite the creator flag with false").isTrue()

        undo(stretch)

        assertThat(entries()).describedAs("the undo recognises the entry as its own and removes it").isZero()
        assertThat(marks()).isZero()
    }

    @Test
    fun `a strength exercise never waits for the journal lock`() {
        holdJournalLock()
        val pool = Executors.newFixedThreadPool(2)
        try {
            pool.submit { mark(strength) }.get(20, TimeUnit.SECONDS)
            assertThat(marks()).isEqualTo(1)
            pool.submit { undo(strength) }.get(20, TimeUnit.SECONDS)
            assertThat(marks()).isZero()
        } finally {
            pool.shutdownNow()
        }
        assertThat(entries()).isZero()
    }

    @Test
    fun `a mark and an undo at the same moment, and two undos at the same moment, end without an exception`() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            repeat(ROUNDS) {
                mark(stretch)
                mark(other)
                val gate = CyclicBarrier(2)
                val results = listOf(
                    pool.submit { gate.await(); mark(stretch) },
                    pool.submit { gate.await(); undo(stretch) },
                )
                results.forEach { it.get(30, TimeUnit.SECONDS) }

                mark(stretch)
                val again = CyclicBarrier(2)
                listOf(
                    pool.submit { again.await(); undo(stretch) },
                    pool.submit { again.await(); undo(other) }, // two different exercises of the same part, as in the reported deadlock
                ).forEach { it.get(30, TimeUnit.SECONDS) }

                assertThat(entries()).describedAs("round $it: every mark is undone, no entry is left").isZero()
                assertThat(marks()).isZero()
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private companion object {
        const val POLL_MS = 20L
        const val ROUNDS = 15
    }
}
