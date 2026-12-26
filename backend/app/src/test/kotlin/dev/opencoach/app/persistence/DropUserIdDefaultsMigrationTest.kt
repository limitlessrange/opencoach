package dev.opencoach.app.persistence

import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.DATA_TABLES
import dev.opencoach.app.support.TestPostgres
import dev.opencoach.app.support.rowsPerTable
import dev.opencoach.app.support.seedEveryDataTable
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.SingleConnectionDataSource

/**
 * ADR 0019 U19.2 (Z3): V38 drops the U15 staging default on `user_id` from a V37 database that holds rows. The rows keep
 * their user; afterwards an insert that leaves `user_id` out fails on NOT NULL even with `garmincoach.user_id` set, and
 * one that names it works. Runs as the database owner (no row-level security).
 */
@Tag("guard")
class DropUserIdDefaultsMigrationTest {

    private fun defaults(jdbc: JdbcTemplate): Map<String, String?> = jdbc.query(
        "SELECT table_name, column_default FROM information_schema.columns WHERE table_schema = 'public' AND column_name = 'user_id'",
    ) { rs, _ -> rs.getString("table_name") to rs.getString("column_default") }.toMap()

    @Test
    fun `V38 removes every user_id default, keeps the rows and their user, and an insert must name its user afterwards`() {
        val postgres = TestPostgres.newDatabase()
        // One connection: the setting the old default reads stays in place across statements.
        val connection = SingleConnectionDataSource(postgres.url, postgres.user, postgres.secret, true)
        try {
            Flyway.configure().dataSource(connection).target("37").load().migrate()
            val jdbc = JdbcTemplate(connection)
            val user = checkNotNull(
                jdbc.queryForObject(
                    "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('owner', '!', 'ADMIN', now()) RETURNING id",
                    Long::class.java,
                ),
            )
            assertThat(defaults(jdbc).filterValues { it != null }.keys).describedAs("V37: the 28 tables of V13 have the staging default")
                .containsExactlyInAnyOrderElementsOf(DATA_TABLES)
            jdbc.seedEveryDataTable(user)
            // Before V38 an insert that leaves user_id out still took it from the setting.
            jdbc.execute("SELECT set_config('garmincoach.user_id', '$user', false)")
            jdbc.update("INSERT INTO sync_run (trigger, status, started_at) VALUES ('MANUAL', 'FAILED', now())")

            Flyway.configure().dataSource(connection).load().migrate()

            val after = defaults(jdbc)
            assertThat(after.keys).containsExactlyInAnyOrderElementsOf(ALL_DATA_TABLES + "auth_session" + "second_factor" + "recovery_code")
            assertThat(after.filterValues { it != null }).describedAs("user_id columns with a default after V38").isEmpty()
            assertThat(jdbc.rowsPerTable(user)).isEqualTo(
                DATA_TABLES.associateWith { if (it == "sync_run") listOf(2L, 2L) else listOf(1L, 1L) },
            )
            assertThat(jdbc.queryForObject("SELECT current_setting('garmincoach.user_id')", String::class.java)).isEqualTo("$user")
            assertThatThrownBy { jdbc.update("INSERT INTO sync_run (trigger, status, started_at) VALUES ('MANUAL', 'FAILED', now())") }
                .isInstanceOf(DataIntegrityViolationException::class.java)
                .hasMessageContaining("user_id")
            jdbc.update("INSERT INTO sync_run (user_id, trigger, status, started_at) VALUES (?, 'MANUAL', 'FAILED', now())", user)
            assertThat(jdbc.queryForObject("SELECT count(*) FROM sync_run WHERE user_id = ?", Long::class.java, user)).isEqualTo(3L)
        } finally {
            connection.destroy()
        }
    }
}
