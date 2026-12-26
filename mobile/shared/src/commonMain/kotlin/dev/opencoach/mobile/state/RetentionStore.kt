package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.Retention
import dev.opencoach.mobile.api.RetentionPreview
import dev.opencoach.mobile.text.AccountError
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.AccountText
import dev.opencoach.mobile.text.RetentionConfirm
import dev.opencoach.mobile.text.RetentionGroup
import dev.opencoach.mobile.text.RetentionTap
import dev.opencoach.mobile.text.RetentionText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// ADR 0049 section 2.6 (#46), the app side: "Hoe lang bewaren". The table of that section is this class, cell by cell. The mark (`stored`) moves
// only when the server answered 200. A shorter period is read as a preview first and saved only from the confirmation card. A PUT carries ONLY the
// group that was tapped (an absent key leaves the other choice alone), so one `confirmed: true` can never cover the other group; it is sent from the
// card only, after the server's answer for that group, read just before, is what the card was opened against.

/** What stands between a tap and a save. */
sealed interface RetentionPending {
    data object None : RetentionPending

    /** A shorter period was tapped and its numbers are being read; the old choice stays marked and the tapped row is busy. */
    data class Preview(val group: RetentionGroup, val value: Int) : RetentionPending

    /** The card of [group]: what it would delete, [base] = what the server held when it opened, [error] = the line inside it after a failed confirm. */
    data class Card(val group: RetentionGroup, val value: Int, val preview: RetentionPreview, val base: Retention, val error: AccountError? = null) : RetentionPending
}

/** The line under a group: a good save (`keep.saved` after a confirmed one, `keep.savedLonger` after one without a question) or why it failed. */
data class RetentionNote(val group: RetentionGroup, val saved: Saved?, val error: AccountError?) {
    enum class Saved { AFTER_CONFIRM, LONGER }
}

class RetentionStore(private val scope: CoroutineScope, private val api: OpenCoachApi) {
    private val _stored = MutableStateFlow<Retention?>(null)

    /** What the server holds; null while the first read runs or when it failed. */
    val stored: StateFlow<Retention?> = _stored.asStateFlow()
    private val _readError = MutableStateFlow<AccountError?>(null)

    /** Why the first read failed (only while there is nothing to show). */
    val readError: StateFlow<AccountError?> = _readError.asStateFlow()
    private val _pending = MutableStateFlow<RetentionPending>(RetentionPending.None)
    val pending: StateFlow<RetentionPending> = _pending.asStateFlow()
    private val _saving = MutableStateFlow(false)

    /** A save runs, or the read after a refused one (409): the rows and the card's buttons are off. */
    val saving: StateFlow<Boolean> = _saving.asStateFlow()
    private val _note = MutableStateFlow<RetentionNote?>(null)
    val note: StateFlow<RetentionNote?> = _note.asStateFlow()

    private var seq = 0 // one number per tap: only the newest tap's preview may land
    private var writes = 0 // one per PUT: a re-read that began before one is stale
    private var started = false

    /** Snapshots only: the page in a given state. */
    fun debugState(stored: Retention?, pending: RetentionPending = RetentionPending.None, saving: Boolean = false, note: RetentionNote? = null, readError: AccountError? = null) {
        _stored.value = stored
        _pending.value = pending
        _saving.value = saving
        _note.value = note
        _readError.value = readError
        started = true
    }

    /** Null when it says nothing newer: a save ran when it began (the server may have answered with the choice from before it) or since. */
    private suspend fun reread(): Retention? {
        if (_saving.value) return null
        val mine = writes
        return try {
            api.retention().takeIf { writes == mine && !_saving.value }
        } catch (e: ApiException) {
            null
        }
    }

    /** The first read (the page opens, the row shows). Nothing while there is something to show: the foreground read keeps it fresh. */
    fun read() {
        started = true
        if (_stored.value != null) return
        scope.launch {
            val mine = writes
            try {
                val view = api.retention()
                if (writes == mine && _stored.value == null) { _stored.value = view; _readError.value = null }
            } catch (e: ApiException) {
                if (_stored.value == null) _readError.value = AccountText.of(e)
            }
        }
    }

    /** "Opnieuw" after a failed first read. */
    fun retry() {
        _readError.value = null
        read()
    }

    /** The app came to the front: the choice is read again (a change on another device). The card, if open, stays; the mark changes. */
    fun onForeground() {
        if (!started) return
        if (_stored.value == null) { read(); return }
        scope.launch { reread()?.let { _stored.value = it } }
    }

    /** One tap on a choice row. */
    fun choose(group: RetentionGroup, value: Int?) {
        val base = _stored.value ?: return
        chooseAgainst(group, value, base)
    }

