package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.DeviceSession
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.text.AccountError
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.AccountText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ADR 0049 section 3.6 (#47), "Apparaten", the app side. Made by the page that shows it (`remember`, never an app store). A row ends one at a time, the
// others stay usable; 404 SESSION_NOT_FOUND counts as done; after every answer the list is read again (the newest read wins); an answer that lands
// after the page was left changes nothing.

class DevicesFlow(private val scope: CoroutineScope, private val api: OpenCoachApi) {
    private val _list = MutableStateFlow<LoadState<List<DeviceSession>>>(LoadState.Loading)

    /** The list on show: Loading, Data, or Error (a failed first read; a failed re-read keeps the data and sets [line]). */
    val list: StateFlow<LoadState<List<DeviceSession>>> = _list.asStateFlow()
    private val _ending = MutableStateFlow<Set<Long>>(emptySet())

    /** The devices whose end is on its way: their rows are busy, the others stay usable. */
    val ending: StateFlow<Set<Long>> = _ending.asStateFlow()
    private val _endingOthers = MutableStateFlow(false)
    val endingOthers: StateFlow<Boolean> = _endingOthers.asStateFlow()
    private val _line = MutableStateFlow<AccountError?>(null)

    /** The line under the list after a failed end or a failed re-read. */
    val line: StateFlow<AccountError?> = _line.asStateFlow()
    private var alive = true
    private var reads = 0
    private val _pending = MutableStateFlow(0)

    /** How many calls are on their way (a re-read starts before the call that asked for it ends, so this is 0 only when everything is answered). Tests wait on it. */
    val pending: StateFlow<Int> = _pending.asStateFlow()

    private fun track(block: suspend () -> Unit) {
        _pending.update { it + 1 } // atomic, like [_ending]: two answers may land on two threads (the tests' engine does)
        scope.launch {
            try {
                block()
            } finally {
                _pending.update { it - 1 }
            }
        }
    }

    /** The first read, and "Opnieuw" after a failed one. */
    fun load() {
        _list.value = LoadState.Loading
        reread(first = true)
    }

    /** The newest read wins; one that lands after [leave] is dropped. */
    private fun reread(first: Boolean = false) {
        if (!alive) return
        val mine = ++reads
        track {
            try {
                val next = api.sessions().sessions
                if (alive && reads == mine) _list.value = LoadState.Data(next)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (!alive || reads != mine) return@track
                if (first || _list.value !is LoadState.Data) _list.value = LoadState.Error(e) else _line.value = AccountText.of(e)
            }
        }
    }

    /** Ends one other device. A second call for the same device while it runs does nothing. The current device is never ended from here. */
    fun end(id: Long) {
        val data = (_list.value as? LoadState.Data)?.value ?: return
        if (id in _ending.value || data.firstOrNull { it.id == id }?.current != false) return
        _line.value = null
        _ending.update { it + id }
        track {
            try {
                api.endSession(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // 404 SESSION_NOT_FOUND = it is gone already = done.
                if (!(e.status == 404 && e.code == "SESSION_NOT_FOUND") && alive) {
                    _line.value = if (e.code == "SESSION_IS_CURRENT") AccountError(AccountProblem.FAILED) else AccountText.of(e)
                }
            }
            if (alive) _ending.update { it - id }
            reread()
        }
    }

    /** Ends every device but this one. */
    fun endOthers() {
        if (_endingOthers.value) return
        _line.value = null
        _endingOthers.value = true
        track {
            try {
                api.endOtherSessions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (alive) _line.value = AccountText.of(e)
            }
            if (alive) _endingOthers.value = false
            reread()
        }
    }

    /** The page was left: a late answer changes nothing. */
    fun leave() { alive = false }

    /** Snapshots only: the page in a given state. */
    fun debugState(list: List<DeviceSession>, ending: Set<Long> = emptySet(), endingOthers: Boolean = false, line: AccountError? = null) {
        _list.value = LoadState.Data(list)
        _ending.value = ending
        _endingOthers.value = endingOthers
        _line.value = line
    }
}
