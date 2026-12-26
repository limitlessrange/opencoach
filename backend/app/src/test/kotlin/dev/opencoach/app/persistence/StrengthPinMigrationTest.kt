package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.strength.Pin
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

/**
 * V43 (ADR 0015 K15) on a real Postgres: `strength_pin` under the ADR 0019 rules (row-level security, user cascade, no default on `user_id`,
 * a key that is unique per user) and the round trips of [JdbcStrengthPinRepository].
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcStrengthPinRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class StrengthPinMigrationTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val pins: JdbcStrengthPinRepository,
    private val postgres: TestDatabase,
) {
    private val t0 = Instant.parse("2026-12-03T09:00:00Z")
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
        a = user("pin-a")
        b = user("pin-b")
    }

    @AfterEach
    fun clean() {
        postgres.owner.update("DELETE FROM strength_pin")
    }

    private fun ownerCount(user: Long): Long = checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM strength_pin WHERE user_id = ?", Long::class.java, user))

    @Test
    fun `the key is unique per user, the same key of another user is fine, and the database says so`() {
        postgres.owner.update("INSERT INTO strength_pin (user_id, exercise_key, pinned_at) VALUES (?, 'BENCH_PRESS', now())", a)
        assertThatThrownBy { postgres.owner.update("INSERT INTO strength_pin (user_id, exercise_key, pinned_at) VALUES (?, 'BENCH_PRESS', now())", a) }
            .isInstanceOf(DuplicateKeyException::class.java)
        postgres.owner.update("INSERT INTO strength_pin (user_id, exercise_key, pinned_at) VALUES (?, 'BENCH_PRESS', now())", b)
        assertThatThrownBy { postgres.owner.update("INSERT INTO strength_pin (exercise_key, pinned_at) VALUES ('SQUAT', now())") }
            .describedAs("no default on user_id").isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `a deleted user's pins are gone`() {
        postgres.owner.update("INSERT INTO strength_pin (user_id, exercise_key, pinned_at) VALUES (?, 'BENCH_PRESS', now())", a)
        postgres.owner.update("INSERT INTO strength_pin (user_id, exercise_key, pinned_at) VALUES (?, 'BENCH_PRESS', now())", b)

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", a)

        assertThat(ownerCount(a)).isZero()
        assertThat(ownerCount(b)).isEqualTo(1L)
    }

    @Test
    fun `pins round-trip in pin order, pinning twice keeps the first time, unpinning twice is fine`() {
        UserScope.run(a) {
            pins.pin(UserId(a), "SQUAT.GOBLET_SQUAT", t0.plusSeconds(60))
            pins.pin(UserId(a), "BENCH_PRESS.DUMBBELL_BENCH_PRESS", t0)
            pins.pin(UserId(a), "SQUAT.GOBLET_SQUAT", t0.plusSeconds(600))

            assertThat(pins.pins(UserId(a))).containsExactly(
                Pin("BENCH_PRESS.DUMBBELL_BENCH_PRESS", t0), Pin("SQUAT.GOBLET_SQUAT", t0.plusSeconds(60)),
            )
            assertThat(pins.count(UserId(a))).isEqualTo(2)
            pins.unpin(UserId(a), "SQUAT.GOBLET_SQUAT")
            pins.unpin(UserId(a), "SQUAT.GOBLET_SQUAT")
            assertThat(pins.count(UserId(a))).isEqualTo(1)
        }
    }

    @Test
    fun `without a scope no pin is visible and no write gets through, with a scope only the own rows are`() {
        postgres.owner.update("INSERT INTO strength_pin (user_id, exercise_key, pinned_at) VALUES (?, 'A_ONLY', now())", a)
        postgres.owner.update("INSERT INTO strength_pin (user_id, exercise_key, pinned_at) VALUES (?, 'B_ONLY', now())", b)

        assertThat(jdbc.queryForObject("SELECT count(*) FROM strength_pin", Long::class.java)).describedAs("without a scope").isZero()
        assertThatThrownBy { pins.pin(UserId(a), "X", t0) }.isInstanceOf(DataAccessException::class.java)

        UserScope.run(b) {
            assertThat(pins.pins(UserId(b)).map { it.exerciseKey }).containsExactly("B_ONLY")
            assertThat(pins.pins(UserId(a))).describedAs("another user's id in a scope still sees nothing of theirs").isEmpty()
            pins.unpin(UserId(a), "A_ONLY")
            assertThatThrownBy { pins.pin(UserId(a), "X", t0) }.hasStackTraceContaining("row-level security")
        }
        assertThat(ownerCount(a)).describedAs("B's scope cannot unpin A's pin").isEqualTo(1L)
    }
}
