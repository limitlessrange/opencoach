package dev.opencoach.app.persistence

import dev.opencoach.app.OpenCoachApplication
import dev.opencoach.app.scope.ScopedDataSource
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.security.CheckState
import dev.opencoach.app.security.LoginRoleCheck
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.jdbc.core.ConnectionCallback
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.sql.SQLException
import javax.sql.DataSource

private const val LOGIN = "gc_login_e2e"
private const val SECRET = "login-role-e2e-Secret-7c41"

/**
 * ADR 0019 U19.1 (Z2) end to end: the whole app started on a real database, with and without
 * `garmincoach.db.app.username`/`password` (the env vars `GARMINCOACH_DB_APP_*`). With the login role the pool logs in
 * as that role, and SQL injected on an app connection that leaves the app role (role reset, a switch to the owner,
 * session authorization) cannot read another user's rows. Without it everything is as before: the pool logs in as the
 * owner, still runs as `garmincoach_app`, and one WARN says RLS is no injection boundary.
 *
 * Roles are cluster-wide: the login role made here is dropped again afterwards.
 */
@ExtendWith(OutputCaptureExtension::class)
class AppLoginRoleEndToEndTest {

    private val db: TestDatabase = TestPostgres.newDatabase()
    private val owner = JdbcTemplate(DriverManagerDataSource(db.url, db.user, db.secret))

    @AfterEach
    fun dropLoginRole() {
        if (owner.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname = ?", Long::class.java, LOGIN) == 1L) {
            owner.execute("DROP OWNED BY $LOGIN") // the CONNECT grant on this database
            owner.execute("DROP ROLE $LOGIN")
        }
    }

    private fun start(vararg extra: String): ConfigurableApplicationContext =
        SpringApplicationBuilder(OpenCoachApplication::class.java)
            .web(WebApplicationType.NONE)
            .run(
                "--spring.datasource.url=${db.url}",
                "--spring.datasource.username=${db.user}",
                "--spring.datasource.password=${db.secret}",
                "--garmincoach.sync.enabled=false",
                "--garmincoach.sync.run-on-startup=false",
                "--garmincoach.scheduling.enabled=false",
                "--garmincoach.garmin.base-url=http://127.0.0.1:9",
                *extra,
            )

    /** Two users with one day each, written by the owner (it bypasses row-level security). Returns (a, b). */
    private fun seedTwoUsers(): Pair<Long, Long> {
        val ids = listOf("anna", "bert").map { name ->
            checkNotNull(
                owner.queryForObject(
                    "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, '!', 'USER', now()) RETURNING id",
                    Long::class.java,
                    name,
                ),
            )
        }
        ids.forEachIndexed { i, id ->
            owner.update("INSERT INTO daily_summary (user_id, calendar_date, steps, raw, synced_at) VALUES (?, '2026-11-16', ?, '{}', now())", id, 1000 + i)
        }
        return ids[0] to ids[1]
    }

    /**
     * On one app connection as [user]: runs [injected] (what an injection could append), then reads every `user_id` of
     * `daily_summary`. Null when the read itself is refused.
     */
    private fun readAfter(app: DataSource, user: Long, injected: String): Set<Long>? = UserScope.run(user) {
        app.connection.use { connection ->
            connection.createStatement().use { statement ->
                try {
                    statement.execute(injected)
                } catch (refused: SQLException) {
                    // The injected switch itself was refused: the connection stays where it was.
                    assertThat(refused.sqlState).describedAs("$injected: ${refused.message}").isIn(INSUFFICIENT_PRIVILEGE, INVALID_PARAMETER)
                }
                try {
                    statement.executeQuery("SELECT user_id FROM daily_summary").use { rs ->
                        generateSequence { if (rs.next()) rs.getLong(1) else null }.toSet()
                    }
                } catch (refused: SQLException) {
                    assertThat(refused.sqlState).describedAs("read after $injected").isEqualTo(INSUFFICIENT_PRIVILEGE)
                    null
                } finally {
                    // Back to the app role before the connection returns to the pool (the next checkout sets it anyway).
                    statement.execute("RESET ROLE; SET ROLE ${ScopedDataSource.APP_ROLE}")
                }
            }
        }
    }

