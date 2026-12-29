package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.DismissReason
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.Healing
import dev.opencoach.mobile.api.InsightsResponse
import dev.opencoach.mobile.api.Journal
import dev.opencoach.mobile.api.JournalDayKey
import dev.opencoach.mobile.api.JournalItem
import dev.opencoach.mobile.api.CoachNote
import dev.opencoach.mobile.api.NoteStatus
import dev.opencoach.mobile.api.SyncStatus
import dev.opencoach.mobile.api.Feel
import dev.opencoach.mobile.api.WorkoutDetail
import dev.opencoach.mobile.api.WorkoutFeel
import dev.opencoach.mobile.api.WorkoutList
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.text.CheckinCard
import dev.opencoach.mobile.format.deviceMinuteOfDay
import dev.opencoach.mobile.format.deviceToday
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The last failed write, for a one-line note on the screen; cleared by the next successful one. */
class ActionStatus {
    private val _error = MutableStateFlow<ApiException?>(null)
    val error: StateFlow<ApiException?> = _error.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** Forget the last failure (the screen it belonged to has changed its state). */
    fun clear() { _error.value = null }

    suspend fun <T> run(block: suspend () -> T): T? {
        _busy.value = true
        return try {
            block().also { _error.value = null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            _error.value = e
            null
        } finally {
            _busy.value = false
        }
    }
}

/**
 * A fetch that failed (D16, amended 2026-12-16), with the sync time that was on show when it did ([lastSyncedAt]; null = never synced).
 * It is shown while the status still carries that sync time: a newer one means data arrived after all, and the failure goes quiet.
 */
data class FetchFailure(val lastSyncedAt: String?) {
    fun shows(current: String?): Boolean = current == lastSyncedAt
}

/**
 * Vandaag (design v3, ADR 0014 S2): GET /api/status (verdict, three answers, healing, phase) and GET /api/home (the
 * chores: follow-up questions, the check-in target, the journal moment) in parallel, plus GET /api/dashboard for the
 * readiness slots in Alle cijfers. The check-in saves energy (PUT /api/checkin/today) and the follow-up answers
 * (PUT /api/body/today/{part}/follow-up) in one action; every write re-reads status and home. "Nu ophalen" asks for a
 * sync (POST /api/sync), waits until it has finished and re-reads.
 */
class TodayStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** False while nobody is logged in: the coach note is then not asked for (no request). */
    private val noteAllowed: () -> Boolean = { true },
    /** The clock of the status read's staleness ([Loader.isStale]); tests move it by hand. */
    nowMs: () -> Long = Freshness::nowMs,
    dayOf: (Long) -> Long = Freshness::dayOf,
    /**
     * True while this is still the session the check-in queue was made in (same log-in on the same server): false after a log-out or another
     * account, and then nothing that waits in the queue is sent. It does not ask whether the user's name is known.
     */
    private val sessionAlive: () -> Boolean = { true },
    /** Waits between sync-status polls and before the note's second read; tests pass a no-op (last: a trailing lambda is this one). */
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    /** One counter for the status read's start and for the moment an answer is stored (v5 section 13.5, the newest knowledge wins). */
    private val clock = ReadClock()
    val status = Loader(scope, nowMs, dayOf, stamp = clock::tick) { api.status() }
    val home = Loader(scope) { api.home() }
    val day = Loader(scope) { api.dashboard() }

    /** ADR 0027 N8: the answers given under the note's question. */
    val noteFeel = NoteFeelStore(scope, api)

    /**
     * ADR 0027 §3, §6: the coach's note (GET /api/coach/note). WRITING is read once more after [NOTE_REREAD_MS] (through [pause]); a
     * second WRITING stays as it is (the next normal refresh asks again). A failed read is an Error state: no card, no message.
     * A check-in, a food entry or an accepted card does not read it again (cost): only [reload] and [reloadIfStale] do.
     */
    val note = Loader(scope) {
        if (!noteAllowed()) return@Loader CoachNote()
        val first = noteFeel.reading(api::coachNote)
        if (first.status != NoteStatus.WRITING) first
        else {
            pause(NOTE_REREAD_MS)
            noteFeel.reading(api::coachNote)
        }
    }
    val action = ActionStatus()
    private val _syncing = MutableStateFlow(false)
    /** True while "Nu ophalen" runs. */
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()
    private val healings = mutableMapOf<String, Loader<Healing>>()

    fun reload() {
        status.reload()
        home.reload()
        day.reload()
        note.reload()
    }

