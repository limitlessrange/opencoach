package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.deviceMinuteOfDay
import dev.opencoach.mobile.text.PlanText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Which of the two loaded weeks Week shows. */
enum class WeekSlot { THIS, NEXT }

/** What a proposal card says after a decision, for the rest of the visit (week-coach.md section 6). */
enum class ProposalResult { ACCEPTED, KEPT, CLOSED }

/** Why the day list of "Verplaats naar…" stays open (ADR 0021 R44.7): the server refused the day (422), or the write did not arrive. */
enum class MoveOutcome { REFUSED, FAILED }

/**
 * Week (ADR 0021 section 9, week-coach.md): this week and next week (two GETs, so the switch is instant), the draft
 * lifecycle, status taps, proposal decisions (shared by Week, Vandaag and the chat) and the weight row.
 *
 * Polling: while the selected week's `draft.status` is GENERATING and the screen is visible ([setVisible]), the week is
 * read every 3 s ([POLL_MS]); it stops by itself when the plan is no longer generating, when the screen is hidden and
 * when it is replaced. Every write that answers with a week replaces it without another GET.
 */
class PlanStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** The device's local date "2026-11-29"; the server's zone is the sync zone, which this app assumes it shares. */
    private val today: () -> String,
    /** The app language code, sent with every draft POST (R5). */
    private val language: () -> String,
    /** Waits between polls and re-reads; tests pass a no-op. */
    private val pause: suspend (Long) -> Unit = { delay(it) },
    /** Minutes since local midnight, for the "now" mark on today's strip; the harnesses pin it. */
    private val minuteOfDay: () -> Int = ::deviceMinuteOfDay,
    /** The weeks' clock for "answered on this local day" ([Loader]); tests pass their own. */
    nowMs: () -> Long = Freshness::nowMs,
    dayOf: (Long) -> Long = Freshness::dayOf,
) {
    private var stampN = 0L

    /** A number that only rises: the weeks take one before a read leaves or a `set` lands, so "newer" is a comparison ([stampOf]). */
    fun stamp(): Long = ++stampN

    val thisWeek: Loader<WeekResponse> = Loader(scope, nowMs, dayOf, ::stamp) { api.week(null).also { schedulePollCheck() } }
    val nextWeek: Loader<WeekResponse> = Loader(scope, nowMs, dayOf, ::stamp) { api.week(PlanText.nextWeekId(today())).also { schedulePollCheck() } }

    /** The loader that holds this very document (not one with the same week id: right after midnight both can hold the same week, one of them old). */
    fun loaderOf(week: WeekResponse): Loader<WeekResponse>? = when {
        weekOf(nextWeek) === week -> nextWeek
        weekOf(thisWeek) === week -> thisWeek
        else -> null
    }

    /** The stamp of the read (or `set`) [week] came with; 0 = it is not on show any more. */
    fun stampOf(week: WeekResponse): Long = loaderOf(week)?.startedAt ?: 0L

    private fun weekOf(loader: Loader<WeekResponse>): WeekResponse? = (loader.state.value as? LoadState.Data)?.value
    val weight: Loader<WeightResponse> = Loader(scope) { api.weight() }
    val action = ActionStatus()

    private val _selected = MutableStateFlow(WeekSlot.THIS)
    val selected: StateFlow<WeekSlot> = _selected.asStateFlow()

    private val _results = MutableStateFlow<Map<Long, ProposalResult>>(emptyMap())
    /** Proposals decided in this visit, with the line their card shows now. */
    val results: StateFlow<Map<Long, ProposalResult>> = _results.asStateFlow()

    private val _failed = MutableStateFlow<Set<Long>>(emptySet())
    /** Proposals whose last write failed ("Niet opgeslagen · Opnieuw"). */
    val proposalFailed: StateFlow<Set<Long>> = _failed.asStateFlow()

    private val _statusFailed = MutableStateFlow<Map<Long, ItemStatus>>(emptyMap())
    /** Workouts whose last status tap failed, with the tap to repeat ("Niet opgeslagen · Opnieuw"); the track shows the stored status again. */
    val statusFailed: StateFlow<Map<Long, ItemStatus>> = _statusFailed.asStateFlow()

    /** The device's local date, "2026-12-01" (the screens decide past, today and later by it). */
    fun todayDate(): String = today()

    /** Minutes since local midnight on the host's clock (the screens never read the system clock in composition). */
    fun nowMinute(): Int = minuteOfDay()

    private val _justAccepted = MutableStateFlow(false)
    /** True after "Neem dit plan" until the next visit: the polite line `draft.accepted`. */
    val justAccepted: StateFlow<Boolean> = _justAccepted.asStateFlow()

    private val _draftError = MutableStateFlow<String?>(null)
    /** The code of the last refused draft (`PAST_WEEK`), or null. */
    val draftError: StateFlow<String?> = _draftError.asStateFlow()

    private var visible = false
    private var poll: Job? = null

    fun loader(slot: WeekSlot): Loader<WeekResponse> = if (slot == WeekSlot.THIS) thisWeek else nextWeek
    private fun selectedLoader() = loader(_selected.value)

    /** Both weeks and the weight; Week calls this on appear and on pull to refresh. */
    fun reload() {
        thisWeek.reload()
        nextWeek.reload()
        weight.reload()
    }

    /** The soft read of [reload] for a tab appearing or the foreground: what is fresh or already being read is left alone. */
    fun reloadIfStale() {
        reloadWeeksIfStale()
        weight.reloadIfStale()
    }

    /** H22: both weeks soft; a failed read keeps what is shown only when it was answered on this local day (else the error shows, as before). */
    fun reloadWeeksIfStale() {
        thisWeek.reloadIfStale(keepOnError = true, sameDay = true)
        nextWeek.reloadIfStale(keepOnError = true, sameDay = true)
    }

    /** The state machine of one visit's message card; it runs in this store's scope, so a call still goes on when the person leaves Vandaag. */
    fun messageFlow(functions: () -> FunctionsStore?): WeekMessageFlow = WeekMessageFlow(scope, this, functions)

    /** A refresh of Vandaag (H22): both weeks (the message is on either), a failed read keeps what stands, if it was answered on this local day. */
    fun reloadWeeksKeeping() {
        thisWeek.reload(keepOnError = true, sameDay = true)
        nextWeek.reload(keepOnError = true, sameDay = true)
    }

    fun select(slot: WeekSlot) {
        _selected.value = slot
        schedulePollCheck()
    }

    /** A new visit to Week or Vandaag: the one-visit lines go away. */
    fun newVisit() {
        _results.value = emptyMap()
        _failed.value = emptySet()
        _statusFailed.value = emptyMap()
        _justAccepted.value = false
        _draftError.value = null
    }

    // ---- Polling ----

    /** The screen appeared (true) or went away (false): polling only runs while it is visible. */
    fun setVisible(value: Boolean) {
        visible = value
        updatePolling()
    }

    private fun schedulePollCheck() {
        scope.launch { updatePolling() }
    }

    private fun generating(slot: WeekSlot): Boolean =
        ((loader(slot).state.value as? LoadState.Data)?.value)?.let(PlanText::generating) == true

    private fun updatePolling() {
        val want = visible && generating(_selected.value)
        if (!want) {
            poll?.cancel()
            poll = null
            return
        }
        if (poll?.isActive == true) return
        poll = scope.launch {
            while (visible && generating(_selected.value)) {
                pause(POLL_MS)
                if (!visible) break
                val slot = _selected.value
                if (!generating(slot)) break
                try {
                    loader(slot).set(api.week(if (slot == WeekSlot.THIS) null else PlanText.nextWeekId(today())))
                } catch (_: ApiException) {
                    // A failed poll keeps the last answer; the next round tries again.
                }
            }
        }
    }

    // ---- The draft lifecycle ----

    private fun weekIdOf(slot: WeekSlot): String {
        val loaded = (loader(slot).state.value as? LoadState.Data)?.value?.week
        if (loaded != null) return loaded
        val base = CalendarDate.parse(today()) ?: return ""
        return PlanText.weekId(if (slot == WeekSlot.THIS) base else base.plusDays(7))
    }

    /** "Maak een weekplan" / "Maak een nieuw voorstel" / "Probeer opnieuw": POST /api/week/draft, then the GENERATING state. */
    fun makeDraft() {
        val slot = _selected.value
        scope.launch {
            _draftError.value = null
            val started = action.run { api.draftWeek(weekIdOf(slot), language()) }
            val code = action.error.value?.code
            if (started != null || code == "DRAFT_EXISTS") loader(slot).reload() else if (code == "PAST_WEEK") _draftError.value = code
        }
    }

    /** "Neem dit plan": the 200 week replaces the page; 409 NOT_A_DRAFT re-reads. */
    fun accept(planId: Long) {
        scope.launch {
            val week = action.run { api.acceptPlan(planId) }
            if (week != null) {
                apply(week)
                _justAccepted.value = true
                // The other week may have changed (the accepted plan of a week is archived).
                otherLoader(week.week).reload()
            } else if (action.error.value?.code == "NOT_A_DRAFT") reload()
        }
    }

    /** "Gooi weg" after its confirmation: 204, then re-read. */
    fun discard(planId: Long) {
        scope.launch {
            if (action.run { api.discardPlan(planId) } != null) {
                thisWeek.reload()
                nextWeek.reload()
            }
        }
    }

    /** R7: "Probeer opnieuw" under the Mealie line: 202, then re-read; 409 NOT_ACCEPTED re-reads too. */
    fun retryMealie(planId: Long) {
        scope.launch {
            action.run { api.retryMealieSync(planId) }
            selectedLoader().reload()
        }
    }

    // ---- Items ----

    /** One tap on the status track: PATCH, then the week is read again; a failure marks the workout. */
    fun setStatus(workoutId: Long, status: ItemStatus) = write(workoutId, status) { api.setWorkoutStatus(workoutId, status) }

    /**
     * The same tap for any item: a plan row goes to `PATCH /api/week/workouts/{id}`, an item without a plan row (ADR 0025 A15, A17: a fixed
     * session derived without a plan, a one-day extra; it has a negative id) to `PATCH /api/week/occurrences/{occurrenceId}`.
     */
    fun setStatus(w: PlannedWorkout, status: ItemStatus) {
        val occurrence = w.occurrenceId
        if (occurrence != null) write(w.id, status) { api.setOccurrenceStatus(occurrence, status) } else setStatus(w.id, status)
    }

    private fun write(key: Long, status: ItemStatus, call: suspend () -> PlannedWorkout) {
        scope.launch {
            _statusFailed.value -= key
            if (action.run { call() } != null) {
                selectedLoader().reload()
                // Vandaag reads this week's items; a status set while next week is shown must reach it too.
                if (_selected.value != WeekSlot.THIS) thisWeek.reload()
            } else _statusFailed.value += (key to status)
        }
    }

    // ---- Proposals (Week, Vandaag and the chat) ----

    /** "Pas het plan aan": the 200 week re-renders the item; 409 PROPOSAL_CLOSED says `proposal.closed` and re-reads. */
    fun acceptProposal(id: Long) {
        scope.launch {
            _failed.value -= id
            val week = action.run { api.acceptProposal(id) }
            when {
                week != null -> {
                    _results.value += id to ProposalResult.ACCEPTED
                    apply(week)
                }
                action.error.value?.code == "PROPOSAL_CLOSED" -> {
                    _results.value += id to ProposalResult.CLOSED
                    thisWeek.reload()
                }
                else -> _failed.value += id
            }
        }
    }

    private val _moveError = MutableStateFlow<Pair<Long, MoveOutcome>?>(null)
    /** The item whose last "Verplaats naar…" did not go through, and why; null = nothing to say. */
    val moveError: StateFlow<Pair<Long, MoveOutcome>?> = _moveError.asStateFlow()

    private val _moving = MutableStateFlow<Long?>(null)
    /** The item whose move is on its way (the day list waits). */
    val moving: StateFlow<Long?> = _moving.asStateFlow()

    /** The move's own write status: its refusals are said by the day list, never by the page's "Niet opgeslagen." line. */
    private val moveAction = ActionStatus()

    fun clearMoveError() { _moveError.value = null }

    /**
     * ADR 0021 R44.7: the person picked [date] for [item]. 200 -> the week is replaced (the "Verplaatsen?" card appears) and [onClosed] runs;
     * 422 MOVE_NOT_VALID -> [MoveOutcome.REFUSED], the list stays; 409 PROPOSAL_OPEN (or the plan changed under us) -> the week is read
     * again and [onClosed] runs; anything else (no network) -> [MoveOutcome.FAILED], the list stays.
     */
    fun move(item: Long, date: String, onClosed: () -> Unit) {
        scope.launch {
            _moveError.value = null
            _moving.value = item
            val week = moveAction.run { api.moveItem(item, date) }
            _moving.value = null
            val code = moveAction.error.value?.code
            when {
                week != null -> { apply(week); onClosed() }
                code == "MOVE_NOT_VALID" -> _moveError.value = item to MoveOutcome.REFUSED
                code == "PROPOSAL_OPEN" || code == "NOT_ACCEPTED" || code == "PLANNED_WORKOUT_NOT_FOUND" -> { selectedLoader().reload(); onClosed() }
                else -> _moveError.value = item to MoveOutcome.FAILED
            }
        }
    }

    /** "Hou het plan": 204. */
    fun keepProposal(id: Long) {
        scope.launch {
            _failed.value -= id
            if (action.run { api.dismissProposal(id) } != null) _results.value += id to ProposalResult.KEPT else _failed.value += id
        }
    }

    // ---- Vandaag: a check-in can cause a T3 proposal seconds later ----

    private var checkinReads: Job? = null

    /** After a check-in save: read the week at +3 s and +15 s, then stop (week-coach.md section 7). */
    fun readAfterCheckin() {
        checkinReads?.cancel()
        checkinReads = scope.launch {
            pause(3_000)
            thisWeek.reload()
            pause(12_000)
            thisWeek.reload()
        }
    }

    /**
     * A week an answer carried, stored as the week it NAMES (on a Sunday the proposal is next week's, whatever page is open): by what is loaded,
     * else by today's date, else the selected week.
     */
    fun apply(week: WeekResponse) {
        val base = CalendarDate.parse(today())
        val slot = if ((thisWeek.state.value as? LoadState.Data)?.value?.week == week.week) WeekSlot.THIS
        else if ((nextWeek.state.value as? LoadState.Data)?.value?.week == week.week) WeekSlot.NEXT
        else if (base != null && PlanText.weekId(base) == week.week) WeekSlot.THIS
        else if (base != null && PlanText.weekId(base.plusDays(7)) == week.week) WeekSlot.NEXT
        else _selected.value
        loader(slot).set(week)
        schedulePollCheck()
    }

    // ---- The week message (ADR 0051 step 2): its calls leave the page to the flow; the store only stores what the server answered ----

    /** `POST /api/week/plans/{id}/accept` for the message: the 200 week is stored as the week it names; the other week is read again. Throws what the call throws. */
    suspend fun takeFromMessage(planId: Long): WeekResponse {
        val week = api.acceptPlan(planId)
        apply(week)
        _justAccepted.value = true
        otherLoader(week.week).reload(keepOnError = true, sameDay = true)
        return week
    }

    /** `POST /api/week/plans/{id}/skip` (204). The caller reads both weeks afterwards ([readWeeks]). */
    suspend fun skipFromMessage(planId: Long) = api.skipPlan(planId)

    /** `POST /api/week/plans/{id}/reopen` with the answer the tapped line showed: the 200 week is stored as the week it names. */
    suspend fun reopenFromMessage(planId: Long, answer: String): WeekResponse = api.reopenPlan(planId, answer).also { apply(it) }

    /** `PUT /api/week/plans/{id}/looked`: fire and forget, the message is read the same either way. */
    fun looked(planId: Long) {
        scope.launch {
            try { api.lookedAtPlan(planId) } catch (_: ApiException) { /* a lost "looked" can cost one "ignored" week on the server's count, nothing the person sees now */ }
        }
    }

    /** Both weeks again (the message may be on either), keeping what is shown when a read fails; true when BOTH landed. */
    suspend fun readWeeks(): Boolean = readWeeksLanded().let { (a, b) -> a != null && b != null }

    /** [readWeeks], with what each read brought: this week and next week, null = that read did not land (a kept week is no answer). */
    suspend fun readWeeksLanded(): Pair<WeekResponse?, WeekResponse?> {
        val before = thisWeek.landings to nextWeek.landings
        reloadWeeksKeeping()
        val a = thisWeek.awaitRead() && thisWeek.landings > before.first
        val b = nextWeek.awaitRead() && nextWeek.landings > before.second
        return (if (a) weekOf(thisWeek) else null) to (if (b) weekOf(nextWeek) else null)
    }

    private fun otherLoader(week: String): Loader<WeekResponse> =
        if ((thisWeek.state.value as? LoadState.Data)?.value?.week == week) nextWeek else thisWeek

    companion object {
        const val POLL_MS = 3_000L
    }
}
