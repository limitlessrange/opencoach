package dev.garmincoach.app.persistence

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import dev.garmincoach.app.support.TestPostgres

/** V5 (ADR 0005 phase 1): the table, its primary key and the idempotent insert, applied on top of V4. */
class DailyProgressMigrationTest {

    @Test
    fun `V5 creates daily_progress with a (calendar_date, observed_at) key where a duplicate insert is a no-op`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            Flyway.configure().dataSource(dataSource).target("4").load().migrate()
            val jdbc = JdbcTemplate(dataSource)
            assertThat(tableExists(jdbc)).describedAs("table before V5").isFalse()

            Flyway.configure().dataSource(dataSource).target("5").load().migrate()

            assertThat(tableExists(jdbc)).isTrue()
            val columns = jdbc.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_name = 'daily_progress' ORDER BY ordinal_position",
                String::class.java,
            )
            assertThat(columns).containsExactly(
                "calendar_date", "observed_at", "steps", "intensity_moderate", "intensity_vigorous",
                "stress_avg", "body_battery_charged", "body_battery_drained",
            )
            val key = jdbc.queryForList(
                """
                SELECT a.attname FROM pg_index i JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = ANY(i.indkey)
                WHERE i.indrelid = 'daily_progress'::regclass AND i.indisprimary ORDER BY a.attnum
                """.trimIndent(),
                String::class.java,
            )
            assertThat(key).containsExactly("calendar_date", "observed_at")

            val insert = """
                INSERT INTO daily_progress (calendar_date, observed_at, steps) VALUES ('2026-11-18', '2026-11-18T10:00:00Z', ?)
                ON CONFLICT (calendar_date, observed_at) DO NOTHING
            """.trimIndent()
            assertThat(jdbc.update(insert, 1)).isEqualTo(1)
            assertThat(jdbc.update(insert, 2)).isZero()
            assertThat(jdbc.queryForObject("SELECT steps FROM daily_progress", Int::class.java)).isEqualTo(1)
        }
    }

    private fun tableExists(jdbc: JdbcTemplate) =
        jdbc.queryForObject("SELECT to_regclass('public.daily_progress') IS NOT NULL", Boolean::class.java) == true
}
