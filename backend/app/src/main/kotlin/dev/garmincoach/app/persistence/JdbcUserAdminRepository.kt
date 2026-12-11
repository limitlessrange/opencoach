package dev.garmincoach.app.persistence

import dev.garmincoach.app.auth.ManagedUser
import dev.garmincoach.app.auth.Role
import dev.garmincoach.app.auth.UserAdminRepository
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * User management (ADR 0019 U8) on `app_user` and `auth_session`, which have no row-level security; the one data table
 * it reads, `sync_run`, is read per user inside that user's [UserScope] (by the caller). Never selects a password hash.
 */
@Repository
class JdbcUserAdminRepository(private val jdbc: JdbcClient) : UserAdminRepository {

    private val mapper = RowMapper { rs, _ ->
        ManagedUser(
            id = rs.getLong("id"),
            username = rs.getString("username"),
            role = Role.valueOf(rs.getString("role")),
            createdAt = rs.getObject("created_at", OffsetDateTime::class.java).toInstant(),
            disabledAt = rs.getObject("disabled_at", OffsetDateTime::class.java)?.toInstant(),
            mustChangePassword = rs.getBoolean("must_change_password"),
        )
    }

    override fun listUsers(): List<ManagedUser> =
        jdbc.sql("SELECT $COLUMNS FROM app_user ORDER BY id").query(mapper).list()

    override fun findUser(id: Long): ManagedUser? =
        jdbc.sql("SELECT $COLUMNS FROM app_user WHERE id = :id").param("id", id).query(mapper).optional().orElse(null)

    override fun usernameExists(username: String): Boolean =
        jdbc.sql("SELECT EXISTS (SELECT 1 FROM app_user WHERE username = :username)")
            .param("username", username).query(Boolean::class.java).single()

    override fun createUser(username: String, passwordHash: String, role: Role, at: Instant): Long =
        jdbc.sql(
            """
            INSERT INTO app_user (username, password_hash, role, created_at, must_change_password)
            VALUES (:username, :hash, :role, :at, true) RETURNING id
            """.trimIndent(),
        )
            .param("username", username).param("hash", passwordHash).param("role", role.name).param("at", at.utc())
            .query(Long::class.java).single()

    @Transactional
    override fun disable(id: Long, at: Instant) {
        jdbc.sql("UPDATE app_user SET disabled_at = coalesce(disabled_at, :at) WHERE id = :id").param("at", at.utc()).param("id", id).update()
        endSessions(id)
    }

    override fun enable(id: Long) {
        jdbc.sql("UPDATE app_user SET disabled_at = NULL WHERE id = :id").param("id", id).update()
    }

    @Transactional
    override fun resetPassword(id: Long, passwordHash: String) {
        jdbc.sql("UPDATE app_user SET password_hash = :hash, must_change_password = true WHERE id = :id")
            .param("hash", passwordHash).param("id", id).update()
        endSessions(id)
    }

    override fun deleteUser(id: Long) {
        jdbc.sql("DELETE FROM app_user WHERE id = :id").param("id", id).update()
    }

    override fun countEnabledAdminsExcept(exceptId: Long): Long =
        jdbc.sql("SELECT count(*) FROM app_user WHERE role = 'ADMIN' AND disabled_at IS NULL AND id <> :id")
            .param("id", exceptId).query(Long::class.java).single()

    override fun lastSuccessfulSyncAt(userId: Long): Instant? =
        jdbc.sql(
            """
            SELECT finished_at FROM sync_run
            WHERE user_id = :userId AND status IN ('SUCCEEDED', 'PARTIAL') AND finished_at IS NOT NULL
            ORDER BY started_at DESC, id DESC
            LIMIT 1
            """.trimIndent(),
        )
            .param("userId", userId)
            .query { rs, _ -> rs.getObject("finished_at", OffsetDateTime::class.java).toInstant() }
            .optional().orElse(null)

    private fun endSessions(id: Long) {
        jdbc.sql("DELETE FROM auth_session WHERE user_id = :id").param("id", id).update()
    }

    private fun Instant.utc(): OffsetDateTime = OffsetDateTime.ofInstant(this, ZoneOffset.UTC)

    private companion object {
        const val COLUMNS = "id, username, role, created_at, disabled_at, must_change_password"
    }
}
