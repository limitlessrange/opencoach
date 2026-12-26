package dev.opencoach.app.persistence

import dev.opencoach.app.auth.AuthRepository
import dev.opencoach.app.auth.ClientType
import dev.opencoach.app.auth.CurrentUser
import dev.opencoach.app.auth.PLACEHOLDER_PASSWORD_HASH
import dev.opencoach.app.auth.PLACEHOLDER_USERNAME
import dev.opencoach.app.auth.Role
import dev.opencoach.app.auth.SessionListing
import dev.opencoach.app.auth.SessionRecord
import dev.opencoach.app.auth.UserRecord
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Tables `app_user` and `auth_session` (V12, V13). Plain SQL; tokens arrive and are stored only as SHA-256 hex. */
@Repository
class JdbcAuthRepository(private val jdbc: JdbcClient) : AuthRepository {

    override fun countUsers(): Long = jdbc.sql("SELECT count(*) FROM app_user").query(Long::class.java).single()

    override fun findUser(username: String): UserRecord? =
        jdbc.sql("SELECT id, username, password_hash, role, disabled_at FROM app_user WHERE username = :username")
            .param("username", username)
            .query(userMapper)
            .optional().orElse(null)

    override fun createUser(username: String, passwordHash: String, role: Role, at: Instant): Long =
        jdbc.sql(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (:username, :hash, :role, :at) RETURNING id",
        )
            .param("username", username).param("hash", passwordHash).param("role", role.name).param("at", at.utc())
            .query(Long::class.java).single()

