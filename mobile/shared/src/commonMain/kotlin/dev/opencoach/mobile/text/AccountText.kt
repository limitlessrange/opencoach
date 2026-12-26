package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.ownData

/** Why a download or a delete did not work (ADR 0049 section 1.3 and the fixture `account.json`, `refusals`). */
enum class AccountProblem {
    WRONG_PASSWORD, TOO_MANY, EXPORT_LIMIT, EXPORT_BUSY,

    /** The ticket was gone, or the body did not arrive whole: `export.failed`. */
    DOWNLOAD_FAILED,
    OWNER, LAST_ADMIN, DEMO, OLD_SERVER, UNREACHABLE, FAILED,
}

/** One refusal as the page says it; [minutes] is the wait of [AccountProblem.TOO_MANY] (whole minutes, at least 1). */
data class AccountError(val problem: AccountProblem, val minutes: Int = 0)

object AccountText {
    /** The download page's reading: a body that ended early (an [ApiException.Kind.INVALID_RESPONSE] with status 200) is `export.failed`; every other answer as [of]. */
    fun forDownload(e: ApiException): AccountError =
        if (e.kind == ApiException.Kind.INVALID_RESPONSE && e.status == 200) AccountError(AccountProblem.DOWNLOAD_FAILED) else of(e)

    /**
     * The one sentence for an answer, read by `code` before the status (a 429 is the password limit or the download limit, a 409 a busy
     * download or a protected account). No answer or a 502 is `account.unreachable`; a 404 without a `code` is an older server (rule 5).
     * A broken 200 answer is the general "did not work" here: `export.failed` is the download page's own line ([forDownload]), never Tweede stap's or Apparaten's.
     */
    fun of(e: ApiException): AccountError = when {
        e.kind == ApiException.Kind.NETWORK || e.status == 502 -> AccountError(AccountProblem.UNREACHABLE)
        e.isDemoReadOnly -> AccountError(AccountProblem.DEMO)
        e.code == "INVALID_CREDENTIALS" -> AccountError(AccountProblem.WRONG_PASSWORD)
        e.code == "TOO_MANY_ATTEMPTS" -> e.retryAfterSeconds?.let { AccountError(AccountProblem.TOO_MANY, minutes(it)) } ?: AccountError(AccountProblem.FAILED)
        e.code == "EXPORT_LIMIT" -> AccountError(AccountProblem.EXPORT_LIMIT)
        e.code == "EXPORT_BUSY" -> AccountError(AccountProblem.EXPORT_BUSY)
        e.code == "EXPORT_TICKET_GONE" -> AccountError(AccountProblem.DOWNLOAD_FAILED)
        e.code == "OWNER_PROTECTED" -> AccountError(AccountProblem.OWNER)
        e.code == "LAST_ADMIN" -> AccountError(AccountProblem.LAST_ADMIN)
        e.status == 404 && e.code == null -> AccountError(AccountProblem.OLD_SERVER)
        else -> AccountError(AccountProblem.FAILED)
    }

    /** Whole minutes to wait, rounded up, at least 1 ("Retry-After: 540" is 9). */
    fun minutes(seconds: Long): Int = maxOf(1, ((seconds + 59) / 60).toInt())

    fun message(e: AccountError, lang: Lang): String {
        val w = lang.ownData
        return when (e.problem) {
            AccountProblem.WRONG_PASSWORD -> w["account.wrongPassword"]
            AccountProblem.TOO_MANY -> if (e.minutes == 1) w["account.tooManyOne"] else w.fill("account.tooMany", "n" to e.minutes.toString())
            AccountProblem.EXPORT_LIMIT -> w["err.EXPORT_LIMIT"]
            AccountProblem.EXPORT_BUSY -> w["err.EXPORT_BUSY"]
            AccountProblem.DOWNLOAD_FAILED -> w["export.failed"]
            AccountProblem.OWNER -> w["delete.owner"]
            AccountProblem.LAST_ADMIN -> w["delete.lastAdmin"]
            AccountProblem.DEMO -> lang.forms["err.DEMO_READ_ONLY"]
            AccountProblem.OLD_SERVER -> w["account.oldServer"]
            AccountProblem.UNREACHABLE -> w["account.unreachable"]
            AccountProblem.FAILED -> w["account.failed"]
        }
    }
}
