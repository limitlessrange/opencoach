package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.BUILDER_TABLES
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.builder.Focus
import dev.opencoach.core.builder.FocusStatus
import dev.opencoach.core.builder.Workout
import dev.opencoach.core.builder.WorkoutKind
import dev.opencoach.core.builder.WorkoutStep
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
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate

/**
 * V28 (ADR 0026) on a real Postgres: row-level security of `workout_template` and `coach_focus` on the app's DataSource, the
 * user-first keys (the same ids can exist for two users), the composite foreign keys (a workout cannot point at another user's
 * focus; deleting a focus or a workout clears only the link), the steps round trip, and the user-delete cascade.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcWorkoutRepository::class, JdbcFocusRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WorkoutBuilderTablesTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val workouts: JdbcWorkoutRepository,
    private val focuses: JdbcFocusRepository,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-11-30T10:00:00Z")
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
        a = user("builder-a")
        b = user("builder-b")
    }

    @AfterEach
    fun clean() {
        listOf("planned_workout", "week_plan", "workout_template", "coach_focus").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private val step = WorkoutStep("Goblet_Squat", "Goblet Squat", "SQUAT.GOBLET_SQUAT", 3, 10, null, null, false, 22.5, 45, null, "Diep zakken")
    private val own = WorkoutStep(null, "Wandoefening", null, 2, null, 20, null, true, null, 20, "Schuif langs de muur", "Ruimte voor je schouderbladen")

    private fun workout(name: String = "Losmaken", focusId: Long? = null) = Workout(0, name, WorkoutKind.MOBILITY, 25, focusId, listOf(step, own), now, now)

    private fun focus(topic: String = "Stijve schouders") = Focus(0, topic, "Mobiliteit", FocusStatus.ACTIVE, LocalDate.parse("2026-12-14"), now)

    private fun ownerCount(table: String, user: Long): Long =
        checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, user))

    @Test
    fun `without a scope no builder row is visible and no write gets through, with a scope only the own rows are`() {
        UserScope.run(a) { workouts.insert(UserId(a), workout("van a")); focuses.insert(UserId(a), focus("van a"), null) }
        UserScope.run(b) { workouts.insert(UserId(b), workout("van b")); focuses.insert(UserId(b), focus("van b"), null) }

        BUILDER_TABLES.forEach { assertThat(jdbc.queryForObject("SELECT count(*) FROM $it", Long::class.java)).describedAs("$it without a scope").isZero() }
        BUILDER_TABLES.forEach { assertThat(jdbc.update("DELETE FROM $it")).describedAs(it).isZero() }
        UserScope.run(a) {
            assertThat(workouts.list(UserId(a)).map { it.name }).containsExactly("van a")
            assertThat(focuses.list(UserId(a)).map { it.topic }).containsExactly("van a")
            // Even naming the other user in the statement shows nothing and writes nothing (RLS, not only the WHERE clause).
            assertThat(workouts.find(UserId(b), workouts.list(UserId(a)).first().id)).isNull()
            assertThat(jdbc.queryForObject("SELECT count(*) FROM workout_template WHERE user_id = ?", Long::class.java, b)).isZero()
            assertThatThrownBy { jdbc.update("INSERT INTO coach_focus (user_id, topic, conclusion, status, review_on, created_at) VALUES (?, 'x', 'y', 'ACTIVE', now(), now())", b) }
                .isInstanceOf(DataAccessException::class.java)
        }
        assertThat(ownerCount("workout_template", b)).isEqualTo(1)
        assertThat(ownerCount("coach_focus", b)).isEqualTo(1)
    }

    @Test
    fun `steps survive the round trip exactly, and an update replaces them and moves updated_at`() {
        val stored = UserScope.run(a) { workouts.insert(UserId(a), workout()) }

        val read = UserScope.run(a) { checkNotNull(workouts.find(UserId(a), stored.id)) }
        assertThat(read).isEqualTo(stored)
        assertThat(read.steps).containsExactly(step, own)

        val later = now.plusSeconds(60)
        val changed = read.copy(name = "Anders", minutes = 40, steps = listOf(own.copy(sets = 3)), updatedAt = later)
        assertThat(UserScope.run(a) { workouts.update(UserId(a), changed) }).isTrue()
        assertThat(UserScope.run(a) { workouts.find(UserId(a), stored.id) }).isEqualTo(changed)
        assertThat(UserScope.run(b) { workouts.update(UserId(b), changed) }).describedAs("another user's workout").isFalse()
    }

    @Test
    fun `two users can have the same ids, and deleting a user removes their builder rows only`() {
        val ids = listOf(a, b).map { user -> UserScope.run(user) { workouts.insert(UserId(user), workout()).id } }
        postgres.owner.update("UPDATE workout_template SET id = 5 WHERE user_id = ?", a)
        postgres.owner.update("UPDATE workout_template SET id = 5 WHERE user_id = ?", b)
        assertThat(ids).hasSize(2)
        assertThat(UserScope.run(a) { workouts.find(UserId(a), 5)?.name }).isEqualTo("Losmaken")
        assertThat(UserScope.run(b) { workouts.find(UserId(b), 5)?.name }).isEqualTo("Losmaken")
        UserScope.run(a) { focuses.insert(UserId(a), focus(), null) }
        UserScope.run(b) { focuses.insert(UserId(b), focus(), null) }

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", a)

        assertThat(ownerCount("workout_template", a)).isZero()
        assertThat(ownerCount("coach_focus", a)).isZero()
        assertThat(ownerCount("workout_template", b)).isEqualTo(1)
        assertThat(ownerCount("coach_focus", b)).isEqualTo(1)
    }

    @Test
    fun `a workout cannot point at another user's focus, and deleting a focus clears only that link`() {
        val theirs = UserScope.run(b) { focuses.insert(UserId(b), focus("van b"), null) }
        val mine = UserScope.run(a) { focuses.insert(UserId(a), focus("van a"), null) }

        assertThatThrownBy { UserScope.run(a) { workouts.insert(UserId(a), workout(focusId = theirs.id)) } }.isInstanceOf(DataAccessException::class.java)
        val linked = UserScope.run(a) { workouts.insert(UserId(a), workout(focusId = mine.id)) }

        postgres.owner.update("DELETE FROM coach_focus WHERE user_id = ? AND id = ?", a, mine.id)

        val after = UserScope.run(a) { checkNotNull(workouts.find(UserId(a), linked.id)) }
        assertThat(after.focusId).isNull()
        assertThat(after.name).isEqualTo("Losmaken")
    }

    @Test
    fun `deleting a workout clears the link of the planned workouts that follow it and nothing else`() {
        val w = UserScope.run(a) { workouts.insert(UserId(a), workout()) }
        postgres.owner.update(
            "INSERT INTO week_plan (user_id, id, week_start, status, focus, mealie_sync, created_at, updated_at) VALUES (?, 1, '2026-11-30', 'ACCEPTED', '', 'NONE', now(), now())", a,
        )
        postgres.owner.update(
            "INSERT INTO planned_workout (user_id, id, plan_id, plan_date, kind, title, intensity, start_time, minutes, workout_id) VALUES (?, 1, 1, '2026-12-02', 'MOBILITY', 'Losmaken', 'EASY', '18:00', 25, ?)",
            a, w.id,
        )

        assertThat(UserScope.run(a) { workouts.delete(UserId(a), w.id) }).isTrue()

        assertThat(postgres.owner.queryForList("SELECT workout_id FROM planned_workout WHERE user_id = ?", Long::class.javaObjectType, a)).singleElement().isNull()
        assertThat(postgres.owner.queryForObject("SELECT title FROM planned_workout WHERE user_id = ?", String::class.java, a)).isEqualTo("Losmaken")
        assertThat(UserScope.run(a) { workouts.delete(UserId(a), w.id) }).describedAs("already gone").isFalse()
    }

    @Test
    fun `a focus closes once, with its outcome, and is found by the card that made it`() {
        val made = UserScope.run(a) { focuses.insert(UserId(a), focus(), 9001L) }

        assertThat(UserScope.run(a) { focuses.byAction(UserId(a), 9001L) }?.id).isEqualTo(made.id)
        assertThat(UserScope.run(b) { focuses.byAction(UserId(b), 9001L) }).describedAs("another user's card").isNull()
        val closed = UserScope.run(a) { focuses.close(UserId(a), made.id, "Beweeglijker", now.plusSeconds(5)) }
        assertThat(closed).matches { it != null && it.status == FocusStatus.CLOSED && it.outcome == "Beweeglijker" && it.closedAt == now.plusSeconds(5) }
        assertThat(UserScope.run(a) { focuses.close(UserId(a), made.id, "Nog eens", now) }).describedAs("closed once").isNull()
        assertThat(UserScope.run(b) { focuses.close(UserId(b), made.id, "Van b", now) }).describedAs("another user's focus").isNull()
        assertThat(UserScope.run(a) { focuses.find(UserId(a), made.id) }?.outcome).isEqualTo("Beweeglijker")
    }

    @Test
    fun `focuses list the active ones first by review date, then the closed ones`() {
        val soon = UserScope.run(a) { focuses.insert(UserId(a), focus("later").copy(reviewOn = LocalDate.parse("2026-12-20")), null) }
        val first = UserScope.run(a) { focuses.insert(UserId(a), focus("eerst").copy(reviewOn = LocalDate.parse("2026-12-05")), null) }
        val done = UserScope.run(a) { focuses.insert(UserId(a), focus("klaar"), null) }
        UserScope.run(a) { focuses.close(UserId(a), done.id, null, now) }

        assertThat(UserScope.run(a) { focuses.list(UserId(a)) }.map { it.topic }).containsExactly("eerst", "later", "klaar")
        assertThat(soon.id).isNotEqualTo(first.id)
    }
}