    /**
     * A transaction-scoped advisory lock serialises two starts on an empty table; the second one then sees the first one's committed
     * row (READ COMMITTED takes a new snapshot per statement) and inserts nothing. A unique index on the username alone could not do
     * this: two starts with different names would both succeed and leave two admins. No new table or migration needed.
     */
    @Transactional
    override fun createFirstUserIfEmpty(username: String, passwordHash: String, role: Role, at: Instant): Long? {
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)").param("key", AdvisoryLock.FIRST_USER.base).query { _, _ -> Unit }.list()
        return jdbc.sql(
            """
            INSERT INTO app_user (username, password_hash, role, created_at)
            SELECT :username, :hash, :role, :at WHERE NOT EXISTS (SELECT 1 FROM app_user)
            RETURNING id
            """.trimIndent(),
        )
            .param("username", username).param("hash", passwordHash).param("role", role.name).param("at", at.utc())
            .query(Long::class.java).optional().orElse(null)
    }

    override fun findOwner(): UserRecord? =
        jdbc.sql("SELECT id, username, password_hash, role, disabled_at FROM app_user ORDER BY id LIMIT 1")
            .query(userMapper)
            .optional().orElse(null)

    /** ADR 0048 R14: under the same advisory lock as [createFirstUserIfEmpty], so a placeholder and a first user (or two placeholders) never both land on an empty table. */
    @Transactional
    override fun createPlaceholderOwnerIfEmpty(at: Instant) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)").param("key", AdvisoryLock.FIRST_USER.base).query { _, _ -> Unit }.list()
        jdbc.sql(
            """
            INSERT INTO app_user (username, password_hash, role, created_at)
            SELECT :username, :hash, 'ADMIN', :at WHERE NOT EXISTS (SELECT 1 FROM app_user)
            """.trimIndent(),
        )
            .param("username", PLACEHOLDER_USERNAME).param("hash", PLACEHOLDER_PASSWORD_HASH).param("at", at.utc()).update()
    }

    override fun claimPlaceholder(userId: Long, username: String, passwordHash: String) {
        jdbc.sql(
            """
            UPDATE app_user SET username = :username, password_hash = :hash, must_change_password = false, disabled_at = NULL
            WHERE id = :id AND password_hash = :placeholder
            """.trimIndent(),
        )
            .param("username", username).param("hash", passwordHash).param("id", userId)
            .param("placeholder", PLACEHOLDER_PASSWORD_HASH).update()
    }

    private val userMapper = RowMapper { rs, _ ->
        UserRecord(
            id = rs.getLong("id"),
            username = rs.getString("username"),
            passwordHash = rs.getString("password_hash"),
            role = Role.valueOf(rs.getString("role")),
            disabledAt = rs.getObject("disabled_at", OffsetDateTime::class.java)?.toInstant(),
        )
    }

    @Transactional
    override fun resetUser(userId: Long, passwordHash: String) {
        jdbc.sql("UPDATE app_user SET password_hash = :hash, disabled_at = NULL, must_change_password = false WHERE id = :id")
            .param("hash", passwordHash).param("id", userId).update()
        // ADR 0049 section 3.5: OPENCOACH_AUTH_RESET is the way back in for a person who lost the phone too, so the second step goes as well.
        endSecondFactorAndSessions(userId)
    }

    @Transactional
    override fun endSecondFactorAndSessions(userId: Long) {
        // Lock order as in JdbcSecondFactorRepository: second_factor first, then recovery_code.
        jdbc.sql("DELETE FROM second_factor WHERE user_id = :id").param("id", userId).update()
        jdbc.sql("DELETE FROM recovery_code WHERE user_id = :id").param("id", userId).update()
        deleteSessionsOfUser(userId)
    }

    @Transactional
    override fun changePassword(userId: Long, passwordHash: String, keepSessionId: Long) {
        jdbc.sql("UPDATE app_user SET password_hash = :hash, must_change_password = false WHERE id = :id").param("hash", passwordHash).param("id", userId).update()
        jdbc.sql("DELETE FROM auth_session WHERE user_id = :id AND id <> :keep").param("id", userId).param("keep", keepSessionId).update()
    }

    override fun createSession(userId: Long, tokenSha256: String, client: ClientType, label: String?, at: Instant, expiresAt: Instant) {
        jdbc.sql(
            """
            INSERT INTO auth_session (user_id, token_sha256, client, label, created_at, last_used_at, expires_at)
            VALUES (:userId, :token, :client, :label, :at, :at, :expiresAt)
            """.trimIndent(),
        )
            .param("userId", userId).param("token", tokenSha256).param("client", client.name).param("label", label)
            .param("at", at.utc()).param("expiresAt", expiresAt.utc()).update()
    }

    override fun findSession(tokenSha256: String): SessionRecord? =
        jdbc.sql(
            """
            SELECT s.id, s.client, s.last_used_at, s.expires_at, u.id AS user_id, u.username, u.role, u.disabled_at, u.must_change_password
            FROM auth_session s JOIN app_user u ON u.id = s.user_id
            WHERE s.token_sha256 = :token
            """.trimIndent(),
        )
            .param("token", tokenSha256)
            .query { rs, _ ->
                SessionRecord(
                    id = rs.getLong("id"),
                    user = CurrentUser(rs.getLong("user_id"), rs.getString("username"), Role.valueOf(rs.getString("role"))),
                    client = ClientType.valueOf(rs.getString("client")),
                    lastUsedAt = rs.getObject("last_used_at", OffsetDateTime::class.java).toInstant(),
                    expiresAt = rs.getObject("expires_at", OffsetDateTime::class.java).toInstant(),
                    userDisabled = rs.getObject("disabled_at", OffsetDateTime::class.java) != null,
                    mustChangePassword = rs.getBoolean("must_change_password"),
                )
            }
            .optional().orElse(null)

    override fun touchSession(sessionId: Long, lastUsedAt: Instant, expiresAt: Instant) {
        jdbc.sql("UPDATE auth_session SET last_used_at = :used, expires_at = :expires WHERE id = :id")
            .param("used", lastUsedAt.utc()).param("expires", expiresAt.utc()).param("id", sessionId).update()
    }

    override fun deleteSession(tokenSha256: String) {
        jdbc.sql("DELETE FROM auth_session WHERE token_sha256 = :token").param("token", tokenSha256).update()
    }

    override fun deleteSessionsOfUser(userId: Long) {
        jdbc.sql("DELETE FROM auth_session WHERE user_id = :id").param("id", userId).update()
    }

    override fun deleteExpiredSessions(now: Instant) {
        jdbc.sql("DELETE FROM auth_session WHERE expires_at <= :now").param("now", now.utc()).update()
    }

    override fun sessionsOf(userId: Long, now: Instant): List<SessionListing> =
        jdbc.sql("SELECT id, client, label, created_at, last_used_at FROM auth_session WHERE user_id = :id AND expires_at > :now")
            .param("id", userId).param("now", now.utc())
            .query { rs, _ ->
                SessionListing(
                    id = rs.getLong("id"),
                    client = ClientType.valueOf(rs.getString("client")),
                    label = rs.getString("label"),
                    createdAt = rs.getObject("created_at", OffsetDateTime::class.java).toInstant(),
                    lastUsedAt = rs.getObject("last_used_at", OffsetDateTime::class.java).toInstant(),
                )
            }.list()

    override fun deleteSessionOf(userId: Long, sessionId: Long): Boolean =
        jdbc.sql("DELETE FROM auth_session WHERE user_id = :id AND id = :session").param("id", userId).param("session", sessionId).update() > 0

    override fun deleteSessionsOfUserExcept(userId: Long, keepSessionId: Long) {
        jdbc.sql("DELETE FROM auth_session WHERE user_id = :id AND id <> :keep").param("id", userId).param("keep", keepSessionId).update()
    }

    private fun Instant.utc(): OffsetDateTime = OffsetDateTime.ofInstant(this, ZoneOffset.UTC)
}
