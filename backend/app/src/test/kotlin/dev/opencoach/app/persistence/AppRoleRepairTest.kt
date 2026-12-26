package dev.opencoach.app.persistence

import dev.opencoach.app.OpenCoachApplication
import dev.opencoach.app.scope.ScopedDataSource
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

private const val APP_ROLE = ScopedDataSource.APP_ROLE
private const val PARKED = "garmincoach_app_parked"

/**
 * ADR 0019 U16: a fully migrated database whose cluster has no app role (a `pg_dump` restored into a new cluster: roles
 * are not in the dump, and V13 never runs again) still starts. The Flyway `afterMigrate` callback creates the role and
 * its grants as the owner on every start, so the pool runs as `garmincoach_app` and data endpoints answer. That works
 * for a superuser owner and for an owner login that only has CREATEROLE (it must grant itself the role WITH SET).
 *
 * Roles are cluster-wide and the test container holds many databases (tests of one JVM run one at a time), so the
 * existing role is parked under another name for these tests and put back afterwards, as in [FreshClusterStartupTest].
 */
class AppRoleRepairTest {

    private fun roleExists(jdbc: JdbcTemplate, name: String) =
        jdbc.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname = ?", Long::class.java, name) == 1L

    /** Runs [block] while the cluster has no `garmincoach_app`; afterwards the original role is back. */
    private fun withoutAppRole(admin: JdbcTemplate, block: () -> Unit) {
        val parked = roleExists(admin, APP_ROLE)
        if (parked) admin.execute("ALTER ROLE $APP_ROLE RENAME TO $PARKED")
        try {
            assertThat(roleExists(admin, APP_ROLE)).isFalse()
            block()
        } finally {
            if (parked) admin.execute("ALTER ROLE $PARKED RENAME TO $APP_ROLE")
        }
    }

    /** One owner with one day of data, written as the table owner (it bypasses row-level security). */
    private fun seedOwnerDay(owner: JdbcTemplate) {
        val id = checkNotNull(
            owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('owner', '!', 'ADMIN', now()) RETURNING id",
                Long::class.java,
            ),
        )
        owner.update("INSERT INTO daily_summary (user_id, calendar_date, steps, raw, synced_at) VALUES (?, '2026-11-16', 4321, '{}', now())", id)
    }

    /** Starts the whole app (web on a free port) on the database and checks it serves the owner's data as the app role. */
    private fun startAndReadDays(url: String, user: String, secret: String) {
        SpringApplicationBuilder(OpenCoachApplication::class.java).run(
            "--server.port=0",
            "--server.address=127.0.0.1",
            "--spring.datasource.url=$url",
            "--spring.datasource.username=$user",
            "--spring.datasource.password=$secret",
            "--garmincoach.sync.enabled=false",
            "--garmincoach.sync.run-on-startup=false",
            "--garmincoach.scheduling.enabled=false",
            "--garmincoach.garmin.base-url=http://127.0.0.1:9",
        ).use { context ->
            val app = context.getBean(JdbcTemplate::class.java)
            assertThat(app.queryForObject("SELECT current_user", String::class.java)).isEqualTo(APP_ROLE)

            val port = context.environment.getRequiredProperty("local.server.port")
            val response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/api/days")).GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertThat(response.statusCode()).isEqualTo(200)
            assertThat(response.body()).contains("4321")
        }
    }

    @Test
    fun `a migrated database in a cluster without the app role gets the role back at startup and serves data as that role`() {
        val db = TestPostgres.newDatabase()
        val admin = JdbcTemplate(DriverManagerDataSource(db.url, db.user, db.secret))
        Flyway.configure().dataSource(db.url, db.user, db.secret).load().migrate()
        seedOwnerDay(admin)

        withoutAppRole(admin) {
            try {
                startAndReadDays(db.url, db.user, db.secret)

                // Nothing granted on Flyway's own history, also after the repair.
                assertThat(admin.queryForObject("SELECT has_table_privilege(?, 'flyway_schema_history', 'SELECT')", Boolean::class.java, APP_ROLE))
                    .isFalse()
            } finally {
                if (roleExists(admin, APP_ROLE)) {
                    // Only this database holds privileges of the role created here.
                    admin.execute("DROP OWNED BY $APP_ROLE")
                    admin.execute("DROP ROLE $APP_ROLE")
                }
            }
        }
    }

    @Test
    fun `an owner login with only CREATEROLE grants itself the recreated role and starts as that role`() {
        val db = TestPostgres.newDatabase()
        val admin = JdbcTemplate(DriverManagerDataSource(db.url, db.user, db.secret))
        val login = "garmincoach_createrole_owner"
        val secret = "createrole-owner-test-only"
        val database = "role_repair_createrole"
        val url = db.url.substringBeforeLast('/') + "/" + database
        val superuserOnIt = JdbcTemplate(DriverManagerDataSource(url, db.user, db.secret))

        withoutAppRole(admin) {
            admin.execute("CREATE ROLE $login LOGIN CREATEROLE NOSUPERUSER PASSWORD '$secret'")
            try {
                admin.execute("CREATE DATABASE $database OWNER $login")
                // First life: V13 creates the role as this login (which so holds ADMIN OPTION on it, but no membership).
                Flyway.configure().dataSource(url, login, secret).load().migrate()
                seedOwnerDay(JdbcTemplate(DriverManagerDataSource(url, login, secret)))
                // Restored into a new cluster: the role and everything granted to or by it is gone.
                superuserOnIt.execute("DROP OWNED BY $APP_ROLE")
                admin.execute("DROP ROLE $APP_ROLE")
                assertThat(roleExists(admin, APP_ROLE)).isFalse()

                startAndReadDays(url, login, secret)

                assertThat(admin.queryForObject("SELECT pg_has_role(?, ?, 'SET')", Boolean::class.java, login, APP_ROLE)).isTrue()
            } finally {
                admin.execute("DROP DATABASE IF EXISTS $database WITH (FORCE)")
                if (roleExists(admin, APP_ROLE)) admin.execute("DROP ROLE $APP_ROLE")
                admin.execute("DROP ROLE $login")
            }
        }
    }
}