    @Test
    fun `with the login role the pool logs in as it, and an injected role switch cannot read another user's rows`(output: CapturedOutput) {
        start("--garmincoach.db.app.username=$LOGIN", "--garmincoach.db.app.password=$SECRET").use { context ->
            val app = context.getBean(DataSource::class.java)
            val jdbc = JdbcTemplate(app)
            assertThat(jdbc.queryForMap("SELECT session_user AS login, current_user AS role"))
                .isEqualTo(mapOf("login" to LOGIN, "role" to ScopedDataSource.APP_ROLE))
            // The page's production path (ADR 0046 section 1.5): the real login role on the real pool is fine.
            assertThat(LoginRoleCheck(JdbcLoginRolePrivileges(JdbcTemplate(app))).state()).isEqualTo(CheckState.OK)
            val (anna, bert) = seedTwoUsers()

            // Positive control: anna's own row is readable on the same kind of connection.
            assertThat(readAfter(app, anna, "SELECT 1")).containsExactly(anna)
            for (injected in listOf(
                "RESET ROLE",
                "SET ROLE ${db.user}",
                "SET ROLE NONE",
                "SET SESSION AUTHORIZATION ${db.user}",
                "RESET SESSION AUTHORIZATION",
                "SELECT set_config('role', '${db.user}', false)",
            )) {
                val readable = readAfter(app, anna, injected) ?: emptySet() // null: the read itself was refused
                assertThat(readable).describedAs("after $injected").doesNotContain(bert)
            }
            // A switch back to the app role is still only anna's rows.
            assertThat(readAfter(app, anna, "RESET ROLE; SET ROLE ${ScopedDataSource.APP_ROLE}")).containsExactly(anna)

            // The role is a plain LOGIN role, member of the app role only, without inheriting its privileges.
            assertThat(owner.queryForMap(
                "SELECT rolcanlogin, rolsuper, rolbypassrls, rolinherit, rolcreaterole, rolcreatedb, rolreplication FROM pg_roles WHERE rolname = ?",
                LOGIN,
            )).isEqualTo(
                mapOf(
                    "rolcanlogin" to true, "rolsuper" to false, "rolbypassrls" to false, "rolinherit" to false,
                    "rolcreaterole" to false, "rolcreatedb" to false, "rolreplication" to false,
                ),
            )
            assertThat(owner.execute(ConnectionCallback { AppLoginRoleCallback.memberships(it, LOGIN) }))
                .containsExactly("${ScopedDataSource.APP_ROLE}:inherit=false,set=true,admin=false")
        }
        assertThat(output.all).contains("The app pool connects as the database login role $LOGIN")
        assertThat(output.all).doesNotContain(SECRET).doesNotContain("OPENCOACH_DB_APP_USERNAME is not set")
    }

    /**
     * ADR 0019 U19.6, accepted residual: `garmincoach.user_id` is a setting any role may change, so SQL injected on an
     * app connection can still re-scope it to another user, login role or not. The login role takes the owner's rights
     * away, not this; parameterised SQL and the U14 hygiene test keep injection out. If this ever stops holding (an
     * unforgeable scope), this test fails and the ADR should be updated.
     */
    @Test
    fun `documented limit (U19_6) - an injected set_config of garmincoach_user_id re-scopes the connection, also on the login role`() {
        start("--garmincoach.db.app.username=$LOGIN", "--garmincoach.db.app.password=$SECRET").use { context ->
            val app = context.getBean(DataSource::class.java)
            val (anna, bert) = seedTwoUsers()

            assertThat(readAfter(app, anna, "SELECT 1")).containsExactly(anna)
            assertThat(readAfter(app, anna, "SELECT set_config('garmincoach.user_id', '$bert', false)"))
                .describedAs("the accepted residual of U19.6").containsExactly(bert)
        }
    }

    @Test
    fun `without the login role everything is as before, the pool logs in as the owner, with one WARN`(output: CapturedOutput) {
        start().use { context ->
            val jdbc = JdbcTemplate(context.getBean(DataSource::class.java))
            assertThat(jdbc.queryForMap("SELECT session_user AS login, current_user AS role"))
                .isEqualTo(mapOf("login" to db.user, "role" to ScopedDataSource.APP_ROLE))
            assertThat(LoginRoleCheck(JdbcLoginRolePrivileges(jdbc)).state()).isEqualTo(CheckState.ACT)
            val (anna, _) = seedTwoUsers()
            assertThat(UserScope.run(anna) { jdbc.queryForList("SELECT user_id FROM daily_summary", Long::class.java) }).containsExactly(anna)
        }
        assertThat(output.all).contains("OPENCOACH_DB_APP_USERNAME is not set: the app connects as the database owner")
        // The WARN says what the login role takes away (U19.1), and does not claim RLS becomes an injection boundary.
        assertThat(output.all).contains("COPY ... PROGRAM").doesNotContain("injection boundary")
        assertThat(owner.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname = ?", Long::class.java, LOGIN)).isZero()
    }

    private companion object {
        const val INSUFFICIENT_PRIVILEGE = "42501"
        const val INVALID_PARAMETER = "22023"
    }
}
