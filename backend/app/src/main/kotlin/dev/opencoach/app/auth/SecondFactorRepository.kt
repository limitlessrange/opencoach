package dev.opencoach.app.auth

import java.time.Instant

/** The row of `second_factor`. [confirmedAt] null = started, not on. [toString] shows nothing of the sealed secret. */
data class SecondFactorRow(
    val userId: Long,
    val secret: SealedValue,
    val createdAt: Instant,
    val confirmedAt: Instant?,
    val lastUsedStep: Long?,
) {
    override fun toString() = "SecondFactorRow(user=$userId, on=${confirmedAt != null})"
}

/**
 * Port of the tables `second_factor` and `recovery_code` (V63, ADR 0049 section 3.1). Every "use once" is one conditional UPDATE: one row changed
 * = accepted, whatever a parallel request does. No method here knows a name; they take user ids.
 */
interface SecondFactorRepository {
    fun find(userId: Long): SecondFactorRow?

    /** Recovery codes of the person that are not used. */
    fun recoveryCodesLeft(userId: Long): Int

    /** Whether the person's second step is on, for many people at once (the admin's list and the security check). */
    fun usersWithSecondFactor(userIds: Collection<Long>): Set<Long>

    /** Starts (or restarts with a new secret) a second step that is not on yet. False when it is on: nothing is changed then. */
    fun start(userId: Long, secret: SealedValue, at: Instant): Boolean

    /**
     * Turns the started second step on, uses up [step] and stores [recoveryCodeHashes], in one transaction. False (nothing changed) when it is on
     * already, was not started or started before [startedNotBefore], when the stored secret is no longer the one with [checkedNonce] (the one the
     * code was checked against), or when [step] is not later than the last used one.
     */
    fun confirm(userId: Long, step: Long, at: Instant, startedNotBefore: Instant, checkedNonce: ByteArray, recoveryCodeHashes: List<String>): Boolean

    /** Uses up [step] of a second step that is on. False when [step] is not later than the last used one (or it is not on). */
    fun useStep(userId: Long, step: Long): Boolean

    /** Uses up one recovery code. False when it is unknown or used. */
    fun useRecoveryCode(userId: Long, hash: String, at: Instant): Boolean

    /** Replaces all recovery codes of the person. */
    fun replaceRecoveryCodes(userId: Long, hashes: List<String>)

    /** Both tables empty for the person. */
    fun clear(userId: Long)
}