    private fun chooseAgainst(group: RetentionGroup, value: Int?, base: Retention) {
        if (_saving.value) return
        when (RetentionText.tap(base, group, value)) {
            RetentionTap.NOTHING -> return
            RetentionTap.SAVE_NOW -> {
                seq++ // a preview or card is dropped; the save follows at once
                _note.value = null
                _pending.value = RetentionPending.None
                _saving.value = true
                scope.launch { write(group, value, false, RetentionNote.Saved.LONGER) }
            }
            RetentionTap.ASK_FIRST -> {
                val months = value ?: return
                val mine = ++seq
                _note.value = null
                _pending.value = RetentionPending.Preview(group, months)
                scope.launch {
                    try {
                        val p = api.retentionPreview(groupKey(group), months)
                        if (seq == mine) _pending.value = RetentionPending.Card(group, months, p, base)
                    } catch (e: ApiException) {
                        if (seq == mine) { _pending.value = RetentionPending.None; _note.value = RetentionNote(group, null, AccountText.of(e)) }
                    }
                }
            }
        }
    }

    /** Annuleren on the card: nothing is saved. While a save runs it goes on. */
    fun cancel() {
        if (_saving.value) return
        seq++
        _pending.value = RetentionPending.None
    }

    /** The page was left: a preview is dropped, a card is gone, nothing saved; a save already sent goes on. */
    fun leave() {
        seq++
        _pending.value = RetentionPending.None
        _note.value = null
    }

    /**
     * The verb on the card. Before anything is sent the server's own answer is read; only when the card's group still holds what the card was
     * opened against does `confirmed: true` go, and then for that group alone. Anything else drops the card and judges the tap anew.
     */
    fun confirm() {
        val card = _pending.value as? RetentionPending.Card ?: return
        if (_saving.value) return
        _saving.value = true
        val mine = seq
        scope.launch {
            val fresh = try {
                api.retention()
            } catch (e: ApiException) {
                if (seq == mine) _pending.value = card.copy(error = AccountText.of(e))
                _saving.value = false
                return@launch
            }
            when (val plan = RetentionText.confirm(card.base, fresh, card.group, card.value)) {
                is RetentionConfirm.Send -> write(plan.group, plan.value, true, RetentionNote.Saved.AFTER_CONFIRM)
                RetentionConfirm.Again -> {
                    _stored.value = fresh
                    _pending.value = RetentionPending.None
                    _saving.value = false
                    if (seq == mine) chooseAgainst(card.group, card.value, fresh) // the page was left: no card in the next visit
                }
            }
        }
    }

    private fun groupKey(group: RetentionGroup) = if (group == RetentionGroup.HISTORY) "history" else "chats"

    /**
     * The PUT of one group, with [_saving] already true. A `409` (also for "Alles bewaren") is "the stored choice was not what we thought": read
     * again, correct the marks and judge the tap anew; a read that fails says so (never a tap without a visible result).
     */
    private suspend fun write(group: RetentionGroup, value: Int?, confirmed: Boolean, ok: RetentionNote.Saved) {
        writes++
        val mine = seq
        var again = false
        try {
            val saved = api.putRetention(groupKey(group), value, confirmed)
            _stored.value = saved
            _readError.value = null
            _pending.value = RetentionPending.None
            _note.value = RetentionNote(group, ok, null)
        } catch (e: ApiException) {
            if (e.status == 409 && e.code == CONFIRM_REQUIRED) {
                again = true
            } else if (confirmed) {
                (_pending.value as? RetentionPending.Card)?.let { _pending.value = it.copy(error = AccountText.of(e)) }
            } else {
                _note.value = RetentionNote(group, null, AccountText.of(e))
            }
        } finally {
            // After a 409 the save is not over: the rows stay off until the choice was read again, or a tap in between was dropped without a word (#285).
            if (!again) _saving.value = false
        }
        if (!again) return
        val view = try {
            api.retention()
        } catch (e: ApiException) {
            null
        } finally {
            _saving.value = false
        }
        if (seq != mine) { view?.let { _stored.value = it }; return } // the page was left: only the marks are put right
        if (view == null) {
            val failed = AccountError(AccountProblem.FAILED)
            (_pending.value as? RetentionPending.Card)?.let { _pending.value = it.copy(error = failed) }
            if (!confirmed) _note.value = RetentionNote(group, null, failed)
            return
        }
        _stored.value = view
        _pending.value = RetentionPending.None // the old card is for the old numbers
        // Judged anew: shorter = the card anew, longer = saved, the same = the corrected mark is the visible result.
        chooseAgainst(group, value, view)
    }

    companion object {
        /** The server's code for a shorter period sent without `confirmed: true`. */
        const val CONFIRM_REQUIRED = "RETENTION_CONFIRM_REQUIRED"
    }
}
