package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.MessageState
import dev.opencoach.mobile.api.WeekMessage
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.text.MessageFace
import dev.opencoach.mobile.text.MessagePlace
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.text.PlanningLine
import dev.opencoach.mobile.text.ServedMessage
import dev.opencoach.mobile.text.WeekMessageRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What a tap on the message asks (ADR 0051 section 8.3); the flow runs one at a time. [control] = the button that asks it. */
enum class MessageAsk(val control: MessageFocus) {
    ACCEPT(MessageFocus.ACCEPT), SKIP(MessageFocus.SKIP), UNDO(MessageFocus.UNDO), STOP(MessageFocus.STOP), BACK(MessageFocus.BACK), RESUME(MessageFocus.RESUME)
}

/** A call on its way ([failed] = false) or one that did not arrive: "Niet opgeslagen." + "Opnieuw" repeats [ask]; [demo] = a demo server refused it (no "Opnieuw"). */
data class MessageCall(val ask: MessageAsk, val failed: Boolean = false, val demo: Boolean = false)

/** The control that takes the focus after a change that came from the person's own tap (an answer that lands elsewhere takes none). */
enum class MessageFocus { LINE, ACCEPT, SKIP, UNDO, STOP, BACK, RESUME }

/**
 * The one message card of this visit (ADR 0051 section 8.3). [served] is the data the card draws from and [face] the line it says now; [own] = the
 * face is the SAVED result of the person's own tap, which decides for this visit (a tap that runs or failed is not a result yet). [swaps] counts the
 * changes of the controls: the screens give the new ones their 400 ms rest.
 */
data class MessageStand(
    val served: ServedMessage,
    val face: MessageFace,
    val own: Boolean = false,
    val stopped: Boolean = false,
    val resumed: Boolean = false,
    /** The line "Weer sturen" says once saved (the store's own: "Vanavond rond 18:00" when the next proposal is today's, else `planning.resumed`). */
    val resumeLine: PlanningLine = PlanningLine.RESUMED,
    val undoOver: Boolean = false,
    val call: MessageCall? = null,
    val focus: MessageFocus? = null,
    val focusN: Int = 0,
    val swaps: Int = 0,
) {
    val running: Boolean get() = call != null && !call.failed

    /** True when [other] is what this card says already; the lines of "Nooit meer sturen" and "Weer sturen" are of this visit only, the server has no such state. */
    fun says(other: ServedMessage): Boolean = !stopped && !resumed && face == other.face && served.copy(face = face).same(other)
}

/**
 * ADR 0051 H22 to H26 and the table of section 8.3 as one state machine, in the shape of the web's `useWeekMessage`: when a served message is put in,
 * what a tap does and says, what the 409s mean. It owns no data: the weeks live in [PlanStore] (the newest read or `set` wins there), the pause in
 * [FunctionsStore]. The flow reads what the weeks serve by itself; the screen says when the page is at its top ([atTop]), when Vandaag opens, comes back
 * or is refreshed ([frontRead], [comingToFront]), that the weeks changed ([follow]), and passes the taps on.
 *
 * Three rules carry the table:
 * - ONLY A FRONT READ PUTS A CARD IN ([frontRead]), at the top of the page, and never Monday's while a change proposal stands in its place (H10).
 * - THE NEWER ONE WINS. Everything has a stamp ([PlanStore.stamp]): a card made from a served week carries the stamp of that week's read, a saved answer
 *   of the person the moment it was saved. What the weeks serve changes the card only with a later stamp ([land]).
 * - WHILE A CALL RUNS NOTHING CHANGES. A read that landed meanwhile is looked at when the call failed, and read again when it was saved.
 */
