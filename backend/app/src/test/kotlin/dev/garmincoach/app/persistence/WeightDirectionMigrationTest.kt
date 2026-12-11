package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.math.BigDecimal

/**
 * ADR 0022 F23: V35 on a database that already holds V34 data. Every existing person keeps their target exactly: LOSE with the pace they
 * had, or HOLD when the pace was 0; a day computed before keeps what it showed (LOSE with the person's pace when it had a deficit, else
 * HOLD); a new row starts not chosen with pace 0; the table refuses a direction and pace that do not go together.
 */
class WeightDirectionMigrationTest {

    private fun user(jdbc: JdbcTemplate, name: String): Long = checkNotNull(
        jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name),
    )

    private fun profile(jdbc: JdbcTemplate, user: Long, pace: BigDecimal) =
        jdbc.update("INSERT INTO coach_profile (user_id, weight_pace_kg_per_week, updated_at) VALUES (?, ?, now())", user, pace)

    private fun day(jdbc: JdbcTemplate, user: Long, date: String, deficit: BigDecimal?) = jdbc.update(
        "INSERT INTO food_target_day (user_id, calendar_date, target_kcal, source, computed_at, deficit_kcal) VALUES (?, ?::date, 2000, 'GARMIN', now(), ?)",
        user, date, deficit,
    )

    @Test
    fun `V35 keeps every existing target - LOSE with the stored pace, HOLD at pace 0 - and backfills the days`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("34").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val losing = user(jdbc, "losing")
        val holding = user(jdbc, "holding")
        val slow = user(jdbc, "slow")
        val noProfile = user(jdbc, "no-profile")
        profile(jdbc, losing, BigDecimal("0.50"))
        profile(jdbc, holding, BigDecimal("0.00"))
        profile(jdbc, slow, BigDecimal("0.75"))
        day(jdbc, losing, "2026-11-29", BigDecimal("550"))
        day(jdbc, holding, "2026-11-29", BigDecimal("0"))
        day(jdbc, slow, "2026-11-29", BigDecimal("660"))
        day(jdbc, noProfile, "2026-11-29", BigDecimal("550"))
        day(jdbc, noProfile, "2026-11-28", null)
        // goal reached: the old formula stored deficit 0 for a person who was losing
        day(jdbc, losing, "2026-11-28", BigDecimal("0"))
        day(jdbc, slow, "2026-11-28", BigDecimal("0"))
        day(jdbc, noProfile, "2026-11-27", BigDecimal("0"))
        day(jdbc, holding, "2026-11-28", BigDecimal("0"))

        Flyway.configure().dataSource(dataSource).target("35").load().migrate()

        fun directionOf(user: Long) = jdbc.queryForMap("SELECT weight_direction, weight_pace_kg_per_week FROM coach_profile WHERE user_id = ?", user)
        assertThat(directionOf(losing)).containsEntry("weight_direction", "LOSE").containsEntry("weight_pace_kg_per_week", BigDecimal("0.50"))
        assertThat(directionOf(holding)).containsEntry("weight_direction", "HOLD").containsEntry("weight_pace_kg_per_week", BigDecimal("0.00"))
        assertThat(directionOf(slow)).containsEntry("weight_direction", "LOSE").containsEntry("weight_pace_kg_per_week", BigDecimal("0.75"))

        fun dayOf(user: Long, date: String) = jdbc.queryForMap(
            "SELECT direction, pace_kg_per_week, surplus_kcal, pace_cap FROM food_target_day WHERE user_id = ? AND calendar_date = ?::date", user, date,
        )
        assertThat(dayOf(losing, "2026-11-29")).containsEntry("direction", "LOSE").containsEntry("pace_kg_per_week", BigDecimal("0.50")).containsEntry("surplus_kcal", 0).containsEntry("pace_cap", null)
        assertThat(dayOf(holding, "2026-11-29")).containsEntry("direction", "HOLD").containsEntry("pace_kg_per_week", BigDecimal("0.00")).containsEntry("surplus_kcal", 0)
        assertThat(dayOf(slow, "2026-11-29")).containsEntry("direction", "LOSE").containsEntry("pace_kg_per_week", BigDecimal("0.75"))
        assertThat(dayOf(noProfile, "2026-11-29")).describedAs("a deficit without a profile row was the default pace").containsEntry("direction", "LOSE").containsEntry("pace_kg_per_week", BigDecimal("0.50"))
        assertThat(dayOf(losing, "2026-11-28")).describedAs("goal reached stays LOSE with the pace").containsEntry("direction", "LOSE").containsEntry("pace_kg_per_week", BigDecimal("0.50")).containsEntry("surplus_kcal", 0)
        assertThat(dayOf(slow, "2026-11-28")).containsEntry("direction", "LOSE").containsEntry("pace_kg_per_week", BigDecimal("0.75"))
        assertThat(dayOf(noProfile, "2026-11-27")).describedAs("no profile row: default pace 0.5 > 0, goal reached stays LOSE").containsEntry("direction", "LOSE").containsEntry("pace_kg_per_week", BigDecimal("0.50"))
        assertThat(dayOf(holding, "2026-11-28")).describedAs("pace 0 is HOLD").containsEntry("direction", "HOLD").containsEntry("pace_kg_per_week", BigDecimal("0.00"))
        assertThat(dayOf(noProfile, "2026-11-28")).describedAs("a day without a target is left alone").containsEntry("direction", null).containsEntry("surplus_kcal", null)
    }

    @Test
    fun `after V35 a new row starts not chosen with pace 0, and the table refuses pairs that do not go together`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val person = user(jdbc, "new-person")

        jdbc.update("INSERT INTO coach_profile (user_id, updated_at) VALUES (?, now())", person)

        assertThat(jdbc.queryForMap("SELECT weight_direction, weight_pace_kg_per_week FROM coach_profile WHERE user_id = ?", person))
            .containsEntry("weight_direction", null).containsEntry("weight_pace_kg_per_week", BigDecimal("0.00"))
        // CAST: a bare null parameter has no type for Postgres. `null` is the direction not chosen.
        val update = "UPDATE coach_profile SET weight_direction = CAST(? AS text), weight_pace_kg_per_week = ? WHERE user_id = ?"
        val accepted = listOf("LOSE" to "0.00", "HOLD" to "0.50", "GAIN" to "0.75", "GAIN" to "0.00", "BULK" to "0.50", null to "0.25", null to "0.50", null to "0.75").filter { (direction, pace) ->
            runCatching { jdbc.update(update, direction, BigDecimal(pace), person) }.exceptionOrNull() !is DataIntegrityViolationException
        }
        assertThat(accepted).describedAs("pairs the table accepted").isEmpty()
        for ((direction, pace) in listOf("LOSE" to "0.75", "HOLD" to "0.00", "GAIN" to "0.25", "GAIN" to "0.50", null to "0.00")) {
            jdbc.update(update, direction, BigDecimal(pace), person)
        }
        assertThatThrownBy {
            jdbc.update("INSERT INTO food_target_day (user_id, calendar_date, source, computed_at, direction) VALUES (?, '2026-12-01', 'GARMIN', now(), 'BULK')", person)
        }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy {
            jdbc.update("INSERT INTO food_target_day (user_id, calendar_date, source, computed_at, pace_cap) VALUES (?, '2026-12-01', 'GARMIN', now(), 'OTHER')", person)
        }.isInstanceOf(DataIntegrityViolationException::class.java)
    }
}
