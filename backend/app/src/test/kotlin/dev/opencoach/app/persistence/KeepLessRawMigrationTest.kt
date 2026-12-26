package dev.opencoach.app.persistence

import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/**
 * V64 (ADR 0046 section 2.2) on a V62 database that has data (V63 is another branch's): the two sleep columns are filled from `raw`, `raw` and
 * `activity.summary_raw` lose NOT NULL where they have it, and the migration itself clears nothing.
 */
class KeepLessRawMigrationTest {

    private val postgres = TestPostgres.newDatabase()
    private val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
    private val jdbc = JdbcTemplate(dataSource)

    private fun user(name: String): Long = checkNotNull(
        jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name),
    )

    @Test
    fun `V64 on a filled V62 fills the sleep columns from raw, keeps every raw value and drops NOT NULL on the 13 columns`() {
        Flyway.configure().dataSource(dataSource).target("62").load().migrate()
        val id = user("before")
        jdbc.update(
            "INSERT INTO sleep (user_id, calendar_date, raw, synced_at) VALUES (?, '2026-03-01', '{\"sleepScoreFeedback\":\"POSITIVE_RECOVERING\",\"sleepScoreInsight\":\"NONE\"}', now())", id,
        )
        jdbc.update("INSERT INTO sleep (user_id, calendar_date, raw, synced_at) VALUES (?, '2026-03-02', '{}', now())", id)
        jdbc.update("INSERT INTO sleep (user_id, calendar_date, raw, synced_at) VALUES (?, '2015-01-01', '{\"sleepScoreFeedback\":\"NEGATIVE_LONG_BUT_NOT_ENOUGH_DEEP\"}', now())", id)
        jdbc.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) VALUES (?, '2015-01-01', '{\"a\":1}', now())", id)
        jdbc.update("INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at) VALUES (?, 5, '{\"a\":1}', now())", id)

        Flyway.configure().dataSource(dataSource).load().migrate()

        fun sleep(date: String, column: String) = jdbc.queryForObject("SELECT $column FROM sleep WHERE user_id = ? AND calendar_date = ?::date", String::class.java, id, date)
        assertThat(sleep("2026-03-01", "score_feedback")).isEqualTo("POSITIVE_RECOVERING")
        assertThat(sleep("2026-03-01", "score_insight")).isEqualTo("NONE")
        assertThat(sleep("2026-03-02", "score_feedback")).describedAs("not in raw").isNull()
        assertThat(sleep("2015-01-01", "score_feedback")).describedAs("an old row too").isEqualTo("NEGATIVE_LONG_BUT_NOT_ENOUGH_DEEP")
        assertThat(sleep("2015-01-01", "score_insight")).isNull()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sleep WHERE user_id = ? AND raw IS NOT NULL", Long::class.java, id)).describedAs("V64 clears nothing").isEqualTo(3)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_summary WHERE user_id = ? AND raw IS NOT NULL", Long::class.java, id)).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity WHERE user_id = ? AND summary_raw IS NOT NULL", Long::class.java, id)).isEqualTo(1)

        val nullable = jdbc.queryForList(
            "SELECT table_name || '.' || column_name FROM information_schema.columns WHERE table_schema = 'public' AND is_nullable = 'YES' AND " +
                "((column_name = 'raw' AND table_name = ANY (?)) OR (table_name = 'activity' AND column_name IN ('summary_raw', 'detail_raw')))",
            String::class.java, RAW_TABLES.toTypedArray(),
        )
        assertThat(nullable).containsExactlyInAnyOrder(*(RAW_TABLES.map { "$it.raw" } + listOf("activity.summary_raw", "activity.detail_raw")).toTypedArray())
        for (table in listOf("food_product", "mealie_recipe")) {
            assertThat(
                jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns WHERE table_name = ? AND column_name = 'raw'", String::class.java, table),
            ).describedAs("$table is not personal Garmin data and keeps its NOT NULL").isEqualTo("NO")
        }
    }

    @Test
    fun `a cleared row can be written and read after V64`() {
        Flyway.configure().dataSource(dataSource).load().migrate()
        val id = user("after")

        jdbc.update("INSERT INTO sleep (user_id, calendar_date, raw, synced_at) VALUES (?, '2026-03-01', NULL, now())", id)
        jdbc.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) VALUES (?, '2026-03-01', NULL, now())", id)
        jdbc.update("INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at) VALUES (?, 5, NULL, now())", id)

        assertThat(jdbc.queryForObject("SELECT count(*) FROM sleep WHERE user_id = ? AND raw IS NULL", Long::class.java, id)).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity WHERE user_id = ? AND summary_raw IS NULL", Long::class.java, id)).isEqualTo(1)
    }

    private companion object {
        /** The 12 tables whose `raw` loses NOT NULL (food_entry's already had none), plus [food_entry]: every table of ADR 0046 section 2.2 with a `raw`. */
        val RAW_TABLES = listOf(
            "daily_summary", "sleep", "hrv", "body_battery", "stress", "vo2_max", "daily_heart_rate", "fitness_age",
            "heart_rate_zones", "weight_entry", "weight_goal", "garmin_food_day", "food_entry",
        )
    }
}