class WeekMessageFlow(
    private val scope: CoroutineScope,
    private val plan: PlanStore,
    private val functions: () -> FunctionsStore?,
) {
    private val _stand = MutableStateFlow<MessageStand?>(null)
    val stand: StateFlow<MessageStand?> = _stand.asStateFlow()

    private val _noteAsks = MutableStateFlow(0)
    /**
     * Rises when the coach's note has to be asked for (H21: while a Sunday message stands the server answers `NONE`): a Sunday message went to nothing on
     * the open page, and nothing else reads the note at that moment. Not for a line that stays, not for Monday's, not on a new day.
     */
    val noteAsks: StateFlow<Int> = _noteAsks.asStateFlow()

    /** True while the page stands at its top; the screen keeps it current. Reaching the top changes nothing by itself: the next read that lands does. */
    var atTop: Boolean = true

    private var frontToken = 0
    /** The front read under way came with a read of the note (the app came to the front, the pull): the note is not asked for a second time. */
    private var noteReadToo = false
    /** A new local day started and no read has landed on it yet: that first answer counts wherever the page is scrolled. */
    private var dayStart = false
    /** How new the card is: the stamp of the read it was made from, or of the moment the person's own answer was saved. */
    private var standStamp = 0L
    private var day: String = plan.todayDate()
    private var tapDay: String? = null
    private var firstTap: MessageFocus = MessageFocus.ACCEPT
    private var resetAfterCall = false
    /** [landings] when the running call left. */
    private var landingsAtCall = 0

    private fun weekOf(loader: Loader<WeekResponse>): WeekResponse? = (loader.state.value as? LoadState.Data)?.value
    private fun currentServed(): ServedMessage? = WeekMessageRules.served(weekOf(plan.thisWeek), weekOf(plan.nextWeek), plan.todayDate())
    private fun landings(): Int = plan.thisWeek.landings + plan.nextWeek.landings

    /** Another card, or none: its controls rest (M9). [stamp] says how new it is. */
    private fun put(next: MessageStand?, stamp: Long) {
        standStamp = stamp
        _stand.value = next?.copy(swaps = (_stand.value?.swaps ?: 0) + 1)
    }

    /** The same card with something else beside it (a call that starts or failed, newer rows): no control took another's place. */
    private fun update(next: MessageStand) { _stand.value = next }

    // ---- What the weeks bring ----

    /**
     * THE FRONT READ (ADR 0051 H22, M10): the one moment a card may be put in. The rule, whole:
     *
     * 1. These events open one, nothing else does (not Week, not a check-in's own reads, not a saved workout, not a pop of a pushed page):
     *    the first opening of Vandaag and coming back to its tab (both a new visit, so a new flow), the app coming to the front ([comingToFront]), the
     *    pull (at once), and ↻, "Nu ophalen" and ⌘R while Vandaag is shown, those three when their fetch has ENDED, whatever came of it: also with a
     *    failure and when it did not start ([TodayStore.frontFetches]). The refreshes are [hard]; [noteReadToo] says that the event reads the coach's note itself.
     * 2. It wants both weeks. A week whose data is fresh enough (nothing needed reading) counts as landed; a read under way is waited for.
     * 3. It ends when both weeks have landed or failed, offers exactly once what the weeks serve then, with [atTop] of THAT moment, and is closed.
     *    A newer front read that opens first takes over the offer; the older one offers nothing. A message it did not put in waits for the next one.
     * 4. Kept data may be shown at once (young data of this local day only), without closing the read: its end can still replace or take away that card.
     * 5. Every other read or `set` never puts a card in ([changed]); it may change one that stands, by the rules of [land].
     */
    fun frontRead(hard: Boolean, noteReadToo: Boolean = false) {
        val mine = ++frontToken
        this.noteReadToo = noteReadToo
        // Kept data goes first: its stamp is older than that of any read on its way, so what lands (a plan taken on the web) is newer than the card.
        if (_stand.value == null && atTop && !dayStart) currentServed()?.let { s -> if (plan.loaderOf(s.week)?.isStale() == false && mayGoIn(s)) adopt(s) }
        if (hard) plan.reloadWeeksKeeping() else plan.reloadWeeksIfStale()
        scope.launch {
            plan.thisWeek.awaitRead()
            plan.nextWeek.awaitRead()
            if (frontToken != mine) return@launch
            land(front = true)
            this@WeekMessageFlow.noteReadToo = false
            if (weekOf(plan.thisWeek) != null || weekOf(plan.nextWeek) != null) dayStart = false
        }
    }

    /** The weeks changed: a card that stands may change or go (never one put in; see [frontRead] 5). */
    fun changed() = land(front = false)

    /** Calls [changed] for every read or `set` of the weeks that lands, as long as the page is there; a read that starts or fails is none. */
    suspend fun follow() {
        fun landed() = plan.thisWeek.startedAt to plan.nextWeek.startedAt
        var seen = landed()
        combine(plan.thisWeek.state, plan.nextWeek.state) { _, _ -> }.collect {
            val now = landed()
            if (now != seen) { seen = now; changed() }
        }
    }

    /** Monday's place is the next-step place, where a change proposal ranks higher (H10, H22): the message then waits for the next front read. */
    private fun mayGoIn(served: ServedMessage): Boolean =
        served.place != MessagePlace.MONDAY || weekOf(plan.thisWeek)?.let { PlanText.nearProposal(it, plan.todayDate(), plan.results.value.keys) } == null

    /**
     * What the weeks serve now, held against the card. Never while a call runs.
     *
     * - no card: put in only at the end of a [front] read, at the top of the page (or anywhere as the first answer of a new day), when it [mayGoIn];
     * - the same state: a newer week refreshes what the card draws (a session changed in Week), without a rest for its controls;
     * - another state, and newer than the card: replaces it at the top of the page, the person's own line too (a plan answered in Week or on the web);
     *   after a failed call wherever the page is scrolled. It stays in the place where the card stood;
     * - no message in BOTH weeks, both newer than the card (a week that failed says nothing): an open card goes, at the top of the page. A line, and a
     *   card the person's own undo brought back, stay for the visit, also after a failed call.
     */
    private fun land(front: Boolean) {
        val cur = _stand.value
        if (cur?.running == true) return
        val served = currentServed()
        if (cur == null) {
            if (front && served != null && (atTop || dayStart) && mayGoIn(served)) adopt(served)
            return
        }
        if (served == null) {
            val loaders = listOf(plan.thisWeek, plan.nextWeek)
            if (cur.face == MessageFace.OPEN && !cur.own && atTop && loaders.all { weekOf(it) != null && it.startedAt > standStamp }) goes(cur)
            return
        }
        val stamp = plan.stampOf(served.week)
        if (stamp <= standStamp) return
        if (cur.says(served)) {
            standStamp = stamp
            update(cur.copy(served = served.copy(place = cur.served.place)))
        } else if (atTop || cur.call?.failed == true) adopt(served.copy(place = cur.served.place))
    }

    /** The card says what the server serves, as new as the read that brought it (never newer: another read may be on its way already). */
    private fun adopt(served: ServedMessage) = put(MessageStand(served, served.face), plan.stampOf(served.week))

    private fun goes(cur: MessageStand) {
        put(null, plan.stamp())
        if (cur.served.place == MessagePlace.SUNDAY && !noteReadToo) _noteAsks.value += 1
    }

    /**
     * The app came to the front (an event of [frontRead]; the note is read with it). A later local day starts a new visit, wherever the page is
     * scrolled; a tap made on the new day keeps its result, and a call that still runs finishes first. Only here is the day looked at: while the app
     * stays in front the card does not move at midnight.
     */
    fun comingToFront() {
        val today = plan.todayDate()
        if (today != day) {
            day = today
            if (_stand.value?.running == true) { resetAfterCall = true; return }
            if (tapDay != today) { reset(); return }
        }
        frontRead(hard = false, noteReadToo = true)
    }

    /** A new day: what stood goes, and what the weeks hold is yesterday's, so they are read again before anything is offered. */
    private fun reset() {
        resetAfterCall = false
        put(null, plan.stamp())
        tapDay = null
        dayStart = true
        frontRead(hard = true, noteReadToo = true)
    }

    // ---- The taps ----

    fun accept() = ask(MessageAsk.ACCEPT)
    fun skip() = ask(MessageAsk.SKIP)
    fun undo() = ask(MessageAsk.UNDO)
    fun stop() = ask(MessageAsk.STOP)
    fun back() = ask(MessageAsk.BACK)
    fun resume() = ask(MessageAsk.RESUME)

    /** "Opnieuw": the same call again; nothing when the last call did not fail. */
    fun retry() {
        val c = _stand.value?.call ?: return
        if (c.failed && !c.demo) ask(c.ask)
    }

    /** "Bekijk in Week ›": the page opens (the caller), the plan is reported as looked at; losing it costs nothing. The running call goes on. */
    fun looked() {
        val cur = _stand.value ?: return
        val id = cur.served.message.planId ?: return
        if (cur.face == MessageFace.OPEN) plan.looked(id)
    }

    private fun ask(ask: MessageAsk) {
        val cur = _stand.value ?: return
        if (cur.running) return // both buttons rest; a double tap is one call
        val repeat = cur.call?.failed == true
        tapDay = plan.todayDate()
        day = tapDay ?: day
        landingsAtCall = landings()
        if (!repeat && (ask == MessageAsk.ACCEPT || ask == MessageAsk.SKIP)) firstTap = ask.control
        // A refused undo stays refused (the note and the missing link) until the person asks to undo again.
        update(
            cur.copy(
                call = MessageCall(ask), undoOver = cur.undoOver && ask != MessageAsk.UNDO,
                focus = if (repeat) ask.control else cur.focus, focusN = if (repeat) cur.focusN + 1 else cur.focusN,
            ),
        )
        scope.launch {
            try {
                when (ask) {
                    MessageAsk.ACCEPT -> doAccept(cur)
                    MessageAsk.SKIP -> doSkip(cur)
                    MessageAsk.UNDO -> doUndo(cur)
                    MessageAsk.STOP -> doSave(cur, ask, on = false)
                    MessageAsk.BACK, MessageAsk.RESUME -> doSave(cur, ask, on = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                when {
                    e.status == 404 || (e.status == 409 && e.code == "NOT_A_DRAFT") -> truth(cur, ask)
                    ask == MessageAsk.UNDO && e.status == 409 && e.code in UNDO_REFUSED -> {
                        // Nothing was saved, so the card is as new as it was; "Je week ›" may take the link's place, so it rests.
                        val c = now(cur)
                        put(c.copy(call = null, undoOver = true, focus = MessageFocus.LINE, focusN = c.focusN + 1), standStamp)
                        readAgainIfLate()
                    }
                    else -> fail(cur, ask, demo = e.isDemoReadOnly)
                }
            }
            finishCall()
        }
    }

    private fun now(fallback: MessageStand): MessageStand = _stand.value ?: fallback

    private fun finishCall() {
        if (resetAfterCall && tapDay != day) { reset(); return }
        resetAfterCall = false
        // A read that landed while the call ran was not looked at: after a failure it may say what is true (the web's `waiting`).
        if (_stand.value?.call?.failed == true) land(front = false)
    }

    /** The answer was saved: it decides from this moment on. */
    private fun saved(next: MessageStand) = put(next.copy(call = null, own = true), plan.stamp())

    /** A read that landed while the call ran is older than its answer: the weeks are read again. */
    private fun readAgainIfLate() { if (landings() != landingsAtCall) plan.reloadWeeksKeeping() }

    private fun fail(cur: MessageStand, ask: MessageAsk, demo: Boolean = false) {
        update(now(cur).copy(call = MessageCall(ask, failed = true, demo = demo)))
    }

    /**
     * 409 NOT_A_DRAFT or 404: read both weeks and show what is true at once, with no error line. Only when the read of the message's own week failed (the
     * other week says nothing about it) nobody knows the truth: "Opnieuw". The focus goes where the person's tap led: the line when the truth is a
     * line, the first button when it is an open proposal.
     */
    private suspend fun truth(cur: MessageStand, ask: MessageAsk) {
        val (thisWeek, nextWeek) = plan.readWeeksLanded()
        landingsAtCall = landings() // looked at here
        if (cur.served.week.week !in listOf(thisWeek?.week, nextWeek?.week)) { fail(cur, ask); return }
        val c = now(cur)
        val served = WeekMessageRules.served(thisWeek, nextWeek, plan.todayDate())
        if (served == null) { goes(c); return }
        val focus = if (served.face == MessageFace.OPEN) firstTap else MessageFocus.LINE
        put(MessageStand(served.copy(place = c.served.place), served.face, focus = focus, focusN = c.focusN + 1), plan.stampOf(served.week))
    }

    private fun message(of: WeekResponse, cur: MessageStand, state: MessageState): WeekMessage = of.message ?: cur.served.message.copy(state = state)

    private suspend fun doAccept(cur: MessageStand) {
        val id = cur.served.message.planId ?: return fail(cur, MessageAsk.ACCEPT)
        val week = plan.takeFromMessage(id)
        val served = ServedMessage(cur.served.place, MessageFace.TAKEN, message(week, cur, MessageState.TAKEN), week)
        saved(MessageStand(served, MessageFace.TAKEN, focus = MessageFocus.LINE, focusN = now(cur).focusN + 1))
        readAgainIfLate()
    }

    private suspend fun doSkip(cur: MessageStand) {
        val id = cur.served.message.planId ?: return fail(cur, MessageAsk.SKIP)
        plan.skipFromMessage(id)
        val served = ServedMessage(cur.served.place, MessageFace.SKIPPED, cur.served.message.copy(state = MessageState.SKIPPED), cur.served.week)
        saved(MessageStand(served, MessageFace.SKIPPED, focus = MessageFocus.LINE, focusN = now(cur).focusN + 1))
        plan.reloadWeeksKeeping() // a failed read leaves the line
    }

    private suspend fun doUndo(cur: MessageStand) {
        val id = cur.served.message.planId ?: return fail(cur, MessageAsk.UNDO)
        val answer = if (cur.face == MessageFace.TAKEN) "TAKEN" else "SKIPPED"
        val week = plan.reopenFromMessage(id, answer)
        val served = ServedMessage(cur.served.place, MessageFace.OPEN, message(week, cur, MessageState.OPEN), week)
        saved(MessageStand(served, MessageFace.OPEN, focus = firstTap, focusN = now(cur).focusN + 1))
        readAgainIfLate()
    }

    /** "Nooit meer sturen", "Zet terug" and "Weer sturen": `PUT /api/functions/planning`, saved through the one functions store. */
    private suspend fun doSave(cur: MessageStand, ask: MessageAsk, on: Boolean) {
        val fs = functions()
        if (fs == null || fs.live.value?.view?.planning == null) return fail(cur, ask)
        val before = fs.planningTap.value?.n ?: 0L
        fs.savePlanning(on, viaSwitch = false, resume = ask == MessageAsk.RESUME)
        // The newest tap owns the answer: when it is another tap's (Functies, the other answer) ours was not saved as asked, so "Opnieuw" asks again.
        val tap = fs.planningTap.first { t -> t != null && t.n > before && t.state != PlanningTapState.SAVING }
        if (tap?.on != on) return fail(cur, ask)
        if (tap.state != PlanningTapState.DONE) return fail(cur, ask, demo = tap.demo)
        val c = now(cur)
        // The line is the one the store says (a pause ended before tonight's 18:00 says "Vanavond", else `planning.resumed`).
        saved(
            when (ask) {
                MessageAsk.STOP -> c.copy(stopped = true, focus = MessageFocus.LINE, focusN = c.focusN + 1)
                MessageAsk.BACK -> c.copy(stopped = false, focus = MessageFocus.LINE, focusN = c.focusN + 1)
                else -> c.copy(resumed = true, resumeLine = tap.line ?: PlanningLine.RESUMED, focus = MessageFocus.LINE, focusN = c.focusN + 1)
            },
        )
        // The answer holds no week: what the weeks still hold (the pause, the skipped proposal) is of before it, and the next visit would show it again.
        plan.reloadWeeksKeeping()
    }

    companion object {
        private val UNDO_REFUSED = setOf("UNDO_OVER", "PLAN_IN_USE", "DRAFT_EXISTS")
    }
}
