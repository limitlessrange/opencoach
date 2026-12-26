package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.feedback.FeedbackScreenshot
import dev.opencoach.core.model.UserId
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
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

/**
 * V45 (ADR 0032 section 7) on a real Postgres: `feedback` under the ADR 0019 rules (row-level security, user cascade, no default on `user_id`) and the
 * round trips of [JdbcFeedbackRepository]: the screenshot bytes, the count since a moment, the per-user delete.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcFeedbackRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FeedbackMigrationTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val feedback: JdbcFeedbackRepository,
    private val postgres: TestDatabase,
) {
    private val t0 = Instant.parse("2026-12-04T09:00:00Z")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) " +
                "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java, name,
        ),
    )

    @BeforeEach
    fun setUp() {
        clean()
        a = user("feedback-a")
        b = user("feedback-b")
    }

    @AfterEach
    fun clean() {
        postgres.owner.update("DELETE FROM feedback")
    }

    private fun ownerCount(user: Long): Long = checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM feedback WHERE user_id = ?", Long::class.java, user))

    @Test
    fun `the table has no text column, only the row, the issue number and the screenshot`() {
        val columns = postgres.owner.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_name = 'feedback' ORDER BY ordinal_position", String::class.java,
        )

        assertThat(columns).containsExactly("user_id", "id", "created_at", "issue_number", "screenshot")
    }

    @Test
    fun `a row id is unique per user, and the database refuses an insert without a user`() {
        val id = UUID.randomUUID()
        postgres.owner.update("INSERT INTO feedback (user_id, id, created_at) VALUES (?, ?, now())", a, id)
        assertThatThrownBy { postgres.owner.update("INSERT INTO feedback (user_id, id, created_at) VALUES (?, ?, now())", a, id) }
            .isInstanceOf(DuplicateKeyException::class.java)
        postgres.owner.update("INSERT INTO feedback (user_id, id, created_at) VALUES (?, ?, now())", b, id)
        assertThatThrownBy { postgres.owner.update("INSERT INTO feedback (id, created_at) VALUES (?, now())", UUID.randomUUID()) }
            .describedAs("no default on user_id").isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `a deleted user's feedback is gone`() {
        postgres.owner.update("INSERT INTO feedback (user_id, id, created_at) VALUES (?, ?, now())", a, UUID.randomUUID())
        postgres.owner.update("INSERT INTO feedback (user_id, id, created_at) VALUES (?, ?, now())", b, UUID.randomUUID())

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", a)

        assertThat(ownerCount(a)).isZero()
        assertThat(ownerCount(b)).isEqualTo(1L)
    }

    @Test
    fun `rows round-trip, the count starts at the given moment, the issue number is set and a delete removes only that row`() {
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        val jpeg = FeedbackScreenshot(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3))
        UserScope.run(a) {
            feedback.insert(UserId(a), first, t0, null)
            feedback.insert(UserId(a), second, t0.plusSeconds(3600), jpeg)

            assertThat(feedback.lockAndCountSince(UserId(a), t0)).describedAs("the moment itself counts").isEqualTo(2)
            assertThat(feedback.lockAndCountSince(UserId(a), t0.plusSeconds(1))).isEqualTo(1)
            assertThat(feedback.lockAndCountSince(UserId(a), t0.plusSeconds(3601))).isZero()
            assertThat(feedback.screenshot(UserId(a), second)?.jpeg).containsExactly(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)
            assertThat(feedback.screenshot(UserId(a), first)).describedAs("a row without a screenshot").isNull()
            assertThat(feedback.screenshot(UserId(a), UUID.randomUUID())).isNull()

            feedback.setIssueNumber(UserId(a), first, 17)
            feedback.delete(UserId(a), second)
            feedback.delete(UserId(a), second)
        }
        assertThat(postgres.owner.queryForObject("SELECT issue_number FROM feedback WHERE user_id = ? AND id = ?", Int::class.java, a, first)).isEqualTo(17)
        assertThat(ownerCount(a)).isEqualTo(1L)
    }

    @Test
    fun `without a scope no row is visible and no write gets through, with a scope only the own rows are`() {
        val aRow = UUID.randomUUID()
        val bRow = UUID.randomUUID()
        postgres.owner.update("INSERT INTO feedback (user_id, id, created_at, screenshot) VALUES (?, ?, now(), ?)", a, aRow, byteArrayOf(1))
        postgres.owner.update("INSERT INTO feedback (user_id, id, created_at, screenshot) VALUES (?, ?, now(), ?)", b, bRow, byteArrayOf(2))

        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback", Long::class.java)).describedAs("without a scope").isZero()
        assertThatThrownBy { feedback.insert(UserId(a), UUID.randomUUID(), t0, null) }.isInstanceOf(DataAccessException::class.java)

        UserScope.run(b) {
            assertThat(feedback.screenshot(UserId(b), bRow)?.jpeg).containsExactly(2)
            assertThat(feedback.screenshot(UserId(a), aRow)).describedAs("another user's id in a scope still sees nothing of theirs").isNull()
            assertThat(feedback.lockAndCountSince(UserId(a), t0)).isZero()
            feedback.delete(UserId(a), aRow)
            assertThat(feedback.deleteOlderThan(UserId(a), Instant.parse("2100-01-01T00:00:00Z"))).isZero()
            assertThatThrownBy { feedback.insert(UserId(a), UUID.randomUUID(), t0, null) }.hasStackTraceContaining("row-level security")
        }
        assertThat(ownerCount(a)).describedAs("B's scope cannot delete A's row").isEqualTo(1L)
    }

    @Test
    fun `deleteOlderThan deletes the rows before the cutoff of that user only`() {
        UserScope.run(a) {
            feedback.insert(UserId(a), UUID.randomUUID(), t0, null)
            feedback.insert(UserId(a), UUID.randomUUID(), t0.plusSeconds(10), null)
            feedback.insert(UserId(a), UUID.randomUUID(), t0.plusSeconds(20), null)
            assertThat(feedback.deleteOlderThan(UserId(a), t0.plusSeconds(10))).describedAs("the cutoff itself stays").isEqualTo(1)
        }
        assertThat(ownerCount(a)).isEqualTo(2L)
    }
}
