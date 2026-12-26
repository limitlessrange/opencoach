package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.RecoveryCodes
import dev.opencoach.mobile.api.SecondFactorSetup
import dev.opencoach.mobile.text.AccountError
import dev.opencoach.mobile.text.AccountText
import dev.opencoach.mobile.text.SecondCode
import dev.opencoach.mobile.text.SecondError
import dev.opencoach.mobile.text.SecondProblem
import dev.opencoach.mobile.text.SecondText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ADR 0049 section 3.1, 3.2 and 3.6 (#47), "Tweede stap", the app side. Made by the page that shows it (`remember`, never `rememberSaveable`, never an
// app store). The key, the link and the ten recovery codes live in the [SecondPhase] objects of THIS flow only: no store, no saved state, no setting, no
// log, and every class that holds one prints "(redacted)" as its toString. The password and the code live here too and are cleared after every attempt
// that reached the server and at [leave]. An answer that lands after [leave] changes nothing.

/** What the page shows. [Key] and [Codes] hold secrets; their `toString` says nothing. */
sealed interface SecondPhase {
    data object Loading : SecondPhase
    class ReadError(val error: AccountError) : SecondPhase
    data object Off : SecondPhase

    /** The key is shown and a code of the phone is asked. */
    class Key(val secret: String, val uri: String) : SecondPhase {
        override fun toString() = "Key(redacted)"
    }

    /** The ten recovery codes, shown once. */
    class Codes(val codes: List<String>) : SecondPhase {
        override fun toString() = "Codes(redacted)"
    }

    class On(val since: String?, val left: Int) : SecondPhase
}

/**
 * What the native shell reads to hold a page: the page registers this as its "form" (so `ObserveFormDirty` sees it), and while [held] is true the shell
 * hides the back button (and with it the edge swipe), keeps the sheet from being swiped away and asks `second.codesLeave` first. It has no Opslaan.
 */
class HoldForm(held: StateFlow<Boolean>, blocking: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()) : SaveForm {
    /** True while "Aanzetten" or "Nieuwe herstelcodes" runs: the shell leaves its back button waiting, without a question. */
    override val saving: StateFlow<Boolean> = blocking
    override val canSave: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val dirty: StateFlow<Boolean> = held
    override fun save(onDone: () -> Unit) = Unit
}

/** The two actions of "on" that ask for the password and a code. */
enum class SecondAsk { NEW_CODES, TURN_OFF }

class SecondStepFlow(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** Opens a link in another app and says whether one took it (`UIApplication.open` with its completion). */
    private val openLink: (String, (Boolean) -> Unit) -> Unit = { _, done -> done(false) },
    /** The state of the second step changed on the server (the row in Account reads it again). Called with no secret. */
    private val changed: () -> Unit = {},
) {
    private val _phase = MutableStateFlow<SecondPhase>(SecondPhase.Loading)
    val phase: StateFlow<SecondPhase> = _phase.asStateFlow()
    private val _ask = MutableStateFlow<SecondAsk?>(null)

    /** Which of the two actions of "on" has its password and code open. */
    val ask: StateFlow<SecondAsk?> = _ask.asStateFlow()
    private val _password = MutableStateFlow("")
    val password: StateFlow<String> = _password.asStateFlow()
    private val _code = MutableStateFlow("")
    val code: StateFlow<String> = _code.asStateFlow()
    private val _busy = MutableStateFlow(false)

    /** A call is on its way: the buttons are busy and a second tap does nothing. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _error = MutableStateFlow<SecondError?>(null)

    /** The line of the last failed step; an edit or a new attempt clears it. */
    val error: StateFlow<SecondError?> = _error.asStateFlow()
    private val _noApp = MutableStateFlow(false)

    /** "Openen in je wachtwoord-app" found no app: `second.noApp` stands under the button. */
    val noApp: StateFlow<Boolean> = _noApp.asStateFlow()
    private val _focusKey = MutableStateFlow(0)

    /** Goes up by one after a wrong code: the emptied field takes the focus again. */
    val focusKey: StateFlow<Int> = _focusKey.asStateFlow()

    /** The ten codes are on screen: leaving asks first (`second.codesLeave`). A Boolean, never the codes. */
    private val _holding = MutableStateFlow(false)
    val holding: StateFlow<Boolean> = _holding.asStateFlow()
    private val _blocking = MutableStateFlow(false)

    /** "Aanzetten" or "Nieuwe herstelcodes" is on its way: leaving is blocked (back, swipe, sheet) without a question; the answer would be lost unseen. */
    val blocking: StateFlow<Boolean> = _blocking.asStateFlow()
    private val _held = MutableStateFlow(false)

    /** What the shell holds the page for: the codes on screen or a [blocking] call. */
    val held: StateFlow<Boolean> = _held.asStateFlow()

    /** The code of "Nieuwe herstelcodes" and "Tweede stap uitzetten": a phone code or a recovery code (the page shows [CodeAsk]'s switch). */
    val askCode = CodeAsk()
    private var alive = true
    private var reads = 0
    private var job: Job? = null

    private val _codesUnseen = MutableStateFlow(false)

    /**
     * Codes were made that this page never got to show (a lost, broken or empty answer of confirm or new codes, or `SECOND_FACTOR_ON` on confirm; not a
     * refusal): `second.codesUnseen` stands above the two rows of "on" until new codes are shown, the step is off or the page is left (ADR 0049 section 3.6).
     */
    val codesUnseen: StateFlow<Boolean> = _codesUnseen.asStateFlow()
    private var turningOff = false

    private fun show(next: SecondPhase) {
        _phase.value = next
        if (next is SecondPhase.Codes || next == SecondPhase.Off) _codesUnseen.value = false
        _holding.value = next is SecondPhase.Codes
        _held.value = _holding.value || _blocking.value
    }

    private fun block(on: Boolean) {
        _blocking.value = on
        _held.value = _holding.value || on
    }

    /** An answer that says nothing about the state (no answer, a broken one, a server error): the call may or may not have changed it. */
    private fun unclear(e: ApiException) = e.kind != ApiException.Kind.HTTP || ((e.status ?: 0) >= 500 && e.code != "SECRETS_KEY_MISSING")

    /** After a failed or dropped answer of confirm or new codes: read the state without clearing the page, and tell the Account row. */
    private suspend fun reread() {
        try {
            val s = api.secondFactor()
            if (alive && s.on) {
                if (_phase.value is SecondPhase.Key) { _ask.value = null; show(SecondPhase.On(s.since, s.recoveryCodesLeft)) }
                else if (_phase.value is SecondPhase.On) show(SecondPhase.On(s.since, s.recoveryCodesLeft))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            // nothing more can be said; the row reads again below
        }
        if (alive) changed()
    }

    /** The first read, and "Opnieuw" after a failed one. The newest read wins. */
    fun load() {
        if (!alive) return
        val mine = ++reads
        show(SecondPhase.Loading)
        _ask.value = null
        askCode.reset()
        clearTyped()
        launchCall {
            try {
                val s = api.secondFactor()
                if (alive && reads == mine) {
                    show(if (s.on) SecondPhase.On(s.since, s.recoveryCodesLeft) else SecondPhase.Off)
                    // A read after the page's first one is a change of the state (a 409, the codes were saved): the row in Account says it too.
                    if (mine > 1) changed()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (alive && reads == mine) show(SecondPhase.ReadError(AccountText.of(e)))
            }
        }
    }

    fun setPassword(value: String) { _password.value = value; _error.value = null }

    /** The code the person types: of the key step, or (while an ask of "on" is open) of that ask, where it goes to [askCode]. */
    fun setCode(value: String) {
        if (_ask.value != null) askCode.setCode(value) else _code.value = value
        _error.value = null
    }

    private fun clearTyped() { _password.value = ""; _code.value = "" }

    /** "Tweede stap instellen": the password again, then the key. */
    fun start() {
        if (_phase.value != SecondPhase.Off || _busy.value || _password.value.isEmpty()) return
        val password = _password.value
        _busy.value = true
        _error.value = null
        job = launchCall {
            try {
                val setup: SecondFactorSetup = try {
                    api.startSecondFactor(password)
                } finally {
                    if (alive) _password.value = ""
                }
                if (alive) {
                    _noApp.value = false
                    _code.value = ""
                    show(SecondPhase.Key(setup.secret, setup.otpauthUri))
                }
            } catch (e: ApiException) {
                if (!alive) return@launchCall
                if (e.code == "SECOND_FACTOR_ON") load() else _error.value = SecondText.of(e, atSetup = true)
            } finally {
                if (alive) _busy.value = false
            }
        }
    }

    /** "Openen in je wachtwoord-app": the link goes to the system; when nothing takes it `second.noApp` stands under the button. */
    fun openApp() {
        val key = _phase.value as? SecondPhase.Key ?: return
        _noApp.value = false
        // Only the key's own otpauth:// link goes to the system; anything else the server might send is never opened.
        if (!SecondText.isOtpAuth(key.uri)) { _noApp.value = true; return }
        openLink(key.uri) { opened -> if (alive && !opened) _noApp.value = true }
    }

    /** "Aanzetten": the code of the phone. An empty field says `second.empty` and sends nothing. */
    fun confirm() {
        if (_phase.value !is SecondPhase.Key || _busy.value) return
        val typed = SecondCode.normalize(_code.value)
        if (typed.isEmpty()) { _error.value = SecondError(SecondProblem.EMPTY); return }
        _busy.value = true
        _error.value = null
        block(true)
        job = launchCall {
            try {
                val answer: RecoveryCodes = try {
                    api.confirmSecondFactor(typed)
                } finally {
                    if (alive) _code.value = ""
                }
                if (!alive) return@launchCall
                // The step is on. A body without codes is no answer to show: read the state (the page then says "Aan").
                if (answer.recoveryCodes.isEmpty()) { _codesUnseen.value = true; load() } else { show(SecondPhase.Codes(answer.recoveryCodes)); changed() }
            } catch (e: ApiException) {
                if (!alive) return@launchCall
                when (e.code) {
                    // Already on: an earlier "Aanzetten" made the codes and their answer got lost.
                    "SECOND_FACTOR_ON" -> { _codesUnseen.value = true; load() }
                    "SECOND_FACTOR_NOT_STARTED" -> { show(SecondPhase.Off); _error.value = SecondText.of(e) }
                    else -> {
                        _error.value = SecondText.of(e); _focusKey.value += 1
                        if (unclear(e)) { _codesUnseen.value = true; reread() }
                    }
                }
            } finally {
                block(false)
                if (alive) _busy.value = false
            }
        }
    }

    /** "Ik heb ze bewaard": the codes go from the screen and the state is read (the page then says "Aan"). */
    fun codesDone() {
        if (_phase.value !is SecondPhase.Codes) return
        load()
    }

    /** Opens the password and the code of one action of "on". */
    fun openAsk(kind: SecondAsk) {
        if (_phase.value !is SecondPhase.On || _busy.value) return
        clearTyped()
        askCode.reset()
        askCode.open()
        _error.value = null
        _ask.value = kind
    }

    fun cancelAsk() {
        if (_busy.value) return
        _ask.value = null
        clearTyped()
        askCode.reset()
        _error.value = null
    }

    /**
     * The open action goes to the server: new codes (then the ten codes are shown) or turn off. The page asks `second.turnOffConfirm` before a turn off.
     * An empty password sends nothing; an empty code says `second.empty`.
     */
    fun submitAsk() {
        val kind = _ask.value ?: return
        if (_phase.value !is SecondPhase.On || _busy.value || _password.value.isEmpty()) return
        // A phone code or a recovery code (the switch of CodeAskField): the field says `second.empty` itself and nothing is sent.
        if (askCode.blocksSend()) return
        val typed = askCode.payload() ?: return
        val password = _password.value
        _busy.value = true
        _error.value = null
        if (kind == SecondAsk.NEW_CODES) block(true) else turningOff = true
        job = launchCall {
            try {
                try {
                    when (kind) {
                        SecondAsk.NEW_CODES -> {
                            val answer = api.newRecoveryCodes(password, typed)
                            if (!alive) return@launchCall
                            _ask.value = null
                            askCode.reset()
                            if (answer.recoveryCodes.isEmpty()) { _codesUnseen.value = true; load() } else show(SecondPhase.Codes(answer.recoveryCodes))
                        }
                        SecondAsk.TURN_OFF -> {
                            api.turnOffSecondFactor(password, typed)
                            if (!alive) return@launchCall
                            _ask.value = null
                            askCode.reset()
                            show(SecondPhase.Off)
                            changed()
                        }
                    }
                } finally {
                    if (alive) { _password.value = ""; askCode.spent() }
                }
            } catch (e: ApiException) {
                if (!alive) return@launchCall
                when {
                    e.code == "SECOND_FACTOR_OFF" -> load()
                    // The code is wrong or the server cannot check it: the field has its own line (`second.wrong`, `second.wrongRecovery`,
                    // `second.serverKey`); a missing server key opens the recovery field.
                    CodeAskTable.read(e) != CodeAnswer.NONE -> {
                        askCode.answered(e)
                    }
                    else -> {
                        _error.value = SecondText.of(e); _focusKey.value += 1
                        if (kind == SecondAsk.NEW_CODES && unclear(e)) { _codesUnseen.value = true; reread() }
                        // The turn off may have happened: the Account row reads again (this page keeps what it shows; the next action says SECOND_FACTOR_OFF).
                        else if (kind == SecondAsk.TURN_OFF && unclear(e)) changed()
                    }
                }
            } finally {
                turningOff = false
                if (kind == SecondAsk.NEW_CODES) block(false)
                if (alive) _busy.value = false
            }
        }
    }

    /** The page was left: a call on its way is dropped, nothing typed or secret outlives it. */
    fun leave() {
        // A call that leaves with the page (confirm, new codes, turn off): its answer is never seen here and the row in Account may keep an old value.
        val dropped = _blocking.value || turningOff
        turningOff = false
        alive = false
        _codesUnseen.value = false
        job?.cancel()
        job = null
        clearTyped()
        askCode.reset()
        _ask.value = null
        _phase.value = SecondPhase.Loading
        _holding.value = false
        _blocking.value = false
        _held.value = false
        // The answer of confirm or new codes will never be seen here: the row in Account reads the state again.
        if (dropped) changed()
    }

    private val _pending = MutableStateFlow(0)

    /** How many calls are on their way (0 only when every answer has landed). Tests wait on it. */
    val pending: StateFlow<Int> = _pending.asStateFlow()

    private fun launchCall(block: suspend () -> Unit): Job {
        _pending.update { it + 1 }
        return scope.launch {
            try {
                block()
            } finally {
                _pending.update { it - 1 }
            }
        }
    }

    /** Snapshots only: the page in a given state. */
    fun debugState(
        phase: SecondPhase, ask: SecondAsk? = null, error: SecondError? = null, busy: Boolean = false, noApp: Boolean = false, codesUnseen: Boolean = false,
    ) {
        show(phase)
        _codesUnseen.value = codesUnseen
        if (ask != null) askCode.open() else askCode.reset()
        _ask.value = ask
        _error.value = error
        _busy.value = busy
        _noApp.value = noApp
    }
}
