package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.text.SecondCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What an answer says about the second step (ADR 0049 section 3.3). */
enum class CodeAnswer { NONE, ASK, WRONG, KEY_MISSING }

/** The line under the code field after an answer or a tap with nothing typed. */
enum class CodeProblem { EMPTY, WRONG, KEY_MISSING }

object CodeAskTable {
    /** `401 SECOND_FACTOR_REQUIRED` asks for the code, `401 SECOND_FACTOR_INVALID` refuses it, `503 SECRETS_KEY_MISSING` cannot check it; anything else is not about the second step. */
    fun read(e: ApiException): CodeAnswer = when {
        e.status == 401 && e.code == "SECOND_FACTOR_REQUIRED" -> CodeAnswer.ASK
        e.status == 401 && e.code == "SECOND_FACTOR_INVALID" -> CodeAnswer.WRONG
        e.status == 503 && e.code == "SECRETS_KEY_MISSING" -> CodeAnswer.KEY_MISSING
        else -> CodeAnswer.NONE
    }
}

/**
 * The code under the password of Wachtwoord wijzigen, Je gegevens downloaden and Account verwijderen (ADR 0049 sections 3.3 and 3.6): one piece for
 * the three forms and for every other "password again" page. The field shows only once the server has asked ([asked]); until then [payload] is null and
 * the JSON has no `code`. The code lives here, in memory, is emptied after every attempt and when the page is left, and is never in a `toString`.
 */
class CodeAsk {
    private val _asked = MutableStateFlow(false)
    val asked: StateFlow<Boolean> = _asked.asStateFlow()
    private val _code = MutableStateFlow("")
    val code: StateFlow<String> = _code.asStateFlow()
    private val _recovery = MutableStateFlow(false)
    val recovery: StateFlow<Boolean> = _recovery.asStateFlow()
    private val _problem = MutableStateFlow<CodeProblem?>(null)
    val problem: StateFlow<CodeProblem?> = _problem.asStateFlow()
    private val _focus = MutableStateFlow(0)

    /** Goes up by one whenever the field must take the focus again (it opened, or it was emptied by a refusal). */
    val focus: StateFlow<Int> = _focus.asStateFlow()

    /**
     * A page that always needs a code (Tweede stap: new codes, turn off) opens the field at once instead of waiting for the server to ask. No focus:
     * the password above it is still empty (the web puts the focus in no field either). An empty or wrong code and the switch do focus it.
     */
    fun open() { _asked.value = true }

    fun setCode(value: String) { _code.value = value; _problem.value = null }

    fun toggleRecovery() { _recovery.value = !_recovery.value; _code.value = ""; _problem.value = null; _focus.value++ }

    /** What goes into the body: null until the server asked (so no `code` field at all), then the normalized code. */
    fun payload(): String? = if (_asked.value) SecondCode.normalize(_code.value) else null

    /** The code was asked for and nothing is typed: say so and send nothing. Returns true when the caller must stop. */
    fun blocksSend(): Boolean {
        if (!_asked.value || !SecondCode.isEmpty(_code.value)) return false
        _problem.value = CodeProblem.EMPTY
        _focus.value++
        return true
    }

    /** After every attempt that reached the server: the typed code is gone. */
    fun spent() { _code.value = "" }

    /**
     * Reads an answer. True when it was about the second step: the field is open, empty and focused, with its own line for a wrong code or a missing
     * server key; the caller then keeps what the person typed (the attempt is given back) and shows no other line.
     */
    fun answered(e: ApiException): Boolean {
        val answer = CodeAskTable.read(e)
        if (answer == CodeAnswer.NONE) return false
        _asked.value = true
        _code.value = ""
        // "Gebruik een herstelcode" (`second.serverKey`) must be doable: the field is the recovery field (16 characters), not the phone's (cut at 12).
        if (answer == CodeAnswer.KEY_MISSING) _recovery.value = true
        _problem.value = when (answer) {
            CodeAnswer.WRONG -> CodeProblem.WRONG
            CodeAnswer.KEY_MISSING -> CodeProblem.KEY_MISSING
            else -> null
        }
        _focus.value++
        return true
    }

    /** Snapshots only: the field open, with a line under it or on the recovery code. */
    fun debugState(problem: CodeProblem? = null, recovery: Boolean = false) {
        _asked.value = true
        _problem.value = problem
        _recovery.value = recovery
    }

    /** The page was left or the action succeeded: closed, empty, ready for the next use. */
    fun reset() {
        _asked.value = false
        _code.value = ""
        _recovery.value = false
        _problem.value = null
        _focus.value = 0
    }
}
