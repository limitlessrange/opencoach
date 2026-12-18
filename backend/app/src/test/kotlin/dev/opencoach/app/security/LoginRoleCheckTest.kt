package dev.opencoach.app.security

import dev.opencoach.app.persistence.JdbcLoginRolePrivileges
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

private const val ROLE = "gc_loginrole_check"
private const val ROLE_SECRET = "loginrole-check-Secret-91"
private const val ATTRIBUTES = "LOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS"

/**
 * The login role check of ADR 0046 section 1.5 against real Postgres: the owner (a superuser here) needs action, a role
 * with the attributes of `AppLoginRole` is fine, every way of being too powerful needs action, and a failing query is
 * UNKNOWN, with a log line that names the exception class only.
 *
 * Roles are cluster-wide: the one made here is dropped again afterwards.
 */
@ExtendWith(OutputCaptureExtension::class)
class LoginRoleCheckTest {

    private lateinit var db: TestDatabase
    private lateinit var owner: JdbcTemplate

    @BeforeEach
    fun newDatabase() {
        db = TestPostgres.newDatabase()
        owner = JdbcTemplate(DriverManagerDataSource(db.url, db.user, db.secret))
        owner.execute("CREATE TABLE flyway_schema_history (installed_rank int)")
    }

    @AfterEach
    fun dropRole() {
        if (owner.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname = ?", Long::class.java, ROLE) == 1L) {
            owner.execute("REASSIGN OWNED BY $ROLE TO ${db.user}") // the database or the history it was made owner of
            owner.execute("DROP OWNED BY $ROLE")
            owner.execute("DROP ROLE $ROLE")
        }
    }

    private fun createRole(attributes: String = ATTRIBUTES) {
        owner.execute("CREATE ROLE $ROLE $attributes PASSWORD '$ROLE_SECRET'")
        owner.execute("GRANT CONNECT ON DATABASE ${db.url.substringAfterLast('/')} TO $ROLE")
    }

    private fun stateOf(url: String, user: String, secret: String) =
        LoginRoleCheck(JdbcLoginRolePrivileges(JdbcTemplate(DriverManagerDataSource(url, user, secret)))).state()

    @Test
    fun `the database owner, here a superuser, needs action`() {
        assertThat(stateOf(db.url, db.user, db.secret)).isEqualTo(CheckState.ACT)
    }

    @Test
    fun `a login role with the attributes of the app's own role is OK`() {
        createRole()
        assertThat(stateOf(db.url, ROLE, ROLE_SECRET)).isEqualTo(CheckState.OK)
    }

    @Test
    fun `a role that may create roles needs action`() {
        createRole("LOGIN NOSUPERUSER NOCREATEDB CREATEROLE")
        assertThat(stateOf(db.url, ROLE, ROLE_SECRET)).isEqualTo(CheckState.ACT)
    }

    @Test
    fun `a role without those rights that owns this database needs action`() {
        createRole()
        owner.execute("ALTER DATABASE ${db.url.substringAfterLast('/')} OWNER TO $ROLE")
        assertThat(stateOf(db.url, ROLE, ROLE_SECRET)).isEqualTo(CheckState.ACT)
    }

    @Test
    fun `a role without those rights that owns the Flyway history needs action`() {
        createRole()
        owner.execute("GRANT USAGE ON SCHEMA public TO $ROLE")
        owner.execute("ALTER TABLE flyway_schema_history OWNER TO $ROLE")
        assertThat(stateOf(db.url, ROLE, ROLE_SECRET)).isEqualTo(CheckState.ACT)
    }

    @Test
    fun `a query that fails is UNKNOWN and the log names the exception class only`(output: CapturedOutput) {
        val wrongSecret = "wrong-Secret-not-in-the-log-5521"
        assertThat(stateOf(db.url, db.user, wrongSecret)).isEqualTo(CheckState.UNKNOWN)
        assertThat(output.all).contains("could not be checked").contains("CannotGetJdbcConnectionException")
        assertThat(output.all).doesNotContain(wrongSecret).doesNotContain(db.url)
    }
}
