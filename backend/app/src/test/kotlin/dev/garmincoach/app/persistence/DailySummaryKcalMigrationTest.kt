package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.math.BigDecimal

/** V20 (ADR 0022 section 4): Garmin's burned calories become columns, old rows are backfilled from `raw`, never failing on odd JSON. */
class DailySummaryKcalMigrationTest {

    @Test
    fun `V20 backfills the three kcal columns from raw and leaves null for a missing, null or non-numeric value`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            Flyway.configure().dataSource(dataSource).target("19").load().migrate()
            val jdbc = JdbcTemplate(dataSource)
            val user = checkNotNull(
                jdbc.queryForObject(
                    "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('eater', 'h', 'USER', now()) RETURNING id",
                    Long::class.java,
                ),
            )
            fun summary(date: String, raw: String) = jdbc.update(
                "INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) VALUES (?, ?::date, ?::jsonb, now())", user, date, raw,
            )
            summary("2026-11-10", """{"calendarDate":"2026-11-10","calories":{"burnedResting":1750,"burnedActive":640,"burnedTotal":2390}}""")
            summary("2026-11-11", """{"calendarDate":"2026-11-11","calories":{"burnedTotal":2100.5}}""")
            summary("2026-11-12", """{"calendarDate":"2026-11-12","calories":{"burnedResting":null,"burnedActive":"lots","burnedTotal":[1]}}""")
            summary("2026-11-13", """{"calendarDate":"2026-11-13","calories":"none"}""")
            summary("2026-11-14", """{"calendarDate":"2026-11-14"}""")

            Flyway.configure().dataSource(dataSource).target("20").load().migrate()

            fun kcal(date: String): List<BigDecimal?> = jdbc.queryForMap(
                "SELECT total_kcal, active_kcal, bmr_kcal FROM daily_summary WHERE calendar_date = ?::date", date,
            ).values.map { it as BigDecimal? }
            assertThat(kcal("2026-11-10").map { it?.toInt() }).containsExactly(2390, 640, 1750)
            assertThat(kcal("2026-11-11")[0]).isEqualByComparingTo("2100.5")
            assertThat(kcal("2026-11-11").drop(1)).containsOnlyNulls()
            listOf("2026-11-12", "2026-11-13", "2026-11-14").forEach { assertThat(kcal(it)).describedAs(it).containsOnlyNulls() }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_summary", Int::class.java)).isEqualTo(5)
        }
    }
}
