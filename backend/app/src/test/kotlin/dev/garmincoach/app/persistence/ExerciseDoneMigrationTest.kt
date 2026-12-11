package dev.garmincoach.app.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import dev.garmincoach.app.support.TestPostgres

/** ADR 0016 section 3: V11 on a database that already holds V10 data. */
class ExerciseDoneMigrationTest {

    @Test
    fun `V11 adds exercise_done with the ADR columns, a default of false and the natural key, and leaves earlier data alone`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            Flyway.configure().dataSource(dataSource).target("10").load().migrate()
            val jdbc = JdbcTemplate(dataSource)
            jdbc.update("INSERT INTO strength_advice_state (advice_id, state, decided_at) VALUES ('keep', 'DONE', now())")

            Flyway.configure().dataSource(dataSource).target("11").load().migrate()

            assertThat(
                jdbc.queryForList(
                    "SELECT column_name || ':' || data_type || ':' || is_nullable FROM information_schema.columns WHERE table_name = 'exercise_done' ORDER BY ordinal_position",
                    String::class.java,
                ),
            ).containsExactly(
                "calendar_date:date:NO", "exercise_id:text:NO", "part:text:NO", "created_journal:boolean:NO",
                "created_at:timestamp with time zone:NO",
            )
            jdbc.update("INSERT INTO exercise_done (calendar_date, exercise_id, part, created_at) VALUES ('2026-11-23', 'Pyramid', 'lower-back', now())")
            assertThat(jdbc.queryForObject("SELECT created_journal FROM exercise_done", Boolean::class.java)).isFalse()
            assertThatThrownBy {
                jdbc.update("INSERT INTO exercise_done (calendar_date, exercise_id, part, created_at) VALUES ('2026-11-23', 'Pyramid', 'lower-back', now())")
            }.isInstanceOf(DataIntegrityViolationException::class.java)
            // the same exercise for another part or another day is a different row
            jdbc.update("INSERT INTO exercise_done (calendar_date, exercise_id, part, created_at) VALUES ('2026-11-23', 'Pyramid', 'abs', now())")
            jdbc.update("INSERT INTO exercise_done (calendar_date, exercise_id, part, created_at) VALUES ('2026-11-24', 'Pyramid', 'lower-back', now())")
            assertThat(jdbc.queryForObject("SELECT count(*) FROM exercise_done", Int::class.java)).isEqualTo(3)
            assertThat(jdbc.queryForObject("SELECT count(*) FROM strength_advice_state", Int::class.java)).isEqualTo(1)
        }
    }
}