    /** The soft read of [reload] for the app coming back to the foreground. */
    fun reloadIfStale() {
        status.reloadIfStale()
        home.reloadIfStale()
        day.reloadIfStale()
        note.reloadIfStale()
    }

    /** The coach changed what Vandaag shows: everything it reads is read again, hard (answers, chores, readiness, healing pages). */
    fun reloadAll() {
        reload()
        healings.values.forEach { it.reload() }
    }

    /** After a write: the answers and the chores. */
    private fun reread() {
        status.reload()
        home.reload()
        healings.values.forEach { it.reload() }
    }

    private val histories = mutableMapOf<dev.opencoach.mobile.api.HistoryRange, Loader<dev.opencoach.mobile.api.History>>()

    /** The detail pages' range control (v4 D24): GET /api/history?days=, kept per range. */
    fun history(range: dev.opencoach.mobile.api.HistoryRange): Loader<dev.opencoach.mobile.api.History> =
        histories.getOrPut(range) { Loader(scope) { api.history(range) }.also { it.reload() } }

    /** One part's healing page (GET /api/healing/{part}); kept per part so going back and forth does not refetch. */
    fun healing(part: String): Loader<Healing> = healings.getOrPut(part) { Loader(scope) { api.healing(part) }.also { it.reload() } }

    fun setEnergy(energy: Int) {
        scope.launch { if (action.run { api.putCheckin(energy) } != null) reread() }
    }

    // ---- Design v4 check-in (D2, D3, D5): every tap saves on its own; one debounced re-read after the last tap ----

    private val _checkinView = MutableStateFlow(SaverView.EMPTY)
    /**
     * The day's queue as one flow, for every page that draws a question (the card, the spot page, the body page): the word picked and each
     * track's state. It survives the queue being replaced (a new day): the new queue's view takes its place. Empty until a queue exists.
     */
    val checkinView: StateFlow<SaverView> = _checkinView.asStateFlow()
    private val _saved = MutableStateFlow<Set<String>>(emptySet())
    /** Questions saved during this visit (for "Opgeslagen · …" under that track). */
    val saved: StateFlow<Set<String>> = _saved.asStateFlow()
    private val _visit = MutableStateFlow(0)
    /** Counts the times Today appeared (launch, back from another tab): the check-in collapses on the next visit (D5). */
    val visit: StateFlow<Int> = _visit.asStateFlow()

    /** Called after every saved check-in answer (ADR 0021: a T3 proposal can follow seconds later, so the week is read again). */
    var onAnswered: () -> Unit = {}

    /** Called after a sore spot's answer was stored (from the card or a page): the body page's own home and Kracht's advice are read again. */
    var onSpotStored: () -> Unit = {}

    /** A visit of Today starts: the "Opgeslagen" lines and "Meegenomen" of the earlier one go; what is under way, waiting or failed stays. */
    fun newVisit() {
        queue?.saver?.startView()
        _visit.value += 1
    }

    /** A visit of the spot page or the body page starts: a refusal of the last visit is gone (v5 section 13.5, "Refused for good"). */
    fun endRefusals() { queue?.saver?.endRefusals() }

    /** PUT /api/checkin/today for one tap (through the day's queue, [checkinQueue]). */
    fun answerEnergy(energy: Int) = queueFor(statusDate()).tap(ENERGY, CheckinAnswer.Energy(energy))

    /**
     * PUT /api/body/today/{part}/follow-up for one tap, from the spot page. It goes through the SAME queue as the card's tracks, so the page
     * and the card never have two requests for one part under way at once: a tap while one runs waits, and only the last waiting one is sent.
     */
    fun answerSpot(part: String, answer: BodyAnswer) = queueFor(statusDate()).tap(part, CheckinAnswer.Spot(answer))

    /** "Opnieuw" under a failed question: sends the answer that failed again. Nothing failed for [key]: nothing is sent. */
    fun retry(key: String) { queue?.saver?.retry(key) }

    // ---- The check-in queue (v5 section 13.5: one per day and per account, outside the card) ----

    private class DayQueue(val date: String?, val saver: CheckinSaver)

    private var queue: DayQueue? = null

    private fun statusDate(): String? = (status.state.value as? LoadState.Data)?.value?.date

