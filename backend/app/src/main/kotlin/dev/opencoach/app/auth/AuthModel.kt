package dev.opencoach.app.auth

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.HttpStatus
import java.time.Duration
import java.time.Instant

enum class Role { ADMIN, USER }

enum class ClientType(val lifetime: Duration) {
    WEB(Duration.ofDays(30)),
    APP(Duration.ofDays(180)),
}

/**
 * The user a request runs as (ADR 0018 section 2): the session's user, or the owner when auth is off (ADR 0019 U1).
 * Below the web layer it only reaches the database, as the [dev.opencoach.app.scope.UserScope].
 */
data class CurrentUser(val id: Long, val username: String, val role: Role)

/**
 * A resolved, valid session. [refreshed] is true when this use slid the expiry (written at most once an hour).
 * [mustChangePassword] is the user's flag as read with the session (ADR 0019 U9): the gate refuses every endpoint but
 * those under `/api/auth/` while it is true.
 */
data class AuthenticatedSession(
    val user: CurrentUser,
    val sessionId: Long,
    val client: ClientType,
    val refreshed: Boolean,
    val mustChangePassword: Boolean,
)

/**
 * `garmincoach.auth.*` (ADR 0018). [username] and [password] come from `OPENCOACH_AUTH_USERNAME` and
 * `OPENCOACH_AUTH_PASSWORD`; they are only read at startup (bootstrap and reset). [toString] hides the password.
 */
@ConfigurationProperties("garmincoach.auth")
class AuthProperties(
    val enabled: Boolean = false,
    val cookieSecure: Boolean = true,
    val username: String? = null,
    val password: String? = null,
    val reset: Boolean = false,
) {
    override fun toString() = "AuthProperties(enabled=$enabled, cookieSecure=$cookieSecure, reset=$reset)"
}

/** A problem the web layer renders as RFC 9457 (ADR 0018 section 3). The message is fixed text, never request data. */
class AuthException(
    val status: HttpStatus,
    val code: String,
    message: String,
    val retryAfterSeconds: Long? = null,
) : RuntimeException(message) {
    companion object {
        fun invalidCredentials() = AuthException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Wrong username or password")
        fun unauthenticated() = AuthException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Login required")
        fun tooManyAttempts(retryAfterSeconds: Long) =
            AuthException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS", "Too many login attempts", retryAfterSeconds)
        fun passwordTooShort() =
            AuthException(HttpStatus.BAD_REQUEST, "PASSWORD_TOO_SHORT", "The password must be at least $MIN_PASSWORD_LENGTH characters")
        fun passwordTooLong() =
            AuthException(HttpStatus.BAD_REQUEST, "PASSWORD_TOO_LONG", "The password must be at most $MAX_PASSWORD_BYTES bytes")
        fun invalidLogin() = AuthException(HttpStatus.BAD_REQUEST, "INVALID_LOGIN", "Login request is incomplete or invalid")
        fun authDisabled() = AuthException(HttpStatus.NOT_FOUND, "AUTH_DISABLED", "Login is not enabled")

        // ADR 0019 U8/U9: user management and the password-change gate.
        fun adminRequired() = AuthException(HttpStatus.FORBIDDEN, "ADMIN_REQUIRED", "Only an admin can do this")
        fun userNotFound() = AuthException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "There is no such user")
        fun invalidUsername() = AuthException(HttpStatus.BAD_REQUEST, "INVALID_USERNAME", "The username is not valid")
        fun usernameTaken() = AuthException(HttpStatus.CONFLICT, "USERNAME_TAKEN", "The username is taken")
        fun invalidUser() = AuthException(HttpStatus.BAD_REQUEST, "INVALID_USER", "The user request is incomplete or invalid")
        fun cannotChangeSelf() = AuthException(HttpStatus.CONFLICT, "CANNOT_CHANGE_SELF", "Not possible for your own account")
        fun lastAdmin() = AuthException(HttpStatus.CONFLICT, "LAST_ADMIN", "At least one enabled admin must remain")
        fun ownerProtected() = AuthException(HttpStatus.CONFLICT, "OWNER_PROTECTED", "The owner cannot be disabled or deleted")
        fun invalidParameter() = AuthException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "A field is missing or has the wrong type")

        // ADR 0049 section 1.3: export and delete of your own account.
        fun exportBusy() = AuthException(HttpStatus.CONFLICT, "EXPORT_BUSY", "A download is already running")
        fun exportLimit(retryAfterSeconds: Long) =
            AuthException(HttpStatus.TOO_MANY_REQUESTS, "EXPORT_LIMIT", "Too many downloads today", retryAfterSeconds)
        fun retentionConfirmRequired() =
            AuthException(HttpStatus.CONFLICT, "RETENTION_CONFIRM_REQUIRED", "A shorter period needs the person's confirmation")
        fun routesConfirmRequired() =
            AuthException(HttpStatus.CONFLICT, "ROUTES_CONFIRM_REQUIRED", "Turning routes off removes the stored routes and needs the person's confirmation")
        fun exportTicketGone() = AuthException(HttpStatus.NOT_FOUND, "EXPORT_TICKET_GONE", "This download is not available")
        fun passwordUnchanged() = AuthException(HttpStatus.BAD_REQUEST, "PASSWORD_UNCHANGED", "The new password equals the current one")

        // ADR 0049 section 3.2: the devices a person is logged in on.
        fun sessionNotFound() = AuthException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "There is no such session")
        fun sessionIsCurrent() = AuthException(HttpStatus.CONFLICT, "SESSION_IS_CURRENT", "This is the session of this request")

        // ADR 0049 section 3.2 and 3.3: the second step.
        fun secondFactorRequired() = AuthException(HttpStatus.UNAUTHORIZED, "SECOND_FACTOR_REQUIRED", "A code is needed")
        fun secondFactorInvalid() = AuthException(HttpStatus.UNAUTHORIZED, "SECOND_FACTOR_INVALID", "The code is wrong or used")
        fun secondFactorOn() = AuthException(HttpStatus.CONFLICT, "SECOND_FACTOR_ON", "The second step is on already")
        fun secondFactorOff() = AuthException(HttpStatus.CONFLICT, "SECOND_FACTOR_OFF", "The second step is not on")
        fun secondFactorNotStarted() = AuthException(HttpStatus.CONFLICT, "SECOND_FACTOR_NOT_STARTED", "The second step was not started, or too long ago")
        fun secretsKeyMissing() = AuthException(HttpStatus.SERVICE_UNAVAILABLE, "SECRETS_KEY_MISSING", "The server has no usable secrets key")
    }
}

