package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.AccountState
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.export.ExportFile
import dev.opencoach.mobile.export.openExportFile
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.AccountError
import dev.opencoach.mobile.text.AccountText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// ADR 0049 section 1.4 (#45), the app side: "Je gegevens downloaden" and "Account verwijderen". Both are made by the page that shows them
// (`remember`, never an app store): the password lives in that object only, is set to "" after every attempt that reached the server and when the
// page is left, and is never written anywhere, never in a `toString`, never in a log.

/** Where a download is: nothing running, the zip is coming in, or it is whole and the share sheet may show [file]. */
sealed interface ExportPhase {
    data object Idle : ExportPhase
    data object Fetching : ExportPhase
    class Ready(val file: ExportFile) : ExportPhase
}

class ExportFlow(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** The person's language: it picks the README in the zip. */
    private val lang: () -> Lang,
    private val open: (String) -> ExportFile = ::openExportFile,
) {
    private val _password = MutableStateFlow("")
    val password: StateFlow<String> = _password.asStateFlow()

    /** The code under the password, shown once the server asks (ADR 0049 section 3.3). */
    val ask = CodeAsk()
    private val _phase = MutableStateFlow<ExportPhase>(ExportPhase.Idle)
    val phase: StateFlow<ExportPhase> = _phase.asStateFlow()
    private val _error = MutableStateFlow<AccountError?>(null)

    /** The line under the button after a failed attempt; null while an attempt runs and after a good one. */
    val error: StateFlow<AccountError?> = _error.asStateFlow()
    private val _ready = MutableStateFlow(false)

    /** `export.ready`: the file is whole and the share sheet is up. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()
    private var job: Job? = null

    /** The file of a share that completed: kept for what the share may still be reading, deleted at the next download, at [leave], logout or start. */
    private var shared: ExportFile? = null

    fun setPassword(value: String) { _password.value = value }

    /** Snapshots only: the page in a given state (busy, a failed line, the ready line). */
    fun debugState(fetching: Boolean = false, error: AccountError? = null, ready: Boolean = false) {
        _phase.value = if (fetching) ExportPhase.Fetching else ExportPhase.Idle
        _error.value = error
        _ready.value = ready
    }

    /** The button works with a password typed and nothing running. */
    val canSubmit: Boolean get() = _password.value.isNotEmpty() && _phase.value == ExportPhase.Idle

    /**
     * One attempt: the ticket, then the zip into a file, then [ExportPhase.Ready]. A second call while one runs does nothing. The password is
     * cleared as soon as the ticket request is answered, however it was answered. A failure deletes the file so far and shows its line.
     */
    fun submit() {
        if (!canSubmit) return
        if (ask.blocksSend()) return
        val password = _password.value
        val code = ask.payload()
        val language = if (lang() == Lang.NL) "nl" else "en"
        shared?.delete()
        shared = null
        _phase.value = ExportPhase.Fetching
        _error.value = null
        _ready.value = false
        job = scope.launch {
            try {
                // The server asked for the second step (or refused the code): the attempt is given back, so the password stays and the field opens.
                var asked = false
                val ticket = try {
                    api.requestExport(password, language, code)
                } catch (e: ApiException) {
                    asked = ask.answered(e)
                    if (!asked) throw e
                    null
                } finally {
                    if (!asked) _password.value = ""
                    ask.spent()
                }
                if (ticket == null) {
                    _phase.value = ExportPhase.Idle
                    return@launch
                }
                ask.reset()
                // `downloadExport` deletes its own half file on any failure and on cancel; a file that comes back is whole.
                val file = api.downloadExport(ticket.ticket, open)
                _phase.value = ExportPhase.Ready(file)
                _ready.value = true
            } catch (e: ApiException) {
                _error.value = AccountText.forDownload(e)
                _phase.value = ExportPhase.Idle
            }
        }
    }

    /**
     * The share sheet closed; the page is ready for the next download and the "ready" line stays. A share that did not complete (cancelled, or the
     * sheet never came up) deletes the file now. A completed share may still be read by what it handed the file to (AirDrop, a third-party
     * extension keep reading after the handler ran), so that file is kept until the page is left, the next download starts, a logout or the next start.
     */
    fun sheetClosed(completed: Boolean) {
        val file = (_phase.value as? ExportPhase.Ready)?.file
        _phase.value = ExportPhase.Idle
        if (completed) {
            shared?.delete()
            shared = file
        } else {
            file?.delete()
        }
    }

    /** The page was left: a running download is cancelled and its file deleted (no half file), a finished file goes, the password is cleared. */
    fun leave() {
        job?.cancel()
        job = null
        shared?.delete()
        shared = null
        (_phase.value as? ExportPhase.Ready)?.file?.delete()
        _phase.value = ExportPhase.Idle
        _ready.value = false
        _password.value = ""
        ask.reset()
    }
}

class DeleteFlow(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    private val auth: AuthStore,
) {
    /** `GET /api/account`: who may delete. Read when the page opens and by "Opnieuw". */
    val account: Loader<AccountState> = Loader(scope) { api.account() }

    private val _password = MutableStateFlow("")
    val password: StateFlow<String> = _password.asStateFlow()

    /** The code under the password, shown once the server asks (ADR 0049 section 3.3). */
    val ask = CodeAsk()
    private val _busy = MutableStateFlow(false)

    /** The delete is on its way: the button is busy and a second tap does nothing. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _error = MutableStateFlow<AccountError?>(null)
    val error: StateFlow<AccountError?> = _error.asStateFlow()

    fun setPassword(value: String) { _password.value = value }

    /** Snapshots only: the page in a given state (a delete running, a failed line). */
    fun debugState(busy: Boolean = false, error: AccountError? = null) {
        _busy.value = busy
        _error.value = error
    }

    /** "Account verwijderen" may ask its question: a password is typed and nothing is running. */
    val canAsk: Boolean get() = _password.value.isNotEmpty() && !_busy.value

    /** A new question starts clean: the old line goes. */
    fun asked() { _error.value = null }

    /**
     * The confirmed delete. `204`: everything a logout clears ([AuthStore.deleted]) and the login page with `delete.done`. A refusal or no
     * answer clears nothing and says why; the password is cleared either way. A second call while one runs does nothing.
     */
    fun confirm(): Job {
        if (_busy.value) return scope.launch { }
        if (ask.blocksSend()) return scope.launch { }
        val password = _password.value
        val code = ask.payload()
        _busy.value = true
        _error.value = null
        return scope.launch {
            try {
                api.deleteAccount(password, code)
                _password.value = ""
                ask.reset()
                auth.deleted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // The second step was asked for or refused: the attempt is given back, the password stays and the field has its own line.
                if (!ask.answered(e)) {
                    _password.value = ""
                    _error.value = AccountText.of(e)
                }
                ask.spent()
            } finally {
                _busy.value = false
            }
        }
    }

    /** The page was left: nothing typed outlives it. */
    fun leave() { _password.value = ""; ask.reset() }
}
