package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.math.BigDecimal

/**
 * V54 (ADR 0037 C1) from a V53 database: `weight_entry.body_water_pct` is a nullable column, filled from `raw ->> 'bodyWater'` only where that is a JSON
 * number (an absent key, a JSON null and a string stay null), and `raw` is untouched. Runs as the database owner.
 */
class WeightBodyWaterMigrationTest {

    @Test
    fun `V54 backfills body_water_pct from a numeric raw bodyWater and leaves an absent, null and string one null`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("53").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val user = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('person', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        fun row(minute: Int, raw: String) = jdbc.update(
            "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) " +
                "VALUES (?, '2026-12-01T07:00:00Z'::timestamptz + make_interval(mins => ?), '2026-12-01', 84.0, CAST(? AS jsonb), now())",
            user, minute, raw,
        )
        row(0, """{"weight":84000.0,"bodyWater":55.2}""")
        row(1, """{"weight":84000.0}""")
        row(2, """{"weight":84000.0,"bodyWater":null}""")
        row(3, """{"weight":84000.0,"bodyWater":"55.2"}""")
        row(4, """{"weight":84000.0,"bodyWater":57}""")

        Flyway.configure().dataSource(dataSource).load().migrate()

        val byMinute = jdbc.query(
            "SELECT extract(minute FROM timestamp_gmt)::int AS m, body_water_pct, raw ->> 'bodyWater' AS raw_water FROM weight_entry ORDER BY m",
        ) { rs, _ -> Triple(rs.getInt("m"), rs.getBigDecimal("body_water_pct"), rs.getString("raw_water")) }
        assertThat(byMinute.map { it.first }).containsExactly(0, 1, 2, 3, 4)
        assertThat(byMinute[0].second).isEqualByComparingTo(BigDecimal("55.2"))
        assertThat(byMinute[1].second).describedAs("no bodyWater key").isNull()
        assertThat(byMinute[2].second).describedAs("JSON null").isNull()
        assertThat(byMinute[3].second).describedAs("a string is not a measurement").isNull()
        assertThat(byMinute[4].second).isEqualByComparingTo(BigDecimal("57"))
        assertThat(byMinute[3].third).describedAs("raw keeps the untouched value").isEqualTo("55.2")
        assertThat(
            jdbc.queryForObject(
                "SELECT is_nullable FROM information_schema.columns WHERE table_name = 'weight_entry' AND column_name = 'body_water_pct'", String::class.java,
            ),
        ).isEqualTo("YES")
    }
}