const val MIN_PASSWORD_LENGTH = 12

/** bcrypt only uses the first 72 bytes; longer passwords are refused instead of silently truncated. */
const val MAX_PASSWORD_BYTES = 72

private val USERNAME_FORMAT = Regex("[a-z0-9._-]{3,40}")

/** The one rule for a bootstrap password, shared by [AuthBootstrap] and the demo start guard: 12 characters or more, at most 72 bytes. */
fun isValidBootstrapPassword(password: String?): Boolean =
    password != null && password.length >= MIN_PASSWORD_LENGTH && password.toByteArray(Charsets.UTF_8).size <= MAX_PASSWORD_BYTES

/** Trims and lowercases; null when the result is not 3-40 characters of `[a-z0-9._-]`. */
fun normalizeUsername(raw: String?): String? = raw?.trim()?.lowercase()?.takeIf { USERNAME_FORMAT.matches(it) }

data class UserRecord(val id: Long, val username: String, val passwordHash: String, val role: Role, val disabledAt: Instant?) {
    /** The placeholder owner (ADR 0019 U1) has no password: nobody can log in as it until the bootstrap claims it. */
    val isPlaceholder: Boolean get() = passwordHash == PLACEHOLDER_PASSWORD_HASH

    override fun toString() = "UserRecord(id=$id, role=$role)"
}

/** ADR 0019 U1: the owner that V13 or an auth-off start creates when there is no user. '!' is never a bcrypt hash. */
const val PLACEHOLDER_USERNAME = "owner"
const val PLACEHOLDER_PASSWORD_HASH = "!"

data class SessionRecord(
    val id: Long,
    val user: CurrentUser,
    val client: ClientType,
    val lastUsedAt: Instant,
    val expiresAt: Instant,
    val userDisabled: Boolean,
    val mustChangePassword: Boolean,
)

/** One row of a person's device list (ADR 0049 section 3.2): never a token or its hash. */
data class SessionListing(val id: Long, val client: ClientType, val label: String?, val createdAt: Instant, val lastUsedAt: Instant)

/** Port of the auth adapter (tables `app_user`, `auth_session`). Tokens are only ever seen as SHA-256 hex. */
interface AuthRepository {
    fun countUsers(): Long
    fun findUser(username: String): UserRecord?
    fun createUser(username: String, passwordHash: String, role: Role, at: Instant): Long

    /**
     * Creates the user only when there is no user at all, atomically against another start doing the same at that moment (ADR 0048
     * R14). Returns the new id, or null when the table was not empty any more (whatever name the other start used).
     */
    fun createFirstUserIfEmpty(username: String, passwordHash: String, role: Role, at: Instant): Long?

    /** The owner (ADR 0019 U1): the user with the lowest id, or null while there is no user. */
    fun findOwner(): UserRecord?

    /** Creates the placeholder owner ([PLACEHOLDER_USERNAME], ADMIN) only when there is no user at all. */
    fun createPlaceholderOwnerIfEmpty(at: Instant)

    /** Gives the placeholder [userId] a real name and password (no change required); a no-op for any other user. */
    fun claimPlaceholder(userId: Long, username: String, passwordHash: String)

    /** Sets the password, re-enables the user and clears must_change_password; ends all their sessions (the startup reset). */
    fun resetUser(userId: Long, passwordHash: String)

    /** One transaction: the person's second step and recovery codes go and every session ends (an admin's reset, ADR 0049 section 3.5). */
    fun endSecondFactorAndSessions(userId: Long)

    /** Sets the password, clears must_change_password and ends all the user's sessions except [keepSessionId]. */
    fun changePassword(userId: Long, passwordHash: String, keepSessionId: Long)

    fun createSession(userId: Long, tokenSha256: String, client: ClientType, label: String?, at: Instant, expiresAt: Instant)
    fun findSession(tokenSha256: String): SessionRecord?
    fun touchSession(sessionId: Long, lastUsedAt: Instant, expiresAt: Instant)
    fun deleteSession(tokenSha256: String)
    fun deleteSessionsOfUser(userId: Long)
    fun deleteExpiredSessions(now: Instant)

    /** The user's sessions that have not expired at [now], in no particular order. */
    fun sessionsOf(userId: Long, now: Instant): List<SessionListing>

    /** Deletes session [sessionId] when it is [userId]'s; true when a row went (another person's id is never touched). */
    fun deleteSessionOf(userId: Long, sessionId: Long): Boolean

    fun deleteSessionsOfUserExcept(userId: Long, keepSessionId: Long)
}
