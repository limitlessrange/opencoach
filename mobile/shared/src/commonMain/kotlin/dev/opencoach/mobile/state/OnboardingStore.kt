package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.CoachProfile
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.OnboardingStep
import dev.opencoach.mobile.api.OnboardingView
import dev.opencoach.mobile.api.SyncStatus
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.text.FoodText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// ADR 0033 sections 2 and 4 (design D94, client batch O5): the onboarding flow's state, outside any composition. One store per [AppStores], so
// a login, a logout or a change of user builds a new one (the AuthStore generation, A1 of O4): nothing of the previous person's flow survives.

/** Where Vandaag lands after the flow ends: the Coach tab only after "Kennismaken". */
enum class Landing { TODAY, COACH }

/**
 * The flow's progress on the server (`GET/PUT /api/onboarding`, `POST /api/onboarding/finish`). [show] says whether the cover is up; [step]
 * which step it shows. ANY answer to the read that is not a 200 is "no flow" (ADR 0033 section 9 compatibility): [show] goes false.
 * Every navigation writes the step (back included); the flow ends only through [finish].
 */
class OnboardingStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    private val functions: FunctionsStore,
    private val coach: CoachStore,
    private val firstSync: FirstSyncStore,
    /** The app language code, sent with the profile write of the direction track (as every coach write). */
    private val language: () -> String = { "nl" },
    /** The direction track's profile write was answered: what the profile changes elsewhere (the weight's goal sentence, the Eten target) is read again (ADR 0048 R35). */
    private val onProfileChanged: () -> Unit = {},
) {
    private val _show = MutableStateFlow(false)
    /** The cover is up. False before the first read of a session and after any failed read. */
    val show: StateFlow<Boolean> = _show.asStateFlow()
    private val _step = MutableStateFlow(OnboardingStep.WELCOME)
    /** The step on show (never [OnboardingStep.UNKNOWN]). */
    val step: StateFlow<OnboardingStep> = _step.asStateFlow()
    private val _busy = MutableStateFlow(false)
    /** A step write or the finish is running: the Primary and the quiet button wait (one request at a time). */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _failed = MutableStateFlow(false)
    /** The one failure line (`fn.saveFailed` + `fn.retry`) of a navigation or of the finish; the person stays where they are. */
    val failed: StateFlow<Boolean> = _failed.asStateFlow()
    private var retryAction: (() -> Unit)? = null

    private val _savedKey = MutableStateFlow(false)
    /** The key was accepted in this flow: step 1 shows `garmin.ok` and "Verder" whatever the view still says (its re-read is on its way). */
    val savedKey: StateFlow<Boolean> = _savedKey.asStateFlow()
    private val _syncAnswer = MutableStateFlow<SyncAnswer?>(null)
    /** What `POST /api/sync` answered right after the key (202 and 409 are both success; the screen words anything else with the existing sync words). */
    val syncAnswer: StateFlow<SyncAnswer?> = _syncAnswer.asStateFlow()

    private val _direction = MutableStateFlow<WeightDirection?>(null)
    /** The direction chosen in step 2 (null until a tap; the profile's own answer is read by the screen). */
    val direction: StateFlow<WeightDirection?> = _direction.asStateFlow()
    private val _directionFailed = MutableStateFlow(false)
    val directionFailed: StateFlow<Boolean> = _directionFailed.asStateFlow()

    private var landing: Landing = Landing.TODAY

    // ADR 0033 E63 (E58's rule): every onboarding request takes the next number when it is sent; an answer applies only when its number is higher
    // than the last applied one and, for a read, no write was sent after it. A write's 200 with `show: false` closes the flow.
    private var seq = 0L
    private var lastApplied = 0L
    private var lastWriteSent = 0L

    private suspend fun write(call: suspend () -> OnboardingView): OnboardingView {
        val n = ++seq
        lastWriteSent = n
        val v = call()
        if (n > lastApplied) {
            lastApplied = n
            if (!v.show) closeFlow()
        }
        return v
    }

    private fun closeFlow() {
        _show.value = false
        _failed.value = false
        retryAction = null
    }

    /** Where the person goes after the flow closed, once: Vandaag, or the Coach tab after "Kennismaken". */
    fun takeLanding(): Landing = landing.also { landing = Landing.TODAY }

    // ---- reading ----

    /**
     * Start and every foreground (after the session and the password gate): `show: true` opens the flow at the stored step, `show: false` closes
     * an open one. A failed read is "no flow" at the start and keeps an open flow where it is (E64). A read that answers while a write of this device is running does not move the step.
     */
    fun read() {
        scope.launch {
            val n = ++seq
            val view = try {
                api.onboarding()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                null
            }
            if (n <= lastApplied || lastWriteSent > n) return@launch
            lastApplied = n
            apply(view)
        }
    }

    private fun apply(view: OnboardingView?) {
        // E64: a failed read is "no flow" only at the start; once the flow is open only a 200 with `show: false` closes it.
        if (view == null && _show.value) return
        if (view == null || !view.show) {
            _show.value = false
            _failed.value = false
            retryAction = null
            return
        }
        _show.value = true
        if (!_busy.value) _step.value = view.step.shown
    }

    // ---- navigation: every one writes the step ----

    /** A button forward (Beginnen, Verder, Later koppelen, Verder zonder Garmin): the step is written first; a failed write keeps the person here. */
    fun go(next: OnboardingStep) {
        val target = next.shown
        if (_busy.value) return
        run(target) {
            val v = write { api.putOnboardingStep(target) }
            if (v.show) _step.value = target
        }
    }

    /**
     * Back (the native back button and the edge swipe have already moved the screen): the step is shown at once and written; a failed write
     * shows the one failure line with its retry, and the screen stays where the person went.
     */
    fun moveTo(target: OnboardingStep) {
        val t = target.shown
        if (_step.value == t && !_busy.value) {
            // Already there (the native stack and the store agree): nothing to write.
            return
        }
        _step.value = t
        run(t) { write { api.putOnboardingStep(t) } }
    }

    /** The only exits: `LATER` from Welkom, `DONE` from step 3. A failed write keeps the flow and shows the failure line. */
    fun finish(via: String, to: Landing = Landing.TODAY) {
        if (_busy.value) return
        run(null, retry = { finish(via, to) }) {
            // The landing is set before the write closes the flow (the shell asks for it the moment `show` goes false); a failed write puts it back.
            val before = landing
            landing = to
            try {
                write { api.finishOnboarding(via) }
            } catch (e: Throwable) {
                landing = before
                throw e
            }
            _show.value = false
            // What the flow decided (the functions are fixed, the coach may be on) is read again by the shell.
            functions.view.reload()
        }
    }

    private fun run(target: OnboardingStep?, retry: (() -> Unit)? = null, block: suspend () -> Unit) {
        _busy.value = true
        _failed.value = false
        scope.launch {
            try {
                block()
                retryAction = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _failed.value = true
                retryAction = retry ?: { if (target != null) retryStep(target) }
            } finally {
                _busy.value = false
            }
        }
    }

    private fun retryStep(target: OnboardingStep) {
        run(target, retry = null) {
            val v = write { api.putOnboardingStep(target) }
            if (v.show) _step.value = target
        }
    }

    /** `fn.retry` under the failure line. */
    fun retry() {
        if (_busy.value) return
        retryAction?.invoke()
    }

    // ---- step 1: the key ----

    /** The key was accepted (`PUT /api/garmin/key` answered 200): `POST /api/sync` follows once, without a second tap. No auto-advance. */
    fun keySaved() {
        _savedKey.value = true
        _syncAnswer.value = null
        scope.launch {
            _syncAnswer.value = try {
                SyncAnswer(api.requestSync(), null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                SyncAnswer(null, e)
            }
            firstSync.readOnce()
        }
    }

    // ---- step 2: the direction ----

    /**
     * A tap on the direction track: the Settings direction control's write with the direction's default pace (ADR 0022 F23 §2), through the
     * stored coach profile. A failed write gives the track back and shows `fn.saveFailed`.
     */
    fun chooseDirection(d: WeightDirection) {
        val saved: CoachProfile = (coach.profile.state.value as? LoadState.Data)?.value ?: return
        val before = _direction.value
        _direction.value = d
        _directionFailed.value = false
        scope.launch {
            try {
                val answer = api.putCoachProfile(saved.copy(weightDirection = d, weightPaceKgPerWeek = FoodText.defaultPace(d), language = language()))
                coach.profile.set(answer)
                onProfileChanged()
                _direction.value = FoodText.profileDirection(answer)
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _direction.value = before
                _directionFailed.value = true
            }
        }
    }
}

/**
 * `GET /api/sync/status`, read for the first-sync strip (ADR 0033 section 4) with the existing endpoint and no second rhythm: once, then every
 * [POLL_MS] while `backfill.active` (or while a read failed: it may be back). [sawDone] is true for the rest of this session once `active`
 * turned false with `complete` true (Vandaag's "Alles binnen", in memory only).
 */
class FirstSyncStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** `daysWithData` changed or `active` turned false during the first sync (E61): Vandaag reads its status and home again. */
    private val onProgress: () -> Unit = {},
    /** Waits between reads; tests pass a no-op that records. */
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val _status = MutableStateFlow<SyncStatus?>(null)
    val status: StateFlow<SyncStatus?> = _status.asStateFlow()
    private val _sawDone = MutableStateFlow(false)
    val sawDone: StateFlow<Boolean> = _sawDone.asStateFlow()
    private val _retrying = MutableStateFlow(false)
    val retrying: StateFlow<Boolean> = _retrying.asStateFlow()
    private val _retryNote = MutableStateFlow<SyncAnswer?>(null)
    /** What "Nu ophalen" answered when it did not start (the existing sync words); null after a start. */
    val retryNote: StateFlow<SyncAnswer?> = _retryNote.asStateFlow()
    private var wasActive = false
    private var wasBusy = false

    /** The poll goes on while the first sync is active or any run is under way (R22: the run a "Nu ophalen" started before any first sync). */
    private fun busy(s: SyncStatus): Boolean = s.backfill?.active == true || s.running

    /** One read; true when it answered. A failed read keeps what is shown. */
    suspend fun readOnce(): Boolean {
        val s = try {
            api.syncStatus()
        } catch (e: CancellationException) {
            throw e
        } catch (_: ApiException) {
            return false
        }
        val before = _status.value?.backfill
        _status.value = s
        val b = s.backfill
        if (wasActive && b != null && !b.active && b.complete) _sawDone.value = true
        // Only a change seen while it was running moves Vandaag (the first read is Vandaag's own load).
        // ADR 0048 R22: a run that was under way (a "Nu ophalen" before any first sync) and has ended moves Vandaag too: its `lastSyncedAt` is new.
        val ended = wasBusy && !busy(s)
        if ((wasActive && b != null && (b.daysWithData != before?.daysWithData || !b.active)) || ended) onProgress()
        wasActive = b?.active == true
        wasBusy = busy(s)
        return true
    }

    /**
     * Reads, then again every [POLL_MS] while the first sync is active. A failed read backs off (10 s, then 30 s) and the third failure in a
     * row stops it until the next load or foreground (E61). Cancel it to stop (the screen left).
     */
    suspend fun poll() {
        var failures = 0
        while (true) {
            if (readOnce()) {
                failures = 0
                if (_status.value?.let(::busy) != true) return
                pause(POLL_MS)
            } else {
                failures++
                if (failures > BACKOFF_MS.size) return
                pause(BACKOFF_MS[failures - 1])
            }
        }
    }

    // ---- the one poll job (A5, E61) ----

    private val viewers = mutableSetOf<String>()
    private var todayShown = true
    private var job: Job? = null

    /** True while the poll job runs (tests, and [restart]). */
    val polling: Boolean get() = job?.isActive == true

    /**
     * A screen that shows the strip is visible ([visible] true) or gone (false). The poll job runs while at least one such screen is visible and
     * there is nothing else: [start] is a no-op while it runs, so Vandaag under the cover and the flow's steps never run a second loop. Hidden
     * everywhere, the job is cancelled (a tab that is not selected polls nothing).
     */
    fun setVisible(viewer: String, visible: Boolean) {
        if (visible) viewers += viewer else viewers -= viewer
        settle()
    }

    /**
     * The shell's word that the Vandaag tab is on show (#358's fault on this tab: a hidden tab's composition does not run, so its own [setVisible] never heard a
     * `false`). While it is not on show the viewer [TODAY_VIEWER] counts for nothing; the flow's steps (a cover over the tab) still do. The flag is idempotent.
     */
    fun setTodayShown(shown: Boolean) {
        todayShown = shown
        settle()
    }

    /** Someone who may poll is looking: any viewer, but Vandaag's only while its tab is on show. */
    private fun watched(): Boolean = viewers.any { it != TODAY_VIEWER || todayShown }

    private fun settle() {
        if (watched()) start() else {
            job?.cancel()
            job = null
        }
    }

    /** Starts the poll unless it already runs. */
    fun start() {
        if (polling) return
        job = scope.launch { poll() }
    }

    /** The app came back to the foreground: a poll that gave up (the backoff stopped it) or finished starts again while a strip is visible. */
    fun restart() {
        if (watched()) start()
    }

    /** `strip.retry` ("Nu ophalen"): `POST /api/sync`, then the status is read again. */
    fun retry() {
        if (_retrying.value) return
        _retrying.value = true
        _retryNote.value = null
        scope.launch {
            try {
                val r = api.requestSync()
                _retryNote.value = if (r.result == "STARTED") null else SyncAnswer(r, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // 409 (already running) is a start as far as the person is concerned.
                _retryNote.value = if (e.status == 409) null else SyncAnswer(null, e)
            } finally {
                _retrying.value = false
            }
            readOnce()
            // R22: the run it started is followed again (the poll had ended on an idle answer) while a strip is visible.
            restart()
        }
    }

    companion object {
        /** Vandaag's own viewer name (the strip on the tab). */
        const val TODAY_VIEWER = "vandaag"
        const val POLL_MS = 5_000L
        val BACKOFF_MS = listOf(10_000L, 30_000L)
    }
}
