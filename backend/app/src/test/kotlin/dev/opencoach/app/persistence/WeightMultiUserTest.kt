package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.FixedClockConfig
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.rawJson
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.WeightEntry
import dev.opencoach.core.model.WeightGoal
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
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate

/**
 * ADR 0019 pattern for the V14 tables (ADR 0021 section 8): row-level security on the app's DataSource, and the explicit
 * `user_id` of every statement on the owner connection (which bypasses RLS). Two users hold weigh-ins at the SAME instant
 * with different values. Not a `@PersistenceTest` (that would run as the owner); rows are seeded and removed over the
 * owner connection.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, FixedClockConfig::class, JdbcWellnessRepository::class, JdbcWeightQueries::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WeightMultiUserTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val wellness: JdbcWellnessRepository,
    private val queries: JdbcWeightQueries,
    private val postgres: TestDatabase,
) {
    private val day = LocalDate.parse("2026-03-10")
    private val at = Instant.parse("2026-03-10T06:30:00Z")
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

    private fun entry(kg: Double, time: Instant = at, date: LocalDate = day) =
        WeightEntry(time, date, kg, null, null, null, rawJson("weight" to kg))

    private fun goal(grams: Double) = WeightGoal(grams, null, null, "MANUAL", rawJson("goalValue" to grams))

    @BeforeEach
    fun seed() {
        clean()
        a = user("weight-a")
        b = user("weight-b")
        for ((user, kg, goal) in listOf(Triple(a, 84.0, 80000.0), Triple(b, 99.0, 90000.0))) {
            postgres.owner.update(
                "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, ?, ?, ?, '{}', now())",
                user, java.sql.Timestamp.from(at), day, kg,
            )
            postgres.owner.update("INSERT INTO weight_goal (user_id, goal_grams, raw, synced_at) VALUES (?, ?, '{}', now())", user, goal)
        }
    }

    /** DELETE, not TRUNCATE: see [UserScopeTest]. */
    @AfterEach
    fun clean() {
        postgres.owner.update("DELETE FROM weight_entry")
        postgres.owner.update("DELETE FROM weight_goal")
    }

    private fun appView() = jdbc.queryForList("SELECT weight_kg FROM weight_entry ORDER BY 1", Double::class.java).filterNotNull()

    private fun ownerEntries() =
        postgres.owner.queryForList("SELECT user_id || ':' || weight_kg::float8 FROM weight_entry ORDER BY user_id, 1", String::class.java).filterNotNull()

    private fun ownerGoals() =
        postgres.owner.queryForList("SELECT user_id || ':' || goal_grams::float8 FROM weight_goal ORDER BY user_id", String::class.java).filterNotNull()

    @Test
    fun `without a scope no weight row is visible and no write gets through, with a scope only the own rows are`() {
        assertThat(appView()).isEmpty()
        assertThat(jdbc.queryForList("SELECT goal_grams FROM weight_goal", Double::class.java)).isEmpty()
        assertThatThrownBy { wellness.upsertWeight(UserId(a), listOf(entry(1.0, at.plusSeconds(60)))) }.isInstanceOf(DataAccessException::class.java)
        assertThat(jdbc.update("DELETE FROM weight_entry")).isZero()
        assertThat(jdbc.update("DELETE FROM weight_goal")).isZero()

        // Positive pair: the rows exist, and each scope sees its own.
        assertThat(ownerEntries()).containsExactly("$a:84", "$b:99")
        assertThat(UserScope.run(a) { appView() }).containsExactly(84.0)
        assertThat(UserScope.run(b) { appView() }).containsExactly(99.0)
        assertThat(UserScope.run(b) { jdbc.queryForList("SELECT goal_grams FROM weight_goal", Double::class.java) }).containsExactly(90000.0)
    }

    @Test
    fun `a scope cannot write a weight row for another user, the check is on both tables`() {
        UserScope.run(b) {
            assertThatThrownBy {
                jdbc.update("INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, now(), ?, 1, '{}', now())", a, day)
            }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
            assertThatThrownBy {
                jdbc.update("UPDATE weight_goal SET user_id = ?", a)
            }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
        }

        assertThat(ownerEntries()).containsExactly("$a:84", "$b:99")
        assertThat(ownerGoals()).containsExactly("$a:80000", "$b:90000")
    }

    @Test
    fun `the same weigh-in instant of two users is two rows, an upsert as one user never touches the other's`() {
        UserScope.run(b) { wellness.upsertWeight(UserId(b), listOf(entry(98.0))) }

        assertThat(ownerEntries()).containsExactly("$a:84", "$b:98")
    }

    @Test
    fun `replacing a chunk as one user deletes none of the other user's weigh-ins in the same range (R11)`() {
        UserScope.run(b) { wellness.replaceWeight(UserId(b), DateRange(day, day), emptyList()) }

        assertThat(ownerEntries()).containsExactly("$a:84")
        assertThat(UserScope.run(a) { queries.latest(UserId(a), day) }?.weightKg).isEqualTo(84.0)
        assertThat(UserScope.run(b) { queries.latest(UserId(b), day) }).isNull()
    }

    @Test
    fun `replacing and deleting the goal as one user leaves the other user's goal alone`() {
        UserScope.run(a) { wellness.replaceWeightGoal(UserId(a), goal(79000.0)) }
        assertThat(ownerGoals()).containsExactly("$a:79000", "$b:90000")

        UserScope.run(a) { wellness.replaceWeightGoal(UserId(a), null) }
        assertThat(ownerGoals()).containsExactly("$b:90000")

        UserScope.run(b) { wellness.replaceWeightGoal(UserId(b), null) }
        assertThat(ownerGoals()).isEmpty()
    }

    @Test
    fun `the weight queries name their user themselves, on the owner connection too where RLS does not apply`() {
        val onOwner = JdbcWeightQueries(NamedParameterJdbcTemplate(checkNotNull(postgres.owner.dataSource)))

        assertThat(onOwner.readings(UserId(a), day, day).map { it.weightKg }).containsExactly(84.0)
        assertThat(onOwner.readings(UserId(b), day, day).map { it.weightKg }).containsExactly(99.0)
        assertThat(onOwner.garminGoalGrams(UserId(a))).isEqualTo(80000.0)
        assertThat(onOwner.garminGoalGrams(UserId(b))).isEqualTo(90000.0)
        assertThat(onOwner.garminGoalGrams(UserId(Long.MAX_VALUE))).isNull()
        assertThat(UserScope.run(a) { queries.readings(UserId(a), day, day) }.map { it.weightKg }).containsExactly(84.0)
    }

    @Test
    fun `deleting a user removes their weight rows and nobody else's`() {
        val doomed = user("weight-doomed")
        postgres.owner.update(
            "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, ?, ?, 70, '{}', now())",
            doomed, java.sql.Timestamp.from(at), day,
        )
        postgres.owner.update("INSERT INTO weight_goal (user_id, goal_grams, raw, synced_at) VALUES (?, 65000, '{}', now())", doomed)

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", doomed)

        assertThat(ownerEntries()).containsExactly("$a:84", "$b:99")
        assertThat(ownerGoals()).containsExactly("$a:80000", "$b:90000")
    }

    @Test
    fun `a weight row needs an existing user`() {
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO weight_goal (user_id, goal_grams, raw, synced_at) VALUES (?, 1, '{}', now())", Long.MAX_VALUE)
        }.isInstanceOf(DataAccessException::class.java)
    }
}
