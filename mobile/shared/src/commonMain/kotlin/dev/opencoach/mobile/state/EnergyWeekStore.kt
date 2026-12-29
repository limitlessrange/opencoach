package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.EnergyWeek
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.WeekState
import dev.opencoach.mobile.text.EnergyWeekShown
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the page shows before it has a week: nothing yet, a week, an error with its button, or an older server (404: an error without a button). */
enum class WeekStatus { LOADING, READY, ERROR, OLD }

/** The two buttons of the steps row. */
enum class WeekStep { EARLIER, LATER }

/**
 * A read landed and the page says so (design 9): [announce] = the new period is said once and politely (the tapped button is still there); [focusPeriod] = focus
 * goes to the period (the tapped button is gone, a retry or a consent given). Never both: the period by the focus is not also a message. [id] counts the landings.
 */
data class WeekLanding(val id: Int, val announce: Boolean, val focusPeriod: Boolean, val scrolls: Boolean = true)

/**
 * `GET /api/energy/week` (ADR 0034 section 23.5; design 9 "Reads"): the first page is asked without `end`, a step with the date that was offered. One counter
 * for every read: an answer older than the last one that landed is dropped. No poll; the page reads on open, on a step, on a return to the app after 30 seconds
 * and when the consent was given. Nothing is stored on the device.
 */
class EnergyWeekStore(private val scope: CoroutineScope, private val api: OpenCoachApi, private val nowMs: () -> Long = Freshness::nowMs) {
    private val _data = MutableStateFlow<EnergyWeek?>(null)
    val data: StateFlow<EnergyWeek?> = _data.asStateFlow()
    private val _status = MutableStateFlow(WeekStatus.LOADING)
    val status: StateFlow<WeekStatus> = _status.asStateFlow()

    /** The step that is under its way: its button is `ink2` and a second tap does nothing. */
    private val _busy = MutableStateFlow<WeekStep?>(null)
    val busy: StateFlow<WeekStep?> = _busy.asStateFlow()

    /** The step that failed: one line and "Opnieuw" under the steps. It goes when a read lands. */
    private val _stepFailed = MutableStateFlow<WeekStep?>(null)
    val stepFailed: StateFlow<WeekStep?> = _stepFailed.asStateFlow()

    /** "Opnieuw" on the error page is under way: the button stays, so that focus is not lost. */
    private val _retrying = MutableStateFlow(false)
    val retrying: StateFlow<Boolean> = _retrying.asStateFlow()

    private val _landing = MutableStateFlow<WeekLanding?>(null)
    val landing: StateFlow<WeekLanding?> = _landing.asStateFlow()

    /** Counts every failure the page shows (a step, or a read of the page), so that the same error line is heard anew on a second failure in a row. */
    private val _failures = MutableStateFlow(0)
    val failures: StateFlow<Int> = _failures.asStateFlow()

    /** The step failed because its page was out of range and the first page, read instead, failed too: "Opnieuw" then asks for the first page. */
    private var retryFirstPage = false

    private var seq = 0
    private var applied = 0
    private var landings = 0
    private var lastAnswerMs = 0L
    private var lastTapped: WeekStep? = null

    /** The page's own composition says it is on show with nothing open over it (a sheet, the consent flow). */
    private var composed = false

    /** The shell says the page is the screen on show (its tab, on top, no sheet, no cover, the app active): a hidden page's composition does not run, so it cannot say so itself. */
    private var shell = true
    private val visible: Boolean get() = composed && shell

    /** When the app last came to the front while the page was not on show: the shell's word that it is again may follow within [FRONT_PAIR_MS] (either order of the two words). */
    private var frontAtMs = NEVER

    /** When the shell's word last turned to "on show" (NEVER while it is off or has not said). */
    private var shellAtMs = NEVER

    /** Counts what the person does (open, a step, a retry): a read sent before the newest of them never lands, whatever the order of the answers. */
    private var act = 0

    /** The return read that is under way (its `seq`), 0 when none: a second one is not sent. */
    private var returning = 0

