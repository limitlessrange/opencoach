package dev.opencoach.mobile.api

import kotlinx.serialization.Serializable

// Mirrors of ADR 0049 section 3.2 (#47: the second step at login; fixture 0049-fixtures/second-factor.json). The secret, the recovery codes
// and the code are answers or bodies that live in page memory only: every class that holds one prints "(redacted)".

/** `GET /api/auth/second-factor`. */
@Serializable
data class SecondFactorState(val on: Boolean = false, val since: String? = null, val recoveryCodesLeft: Int = 0)

/** `POST /api/auth/second-factor/setup`: the key as base32 and the `otpauth://` link that opens a password app. */
@Serializable
class SecondFactorSetup(val secret: String, val otpauthUri: String) {
    override fun toString() = "SecondFactorSetup(redacted)"
}

/** `POST .../setup`: the password again. Never logged, never kept. */
@Serializable
class SecondFactorSetupRequest(val password: String) {
    override fun toString() = "SecondFactorSetupRequest(redacted)"
}

/** `POST .../confirm`: the six digits of the phone. */
@Serializable
class SecondFactorConfirmRequest(val code: String) {
    override fun toString() = "SecondFactorConfirmRequest(redacted)"
}

/** `POST .../recovery-codes` and `POST .../off`: the password again and a code (of the phone). */
@Serializable
class SecondFactorProofRequest(val password: String, val code: String) {
    override fun toString() = "SecondFactorProofRequest(redacted)"
}

/** `confirm` and `recovery-codes` answer the ten codes, once. A body without codes is no answer (the page never shows an empty list). */
@Serializable
class RecoveryCodes(val recoveryCodes: List<String> = emptyList()) {
    override fun toString() = "RecoveryCodes(redacted)"
}
