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
 * V46 (ADR 0033 sections 2.1, 8, ruling E25) from a V45 database: users who chose a password, or have a row in any user table (a Garmin
 * connection, a coach profile, or only a check-in while mid admin-reset), become completed (EXISTING) with every function on; a user still on
 * the initial password without data gets nothing. Runs as the database owner.
 */
class OnboardingFunctionsMigrationTest {

    @Test
    fun `V46 completes existing users with all functions on and leaves an untouched invited user without rows`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("45").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        fun user(name: String, mustChangePassword: Boolean): Long = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at, must_change_password) VALUES (?, 'h', 'USER', now(), ?) RETURNING id",
                Long::class.java, name, mustChangePassword,
            ),
        )
        val chosePassword = user("chose-password", false)
        val withKey = user("initial-with-key", true)
        val withProfile = user("initial-with-profile", true)
        val untouched = user("initial-untouched", true)
        // E25: an admin reset puts an existing user back on an initial password; only a check-in row says they used the app.
        val midReset = user("reset-with-checkin", true)
        // E25 refinement: logged in once, never chose a password, sent one feedback: bookkeeping rows only, so not an existing user.
        val sessionOnly = user("initial-with-session", true)
        jdbc.update(
            "INSERT INTO auth_session (user_id, token_sha256, client, created_at, last_used_at, expires_at) VALUES (?, repeat('a', 64), 'WEB', now(), now(), now() + interval '1 day')",
            sessionOnly,
        )
        jdbc.update("INSERT INTO feedback (user_id, id, created_at) VALUES (?, gen_random_uuid(), now())", sessionOnly)
        jdbc.update("INSERT INTO garmin_connection (user_id) VALUES (?)", withKey)
        jdbc.update("INSERT INTO coach_profile (user_id, updated_at) VALUES (?, now())", withProfile)
        jdbc.update(
            "INSERT INTO morning_checkin (user_id, calendar_date, energy, created_at, updated_at) VALUES (?, '2026-11-16', 3, now(), now())", midReset,
        )

        Flyway.configure().dataSource(dataSource).load().migrate()

        for (id in listOf(chosePassword, withKey, withProfile, midReset)) {
            val onboarding = jdbc.queryForMap("SELECT step, garmin_answer, completed_at, completed_via FROM user_onboarding WHERE user_id = ?", id)
            assertThat(onboarding["step"]).isEqualTo("COACH")
            assertThat(onboarding["garmin_answer"]).isNull()
            assertThat(onboarding["completed_at"]).isNotNull()
            assertThat(onboarding["completed_via"]).isEqualTo("EXISTING")
            val functions = jdbc.queryForMap(
                "SELECT week_on, food_on, weight_on, week_chosen, food_chosen, weight_chosen, defaults_from FROM user_functions WHERE user_id = ?", id,
            )
            assertThat(listOf(functions["week_on"], functions["food_on"], functions["weight_on"])).containsOnly(true)
            assertThat(listOf(functions["week_chosen"], functions["food_chosen"], functions["weight_chosen"])).containsOnly(false)
            assertThat(functions["defaults_from"]).isEqualTo("EXISTING")
        }
        for (table in listOf("user_onboarding", "user_functions")) {
            for ((who, id) in listOf("untouched" to untouched, "session-only" to sessionOnly)) {
                assertThat(jdbc.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, id))
                    .describedAs("$table of the $who invited user").isZero()
            }
        }
    }

    @Test
    fun `the checks keep completed_at and completed_via together and the step and defaults inside the ADR values`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val id = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('checks', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )

        assertThatThrownBy {
            jdbc.update("INSERT INTO user_onboarding (user_id, step, completed_at, updated_at) VALUES (?, 'COACH', now(), now())", id)
        }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy {
            jdbc.update("INSERT INTO user_onboarding (user_id, step, updated_at) VALUES (?, 'DONE', now())", id)
        }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy {
            jdbc.update(
                "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at) VALUES (?, true, true, true, 'GUESS', now(), now())",
                id,
            )
        }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy {
            jdbc.update("INSERT INTO user_onboarding (step, updated_at) VALUES ('WELCOME', now())")
        }.describedAs("no user_id default (ADR 0019 U19.2)").isInstanceOf(DataIntegrityViolationException::class.java)
    }
}
