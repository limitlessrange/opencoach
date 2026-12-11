package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.app.support.testUser
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

/** V44 (ADR 0027 N4): `activity.first_synced_at`, a nullable timestamptz with no default and no backfill (as V9 for sleep). */
@PersistenceTest
class ActivityFirstSyncedMigrationTest @Autowired constructor(private val jdbc: JdbcTemplate) {
    @Test
    fun `the activity table gains a nullable first_synced_at without a backfill`() {
        val column = jdbc.queryForMap(
            "SELECT data_type, is_nullable, column_default FROM information_schema.columns WHERE table_name = 'activity' AND column_name = 'first_synced_at'",
        )
        assertThat(column["data_type"]).isEqualTo("timestamp with time zone")
        assertThat(column["is_nullable"]).isEqualTo("YES")
        assertThat(column["column_default"]).describedAs("no default: a row written without it has no first arrival").isNull()

        jdbc.update(
            "INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at) VALUES (?, 9001, '{}'::jsonb, now())",
            testUser().value,
        )
        assertThat(jdbc.queryForObject("SELECT first_synced_at FROM activity WHERE activity_id = 9001", java.sql.Timestamp::class.java)).isNull()
    }
}
