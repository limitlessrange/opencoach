package dev.opencoach.app.persistence

import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.testUser
import dev.opencoach.core.model.UserId
import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.support.FixedClockConfig
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.dailySummary
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.LocalDate

/**
 * ADR 0019 U2/U3 on the app's DataSource: every connection runs as `garmincoach_app` with the current [UserScope].
 * Without a scope nothing is visible and nothing can be written; a scope sees its own user only; scopes nest; a
 * connection that a transaction already holds follows the scope. Not a `@PersistenceTest`: that would run every test as
 * the owner. Rows are seeded and cleaned up over the owner connection, which row-level security does not apply to.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, FixedClockConfig::class, JdbcWellnessRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class UserScopeTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val wellness: JdbcWellnessRepository,
    private val postgres: TestDatabase,
) {
    private val day = LocalDate.parse("2026-03-10")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) " +
                "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java,
            name,
        ),
    )

    @BeforeEach
    fun seed() {
        a = user("scope-a")
        b = user("scope-b")
        for ((user, steps) in listOf(a to 1000, b to 2000)) {
            postgres.owner.update(
                "INSERT INTO daily_summary (user_id, calendar_date, steps, raw, synced_at) VALUES (?, ?, ?, '{}', now())",
                user, day, steps,
            )
        }
    }

    /** DELETE, not TRUNCATE: in the transactional test this runs before the rollback, and TRUNCATE would wait for it. */
    @AfterEach
    fun clean() {
        postgres.owner.update("DELETE FROM daily_summary")
    }

    /** What the app's DataSource sees. */
    private fun steps(): List<Int> = jdbc.queryForList("SELECT steps FROM daily_summary ORDER BY steps", Int::class.java).filterNotNull()

    /** What is really there. */
    private fun ownerView(): List<String> =
        postgres.owner.queryForList("SELECT user_id || ':' || steps FROM daily_summary ORDER BY user_id, steps", String::class.java).filterNotNull()

    private fun insertFor(user: Long, steps: Int, date: LocalDate = day.plusDays(1)) = jdbc.update(
        "INSERT INTO daily_summary (user_id, calendar_date, steps, raw, synced_at) VALUES (?, ?, ?, '{}', now())",
        user, date, steps,
    )

    @Test
    fun `without a scope no row is visible and every write fails or changes nothing`() {
        assertThat(UserScope.currentUserId()).isNull()

        assertThat(steps()).isEmpty()
        assertThatThrownBy { wellness.upsertDailySummaries(UserId(a), listOf(dailySummary(day.plusDays(1)))) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insertFor(a, 1) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
        assertThat(jdbc.update("UPDATE daily_summary SET steps = 0")).isZero()
        assertThat(jdbc.update("DELETE FROM daily_summary")).isZero()

        // Positive pair: the rows are there, and a scope sees its own one.
        assertThat(ownerView()).containsExactly("$a:1000", "$b:2000")
        assertThat(UserScope.run(a) { steps() }).containsExactly(1000)
    }

    @Test
    fun `a scope reads and writes its own user's rows only, and cannot write for another user`() {
        UserScope.run(b) {
            assertThat(steps()).containsExactly(2000)
            wellness.upsertDailySummaries(testUser(), listOf(dailySummary(day.plusDays(1), steps = 2500)))
            assertThat(steps()).containsExactly(2000, 2500)
            assertThatThrownBy { insertFor(a, 1, day.plusDays(2)) }.isInstanceOf(DataAccessException::class.java)
                .hasStackTraceContaining("row-level security")
            // The same natural key as user a: a different row, because the key starts with user_id.
            wellness.upsertDailySummaries(testUser(), listOf(dailySummary(day, steps = 2100)))
            assertThat(jdbc.update("UPDATE daily_summary SET synced_at = now()")).isEqualTo(2)
        }

        assertThat(ownerView()).containsExactly("$a:1000", "$b:2100", "$b:2500")
    }

    @Test
    fun `a nested scope restores the outer user, and leaving the last scope leaves none`() {
        UserScope.run(a) {
            assertThat(steps()).containsExactly(1000)
            UserScope.run(b) {
                assertThat(UserScope.currentUserId()).isEqualTo(b)
                assertThat(steps()).containsExactly(2000)
            }
            assertThat(UserScope.currentUserId()).isEqualTo(a)
            assertThat(steps()).containsExactly(1000)
        }

        assertThat(UserScope.currentUserId()).isNull()
        assertThat(steps()).isEmpty()
    }

    @Test
    fun `a nested scope that fails still restores the outer user`() {
        UserScope.run(a) {
            assertThatThrownBy { UserScope.run(b) { error("boom") } }.hasMessage("boom")
            assertThat(UserScope.currentUserId()).isEqualTo(a)
            assertThat(steps()).containsExactly(1000)
        }
    }

    @Test
    @Transactional
    fun `a scope entered inside a transaction applies to the connection the transaction holds, and is undone at exit`() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue()
        assertThat(steps()).isEmpty()

        UserScope.run(a) {
            assertThat(steps()).containsExactly(1000)
            wellness.upsertDailySummaries(testUser(), listOf(dailySummary(day.plusDays(1), steps = 1500)))
            assertThat(steps()).containsExactly(1000, 1500)
            UserScope.run(b) { assertThat(steps()).containsExactly(2000) }
            assertThat(steps()).containsExactly(1000, 1500)
        }

        assertThat(steps()).isEmpty()
        // Positive pair: the rows are still there, in this transaction, for the right user.
        assertThat(UserScope.run(a) { steps() }).containsExactly(1000, 1500)
    }

    @Test
    fun `the app's connections run as garmincoach_app, Flyway ran as the owner`() {
        assertThat(jdbc.queryForObject("SELECT current_user", String::class.java)).isEqualTo("garmincoach_app")
        assertThat(jdbc.queryForObject("SELECT session_user", String::class.java)).isEqualTo(postgres.user)
        assertThat(UserScope.run(a) { jdbc.queryForObject("SELECT current_user", String::class.java) }).isEqualTo("garmincoach_app")
        assertThat(
            postgres.owner.queryForList("SELECT DISTINCT installed_by FROM flyway_schema_history", String::class.java),
        ).containsExactly(postgres.user)
    }
}
