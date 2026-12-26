package dev.opencoach.app.persistence

import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/**
 * V65 (ADR 0046 section 2.3 and 2.4) on a V64 database that has people and routes: everyone who exists gets `routes = true` and keeps their routes,
 * the status OFF is allowed (and nothing else new), `route_trimmed` starts false, and a person added afterwards has no row.
 */
class RouteSettingsMigrationTest {

    private val postgres = TestPostgres.newDatabase()
    private val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
    private val jdbc = JdbcTemplate(dataSource)

    private fun user(name: String): Long = checkNotNull(
        jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name),
    )

    @Test
    fun `V65 gives every existing person routes on, keeps their routes, allows OFF and starts route_trimmed false`() {
        Flyway.configure().dataSource(dataSource).target("64").load().migrate()
        val anna = user("anna")
        val bert = user("bert")
        jdbc.update("INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at, route_status) VALUES (?, 5, '{}', now(), 'DONE')", anna)
        jdbc.update("INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon) VALUES (?, 5, 0, now(), 52.0, 5.0)", anna)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_tables WHERE tablename = 'route_settings'", Int::class.java)).isZero()

        Flyway.configure().dataSource(dataSource).load().migrate()

        val rows = jdbc.queryForList("SELECT user_id, routes FROM route_settings")
        assertThat(rows.map { it["user_id"] }).describedAs("anna and bert, who existed").containsExactlyInAnyOrder(anna, bert)
        assertThat(rows.map { it["routes"] }).containsOnly(true)
        assertThat(jdbc.queryForObject("SELECT route_status FROM activity WHERE user_id = ?", String::class.java, anna)).isEqualTo("DONE")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point WHERE user_id = ?", Int::class.java, anna)).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT route_trimmed FROM activity WHERE user_id = ?", Boolean::class.java, anna)).isFalse()

        jdbc.update("UPDATE activity SET route_status = 'OFF' WHERE user_id = ?", anna)
        assertThatThrownBy { jdbc.update("UPDATE activity SET route_status = 'MAYBE' WHERE user_id = ?", anna) }.isInstanceOf(DataIntegrityViolationException::class.java)

        val cara = user("cara")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM route_settings WHERE user_id = ?", Int::class.java, cara)).describedAs("a new person has no row: off").isZero()
    }

    @Test
    fun `the table has row-level security for the app role, the person's own rows only, and goes with the person`() {
        Flyway.configure().dataSource(dataSource).load().migrate()
        val anna = user("anna")
        jdbc.update("INSERT INTO route_settings (user_id, routes, updated_at) VALUES (?, true, now())", anna)

        assertThat(jdbc.queryForObject("SELECT relrowsecurity FROM pg_class WHERE relname = 'route_settings'", Boolean::class.java)).isTrue()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_policies WHERE tablename = 'route_settings'", Int::class.java)).isEqualTo(1)
        for (privilege in listOf("SELECT", "INSERT", "UPDATE", "DELETE")) {
            assertThat(jdbc.queryForObject("SELECT has_table_privilege('garmincoach_app', 'route_settings', '$privilege')", Boolean::class.java)).describedAs(privilege).isTrue()
        }

        jdbc.update("DELETE FROM app_user WHERE id = ?", anna)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM route_settings WHERE user_id = ?", Int::class.java, anna)).isZero()
    }
}
