package dev.garmincoach.app.auth

import org.slf4j.LoggerFactory
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import java.time.Clock
import java.time.Duration

data class LoginResult(val token: String, val client: ClientType)

/** Login, sessions and password changes (ADR 0018). Passwords and tokens are never logged; only login returns a new token. */
class AuthService(
    private val repository: AuthRepository,
    private val clock: Clock,
    private val throttle: LoginThrottle,
    cost: Int = BCRYPT_COST,
) {
    private val encoder = BCryptPasswordEncoder(cost)

    // The same bcrypt work for unknown usernames, so that response time does not reveal which names exist.
    private val dummyHash: String = hash("dummy-password-for-timing")

    fun hash(password: String): String = checkNotNull(encoder.encode(password))

    /** Throws [AuthException.passwordTooShort] or [AuthException.passwordTooLong]. */
    fun validateNewPassword(password: String) {
        if (password.length < MIN_PASSWORD_LENGTH) throw AuthException.passwordTooShort()
        if (password.toByteArray(Charsets.UTF_8).size > MAX_PASSWORD_BYTES) throw AuthException.passwordTooLong()
    }

    /** [ip] is the parsed throttle key from [dev.garmincoach.app.web.ClientIp], never raw header text. */
    fun login(rawUsername: String, password: String, client: ClientType, label: String?, ip: String): LoginResult {
        val username = normalizeUsername(rawUsername)
        // A name that cannot exist is throttled under one shared key, so junk cannot fill the throttle maps.
        val throttleKey = username ?: INVALID_NAME_KEY
        val startedAt = clock.instant()
        throttle.begin(ip, throttleKey, startedAt)?.let { throw AuthException.tooManyAttempts(it) }

        // The placeholder owner (ADR 0019 U1) is an unknown user: the dummy hash, never its '!' (bcrypt would WARN on it).
        val user = username?.let { repository.findUser(it) }?.takeUnless { it.isPlaceholder }
        val passwordOk = matches(password, user?.passwordHash ?: dummyHash)
        if (user == null || user.disabledAt != null || !passwordOk) {
            log.warn("Login failed from {}", ip)
            throw AuthException.invalidCredentials()
        }
        throttle.succeeded(ip, throttleKey, startedAt)

        val now = clock.instant()
        repository.deleteExpiredSessions(now)
        val token = SessionTokens.generate()
        repository.createSession(user.id, SessionTokens.sha256Hex(token), client, label, now, now.plus(client.lifetime))
        return LoginResult(token, client)
    }

    /** The valid session for [token], or null (unknown, expired, revoked or of a disabled user). Slides the expiry. */
    fun authenticate(token: String): AuthenticatedSession? {
        if (token.isEmpty() || token.length > SessionTokens.MAX_LENGTH) return null
        val session = repository.findSession(SessionTokens.sha256Hex(token)) ?: return null
        val now = clock.instant()
        if (session.userDisabled || !session.expiresAt.isAfter(now)) return null
        val refresh = Duration.between(session.lastUsedAt, now) >= TOUCH_INTERVAL
        if (refresh) repository.touchSession(session.id, now, now.plus(session.client.lifetime))
        return AuthenticatedSession(session.user, session.id, session.client, refresh, session.mustChangePassword)
    }

    fun logout(token: String) {
        if (token.length <= SessionTokens.MAX_LENGTH) repository.deleteSession(SessionTokens.sha256Hex(token))
    }

    fun logoutAll(user: CurrentUser) = repository.deleteSessionsOfUser(user.id)

    /** Ends all the user's other sessions and keeps [current]. */
    fun changePassword(user: CurrentUser, current: AuthenticatedSession, currentPassword: String, newPassword: String) {
        // ADR 0018 R8: validate the new password first (gives nothing away), then the username throttle (recorded before
        // the bcrypt work, removed on success), then the current password. ADR 0019 U9: a new password equal to the
        // current one is refused with the validation; it compares the two given values only, so it gives nothing away.
        validateNewPassword(newPassword)
        if (newPassword == currentPassword) throw AuthException.passwordUnchanged()
        val startedAt = clock.instant()
        throttle.beginUsername(user.username, startedAt)?.let { throw AuthException.tooManyAttempts(it) }
        val record = repository.findUser(user.username)?.takeUnless { it.isPlaceholder } ?: throw AuthException.unauthenticated()
        if (!matches(currentPassword, record.passwordHash)) {
            log.warn("Password change refused: wrong current password")
            throw AuthException.invalidCredentials()
        }
        throttle.succeededUsername(user.username, startedAt)
        repository.changePassword(user.id, hash(newPassword), current.sessionId)
    }

    private fun matches(password: String, hash: String): Boolean =
        if (password.toByteArray(Charsets.UTF_8).size > MAX_PASSWORD_BYTES) {
            encoder.matches("x", hash) // same work, never a match
            false
        } else {
            encoder.matches(password, hash)
        }

    companion object {
        const val BCRYPT_COST = 12
        val TOUCH_INTERVAL: Duration = Duration.ofHours(1)
        private const val INVALID_NAME_KEY = "?"
        private val log = LoggerFactory.getLogger(AuthService::class.java)
    }
}
