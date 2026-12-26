package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.text.AccountError
import dev.opencoach.mobile.text.AccountText
import dev.opencoach.mobile.text.RoutesRead
import dev.opencoach.mobile.text.RoutesTap
import dev.opencoach.mobile.text.RoutesText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// ADR 0046 section 2.3 (#41), the app side: the switch "Routes bewaren" on "Hoe lang bewaren". The state table is the web's (RoutesSwitch.tsx) plus its review:
// the switch moves only when the server answered 200; turning off asks first and sends `{"on":false,"confirmed":true}`; turning on sends at once; busy ignores
// taps; a failed write keeps the old value and says so; the demo's refusal is the same line; an older server (404 without a code) draws no row; any other
// failed read is one line with "Opnieuw" and no switch; a write without a definite answer is followed by a read that sets the switch (the line stays);
// the page coming back to the front reads again.

class RoutesStore(private val scope: CoroutineScope, private val api: OpenCoachApi) {
    private val _on = MutableStateFlow<Boolean?>(null)

    /** What the server holds; null while the read runs, when it failed or when the server is older (404): the switch is then not drawn. */
    val on: StateFlow<Boolean?> = _on.asStateFlow()
    private val _readError = MutableStateFlow<AccountError?>(null)

    /** Why the read failed (not an older server): one line with "Opnieuw" and no switch. */
    val readError: StateFlow<AccountError?> = _readError.asStateFlow()
    private val _asking = MutableStateFlow(false)

    /** The question before turning off is open. */
    val asking: StateFlow<Boolean> = _asking.asStateFlow()
    private val _busy = MutableStateFlow(false)

    /** A write runs: the switch and the question do nothing. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _line = MutableStateFlow<AccountError?>(null)

    /** Why the last write failed (the old value stays, unless the answer was uncertain and a new read said otherwise). */
    val line: StateFlow<AccountError?> = _line.asStateFlow()

    private var gen = 0 // one number per visit of the page: an answer that began before the page was left is dropped
    private var writes = 0 // one number per write sent: a read that began before it must not land after it
    private var started = false
    private var held = false // snapshots: the state was set by hand and no read replaces it

    /** Snapshots only: the page in a given state. */
    fun debugState(on: Boolean?, asking: Boolean = false, busy: Boolean = false, line: AccountError? = null, readError: AccountError? = null) {
        _on.value = on
        _asking.value = asking
        _busy.value = busy
        _line.value = line
        _readError.value = readError
        started = true
        held = true
    }

    /** The page opens: the switch is read. */
    fun read() {
        started = true
        if (held) return
        scope.launch { readNow() }
    }

    /** "Opnieuw" after a failed read. */
    fun retry() {
        _readError.value = null
        read()
    }

    /** The app came to the front while the page is open: read again (a change on another device); nothing while a write runs. */
    fun onForeground() {
        if (!started || held || _busy.value) return
        scope.launch { readNow() }
    }

    private suspend fun readNow() {
        val mine = gen
        val sent = writes // a write that began after this read was sent makes its answer old (as in RetentionStore)
        try {
            val v = api.routes()
            if (gen == mine && writes == sent && !_busy.value) {
                _on.value = v
                _readError.value = null
                if (!v) _asking.value = false // the routes are already off (another device): nothing left to ask
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (gen != mine || writes != sent || _busy.value) return
            when (RoutesText.readFailed(e)) {
                RoutesRead.ABSENT -> { _on.value = null; _readError.value = null; _asking.value = false }
                // A switch already shown keeps its value (a foreground read that failed says nothing new); with none there is the line.
                RoutesRead.LINE -> if (_on.value == null) _readError.value = AccountText.of(e)
            }
        }
    }

    /** The page was left: the question is gone, a write already sent goes on but its answer changes nothing here. */
    fun leave() {
        gen++
        started = false
        held = false
        _asking.value = false
        _busy.value = false
        _line.value = null
        _on.value = null
        _readError.value = null
    }

    /** The switch is tapped towards [next]. */
    fun change(next: Boolean) {
        if (_busy.value || _on.value == null) return
        _line.value = null
        when (RoutesText.tap(next)) {
            RoutesTap.SAVE_NOW -> save(true)
            RoutesTap.ASK_FIRST -> _asking.value = true
        }
    }

    /** Annuleren on the question: nothing is sent. While a write runs it does nothing. */
    fun cancel() {
        if (_busy.value) return
        _asking.value = false
    }

    /** The verb on the question: `{"on":false,"confirmed":true}`. */
    fun confirm() {
        if (_busy.value || !_asking.value) return
        save(false)
    }

    private fun save(next: Boolean) {
        _busy.value = true
        writes++
        val mine = gen
        scope.launch {
            try {
                val v = api.putRoutes(next)
                if (gen == mine) { _on.value = v; _asking.value = false }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (gen == mine) {
                    _line.value = AccountText.of(e)
                    _asking.value = false
                    // No definite answer: the routes may already be gone, so the switch is set from the server; the line stays.
                    if (RoutesText.writeUncertain(e)) {
                        try {
                            val v = api.routes()
                            if (gen == mine) _on.value = v
                        } catch (e2: CancellationException) {
                            throw e2
                        } catch (e2: ApiException) {
                            // still nothing: the old value and the line stay
                        }
                    }
                }
            } finally {
                if (gen == mine) _busy.value = false
            }
        }
    }
}
