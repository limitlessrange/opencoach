package dev.opencoach.app.auth

import java.time.Instant

/** In-memory fake of [AuthRepository] for unit tests (no mocking framework, per the testing standard). */
class InMemoryAuthRepository : AuthRepository {
    class Session(
        val id: Long, val userId: Long, val token: String, val client: ClientType,
        var lastUsedAt: Instant, var expiresAt: Instant, val label: String? = null, val createdAt: Instant = lastUsedAt,
    )

    val users = mutableListOf<UserRecord>()
    val sessions = mutableListOf<Session>()
    /** Ids of the users whose must_change_password is true (ADR 0019 U9). */
    val mustChangePassword = mutableSetOf<Long>()
    var touches = 0
    private var nextId = 1L

    override fun countUsers(): Long = users.size.toLong()
    override fun findUser(username: String) = users.firstOrNull { it.username == username }

    override fun createUser(username: String, passwordHash: String, role: Role, at: Instant): Long {
        val id = nextId++
        users += UserRecord(id, username, passwordHash, role, null)
        return id
    }

    override fun createFirstUserIfEmpty(username: String, passwordHash: String, role: Role, at: Instant): Long? =
        if (users.isEmpty()) createUser(username, passwordHash, role, at) else null

    override fun findOwner(): UserRecord? = users.minByOrNull { it.id }

    override fun createPlaceholderOwnerIfEmpty(at: Instant) {
        if (users.isEmpty()) createUser(PLACEHOLDER_USERNAME, PLACEHOLDER_PASSWORD_HASH, Role.ADMIN, at)
    }

    override fun claimPlaceholder(userId: Long, username: String, passwordHash: String) {
        if (users.any { it.id == userId && it.isPlaceholder }) mustChangePassword -= userId
        users.replaceAll { if (it.id == userId && it.isPlaceholder) it.copy(username = username, passwordHash = passwordHash, disabledAt = null) else it }
    }

    fun disable(username: String, at: Instant) {
        users.replaceAll { if (it.username == username) it.copy(disabledAt = at) else it }
    }

    override fun resetUser(userId: Long, passwordHash: String) {
        users.replaceAll { if (it.id == userId) it.copy(passwordHash = passwordHash, disabledAt = null) else it }
        mustChangePassword -= userId
        deleteSessionsOfUser(userId)
    }

    override fun endSecondFactorAndSessions(userId: Long) = deleteSessionsOfUser(userId)

    override fun changePassword(userId: Long, passwordHash: String, keepSessionId: Long) {
        users.replaceAll { if (it.id == userId) it.copy(passwordHash = passwordHash) else it }
        mustChangePassword -= userId
        sessions.removeIf { it.userId == userId && it.id != keepSessionId }
    }

    override fun createSession(userId: Long, tokenSha256: String, client: ClientType, label: String?, at: Instant, expiresAt: Instant) {
        sessions += Session(nextId++, userId, tokenSha256, client, at, expiresAt, label, at)
    }

    override fun findSession(tokenSha256: String): SessionRecord? {
        val s = sessions.firstOrNull { it.token == tokenSha256 } ?: return null
        val u = users.first { it.id == s.userId }
        return SessionRecord(
            s.id, CurrentUser(u.id, u.username, u.role), s.client, s.lastUsedAt, s.expiresAt, u.disabledAt != null, u.id in mustChangePassword,
        )
    }

    override fun touchSession(sessionId: Long, lastUsedAt: Instant, expiresAt: Instant) {
        touches++
        sessions.first { it.id == sessionId }.also { it.lastUsedAt = lastUsedAt; it.expiresAt = expiresAt }
    }

    override fun deleteSession(tokenSha256: String) {
        sessions.removeIf { it.token == tokenSha256 }
    }

    override fun deleteSessionsOfUser(userId: Long) {
        sessions.removeIf { it.userId == userId }
    }

    override fun deleteExpiredSessions(now: Instant) {
        sessions.removeIf { !it.expiresAt.isAfter(now) }
    }

    override fun sessionsOf(userId: Long, now: Instant): List<SessionListing> =
        sessions.filter { it.userId == userId && it.expiresAt.isAfter(now) }.map { SessionListing(it.id, it.client, it.label, it.createdAt, it.lastUsedAt) }

    override fun deleteSessionOf(userId: Long, sessionId: Long): Boolean = sessions.removeIf { it.userId == userId && it.id == sessionId }

    override fun deleteSessionsOfUserExcept(userId: Long, keepSessionId: Long) {
        sessions.removeIf { it.userId == userId && it.id != keepSessionId }
    }
}
