package dev.opencoach.mobile.api

import kotlinx.serialization.Serializable

// Mirrors of ADR 0049 section 1.3 (#45: download your data, delete your account; fixture 0049-fixtures/account.json). Same rules as Dto.kt:
// unknown fields ignored, an unknown code decodes to UNKNOWN. The backend sends codes only; the words are in OwnDataDict.

/**
 * What `GET /api/account` says deleting would do: ALLOWED, OWNER (the owner of the server) or LAST_ADMIN (the only admin). UNKNOWN (a newer
 * server) is treated as ALLOWED: the page shows the button and the password field, and the server's answer (409 with its own code) decides.
 * A person is never shut out of deleting their account by a state the app cannot read.
 */
@Serializable(with = DeleteState.S::class)
enum class DeleteState { ALLOWED, OWNER, LAST_ADMIN, UNKNOWN; object S : LenientEnumSerializer<DeleteState>("DeleteState", entries, UNKNOWN) }

/** `GET /api/account`. */
@Serializable
data class AccountState(val delete: DeleteState = DeleteState.UNKNOWN)

/** `POST /api/account/export`: the password again and the language of the README in the zip (`nl` or `en`). Never logged, never kept. */
@Serializable
class ExportRequest(val password: String, val lang: String) {
    override fun toString() = "ExportRequest(redacted)"
}

/** The export body once the server asked for the second step (ADR 0049 section 3.3): [code] exists only then. Never printed. */
@Serializable
class ExportRequestWithCode(val password: String, val lang: String, val code: String) {
    override fun toString() = "ExportRequestWithCode(redacted)"
}

/** The delete body once the server asked for the second step; [code] exists only then. Never printed. */
@Serializable
class DeleteRequestWithCode(val password: String, val code: String) {
    override fun toString() = "DeleteRequestWithCode(redacted)"
}

/** `200` of `POST /api/account/export`: a one-time ticket for this session, good for 60 seconds. */
@Serializable
class ExportTicket(val ticket: String, val expiresAt: String? = null) {
    override fun toString() = "ExportTicket(redacted)"
}

/** `POST /api/account/delete`. */
@Serializable
class DeleteRequest(val password: String) {
    override fun toString() = "DeleteRequest(redacted)"
}
