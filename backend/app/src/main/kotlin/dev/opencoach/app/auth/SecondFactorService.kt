package dev.opencoach.app.auth

import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** `GET /api/auth/second-factor` (ADR 0049 section 3.2). */
data class SecondFactorState(val on: Boolean, val since: Instant?, val recoveryCodesLeft: Int)

/** What the setup page shows: the secret and the link for the QR code. Never logged. */
class SecondFactorSetup(val secret: String, val otpauthUri: String) {
    override fun toString() = "(redacted)"
}

/** What a presented code came to (the cells of ADR 0049 section 3.3). */
enum class CodeCheck { ACCEPTED, WRONG, KEY_MISSING }

/**
 * The second step at login (ADR 0049 section 3.1): start, confirm, check, new recovery codes, clear. It knows no password: callers prove that first
 * ([AuthService.confirmPassword]). The secret is sealed by the [vault]; it, a code and a recovery code are never logged. Log lines name a user id only.
 */
class SecondFactorService(
    private val repository: SecondFactorRepository,
    private val vault: SecondFactorVault,
    private val clock: Clock,
    private val throttle: LoginThrottle,
) {

    fun state(userId: Long): SecondFactorState {
        val row = repository.find(userId)?.takeIf { it.confirmedAt != null } ?: return SecondFactorState(false, null, 0)
        return SecondFactorState(true, row.confirmedAt, repository.recoveryCodesLeft(userId))
    }

    fun isOn(userId: Long): Boolean = repository.find(userId)?.confirmedAt != null

    /** Which of [userIds] have it on (the admin's list and the security check). */
    fun withSecondFactor(userIds: Collection<Long>): Set<Long> = repository.usersWithSecondFactor(userIds)

    /** A new secret, also when one was started before. [AuthException.secondFactorOn] when it is on, [AuthException.secretsKeyMissing] without a key. */
    fun setup(user: CurrentUser): SecondFactorSetup {
        if (isOn(user.id)) throw AuthException.secondFactorOn()
        val secret = Totp.base32(Totp.newSecret())
        val sealed = vault.seal(secret, user.id) ?: throw AuthException.secretsKeyMissing()
        if (!repository.start(user.id, sealed, clock.instant())) throw AuthException.secondFactorOn()
        return SecondFactorSetup(secret, "otpauth://totp/OpenCoach:${user.username}?secret=$secret&issuer=OpenCoach")
    }

    /**
     * Turns it on with the first code and returns the ten recovery codes (shown once). Checks in order: on (409), not started or older than 30 minutes
     * (409), the limit per name (429), the code (401, counted). The code's step is used up.
     */
    fun confirm(user: CurrentUser, typed: String?): List<String> {
        val now = clock.instant()
        val row = repository.find(user.id) ?: throw AuthException.secondFactorNotStarted()
        if (row.confirmedAt != null) throw AuthException.secondFactorOn()
        val notBefore = now.minus(START_VALID)
        if (row.createdAt.isBefore(notBefore)) throw AuthException.secondFactorNotStarted()
        throttle.beginUsername(user.username, now)?.let { throw AuthException.tooManyAttempts(it) }

        val input = SecondFactorInput.of(typed) as? SecondFactorInput.AppCode
        if (input == null) {
            log.warn("Second step: confirm refused, not a code (user {})", user.id)
            throw AuthException.secondFactorInvalid()
        }
        val secret = open(user.id, row.secret)
        if (secret == null) {
            throttle.succeededUsername(user.username, now)
            throw AuthException.secretsKeyMissing()
        }
        val step = Totp.acceptedStep(secret, input.digits, now, null)
        if (step == null) {
            log.warn("Second step: confirm refused, wrong code (user {})", user.id)
            throw AuthException.secondFactorInvalid()
        }
        val codes = RecoveryCodes.generate()
        if (!repository.confirm(user.id, step, now, notBefore, row.secret.nonce, codes.map(RecoveryCodes::hashOfShown))) {
            // The code was right; the loser of two parallel confirms (or of a setup in between) has not guessed: the attempt goes back.
            throttle.succeededUsername(user.username, now)
            throw if (isOn(user.id)) AuthException.secondFactorOn() else AuthException.secondFactorNotStarted()
        }
        throttle.succeededUsername(user.username, now)
        log.info("Second step turned on (user {})", user.id)
        return codes
    }

    /**
     * Checks [typed] for a person whose second step is on and uses it up: a code of the phone (its step must be later than the last used one) or a
     * recovery code (each once). A code of the phone with no secret that opens is [CodeCheck.KEY_MISSING], one WARN; a recovery code needs no key.
     */
    fun check(userId: Long, typed: String?): CodeCheck {
        val now = clock.instant()
        return when (val input = SecondFactorInput.of(typed)) {
            SecondFactorInput.Wrong -> CodeCheck.WRONG
            is SecondFactorInput.Recovery ->
                if (repository.useRecoveryCode(userId, RecoveryCodes.hash(input.normalized), now)) CodeCheck.ACCEPTED else CodeCheck.WRONG
            is SecondFactorInput.AppCode -> {
                val row = repository.find(userId)?.takeIf { it.confirmedAt != null } ?: return CodeCheck.WRONG
                val secret = open(userId, row.secret) ?: return CodeCheck.KEY_MISSING
                val step = Totp.acceptedStep(secret, input.digits, now, row.lastUsedStep) ?: return CodeCheck.WRONG
                if (repository.useStep(userId, step)) CodeCheck.ACCEPTED else CodeCheck.WRONG
            }
        }
    }

    /** Ten new codes; the old ones are gone. The caller has proved password and code. */
    fun newRecoveryCodes(userId: Long): List<String> {
        val codes = RecoveryCodes.generate()
        repository.replaceRecoveryCodes(userId, codes.map(RecoveryCodes::hashOfShown))
        log.info("Second step: new recovery codes (user {})", userId)
        return codes
    }

    /** Both tables empty for the person: after `off`, after an admin's reset and after `OPENCOACH_AUTH_RESET`. */
    fun clear(userId: Long) {
        repository.clear(userId)
    }

    private fun open(userId: Long, sealed: SealedValue): ByteArray? {
        val plain = vault.open(sealed, userId)?.let { Totp.fromBase32(it) }
        if (plain == null) log.warn("Second step: the secret of user {} does not open (the secrets key is missing or changed)", userId)
        return plain
    }

    companion object {
        /** An unconfirmed secret is good for this long from `created_at`. */
        val START_VALID: Duration = Duration.ofMinutes(30)
        private val log = LoggerFactory.getLogger(SecondFactorService::class.java)
    }
}
