package dev.opencoach.app.persistence

import dev.opencoach.app.scope.ScopedDataSource
import org.flywaydb.core.api.callback.Callback
import org.flywaydb.core.api.callback.Context
import org.flywaydb.core.api.callback.Event
import org.postgresql.PGConnection
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.core.env.Environment
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection

/**
 * `garmincoach.db.app.*` (ADR 0019 U19.1): the optional LOGIN role the app pool connects as, from
 * `OPENCOACH_DB_APP_USERNAME` and `OPENCOACH_DB_APP_PASSWORD` (or `OPENCOACH_DB_APP_PASSWORD_FILE`). Bound, not
 * logged: [toString] never shows the password.
 */
class AppLoginProperties(
    val username: String? = null,
    val password: String? = null,
    val passwordFile: Path? = null,
) {
    override fun toString() = "AppLoginProperties(username=$username, password=***)"
}

/**
 * The resolved LOGIN role of U19.1, or none ([username] null): then the pool connects as the owner, as before, and
 * row-level security guards against a forgotten filter only, not against injected SQL.
 */
class AppLogin private constructor(val username: String?, private val secret: String?) {

    val enabled: Boolean get() = username != null

    /** The password; only when [enabled]. Never logged. */
    fun password(): String = checkNotNull(secret) { "No app login role is configured" }

    override fun toString() = "AppLogin(username=$username)"

    companion object {
        const val PREFIX = "garmincoach.db.app"

        /** A plain lowercase identifier: embedded in role statements, so nothing that needs quoting rules. */
        private val ROLE_NAME = Regex("[a-z_][a-z0-9_]{0,62}")

        val NONE = AppLogin(null, null)

        /** Reads the typed `garmincoach.db.app.*` settings; fails the start on a half or wrong configuration. */
        fun from(environment: Environment): AppLogin =
            from(Binder.get(environment).bindOrCreate(PREFIX, AppLoginProperties::class.java))

        fun from(properties: AppLoginProperties): AppLogin {
            val name = properties.username?.trim()?.takeIf { it.isNotEmpty() } ?: return NONE
            check(ROLE_NAME.matches(name)) {
                "OPENCOACH_DB_APP_USERNAME must be a lowercase role name (letters, digits, _; at most 63 characters)"
            }
            check(name != ScopedDataSource.APP_ROLE) {
                "OPENCOACH_DB_APP_USERNAME must name a LOGIN role of its own, not ${ScopedDataSource.APP_ROLE}"
            }
            val password = properties.password?.takeIf { it.isNotEmpty() } ?: properties.passwordFile?.let(::readPasswordFile)
            check(!password.isNullOrEmpty()) {
                "OPENCOACH_DB_APP_USERNAME is set: set OPENCOACH_DB_APP_PASSWORD or OPENCOACH_DB_APP_PASSWORD_FILE too"
            }
            return AppLogin(name, password)
        }

        private fun readPasswordFile(file: Path): String? = try {
            Files.readString(file).trimEnd('\n', '\r')
        } catch (e: java.io.IOException) {
            throw IllegalStateException("Cannot read OPENCOACH_DB_APP_PASSWORD_FILE (${e.javaClass.simpleName})")
        }
    }
}

/**
 * ADR 0019 U16 and U19.1: after every migrate, as the migrating owner, creates or repairs the LOGIN role of [login]:
 * LOGIN, no superuser, no BYPASSRLS, no CREATEROLE/CREATEDB/REPLICATION, member of the app role only (WITH INHERIT
 * FALSE, so the login role itself holds no table privileges), CONNECT on this database, and the password from the
 * environment. The password goes over the wire only as a SCRAM verifier computed by the driver; it is never logged.
 *
 * Runs after `afterMigrate.sql` (Flyway orders the AFTER_MIGRATE callbacks by name; the SQL script's is empty), which
 * creates the app role and its grants. A no-op without a configured role.
 */
class AppLoginRoleCallback(private val login: AppLogin) : Callback {

    override fun supports(event: Event, context: Context?): Boolean = event == Event.AFTER_MIGRATE

    override fun canHandleInTransaction(event: Event, context: Context?): Boolean = true

    override fun handle(event: Event, context: Context) {
        val name = login.username ?: return
        setUp(context.connection, name, login.password())
    }

    override fun getCallbackName(): String = "garmincoach app login role"

