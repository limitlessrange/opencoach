package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.ConnectionCallback
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.sql.Connection

/**
 * V47 (ADR 0033 section 8) from a V46 database: the `food_target_day` source check takes BODY and keeps the old rows, and the three new tables follow
 * ADR 0019 (no default on `user_id`, user cascade, row-level security for the app role). Runs as the database owner, except the RLS case.
 */
class ManualEntriesMigrationTest {

    private fun jdbcAt(target: String?): JdbcTemplate {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).apply { if (target != null) target(target) }.load().migrate()
        return JdbcTemplate(dataSource)
    }

    private fun user(jdbc: JdbcTemplate, name: String): Long = checkNotNull(
        jdbc.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name,
        ),
    )

    @Test
    fun `V47 accepts the BODY source, keeps the old rows and still refuses an unknown source`() {
        val dataSource = TestPostgres.newDatabase().let { DriverManagerDataSource(it.jdbcUrl, it.username, it.password) }
        Flyway.configure().dataSource(dataSource).target("46").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val id = user(jdbc, "targets")
        for ((day, source) in listOf("2026-12-01" to "GARMIN", "2026-12-02" to "ADAPTIVE", "2026-12-03" to "NONE")) {
            jdbc.update(
                "INSERT INTO food_target_day (user_id, calendar_date, target_kcal, source, computed_at) VALUES (?, ?::date, 2000, ?, now())", id, day, source,
            )
        }
        assertThatThrownBy {
            jdbc.update("INSERT INTO food_target_day (user_id, calendar_date, source, computed_at) VALUES (?, '2026-12-04', 'BODY', now())", id)
        }.describedAs("BODY is not allowed before V47").isInstanceOf(DataIntegrityViolationException::class.java)

        Flyway.configure().dataSource(dataSource).load().migrate()

        assertThat(jdbc.queryForList("SELECT source FROM food_target_day WHERE user_id = ? ORDER BY calendar_date", String::class.java, id))
            .containsExactly("GARMIN", "ADAPTIVE", "NONE")
        jdbc.update("INSERT INTO food_target_day (user_id, calendar_date, target_kcal, source, computed_at) VALUES (?, '2026-12-04', 2010, 'BODY', now())", id)
        assertThat(jdbc.queryForObject("SELECT source FROM food_target_day WHERE user_id = ? AND calendar_date = '2026-12-04'", String::class.java, id))
            .isEqualTo("BODY")
        assertThatThrownBy {
            jdbc.update("INSERT INTO food_target_day (user_id, calendar_date, source, computed_at) VALUES (?, '2026-12-05', 'GUESS', now())", id)
        }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThat(
            jdbc.queryForList("SELECT conname FROM pg_constraint WHERE conrelid = 'food_target_day'::regclass AND contype = 'c' AND conname LIKE '%source%'", String::class.java),
        ).describedAs("one source check, not the old one beside the new one").containsExactly("food_target_day_source_check")
    }

    @Test
    fun `the checks of the three tables keep the values inside the ADR ranges and nothing has a user_id default`() {
        val jdbc = jdbcAt(null)
        val id = user(jdbc, "checks")
        val day = "'2026-12-05'"
        fun refused(sql: String) = assertThatThrownBy { jdbc.update(sql, id) }.isInstanceOf(DataIntegrityViolationException::class.java)

        jdbc.update("INSERT INTO manual_weigh_in (user_id, calendar_date, weight_kg, entered_at) VALUES (?, $day, 81.4, now())", id)
        refused("INSERT INTO manual_weigh_in (user_id, calendar_date, weight_kg, entered_at) VALUES (?, '2026-12-04', 29.9, now())")
        refused("INSERT INTO manual_weigh_in (user_id, calendar_date, weight_kg, entered_at) VALUES (?, '2026-12-04', 300.1, now())")
        refused("INSERT INTO manual_weigh_in (user_id, calendar_date, weight_kg, entered_at) VALUES (?, $day, 82.0, now())")

        jdbc.update(
            "INSERT INTO manual_workout (user_id, workout_date, kind, minutes, intensity, distance_km, plan_item, created_at, updated_at) " +
                "VALUES (?, $day, 'RUN', 35, 'NORMAL', 5.2, -29486100, now(), now())",
            id,
        )
        refused("INSERT INTO manual_workout (user_id, workout_date, kind, minutes, intensity, created_at, updated_at) VALUES (?, $day, 'SKATE', 35, 'EASY', now(), now())")
        refused("INSERT INTO manual_workout (user_id, workout_date, kind, minutes, intensity, created_at, updated_at) VALUES (?, $day, 'RUN', 0, 'EASY', now(), now())")
        refused("INSERT INTO manual_workout (user_id, workout_date, kind, minutes, intensity, created_at, updated_at) VALUES (?, $day, 'RUN', 601, 'EASY', now(), now())")
        refused("INSERT INTO manual_workout (user_id, workout_date, kind, minutes, intensity, created_at, updated_at) VALUES (?, $day, 'RUN', 30, 'REST', now(), now())")
        refused("INSERT INTO manual_workout (user_id, workout_date, kind, minutes, intensity, distance_km, created_at, updated_at) VALUES (?, $day, 'RUN', 30, 'EASY', 0.05, now(), now())")

        jdbc.update("INSERT INTO body_profile (user_id, height_cm, birth_year, sex, activity, updated_at) VALUES (?, 178, 1988, 'UNSAID', 'SITTING', now())", id)
        refused("INSERT INTO body_profile (user_id, height_cm, birth_year, sex, activity, updated_at) VALUES (?, 178, 1988, 'MALE', 'SITTING', now())")
        jdbc.update("DELETE FROM body_profile WHERE user_id = ?", id)
        refused("INSERT INTO body_profile (user_id, height_cm, birth_year, sex, activity, updated_at) VALUES (?, 119, 1988, 'MALE', 'SITTING', now())")
        refused("INSERT INTO body_profile (user_id, height_cm, birth_year, sex, activity, updated_at) VALUES (?, 178, 1988, 'OTHER', 'SITTING', now())")
        refused("INSERT INTO body_profile (user_id, height_cm, birth_year, sex, activity, updated_at) VALUES (?, 178, 1988, 'MALE', 'ATHLETE', now())")

        for (sql in listOf(
            "INSERT INTO manual_weigh_in (calendar_date, weight_kg, entered_at) VALUES ('2026-12-01', 80, now())",
            "INSERT INTO manual_workout (workout_date, kind, minutes, intensity, created_at, updated_at) VALUES ('2026-12-01', 'RUN', 30, 'EASY', now(), now())",
            "INSERT INTO body_profile (height_cm, birth_year, sex, activity, updated_at) VALUES (178, 1988, 'MALE', 'SITTING', now())",
        )) {
            assertThatThrownBy { jdbc.update(sql) }.describedAs("no user_id default (ADR 0019 U19.2): $sql").isInstanceOf(DataIntegrityViolationException::class.java)
        }

        jdbc.update("DELETE FROM app_user WHERE id = ?", id)
        for (table in listOf("manual_weigh_in", "manual_workout", "body_profile")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM $table", Long::class.java)).describedAs("$table after the user is deleted").isZero()
        }
    }

    @Test
    fun `row-level security shows the app role only the rows of the user in scope and refuses a write for another user`() {
        val jdbc = jdbcAt(null)
        val a = user(jdbc, "rls-a")
        val b = user(jdbc, "rls-b")
        jdbc.update("INSERT INTO manual_weigh_in (user_id, calendar_date, weight_kg, entered_at) VALUES (?, '2026-12-05', 80, now())", b)
        jdbc.update(
            "INSERT INTO manual_workout (user_id, workout_date, kind, minutes, intensity, created_at, updated_at) VALUES (?, '2026-12-05', 'RUN', 30, 'EASY', now(), now())", b,
        )
        jdbc.update("INSERT INTO body_profile (user_id, height_cm, birth_year, sex, activity, updated_at) VALUES (?, 178, 1988, 'MALE', 'SITTING', now())", b)

        fun <T> asApp(scope: Long?, block: (Connection) -> T): T = checkNotNull(
            jdbc.execute(
                ConnectionCallback<T> { c ->
                    c.createStatement().use { it.execute("SET ROLE garmincoach_app") }
                    if (scope != null) {
                        c.prepareStatement("SELECT set_config('garmincoach.user_id', ?, false)").use { st ->
                            st.setString(1, scope.toString())
                            st.execute()
                        }
                    }
                    try {
                        block(c)
                    } finally {
                        c.createStatement().use { it.execute("RESET ROLE") }
                    }
                },
            ),
        )
        fun count(c: Connection, table: String): Long = c.createStatement().use { s ->
            s.executeQuery("SELECT count(*) FROM $table").use { rs -> rs.next(); rs.getLong(1) }
        }

        for (table in listOf("manual_weigh_in", "manual_workout", "body_profile")) {
            assertThat(asApp(null) { count(it, table) }).describedAs("$table without a scope").isZero()
            assertThat(asApp(a) { count(it, table) }).describedAs("$table in A's scope").isZero()
            assertThat(asApp(b) { count(it, table) }).describedAs("$table in B's scope").isEqualTo(1L)
        }
        assertThatThrownBy {
            asApp(a) { c ->
                c.createStatement().use { it.execute("INSERT INTO body_profile (user_id, height_cm, birth_year, sex, activity, updated_at) VALUES ($b, 170, 1990, 'MALE', 'SITTING', now())") }
            }
        }.hasStackTraceContaining("row-level security")
    }
}