    /**
     * The queue of [date] (null = the status has not answered yet): the one that exists, else a new one. Another day ends the old queue:
     * what waits in it is never sent. A queue made before the first status takes the date when it arrives.
     */
    private fun queueFor(date: String?): CheckinSaver {
        val current = queue
        if (current != null) {
            if (date == null || current.date == null || current.date == date) {
                if (current.date == null && date != null) queue = DayQueue(date, current.saver)
                return current.saver
            }
            current.saver.end()
        }
        val saver = CheckinSaver(
            scope, emptyMap(),
            send = { key, value ->
                when (value) {
                    is CheckinAnswer.Energy -> api.putCheckin(value.level)
                    is CheckinAnswer.Spot -> api.putFollowUp(key, value.answer)
                }
            },
            reread = ::rereadAndAwait,
            pause = pause,
            onStored = { key -> onAnswered(); if (key != ENERGY) onSpotStored() },
            mayStart = sessionAlive,
            clock = clock,
            refused = CheckinSaver::isRefused,
        )
        saver.observe { v ->
            _checkinView.value = v
            _saved.value = v.tracks.filterValues { it is TrackState.Saved }.keys
        }
        (status.state.value as? LoadState.Data)?.value?.let { saver.serve(CheckinCard.stored(it), status.startedAt) }
        queue = DayQueue(date, saver)
        return saver
    }

    /**
     * The queue of the check-in card for [status]'s day, with that status served to it: a track the queue has no own tap, save or failure
     * on takes the answer the status holds. The card calls this on every status it draws.
     */
    fun checkinQueue(status: dev.opencoach.mobile.api.Status): CheckinSaver {
        val saver = queueFor(status.date)
        saver.serve(CheckinCard.stored(status), this.status.startedAt)
        return saver
    }

    /** [reread], and true when the status read (the verdict "Meegenomen" names) landed. */
    private suspend fun rereadAndAwait(): Boolean {
        status.reload()
        home.reload()
        healings.values.forEach { it.reload() }
        return status.awaitRead()
    }

    /** Energy (if chosen) and each answered part; stops at the first failure, which stays in [action]. */
    fun saveCheckIn(energy: Int?, answers: Map<String, BodyAnswer>) {
        scope.launch {
            val ok = action.run {
                if (energy != null) api.putCheckin(energy)
                answers.forEach { (part, answer) -> api.putFollowUp(part, answer) }
            }
            if (ok != null) reread()
        }
    }

    private val _fetchFailure = MutableStateFlow<FetchFailure?>(null)

    /**
     * D16 (amended 2026-12-16): the last fetch failed (the request failed, or the server answered DISABLED); null = it did not. Cleared by
     * the next start; it also stops showing once a newer sync time has arrived ([FetchFailure.shows]). Vandaag and Verloop read it.
     */
    val fetchFailure: StateFlow<FetchFailure?> = _fetchFailure.asStateFlow()

    private val _frontFetches = MutableStateFlow(0)
    /**
     * Rises when a fetch asked for on Vandaag ([fetchNow]'s `front`) has ended, once and whatever came of it: Vandaag then reads both weeks again
     * (ADR 0051 H22). Also when it failed, did not start (no answer, fetching switched off) or found someone else's run: the weeks can be read all the
     * same, and the person asked for what is new.
     */
    val frontFetches: StateFlow<Int> = _frontFetches.asStateFlow()

    /**
     * "Nu ophalen": POST /api/sync, then poll /api/sync/status (max ~2 min) until it no longer runs, then re-read. [front] = asked with ↻, "Nu ophalen"
     * or ⌘R while Vandaag is shown ([frontFetches]); the pull of Vandaag reads the weeks at once and leaves it false, as Instellingen and Verloop do.
     */
    fun fetchNow(front: Boolean = false) {
        if (_syncing.value) return
        _syncing.value = true
        _fetchFailure.value = null
        scope.launch {
            try {
                // R29: the mark first (the run that had ended before this tap); a failing read of it is no failure and no claim.
                val before = try { api.syncStatus() } catch (e: ApiException) { null }
                val mark = SyncMark.of(before)
                // R29: a 409 (the person's own run is under way) is followed like a start, not a failure.
                var conflict = false
                val started = action.run {
                    try {
                        api.requestSync()
                    } catch (e: ApiException) {
                        if (e.status == 409) { conflict = true; null } else throw e
                    }
                }
                // The age on show when it failed: the failure stops showing when the status carries another sync time.
                val shown = { (status.state.value as? LoadState.Data)?.value?.lastSyncedAt }
                if (!conflict && (started == null || started.result == SYNC_DISABLED)) {
                    _fetchFailure.value = FetchFailure(shown())
                } else {
                    var first = true
                    var settledAtOnce = false
                    for (attempt in 0 until 60) {
                        pause(2000)
                        // A failed status read is tried again at the next beat.
                        val s = action.run { api.syncStatus() } ?: continue
                        // R29: after a 409 the first read that says "not running" with the run that had ended before the tap: someone else's
                        // run held the server; the control goes back at once, no claim.
                        if (conflict && first && before != null && !s.running && SyncMark.endedId(s) == SyncMark.endedId(before)) {
                            settledAtOnce = true
                            break
                        }
                        first = false
                        // R29: our own run ended FAILED is a failed fetch, as a failed request is.
                        if (mark.failed(s)) _fetchFailure.value = FetchFailure(shown())
                        if (!s.running) break
                    }
                    if (!settledAtOnce) reread()
                }
                if (front) _frontFetches.value += 1
            } finally {
                _syncing.value = false
            }
        }
    }

