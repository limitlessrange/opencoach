package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.EnergyCategories
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.BatteriesWrite
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyMomentInput
import dev.opencoach.mobile.api.EnergyMomentSaved
import dev.opencoach.mobile.api.EnergyOwnCategory
import dev.opencoach.mobile.api.EnergyOwnRef
import dev.opencoach.mobile.api.EnergyPatterns
import dev.opencoach.mobile.api.EnergyState
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.text.BatteryShown
import dev.opencoach.mobile.text.EnergyChart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random

// ADR 0034 sections 4-6, 9 and 11 (batch E11b): the Energie day of the app. A port of `useEnergyDay.ts` and the write rules of
// `EnergyDayView.tsx` (ui-states.md "Reads, writes and polls").

/** Which of the three states the screen draws; the error shows only while nothing was ever shown. */
enum class DayStatus { LOADING, READY, ERROR }

/** What a one-tap or sheet log can be: a fixed category, or an own one (with its row so the day can list it). */
data class LogTarget(val category: EnergyCategory?, val ownCategory: Int?, val own: EnergyOwnCategory? = null)

/** The line under "Wat deed je?" (design 4.x): what the last action did. */
sealed interface LogResult {
    /** A logged moment: the line says "{category} vastgelegd om {time}", with Ongedaan maken for 10 s ([undo]). */
    data class Logged(val id: String, val target: LogTarget, val at: String, val undo: Boolean, val stamp: Long) : LogResult
    data class Deleted(val moment: EnergyMoment, val undo: Boolean, val stamp: Long) : LogResult
    data object Undone : LogResult
    data object Failed : LogResult
    data object Error : LogResult
}

/**
 * The open flow of the daily check. [step] is 0-based (the tenth screen is `items.size`); [busy] the answer on its way (one request at a time);
 * [failed] the answer that was not saved; [saved] "Opgeslagen." on this screen. [id] tells a late answer which flow it belongs to.
 */
data class CheckFlow(val id: Int, val step: Int, val busy: Int? = null, val failed: Int? = null, val saved: Boolean = false)

/** The 400 code of a refused battery write; `field` is `date`, `item`, `answer` or `overLimit` (ADR 0035 section 5.3). */
const val BATTERY_INVALID = "BATTERY_INVALID"

/** The newest write sent for one moment; an older answer is dropped. */
class RowWrite internal constructor(private val rows: MutableMap<String, Int>, private val id: String, private val mine: Int) {
    fun current(): Boolean = rows[id] == mine
}

/**
 * The Energie day of one date. One request counter: a read applies only when it is newer than the last applied one and was sent after the last
 * write finished; a write's 200 body is merged into the view (no follow-up read, except one read after the last write when a read was dropped
 * for it: ADR 0048 R25); a failed write changes nothing locally and sends one read; a
 * failed background read keeps the last view (the error shows only while nothing was ever shown); one poll, only while the screen is visible,
 * backing off 10 s, 30 s, then stopping. [poll] is false for a past day.
 */
class EnergyDayStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** The `date` query; null = today in the server's zone. */
    private val date: String? = null,
    private val poll: Boolean = true,
    private val nowMs: () -> Long = Freshness::nowMs,
    /** The device's hour of day at an epoch ms (the 16:00 rule). */
    private val hourOf: (Long) -> Int = { 0 },
    private val newId: () -> String = EnergyIds::newMomentId,
    /** A category made from this grid goes one way to Instellingen's list ([EnergyOwnStore.adoptFromDay]), so its add row is right at the limit at once. Null = this grid never had the list, so it cannot say what is in it. */
    private val onCategoryCreated: (EnergyCategories?) -> Unit = {},
) {
    private val _day = MutableStateFlow<EnergyDay?>(null)
    val day: StateFlow<EnergyDay?> = _day.asStateFlow()
    private val _status = MutableStateFlow(DayStatus.LOADING)
    val status: StateFlow<DayStatus> = _status.asStateFlow()
    private val _result = MutableStateFlow<LogResult?>(null)
    val result: StateFlow<LogResult?> = _result.asStateFlow()
    private val _cats = MutableStateFlow<EnergyCategories?>(null)
    val categories: StateFlow<EnergyCategories?> = _cats.asStateFlow()
    private val _up = MutableStateFlow<Boolean?>(null)

    /** The card of the daily check sits under the number (from 16:00, today, not complete); decided once the day is readable, never moved while the page is open. */
    val checkUp: StateFlow<Boolean?> = _up.asStateFlow()

    private val _check = MutableStateFlow<CheckFlow?>(null)

    /** The open flow of the daily check (ADR 0035 section 2); null = closed. The screen draws it full-screen and hides the page behind it. */
    val checkFlow: StateFlow<CheckFlow?> = _check.asStateFlow()
    private val _dateError = MutableStateFlow(false)

    /** A write was refused for the date (400 BATTERY_INVALID on `date`: midnight passed): the card says `battery.error.date` and offers no verb (B8). */
    val dateError: StateFlow<Boolean> = _dateError.asStateFlow()
    private val _headingFocus = MutableStateFlow(0)

    /** Counts the moments focus goes to the card's heading (the flow closed, or the date passed under it); the screen moves focus when it changes. */
    val headingFocus: StateFlow<Int> = _headingFocus.asStateFlow()

    private var seq = 0
    private var applied = 0
    private var lastWrite = 0
    private var shown = false
    private var flying = 0
    private var writing = 0
    private var readOwed = false
    private val rows = mutableMapOf<String, Int>()
    private val flight = mutableMapOf<String, Deferred<Unit>>()
    private var catsSeq = 0
    private var batterySeq = 0
    private var flowIds = 0
    private var flowDate: String? = null
    private var shownDate: String? = null
    private var attempt: Attempt? = null
    private var pollJob: Job? = null
    private var visible = false

    private data class Attempt(val key: String, val id: String, val at: String, val t: Long)

    val yesterday: Boolean get() = !poll

    /** One read; true = it got an answer (applied or not). */
    suspend fun read(): Boolean {
        val mine = ++seq
        val duringWrite = writing > 0
        flying++
        return try {
            val d = api.energyDay(date)
            if (!duringWrite && mine > applied && mine > lastWrite) {
                applied = mine
                shown = true
                _day.value = d
                _status.value = DayStatus.READY
                reconcileFlow(d)
                if (_up.value == null && d.state != EnergyState.CONSENT_MISSING) _up.value = BatteryShown.cardUp(yesterday, hourOf(nowMs()), d.batteries)
            } else if (mine > applied) {
                // ADR 0048 R25 (#61): dropped because a write was under way (or ended after it was sent): owed once, after the last write ended.
                // A read that a newer applied read replaced lost nothing and owes nothing. No write under way any more: it is read now.
                if (writing == 0) scope.launch { read() } else readOwed = true
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (!shown) _status.value = DayStatus.ERROR
            false
        } finally {
            flying--
        }
    }

    /** The first read and "Opnieuw proberen". */
    fun load() {
        scope.launch { read() }
    }

    fun retry() {
        _status.value = DayStatus.LOADING
        load()
    }

    /** The shell says whether the screen is on show: visible starts the poll (a read at once, unless one is running), hidden stops it. */
    fun setVisible(on: Boolean) {
        if (on == visible) return
        visible = on
        pollJob?.cancel()
        pollJob = null
        if (!on || !poll) return
        pollJob = scope.launch {
            val first = if (flying == 0) read() else true
            pollLoop(first)
        }
    }

    private suspend fun pollLoop(firstOk: Boolean) {
        var fails = if (firstOk) 0 else 1
        var wait = if (firstOk) POLL_MS else BACKOFF_MS[0]
        while (true) {
            delay(wait)
            val ok = read()
            if (ok) {
                fails = 0
                wait = POLL_MS
            } else if (fails < BACKOFF_MS.size) {
                wait = BACKOFF_MS[fails++]
            } else {
                return
            }
        }
    }

    /** A write of the person's own: no read sent so far may apply after it; a failure sends one read and throws on. */
    suspend fun <T> write(run: suspend () -> T): T {
        lastWrite = ++seq
        writing++
        try {
            val out = run()
            lastWrite = ++seq
            writing--
            // R25: a read was dropped while writes were under way: one read after the LAST of them ended, also when it succeeded.
            if (writing == 0 && readOwed) {
                readOwed = false
                scope.launch { read() }
            }
            return out
        } catch (e: Throwable) {
            writing--
            // A failure sends its one read (and it covers a read that is owed, unless another write is still under way: that one's end owes it).
            if (e !is CancellationException) {
                if (writing == 0) readOwed = false
                scope.launch { read() }
            } else if (writing == 0 && readOwed) {
                // a write called off (the sheet was closed) still pays the read that was dropped for it
                readOwed = false
                scope.launch { read() }
            }
            throw e
        }
    }

    fun rowWrite(id: String): RowWrite {
        val mine = (rows[id] ?: 0) + 1
        rows[id] = mine
        return RowWrite(rows, id, mine)
    }

    fun putMoment(m: EnergyMoment, own: EnergyOwnCategory? = null, momentDate: String? = null) {
        val d = _day.value ?: return
        val rest = d.moments.filter { it.id != m.id }
        if (momentDate != null && momentDate != d.date) {
            _day.value = d.copy(moments = rest)
            return
        }
        val ownCategories = if (own != null && d.ownCategories.none { it.id == own.id }) d.ownCategories + EnergyOwnRef(own.id, own.name, own.icon, false) else d.ownCategories
        _day.value = d.copy(ownCategories = ownCategories, moments = (rest + m).sortedBy { it.at })
    }

    fun removeMoment(id: String) {
        val d = _day.value ?: return
        _day.value = d.copy(moments = d.moments.filter { it.id != id })
    }

    // ---- categories ----

    fun loadCategories() {
        val mine = ++catsSeq
        scope.launch {
            try {
                val c = api.energyCategories()
                if (mine == catsSeq) _cats.value = c
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // the grid then shows the fixed six only
            }
        }
    }

    /** #94: the list changed in Instellingen (the same list, one reader more): the grid takes it at once; a read that started before it is dropped. */
    fun adoptCategories(c: EnergyCategories) {
        catsSeq++
        _cats.value = c
    }

    /** Creates an own category and logs it (yesterday: the moment sheet first, so the caller decides with [pick]). Throws the API error on. */
    suspend fun createCategory(name: String, icon: EnergyIcon): EnergyOwnCategory {
        val created = write { api.postEnergyCategory(name, icon) }
        catsSeq++ // a read of the list that started before this one must not take the new category away again
        val c = _cats.value
        val next = EnergyCategories(c?.fixed ?: emptyList(), (c?.own ?: emptyList()).filter { it.id != created.id } + created, c?.ownMax ?: 5)
        _cats.value = next
        onCategoryCreated(next.takeIf { c != null })
        return created
    }

    // ---- logging ----

    /** One tap: the moment is at now with a client id; marker and row appear at once; a retry of the same tap is the same row. */
    fun logNow(target: LogTarget) {
        val key = target.category?.name ?: "own:${target.ownCategory}"
        val prev = attempt
        val t = nowMs()
        val again = prev != null && prev.key == key && t - prev.t < RETRY_MS
        val id = prev?.takeIf { again }?.id ?: newId()
        val at = EnergyChart.isoInstant(t.floorDiv(1000L))
        attempt = Attempt(key, id, at, t)
        val moment = EnergyMoment(id, target.category, target.ownCategory, at, null)
        putMoment(moment, target.own)
        _result.value = LogResult.Logged(id, target, at, true, t)
        startUndoTimer(t)
        val mine = rowWrite(id)
        // an ApiException is the answer, never a crash of the scope: the call's result carries it
        val call: Deferred<Result<EnergyMomentSaved>> = scope.async {
            try {
                Result.success(write { api.putEnergyMoment(id, bodyOf(moment)) })
            } catch (e: ApiException) {
                Result.failure(e)
            }
        }
        // every PUT of this id still on its way: an undo waits for all of them (a slower first PUT must not bring the row back)
        val earlier = flight[id]
        val chained: Deferred<Unit> = scope.async {
            earlier?.await()
            call.join()
        }
        flight[id] = chained
        scope.launch {
            chained.await()
            if (flight[id] === chained) flight.remove(id)
        }
        scope.launch {
            val saved = call.await().getOrNull()
            if (saved != null) {
                if (attempt?.id == id) attempt = null
                if (mine.current()) putMoment(saved.moment(), null, saved.date)
            } else if (mine.current()) {
                removeMoment(id)
                _result.value = LogResult.Failed
            }
        }
    }

    private fun startUndoTimer(stamp: Long) {
        scope.launch {
            delay(UNDO_MS)
            _result.value = when (val r = _result.value) {
                is LogResult.Logged -> if (r.stamp == stamp) r.copy(undo = false) else r
                is LogResult.Deleted -> if (r.stamp == stamp) r.copy(undo = false) else r
                else -> r
            }
        }
    }

    fun clearResult() {
        _result.value = null
    }

    fun undoLog(r: LogResult.Logged) {
        val kept = _day.value?.moments?.firstOrNull { it.id == r.id }
        if (attempt?.id == r.id) attempt = null
        removeMoment(r.id)
        val mine = rowWrite(r.id)
        _result.value = LogResult.Undone
        scope.launch {
            flight[r.id]?.await()
            try {
                write { api.deleteEnergyMoment(r.id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (!mine.current()) return@launch
                if (kept != null) putMoment(kept)
                _result.value = LogResult.Error
            }
        }
    }

    fun deleteMoment(m: EnergyMoment) {
        removeMoment(m.id)
        val mine = rowWrite(m.id)
        val t = nowMs()
        _result.value = LogResult.Deleted(m, true, t)
        startUndoTimer(t)
        scope.launch {
            try {
                flight[m.id]?.await()
                write { api.deleteEnergyMoment(m.id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (!mine.current()) return@launch
                putMoment(m)
                _result.value = LogResult.Error
            }
        }
    }

    fun undoDelete(m: EnergyMoment) {
        putMoment(m)
        _result.value = null
        val mine = rowWrite(m.id)
        scope.launch {
            try {
                val saved = write { api.putEnergyMoment(m.id, bodyOf(m)) }
                if (mine.current()) putMoment(saved.moment(), null, saved.date)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (!mine.current()) return@launch
                removeMoment(m.id)
                _result.value = LogResult.Error
            }
        }
    }

    /** Saves a moment's time and duration from the sheet. Throws the API error on (the sheet shows its failure line). */
    suspend fun saveMoment(m: EnergyMoment, at: String, minutes: Int?) {
        val mine = rowWrite(m.id)
        val saved = write { api.putEnergyMoment(m.id, EnergyMomentInput(m.category, m.ownCategory, at, minutes)) }
        if (mine.current()) putMoment(saved.moment(), null, saved.date)
    }

    /** A new moment with a chosen time (yesterday, or "Opslaan en vastleggen"). */
    suspend fun saveNewMoment(target: LogTarget, at: String, minutes: Int?) {
        val id = newId()
        val mine = rowWrite(id)
        val saved = write { api.putEnergyMoment(id, EnergyMomentInput(target.category, target.ownCategory, at, minutes)) }
        if (mine.current()) putMoment(saved.moment(), target.own, saved.date)
        _result.value = LogResult.Logged(id, target, saved.at, true, nowMs())
        startUndoTimer(nowMs())
    }

    // ---- the daily check of three parts (ADR 0035 section 2) ----

    /** The flow of a day: its date is kept, so a read that shows another date (midnight passed) closes it. */
    private fun reconcileFlow(d: EnergyDay) {
        if (shownDate != null && shownDate != d.date) _dateError.value = false
        shownDate = d.date
        val f = _check.value ?: return
        // the terms are back (CONSENT_MISSING), the date passed, or the date can no longer be changed: the flow's page is gone
        if (d.state == EnergyState.CONSENT_MISSING || d.date != flowDate || d.batteries?.editable != true) {
            _check.value = null
            _headingFocus.value += 1
        }
    }

    /** "Beginnen", "Verder" and "Aanpassen": the flow opens at [start] (0-based; the card says which). Nothing is saved by opening. */
    fun openFlow(start: Int) {
        val d = _day.value ?: return
        val b = d.batteries ?: return
        if (!b.editable || _dateError.value) return
        flowDate = d.date
        _dateError.value = false
        _check.value = CheckFlow(++flowIds, BatteryShown.clamp(b, start))
    }

    /** "Sluiten" (and the back gesture): closes at any point. A request on its way is not cancelled: the day takes its 200 body either way. */
    fun closeFlow() {
        if (_check.value == null) return
        _check.value = null
        _headingFocus.value += 1
    }

    /** One tap: [i] is the answer's index (0-4; on the tenth screen 0 = Ja, 1 = Nee). The stored answer moves on without a request (B5). */
    fun choose(i: Int) {
        val f = _check.value ?: return
        val b = _day.value?.batteries ?: return
        if (f.busy != null) return
        if (BatteryShown.stored(b, f.step) == i) {
            advance(f, saved = true)
            return
        }
        val patch = BatteryShown.patch(b, f.step, i) ?: return
        val date = flowDate ?: return
        _check.value = f.copy(busy = i, failed = null, saved = false)
        scope.launch {
            try {
                saveBatteries(date, patch)
                // a late answer after the flow was closed (or another one opened) changes no screen
                val now = _check.value?.takeIf { it.id == f.id } ?: return@launch
                advance(now.copy(busy = null), saved = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                val now = _check.value?.takeIf { it.id == f.id } ?: return@launch
                if (e.kind == ApiException.Kind.HTTP && e.code == BATTERY_INVALID && e.field == "date") {
                    // midnight passed with the flow open: it closes, the failed write sent the one re-read, the card says so (B8)
                    _check.value = null
                    _dateError.value = true
                    _headingFocus.value += 1
                } else {
                    _check.value = now.copy(busy = null, failed = i)
                }
            }
        }
    }

    /** The JVM snapshots show a screen of the flow in a state a tap would reach (saved cue, failed answer, answer on its way); the snapshot start hook and the UI tests call it, the app never does. */
    fun forSnapshotFlowState(saved: Boolean = false, failed: Int? = null, busy: Int? = null) {
        _check.value = _check.value?.copy(saved = saved, failed = failed, busy = busy)
    }

    /** The JVM snapshots show the card after a refused date (midnight passed under an open flow); nothing else calls it. */
    fun forSnapshotDateError() { _dateError.value = true }

    /** "Opnieuw": sends the answer that failed again. */
    fun retryChoose() {
        val i = _check.value?.failed ?: return
        choose(i)
    }

    /** "Sla over" (nothing stored) and "Volgende" (a stored answer): the next screen, no cue; on the tenth screen the flow closes. */
    fun next() {
        val f = _check.value ?: return
        if (f.busy != null) return
        advance(f, saved = false)
    }

    /** "Vorige": the earlier screen with its stored answer selected. */
    fun back() {
        val f = _check.value ?: return
        if (f.busy != null || f.step == 0) return
        _check.value = f.copy(step = f.step - 1, failed = null, saved = false)
    }

    private fun advance(f: CheckFlow, saved: Boolean) {
        val b = _day.value?.batteries
        if (b == null || f.step >= BatteryShown.lastStep(b)) {
            _check.value = null
            _headingFocus.value += 1
        } else {
            _check.value = f.copy(step = f.step + 1, busy = null, failed = null, saved = saved)
        }
    }

    /** One tap's PUT: the 200 body is the date's new `batteries`; only the newest write's body applies, and only to the day it belongs to. */
    private suspend fun saveBatteries(date: String, patch: BatteriesWrite) {
        val mine = ++batterySeq
        val saved = write {
            // an older write's answer: the newer one failed or came first, so what the server holds is unknown (B10): the day is owed one read,
            // which `write` sends when the last write has settled, together with any read dropped meanwhile (R25)
            api.putEnergyBatteries(date, patch).also { if (mine != batterySeq) readOwed = true }
        }
        if (mine == batterySeq) _day.value = _day.value?.copy(batteries = saved)
    }

    private fun bodyOf(m: EnergyMoment) = EnergyMomentInput(m.category, m.ownCategory, m.at, m.minutes)

    companion object {
        const val POLL_MS = 5 * 60_000L
        val BACKOFF_MS = listOf(10_000L, 30_000L)
        const val UNDO_MS = 10_000L
        const val RETRY_MS = 60_000L
        const val LIST_CAP = 8
    }
}

/** `GET /api/energy/patterns`: read on open and on Retry; the error shows only while nothing was ever shown; no poll. */
class EnergyPatternsStore(private val scope: CoroutineScope, private val api: OpenCoachApi) {
    private val _data = MutableStateFlow<EnergyPatterns?>(null)
    val data: StateFlow<EnergyPatterns?> = _data.asStateFlow()
    private val _status = MutableStateFlow(DayStatus.LOADING)
    val status: StateFlow<DayStatus> = _status.asStateFlow()
    private var seq = 0
    private var applied = 0

    fun load() {
        val mine = ++seq
        scope.launch {
            try {
                val p = api.energyPatterns()
                if (mine > applied) {
                    applied = mine
                    _data.value = p
                    _status.value = DayStatus.READY
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (_data.value == null) _status.value = DayStatus.ERROR
            }
        }
    }

    fun retry() {
        _status.value = DayStatus.LOADING
        load()
    }
}

/** The device's hour of day (0-23) at an epoch millisecond. */
fun deviceHourAt(epochMs: Long): Int {
    val s = epochMs.floorDiv(1000L)
    return ((s + dev.opencoach.mobile.format.deviceUtcOffsetSeconds(s)).mod(86400L) / 3600).toInt()
}

object EnergyIds {
    /** A random version-4 UUID for a new moment (the client picks the id, ADR 0034 section 9). */
    fun newMomentId(): String {
        val b = Random.nextBytes(16)
        b[6] = ((b[6].toInt() and 0x0f) or 0x40).toByte()
        b[8] = ((b[8].toInt() and 0x3f) or 0x80).toByte()
        val h = b.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}"
    }
}
