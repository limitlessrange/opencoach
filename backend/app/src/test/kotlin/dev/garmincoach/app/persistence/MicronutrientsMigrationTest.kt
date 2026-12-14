package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/**
 * V56 (ADR 0041 section 4) on a real Postgres, from a V55 database that already holds an entry: `food_entry.micros` is a nullable jsonb
 * column, an existing row stays NULL, and a stored value must be a JSON object.
 */
class MicronutrientsMigrationTest {

    private fun migratedTo55(): Pair<DriverManagerDataSource, JdbcTemplate> {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("55").load().migrate()
        return dataSource to JdbcTemplate(dataSource)
    }

    private fun user(jdbc: JdbcTemplate): Long = checkNotNull(
        jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('micro', 'h', 'USER', now()) RETURNING id", Long::class.java),
    )

    private fun insert(jdbc: JdbcTemplate, user: Long, micros: String) = jdbc.update(
        "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, micros, created_at, updated_at) " +
            "VALUES (?, '2026-12-01', 'DINNER', 'ESTIMATE', 'Zalm', 125, 'g', 260, $micros, now(), now())",
        user,
    )

    @Test
    fun `V56 adds a nullable jsonb micros column and an entry that existed before keeps NULL`() {
        val (dataSource, jdbc) = migratedTo55()
        val user = user(jdbc)
        jdbc.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, created_at, updated_at) " +
                "VALUES (?, '2026-12-01', 'DINNER', 'QUICK', 'Oud', 1, 'serving', 100, now(), now())",
            user,
        )

        Flyway.configure().dataSource(dataSource).load().migrate()

        val column = jdbc.queryForMap("SELECT data_type, is_nullable FROM information_schema.columns WHERE table_name = 'food_entry' AND column_name = 'micros'")
        assertThat(column["data_type"]).isEqualTo("jsonb")
        assertThat(column["is_nullable"]).isEqualTo("YES")
        assertThat(jdbc.queryForObject("SELECT micros IS NULL FROM food_entry WHERE name = 'Oud'", Boolean::class.java)).isTrue()
    }

    @Test
    fun `the micros column takes NULL or an object and refuses an array, a number, a string and a JSON null scalar`() {
        val (dataSource, jdbc) = migratedTo55()
        val user = user(jdbc)
        Flyway.configure().dataSource(dataSource).load().migrate()

        assertThat(insert(jdbc, user, "NULL")).isEqualTo(1)
        assertThat(insert(jdbc, user, """'{"vitaminC": 120, "salt": 0.2}'::jsonb""")).isEqualTo(1)
        for (bad in listOf("'[1]'::jsonb", "'5'::jsonb", "'\"x\"'::jsonb", "'null'::jsonb", "'true'::jsonb")) {
            assertThatThrownBy { insert(jdbc, user, bad) }.describedAs(bad).isInstanceOf(DataIntegrityViolationException::class.java)
        }
    }

    @Test
    fun `the migration changes no row level security of food_entry`() {
        val (dataSource, jdbc) = migratedTo55()
        fun policies() = jdbc.queryForList("SELECT policyname, cmd, qual FROM pg_policies WHERE tablename = 'food_entry' ORDER BY policyname")

        val before = policies()
        Flyway.configure().dataSource(dataSource).load().migrate()

        assertThat(policies()).isEqualTo(before)
        assertThat(before).isNotEmpty()
    }
}
