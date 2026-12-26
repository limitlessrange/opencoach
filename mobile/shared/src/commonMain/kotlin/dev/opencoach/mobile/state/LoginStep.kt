package dev.opencoach.mobile.state

import dev.opencoach.mobile.text.SecondCode

/**
 * ADR 0049 section 3.6 (#47): the state table of the login's code step, as pure functions. The screen keeps a [LoginStep] in `remember` (memory only:
 * a code or a password never reaches a store, a log or a saved state) and asks this table what each event does.
 *
 * @property second the code step is on screen (the server asked for the code after the right password)
 * @property recovery the field is the recovery code's (a text keyboard), by the person's choice or because the server cannot check six digits
 * @property wrong show `second.wrong` (or `second.wrongRecovery`) under the field
 * @property keyMissing show `second.serverKey`
 * @property empty show `second.empty`
 * @property clearCode the screen empties the code field (and focuses it again)
 * @property clearPassword the screen empties the password
 */
data class LoginStep(
    val second: Boolean = false,
    val recovery: Boolean = false,
    val wrong: Boolean = false,
    val keyMissing: Boolean = false,
    val empty: Boolean = false,
    val clearCode: Boolean = false,
    val clearPassword: Boolean = false,
)

/** What a tap on Inloggen does at the code step. */
sealed interface LoginTap {
    /** Nothing: a request is running. */
    data object Ignore : LoginTap

    /** Nothing sent; the step now says `second.empty`. */
    data class Empty(val step: LoginStep) : LoginTap

    /** Send name, password and [code] (as typed; the store normalizes it). */
    data class Send(val code: String) : LoginTap
}

object LoginStepTable {
    /** Without a tap for this long at the code step the password goes (the web's 5 minutes), as if the person had pressed `second.back`. */
    const val IDLE_MS = 5 * 60 * 1000L

    /** The step table, row "waiting for the code" and row "busy". */
    fun tap(step: LoginStep, rawCode: String, busy: Boolean): LoginTap = when {
        busy -> LoginTap.Ignore
        SecondCode.isEmpty(rawCode) -> LoginTap.Empty(step.copy(empty = true, wrong = false, clearCode = false))
        else -> LoginTap.Send(rawCode)
    }

    /**
     * The server's answer to a login, by the error kind it gave (null = a login that worked or no answer: nothing to do). [step] is where the screen
     * was. The rows `SECOND_FACTOR_INVALID`, `INVALID_CREDENTIALS`, `429`, `SECRETS_KEY_MISSING` and "no network"; `SECOND_FACTOR_REQUIRED` opens the step.
     */
    fun answered(step: LoginStep, kind: LoginError.Kind?): LoginStep = when (kind) {
        null -> step.copy(clearCode = false, clearPassword = false)
        // The password was right and a code is wanted: the step opens with an empty field.
        LoginError.Kind.SECOND_REQUIRED -> LoginStep(second = true, recovery = step.recovery, clearCode = true)
        // A code typed behind the password (an older habit, ADR 0049 section 3.3) that was wrong or could not be checked, with no code step open: the
        // password as typed holds the digits, so it goes; the first step stays and says the second step's sentence (the code step was never asked for).
        LoginError.Kind.SECOND_INVALID, LoginError.Kind.SECOND_KEY_MISSING -> if (!step.second) {
            LoginStep(wrong = kind == LoginError.Kind.SECOND_INVALID, keyMissing = kind == LoginError.Kind.SECOND_KEY_MISSING, clearCode = true, clearPassword = true)
        } else if (kind == LoginError.Kind.SECOND_INVALID) {
            // A wrong code: the code field empty and focused, the wrong sentence; name and password stay.
            step.copy(second = true, wrong = true, keyMissing = false, empty = false, clearCode = true, clearPassword = false)
        } else {
            // The server cannot open the secret: the recovery field opens (a recovery code still works).
            step.copy(second = true, recovery = true, keyMissing = true, wrong = false, empty = false, clearCode = true, clearPassword = false)
        }
        // Changed meanwhile: back to the first step with today's words (the error line shows them); a wrong password is emptied as it always was.
        LoginError.Kind.INVALID_CREDENTIALS -> LoginStep(clearCode = true, clearPassword = true)
        // 429, no network, anything else: today's words (the error line), the step stays; a code is single use, so the field empties.
        else -> step.copy(wrong = false, keyMissing = false, empty = false, clearCode = step.second, clearPassword = false)
    }

    /** `second.back`: back to name and password, the password empty. */
    fun back(): LoginStep = LoginStep(clearCode = true, clearPassword = true)

    /** "Herstelcode gebruiken" / "Code van je telefoon gebruiken": swaps the field; the typed text goes (it is the other kind of code). */
    fun toggleRecovery(step: LoginStep): LoginStep = step.copy(recovery = !step.recovery, wrong = false, keyMissing = false, empty = false, clearCode = true)

    /** Typing in the field takes the old message away. */
    fun edited(step: LoginStep): LoginStep = if (step.wrong || step.empty || step.keyMissing) step.copy(wrong = false, empty = false, keyMissing = false, clearCode = false) else step.copy(clearCode = false, clearPassword = false)

    /** The idle timer ran out: the same as [back], but only while nothing is running. Null = do nothing. */
    fun idle(step: LoginStep, busy: Boolean): LoginStep? = if (step.second && !busy) back() else null

    /** The key of the second step's sentence the FIRST step shows after a code typed behind the password was wrong or could not be checked; null = none. */
    fun firstStepLine(step: LoginStep): String? = when {
        step.second -> null
        step.keyMissing -> "second.serverKey"
        step.wrong -> "second.wrong"
        else -> null
    }

    /** The error line of the login at the step: the second step's own kinds are worded by the step, never by the result line. */
    fun showsInResultLine(kind: LoginError.Kind?): Boolean =
        kind != null && kind != LoginError.Kind.SECOND_REQUIRED && kind != LoginError.Kind.SECOND_INVALID && kind != LoginError.Kind.SECOND_KEY_MISSING
}
