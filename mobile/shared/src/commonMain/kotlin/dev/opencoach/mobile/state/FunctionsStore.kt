package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.format.deviceToday
import dev.opencoach.mobile.settings.PlanningKept
import dev.opencoach.mobile.settings.ShellMemory
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.text.PlanningLine
import dev.opencoach.mobile.text.PlanningRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// ADR 0033 section 3 (design D93, client batch O4): the three switches and the Garmin mode, read ONCE for everyone that needs them: the shell
// (tabs, the `+`, the routes), Instellingen › Functies, Vandaag's parts, Meldingen and the consent card. No screen reads `GET /api/functions`
// on its own.

/**
 * The switches: the `{name}` of `PUT /api/functions/{name}` and the code the server lists in `coachOff`. ENERGY (ADR 0034) is the fourth; it is
 * never in `coachOff` (the coach never receives Energie data); it is offered in the first-login flow too ([flow]).
 */
enum class FunctionKey(val path: String, val code: String) {
    WEEK("week", "WEEK"), FOOD("food", "FOOD"), WEIGHT("weight", "WEIGHT"), ENERGY("energy", "ENERGY");

    companion object {
        /** The key of a `coachOff` code; null for a code this app does not know (never shown). */
        fun ofCode(code: String): FunctionKey? = entries.firstOrNull { it.code == code && it != ENERGY }

        /** The switches the first-login flow's step 2 lists (the three of ADR 0033, and Energie of ADR 0034 section 1.1 with its consent first). */
        val flow: List<FunctionKey> = listOf(WEEK, FOOD, WEIGHT, ENERGY)
    }
}

/**
 * The value every consumer reads (ADR 0033 section 3.1 `ActiveFunctions`): which switches are on. All on is the answer to anything
 * that is not a 200 (section 9 "Compatibility"), to a server from before ADR 0033, and to "not read yet" on a first launch (a later one starts
 * with the last answer, E65). Energie (ADR 0034) is the exception: it is OFF for all of those, so no Energie tab appears for a server that does
 * not know it or has never answered.
 */
data class ActiveFunctions(val week: Boolean = true, val food: Boolean = true, val weight: Boolean = true, val energy: Boolean = false) {
    fun on(fn: FunctionKey): Boolean = when (fn) {
        FunctionKey.WEEK -> week
        FunctionKey.FOOD -> food
        FunctionKey.WEIGHT -> weight
        FunctionKey.ENERGY -> energy
    }

    /**
     * The tab keys in the fixed order Vandaag · [Energie] · Coach · [Eten] · [Week] · Verloop (ADR 0034 section 1.2, with the ADR 0033 section 3.3
     * rules): the visible set at regular width. Vandaag, Coach and Verloop are always there; no placeholder stands in for a tab that is off.
     */
    val tabKeys: List<String> get() = shellTabs(startEnergy = false, compact = false)

    /**
     * The tabs the shell shows (ADR 0034 sections 1.2 and 1.3). [startEnergy]: the start screen is Energie, so Energie is the FIRST tab (only
     * with Energie on). [compact]: a phone-width window; with all of Energie, Eten and Week on there would be six tabs, so Week leaves the tab bar
     * (it is reached from Vandaag's "Gepland" row). With fewer than six on, nothing leaves.
     */
    fun shellTabs(startEnergy: Boolean, compact: Boolean): List<String> = buildList {
        add("today"); add("coach")
        if (food) add("food")
        if (week && !(compact && energy && food)) add("week")
        add("days")
        if (energy) add(if (startEnergy) 0 else 1, "energy")
    }

    /**
     * True when [token] (a route or door key, `key[:arg]`) leads to a function that is off: a deep link or a stale route then opens Vandaag
     * and no page (section 3.3 "Hidden routes"). Eten covers its pages and sheets; `today:week` (the Garmin week) is the route `today`.
     */
    fun hides(token: String): Boolean = when (token.substringBefore(':')) {
        "food", "food-day", "food-target", "food-add", "food-edit", "food-body" -> !food
        "week" -> !week
        "weight" -> !weight
        "energy", "energy-yesterday", "energy-patterns", "energy-week" -> !energy
        else -> false
    }

    /** The `+` (and its long press): it adds food, so it goes with Eten. */
    val addFood: Boolean get() = food