    /**
     * The page is on show with nothing open over it (the page's own word). A return to the app reads only then, and a read that lands while it is not
     * announces nothing and moves no focus: that is dropped, never kept for later.
     */
    fun setVisible(on: Boolean) {
        val was = visible
        // only a word that says "hidden" (and changes something) drops a waiting front word
        if (!on && composed) frontAtMs = NEVER
        composed = on
        shown(was)
    }

    /** The shell's word (as `EnergyYesterdayVisible`): the page is the screen on show. True before it says (the page has only just been pushed). */
    fun setShellShown(on: Boolean) {
        val was = visible
        if (!on) { frontAtMs = NEVER; shellAtMs = NEVER }
        else if (!shell) {
            shellAtMs = nowMs()
            // the limit runs between the front word and this one only: an older front word is no return
            if (frontAtMs != NEVER && shellAtMs - frontAtMs > FRONT_PAIR_MS) frontAtMs = NEVER
        }
        shell = on
        shown(was)
    }

    private fun shown(was: Boolean) {
        if (!visible || was || frontAtMs == NEVER) return
        // the front and the shell's word came together and the page's own word is the last: the return read the first could not make (no limit on the wait for it)
        frontAtMs = NEVER
        cameToFront()
    }

    /**
     * The door, and a consent given: always the newest seven days; the step is not kept. What stood is dropped (a skeleton, never an old page that moves).
     * [afterConsent]: when it lands focus goes to the first heading.
     */
    fun open(afterConsent: Boolean = false) {
        act++
        returning = 0
        _data.value = null
        _status.value = WeekStatus.LOADING
        _busy.value = null
        _stepFailed.value = null
        _retrying.value = false
        retryFirstPage = false
        lastTapped = null
        read(end = null, how = if (afterConsent) How.FOCUS else How.QUIET)
    }

    /** "Opnieuw" on the error page: the button stays; when it lands focus goes to the first heading, when it fails again focus stays. */
    fun retry() {
        if (_retrying.value || _status.value != WeekStatus.ERROR) return
        act++
        returning = 0
        _retrying.value = true
        read(end = null, how = How.FOCUS)
    }

    /** "Eerder" or "Later": `end` = the date that was offered. A second tap while it is under way does nothing. */
    fun step(dir: WeekStep) = send(dir, viaRetry = false)

    /** "Opnieuw" under the steps: asks the failed step once more; when it lands focus goes to the period. */
    fun retryStep() {
        val dir = _stepFailed.value ?: return
        if (retryFirstPage) {
            // the page of the step was out of range and the first page failed too: ask for the first page again, without `end`
            if (_busy.value != null || _retrying.value) return
            // the line and its button stay until a read lands (design 9): the tapped button does not go under the focus
            act++
            returning = 0
            _busy.value = dir
            lastTapped = dir
            read(end = null, how = How.FOCUS, step = dir, afterBadRequest = true)
            return
        }
        send(dir, viaRetry = true)
    }

    private fun send(dir: WeekStep, viaRetry: Boolean) {
        val week = _data.value ?: return
        if (_busy.value != null || _retrying.value) return
        val end = (if (dir == WeekStep.EARLIER) week.earlier else week.later) ?: return
        act++
        returning = 0
        _busy.value = dir
        // the line and its button stay until a read lands (design 9)
        retryFirstPage = false
        lastTapped = dir
        read(end = end, how = if (viaRetry) How.FOCUS else How.STEP, step = dir)
    }

    /**
     * The app came to the front with this page on show: when the last answer is older than 30 seconds it asks the same as the page that stands there (the first page
     * without `end`, an older page with its own), quietly. A step that is under way is the newer one: nothing is sent.
     */
    fun cameToFront() {
        // not on show yet: the shell's word may follow (see [setShellShown]); a tab change alone never gets here
        if (!visible) {
            // paired with the shell's word when it is not on yet (it follows within the limit), or when it came a moment ago (the page's word follows)
            if (!shell || (shellAtMs != NEVER && nowMs() - shellAtMs <= FRONT_PAIR_MS)) frontAtMs = nowMs()
            return
        }
        val week = _data.value ?: return
        if (_busy.value != null || _retrying.value || returning != 0) return
        if (nowMs() - lastAnswerMs <= FRONT_MS) return
        read(end = if (week.later == null) null else week.to, how = How.RETURN)
    }

