package dev.opencoach.app.persistence

import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.DATA_TABLES
import dev.opencoach.app.support.TestPostgres
import dev.opencoach.app.support.rowsPerTable
import dev.opencoach.app.support.seedEveryDataTable
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/**
 * ADR 0019 U1: V13 on the three states a V12 database can be in. Existing rows become the owner's (the lowest user id);
 * a database with data but no user first gets the placeholder owner; an empty database only changes its structure.
 * Everything here runs as the database owner (no row-level security).
 */
@Tag("guard")
class MultiUserMigrationTest {

    private fun migratedTo12(): Pair<DriverManagerDataSource, JdbcTemplate> {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("12").load().migrate()
        return dataSource to JdbcTemplate(dataSource)
    }

    private fun migrateToLatest(dataSource: DriverManagerDataSource) = Flyway.configure().dataSource(dataSource).load().migrate()

    private fun users(jdbc: JdbcTemplate) =
        jdbc.queryForList("SELECT id || ':' || username || ':' || password_hash || ':' || role || ':' || must_change_password FROM app_user ORDER BY id", String::class.java)

    @Test
    fun `(a) with an admin, every row of all 28 tables becomes the admin's and no placeholder is added`() {
        val (dataSource, jdbc) = migratedTo12()
        val admin = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('alex', '\$2a\$12\$hash', 'ADMIN', now()) RETURNING id",
                Long::class.java,
            ),
        )
        jdbc.seedEveryDataTable(userId = null)

        migrateToLatest(dataSource)

        assertThat(jdbc.rowsPerTable(admin)).isEqualTo(DATA_TABLES.associateWith { listOf(1L, 1L) })
        assertThat(users(jdbc)).containsExactly("$admin:alex:\$2a\$12\$hash:ADMIN:false")
        // The body log keeps its tag to the (same user's) activity through the rebuilt foreign key.
        assertThat(jdbc.queryForObject("SELECT rating_tag_activity_id FROM body_log", Long::class.java)).isEqualTo(1L)
    }

    @Test
    fun `(b) without a user but with rows, a placeholder owner is created first and owns every row`() {
        val (dataSource, jdbc) = migratedTo12()
        jdbc.seedEveryDataTable(userId = null)

        migrateToLatest(dataSource)

        val owner = checkNotNull(jdbc.queryForObject("SELECT min(id) FROM app_user", Long::class.java))
        assertThat(users(jdbc)).containsExactly("$owner:owner:!:ADMIN:false")
        assertThat(jdbc.rowsPerTable(owner)).isEqualTo(DATA_TABLES.associateWith { listOf(1L, 1L) })
    }

    @Test
    fun `(b) one row in any single table is enough for the placeholder`() {
        val (dataSource, jdbc) = migratedTo12()
        jdbc.update("INSERT INTO exercise_done (calendar_date, exercise_id, part, created_at) VALUES ('2026-11-16', 'x', 'neck', now())")

        migrateToLatest(dataSource)

        assertThat(users(jdbc)).singleElement().asString().endsWith(":owner:!:ADMIN:false")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM exercise_done WHERE user_id = (SELECT min(id) FROM app_user)", Long::class.java)).isEqualTo(1L)
    }

    @Test
    fun `(c) an empty database gets the structure only, no user`() {
        val (dataSource, jdbc) = migratedTo12()

        migrateToLatest(dataSource)

        assertThat(users(jdbc)).isEmpty()
        assertThat(jdbc.rowsPerTable(1)).isEqualTo(DATA_TABLES.associateWith { listOf(0L, 0L) })
        val userIdColumns = jdbc.queryForList(
            "SELECT table_name FROM information_schema.columns WHERE table_schema = 'public' AND column_name = 'user_id' " +
                "AND is_nullable = 'NO' AND table_name NOT IN ('auth_session', 'second_factor', 'recovery_code') ORDER BY table_name",
            String::class.java,
        )
        assertThat(userIdColumns).containsExactlyInAnyOrderElementsOf(ALL_DATA_TABLES)
        // A user created afterwards can own rows at once (the structure is complete, not just the column).
        val user = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('first', 'h', 'ADMIN', now()) RETURNING id",
                Long::class.java,
            ),
        )
        jdbc.seedEveryDataTable(user)
        assertThat(jdbc.rowsPerTable(user)).isEqualTo(DATA_TABLES.associateWith { listOf(1L, 1L) })
    }
}
