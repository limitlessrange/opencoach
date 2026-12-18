package dev.opencoach.app.persistence

import dev.opencoach.app.security.LoginRolePrivileges
import org.springframework.jdbc.core.JdbcTemplate

/** One query on the app pool for the Veiligheid page (ADR 0046 section 1.5); `session_user` is the role the pool logged in as. */
class JdbcLoginRolePrivileges(private val jdbc: JdbcTemplate) : LoginRolePrivileges {

    override fun isPowerful(): Boolean? = jdbc.queryForObject(SQL, Boolean::class.java)

    private companion object {
        const val SQL = """
            SELECT r.rolsuper OR r.rolcreaterole
                OR session_user = pg_get_userbyid(d.datdba)
                OR coalesce(session_user = (SELECT tableowner FROM pg_tables WHERE tablename = 'flyway_schema_history' AND schemaname = current_schema() LIMIT 1), false)
            FROM pg_roles r, pg_database d
            WHERE r.rolname = session_user AND d.datname = current_database()
        """
    }
}
