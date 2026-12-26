package dev.opencoach.app.auth

/** A sealed value as the database keeps it: the nonce and the ciphertext. Shows nothing in `toString`. */
class SealedValue(val nonce: ByteArray, val ciphertext: ByteArray) {
    override fun toString() = "(redacted)"
}

/**
 * What the second step needs from the server's secrets key (ADR 0049 section 3.1), as the auth package sees it: it does not know the integrations
 * package. The adapter in `config` seals with `SecretCipher` under the ref `second-factor`, with the user id in the authenticated data.
 */
interface SecondFactorVault {
    /** Null when there is no usable secrets key. */
    fun seal(plain: String, userId: Long): SealedValue?

    /** Null when there is no key, or the value does not open (another key, another owner, damaged). */
    fun open(sealed: SealedValue, userId: Long): String?
}
