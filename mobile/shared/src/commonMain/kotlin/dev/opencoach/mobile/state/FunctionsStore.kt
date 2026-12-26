package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.text.NoGarminText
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
 * that is not a 200 (section 9 "Compatibility"), to a server from before ADR 0033, and to "not read yet" on a first launch. Energie
 * (ADR 0034) is the exception: it is OFF for all of those, so no Energie tab appears for a server that does not know it or has not answered.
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
        "food", "food-target", "food-add", "food-edit", "food-body" -> !food
        "week" -> !week
        "weight" -> !weight
        "energy", "energy-yesterday", "energy-patterns" -> !energy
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
}

/**
 * `GET /api/functions` and its writes. [active] is the set the app draws: the last answered one, all on after any failed read, all on
 * before the first read of a launch (never a flash of a missing tab: while a re-read runs the last answer stays). [known] is the last
 * answered view (null after a failure and before the first answer): the consent card and the Functies rows read it.
 */
class FunctionsStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** A switch or the Garmin answer was saved: what depends on it (Meldingen's `hidden`, the setup steps) is read again. */
    private val onChanged: () -> Unit = {},
    /** ADR 0034 section 1.1: the server refused "Energie aan" with `409 ENERGY_CONSENT_REQUIRED`: the consent sheet opens (again). */
    private val onConsentRequired: () -> Unit = {},
) {
    private val _active = MutableStateFlow(ActiveFunctions.ALL_ON)
    val active: StateFlow<ActiveFunctions> = _active.asStateFlow()
    private val _known = MutableStateFlow<FunctionsView?>(null)
    val known: StateFlow<FunctionsView?> = _known.asStateFlow()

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
                // Any non-200 and any network failure: all on, CONNECTED, nothing hidden.
                latest = null
                _known.value = null
                _active.value = ActiveFunctions.ALL_ON
                throw e
            },
        )
    }

    private fun accept(v: FunctionsView) {
        _known.value = v
        _active.value = ActiveFunctions.of(v)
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
            FunctionsResult.AnswerFailed -> answerGarmin(lastAnswer)
            else -> Unit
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