    fun labelMoment(id: String, item: JournalItem) {
        scope.launch { if (action.run { api.labelMoment(id, item) } != null) home.reload() }
    }

    fun dismissMoment(id: String, reason: DismissReason) {
        scope.launch { if (action.run { api.dismissMoment(id, reason) } != null) home.reload() }
    }

    companion object {
        const val ENERGY = "energy"
        const val REREAD_DEBOUNCE_MS = CheckinSaver.REREAD_DELAY_MS
        /** `POST /api/sync` answers this when syncing is switched off: a failed fetch for the readout (D16). */
        const val SYNC_DISABLED = "DISABLED"
        /** ADR 0027 §2: a note that is WRITING is read once more after 6 s. */
        const val NOTE_REREAD_MS = 6000L
    }
}

/** Dagen: GET /api/dashboard?date=; no date = today in the backend's zone, which the answer then names. */
class DaysStore(scope: CoroutineScope, private val api: OpenCoachApi) {
    private val _date = MutableStateFlow<String?>(null)
    val date: StateFlow<String?> = _date.asStateFlow()
    /** The newest day (today): there is no "next" after it. */
    private var today: String? = null

    val day = Loader(scope) {
        api.dashboard(_date.value).also { d ->
            if (_date.value == null) today = d.date
            _date.value = d.date
        }
    }

    val canGoNext: Boolean get() = _date.value != null && _date.value != today

    fun previous() = shift(-1)
    fun next() { if (canGoNext) shift(1) }

    private fun shift(days: Long) {
        val current = CalendarDate.parse(_date.value) ?: return
        _date.value = current.plusDays(days).toString()
        day.reload()
    }
}

/** Trainingen: the list (GET /api/workouts) and one workout (GET /api/workouts/{id}). */
class WorkoutsStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** The sync zone's today (the device's, as everywhere in the app): the feel block's 7-day window follows it. */
    private val todayDate: () -> String = ::deviceToday,
) {
    val list: Loader<WorkoutList> = Loader(scope) { api.workouts() }
    private val _selected = MutableStateFlow<Long?>(null)
    val selected: StateFlow<Long?> = _selected.asStateFlow()
    val detail: Loader<WorkoutDetail> = Loader(scope) { api.workout(_selected.value ?: throw ApiException(ApiException.Kind.HTTP, 404, "WORKOUT_NOT_FOUND")) }

    fun open(id: Long) {
        _selected.value = id
        detail.reload()
    }

    fun close() { _selected.value = null }

    fun today(): String = todayDate()

    // ---- ADR 0031: "Hoe ging het?" (the feel block, design D79 section 3) ----

    /** The last failed save or delete of the feel (`action.notSaved` under the block); cleared by the next success. */
    val feelAction = ActionStatus()
    private val _feelSaving = MutableStateFlow<Feel?>(null)
    /** The answer being saved (its button is busy); null = nothing is being saved. */
    val feelSaving: StateFlow<Feel?> = _feelSaving.asStateFlow()
    private val _feelSavedAt = MutableStateFlow<Long?>(null)
    /** The workout whose feel was just saved: the block announces `feel.saved` (polite) once. */
    val feelSaved: StateFlow<Long?> = _feelSavedAt.asStateFlow()

    /** PUT the feel and its note. The answer is shown without another GET; a refusal outside the window (409) reads the workout again. */
    fun saveFeel(activityId: Long, feel: Feel, note: String?, onDone: () -> Unit = {}) {
        _feelSaving.value = feel
        scope.launch {
            val saved = feelAction.run { api.putFeel(activityId, feel, note?.trim()) }
            _feelSaving.value = null
            if (saved == null) {
                noteClosed(activityId)
                return@launch
            }
            withFeel(activityId, saved)
            onFeel(activityId, saved)
            _feelSavedAt.value = activityId
            onDone()
        }
    }

    /** DELETE the feel: back to the question. */
    fun deleteFeel(activityId: Long, onDone: () -> Unit = {}) {
        scope.launch {
            if (feelAction.run { api.deleteFeel(activityId) } == null) {
                noteClosed(activityId)
                return@launch
            }
            withFeel(activityId, null)
            onFeel(activityId, null)
            _feelSavedAt.value = null
            onDone()
        }
    }

    private val _feelClosed = MutableStateFlow<Set<Long>>(emptySet())
    /** The workouts the server refused with 409 `FEEL_CLOSED` (ADR 0031 A3.6): the block is read-only (or absent) for them, whatever the device's day count says. */
    val feelClosed: StateFlow<Set<Long>> = _feelClosed.asStateFlow()

    /** A refusal outside the window: remember it for this workout and read the workout again. */
    private fun noteClosed(activityId: Long) {
        val e = feelAction.error.value ?: return
        if (e.status != 409) return
        if (e.code == "FEEL_CLOSED") {
            _feelClosed.value = _feelClosed.value + activityId
            // The block is now read-only (ADR 0031 A4.5): a closed window is no retryable error, and the line must not follow the person to another workout.
            feelAction.clear()
        }
        detail.reload()
    }

    /** The block has announced the save. */
    fun feelAnnounced() { _feelSavedAt.value = null }

    /** Called after a feel was stored or deleted (null) here: the buttons under the coach's note follow (ADR 0027 N8). */
    var onFeel: (Long, WorkoutFeel?) -> Unit = { _, _ -> }

    /**
     * Puts [feel] on the workout on show, when it is this one; also for an answer given under the coach's note. When this workout is still
     * being read, that read can be older than the answer: it is read again.
     */
    fun withFeel(activityId: Long, feel: WorkoutFeel?) {
        val current = (detail.state.value as? LoadState.Data)?.value
        if (current?.workout?.id == activityId) detail.set(current.copy(feel = feel))
        else if (_selected.value == activityId) detail.reload()
    }
}

