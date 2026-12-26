package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.second

/** Why a step of "Tweede stap" did not work (ADR 0049 fixture `second-factor.json`, `refusals`). */
enum class SecondProblem {
    /** `SECOND_FACTOR_INVALID`: `second.wrong`. */
    WRONG,

    /** Nothing typed in the code field: `second.empty`, nothing is sent. */
    EMPTY,

    /** `SECOND_FACTOR_NOT_STARTED`: the key waited more than 30 minutes, `second.expired`. */
    EXPIRED,

    /** `SECRETS_KEY_MISSING` at setup: `second.noKey`. */
    NO_KEY,

    /** Any other answer: the sentence of [AccountText]. */
    ACCOUNT,
}

data class SecondError(val problem: SecondProblem, val account: AccountError? = null)

/** The pure sentences and decisions of "Tweede stap" (ADR 0049 section 3.6 and 3.7). Nothing here holds a secret: callers pass it in. */
object SecondText {
    private const val GROUP = 4

    /** The key in groups of four (`GEZD GNBV ...`), the way it is shown. The last group may be shorter. */
    fun keyGroups(secret: String): List<String> = secret.filter { !it.isWhitespace() }.chunked(GROUP)

    /** What "Kopiëren" puts on the clipboard for the key: no spaces. */
    fun keyToCopy(secret: String): String = secret.filter { !it.isWhitespace() }

    /** One recovery code as its groups (`7K2M-9XQ4-...` is four): a line breaks only between them. */
    fun codeGroups(code: String): List<String> = code.split('-').filter { it.isNotEmpty() }

    /** What "Kopiëren" puts on the clipboard for the ten codes: one per line, as the server wrote them. */
    fun codesToCopy(codes: List<String>): String = codes.joinToString("\n")

    /** How long the key or the codes stay on the clipboard (local to this device): two minutes. */
    const val CLIPBOARD_SECONDS = 120

    /** The only link the page hands to the system: the server's `otpauth://` URI of the key (anything else is never opened). */
    fun isOtpAuth(url: String): Boolean = url.startsWith("otpauth://", ignoreCase = true)

    /** The answer of the server as the page says it; 404 without a code is an older server (the usual line). */
    fun of(e: ApiException, atSetup: Boolean = false): SecondError = when {
        e.code == "SECOND_FACTOR_INVALID" -> SecondError(SecondProblem.WRONG)
        e.code == "SECOND_FACTOR_NOT_STARTED" -> SecondError(SecondProblem.EXPIRED)
        e.code == "SECRETS_KEY_MISSING" && atSetup -> SecondError(SecondProblem.NO_KEY)
        else -> SecondError(SecondProblem.ACCOUNT, AccountText.of(e))
    }

    fun message(e: SecondError, lang: Lang): String = when (e.problem) {
        SecondProblem.WRONG -> lang.second["second.wrong"]
        SecondProblem.EMPTY -> lang.second["second.empty"]
        SecondProblem.EXPIRED -> lang.second["second.expired"]
        SecondProblem.NO_KEY -> lang.second["second.noKey"]
        SecondProblem.ACCOUNT -> AccountText.message(e.account ?: AccountError(AccountProblem.FAILED), lang)
    }

    /** The line under "on": how many recovery codes are left. 0 and 1 have their own sentences, 3 or fewer say "make new ones". */
    fun codesLeft(left: Int, lang: Lang): String {
        val w = lang.second
        return when {
            left <= 0 -> w["second.codesNone"]
            left == 1 -> w["second.codesOne"]
            left <= 3 -> w.fill("second.codesFew", "n" to left.toString())
            else -> w.fill("second.codesLeft", "n" to left.toString())
        }
    }

    /** `second.onSince` with the day it was turned on; a state without a day says only `second.on`. */
    fun onSince(since: String?, lang: Lang): String =
        if (since == null) lang.second["second.on"] else lang.second.fill("second.onSince", "date" to DevicesText.dateText(since, lang))
}
