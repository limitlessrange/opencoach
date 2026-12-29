package dev.opencoach.app.persistence

import dev.opencoach.app.coach.cost.ModelUsageSum
import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelUsage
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
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * V59 (ADR 0043 section 3) on a real Postgres: the CHECKs of `coach_model_usage` and of the price columns of `coach_connection`, row-level
 * security, the cascade, and [JdbcModelUsageRepository]: a row per answered call in its own transaction (a rolled-back caller keeps it, a failed
 * write leaves the caller's transaction usable) and 90-day retention of the user's own rows only.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcModelUsageRepository::class, JdbcCoachConnectionRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class CoachUsageMigrationTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val usage: JdbcModelUsageRepository,
    private val manager: PlatformTransactionManager,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-12-13T10:00:00Z")
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val today = LocalDate.parse("2026-12-13")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java, name,
        ),
    )

    @BeforeEach
    fun setUp() {
        clean()
        a = user("usage-a")
        b = user("usage-b")
    }

    @AfterEach
    fun clean() {
        postgres.owner.update("DELETE FROM coach_model_usage")
        postgres.owner.update("DELETE FROM coach_connection")
    }

    private fun insert(purpose: String = "CHAT", model: String = "m", input: Long? = 1, output: Long? = 1, cached: Long? = null, user: Long = a) =
        postgres.owner.update(
            "INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model, input_tokens, output_tokens, cached_tokens) VALUES (?, ?, ?, ?, ?, ?, ?)",
            user, java.sql.Timestamp.from(now), purpose, model, input, output, cached,
        )

    private fun count(user: Long): Long = checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM coach_model_usage WHERE user_id = ?", Long::class.java, user))

    @Test
    fun `the CHECKs reject an unknown purpose, a negative count and a model name of 0 or more than 200 characters`() {
        insert() // the baseline row is fine
        insert(purpose = "DRAFT_WEEK", input = null, output = null, cached = 0)
        assertThatThrownBy { insert(purpose = "WEATHER") }.isInstanceOf(DataAccessException::class.java).hasMessageContaining("coach_model_usage_purpose_check")
        assertThatThrownBy { insert(input = -1) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert(output = -1) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert(cached = -1) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert(model = "") }.isInstanceOf(DataAccessException::class.java).hasMessageContaining("coach_model_usage_model_length")
        assertThatThrownBy { insert(model = "m".repeat(201)) }.isInstanceOf(DataAccessException::class.java).hasMessageContaining("coach_model_usage_model_length")
        insert(model = "m".repeat(200))
    }

    private fun connection(user: Long, input: BigDecimal?, output: BigDecimal?) = postgres.owner.update(
        """
        INSERT INTO coach_connection (user_id, provider, base_url, model, structured_output, updated_at, input_usd_per_million, output_usd_per_million)
        VALUES (?, 'openai-compatible', 'https://model.example/v1/', 'm', true, now(), ?, ?)
        """.trimIndent(),
        user, input, output,
    )

    @Test
    fun `a connection price is both or neither, from 0 to 1000`() {
        connection(a, null, null)
        connection(b, BigDecimal("0.3"), BigDecimal("2.5"))
        postgres.owner.update("DELETE FROM coach_connection")
        connection(a, BigDecimal.ZERO, BigDecimal("1000"))
        postgres.owner.update("DELETE FROM coach_connection")
        assertThatThrownBy { connection(a, BigDecimal("1"), null) }.isInstanceOf(DataAccessException::class.java).hasMessageContaining("coach_connection_price_pair")
        assertThatThrownBy { connection(a, null, BigDecimal("1")) }.isInstanceOf(DataAccessException::class.java).hasMessageContaining("coach_connection_price_pair")
        assertThatThrownBy { connection(a, BigDecimal("1000.0001"), BigDecimal("1")) }.isInstanceOf(DataAccessException::class.java).hasMessageContaining("coach_connection_price_range")
        assertThatThrownBy { connection(a, BigDecimal("1"), BigDecimal("-0.1")) }.isInstanceOf(DataAccessException::class.java).hasMessageContaining("coach_connection_price_range")
    }

    @Test
    fun `a user reads only their own rows, cannot write another user's and a user delete cascades`() {
        insert(user = a, model = "of-a")
        insert(user = b, model = "of-b")

        UserScope.run(b) {
            assertThat(usage.perDay(UserId(b), today, zone).map { it.model }).containsExactly("of-b")
            assertThat(usage.perDay(UserId(a), today, zone)).describedAs("A's rows as B").isEmpty()
            assertThatThrownBy {
                jdbc.update("INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model) VALUES (?, now(), 'CHAT', 'x')", a)
            }.isInstanceOf(DataAccessException::class.java)
        }
        assertThat(usage.perDay(UserId(b), today, zone)).describedAs("without a scope").isEmpty()

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", b)
        assertThat(count(b)).isZero()
        assertThat(count(a)).isEqualTo(1)
    }

    @Test
    fun `record writes counts, model and purpose for the user and nothing else, nulls included`() {
        usage.record(UserId(a), now, ModelPurpose.ESTIMATE_FOOD, ModelUsage("gemini-3.5-flash-lite", 1200, 300, 800))
        usage.record(UserId(a), now.plusSeconds(1), ModelPurpose.CHAT, ModelUsage("x", null, null))

        val rows = UserScope.run(a) { usage.perDay(UserId(a), today, zone) }
        assertThat(rows).containsExactly(
            ModelUsageSum(today, ModelPurpose.CHAT, "x", 1, null, null, 0), ModelUsageSum(today, ModelPurpose.ESTIMATE_FOOD, "gemini-3.5-flash-lite", 1, 1200, 300, 800),
        )
        assertThat(postgres.owner.queryForObject("SELECT cached_tokens FROM coach_model_usage WHERE model = 'gemini-3.5-flash-lite'", Long::class.java)).isEqualTo(800)
        assertThat(count(b)).isZero()
    }

    @Test
    fun `the use is added up per local day, purpose and model, calls without a count apart`() {
        fun insertAt(at: String, input: Long?, output: Long?, cached: Long? = null, model: String = "m", purpose: String = "CHAT") = postgres.owner.update(
            "INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model, input_tokens, output_tokens, cached_tokens) VALUES (?, ?, ?, ?, ?, ?, ?)",
            a, java.sql.Timestamp.from(Instant.parse(at)), purpose, model, input, output, cached,
        )
        insertAt("2026-12-11T22:59:59Z", 9, 9) // 23:59:59 on the 11th in Amsterdam: before the first day
        insertAt("2026-12-11T23:00:00Z", 100, 10, cached = 60) // 00:00 on the 12th
        insertAt("2026-12-12T12:00:00Z", 200, 20, cached = 500) // more cached than sent: all of it, not more
        insertAt("2026-12-12T13:00:00Z", 300, null)
        insertAt("2026-12-12T14:00:00Z", null, null, cached = 5)
        insertAt("2026-12-12T15:00:00Z", null, null)
        insertAt("2026-12-12T16:00:00Z", 1, 1, model = "backup")
        insertAt("2026-12-12T23:30:00Z", 7, 3) // 00:30 on the 13th

        val sums = UserScope.run(a) { usage.perDay(UserId(a), LocalDate.parse("2026-12-12"), zone) }

        val day = LocalDate.parse("2026-12-12")
        assertThat(sums).containsExactlyInAnyOrder(
            ModelUsageSum(day, ModelPurpose.CHAT, "m", 2, 300, 30, 260),
            ModelUsageSum(day, ModelPurpose.CHAT, "m", 1, 300, null, 0),
            ModelUsageSum(day, ModelPurpose.CHAT, "m", 2, null, null, 0),
            ModelUsageSum(day, ModelPurpose.CHAT, "backup", 1, 1, 1, 0),
            ModelUsageSum(day.plusDays(1), ModelPurpose.CHAT, "m", 1, 7, 3, 0),
        )
    }

    @Test
    fun `a rolled-back caller never loses a billed call`() {
        TransactionTemplate(manager).executeWithoutResult { status ->
            usage.record(UserId(a), now, ModelPurpose.CHAT, ModelUsage("m", 10, 5))
            status.setRollbackOnly()
        }

        assertThat(count(a)).isEqualTo(1)
    }

    @Test
    fun `a failed write throws to the recorder but leaves the caller's transaction usable`() {
        val result = TransactionTemplate(manager).execute {
            assertThatThrownBy { usage.record(UserId(a), now, ModelPurpose.CHAT, ModelUsage("", 10, 5)) }.isInstanceOf(DataAccessException::class.java)
            jdbc.queryForObject("SELECT 41 + 1", Int::class.java)
        }

        assertThat(result).isEqualTo(42)
        assertThat(count(a)).isZero()
    }

    @Test
    fun `recording deletes the own rows older than 90 days and no one else's`() {
        val old = now.minusSeconds(91L * 24 * 3600)
        val edge = now.minusSeconds(89L * 24 * 3600)
        postgres.owner.update("INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model) VALUES (?, ?, 'CHAT', 'old')", a, java.sql.Timestamp.from(old))
        postgres.owner.update("INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model) VALUES (?, ?, 'CHAT', 'edge')", a, java.sql.Timestamp.from(edge))
        postgres.owner.update("INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model) VALUES (?, ?, 'CHAT', 'old-of-b')", b, java.sql.Timestamp.from(old))

        usage.record(UserId(a), now, ModelPurpose.CHAT, ModelUsage("new", 1, 1))

        assertThat(postgres.owner.queryForList("SELECT model FROM coach_model_usage WHERE user_id = ? ORDER BY recorded_at", String::class.java, a)).containsExactly("edge", "new")
        assertThat(count(b)).describedAs("another user's old row is theirs to be deleted by their next call").isEqualTo(1)
    }
}
