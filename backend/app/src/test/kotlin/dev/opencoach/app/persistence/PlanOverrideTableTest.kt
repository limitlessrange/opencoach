package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.OverrideKind
import dev.opencoach.core.planner.port.OverrideSession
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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * V32 (ADR 0025 A15) on a real Postgres: row-level security of `plan_override` on the app's DataSource, the kind and column checks,
 * one FIXED_SKIPPED per occurrence, the 8-week retention on write, the session round trip and the user-delete cascade.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcPlanOverrideRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PlanOverrideTableTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val overrides: JdbcPlanOverrideRepository,
    private val postgres: TestDatabase,
) {
    private val day = LocalDate.parse("2026-12-01")
    private val now = Instant.parse("2026-12-01T14:00:00Z")
    private val retainFrom = day.minusWeeks(8)
    private val session = OverrideSession(PlannedKind.STRENGTH, "Bovenlichaam", Intensity.NORMAL, LocalTime.of(16, 30), 50)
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
        a = user("override-a")
        b = user("override-b")
    }

    @AfterEach
    fun clean() {
        postgres.owner.update("DELETE FROM plan_override")
        postgres.owner.update("DELETE FROM workout_template")
    }

    private fun count(user: Long): Long = checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM plan_override WHERE user_id = ?", Long::class.java, user))

    @Test
    fun `without a scope no override is visible and no write gets through, with a scope only the own ones are`() {
        UserScope.run(a) { overrides.addExtra(UserId(a), day, session, null, now, retainFrom) }
        UserScope.run(b) { overrides.markFixed(UserId(b), day, LocalTime.of(21, 0), WorkoutStatus.SKIPPED, now, retainFrom) }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_override", Long::class.java)).isZero()
        assertThat(jdbc.update("DELETE FROM plan_override")).isZero()
        UserScope.run(a) {
            assertThat(overrides.inRange(UserId(a), day, day)).hasSize(1)
            assertThat(overrides.inRange(UserId(b), day, day)).describedAs("naming B shows nothing of B").isEmpty()
            assertThat(overrides.clearFixed(UserId(b), day, LocalTime.of(21, 0))).isFalse()
            assertThatThrownBy {
                jdbc.update("INSERT INTO plan_override (user_id, on_date, kind, fixed_start, status, created_at) VALUES (?, '2026-12-01', 'FIXED_SKIPPED', '20:00', 'SKIPPED', now())", b)
            }.isInstanceOf(DataAccessException::class.java)
        }
        assertThat(count(b)).isEqualTo(1)
    }

    @Test
    fun `an EXTRA session survives the round trip and its status can change, a FIXED_SKIPPED is stored once per occurrence and can be cleared`() {
        val template = checkNotNull(
            postgres.owner.queryForObject(
                "INSERT INTO workout_template (user_id, name, kind, minutes, steps, created_at, updated_at) VALUES (?, 'W', 'MIXED', 30, '[]'::jsonb, now(), now()) RETURNING id",
                Long::class.java, a,
            ),
        )
        val extra = UserScope.run(a) { overrides.addExtra(UserId(a), day, session, template, now, retainFrom) }
        UserScope.run(a) { overrides.markFixed(UserId(a), day, LocalTime.of(21, 0), WorkoutStatus.SKIPPED, now, retainFrom) }
        UserScope.run(a) { overrides.markFixed(UserId(a), day, LocalTime.of(21, 0), WorkoutStatus.DONE, now, retainFrom) }

        UserScope.run(a) {
            val rows = overrides.inRange(UserId(a), day, day)
            assertThat(rows).hasSize(2)
            assertThat(rows.single { it.kind == OverrideKind.EXTRA }).isEqualTo(extra.copy(status = WorkoutStatus.PLANNED))
            assertThat(rows.single { it.kind == OverrideKind.FIXED_SKIPPED }).matches { it.fixedStart == LocalTime.of(21, 0) && it.status == WorkoutStatus.DONE }
            assertThat(overrides.setExtraStatus(UserId(a), extra.id, WorkoutStatus.SKIPPED)).isTrue()
            assertThat(overrides.find(UserId(a), extra.id)?.status).isEqualTo(WorkoutStatus.SKIPPED)
            assertThat(overrides.clearFixed(UserId(a), day, LocalTime.of(21, 0))).isTrue()
            assertThat(overrides.inRange(UserId(a), day, day).map { it.kind }).containsExactly(OverrideKind.EXTRA)
        }
        postgres.owner.update("DELETE FROM workout_template WHERE user_id = ?", a)
        assertThat(UserScope.run(a) { overrides.find(UserId(a), extra.id) }).describedAs("deleting the workout clears the link, the session stays").matches { it != null && it.workoutId == null && it.session != null }
        assertThatThrownBy { postgres.owner.update("UPDATE plan_override SET workout_id = 999999 WHERE id = ?", extra.id) }.describedAs("FK").isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `the schema refuses a FIXED_SKIPPED without a start, an EXTRA without a session, mixed columns and a second skip of the same occurrence`() {
        fun insert(kind: String, start: String?, session: String?, workout: Long? = null) = postgres.owner.update(
            "INSERT INTO plan_override (user_id, on_date, kind, fixed_start, status, session, workout_id, created_at) VALUES (?, '2026-12-01', ?, CAST(? AS time), 'SKIPPED', CAST(? AS jsonb), ?, now())",
            a, kind, start, session, workout,
        )

        assertThatThrownBy { insert("FIXED_SKIPPED", null, null) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert("EXTRA", null, null) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert("EXTRA", "16:00", "{}") }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert("FIXED_SKIPPED", "21:00", "{}") }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert("FIXED_SKIPPED", "21:00", null, 5) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert("OTHER", "21:00", null) }.isInstanceOf(DataAccessException::class.java)
        assertThat(insert("FIXED_SKIPPED", "21:00", null)).isEqualTo(1)
        assertThatThrownBy { insert("FIXED_SKIPPED", "21:00", null) }.describedAs("one skip per occurrence").isInstanceOf(DataAccessException::class.java)
        assertThat(insert("EXTRA", null, "{}")).isEqualTo(1)
        assertThat(insert("EXTRA", null, "{}")).describedAs("two one-offs on a day are fine").isEqualTo(1)
    }

    @Test
    fun `writing an override deletes the rows older than 8 weeks of that user only`() {
        listOf(a, b).forEach { u ->
            postgres.owner.update(
                "INSERT INTO plan_override (user_id, on_date, kind, fixed_start, status, created_at) VALUES (?, ?, 'FIXED_SKIPPED', '21:00', 'SKIPPED', now()), (?, ?, 'FIXED_SKIPPED', '21:00', 'SKIPPED', now())",
                u, retainFrom.minusDays(1), u, retainFrom,
            )
        }

        UserScope.run(a) { overrides.addExtra(UserId(a), day, session, null, now, retainFrom) }

        assertThat(postgres.owner.queryForList("SELECT on_date FROM plan_override WHERE user_id = ? ORDER BY on_date", LocalDate::class.java, a)).containsExactly(retainFrom, day)
        assertThat(count(b)).describedAs("B's old row stays until B writes").isEqualTo(2)
    }

    @Test
    fun `deleting a user removes their overrides only`() {
        UserScope.run(a) { overrides.addExtra(UserId(a), day, session, null, now, retainFrom) }
        UserScope.run(b) { overrides.addExtra(UserId(b), day, session, null, now, retainFrom) }

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", a)

        assertThat(count(a)).isZero()
        assertThat(count(b)).isEqualTo(1)
    }
}
