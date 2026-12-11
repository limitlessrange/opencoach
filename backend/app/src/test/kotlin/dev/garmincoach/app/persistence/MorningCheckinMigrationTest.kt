package dev.garmincoach.app.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import dev.garmincoach.app.support.TestPostgres

/** ADR 0008 section 3: V6 applied on top of V5, with its CHECK constraints. */
class MorningCheckinMigrationTest {

    private fun insert(jdbc: JdbcTemplate, energy: Int = 3, soreness: Int = 3, areas: String = "{}") = jdbc.update(
        """
        INSERT INTO morning_checkin (calendar_date, energy, soreness, areas, created_at, updated_at)
        VALUES ('2026-11-20', ?, ?, ?::text[], now(), now())
        """.trimIndent(),
        energy, soreness, areas,
    )

    @Test
    fun `V6 creates morning_checkin without a raw column and its CHECK constraints reject bad values`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            Flyway.configure().dataSource(dataSource).target("5").load().migrate()
            val jdbc = JdbcTemplate(dataSource)
            val exists = "SELECT to_regclass('public.morning_checkin') IS NOT NULL"
            assertThat(jdbc.queryForObject(exists, Boolean::class.java)).describedAs("table before V6").isFalse()

            Flyway.configure().dataSource(dataSource).target("6").load().migrate()

            assertThat(jdbc.queryForObject(exists, Boolean::class.java)).isTrue()
            val columns = jdbc.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_name = 'morning_checkin' ORDER BY ordinal_position",
                String::class.java,
            )
            assertThat(columns).containsExactly("calendar_date", "energy", "soreness", "areas", "created_at", "updated_at")

            assertThat(insert(jdbc, energy = 1, soreness = 5, areas = "{NECK,ANKLES_FEET}")).isEqualTo(1)
            jdbc.update("DELETE FROM morning_checkin")
            assertThatThrownBy { insert(jdbc, energy = 0) }.isInstanceOf(DataIntegrityViolationException::class.java)
            assertThatThrownBy { insert(jdbc, energy = 6) }.isInstanceOf(DataIntegrityViolationException::class.java)
            assertThatThrownBy { insert(jdbc, soreness = 0) }.isInstanceOf(DataIntegrityViolationException::class.java)
            assertThatThrownBy { insert(jdbc, areas = "{NECK,TAIL}") }.isInstanceOf(DataIntegrityViolationException::class.java)
            assertThat(jdbc.queryForObject("SELECT count(*) FROM morning_checkin", Int::class.java)).isZero()
        }
    }
}
