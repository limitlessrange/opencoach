package dev.garmincoach.app.persistence

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import dev.garmincoach.app.support.TestPostgres

/** Runs V1, inserts data the way the old code left it, then applies V2 and checks the backfill. */
class ActivityDetailStatusMigrationTest {

    @Test
    fun `V2 backfills detail_status from detail_synced_at and recreates the pending index`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            fun flyway(target: String) = Flyway.configure().dataSource(dataSource).target(target).load()

            flyway("1").migrate()
            val jdbc = JdbcTemplate(dataSource)
            for ((id, detailSyncedAt) in listOf(1 to "now()", 2 to "NULL")) {
                jdbc.execute(
                    """
                    INSERT INTO activity (activity_id, summary_raw, summary_synced_at, detail_synced_at)
                    VALUES ($id, '{}', now(), $detailSyncedAt)
                    """.trimIndent(),
                )
            }

            flyway("2").migrate()

            val statuses = jdbc.queryForList("SELECT activity_id || ':' || detail_status FROM activity ORDER BY activity_id", String::class.java)
            assertThat(statuses).containsExactly("1:DONE", "2:PENDING")
            assertThat(jdbc.queryForObject("SELECT sum(detail_attempts) FROM activity", Int::class.java)).isZero()
            val index = jdbc.queryForObject("SELECT indexdef FROM pg_indexes WHERE indexname = 'activity_pending_idx'", String::class.java)
            assertThat(index).contains("detail_status = 'PENDING'")
        }
    }
}
