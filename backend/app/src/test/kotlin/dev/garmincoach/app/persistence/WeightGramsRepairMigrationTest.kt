package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.math.BigDecimal

/** V19 (spec deviation D8): weigh-ins stored in grams become kilograms, rows in kilograms stay. */
class WeightGramsRepairMigrationTest {

    @Test
    fun `V19 converts gram rows to kilograms and leaves kilogram rows and muscle mass alone`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            Flyway.configure().dataSource(dataSource).target("18").load().migrate()
            val jdbc = JdbcTemplate(dataSource)
            val user = checkNotNull(
                jdbc.queryForObject(
                    "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('weigher', 'h', 'USER', now()) RETURNING id",
                    Long::class.java,
                ),
            )
            fun insert(minute: Int, weight: String) = jdbc.update(
                "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, muscle_mass, raw, synced_at) " +
                    "VALUES (?, '2026-11-12T06:00:00Z'::timestamptz + (? * interval '1 minute'), '2026-11-12', ?::numeric, 39000, '{}'::jsonb, now())",
                user, minute, weight,
            )
            insert(0, "93209")
            insert(1, "99779.5")
            insert(2, "84.3")

            Flyway.configure().dataSource(dataSource).target("19").load().migrate()

            val kg = jdbc.queryForList("SELECT weight_kg FROM weight_entry ORDER BY timestamp_gmt", BigDecimal::class.java)
            assertThat(kg[0]).isEqualByComparingTo("93.209")
            assertThat(kg[1]).isEqualByComparingTo("99.7795")
            assertThat(kg[2]).isEqualByComparingTo("84.3")
            assertThat(jdbc.queryForList("SELECT muscle_mass FROM weight_entry", BigDecimal::class.java)).allSatisfy { assertThat(it).isEqualByComparingTo("39000") }

            // Idempotent: running the statement again changes nothing.
            jdbc.update("UPDATE weight_entry SET weight_kg = weight_kg / 1000 WHERE weight_kg > 500")
            assertThat(jdbc.queryForList("SELECT weight_kg FROM weight_entry ORDER BY timestamp_gmt", BigDecimal::class.java)[0]).isEqualByComparingTo("93.209")
        }
    }
}
