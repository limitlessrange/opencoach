package dev.garmincoach.app.persistence

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import dev.garmincoach.app.support.TestPostgres

/** ADR 0015 section 2: V10 on a database that already holds activities. */
class StrengthMigrationTest {

    @Test
    fun `V10 sets existing activities whose file is DONE or still coming to PENDING and those that never will to NONE`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            Flyway.configure().dataSource(dataSource).target("9").load().migrate()
            val jdbc = JdbcTemplate(dataSource)
            listOf("PENDING", "DONE", "UNAVAILABLE", "FAILED").forEachIndexed { i, status ->
                jdbc.update(
                    "INSERT INTO activity (activity_id, summary_raw, summary_synced_at, file_status) VALUES (?, '{}', now(), ?)",
                    i + 1L, status,
                )
            }

            Flyway.configure().dataSource(dataSource).target("10").load().migrate()

            assertThat(
                jdbc.queryForList("SELECT activity_id || ':' || file_status || ':' || strength_status FROM activity ORDER BY activity_id", String::class.java),
            ).containsExactly("1:PENDING:PENDING", "2:DONE:PENDING", "3:UNAVAILABLE:NONE", "4:FAILED:NONE")
            assertThat(
                jdbc.queryForList(
                    "SELECT table_name FROM information_schema.tables WHERE table_name LIKE 'strength\\_%' ORDER BY table_name",
                    String::class.java,
                ),
            ).containsExactly("strength_advice_state", "strength_exercise_setting", "strength_set", "strength_workout_step")
            // The CHECK constraints are in place.
            org.assertj.core.api.Assertions.assertThatThrownBy {
                jdbc.update("UPDATE activity SET strength_status = 'NOPE' WHERE activity_id = 1")
            }.isInstanceOf(org.springframework.dao.DataIntegrityViolationException::class.java)
            org.assertj.core.api.Assertions.assertThatThrownBy {
                jdbc.update("INSERT INTO strength_advice_state (advice_id, state, decided_at) VALUES ('x', 'MAYBE', now())")
            }.isInstanceOf(org.springframework.dao.DataIntegrityViolationException::class.java)
        }
    }
}