    companion object {
        private val log = LoggerFactory.getLogger(AppLoginRoleCallback::class.java)

        /** Creates or repairs the LOGIN role [name] on the owner's [connection]; see the class. */
        fun setUp(connection: Connection, name: String, password: String) {
            val owner = connection.single("SELECT current_user") { it.getString(1) }
            check(name != owner) { "OPENCOACH_DB_APP_USERNAME names the database owner: choose a role of its own" }
            check(connection.single("SELECT count(*) FROM pg_roles WHERE rolname = '${ScopedDataSource.APP_ROLE}'") { it.getInt(1) } == 1) {
                "The app role ${ScopedDataSource.APP_ROLE} does not exist: afterMigrate.sql did not run first"
            }
            val role = "\"$name\""
            val attributes = connection.prepareStatement(
                "SELECT rolsuper, rolinherit, rolcreaterole, rolcreatedb, rolcanlogin, rolreplication, rolbypassrls FROM pg_roles WHERE rolname = ?",
            ).use { statement ->
                statement.setString(1, name)
                statement.executeQuery().use { rs ->
                    if (rs.next()) (1..7).map { rs.getBoolean(it) } else null
                }
            }
            if (attributes == null) {
                connection.execute("CREATE ROLE $role $ATTRIBUTES")
                log.info("Created the database login role {} for the app", name)
            } else {
                check(!attributes[0]) { "The database role named by OPENCOACH_DB_APP_USERNAME is a superuser: choose another name" }
                check(owns(connection, name) == 0) {
                    "The database role named by OPENCOACH_DB_APP_USERNAME owns objects: choose a role of its own"
                }
                // rolsuper, rolinherit, rolcreaterole, rolcreatedb, rolcanlogin, rolreplication, rolbypassrls
                if (attributes != listOf(false, false, false, false, true, false, false)) {
                    connection.execute("ALTER ROLE $role $ATTRIBUTES")
                    log.info("Repaired the attributes of the database login role {}", name)
                }
            }
            connection.unwrap(PGConnection::class.java).alterUserPassword(name, password.toCharArray(), "scram-sha-256")
            connection.execute("GRANT ${ScopedDataSource.APP_ROLE} TO $role WITH INHERIT FALSE, SET TRUE")
            val others = connection.prepareStatement(
                "SELECT r.rolname FROM pg_auth_members m JOIN pg_roles r ON r.oid = m.roleid JOIN pg_roles u ON u.oid = m.member " +
                    "WHERE u.rolname = ? AND r.rolname <> ?",
            ).use { statement ->
                statement.setString(1, name)
                statement.setString(2, ScopedDataSource.APP_ROLE)
                statement.executeQuery().use { rs -> generateSequence { if (rs.next()) rs.getString(1) else null }.toList() }
            }
            others.forEach { other ->
                connection.execute("REVOKE \"${other.replace("\"", "\"\"")}\" FROM $role")
                log.warn("Removed the database login role {} from role {}: it may only be a member of {}", name, other, ScopedDataSource.APP_ROLE)
            }
            // A GRANT never takes an ADMIN OPTION away: with it, the login role could hand the app role on.
            connection.execute("REVOKE ADMIN OPTION FOR ${ScopedDataSource.APP_ROLE} FROM $role")
            val membership = memberships(connection, name)
            check(membership == listOf(WANTED_MEMBERSHIP)) {
                "The database login role $name must be a member of ${ScopedDataSource.APP_ROLE} only, with inherit=false, " +
                    "set=true, admin=false (one grant); found $membership. Fix it as the database owner (ADR 0019 U19.1)"
            }
            val database = connection.single("SELECT current_database()") { it.getString(1) }
            connection.execute("GRANT CONNECT ON DATABASE \"${database.replace("\"", "\"\"")}\" TO $role")
            log.info("The app connects as the database login role {} (member of {} only)", name, ScopedDataSource.APP_ROLE)
        }

        /** Every grant that makes [name] a member of a role, as `role:inherit=..,set=..,admin=..`, one per grant. */
        internal fun memberships(connection: Connection, name: String): List<String> = connection.prepareStatement(
            "SELECT r.rolname || ':inherit=' || m.inherit_option || ',set=' || m.set_option || ',admin=' || m.admin_option " +
                "FROM pg_auth_members m JOIN pg_roles r ON r.oid = m.roleid JOIN pg_roles u ON u.oid = m.member " +
                "WHERE u.rolname = ? ORDER BY 1",
        ).use { statement ->
            statement.setString(1, name)
            statement.executeQuery().use { rs -> generateSequence { if (rs.next()) rs.getString(1) else null }.toList() }
        }

        private const val WANTED_MEMBERSHIP = "${ScopedDataSource.APP_ROLE}:inherit=false,set=true,admin=false"

        private fun owns(connection: Connection, name: String): Int = connection.prepareStatement(
            "SELECT (SELECT count(*) FROM pg_class WHERE relowner = r.oid) + (SELECT count(*) FROM pg_namespace WHERE nspowner = r.oid) + " +
                "(SELECT count(*) FROM pg_proc WHERE proowner = r.oid) + (SELECT count(*) FROM pg_database WHERE datdba = r.oid) " +
                "FROM pg_roles r WHERE r.rolname = ?",
        ).use { statement ->
            statement.setString(1, name)
            statement.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }

        private fun <T> Connection.single(sql: String, read: (java.sql.ResultSet) -> T): T =
            createStatement().use { statement -> statement.executeQuery(sql).use { rs -> check(rs.next()) { "No row" }; read(rs) } }

        private fun Connection.execute(sql: String) {
            createStatement().use { it.execute(sql) }
        }

        private const val ATTRIBUTES = "LOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS"
    }
}
