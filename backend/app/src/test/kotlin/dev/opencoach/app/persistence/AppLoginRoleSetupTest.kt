package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.ScopedDataSource
import dev.opencoach.app.support.TestPostgres
import com.zaxxer.hikari.HikariDataSource
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource
import org.springframework.jdbc.core.ConnectionCallback
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.sql.SQLException

private const val ROLE = "gc_login_setup"

/**
 * ADR 0019 U19.1 (Z2): the settings and the Flyway `afterMigrate` setup of the app's LOGIN role, without Spring. The
 * role is created on the first migrate and repaired on every later one (attributes, membership, password), the owner
 * itself is refused, and the settings fail the start on a half configuration without ever showing the password.
 */
@ExtendWith(OutputCaptureExtension::class)
class AppLoginRoleSetupTest {

    private val db = TestPostgres.newDatabase()
    private val owner = JdbcTemplate(DriverManagerDataSource(db.url, db.user, db.secret))

    @AfterEach
    fun dropRole() {
        if (owner.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname = ?", Long::class.java, ROLE) == 1L) {
            owner.execute("DROP OWNED BY $ROLE")
            owner.execute("DROP ROLE $ROLE")
        }
    }

    private fun migrate(name: String, password: String) {
        Flyway.configure().dataSource(db.url, db.user, db.secret)
            .callbacks(AppLoginRoleCallback(AppLogin.from(AppLoginProperties(username = name, password = password))))
            .load().migrate()
    }

    private fun canLogIn(password: String): Boolean = try {
        DriverManager.getConnection(db.url, ROLE, password).use { true }
    } catch (_: SQLException) {
        false
    }

    private fun memberships(): List<String> = owner.execute(ConnectionCallback { AppLoginRoleCallback.memberships(it, ROLE) })

    private val onlyAppRole = "${ScopedDataSource.APP_ROLE}:inherit=false,set=true,admin=false"

    private fun attributes(): Map<String, Any?> = owner.queryForMap(
        "SELECT rolcanlogin, rolsuper, rolbypassrls, rolinherit, rolcreaterole, rolcreatedb, rolreplication FROM pg_roles WHERE rolname = ?",
        ROLE,
    )

    private val wanted = mapOf(
        "rolcanlogin" to true, "rolsuper" to false, "rolbypassrls" to false, "rolinherit" to false,
        "rolcreaterole" to false, "rolcreatedb" to false, "rolreplication" to false,
    )

    @Test
    fun `the first migrate creates the login role, a member of the app role only, with the password from the settings`(output: CapturedOutput) {
        migrate(ROLE, "first-Password-1")

        assertThat(attributes()).isEqualTo(wanted)
        assertThat(memberships()).containsExactly(onlyAppRole)
        assertThat(canLogIn("first-Password-1")).isTrue()
        assertThat(canLogIn("wrong")).isFalse()
        // Stored as a SCRAM verifier, never as the plain text.
        assertThat(owner.queryForObject("SELECT rolpassword FROM pg_authid WHERE rolname = ?", String::class.java, ROLE)).startsWith("SCRAM-SHA-256$")
        assertThat(output.all).doesNotContain("first-Password-1")
    }

    @Test
    fun `a later migrate repairs the attributes, the membership and the password`(output: CapturedOutput) {
        migrate(ROLE, "first-Password-1")
        owner.execute("ALTER ROLE $ROLE INHERIT CREATEDB")
        owner.execute("GRANT ${ScopedDataSource.APP_ROLE} TO $ROLE WITH ADMIN TRUE, INHERIT TRUE, SET FALSE")
        owner.execute("GRANT pg_read_all_data TO $ROLE")
        assertThat(memberships()).hasSize(2)

        migrate(ROLE, "second-Password-2")

        assertThat(attributes()).isEqualTo(wanted)
        assertThat(memberships()).containsExactly(onlyAppRole)
        assertThat(canLogIn("second-Password-2")).isTrue()
        assertThat(canLogIn("first-Password-1")).isFalse()
        assertThat(output.all).contains("Removed the database login role $ROLE from role pg_read_all_data")
        assertThat(output.all).doesNotContain("first-Password-1").doesNotContain("second-Password-2")

        // A membership taken away altogether is granted again.
        owner.execute("REVOKE ${ScopedDataSource.APP_ROLE} FROM $ROLE")
        migrate(ROLE, "second-Password-2")
        assertThat(memberships()).containsExactly(onlyAppRole)
    }

    @Test
    fun `a membership the setup cannot make exactly app-role-only fails the start with a clear message`() {
        migrate(ROLE, "first-Password-1")
        // A second grant of the app role by another grantor: the setup's own GRANT and REVOKE only touch its own grant.
        owner.execute("CREATE ROLE gc_login_grantor NOLOGIN")
        owner.execute("GRANT ${ScopedDataSource.APP_ROLE} TO gc_login_grantor WITH ADMIN TRUE")
        try {
            owner.execute("GRANT ${ScopedDataSource.APP_ROLE} TO $ROLE WITH INHERIT TRUE GRANTED BY gc_login_grantor")
            assertThat(memberships()).hasSize(2)

            assertThatThrownBy { migrate(ROLE, "first-Password-1") }
                .hasStackTraceContaining("must be a member of ${ScopedDataSource.APP_ROLE} only, with inherit=false, set=true, admin=false")
                .hasStackTraceContaining("${ScopedDataSource.APP_ROLE}:inherit=true")
        } finally {
            owner.execute("REVOKE ${ScopedDataSource.APP_ROLE} FROM $ROLE GRANTED BY gc_login_grantor")
            owner.execute("REVOKE ${ScopedDataSource.APP_ROLE} FROM gc_login_grantor")
            owner.execute("DROP ROLE gc_login_grantor")
        }
    }

