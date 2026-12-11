package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/**
 * ADR 0022 F25.3 (D80 R-1): V37 on a database that holds V36 notification settings. A stored weekly reminder on a fixed day
 * becomes a weigh plan of that day (a profile row is made when there is none, reading like the defaults); every other stored
 * combination (every two weeks, any day, off, the computed default) carries nothing over; `weigh_day` is gone.
 */
class WeighDaysMigrationTest {

    private fun user(jdbc: JdbcTemplate, name: String): Long = checkNotNull(
        jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name),
    )

    private fun settings(jdbc: JdbcTemplate, user: Long, cadence: String?, day: Int?) = jdbc.update(
        "INSERT INTO notification_settings (user_id, weigh_cadence, weigh_day, language, updated_at) VALUES (?, ?, ?, 'en', now())",
        user, cadence, day,
    )

    @Test
    fun `V37 turns a weekly reminder on a fixed day into a one-day weigh plan and carries nothing else over`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("36").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val sundayNoProfile = user(jdbc, "sunday")
        val wednesdayWithProfile = user(jdbc, "wednesday")
        val biweekly = user(jdbc, "biweekly")
        val anyDay = user(jdbc, "any-day")
        val off = user(jdbc, "off")
        val computed = user(jdbc, "computed")
        val nothingStored = user(jdbc, "nothing")
        settings(jdbc, sundayNoProfile, "WEEKLY", 7)
        settings(jdbc, wednesdayWithProfile, "WEEKLY", 3)
        jdbc.update(
            "INSERT INTO coach_profile (user_id, goal_text, weight_direction, weight_pace_kg_per_week, language, updated_at) VALUES (?, 'sterker', 'LOSE', 0.5, 'en', now())",
            wednesdayWithProfile,
        )
        settings(jdbc, biweekly, "BIWEEKLY", 2)
        settings(jdbc, anyDay, "WEEKLY", 0)
        settings(jdbc, off, "OFF", 5)
        settings(jdbc, computed, null, 7)

        Flyway.configure().dataSource(dataSource).target("37").load().migrate()

        fun plan(user: Long) = jdbc.queryForList("SELECT weigh_days::text FROM coach_profile WHERE user_id = ?", String::class.java, user)
        assertThat(plan(sundayNoProfile)).containsExactly("{7}")
        assertThat(jdbc.queryForMap("SELECT enabled, goal_text, language, weight_direction, meal_slots::text AS slots FROM coach_profile WHERE user_id = ?", sundayNoProfile))
            .describedAs("the new row reads like a missing one").containsEntry("enabled", false).containsEntry("goal_text", "")
            .containsEntry("language", "nl").containsEntry("weight_direction", null).containsEntry("slots", "{DINNER}")
        assertThat(plan(wednesdayWithProfile)).containsExactly("{3}")
        assertThat(jdbc.queryForMap("SELECT goal_text, weight_direction FROM coach_profile WHERE user_id = ?", wednesdayWithProfile))
            .describedAs("the rest of the profile is untouched").containsEntry("goal_text", "sterker").containsEntry("weight_direction", "LOSE")
        for (user in listOf(biweekly, anyDay, off, computed, nothingStored)) {
            assertThat(plan(user)).describedAs("user $user: no profile row is made").isEmpty()
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = 'notification_settings' AND column_name = 'weigh_day'", Long::class.java))
            .describedAs("weigh_day is retired").isZero()
        assertThat(jdbc.queryForObject("SELECT weigh_cadence FROM notification_settings WHERE user_id = ?", String::class.java, sundayNoProfile))
            .describedAs("the cadence stays: T2 on, now in plan mode").isEqualTo("WEEKLY")
        val fresh = user(jdbc, "fresh")
        jdbc.update("INSERT INTO coach_profile (user_id, updated_at) VALUES (?, now())", fresh)
        assertThat(plan(fresh)).describedAs("a new row has no plan").containsExactly("{}")
    }
}
