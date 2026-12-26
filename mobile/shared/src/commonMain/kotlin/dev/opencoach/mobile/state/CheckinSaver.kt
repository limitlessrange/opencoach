package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.BodyAnswer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the person tapped on one track of the check-in card: an energy step (1 = Leeg … 5 = Vol) or a spot's answer. */
sealed interface CheckinAnswer {
    data class Energy(val level: Int) : CheckinAnswer
    data class Spot(val answer: BodyAnswer) : CheckinAnswer
}

/** Where one track stands: its last tap is under way ([Pending]), stored ([Saved]) or lost ([Failed], with the tapped value). */
sealed interface TrackState {
    data object Pending : TrackState
    data object Saved : TrackState
    /**
     * [retrying]: "Opnieuw" sent [value] again and has no answer yet (the button stays in place and is not usable). [offline]: the server gave
     * no answer (no connection, or none within the time a save gets), so the line names that cause (`checkin.failedOffline`).
     */
    data class Failed(val value: CheckinAnswer, val retrying: Boolean, val offline: Boolean = false) : TrackState
    /**
     * The server refused [value] for good (409 `NO_FOLLOW_UP`: the spot was removed elsewhere meanwhile; v5 section 13.5 "Refused for good"):
     * no "Opnieuw", and it is not held ([SaverView.heldKeys]), so the next visit is without it. Ends with the next tap on that track, or the next visit.
     */
    data class Refused(val value: CheckinAnswer) : TrackState
}

/** What the card draws: the word selected per track, each track's state, and whether "Meegenomen" may stand. */
data class SaverView(
    val picked: Map<String, CheckinAnswer>,
    val tracks: Map<String, TrackState>,
    /** Every question stored and the re-read landed ("Meegenomen"). */
    val complete: Boolean,
) {
    /** A save is running, waiting or failed: the card stays open with its line, whatever the served status says (v5 section 13.5). */
    val holds: Boolean get() = heldKeys.isNotEmpty()

    /** The tracks whose save runs, waits or failed ("held", v5 section 13.5): every one of them is drawn, on the card and on its page. A refused one is not held. */
    val heldKeys: Set<String> get() = tracks.filterValues { it is TrackState.Pending || it is TrackState.Failed }.keys

    companion object {
        /** What a page sees before the day's queue exists. */
        val EMPTY = SaverView(emptyMap(), emptyMap(), false)
    }
}

/**
 * One counter for "when": a read takes its number BEFORE its request leaves, a stored answer takes one when the server confirmed it. A read
 * counts for a track only when its number is higher than the track's (v5 section 13.5, "the newest knowledge wins"). Never taken from the
 * served data.
 */
class ReadClock {
    private var n = 0L
    fun tick(): Long = ++n
}

/**
 * Design v5 section 13.5 "Saving, both clients" as a small state machine with no screen in it (the web's `lib/checkinSaver.ts`), so every
 * order of answers is tested without one.
 *
 *  - The queue belongs to the DAY and the signed-in account, not to the card ([TodayStore] holds one per date): leaving the card (another
 *    page, tab or spot) keeps the running request, the waiting tap, what was stored and the planned re-read; the card that comes back finds
 *    the same queue ([attach]). Only a new day or a log-out ends it ([end]), and nothing waiting is sent after that.
 *  - ONE request per track at a time. A tap while one is under way waits; only the LAST waiting tap is sent next, so the server never ends
 *    on an older answer than the card shows. The spot page's own save of a part goes through [tap] too, so the two never cross.
 *  - The selected word is the one tapped last, until its save fails; then it is the last answer the server STORED.
 *  - THE NEWEST KNOWLEDGE WINS, by the moment a read started ([serve]): every track remembers when its last answer was stored; a served status
 *    counts for a track only when nothing runs or waits on it and the read started AFTER that moment. One rule for every visit; a new visit
 *    clears no track.
 *  - The re-read starts [delayMs] after the last tap on any track (a tap restarts the wait) and never while a save is under way.
 *    [SaverView.complete] ("Meegenomen") is set only when every question is STORED, no save is under way or failed, and no tap came during
 *    the re-read; any tap clears it at once.
 *  - A save that gets no answer within [timeoutMs] is a failed save (the PUTs carry the same limit, so the request ends too).
 *
 * All calls come from one dispatcher (the main one), like the stores.
 */
