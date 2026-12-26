package dev.opencoach.app.auth

import org.slf4j.LoggerFactory
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import java.time.Clock
import java.time.Duration

data class LoginResult(val token: String, val client: ClientType)

/** One device of the person (ADR 0049 section 3.2). */
data class DeviceSession(val id: Long, val client: ClientType, val label: String?, val createdAt: java.time.Instant, val lastUsedAt: java.time.Instant, val current: Boolean)

/** Login, sessions and password changes (ADR 0018). Passwords and tokens are never logged; only login returns a new token. */
class AuthService(
    private val repository: AuthRepository,
    private val clock: Clock,
    private val throttle: LoginThrottle,
    cost: Int = BCRYPT_COST,
    /** Null where no second step is wired (a test of the password alone): nobody then has one. */
    private val secondFactor: SecondFactorService? = null,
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

    /** [ip] is the parsed throttle key from [dev.opencoach.app.web.ClientIp], never raw header text. */
    fun login(rawUsername: String, password: String, client: ClientType, label: String?, ip: String, userAgent: String? = null, code: String? = null): LoginResult {
        val username = normalizeUsername(rawUsername)
        // A name that cannot exist is throttled under one shared key, so junk cannot fill the throttle maps.
        val throttleKey = username ?: INVALID_NAME_KEY
        val startedAt = clock.instant()
        throttle.begin(ip, throttleKey, startedAt)?.let { throw AuthException.tooManyAttempts(it) }

        // The placeholder owner (ADR 0019 U1) is an unknown user: the dummy hash, never its '!' (bcrypt would WARN on it).
        val user = username?.let { repository.findUser(it) }?.takeUnless { it.isPlaceholder }
        val presented = present(user?.passwordHash, { user != null && user.disabledAt == null && secondFactor?.isOn(user.id) == true }, password, code)
        if (user == null || user.disabledAt != null || !presented.passwordOk) {
            log.warn("Login failed from {}", ip)
            throw AuthException.invalidCredentials()
        }
        // ADR 0049 section 3.3: limits, password, is the second step on, the code. A person without one never hears of it; a code sent anyway is ignored.
        if (secondFactor?.isOn(user.id) == true) requireCode(user.id, presented.code) { throttle.succeeded(ip, throttleKey, startedAt) }
        throttle.succeeded(ip, throttleKey, startedAt)

        val now = clock.instant()
        repository.deleteExpiredSessions(now)
        val token = SessionTokens.generate()
        // A label the client sends wins; a web session without one gets its name from the User-Agent (ADR 0049 section 3.4).
        val named = label ?: if (client == ClientType.WEB) DeviceLabel.of(userAgent) else null
        repository.createSession(user.id, SessionTokens.sha256Hex(token), client, named, now, now.plus(client.lifetime))
        return LoginResult(token, client)
    }

    /** The person's devices (ADR 0049 section 3.2): sessions that have not expired, the current one first, then the last used first, then the higher id. */
    fun sessions(user: CurrentUser, currentSessionId: Long): List<DeviceSession> =
        repository.sessionsOf(user.id, clock.instant())
            .map { DeviceSession(it.id, it.client, it.label, it.createdAt, it.lastUsedAt, current = it.id == currentSessionId) }
            .sortedWith(compareByDescending<DeviceSession> { it.current }.thenByDescending { it.lastUsedAt }.thenByDescending { it.id })

    /** Ends one of the person's other sessions at once. [AuthException.sessionIsCurrent] for the session of this request, [AuthException.sessionNotFound] for any other id. */
    fun endSession(user: CurrentUser, currentSessionId: Long, sessionId: Long) {
        if (sessionId == currentSessionId) throw AuthException.sessionIsCurrent()
        if (!repository.deleteSessionOf(user.id, sessionId)) throw AuthException.sessionNotFound()
    }

    fun endOtherSessions(user: CurrentUser, currentSessionId: Long) = repository.deleteSessionsOfUserExcept(user.id, currentSessionId)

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
    fun changePassword(user: CurrentUser, current: AuthenticatedSession, currentPassword: String, newPassword: String, code: String? = null) {
        // ADR 0018 R8: validate the new password first (gives nothing away), then the username throttle (recorded before
        // the bcrypt work, removed on success), then the current password. ADR 0019 U9: a new password equal to the
        // current one is refused with the validation; it compares the two given values only, so it gives nothing away.
        validateNewPassword(newPassword)
        if (newPassword == currentPassword) throw AuthException.passwordUnchanged()
        // ADR 0049 section 3.3: a person who still has to choose a password (mustChangePassword) has just logged in with the code of this moment, and the
        // same code would be refused: this one call asks for none.
        confirmPassword(user, currentPassword, code, askSecondStep = !current.mustChangePassword)
        repository.changePassword(user.id, hash(newPassword), current.sessionId)
    }

    /**
     * ADR 0049 rule 2: the one place where a signed-in person proves the password again (password change, export, account delete; #47 adds the
     * second step here, so every caller gets it). The username limit of [LoginThrottle] (shared with login and password change) is recorded
     * before the bcrypt work: over it, 429 with the seconds to wait; a wrong password, 401 INVALID_CREDENTIALS, and the attempt stays counted;
     * a right one gives its attempt back. Never logs the password or the name.
     */
    fun confirmPassword(user: CurrentUser, password: String, code: String? = null, askSecondStep: Boolean = true, afterPassword: () -> Unit = {}) {
        val startedAt = clock.instant()
        throttle.beginUsername(user.username, startedAt)?.let { throw AuthException.tooManyAttempts(it) }
        val record = repository.findUser(user.username)?.takeUnless { it.isPlaceholder }?.takeIf { it.id == user.id } ?: throw AuthException.unauthenticated()
        val stepOn = askSecondStep && secondFactor?.isOn(user.id) == true
        val presented = present(record.passwordHash, { stepOn }, password, code)
        if (!presented.passwordOk) {
            log.warn("Password confirmation refused: wrong password (user {})", user.id)
            throw AuthException.invalidCredentials()
        }
        // [afterPassword] refuses what must not cost a code (an export that is busy or over its limit): after the password, before the code; the attempt goes back.
        try {
            afterPassword()
        } catch (e: AuthException) {
            throttle.succeededUsername(user.username, startedAt)
            throw e
        }
        // ADR 0049 section 3.3: the password was right, so now (and only now) the second step is asked, when it is on.
        if (stepOn) requireCode(user.id, presented.code) { throttle.succeededUsername(user.username, startedAt) }
        throttle.succeededUsername(user.username, startedAt)
    }

    /** The password as checked, and the code to check: the field `code`, or the six digits behind the password (see [present]). */
    private class Presented(val passwordOk: Boolean, val code: String?)

    /**
     * ADR 0049 section 3.3. The password is checked as a whole first. An older app or web has no `code` field, so a person types the code behind the
     * password: with no code sent, a wrong password as a whole and six digits at its end, the part before them is tried as the password and the digits
     * are the code. That second bcrypt always runs (against the dummy hash for an unknown name, a disabled person or one without a second step, which
     * can never be accepted), so the time says nothing. [hash] is null for an unknown name; [secondStepOn] is asked only when that second try is due.
     */
    private fun present(hash: String?, secondStepOn: () -> Boolean, password: String, code: String?): Presented {
        val whole = matches(password, hash ?: dummyHash)
        if (whole || !code.isNullOrBlank()) return Presented(whole, code)
        if (password.length <= Totp.DIGITS || !password.takeLast(Totp.DIGITS).all { it in '0'..'9' }) return Presented(false, null)
        val realHash = if (hash != null && secondStepOn()) hash else null
        val second = matches(password.dropLast(Totp.DIGITS), realHash ?: dummyHash)
        return if (second && realHash != null) Presented(true, password.takeLast(Totp.DIGITS)) else Presented(false, null)
    }

    /**
     * The cells of ADR 0049 section 3.3 once the password is right and the step is on: no code `401 SECOND_FACTOR_REQUIRED` (the attempt is given back
     * by [giveBack]), a wrong, used or malformed one `401 SECOND_FACTOR_INVALID` (it counts), a sealed secret that does not open `503 SECRETS_KEY_MISSING`
     * (given back). Returns when the code is right; the caller then gives the attempt back as for any success.
     */
    private fun requireCode(userId: Long, code: String?, giveBack: () -> Unit) {
        val service = checkNotNull(secondFactor) { "no second step wired" }
        if (code.isNullOrBlank()) {
            giveBack()
            throw AuthException.secondFactorRequired()
        }
        when (service.check(userId, code)) {
            CodeCheck.ACCEPTED -> Unit
            CodeCheck.WRONG -> {
                log.warn("Second step refused: wrong or used code (user {})", userId)
                throw AuthException.secondFactorInvalid()
            }
            CodeCheck.KEY_MISSING -> {
                giveBack()
                throw AuthException.secretsKeyMissing()
            }
        }
    }

    /** How many bcrypt comparisons this service made (a test counts them: the time of a login must not say whether a name or a second step exists). */
    internal val passwordChecks = java.util.concurrent.atomic.AtomicLong()

    private fun matches(password: String, hash: String): Boolean {
        passwordChecks.incrementAndGet()
        return matchesCounted(password, hash)
    }

    private fun matchesCounted(password: String, hash: String): Boolean =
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
