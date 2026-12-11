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
 * V50 (ADR 0034 section 9) from a V49 database: every existing user, whatever the V46 backfill gave them, gets Energie OFF and not chosen (health
 * consent is explicit), the other switches stay as they were; the checks of `energy_settings` and `user_display` hold. Runs as the database owner.
 * The row-level security, grant and user-first key of the two new tables are asserted for every data table by `MultiUserSchemaTest`.
 */
class EnergyFunctionMigrationTest {

    @Test
    fun `V50 gives existing users Energie off and not chosen, and keeps their other switches`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("45").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val existing = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at, must_change_password) VALUES ('existing', 'h', 'USER', now(), false) RETURNING id",
                Long::class.java,
            ),
        )
        Flyway.configure().dataSource(dataSource).target("49").load().migrate()
        // V46 backfilled the existing user with every function on; one more row with a choice made, to see that V50 touches nothing of it.
        val chosen = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('chosen', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        jdbc.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, week_chosen, food_chosen, defaults_from, fixed_at, updated_at) " +
                "VALUES (?, true, false, true, false, true, 'PLAIN', now(), now())",
            chosen,
        )

        Flyway.configure().dataSource(dataSource).load().migrate()

        for (id in listOf(existing, chosen)) {
            val row = jdbc.queryForMap("SELECT energy_on, energy_chosen FROM user_functions WHERE user_id = ?", id)
            assertThat(listOf(row["energy_on"], row["energy_chosen"])).describedAs("user $id").containsExactly(false, false)
        }
        val keep = jdbc.queryForMap("SELECT week_on, food_on, weight_on, week_chosen, food_chosen, weight_chosen FROM user_functions WHERE user_id = ?", chosen)
        assertThat(keep.values).containsExactly(true, false, true, false, true, false)
        val old = jdbc.queryForMap("SELECT week_on, food_on, weight_on, defaults_from FROM user_functions WHERE user_id = ?", existing)
        assertThat(old.values).containsExactly(true, true, true, "EXISTING")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_settings", Long::class.java)).describedAs("nobody has a consent").isZero()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_display", Long::class.java)).isZero()
    }

    @Test
    fun `the checks keep the consent pair together, the threshold on 5 to 60 in steps of 5 and the start screen inside TODAY or ENERGY`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val id = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('energy-checks', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        fun settings(version: String?, at: String?, threshold: Int) =
            jdbc.update(
                "INSERT INTO energy_settings (user_id, consent_version, consent_at, threshold, updated_at) VALUES (?, ?, ?::timestamptz, ?, now())",
                id, version, at, threshold,
            )

        assertThatThrownBy { settings("energie-1", null, 25) }.describedAs("version without moment").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { settings(null, "2026-12-06T10:00:00Z", 25) }.describedAs("moment without version").isInstanceOf(DataIntegrityViolationException::class.java)
        for (bad in listOf(0, 4, 7, 26, 61, 65, -5)) {
            assertThatThrownBy { settings(null, null, bad) }.describedAs("threshold $bad").isInstanceOf(DataIntegrityViolationException::class.java)
        }
        assertThatThrownBy {
            jdbc.update("INSERT INTO user_display (user_id, start_screen, updated_at) VALUES (?, 'WEEK', now())", id)
        }.describedAs("start screen").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy {
            jdbc.update("INSERT INTO energy_settings (updated_at) VALUES (now())")
        }.describedAs("no user_id default (ADR 0019 U19.2)").isInstanceOf(DataIntegrityViolationException::class.java)

        assertThat(settings(null, null, 25)).isEqualTo(1)
        jdbc.update("DELETE FROM energy_settings WHERE user_id = ?", id)
        assertThat(settings("energie-1", "2026-12-06T10:00:00Z", 60)).isEqualTo(1)
        jdbc.update("DELETE FROM energy_settings WHERE user_id = ?", id)
        assertThat(jdbc.update("INSERT INTO energy_settings (user_id, updated_at) VALUES (?, now())", id)).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT threshold FROM energy_settings WHERE user_id = ?", Int::class.java, id)).describedAs("default").isEqualTo(25)
        assertThat(jdbc.update("INSERT INTO user_display (user_id, updated_at) VALUES (?, now())", id)).isEqualTo(1)
        val display = jdbc.queryForMap("SELECT large_text, start_screen FROM user_display WHERE user_id = ?", id)
        assertThat(display.values).describedAs("defaults").containsExactly(false, "TODAY")
        jdbc.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at) VALUES (?, true, true, true, 'PLAIN', now(), now())", id,
        )
        val functions = jdbc.queryForMap("SELECT energy_on, energy_chosen FROM user_functions WHERE user_id = ?", id)
        assertThat(functions.values).describedAs("a row written without the new columns").containsExactly(false, false)
    }
}