/** Wat werkt: GET /api/insights. */
class InsightsStore(scope: CoroutineScope, api: OpenCoachApi) {
    val insights: Loader<InsightsResponse> = Loader(scope) { api.insights() }
}

/** Dagboek: GET /api/journal; a tap toggles an item (PUT or DELETE), a moment is labelled or dismissed. Each answer is the new Journal. */
class JournalStore(private val scope: CoroutineScope, private val api: OpenCoachApi) {
    val journal: Loader<Journal> = Loader(scope) { api.journal() }
    val action = ActionStatus()

    fun toggle(day: JournalDayKey, item: JournalItem, logged: Boolean) {
        scope.launch {
            val updated = action.run { if (logged) api.deleteJournalEntry(day, item) else api.putJournalEntry(day, item) }
            if (updated != null) journal.set(updated) else journal.reload()
        }
    }

    fun label(momentId: String, item: JournalItem) {
        scope.launch { action.run { api.labelMoment(momentId, item) }?.let(journal::set) ?: journal.reload() }
    }

    fun dismiss(momentId: String, reason: DismissReason?) {
        scope.launch { action.run { api.dismissMoment(momentId, reason) }?.let(journal::set) ?: journal.reload() }
    }
}

/** Instellingen: GET /api/sync/status (read-only here; the Garmin key lives in the web app). */
class SyncStore(scope: CoroutineScope, api: OpenCoachApi) {
    val status: Loader<SyncStatus> = Loader(scope) { api.syncStatus() }
}