class CheckinSaver(
    private val scope: CoroutineScope,
    initial: Map<String, CheckinAnswer>,
    /** One PUT; any exception is a failed save. */
    private val send: suspend (key: String, value: CheckinAnswer) -> Unit,
    /** The re-read of the verdict; true when it landed. */
    private val reread: suspend () -> Boolean,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val delayMs: Long = REREAD_DELAY_MS,
    private val timeoutMs: Long = SAVE_TIMEOUT_MS,
    /** Runs after every answer the server stored (ADR 0021: a T3 proposal can follow seconds later), also when the card is gone; [key] is its track. */
    private val onStored: (key: String) -> Unit = {},
    /** True while this is still the session the queue was made in (not: while the user's name is known); false after a log-out: nothing that waits is sent then. */
    private val mayStart: () -> Boolean = { true },
    /** The counter that orders reads and stores; the store passes the one its status read stamps from. */
    private val clock: ReadClock = ReadClock(),
    /** True when [send] failed because the server refused the answer for good (409 `NO_FOLLOW_UP`), never by the status alone; any other failure is retried. */
    private val refused: (Throwable) -> Boolean = { false },
) {
    private var picked: Map<String, CheckinAnswer> = initial
    private var stored: Map<String, CheckinAnswer> = initial
    /** Only [TrackState.Pending] and [TrackState.Failed]; "saved" is worked out from [savedAt] (a visit starts, no track is cleared). */
    private var tracks: Map<String, TrackState> = emptyMap()
    /** When the answer in [stored] became known (the clock): our own store, or the start of the read that served it. */
    private val storedAt = mutableMapOf<String, Long>()
    /** When this queue's own last request for a track left: a read that started before it knows nothing of a save that may have landed since. */
    private val sentAt = mutableMapOf<String, Long>()
    /** When this queue's own save of a track landed; the "Opgeslagen" line shows for the visit that began before it. */
    private val savedAt = mutableMapOf<String, Long>()
    private var viewFrom = 0L
    private val inflight = mutableMapOf<String, CheckinAnswer>()
    private val waiting = mutableMapOf<String, CheckinAnswer>()
    private var complete = false
    private var dirty = false
    private var due = false
    private var taps = 0
    private var ended = false
    private var attached = false
    private var epoch: String? = null
    private var timer: Job? = null
    private var ids: () -> List<String> = { emptyList() }
    private var canComplete: () -> Boolean = { false }
    private var observer: ((SaverView) -> Unit)? = null
    private val _view = MutableStateFlow(snapshot())
    val view: StateFlow<SaverView> = _view.asStateFlow()

    /**
     * A card (a visit of it) is on show. [epoch] names the visit and its open or "Wijzig" form: the same epoch again (the card came back
     * from a spot page or another tab within the visit) changes nothing; another one starts the view anew: "Meegenomen" and the "Opgeslagen"
     * lines of the earlier visit go, a running save, a waiting tap, a failure and the selected words stay. [ids] are this visit's question
     * keys and [canComplete] whether "Meegenomen" may show at all. Until a card has attached, "Meegenomen" never shows.
     */
    fun attach(epoch: String, ids: () -> List<String>, canComplete: () -> Boolean) {
        this.ids = ids
        this.canComplete = canComplete
        attached = true
        if (epoch != this.epoch) {
            this.epoch = epoch
            startView()
        }
    }

    /** A visit starts: "Meegenomen" and the "Opgeslagen" lines of the earlier one go. No track is cleared: a save under way, a waiting tap, a failure and the words stay. */
    fun startView() {
        complete = false
        dropRefusals()
        viewFrom = clock.tick()
        emit()
    }

    /**
     * A visit of a page (the spot page, the body page) starts: a refusal is the last visit's, "the next visit of any of the three screens is
     * without it". Nothing else changes (the page's "Opgeslagen" line is the day's, not the visit's).
     */
    fun endRefusals() {
        if (dropRefusals()) emit()
    }

    private fun dropRefusals(): Boolean {
        if (tracks.values.none { it is TrackState.Refused }) return false
        tracks = tracks.filterValues { it !is TrackState.Refused }
        return true
    }

    /** A read of the status is about to leave: its number, for [serve]. (The store's loader takes it from the same clock.) */
    fun readStarted(): Long = clock.tick()

    /**
     * A status was served, its read having started at [startedAt] ([readStarted] or the loader's stamp). A track takes the served answer
     * (selected, counted as stored) only when nothing runs or waits on it and the read started AFTER the moment its own answer became known
     * (stored, or at least sent: a request that failed may still have landed);
     * then it does not matter who gave it (the coach, another device, another page). An older read changes nothing. A failure line goes when
     * the served answer is another one than was stored before it (answered elsewhere), and stays when it is the same.
     */
    fun serve(served: Map<String, CheckinAnswer>, startedAt: Long) {
        if (ended) return
        var changed = false
        for ((key, value) in served) {
            if (inflight.containsKey(key) || waiting.containsKey(key)) continue
            if (startedAt <= maxOf(storedAt[key] ?: -1L, sentAt[key] ?: -1L)) continue
            if (stored[key] == value) continue
            picked = picked + (key to value)
            stored = stored + (key to value)
            storedAt[key] = startedAt
            savedAt.remove(key)
            tracks = tracks - key
            changed = true
        }
        if (changed) emit()
    }

    /** The day is over or the person logged out: what waits is never sent, the re-read never starts. A running request still ends by itself. */
    fun end() {
        ended = true
        waiting.clear()
        clearTimer()
    }

    /** [listener] hears every new view (the spot page's `failed` and `saved` sets), now included. */
    fun observe(listener: (SaverView) -> Unit) {
        observer = listener
        listener(snapshot())
    }

    /** The person tapped a word. */
    fun tap(key: String, value: CheckinAnswer) {
        if (closed()) return
        touch()
        picked = picked + (key to value)
        tracks = tracks + (key to TrackState.Pending)
        if (inflight.containsKey(key)) waiting[key] = value else start(key, value)
        arm()
        emit()
    }

    /** "Opnieuw": the same answer again; the button stays where it is while it sends. */
    fun retry(key: String) {
        if (closed()) return
        val t = tracks[key] as? TrackState.Failed ?: return
        if (t.retrying) return
        touch()
        picked = picked + (key to t.value)
        tracks = tracks + (key to t.copy(retrying = true))
        if (inflight.containsKey(key)) waiting[key] = t.value else start(key, t.value)
        arm()
        emit()
    }

    /** True when the queue is over: ended by a new day, or the session it was made in is gone (then it ends here). */
    private fun closed(): Boolean {
        if (!ended && !mayStart()) end()
        return ended
    }

    private fun touch() {
        taps++
        complete = false
        due = false
    }

    private fun busy() = inflight.isNotEmpty()

    private fun start(key: String, value: CheckinAnswer) {
        inflight[key] = value
        sentAt[key] = clock.tick()
        scope.launch {
            var refusedNow = false
            var noAnswer = false
            val ok = try {
                withTimeoutOrNull(timeoutMs) { send(key, value); true } ?: false.also { noAnswer = true }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                refusedNow = refused(e)
                noAnswer = isOffline(e)
                false
            }
            settle(key, value, ok, refusedNow, noAnswer)
        }
    }

    private fun settle(key: String, value: CheckinAnswer, ok: Boolean, refusedForGood: Boolean, noAnswer: Boolean) {
        inflight.remove(key)
        if (ended) return
        // Not the session the queue was made in any more (a log-out, another server): the answer that landed counts, nothing that waits is sent.
        val gone = !mayStart()
        if (ok) {
            if (!gone) onStored(key)
            stored = stored + (key to value)
            val at = clock.tick()
            storedAt[key] = at
            savedAt[key] = at
            dirty = true
        } else if (refusedForGood) {
            // The spot is gone on the server: the re-read is planned as for a stored answer, so the served status stops asking the spot.
            dirty = true
        }
        var next = waiting.remove(key)
        if (next != null && ok && next == value) next = null // the same answer again: nothing to send
        if (refusedForGood) next = null // the spot is gone: the tap that waited would be refused as well
        if (gone) {
            // The tap that waited is never shown as stored: the card goes back to what the server holds.
            if (next != null) picked = stored[key]?.let { picked + (key to it) } ?: (picked - key)
            next = null
            end()
        }
        if (next != null) {
            tracks = tracks + (key to TrackState.Pending)
            start(key, next)
        } else if (ok) {
            tracks = tracks - key
        } else {
            // A failure goes back to the last answer the server STORED (D3), the line names the one that was lost.
            val back = stored[key]
            picked = if (back == null) picked - key else picked + (key to back)
            tracks = tracks + (key to if (refusedForGood) TrackState.Refused(value) else TrackState.Failed(value, retrying = false, offline = noAnswer))
        }
        if (due && !busy()) fire()
        emit()
    }

    private fun clearTimer() {
        timer?.cancel()
        timer = null
    }

    private fun arm() {
        clearTimer()
        timer = scope.launch {
            pause(delayMs)
            timer = null
            if (busy()) due = true else fire()
        }
    }

    private fun fire() {
        due = false
        if (!dirty || ended) return
        if (!mayStart()) { end(); return }
        dirty = false
        val tapsThen = taps
        scope.launch {
            val ok = try {
                reread()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (!ok || ended || !attached || tapsThen != taps || busy() || !canComplete()) return@launch
            // Only the questions of this visit count: a spot failed earlier and answered elsewhere since does not hold "Meegenomen" back.
            val questions = ids()
            if (questions.any { tracks[it] is TrackState.Failed || tracks[it] is TrackState.Refused }) return@launch
            if (!questions.all { stored.containsKey(it) }) return@launch
            complete = true
            emit()
        }
    }

    /** "Saved" is this visit's: an own save that landed after the visit began, on a track with nothing running or failed. */
    private fun snapshot(): SaverView {
        val saved = savedAt.filter { (key, at) -> at > viewFrom && !tracks.containsKey(key) }.keys
        return SaverView(picked, tracks + saved.associateWith { TrackState.Saved }, complete)
    }

    private fun emit() {
        val v = snapshot()
        _view.value = v
        observer?.invoke(v)
    }

    companion object {
        /** The server's code for "this spot is not open any more" (a 409 on a follow-up PUT). */
        const val NO_FOLLOW_UP = "NO_FOLLOW_UP"

        /**
         * A save the server refused for good: a 409 with the code `NO_FOLLOW_UP`. The code decides, never the status alone: a 409 with another
         * code, a 5xx, a timeout and a missing connection are all retried with "Opnieuw".
         */
        fun isRefused(e: Throwable): Boolean = e is ApiException && e.status == 409 && e.code == NO_FOLLOW_UP

        /** A save the server gave no answer to: the request itself failed (no connection, or the request's own time-out). An odd or an error answer is an answer. */
        fun isOffline(e: Throwable): Boolean = e is ApiException && e.kind == ApiException.Kind.NETWORK

        /** D2: the verdict is read again 1.2 s after the last tap, so it changes once. */
        const val REREAD_DELAY_MS = 1200L

        /**
         * A check-in save that gets no answer is a failed save after this long (web: 10 s). The two PUTs carry it as the request and
         * socket time-out ([dev.opencoach.mobile.api.SAVE_TIMEOUT_MS]); the saver ends the wait too, whatever the engine does.
         */
        const val SAVE_TIMEOUT_MS = dev.opencoach.mobile.api.SAVE_TIMEOUT_MS
    }
}
