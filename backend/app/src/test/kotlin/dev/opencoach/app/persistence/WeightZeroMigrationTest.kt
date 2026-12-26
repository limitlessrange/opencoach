package dev.opencoach.app.persistence

import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/** V69 (ADR 0048 R42) from a V68 database: a stored 0 for fat, muscle or water becomes null, everything else stays. Runs as the database owner. */
class WeightZeroMigrationTest {

    @Test
    fun `V69 turns a zero body measurement into not measured, one value at a time, and keeps the weight, the raw JSON and real values`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("68").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val user = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('person', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        fun row(minute: Int, fat: Double?, muscle: Double?, water: Double?) = jdbc.update(
            "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, body_fat_pct, muscle_mass, body_water_pct, raw, synced_at) " +
                "VALUES (?, '2026-12-01T07:00:00Z'::timestamptz + make_interval(mins => ?), '2026-12-01', 84.0, ?, ?, ?, '{\"bodyFat\":0.0}'::jsonb, now())",
            user, minute, fat, muscle, water,
        )
        row(0, 0.0, 0.0, 0.0)
        row(1, 19.8, 38900.0, 55.2)
        row(2, 0.0, 38900.0, null)
        row(3, null, null, null)

        Flyway.configure().dataSource(dataSource).load().migrate()

        val rows = jdbc.query(
            "SELECT weight_kg, body_fat_pct, muscle_mass, body_water_pct, raw ->> 'bodyFat' AS raw_fat FROM weight_entry ORDER BY timestamp_gmt",
        ) { rs, _ -> (1..4).map { rs.getBigDecimal(it)?.toDouble() } to rs.getString("raw_fat") }
        assertThat(rows.map { it.first }).containsExactly(
            listOf(84.0, null, null, null),
            listOf(84.0, 19.8, 38900.0, 55.2),
            listOf(84.0, null, 38900.0, null),
            listOf(84.0, null, null, null),
        )
        assertThat(rows.map { it.second }).containsOnly("0.0")
    }
}