    @Test
    fun `the owner, a superuser role and a role that owns objects are refused, and nothing about them changes`() {
        assertThatThrownBy { migrate(db.user, "any-Password-3") }.hasStackTraceContaining("names the database owner")
        assertThat(owner.queryForObject("SELECT rolsuper FROM pg_roles WHERE rolname = ?", Boolean::class.java, db.user)).isTrue()

        owner.execute("CREATE ROLE $ROLE NOLOGIN")
        owner.execute("CREATE TABLE owned_by_role (id int)")
        owner.execute("ALTER TABLE owned_by_role OWNER TO $ROLE")
        try {
            assertThatThrownBy { migrate(ROLE, "any-Password-3") }.hasStackTraceContaining("owns objects")
            assertThat(owner.queryForObject("SELECT rolcanlogin FROM pg_roles WHERE rolname = ?", Boolean::class.java, ROLE)).isFalse()
        } finally {
            owner.execute("DROP TABLE owned_by_role")
        }
    }

    @Test
    fun `the settings - unset is no role, a name needs a password from the value or the file, and the password is never shown`(@TempDir dir: Path) {
        assertThat(AppLogin.from(AppLoginProperties()).enabled).isFalse()
        assertThat(AppLogin.from(AppLoginProperties(username = "  ", password = "x")).enabled).describedAs("blank = unset").isFalse()

        assertThatThrownBy { AppLogin.from(AppLoginProperties(username = ROLE)) }
            .isInstanceOf(IllegalStateException::class.java).hasMessageContaining("OPENCOACH_DB_APP_PASSWORD")
        for (bad in listOf("Upper", "with-dash", "x".repeat(64), "1starts_with_digit", "quote\"d", ScopedDataSource.APP_ROLE)) {
            assertThatThrownBy { AppLogin.from(AppLoginProperties(username = bad, password = "p")) }
                .describedAs(bad).isInstanceOf(IllegalStateException::class.java)
        }

        val file = Files.writeString(dir.resolve("db-app-password"), "from-File-Secret\n")
        val fromFile = AppLogin.from(AppLoginProperties(username = ROLE, passwordFile = file))
        assertThat(fromFile.password()).isEqualTo("from-File-Secret")
        assertThat(AppLogin.from(AppLoginProperties(username = ROLE, password = "value-wins", passwordFile = file)).password()).isEqualTo("value-wins")
        assertThatThrownBy { AppLogin.from(AppLoginProperties(username = ROLE, passwordFile = dir.resolve("missing"))) }
            .isInstanceOf(IllegalStateException::class.java).hasMessageContaining("OPENCOACH_DB_APP_PASSWORD_FILE")

        assertThat(fromFile.toString()).doesNotContain("from-File-Secret")
        assertThat(AppLoginProperties(username = ROLE, password = "shown?").toString()).doesNotContain("shown?")
    }

    @Test
    fun `the environment variables GARMINCOACH_DB_APP_USERNAME, _PASSWORD and _PASSWORD_FILE bind to the typed settings`(@TempDir dir: Path) {
        val file = Files.writeString(dir.resolve("pw"), "env-File-Secret")
        fun bind(env: Map<String, Any>): AppLogin {
            val environment = StandardEnvironment()
            environment.propertySources.addFirst(SystemEnvironmentPropertySource("test-env", env))
            ConfigurationPropertySources.attach(environment)
            assertThat(Binder.get(environment).bindOrCreate(AppLogin.PREFIX, AppLoginProperties::class.java).username)
                .isEqualTo(env["GARMINCOACH_DB_APP_USERNAME"])
            return AppLogin.from(environment)
        }

        val byValue = bind(mapOf("GARMINCOACH_DB_APP_USERNAME" to ROLE, "GARMINCOACH_DB_APP_PASSWORD" to "env-Value-Secret"))
        assertThat(byValue.username).isEqualTo(ROLE)
        assertThat(byValue.password()).isEqualTo("env-Value-Secret")
        val byFile = bind(mapOf("GARMINCOACH_DB_APP_USERNAME" to ROLE, "GARMINCOACH_DB_APP_PASSWORD_FILE" to file.toString()))
        assertThat(byFile.password()).isEqualTo("env-File-Secret")
        // deploy/compose.yml passes empty values while the server has not set them yet: that is "unset".
        assertThat(bind(mapOf("GARMINCOACH_DB_APP_USERNAME" to "", "GARMINCOACH_DB_APP_PASSWORD" to "")).enabled).isFalse()
    }

    @Test
    fun `the pool gets the login role's credentials, and without one it keeps the owner's and WARNs`(output: CapturedOutput) {
        HikariDataSource().use { pool ->
            pool.username = "owner"
            UserScopeConfiguration.useLoginRole(pool, AppLogin.NONE)
            assertThat(pool.username).isEqualTo("owner")
            assertThat(output.all).contains("OPENCOACH_DB_APP_USERNAME is not set")

            UserScopeConfiguration.useLoginRole(pool, AppLogin.from(AppLoginProperties(username = ROLE, password = "pool-Secret-4")))
            assertThat(pool.username).isEqualTo(ROLE)
            assertThat(pool.password).isEqualTo("pool-Secret-4")
            assertThat(output.all).doesNotContain("pool-Secret-4")
        }
    }
}