    companion object {
        val ALL_ON = ActiveFunctions()

        fun of(view: FunctionsView): ActiveFunctions = ActiveFunctions(view.week.on, view.food.on, view.weight.on, view.energy.on)
    }
}

/** What the last write says, one line at a time on Functies (section 3.5 and D93 "Saving"). */
sealed interface FunctionsResult {
    /** A switch was saved: `fn.done.<fn>.<on|off>`. */
    data class Done(val fn: FunctionKey, val on: Boolean) : FunctionsResult

    /** A switch did not save: `fn.saveFailed` with `fn.retry`, which asks for [on] again. */
    data class Failed(val fn: FunctionKey, val on: Boolean, /** ADR 0044 D12: a demo server refused it (`demo.readOnly`, no retry). */ val refused: Boolean = false) : FunctionsResult

    /** ADR 0044 D12: a demo server refused the "no Garmin" answer: `demo.readOnly`, no retry. */
    data object AnswerRefused : FunctionsResult

    /** `409 GARMIN_CONNECTED` on "Ik heb geen Garmin": `fn.error.GARMIN_CONNECTED`. */
    data object GarminConnected : FunctionsResult

    /** The answer "no Garmin" did not save: `fn.saveFailed` with `fn.retry`. */
    data object AnswerFailed : FunctionsResult

    /** `409 ENERGY_CONSENT_REQUIRED` on "Energie aan": the switch stays off and the consent opens again (no line of its own). */
    data object ConsentRequired : FunctionsResult

    /** ADR 0051: the switch "Hulp bij plannen" was saved: `planning.done.*` ([line] says which; H12). */
    data class PlanningDone(val on: Boolean, val line: PlanningLine) : FunctionsResult

    /** ADR 0051: the switch did not save: `fn.saveFailed` with `fn.retry`, which asks for [on] again; [refused] = a demo server refused it (no retry). */
    data class PlanningFailed(val on: Boolean, val refused: Boolean = false, /** Step 2: it was "Weer sturen"; "Opnieuw" sends that again. */ val resume: Boolean = false) : FunctionsResult
}

/** What a tap on the help question (setup, card or switch) is doing (ADR 0051 section 8.1). */
enum class PlanningTapState { SAVING, FAILED, DONE }

/**
 * The newest tap on the answer to "Hulp bij plannen", whichever control it came from (setup, card, switch, "Opnieuw"): ADR 0051 section 8 "Owner".
 * [n] rises with every tap; [on] is what was asked; [line] says what the saved answer means (set when [state] is DONE); [demo] = a demo server refused;
 * [viaSwitch] = the tap came from the row in Functies, which owns the page's one result line.
 */
data class PlanningTap(
    val n: Long, val on: Boolean, val state: PlanningTapState, val line: PlanningLine? = null, val demo: Boolean = false, val viaSwitch: Boolean = false,
    /** Step 2: the tap is "Weer sturen" (a pause ends); its line is [PlanningLine.RESUMED]. */
    val resume: Boolean = false,
)

/**
 * The last server answer read in this run of the app and the local day it was read on (ADR 0051 H11): the card on Vandaag draws only from one of
 * today, never from a cache, the kept tabs or a default. [seq] rises with every applied answer.
 */
data class LiveAnswer(val seq: Int, val day: String, val view: FunctionsView)

/**
 * `GET /api/functions` and its writes. [active] is the set the app draws: the last answered one, which [memory] keeps for the next start (ADR 0033
 * E65: the first frame has the tabs of the answer), all on when nothing is kept and after a read the server failed. A read that got no answer at
 * all (no connection) says nothing about the switches: the set on show stays. [known] is the last answered view (null after any failure and before
 * the first answer): the consent card and the Functies rows read it.
 */
class FunctionsStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** A switch or the Garmin answer was saved: what depends on it (Meldingen's `hidden`, the setup steps) is read again. */
    private val onChanged: () -> Unit = {},
    /** ADR 0034 section 1.1: the server refused "Energie aan" with `409 ENERGY_CONSENT_REQUIRED`: the consent sheet opens (again). */
    private val onConsentRequired: () -> Unit = {},
    private val memory: ShellMemory? = null,
    /** The device's local date ("2026-12-26"); the JVM snapshot harness pins it. ADR 0051 H11 reads the day of every answer from it. */
    private val todayDate: () -> String = ::deviceToday,
    /** ADR 0051 H9: the Friday the question was on a screen, kept on the device before it is sent. Null = none kept (a test, a preview). */
    private val kept: PlanningKept? = null,
) {
    private val _active = MutableStateFlow(memory?.functions ?: ActiveFunctions.ALL_ON)
    val active: StateFlow<ActiveFunctions> = _active.asStateFlow()
    private val _known = MutableStateFlow<FunctionsView?>(null)
    val known: StateFlow<FunctionsView?> = _known.asStateFlow()

    // ADR 0051 H11: the last applied answer with the day it was read on; a failed read keeps it (an open card stays), only a new login forgets it.
    private val _live = MutableStateFlow<LiveAnswer?>(null)
    val live: StateFlow<LiveAnswer?> = _live.asStateFlow()

    /** The device's local date, for the screens that decide by weekday. */
    fun today(): String = todayDate()

    val view: Loader<FunctionsView> = Loader(scope) { read() }

    // ADR 0033 E58: every functions request (a GET or a PUT) takes the next number when it is sent. A response applies only when its number is
    // higher than the last applied one and, for a GET, no PUT was sent after that GET: a read sent before a write never overwrites the write's
    // answer, and two writes answered out of order end in the later write's state.
    private var seq = 0L
    private var lastApplied = 0L
    private var lastPutSent = 0L
    /** The last applied view (null before the first answer and after a failed read): what a superseded read gives back to its [Loader]. */
    private var latest: FunctionsView? = null

    private suspend fun read(): FunctionsView {
        val n = ++seq
        val answer: Result<FunctionsView> = try {
            Result.success(api.functions())
        } catch (e: ApiException) {
            Result.failure(e)
        }
        if (n <= lastApplied || lastPutSent > n) {
            // Superseded by a write (or a newer answer): this answer is not applied. Its Loader keeps the applied view, or waits for the
            // write's answer (every write ends in a `view.set` or one new read).
            return latest ?: throw CancellationException("a newer functions answer applies")
        }
        lastApplied = n
        return answer.fold(
            onSuccess = { v -> latest = v; accept(v); v },
            onFailure = { e ->
                // Any non-200 and any network failure: CONNECTED, nothing known. The tabs: all on after an answer that is not a 200; without a
                // connection they stay as they are (E65), so the bar does not jump at a start on a bad line.
                latest = null
                _known.value = null
                if ((e as? ApiException)?.kind != ApiException.Kind.NETWORK) _active.value = ActiveFunctions.ALL_ON
                throw e
            },
        )
    }

    private fun accept(v: FunctionsView) {
        val next = ActiveFunctions.of(v)
        memory?.remember(next)
        _known.value = v
        _active.value = next
        _live.value = LiveAnswer((_live.value?.seq ?: 0) + 1, todayDate(), v)
    }

    /** A write's 200: its body is the view (E58), unless a later write was already answered. True when applied. */
    private fun applyWrite(n: Long, v: FunctionsView): Boolean {
        if (n <= lastApplied) return false
        lastApplied = n
        latest = v
        accept(v)
        view.set(v)
        return true
    }

    /** The mode on show; nothing answered (yet), an error or a code this app does not know reads as CONNECTED. */
    fun mode(): GarminMode = NoGarminText.mode(view.state.value)

    /** The app opened or came back to the foreground (and the first read of a session): the switches are read again, unless a read runs. */
    fun onForeground() = view.reloadIfStale(0)

    // ---- the switches ----

    private val _pending = MutableStateFlow<Map<FunctionKey, Boolean>>(emptyMap())
    /** The switches whose save is running, with the value asked for: the row shows it at once, and gives it back when the save fails. */
    val pending: StateFlow<Map<FunctionKey, Boolean>> = _pending.asStateFlow()
    private val _result = MutableStateFlow<FunctionsResult?>(null)
    val result: StateFlow<FunctionsResult?> = _result.asStateFlow()

    // ADR 0048 R26 (amends E58): the line under the switches belongs to the newest TAP, whatever order the answers come in. A tap (a switch or
    // the Garmin answer) takes the next number; [resultTap] is the number of the tap whose result is on show (0 = none).
    private var tapSeq = 0L
    private var resultTap = 0L

    /** A failure of tap [t] shows, unless a newer tap already has a result on show (an older failure never covers a newer result). */
    private fun showFailure(t: Long, r: FunctionsResult) {
        if (t < resultTap) return
        resultTap = t
        _result.value = r
    }

    /** A success of tap [t] shows only when it is the newest tap: the done line is the newest tapped switch's, with that body's own value. */
    private fun showDone(t: Long, r: FunctionsResult) {
        if (t != tapSeq) return
        resultTap = t
        _result.value = r
    }

    fun clearResult() {
        resultTap = 0
        _result.value = null
    }

    /** A tap on a switch: `PUT /api/functions/{name}`; the answer is the new view, which the shell then draws (tabs come and go). */
    fun set(fn: FunctionKey, on: Boolean, settled: (FunctionsResult?) -> Unit = {}) {
        if (fn in _pending.value) {
            settled(null)
            return
        }
        _pending.value = _pending.value + (fn to on)
        clearResult()
        val tap = ++tapSeq
        scope.launch {
            // Numbered when it leaves, like a read (a read started by the same tick leaves first and is numbered first).
            val n = ++seq
            lastPutSent = n
            // This tap's OWN outcome: what [settled] hears, whatever a newer tap has put on the shared result line (R26).
            var outcome: FunctionsResult? = null
            try {
                val v = api.putFunction(fn.path, on)
                // The view stays the newest answer's (an older answer is not applied); the done line follows the body's own value of the switch
                // (E58) and shows for the newest tap (R26), so an older tap's late answer still ends its own row but leaves the line alone.
                applyWrite(n, v)
                outcome = FunctionsResult.Done(fn, ActiveFunctions.of(v).on(fn))
                showDone(tap, outcome)
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // A failed write changes nothing, gives the switch back, and reads once (the server may have stored it before the connection broke).
                if (fn == FunctionKey.ENERGY && on && e.kind == ApiException.Kind.HTTP && e.code == "ENERGY_CONSENT_REQUIRED") {
                    // The stored consent is missing or old (another device, a new version): not a failure, the consent opens again.
                    outcome = FunctionsResult.ConsentRequired
                    showFailure(tap, outcome)
                    view.reload()
                    onConsentRequired()
                } else {
                    outcome = FunctionsResult.Failed(fn, on, refused = e.isDemoReadOnly)
                    showFailure(tap, outcome)
                    view.reload()
                }
            } finally {
                _pending.value = _pending.value - fn
                // After the 409 branch has run (it opened the consent), so a caller that closes its sheet sees `ConsentRequired` and keeps it:
                // the tap's own outcome, not the shared line a newer tap may have taken.
                settled(outcome)
            }
        }
    }

    /** `fn.retry` under a failed switch or a failed answer. */
    fun retry() {
        when (val r = _result.value) {
            is FunctionsResult.Failed -> set(r.fn, r.on)
            is FunctionsResult.PlanningFailed -> savePlanning(r.on, viaSwitch = true, resume = r.resume)
            FunctionsResult.AnswerFailed -> answerGarmin(lastAnswer)
            else -> Unit
        }
    }

    // ---- ADR 0051: "Hulp bij plannen" (not a fifth switch: H3) ----

    private val _planningTap = MutableStateFlow<PlanningTap?>(null)

    /** The newest tap on the answer, null before the first; the setup question, the card and the row all read it (section 8 "Owner"). */
    val planningTap: StateFlow<PlanningTap?> = _planningTap.asStateFlow()

    private var planningTapSeq = 0L

    /**
     * H4/H6: the one write of the answer (setup, card, switch, "Opnieuw"): `PUT /api/functions/planning`. Sends nothing when the last answer had no
     * `planning` (an older server refuses it). The newest tap owns [planningTap]: an older tap's late answer or failure changes nothing, and the
     * view stays the newest answer's (E58). A failure gives the last confirmed value back and reads once (the server may have stored it).
     * [viaSwitch]: the tap came from Functies, whose one result line (R26) it then owns.
     */
    fun savePlanning(on: Boolean, viaSwitch: Boolean = false, resume: Boolean = false) {
        val base = _live.value?.view ?: return
        if (base.planning == null) return
        val weekWasOff = !base.week.on
        val tap = ++tapSeq
        val mine = ++planningTapSeq
        _planningTap.value = PlanningTap(mine, on, PlanningTapState.SAVING, viaSwitch = viaSwitch, resume = resume)
        if (viaSwitch) clearResult()
        scope.launch {
            val n = ++seq
            lastPutSent = n
            try {
                val v = api.putPlanning(on)
                applyWrite(n, v)
                val newest = _planningTap.value?.n == mine
                if (newest) {
                    val answered = v.planning?.on ?: on
                    // ADR 0051 9.2: "Weer sturen" says `planning.resumed` ("Volgende zondag"), except when the next proposal is today's (a Sunday before 18:00): tonight.
                    val tonight = v.planning?.nextOn == todayDate()
                    val line = if (resume && answered && !tonight) PlanningLine.RESUMED else PlanningRules.lineFor(answered, weekWasOff, v.planning?.nextOn, todayDate())
                    _planningTap.value = PlanningTap(mine, on, PlanningTapState.DONE, line, viaSwitch = viaSwitch, resume = resume)
                    if (viaSwitch) showDone(tap, FunctionsResult.PlanningDone(answered, line))
                }
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (_planningTap.value?.n == mine) {
                    _planningTap.value = PlanningTap(mine, on, PlanningTapState.FAILED, demo = e.isDemoReadOnly, viaSwitch = viaSwitch, resume = resume)
                    if (viaSwitch) showFailure(tap, FunctionsResult.PlanningFailed(on, refused = e.isDemoReadOnly, resume = resume))
                }
                view.reload()
            }
        }
    }

    /** "Opnieuw" on the question: the last tap again (nothing when the last tap did not fail). */
    fun retryPlanning() {
        val t = _planningTap.value ?: return
        if (t.state == PlanningTapState.FAILED && !t.demo) savePlanning(t.on, t.viaSwitch, t.resume)
    }

    /** The Friday kept on this device (H9), null = none. */
    fun keptFriday(): String? = kept?.friday()

    /**
     * H8/H9: the whole card has been seen for its second in the weekend whose Friday is [friday]: the Friday is kept on the device FIRST, then
     * `PUT /api/functions/planning/asked` goes out. The answer is not applied (it changes nothing the card draws); a failure is silent: the kept
     * Friday is what makes the next visit send it again.
     */
    fun reportAsked(friday: String) {
        kept?.keep(friday)
        sendAsked(friday)
    }

    /** H9: the same Friday again (a report of an earlier weekend was lost and the server still says never answered). Sends nothing without `planning`. */
    fun sendAsked(friday: String) {
        if (_live.value?.view?.planning == null) return
        scope.launch {
            try {
                api.putPlanningAsked(friday)
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                // lost: the Friday kept on the device sends it again at the next visit
            }
        }
    }

    // ---- "Ik heb geen Garmin" (and, in the onboarding flow, "Ja") ----

    private val _answering = MutableStateFlow(false)
    val answering: StateFlow<Boolean> = _answering.asStateFlow()
    private var lastAnswer = "NO"

    /** `PUT /api/functions/garmin {"answer":"NO"}`, no confirmation (connecting a Garmin later undoes it). A 409 says a key is stored. */
    fun answerNoGarmin() = answerGarmin("NO")

    /** `PUT /api/functions/garmin {"answer": "YES" | "NO"}` (O5: step 1's track). The 200 body is the view; a 409 says a key is stored. */
    fun answerGarmin(answer: String) {
        if (_answering.value) return
        _answering.value = true
        clearResult()
        val tap = ++tapSeq
        lastAnswer = answer
        scope.launch {
            val n = ++seq
            lastPutSent = n
            try {
                val v = api.putGarminAnswer(answer)
                applyWrite(n, v)
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                showFailure(
                    tap,
                    when {
                        NoGarminText.isConnected(e) -> FunctionsResult.GarminConnected
                        e.isDemoReadOnly -> FunctionsResult.AnswerRefused
                        else -> FunctionsResult.AnswerFailed
                    },
                )
                // A failed write changes nothing and reads once; after a 409 the read says CONNECTED (a key is stored after all).
                view.reload()
            } finally {
                _answering.value = false
            }
        }
    }
}