    private enum class How { QUIET, FOCUS, STEP, RETURN }

    private fun read(end: String?, how: How, step: WeekStep? = null, afterBadRequest: Boolean = false) {
        val mine = ++seq
        val myAct = act
        if (how == How.RETURN) returning = mine
        // a read sent before a newer action (open, a step, a retry) never lands, in whatever order the answers come; a return read is also dropped by a step under way
        fun stale() = myAct != act
        scope.launch {
            try {
                val w = api.energyWeek(end)
                if (stale() || mine <= applied) return@launch
                applied = mine
                if (returning == mine) returning = 0
                lastAnswerMs = nowMs()
                if (EnergyWeekShown.phase(w) == EnergyWeekShown.Phase.INVALID) {
                    failed(how, step, old = false)
                    return@launch
                }
                val before = _data.value
                _data.value = w
                _status.value = WeekStatus.READY
                _busy.value = null
                _retrying.value = false
                _stepFailed.value = null
                retryFirstPage = false
                landed(how, w, step, before)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (stale() || mine < applied) return@launch
                if (returning == mine) returning = 0
                if (e.status == 400 && step != null && !afterBadRequest) {
                    // the page it asked for is out of range (a page that was open over midnight): the first page is read, without `end`
                    read(end = null, how = how, step = step, afterBadRequest = true)
                    return@launch
                }
                if (afterBadRequest && step != null) retryFirstPage = true
                failed(how, step, old = e.status == 404)
            }
        }
    }

    private fun failed(how: How, step: WeekStep?, old: Boolean) {
        if (how != How.RETURN) _failures.value += 1
        when (how) {
            How.STEP -> { _busy.value = null; _stepFailed.value = step }
            // a retry of a step failed again: its line stayed while it was under way and is still there
            How.FOCUS -> if (step != null) { _busy.value = null; _stepFailed.value = step } else { _retrying.value = false; if (_data.value == null) _status.value = if (old) WeekStatus.OLD else WeekStatus.ERROR }
            How.QUIET -> if (_data.value == null) _status.value = if (old) WeekStatus.OLD else WeekStatus.ERROR
            // a return read that fails changes nothing
            How.RETURN -> Unit
        }
    }

    private fun landed(how: How, w: EnergyWeek, step: WeekStep?, before: EnergyWeek?) {
        // not on show, or something open over it: nothing is announced and no focus moves, and it is not kept for later
        if (!visible) return
        if (w.state == WeekState.CONSENT_MISSING) {
            if (how == How.FOCUS) _landing.value = WeekLanding(++landings, announce = false, focusPeriod = true)
            return
        }
        val gone = when (step ?: lastTapped) {
            WeekStep.EARLIER -> w.earlier == null
            WeekStep.LATER -> w.later == null
            null -> false
        }
        when (how) {
            How.QUIET -> Unit
            How.FOCUS -> _landing.value = WeekLanding(++landings, announce = false, focusPeriod = true)
            // the tapped button is gone: focus goes to the period and it is not also said as a message
            How.STEP -> _landing.value = WeekLanding(++landings, announce = !gone, focusPeriod = gone)
            // quiet; only a button that this very read took away gives its focus to the period (one that was not there before leaves the focus alone)
            How.RETURN -> if (gone && before.has(step ?: lastTapped)) _landing.value = WeekLanding(++landings, announce = false, focusPeriod = true, scrolls = false)
        }
    }

    private fun EnergyWeek?.has(step: WeekStep?): Boolean = when (step) {
        WeekStep.EARLIER -> this?.earlier != null
        WeekStep.LATER -> this?.later != null
        null -> false
    }

    companion object {
        /** The app's front word and the shell's word that the page is on show come in either order, this close together. */
        const val FRONT_PAIR_MS = 2_000L
        private const val NEVER = Long.MIN_VALUE

        /** The app comes to the front: a page whose last answer is older than this asks again. */
        const val FRONT_MS = 30_000L
    }
}