/** Every screen's state for one server address; a new address gets a new AppStores. */
class AppStores(
    private val scope: CoroutineScope,
    val api: OpenCoachApi,
    /** The device's local date; the JVM snapshot harness pins it so the shots do not change with the day. */
    todayDate: () -> String = ::deviceToday,
    /** The app language code, sent with draft and chat POSTs (ADR 0021 R5). */
    language: () -> String = { "nl" },
    /** The barcode scanner of the platform (ADR 0022 section 8); none on the JVM. */
    scanner: dev.opencoach.mobile.scan.BarcodeScanner = dev.opencoach.mobile.scan.NoScanner,
    /** Minutes since local midnight (the slot default of the add flow); the JVM snapshot harness pins it. */
    private val minuteOfDay: () -> Int = ::deviceMinuteOfDay,
    /** The phone's calendars (ADR 0023); none by default. */
    deviceCalendars: dev.opencoach.mobile.calendar.DeviceCalendars = dev.opencoach.mobile.calendar.NoDeviceCalendars,
    /** Per-install preferences (the calendar selection and install id). */
    prefs: dev.opencoach.mobile.settings.KeyValueStore = dev.opencoach.mobile.settings.InMemoryStore(),
    /** Whose they are: server address and logged-in user (read on every use); null = nobody known, the phone's calendars are off. Default: one anonymous scope. */
    deviceScope: () -> String? = { "" },
    /** The client clock in epoch seconds (the push's 60 s debounce). */
    nowEpoch: () -> Long = { kotlin.time.Clock.System.now().epochSeconds },
    /** The camera and the photo library of the platform (ADR 0029); none on the JVM. */
    photos: dev.opencoach.mobile.photo.PhotoPicker = dev.opencoach.mobile.photo.NoPhotoPicker,
    /** True while the log-in and server these stores were built for are still the app's (the check-in queue sends nothing waiting after that). */
    sessionAlive: () -> Boolean = { true },
    /** ADR 0050: the phone's notification services, what the app remembers of them and the way out; none by default (not in this build). */
    pushEnv: PushEnv? = null,
    /** The server these stores talk to: whose tabs the device keeps for the next start (ADR 0033 E65). */
    server: String = "",
) {
    private val shellMemory = dev.opencoach.mobile.settings.ShellMemory(prefs, server, sessionAlive)
    val plan = PlanStore(scope, api, todayDate, language, minuteOfDay = minuteOfDay)
    val coach = CoachStore(scope, api, language, onProfileChanged = { profileChanged() })
    /** ADR 0022: Eten and Dagdoel, and the add flow. */
    val food = FoodStore(FoodEnv(scope, api, { dev.opencoach.mobile.i18n.Lang.parse(language()) }, minuteOfDay, todayDate))
    val foodAdd = FoodAddStore(
        food.env, food, scanner,
        coachEnabled = { (coach.profile.state.value as? LoadState.Data)?.value?.enabled },
        providerName = { (coach.connection.state.value as? LoadState.Data)?.value?.providerName },
        modelLinked = { (coach.connection.state.value as? LoadState.Data)?.value?.provider?.let { it != "none" } },
        warm = { coach.profile.reload(); coach.connection.reload() },
        watch = listOf(coach.profile.state, coach.connection.state),
        photos = photos,
        // Stores of an ended log-in read and write nothing: `deviceScope` already names the next person (ADR 0022 F26).
        drafts = dev.opencoach.mobile.settings.FoodDraftStore(prefs) { if (sessionAlive()) deviceScope() else null },
    )
    /** ADR 0025 §5: what a DONE card names is read again: `food` = the day and the Vandaag Eten readout, `profile` = the coach profile and the target. */
    val chat = ChatStore(scope, api, todayDate, language, plan, onRefresh = { what -> refreshFor(what) }, photos = photos)

    /** Re-reads what a card's `refresh` names: `food`, `profile`, and `week` (the FIXED_MEAL card, ADR 0022 F15.9: both weeks and the weight). */
    fun refreshFor(what: String) {
        when (what) {
            "food" -> food.reloadAll()
            "profile" -> { coach.profile.reload(); profileChanged() }
            "week" -> plan.reload()
            // ADR 0027 §6: the coach's note on Vandaag is read again (only this token does it; a check-in or a food entry does not).
            "note" -> today.note.reload()
            // ADR 0025 A10: a CHECKIN card was tapped: the verdict, the chores and the open check-in are read again, hard.
            "checkin", "today" -> { today.reloadAll(); plan.readAfterCheckin() }
            // A BODY_SPOT card logged a spot: Dagboek's body log, Vandaag (home lists the open spots), Kracht's advice, the spot pages
            // and the workouts whose steps load a spot (`loadsSpot`).
            "body" -> {
                bodyLog.home.reload()
                today.reloadAll()
                strength.overview.reload()
                body.suggestions.reload()
                body.reloadParts()
                builder.reloadAll()
            }
            // ADR 0026 ruling B2: a FOCUS / WORKOUT card was tapped: the focus list, the workout list and the open workout pages are read again.
            "focus", "workouts" -> builder.reloadAll()
            // ADR 0025 A11: a JOURNAL card was tapped: the Dagboek is read again (Vandaag comes with its own `today` token).
            "journal" -> journal.journal.reload()
        }
    }

    /** ADR 0026: the person's own workouts and the coach's focus (Settings > Coach, the workout page). */
    val builder = WorkoutStore(scope, api, language, onRemoved = { coach.profile.reload(); plan.reload() })

    /**
     * The coach profile was written: everything that reads it is read again, hard (the screens only re-read on appear when stale,
     * so a write has to refresh its own readers): the Eten target (row, day, history), the weight pace, the setup steps and Kracht.
     */
    fun profileChanged() {
        food.reloadAll()
        food.history.reload()
        plan.weight.reload()
        coach.setup.reload()
        strength.overview.reload()
        // ADR 0022 F25: the weigh days are the profile's; Week draws them and Meldingen echoes them (T2's page and row).
        plan.reload()
        notifications.reloadSettings()
        // ADR 0033 section 10: the consent (a profile write) changes the card's "Gaat mee" list and the coach row; the shell reads again.
        functions.view.reload()
    }
    val today: TodayStore = TodayStore(scope, api, noteAllowed = { deviceScope() != null }, sessionAlive = sessionAlive).also {
        it.onAnswered = plan::readAfterCheckin
        // A spot answered through the queue (the card or the body page): the body page's home and Kracht's advice read it again.
        it.onSpotStored = { bodyLog.home.reload(); strength.overview.reload() }
    }
    val days = DaysStore(scope, api)
    val workouts = WorkoutsStore(scope, api, todayDate).also {
        // ADR 0027 N8: one answer everywhere, without a new read.
        it.onFeel = today.noteFeel::adopt
        today.noteFeel.onStored = it::withFeel
    }
    /** ADR 0031: Instellingen › Meldingen (the settings, the pause, the devices the web registered). */
    val notifications = NotificationStore(scope, api, language, now = nowEpoch)
    /** ADR 0050: turning notifications on for this phone, knowing whether they are on, the start check; the work belongs here, not to the page. */
    val push = AppPushStore(
        scope, api, notifications,
        pushEnv ?: dev.opencoach.mobile.push.PushMemory(prefs).let { memory ->
            PushEnv(
                dev.opencoach.mobile.push.NoDevicePush, memory,
                dev.opencoach.mobile.push.PushLeaver(scope, dev.opencoach.mobile.push.NoDevicePush, memory, dev.opencoach.mobile.push.PushLeaver.Companion::apiWithLogin),
            )
        },
        language,
    )
    val insights = InsightsStore(scope, api)
    /** ADR 0032: Instellingen › Feedback geven. In memory only; a new login gets new stores, so nothing outlives the session. */
    val feedback = FeedbackStore(scope, api, photos)
    val journal = JournalStore(scope, api)
    val sync = SyncStore(scope, api)
    /** ADR 0033: the Garmin mode (`GET /api/functions`) and the no-Garmin entries (manual weight, workouts, body data). */
    val functions: FunctionsStore = FunctionsStore(
        scope, api,
        // ADR 0033 section 3.5: a switch or the Garmin answer changes Meldingen's `hidden` rows and the setup steps ("Aan de slag").
        // ADR 0034: Energie on/off changes the effective start screen (`GET /api/display`) and T6's row in Meldingen.
        onChanged = { notifications.reloadSettings(); coach.setup.reload(); display.read() },
        onConsentRequired = { energy.openConsent() },
        memory = shellMemory,
        todayDate = todayDate,
        kept = dev.opencoach.mobile.settings.PlanningKept(prefs),
    )
    /** ADR 0034 section 1.3 and 1.5: large text and the start screen (`GET/PUT /api/display`; the app has no cookie). */
    val display: DisplayStore = DisplayStore(scope, api, dev.opencoach.mobile.settings.ThemeCache(prefs), shellMemory)
    /** ADR 0049 section 2 (#46): how long the history and the chats are kept (`/api/account/retention`). */
    val retention: RetentionStore = RetentionStore(scope, api)
    /** ADR 0046 section 2.3 (#41): the switch "Routes bewaren" on the same page (`/api/account/routes`). */
    val routes: RoutesStore = RoutesStore(scope, api)

    /** ADR 0049 section 3.6 (#47): whether the second step is on, for the row in Account (`second.on` / `second.off`). A Boolean and a date, no secret. */
    val secondStatus: Loader<dev.opencoach.mobile.api.SecondFactorState> = Loader(scope) { api.secondFactor() }
    /** ADR 0034 sections 1.1 and 2: the consent and medication steps behind "Energie aan", Instellingen › Energie and the wipe. */
    val energy: EnergyStore = EnergyStore(scope, api, functions, display)

    /** ADR 0034 sections 4-6 (E11b): today's Energie day, polled every 5 minutes while the tab is on show. */
    val energyDay: EnergyDayStore = EnergyDayStore(
        scope, api, null, true, hourOf = { minuteOfDay() / 60 }, onCategoryCreated = { energyOwn.adoptFromDay(it) },
        // ADR 0035 section 11.12: the question in the card and the switch at Meldingen are one stored value, each told of the other's change
        onDayCheckAnswered = { notifications.adopt(it) },
        // ADR 0035 section 12.12 "Settings": the 200 of "Nooit meer tonen" and its undo says what the switch of Instellingen › Energie is
        onExercisesSwitch = { energy.exercisesSaid(it) },
    ).also { day -> notifications.onDayCheck = day::settingsSaid }

    /** #94: Instellingen › Energie, "Eigen activiteiten". A list that lands also goes to today's grid; consent withdrawn re-reads the functions. */
    val energyOwn: EnergyOwnStore = EnergyOwnStore(
        scope, api,
        onList = { energyDay.adoptCategories(it) },
        onConsentRequired = { functions.view.reload() },
    )

    /** Yesterday's Energie day (`?date=`): a past day does not change by itself, so no poll. A new store per opening. */
    fun energyDayOf(date: String): EnergyDayStore = EnergyDayStore(scope, api, date, false, hourOf = { minuteOfDay() / 60 }, onCategoryCreated = { energyOwn.adoptFromDay(it) })

    /** The open "Gisteren" store, reachable by the shell (#358); the page opens and closes it, never keeping an old day alive. */
    val energyYesterday: EnergyYesterdayOwner = EnergyYesterdayOwner { energyDayOf(it) }

    /** ADR 0034 section 10 (E11b): "Wat je ziet in je gegevens". */
    val energyPatterns: EnergyPatternsStore = EnergyPatternsStore(scope, api)

    /** ADR 0034 section 23 (#241): "Terugkijken", the last seven days and twelve weeks. */
    val energyWeek: EnergyWeekStore = EnergyWeekStore(scope, api)
    val manual = ManualStore(
        scope, api, todayDate, functions,
        // Weight feeds the Gewicht page, the weigh-in of Week, the Eten target (W) and Vandaag's readout.
        onWeightChanged = { plan.weight.reload(); plan.reload(); food.reloadAll(); today.home.reload() },
        // A workout feeds Week's done-marking and Verloop's weeks.
        onWorkoutChanged = { plan.reload(); insights.insights.reload() },
        onBodyChanged = { food.reloadAll(); food.history.reload() },
        weight = plan.weight,
    )
    /** ADR 0021 R32: the Garmin key (the one writer of ADR 0002) and the admin pages. */
    val garmin = GarminStore(scope, api, onChanged = garminChanged())

    /** ADR 0033 section 4 (O5): `GET /api/sync/status` for the first-sync strip, polled only while the first sync is active. */
    // ADR 0033 E61: while the first sync runs, Vandaag reads its status and home again when days with data change or the sync ends.
    val firstSync = FirstSyncStore(scope, api, onProgress = { today.status.reload(); today.home.reload() })

    /** ADR 0033 section 2 (O5): the onboarding flow. A new login builds new stores, so a person's flow never carries over to the next. */
    val onboarding = OnboardingStore(scope, api, functions, coach, firstSync, language, onProfileChanged = { profileChanged() })

    /** The key or a sync changed: everything derived from Garmin's data is read again, hard (Vandaag, Week, the Eten target, Kracht). */
    private fun garminChanged(): () -> Unit = {
        sync.status.reload()
        // ADR 0033 section 5.6: a key makes the mode CONNECTED; manual entry closes (the data stays).
        functions.view.reload()
        manual.workouts.reload()
        coach.setup.reload()
        today.reload()
        plan.reload()
        food.reloadAll()
        strength.overview.reload()
    }
    val admin = AdminStore(scope, api)
    val strength = StrengthStore(scope, api)
    val body = BodyCoachStore(scope, api)

    /** ADR 0023: the phone's calendars as a source; a push or a removal re-reads Koppelingen and the week (the busy times it shows). */
    val deviceCalendar = DeviceCalendarStore(
        scope, api, deviceCalendars, prefs, deviceScope, todayDate, nowEpoch,
        onChanged = { coach.integrations.reload(); plan.thisWeek.reload() },
    )

    /**
     * Dagboek's body log (one instance for the pages and for `refreshFor("body")`); a rating or answer re-reads Vandaag (its status lists
     * the open spots, D81 B17: a spot added from "Er doet iets pijn" shows on return), its home and Kracht.
     */
    val bodyLog: BodyStore = BodyStore(
        scope, api, onChanged = { today.status.reload(); today.home.reload(); strength.overview.reload() },
        // v5 section 13.5: the body page's spot answer goes through the day's check-in queue, like the card and the spot page.
        answerVia = { part, answer -> today.answerSpot(part, answer) },
        queue = BodyQueue(today.checkinView, today.status.state, { today.checkinQueue(it) }, { today.retry(it) }, { today.endRefusals() }),
    )
}
