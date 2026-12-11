package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/** V48 (ADR 0027 N6) from a V47 database with note rows: one nullable column, no default, no backfill, the rows untouched. */
class CoachNoteFeelAskMigrationTest {
    @Test
    fun `V48 adds a nullable feel_ask_activity_id without a backfill`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("47").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val user = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('note-owner', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        jdbc.update(
            "INSERT INTO coach_daily_note (user_id, note_date, part_of_day, status, text, written_at) VALUES (?, '2026-12-05', 'MORNING', 'READY', 'Rustig aan.', now())", user,
        )
        jdbc.update(
            "INSERT INTO coach_daily_note (user_id, note_date, part_of_day, status, text, written_at) VALUES (?, '2026-12-05', 'AFTERNOON', 'FAILED', NULL, now())", user,
        )
        val columnsBefore = jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name = 'coach_daily_note'", String::class.java)

        Flyway.configure().dataSource(dataSource).load().migrate()

        val column = jdbc.queryForMap(
            "SELECT data_type, is_nullable, column_default FROM information_schema.columns WHERE table_name = 'coach_daily_note' AND column_name = 'feel_ask_activity_id'",
        )
        assertThat(column["data_type"]).isEqualTo("bigint")
        assertThat(column["is_nullable"]).isEqualTo("YES")
        assertThat(column["column_default"]).describedAs("no default").isNull()
        val columnsAfter = jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name = 'coach_daily_note'", String::class.java)
        assertThat(columnsAfter).describedAs("only that column is added").containsExactlyInAnyOrderElementsOf(columnsBefore + "feel_ask_activity_id")
        assertThat(jdbc.queryForList("SELECT feel_ask_activity_id FROM coach_daily_note WHERE user_id = ?", Long::class.javaObjectType, user))
            .describedAs("the existing notes asked nothing").containsExactly(null, null)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM coach_daily_note WHERE user_id = ?", Long::class.java, user)).isEqualTo(2L)
    }
}
