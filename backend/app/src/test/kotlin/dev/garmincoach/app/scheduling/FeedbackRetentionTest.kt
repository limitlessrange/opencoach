package dev.garmincoach.app.scheduling

import dev.garmincoach.app.config.UserScopeConfiguration
import dev.garmincoach.app.persistence.JdbcFeedbackRepository
import dev.garmincoach.app.persistence.JdbcSyncUsers
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.core.feedback.FeedbackService
import dev.garmincoach.core.feedback.FeedbackSettings
import dev.garmincoach.core.port.TransactionRunner
import dev.garmincoach.core.port.IssueResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** ADR 0032 section 7: the daily retention job, on a real Postgres with row-level security. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcFeedbackRepository::class, JdbcSyncUsers::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FeedbackRetentionTest @Autowired constructor(
    private val repository: JdbcFeedbackRepository,
    private val users: JdbcSyncUsers,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-12-04T03:40:00Z")
    private val direct = object : TransactionRunner {
        override fun <T> run(block: () -> T): T = block()
    }
    private val service = FeedbackService(
        repository, { _, _, _ -> IssueResult.Failed(null) }, direct, Clock.fixed(now, ZoneOffset.UTC), FeedbackSettings(available = true, publicUrl = null),
    )

    @BeforeEach
    @AfterEach
    fun clean() {
        postgres.owner.update("DELETE FROM feedback")
        postgres.owner.update("DELETE FROM app_user WHERE username LIKE 'retention-%'")
    }

    private fun user(name: String, disabled: Boolean = false): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at, disabled_at) VALUES (?, 'h', 'USER', now(), ${if (disabled) "now()" else "NULL"}) RETURNING id",
            Long::class.java, name,
        ),
    )

    private fun row(user: Long, age: Duration): UUID = UUID.randomUUID().also {
        postgres.owner.update(
            "INSERT INTO feedback (user_id, id, created_at, screenshot) VALUES (?, ?, ?, ?)",
            user, it, java.sql.Timestamp.from(now.minus(age)), byteArrayOf(1),
        )
    }

    private fun ids(user: Long): Set<UUID> = postgres.owner.queryForList("SELECT id FROM feedback WHERE user_id = ?", UUID::class.java, user).filterNotNull().toSet()

    @Test
    fun `rows older than 30 days are deleted for every user, disabled ones too, younger rows stay`() {
        val active = user("retention-active")
        val disabled = user("retention-disabled", disabled = true)
        val oldActive = row(active, Duration.ofDays(31))
        val youngActive = row(active, Duration.ofDays(29))
        val oldDisabled = row(disabled, Duration.ofDays(45))
        val youngDisabled = row(disabled, Duration.ofDays(1))
        val edge = row(active, Duration.ofDays(30)) // exactly 30 days: not older

        val deleted = FeedbackRetention(service, users).purge()

        assertThat(deleted).isEqualTo(2)
        assertThat(ids(active)).containsExactlyInAnyOrder(youngActive, edge).doesNotContain(oldActive)
        assertThat(ids(disabled)).containsExactly(youngDisabled).doesNotContain(oldDisabled)
    }

    @Test
    fun `a second run changes nothing`() {
        val u = user("retention-twice")
        row(u, Duration.ofDays(40))
        val kept = row(u, Duration.ofDays(2))

        assertThat(FeedbackRetention(service, users).purge()).isEqualTo(1)
        assertThat(FeedbackRetention(service, users).purge()).isZero()
        assertThat(ids(u)).containsExactly(kept)
    }
}
