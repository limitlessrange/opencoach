package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.EnergyCategories
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.Batteries
import dev.opencoach.mobile.api.BatteriesWrite
import dev.opencoach.mobile.api.BatteryExercise
import dev.opencoach.mobile.api.ExerciseState
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyMomentInput
import dev.opencoach.mobile.api.EnergyMomentSaved
import dev.opencoach.mobile.api.EnergyOwnCategory
import dev.opencoach.mobile.api.EnergyOwnRef
import dev.opencoach.mobile.api.EnergyPatterns
import dev.opencoach.mobile.api.EnergyQuestion
import dev.opencoach.mobile.api.EnergyState
import dev.opencoach.mobile.api.NotificationSettings
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.text.BatteryRemind
import dev.opencoach.mobile.text.BatteryShown
import dev.opencoach.mobile.text.BatterySmall
import dev.opencoach.mobile.text.Remind
import dev.opencoach.mobile.text.RemindLanding
import dev.opencoach.mobile.text.Small
import dev.opencoach.mobile.text.SmallAct
import dev.opencoach.mobile.text.SmallActState
import dev.opencoach.mobile.text.SmallFocusTarget
import dev.opencoach.mobile.text.SmallSeen
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.text.EnergyQuestions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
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

    /** A question answered with an activity (ADR 0034 section 20.14): "Vastgelegd: {category} om {time}." under the new moment's row ([id]), with Ongedaan maken for 10 s. */
    data class Answered(val id: String, val question: EnergyQuestion, val target: LogTarget, val undo: Boolean, val stamp: Long) : LogResult {
        override fun toString(): String = "Answered(redacted)" // it holds the activity
    }

    /** "Niets bijzonders": "Goed, deze vraag is weg." in the row's place, with Ongedaan maken for 10 s. */
    data class Dismissed(val question: EnergyQuestion, val undo: Boolean, val stamp: Long) : LogResult

    /** "Weggehaald." after an undo of a question's answer: it stands in the question's row. */
    data class UndoneQuestion(val question: EnergyQuestion) : LogResult

    /** "Opslaan lukte niet." of an undo that failed, under [anchor]. */
    data class ErrorQuestion(val anchor: QuestionAnchor) : LogResult
}

/** Where a question's line stands in the list: under a moment's row, or under (in place of) a question's row. */
sealed interface QuestionAnchor {
    data class OfMoment(val id: String) : QuestionAnchor
    data class OfQuestion(val id: String, val start: String) : QuestionAnchor {
        override fun toString(): String = "OfQuestion(redacted)" // it holds a time
    }
}

/** Question lines stand in the list; today's lines stand under "Wat deed je?" (null). */
fun LogResult?.anchor(): QuestionAnchor? = when (this) {
    is LogResult.Answered -> QuestionAnchor.OfMoment(id)
    is LogResult.Dismissed -> QuestionAnchor.OfQuestion(question.id, question.start)
    is LogResult.UndoneQuestion -> QuestionAnchor.OfQuestion(question.id, question.start)
    is LogResult.ErrorQuestion -> anchor
    else -> null
}

/** Which of the two writes of a question failed: a tile (`energy.log.failed`) or "Niets bijzonders" (`energy.saveFailed`). */
enum class QuestionFail { LOG, SAVE }

/** What the invisible status region of the list says once (section 20.14 "Said and seen"). [n] counts, so the same sentence twice is announced twice. */
enum class SaidKind { ANSWERED, GONE, UNDONE, SAVE_FAILED, LOG_FAILED }
data class Said(val kind: SaidKind, val n: Int, val answered: LogResult.Answered? = null) {
    override fun toString(): String = "Said(redacted)" // it holds an answered question
}

/** Where focus goes after an action: a moment's row, a question's row, or the list's heading. */
sealed interface FocusTarget {
    data class MomentRow(val id: String) : FocusTarget
    data class QuestionRow(val id: String) : FocusTarget
    data object Heading : FocusTarget
}

/**
 * A move of focus (section 20.14 "Focus"). [n] counts the requests. [onlyIfFree]: a failure moves it only when no sheet is open and it stands on
 * nothing, on the list's heading or on the row or line that goes ([goneMoment] is that moment's row); the screen decides with [FocusRule.failMoves].
 */
data class FocusRequest(val target: FocusTarget, val n: Int, val onlyIfFree: Boolean = false, val goneMoment: String? = null)

/** What holds focus, as far as a failure's move needs to know. */
enum class FocusHolder { NOTHING, HEADING, GONE_ROW_OR_LINE, OTHER }

object FocusRule {
    /** A failed answer moves focus to its question's row only when no sheet is open and focus stands on nothing, on the heading or on what goes. */
    fun failMoves(sheetOpen: Boolean, holder: FocusHolder): Boolean = !sheetOpen && holder != FocusHolder.OTHER

    /**
     * Whether a move of focus the reminder question makes may happen (ADR 0035 section 11.12 and point 16). [blocked] = a sheet of the page or the check is open: nothing
     * moves. [RemindMove.AFTER_ANSWER]: focus stood on the block or on nothing ([failMoves]); [RemindMove.AFTER_READ]: only when it stood on the block; [RemindMove.OWN] always.
     */
    fun remindMoves(move: RemindMove, blocked: Boolean, holder: RemindHolder): Boolean = when (move) {
        RemindMove.OWN -> true
        RemindMove.AFTER_ANSWER -> failMoves(blocked, if (holder == RemindHolder.OTHER) FocusHolder.OTHER else FocusHolder.NOTHING)
        RemindMove.AFTER_READ -> !blocked && holder == RemindHolder.BLOCK
    }
}

/** What caused a move of focus in the reminder block: the person's own tap, the answer to it, or a read of the day. */
enum class RemindMove { OWN, AFTER_ANSWER, AFTER_READ }

/** Where focus stood when a move of the reminder block comes: on the block (or on what the block just lost), on nothing, or on something else. */
enum class RemindHolder { BLOCK, NOTHING, OTHER }

/**
 * The open flow of the daily check. [step] is 0-based (the last screen, the over-limit question, is `items.size`); [busy] the answer on its way (one request at a time);
 * [failed] the answer that was not saved; [saved] "Opgeslagen." on this screen. [id] tells a late answer which flow it belongs to.
 */
data class CheckFlow(val id: Int, val step: Int, val busy: Int? = null, val failed: Int? = null, val saved: Boolean = false)

/** Where focus goes after an action on the reminder block (ADR 0035 section 11.12): a verb, the line, or "Wat is dit?" right above the block when the block goes. */
enum class RemindFocus { YES, NO, LINE, WHAT }

/** A move of focus around the reminder block; [n] counts the requests, so the same target twice moves twice; [move] says what caused it ([FocusRule.remindMoves]). */
data class RemindFocusRequest(val target: RemindFocus, val n: Int, val move: RemindMove = RemindMove.OWN)

/** A move of focus inside the block of something small; [n] counts the requests, so the same target twice moves twice. */
data class SmallFocusRequest(val target: SmallFocusTarget, val n: Int)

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
    /** Every 200 of `PUT /api/notifications/day-check` goes to the notification store (section 11.12), also when the visit is over: else a later save at Meldingen would send an old `false`. */
    private val onDayCheckAnswered: (NotificationSettings) -> Unit = {},
    /** The 200 of "Nooit meer tonen" (false) and of its undo (true) goes to the settings store, which takes that one field over (section 12.12 "Settings"). */
    private val onExercisesSwitch: (Boolean) -> Unit = {},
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

    // ---- the reminder question and `?check=1` (ADR 0035 sections 11.12 and 11.13) ----
    private val _remind = MutableStateFlow<Remind>(Remind.Open)

    /** The visit's one value about the question; the card draws [BatteryRemind.plan] of it and the day's `askReminderAt`. */
    val remind: StateFlow<Remind> = _remind.asStateFlow()
    private val _remindFocus = MutableStateFlow<RemindFocusRequest?>(null)

    /** The move of focus inside the block (a verb or the line); the card's heading is [headingFocus]. */
    val remindFocus: StateFlow<RemindFocusRequest?> = _remindFocus.asStateFlow()
    private val _meldingen = MutableStateFlow(0)

    /** Counts the times a yes without a device sends the person to Meldingen; the screen opens it (`settings:notifications`) when it changes. */
    val openMeldingen: StateFlow<Int> = _meldingen.asStateFlow()

    // ---- something small at a very low score (ADR 0035 section 12.12) ----
    private val _small = MutableStateFlow(Small())

    /** The visit's value about the block (open, number, opened, act); the card draws [BatterySmall.plan] of it and the day's `batteries.exercise`. Starts again with the visit. */
    val small: StateFlow<Small> = _small.asStateFlow()
    private val _smallFocus = MutableStateFlow<SmallFocusRequest?>(null)

    /** The move of focus inside the block (the row, the line or a verb); the card takes it or refuses it ([FocusRule.remindMoves], AFTER_ANSWER). */
    val smallFocus: StateFlow<SmallFocusRequest?> = _smallFocus.asStateFlow()

    /** What the block stood for when it last changed: a new one starts [small] again ([BatterySmall.reconcile]). */
    private var smallSeen: SmallSeen? = null

    /** The last failure of a said verb landed while the page was on show and no check was open. A hidden page draws it only on return, and then it may not scroll (section 12.12). */
    var smallFailOnShow = false
        private set

    /** Counts the visits, dates and lost consents that end a said verb: its late answer changes nothing on the page (the day takes the 200 all the same). */
    private var smallEpoch = 0
    private var smallActN = 0
    private var switchActN = 0
    private var smallFocusN = 0

    /** Another visit or another date: an answer still on its way no longer belongs to the page (the notification store takes it all the same). */
    private var remindGen = 0
    private var remindFocusN = 0

    /** `?check=1` (section 11.13): reads sent after this number may take the flag; null = no flag. */
    private var tapAfter: Int? = null

    /** The tab choice that follows the tap is the tap's own: it does not end the visit the tap started. */
    private var tapOwnChoice = false

    // ---- the questions (ADR 0034 section 20.14): what the page holds ----
    private val _questions = MutableStateFlow<List<EnergyQuestion>>(emptyList())

    /** The questions shown: what the server last [served] within what the person has been shown in this visit ([known]); never one that appears under a finger. */
    val questions: StateFlow<List<EnergyQuestion>> = _questions.asStateFlow()
    private var served: List<EnergyQuestion> = emptyList()
    private var known: Set<String> = emptySet()

    /** The ids the person has been shown in this visit (tests and the screen's "seen" flag). */
    val knownIds: Set<String> get() = known
    private val _fails = MutableStateFlow<Map<String, QuestionFail>>(emptyMap())

    /** A question whose answer failed: a second line in its own row, not the page's one result line. */
    val failures: StateFlow<Map<String, QuestionFail>> = _fails.asStateFlow()
    private val _pinned = MutableStateFlow<Set<String>>(emptySet())

    /** Moments shown past the cap because a line stood under them; they stay shown until the page is left. */
    val pinned: StateFlow<Set<String>> = _pinned.asStateFlow()
    private val _said = MutableStateFlow<Said?>(null)

    /** The words of the status region: a question's line or failure, said once. */
    val said: StateFlow<Said?> = _said.asStateFlow()
    private val _seen = MutableStateFlow(false)

    /** A question was on the page in this visit: `energy.explain.4` and the status region exist from then on. */
    val seenQuestion: StateFlow<Boolean> = _seen.asStateFlow()
    private val _focus = MutableStateFlow<FocusRequest?>(null)

    /** The move of focus after an action; the screen moves it after the update that placed its target. */
    val focus: StateFlow<FocusRequest?> = _focus.asStateFlow()
    private val _scroll = MutableStateFlow(0)

    /** Counts the times the page scrolls, without animation, just far enough that row and line stand above the tab bar. */
    val scrollToLine: StateFlow<Int> = _scroll.asStateFlow()

    /** Section 20.14 "Which read asks": the next read carries `questions=new`. [askGen] counts the times it was set. */
    private var askOwed = true
    private var askGen = 0

    /** Question id to moment id: one id per question, never shared with the 60-second slot of "Wat deed je?". */
    private val qIds = mutableMapOf<String, String>()

    /**
     * Per moment id: the question this moment answers and the newest-act token of that question at the tap (#355). An edit of the moment that fails when the server never had it
     * puts the question back, but only while that tap is still the newest act on the question. It goes with the questions when the page is on another date.
     */
    private val answers = mutableMapOf<String, Answer>()

    private class Answer(val question: EnergyQuestion, val act: RowWrite)
    private val nothing = mutableMapOf<String, Deferred<*>>()
    private val undoing = mutableMapOf<String, Deferred<*>>()
    private var saidN = 0
    private var focusN = 0
    private var lastAnswerMs = 0L

    private var seq = 0
    private var applied = 0
    private var lastWrite = 0
    private var shown = false
    private var flying = 0
    private var writing = 0

    /** R25 (#61): a read was dropped because of a write; one read is owed once no write is under way. */
    private var owed = false

    /** The newest read sent while no write was under way, while it is in flight (0 otherwise): it saw the last write's result. */
    private var postWrite = 0

    /** A dropped read did not owe its read because [postWrite] is on its way and covers it. */
    private var covered = false
    private val rows = mutableMapOf<String, Int>()
    /** The newest write of each moment id still open: the end of the line of [inLine]. */
    private val flight = mutableMapOf<String, Job>()

    /**
     * What the server has (ADR 0034 section 20.14, "What the server has"): per moment id the newest of the answer to a write and the moment in a read that was applied,
     * with its date. A DELETE does not clear it. A failed delete or undo brings it back and putting a deleted moment back sends it, so an edit that had arrived is
     * never undone by the way; nothing kept (never stored) = the row as it stood at the tap. An edit that only waits in the line is not in it.
     */
    private val serverHas = mutableMapOf<String, Held>()

    private data class Held(val moment: EnergyMoment, val date: String)
    private var catsSeq = 0
    private var batterySeq = 0
    private var flowIds = 0
    private var flowDate: String? = null
    private var shownDate: String? = null
    /** The tap of a tile that is still a retry (same tile within [RETRY_MS]); an edit of its moment ends it (ADR 0034 section 20.14, "A retry"): the same tile tapped again is a new moment. */
    private var attempt: Attempt? = null
    private var pollJob: Job? = null
    /** Every poll job that has not ended (a cancelled one can still hold its read): a new job waits for all of them. */
    private var pollJobs: List<Job> = emptyList()
    private var visible = false

    /** The screen said it is not on show (it was on show before, or never said): only a failure's move of focus waits for that. */
    private var hidden = false

    /** True while the poll's own read is open: its failure is followed by the backoff, not by a hand-over. */
    private var ticking = false

    private data class Attempt(val key: String, val id: String, val at: String, val t: Long)

    val yesterday: Boolean get() = !poll

    private fun launchRead() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { read() }
    }

    /** Sets the flag: the next read asks (opening the page, "Opnieuw", a consent given again, a return to today), also while a read is in flight. */
    fun owe() {
        askOwed = true
        askGen++
    }

    /** One read; true = it got an answer (applied or not). */
    suspend fun read(): Boolean {
        val mine = ++seq
        val duringWrite = writing > 0
        if (!duringWrite) postWrite = mine
        val asks = askOwed
        val gen = askGen
        flying++
        var released = false
        fun release() {
            if (!released) {
                released = true
                flying--
            }
        }
        return try {
            val d = api.energyDay(date, asks)
            release()
            lastAnswerMs = nowMs()
            if (postWrite == mine) {
                postWrite = 0
                covered = false
            }
            if (!duringWrite && mine > applied && mine > lastWrite) {
                applied = mine
                shown = true
                // a read that was applied is what the server has now (20.14); one that was dropped is not
                for (m in d.moments) serverHas[m.id] = Held(m, d.date)
                // this read was sent after the last write ended and saw its result: a debt of an earlier read (a quiet read that failed) is paid
                owed = false
                apply(d, asks)
                _status.value = DayStatus.READY
                reconcileFlow(d)
                takeTap(d, mine)
                if (_up.value == null && d.state != EnergyState.CONSENT_MISSING) _up.value = BatteryShown.cardUp(yesterday, hourOf(nowMs()), d.batteries)
                if (asks && askGen == gen) askOwed = false
            } else if (mine > applied) {
                // ADR 0048 R25 (#61): dropped because a write was under way (or ended after it was sent): owed once, after the last write ended.
                // A read that a newer applied read replaced lost nothing and owes nothing. A read sent after that write and still on its way is that
                // read: one quiet read, not two (if it fails, the debt is taken back below).
                if (postWrite > lastWrite) covered = true else {
                    owed = true
                    if (writing == 0) settleOwed()
                }
            }
            // a read that did not ask landed while the flag is set (a return came while it was on its way): one asking read follows
            if (askOwed && flying == 0 && !owed) launchRead()
            true
        } catch (e: CancellationException) {
            if (postWrite == mine) {
                postWrite = 0
                covered = false
            }
            throw e
        } catch (e: ApiException) {
            release()
            if (postWrite == mine) {
                postWrite = 0
                // the read that was to settle a dropped one failed: the debt stays (the next write's end or drop pays it)
                if (covered) owed = true
                covered = false
            }
            if (!shown) _status.value = DayStatus.ERROR
            // a failed read while the asking flag is set and nothing else is on its way: the poll's own timer tries again (10 s, then 30 s);
            // a debt with a write still open waits for that write's end instead
            if (askOwed && flying == 0 && !(owed && writing > 0)) handOver()
            false
        } finally {
            release()
        }
    }

    private fun settleOwed() {
        if (!owed || writing > 0) return
        owed = false
        launchRead()
    }

    /** What an applied read shows: an asking read replaces the questions and [known]; any other answer shows only what is both served and known; another date knows nothing. */
    private fun apply(d: EnergyDay, asks: Boolean) {
        val before = _day.value
        val dateChanged = before != null && before.date != d.date
        val now = EnergyQuestions.usable(d.questions)
        served = now
        known = if (asks) now.map { it.id }.toSet() else if (before != null && before.date == d.date) known else emptySet()
        _day.value = d
        reconcileRemind(d, dateChanged)
        if (poll && (dateChanged || d.state == EnergyState.CONSENT_MISSING)) smallEpoch++
        reconcileSmall()
        val gone = d.state == EnergyState.CONSENT_MISSING || d.state == EnergyState.NO_GARMIN
        // another day, consent gone, Garmin gone: the question's lines and failures go with their part of the page (the screen closes the sheets).
        // The old part goes BEFORE the new questions are published, so "seen" is set from what is shown now (a new day with a question).
        val drop = dateChanged || (gone && (_result.value.anchor() != null || _fails.value.isNotEmpty() || _pinned.value.isNotEmpty() || _said.value != null))
        if (drop) dropQuestionPart()
        publishQuestions()
        if (drop && gone) _seen.value = false
    }

    /** What a read that lands does to the reminder question (table of section 11.12): another date or lost consent ends it; the rest is the block's plan. */
    private fun reconcileRemind(d: EnergyDay, dateChanged: Boolean) {
        if (!poll) return
        val r = _remind.value
        if (dateChanged) {
            endRemind()
        } else if (d.state == EnergyState.CONSENT_MISSING) {
            // the card is not drawn: a question or an answer on its way is over (a late answer changes nothing on the page); a line and "done" stay
            if (r == Remind.Open || r is Remind.Busy || r is Remind.Failed) endRemind()
        } else if (r is Remind.Failed && d.askReminderAt == null) {
            // answered on another device: the block goes, and focus that stood on its failure goes to "Wat is dit?"
            _remind.value = Remind.Open
            if (visible && _check.value == null) remindFocusOn(RemindFocus.WHAT, RemindMove.AFTER_READ)
        }
    }

    private fun endRemind() {
        remindGen++
        _remind.value = Remind.Open
        _remindFocus.value = null
    }

    /** The exercise that is served now and may be drawn (today's page, an editable complete card), or null. */
    private fun servedExercise(): BatteryExercise? = if (poll) BatterySmall.served(_day.value?.batteries, false) else null

    /** What a day that was applied (a read, an answer, an exercise write) does to the visit's value about the block ([BatterySmall.reconcile]). */
    private fun reconcileSmall() {
        if (!poll) return
        val d = _day.value
        val ex = servedExercise()
        val now = if (d != null && ex != null) SmallSeen(d.date, ex.part, ex.state) else null
        if (now == smallSeen) return
        val before = smallSeen
        smallSeen = now
        _small.value = BatterySmall.reconcile(_small.value, before, now)
    }

    private fun smallFocusOn(target: SmallFocusTarget) {
        _smallFocus.value = SmallFocusRequest(target, ++smallFocusN)
    }

    /** Shows `served ∩ known`, drops the failure lines of questions that are no longer shown (they do not come back with them), and marks that a question was seen. */
    private fun publishQuestions() {
        val shownNow = served.filter { it.id in known }
        _questions.value = shownNow
        if (_fails.value.keys.any { id -> shownNow.none { it.id == id } }) _fails.value = _fails.value.filterKeys { id -> shownNow.any { it.id == id } }
        if (shownNow.isNotEmpty() && !_seen.value) _seen.value = true
    }

    private fun dropQuestionPart() {
        if (_result.value.anchor() != null) _result.value = null
        _fails.value = emptyMap()
        _pinned.value = emptySet()
        _said.value = null
        _seen.value = false
        _focus.value = null
        answers.clear()
    }

    /** A question the person just answered goes at once (dot and row); the quiet read after the write says what became of it. */
    private fun hideQuestion(id: String) {
        served = served.filter { it.id != id }
        publishQuestions()
    }

    /** A question whose answer failed or was undone is back, in its place by time, and known. */
    private fun restoreQuestion(q: EnergyQuestion) {
        if (_day.value == null) return
        served = (served.filter { it.id != q.id } + q).sortedBy { it.start }
        known = known + q.id
        publishQuestions()
    }

    /** The first read and "Opnieuw proberen". */
    fun load() {
        owe()
        scope.launch { read() }
    }

    fun retry() {
        owe() // "Opnieuw" on the error page, and a consent given again
        _status.value = DayStatus.LOADING
        scope.launch { read() }
    }

    /**
     * The shell says whether the screen is on show: visible asks (every return to today does), starts the poll (a read at once, unless one is running),
     * hidden stops it and drops a question's line and its undo (a failure stays in its row).
     */
    fun setVisible(on: Boolean) {
        if (on == visible) return
        visible = on
        // the job is kept, cancelled: the next poll job waits for it to end (see [startPoll])
        pollJob?.cancel()
        ticking = false
        hidden = !on
        if (!on) {
            tapCovered = false
            // the line and its undo go; the pins and "seen" stay (Control Centre or an alert also hides): only a new day, consent or Garmin gone clear them
            if (_result.value.anchor() != null) _result.value = null
            _said.value = null
            _focus.value = null
            return
        }
        // "Gisteren" asks on opening and with "Opnieuw", not on a return
        if (!poll) {
            // "Gisteren" back on show with questions (the settings are a sheet over it): one plain read, no `questions=new`, so a question that was switched off
            // or answered elsewhere goes and nothing new can appear under a finger. No poll.
            if (_questions.value.isNotEmpty()) scope.launch { read() }
            return
        }
        // the tap on the reminder sent the asking read itself: still open, or landed (the flag is down); a failed one leaves the flag, so this return asks
        val covered = tapCovered && (flying > 0 || !askOwed)
        tapCovered = false
        if (!covered) owe()
        startPoll(readNow = !covered)
    }

    /** The app came to the front with this day on show: when the last answer is older than 30 s it asks again (section 20.14, `AppForeground`). */
    fun cameToFront() {
        if (!visible || !poll) return
        if (nowMs() - lastAnswerMs <= FRONT_MS) return
        owe()
        // the poll's own read that is open goes on, never cancelled for a new one: its landing or its backoff asks (the flag is set). Another read
        // that is open (a write's) is followed by one asking read when it lands.
        if (!ticking) startPoll(readNow = true)
    }

    private fun startPoll(readNow: Boolean) {
        // every earlier job that has not ended, not only the last: hide, return, hide, return while a cancelled read has not let go yet (the third job
        // would join the second, which ends at once)
        val earlier = pollJobs.filter { it.isActive }
        earlier.forEach { it.cancel() }
        pollJob?.cancel()
        val job = scope.launch {
            // a read of a job that was cancelled has not let go yet when this one starts (hide and return at once): wait for it, so the read below
            // is not skipped and the timer is not five minutes
            earlier.forEach { it.join() }
            var ok = true
            if (readNow && flying == 0) {
                ticking = true
                try { ok = read() } finally { ticking = false }
            }
            pollLoop(ok)
        }
        pollJob = job
        pollJobs = earlier + job
    }

    /** A read that did not come from the poll's tick failed while the flag is set: the one timer is set to the first backoff step (10 s, then 30 s, then it stops). */
    private fun handOver() {
        if (ticking || !visible || !poll) return
        pollJob?.cancel()
        val job = scope.launch { pollLoop(false) }
        pollJob = job
        pollJobs = pollJobs.filter { it.isActive } + job
    }

    private suspend fun pollLoop(firstOk: Boolean) {
        var fails = if (firstOk) 0 else 1
        var wait = if (firstOk) POLL_MS else BACKOFF_MS[0]
        while (true) {
            delay(wait)
            ticking = true
            val ok = try { read() } finally { ticking = false }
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

    /**
     * A write of the person's own: no read sent so far may apply after it; a failure sends one read and throws on. [quiet] (a write of a moment, of
     * `nothing` or of its undo): while a question is known, one read follows when the last write has ended, the same one a failure or R25 owes, because
     * the 200 does not say what became of the questions.
     */
    suspend fun <T> write(quiet: Boolean = false, run: suspend () -> T): T {
        lastWrite = ++seq
        writing++
        try {
            val out = run()
            lastWrite = ++seq
            writing--
            if (quiet && known.isNotEmpty() && !(postWrite > lastWrite)) owed = true
            settleOwed() // the last write ended: the read it made drop is done again, once
            return out
        } catch (e: Throwable) {
            writing--
            if (e !is CancellationException) {
                // A failure sends its one read (and it covers a read that is owed, unless another write is still under way: that one's end owes it).
                owed = writing > 0 && owed
                launchRead()
            } else {
                // a write called off (the sheet was closed) still pays the read that was dropped for it
                settleOwed()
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
        val call = putInLine(id, bodyOf(moment))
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

    /**
     * The writes of one moment go one after the other (#355, ADR 0034 section 20.14): every write that names an id (first save, retry, answer, edit, delete, undo,
     * putting a deleted one back) joins the line of that id at the tap, synchronously, and runs when every one before it has ended, also one that failed. Moments of
     * other ids never wait for each other. An ApiException is the answer, never a crash of the scope: the result carries it.
     */
    private fun <T> inLine(id: String, body: suspend () -> T): Deferred<Result<T>> {
        val earlier = flight[id]
        val call: Deferred<Result<T>> = scope.async {
            earlier?.join()
            try {
                Result.success(body())
            } catch (e: ApiException) {
                Result.failure(e)
            }
        }
        flight[id] = call
        scope.launch {
            call.join()
            if (flight[id] === call) flight.remove(id)
        }
        return call
    }

    /** A PUT of one moment in its line; the answer is kept in [serverHas] (ADR 0034 section 20.14). */
    private fun putInLine(id: String, body: EnergyMomentInput, question: String? = null): Deferred<Result<EnergyMomentSaved>> =
        inLine(id) { write(quiet = true) { api.putEnergyMoment(id, body, question) }.also { serverHas[id] = Held(it.moment(), it.date) } }

    /** A DELETE in the line; it does not clear [serverHas]: a failed undo or a later put-back still needs the last moment the server had. */
    private fun deleteInLine(id: String, undo: Boolean = false): Deferred<Result<Unit>> =
        inLine<Unit>(id) { write(quiet = true) { api.deleteEnergyMoment(id, undo) } }

    /** Putting a deleted moment back: it sends what the server has at its turn (an edit that went out before is kept), else the row at the tap (20.14). */
    private fun putBackInLine(atTap: EnergyMoment, question: String?): Deferred<Result<EnergyMomentSaved>> =
        inLine(atTap.id) {
            val moment = serverHas[atTap.id]?.moment ?: atTap
            write(quiet = true) { api.putEnergyMoment(atTap.id, bodyOf(moment), question) }.also { serverHas[atTap.id] = Held(it.moment(), it.date) }
        }

    /** After a delete or undo that failed: the moment as the server has it (with its date, another date does not land here); else the row at the tap. */
    private fun bringBack(id: String, atTap: EnergyMoment?) {
        val has = serverHas[id]
        if (has != null) putMoment(has.moment, null, has.date) else if (atTap != null) putMoment(atTap)
    }

    private fun startUndoTimer(stamp: Long) {
        scope.launch {
            delay(UNDO_MS)
            _result.value = when (val r = _result.value) {
                is LogResult.Logged -> if (r.stamp == stamp) r.copy(undo = false) else r
                is LogResult.Deleted -> if (r.stamp == stamp) r.copy(undo = false) else r
                is LogResult.Answered -> if (r.stamp == stamp) r.copy(undo = false) else r
                is LogResult.Dismissed -> if (r.stamp == stamp) r.copy(undo = false) else r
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
        val call = deleteInLine(r.id)
        scope.launch {
            if (call.await().isFailure) {
                if (!mine.current()) return@launch
                // what comes back is what the server has (an edit sent before the DELETE counts), else the row as it stood at the tap
                bringBack(r.id, kept)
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
        val p = deleteInLine(m.id)
        scope.launch {
            if (p.await().isFailure) {
                if (!mine.current()) return@launch
                bringBack(m.id, m)
                _result.value = LogResult.Error
            }
        }
    }

    /** The question an asked moment answers, when this page still knows it; else the moment's own id (an id no question has only says "asked", section 20.14). */
    private fun questionOf(m: EnergyMoment): String? = if (m.asked) (qIds.entries.firstOrNull { it.value == m.id }?.key ?: m.id) else null

    fun undoDelete(m: EnergyMoment) {
        // what the server has comes back, not the row at the tap: an edit that was already on its way when "Verwijderen" was tapped is not undone by the way (20.14)
        bringBack(m.id, m)
        _result.value = null
        val mine = rowWrite(m.id)
        val question = questionOf(m)
        // it goes after the DELETE (and every other write of this id) has ended, naming its question when it was an answer; the body is read when its turn comes
        val call = putBackInLine(m, question)
        scope.launch {
            val saved = call.await().getOrNull()
            if (saved != null) {
                if (mine.current()) putMoment(saved.moment(), null, saved.date)
            } else if (mine.current()) {
                removeMoment(m.id)
                _result.value = LogResult.Error
            }
        }
    }

    /** Saves a moment's time and duration from the sheet. Throws the API error on (the sheet shows its failure line). */
    suspend fun saveMoment(m: EnergyMoment, at: String, minutes: Int?) {
        val mine = rowWrite(m.id)
        // an answer whose first PUT is still open: its edit names the question too, so it is created as an answer if that PUT failed (only a question this page knows)
        val question = qIds.entries.firstOrNull { it.value == m.id }?.key
        // the answer this moment is, at the tap: a failed edit of a moment the server never had puts its question back, while that answer is the newest act on it
        val answered = answers[m.id]
        // the edit joins the line of its id now and goes when every write before it has ended, also one that failed (#355); an edit that a newer edit, delete or undo of
        // this moment overtook while it waited is not sent: the newest act counts. The line is the store's, so a closed sheet takes nothing back.
        // An edit ends the retry of a tap on the same tile: that tile pressed again is a new moment and never puts "now" over this edit.
        if (attempt?.id == m.id) attempt = null
        val call = inLine(m.id) {
            if (!mine.current()) null
            else write(quiet = true) { api.putEnergyMoment(m.id, EnergyMomentInput(m.category, m.ownCategory, at, minutes), question) }.also { serverHas[m.id] = Held(it.moment(), it.date) }
        }
        // the sheet's own job: it is cancelled when the sheet is closed or swiped away, and then the page's line says a failure (the sheet cannot)
        val sheet = currentCoroutineContext()[Job]
        // the answer lands in the store's own scope: a sheet closed or swiped away while the edit waits takes nothing back (Gisteren has no poll to mend it)
        val applied = scope.launch {
            val answer = call.await()
            val saved = answer.getOrNull()
            if (saved != null) {
                if (mine.current()) {
                    putMoment(saved.moment(), null, saved.date)
                    // "Opslaan" again after the answer and its edit had both failed: the question is answered after all, and its failure goes (also from the status line)
                    if (answered != null && answered.act.current()) {
                        clearFail(answered.question.id)
                        hideQuestion(answered.question.id)
                        if (_said.value?.kind == SaidKind.LOG_FAILED) _said.value = null
                    }
                }
            } else if (answer.isFailure && mine.current()) {
                // an edit that a newer act overtook is not sent and says nothing (a success without a moment); a failed one says it (20.14 "A save that fails when its sheet is closed")
                saveFailed(m.id, closed = sheet?.isCancelled == true, answered)
            }
        }
        val answer = call.await()
        applied.join()
        answer.getOrThrow()
    }

    /**
     * A save from the moment sheet that failed (ADR 0034 section 20.14, "A save that fails when its sheet is closed"): with the sheet open only the sheet says it; closed,
     * the line of the page does, `LogResult.Failed` for a moment the server never had and `LogResult.Error` for an edit. A moment the server never had goes from the list,
     * and so does the line that said it was logged.
     */
    private fun saveFailed(id: String, closed: Boolean, answered: Answer? = null) {
        if (id in serverHas) {
            // an edit that failed while the server has the moment: the row says what the server has (an earlier edit that arrived), not the time that was typed
            bringBack(id, null)
            if (closed) _result.value = LogResult.Error
            return
        }
        // an answer the server never had, and it is still the newest act on its question: the question is back with its failure in its own row, and that is all that is said
        if (answered != null && answered.act.current()) {
            answerFailed(answered.question, id, moveFocus = closed)
            return
        }
        removeMoment(id)
        if (closed) {
            _result.value = LogResult.Failed
        } else {
            _result.value = when (val r = _result.value) {
                is LogResult.Logged -> if (r.id == id) null else r
                is LogResult.Answered -> if (r.id == id) null else r
                else -> r
            }
        }
    }

    /** The line of the page, as it stands without the clock of its undo: two lines of one tap are the same line. */
    private fun LogResult?.untimed(): LogResult? = when (this) {
        is LogResult.Logged -> copy(undo = false)
        is LogResult.Deleted -> copy(undo = false)
        is LogResult.Answered -> copy(undo = false)
        is LogResult.Dismissed -> copy(undo = false)
        else -> this
    }

    /** ADR 0034 section 20.14 "The late line": no newer line came since [then] (none, or the same one), so a late "vastgelegd" may take its place. */
    private fun noNewerLine(then: LogResult?): Boolean {
        val now = _result.value
        return now == null || now.untimed() == then.untimed()
    }

    /** A new moment with a chosen time (yesterday, or "Opslaan en vastleggen"). */
    suspend fun saveNewMoment(target: LogTarget, at: String, minutes: Int?) {
        val id = newId()
        val mine = rowWrite(id)
        val sheet = currentCoroutineContext()[Job]
        // the line as it stood at "Opslaan": a late "vastgelegd" takes its place only when no newer line came since (the row comes always)
        val lineThen = _result.value
        val call = putInLine(id, EnergyMomentInput(target.category, target.ownCategory, at, minutes))
        // row, line and undo land in the store's own scope: a sheet that was closed while the PUT was open still leaves its moment on the page
        val applied = scope.launch {
            val saved = call.await().getOrNull()
            if (saved == null) {
                saveFailed(id, closed = sheet?.isCancelled == true)
                return@launch
            }
            if (mine.current()) putMoment(saved.moment(), target.own, saved.date)
            if (noNewerLine(lineThen)) {
                val t = nowMs()
                _result.value = LogResult.Logged(id, target, saved.at, true, t)
                startUndoTimer(t)
            }
        }
        val answer = call.await()
        applied.join()
        answer.getOrThrow()
    }

    // ---- a question (ADR 0034 section 20.14) ----

    private fun said(kind: SaidKind, answered: LogResult.Answered? = null) {
        _said.value = Said(kind, ++saidN, answered)
    }

    /** Opening a question's sheet: its failure line goes and the next line's words are new to the status region, also when they are the same words. */
    fun openQuestion(q: EnergyQuestion) {
        clearFail(q.id)
        _said.value = null
    }

    private fun clearFail(id: String) {
        if (id in _fails.value) _fails.value = _fails.value.filterKeys { it != id }
    }

    private fun failQuestion(id: String, kind: QuestionFail) {
        _fails.value = _fails.value + (id to kind)
        said(if (kind == QuestionFail.LOG) SaidKind.LOG_FAILED else SaidKind.SAVE_FAILED)
    }

    private fun pin(id: String) {
        if (id !in _pinned.value) _pinned.value = _pinned.value + id
    }

    private fun focusOn(target: FocusTarget, onlyIfFree: Boolean = false, goneMoment: String? = null) {
        // a failure that lands while the page is hidden moves no focus in a page nobody sees: its row keeps the failure
        if (onlyIfFree && hidden) return
        _focus.value = FocusRequest(target, ++focusN, onlyIfFree, goneMoment)
    }

    /** A question's line: set, and said once when it stands in the list. */
    private fun line(r: LogResult, kind: SaidKind) {
        _result.value = r
        said(kind, r as? LogResult.Answered)
    }

    /**
     * A tile, today and "Gisteren" alike (never the moment sheet first): the moment takes the question's time and length and names it. Every tap for
     * this question sends the same moment id until the undo is tapped, so a slow first PUT and a retry are one moment.
     */
    fun answerQuestion(q: EnergyQuestion, target: LogTarget) {
        val id = qIds.getOrPut(q.id) { newId() }
        val moment = EnergyMoment(id, target.category, target.ownCategory, q.start, EnergyQuestions.minutes(q), asked = true)
        clearFail(q.id)
        hideQuestion(q.id)
        putMoment(moment, target.own)
        pin(id)
        focusOn(FocusTarget.MomentRow(id))
        _scroll.value += 1
        val t = nowMs()
        line(LogResult.Answered(id, q, target, true, t), SaidKind.ANSWERED)
        startUndoTimer(t)
        val mine = rowWrite(id)
        val act = rowWrite(q.id) // the newest act on this question: a tile, "Niets bijzonders" or an undo
        answers[id] = Answer(q, act)
        val call = putInLine(id, bodyOf(moment), q.id)
        scope.launch {
            val saved = call.await().getOrNull()
            if (saved != null) {
                if (mine.current()) putMoment(saved.moment(), null, saved.date)
            } else if (mine.current() && act.current()) {
                answerFailed(q, id, moveFocus = true)
            }
        }
    }

    /** An answer the server does not have: the moment goes, dot and row are back with the failure in the row; another line (a second question's) stays. */
    private fun answerFailed(q: EnergyQuestion, id: String, moveFocus: Boolean) {
        if (moveFocus) focusOn(FocusTarget.QuestionRow(q.id), onlyIfFree = true, goneMoment = id)
        removeMoment(id)
        restoreQuestion(q)
        failQuestion(q.id, QuestionFail.LOG)
        val r = _result.value
        if (r is LogResult.Answered && r.id == id) _result.value = null
    }

    /** "Niets bijzonders, of weet ik niet": dot and row go; their place says so, with an undo. */
    fun answerNothing(q: EnergyQuestion) {
        clearFail(q.id)
        hideQuestion(q.id)
        focusOn(FocusTarget.Heading)
        _scroll.value += 1
        val t = nowMs()
        line(LogResult.Dismissed(q, true, t), SaidKind.GONE)
        startUndoTimer(t)
        val act = rowWrite(q.id)
        // the server puts only an OPEN question aside: an undo of this question still on its way is waited for; the screen above did not wait
        val after = undoing[q.id]
        val p: Deferred<Result<Unit>> = scope.async {
            try {
                after?.await()
                write(quiet = true) { api.putEnergyQuestionNothing(q.id) }
                Result.success(Unit)
            } catch (e: ApiException) {
                Result.failure(e)
            }
        }
        nothing[q.id] = p
        scope.launch {
            if (p.await().isFailure) {
                if (!act.current()) return@launch
                focusOn(FocusTarget.QuestionRow(q.id), onlyIfFree = true)
                restoreQuestion(q)
                failQuestion(q.id, QuestionFail.SAVE)
                val r = _result.value
                if (r is LogResult.Dismissed && r.question.id == q.id) _result.value = null
            }
        }
    }

    /** The DELETE of an undo is tracked per question, so that a "Niets bijzonders" after it waits for it. */
    private fun trackUndo(qid: String, run: Deferred<*>) {
        // chained like [inLine]: "Niets bijzonders" waits for every undo of the question that is still open, not only the newest
        val earlier = undoing[qid]
        val chained: Deferred<Unit> = scope.async {
            earlier?.join()
            run.join()
        }
        undoing[qid] = chained
        scope.launch {
            chained.await()
            if (undoing[qid] === chained) undoing.remove(qid)
        }
    }

    /** The tap on "Ongedaan maken" after a tile retires the question's id; the DELETE waits for every PUT of it and says it is an undo. */
    fun undoAnswer(r: LogResult.Answered) {
        val q = r.question
        qIds.remove(q.id)
        answers.remove(r.id)
        val kept = _day.value?.moments?.firstOrNull { it.id == r.id }
        removeMoment(r.id)
        restoreQuestion(q)
        val mine = rowWrite(r.id)
        val act = rowWrite(q.id)
        focusOn(FocusTarget.QuestionRow(q.id))
        line(LogResult.UndoneQuestion(q), SaidKind.UNDONE)
        val run = deleteInLine(r.id, undo = true)
        trackUndo(q.id, run)
        scope.launch {
            if (run.await().isFailure) {
                if (!mine.current() || !act.current()) return@launch
                // the moment is back and the question goes again; its id is back too, unless a newer answer has one
                if (!qIds.containsKey(q.id)) qIds[q.id] = r.id
                bringBack(r.id, kept)
                hideQuestion(q.id)
                pin(r.id)
                line(LogResult.ErrorQuestion(QuestionAnchor.OfMoment(r.id)), SaidKind.SAVE_FAILED)
            }
        }
    }

    /** The tap on "Ongedaan maken" after "Niets bijzonders": the question is back; the DELETE waits for the PUT. */
    fun undoDismiss(r: LogResult.Dismissed) {
        val q = r.question
        restoreQuestion(q)
        val act = rowWrite(q.id)
        focusOn(FocusTarget.QuestionRow(q.id))
        line(LogResult.UndoneQuestion(q), SaidKind.UNDONE)
        val run: Deferred<Result<Unit>> = scope.async {
            try {
                nothing[q.id]?.await()
                write(quiet = true) { api.deleteEnergyQuestionNothing(q.id) }
                Result.success(Unit)
            } catch (e: ApiException) {
                Result.failure(e)
            }
        }
        trackUndo(q.id, run)
        scope.launch {
            if (run.await().isFailure) {
                if (!act.current()) return@launch
                hideQuestion(q.id)
                line(LogResult.ErrorQuestion(QuestionAnchor.OfQuestion(q.id, q.start)), SaidKind.SAVE_FAILED)
            }
        }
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

    // ---- the reminder question (ADR 0035 section 11.12) ----

    /** "Ja, graag" / "Nee": the PUT, plain, outside the day's own writes ([write] and `writing` are not touched: no read is dropped and none is sent). Busy ignores a second tap. */
    fun answerReminder(yes: Boolean) {
        if (!poll) return
        val r = _remind.value
        if (r != Remind.Open && r !is Remind.Failed) return
        val at = _day.value?.askReminderAt ?: return
        sendReminder(yes, at, refocus = false)
    }

    /** "Opnieuw": the same answer again; focus goes to its verb. */
    fun retryReminder() {
        val r = _remind.value as? Remind.Failed ?: return
        val at = _day.value?.askReminderAt ?: return
        sendReminder(r.yes, at, refocus = true)
    }

    private fun sendReminder(yes: Boolean, at: String, refocus: Boolean) {
        val gen = remindGen
        _remind.value = Remind.Busy(yes, at)
        if (refocus) remindFocusOn(if (yes) RemindFocus.YES else RemindFocus.NO, RemindMove.OWN)
        val sentFor = _day.value?.date
        scope.launch {
            try {
                val answer = api.putDayCheck(yes)
                // the notification store takes every 200, whatever became of the visit
                onDayCheckAnswered(answer)
                // an answered question is off the held day at once, so the next visit does not ask it again before its read lands (not a day that came after)
                _day.value?.let { held -> if (held.date == sentFor && held.askReminderAt != null) _day.value = held.copy(askReminderAt = null) }
                if (gen == remindGen && _remind.value is Remind.Busy) reminderLanded(yes, answer, at)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (gen == remindGen && _remind.value is Remind.Busy) reminderFailed(yes)
            }
        }
    }

    private fun reminderLanded(yes: Boolean, answer: NotificationSettings, at: String) {
        // an answer opens a page or moves focus only while this page is on show; otherwise the value takes its final form and nothing moves
        when (BatteryRemind.landing(yes, answer.reachesDevice)) {
            RemindLanding.LINE -> {
                _remind.value = Remind.On(answer.dayCheckAt ?: at)
                if (visible && _check.value == null) remindFocusOn(RemindFocus.LINE, RemindMove.AFTER_ANSWER)
            }
            RemindLanding.MELDINGEN -> {
                _remind.value = Remind.Done
                if (visible) _meldingen.value += 1
            }
            RemindLanding.GONE -> {
                _remind.value = Remind.Done
                if (visible && _check.value == null) remindFocusOn(RemindFocus.WHAT, RemindMove.AFTER_ANSWER)
            }
        }
    }

    private fun reminderFailed(yes: Boolean) {
        // no read follows. The day no longer carries the field (answered elsewhere while the answer was on its way): no block, no failure line, focus to "Wat is dit?"
        if (_day.value?.askReminderAt == null) {
            _remind.value = Remind.Open
            if (visible && _check.value == null) remindFocusOn(RemindFocus.WHAT, RemindMove.AFTER_ANSWER)
        } else {
            _remind.value = Remind.Failed(yes)
        }
    }

    private fun remindFocusOn(target: RemindFocus, move: RemindMove) {
        _remindFocus.value = RemindFocusRequest(target, ++remindFocusN, move)
    }

    /**
     * The settings at Meldingen as they are now (an edit, a save, a read, a pause, the 200 of the question): the line of `on` follows them while the visit lasts
     * (ADR 0035 section 11.12, point 16). `types.dayCheck` false or `reachesDevice` false: `done`. Another `dayCheckAt`: its time. `open`, `busy` and `failed` are untouched.
     */
    fun settingsSaid(s: NotificationSettings) {
        val r = _remind.value as? Remind.On ?: return
        _remind.value = when {
            s.types.dayCheck == false || s.reachesDevice == false -> Remind.Done
            s.dayCheckAt != null && s.dayCheckAt != r.at -> Remind.On(s.dayCheckAt)
            else -> r
        }
    }

    /** The shell chose the Energie tab: the visit starts again (a sheet, the lock and Gisteren never end it). The tab choice a tap on a reminder makes is that tap's own. */
    fun energyChosen() {
        if (!poll) return
        if (tapOwnChoice) {
            tapOwnChoice = false
            return
        }
        endVisit()
    }

    private fun endVisit() {
        endRemind()
        tapAfter = null
        // a visit that ended starts with a closed row and no act; a said verb still on its way no longer belongs to the page (section 12.12)
        smallEpoch++
        _small.value = Small()
        _smallFocus.value = null
    }

    /**
     * A tap on a reminder (`/energie?check=1`, section 11.13): it starts the visit and leaves one flag. [choiceFollows] = the shell is about to choose the Energie tab
     * (it was another one); else Energie is on show already and one asking read is sent at once. The first applied read that was sent after this takes the flag.
     */
    fun checkTapped(choiceFollows: Boolean) {
        if (!poll) return
        endVisit()
        tapAfter = seq
        tapOwnChoice = choiceFollows
        owe()
        // a read in flight now was sent before the tap: it never takes the flag, and its landing sends the asking read (the flag is set)
        // The read does not wait for the screen (section 11.13: when the choice of the tab does not send it): the tab's own return may not come, or come late.
        tapCovered = true
        if (flying == 0) launchRead()
    }

    /** The tap's own asking read is sent or on its way: the return of the screen right after it sends none of its own (unless that read failed and the flag still stands). */
    private var tapCovered = false

    private fun takeTap(d: EnergyDay, sentAs: Int) {
        val after = tapAfter ?: return
        if (!poll || sentAs <= after) return
        tapAfter = null
        if (BatteryRemind.opensCheck(d, _check.value != null, _dateError.value)) openFlow(0)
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

    /** One tap: [i] is the answer's index (0-4; on the last screen 0 = Ja, 1 = Nee). The stored answer moves on without a request (B5). */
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

    /** "Sla over" (nothing stored) and "Volgende" (a stored answer): the next screen, no cue; on the last screen the flow closes. */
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
        batteryWrite { api.putEnergyBatteries(date, patch) }
    }

    /**
     * The one path of every write whose 200 is the date's `batteries`: the answers of the check and the exercise (section 12.12), counted in one sequence, so only the
     * newest 200 applies. Returns the body that was applied, or null when it was dropped as older; a failure throws, after the one read every failed write sends.
     */
    private suspend fun batteryWrite(onBody: (Batteries) -> Unit = {}, run: suspend () -> Batteries): Batteries? {
        val mine = ++batterySeq
        val saved = write {
            // an older write's answer: the newer one failed or came first, so what the server holds is unknown (B10): the day is owed one read,
            // which `write` sends when the last write has settled, together with any read dropped meanwhile (R25)
            run().also { if (mine != batterySeq) owed = true }
        }
        // what the server said, also when the answer is dropped as older (the switch it says is the server's, whichever answer lands last)
        onBody(saved)
        if (mine != batterySeq) return null
        _day.value = _day.value?.copy(batteries = saved)
        reconcileSmall()
        return saved
    }

    // ---- something small at a very low score (ADR 0035 section 12.12, the table) ----

    /** A tap on the row: it opens at once and sends `OPENED` with the number (unless the state is `OPENED`); open, it closes and sends nothing. Busy ignores it; a failure goes. */
    fun smallRow() {
        val ex = servedExercise() ?: return
        if (ex.state != ExerciseState.OFFERED && ex.state != ExerciseState.OPENED) return
        val s = _small.value
        if (s.act is SmallActState.Busy) return
        if (s.open) {
            _small.value = s.copy(open = false, act = SmallActState.None)
            return
        }
        _small.value = s.copy(open = true, opened = true, act = SmallActState.None)
        if (ex.state != ExerciseState.OPENED) sendSilent(ex, s.number ?: ex.number)
    }

    /** "Liever iets anders": the next number at once, the row stays open; `OPENED` with it is sent and waits for nothing. */
    fun smallOther() {
        val ex = servedExercise() ?: return
        val s = _small.value
        if (!s.open || s.act is SmallActState.Busy || (ex.state != ExerciseState.OFFERED && ex.state != ExerciseState.OPENED)) return
        val next = BatterySmall.next(s.number ?: ex.number)
        _small.value = s.copy(number = next, act = SmallActState.None)
        sendSilent(ex, next)
    }

    /** A write whose answer says nothing visible (`OPENED`, also the next number): a failure is not said and not sent again, the person entered nothing (the one read after it is `write`'s). */
    private fun sendSilent(ex: BatteryExercise, number: Int) {
        val date = _day.value?.date ?: return
        scope.launch {
            try {
                batteryWrite { api.putEnergyExercise(date, ExerciseState.OPENED, ex.part, number) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                // not said
            }
        }
    }

    /**
     * "Niet nu", "Nooit meer tonen", "Ongedaan maken" and, with [again], "Opnieuw": said ones. The line shows only when the day says so; a failure says "Niet opgeslagen." under the
     * verbs. Busy ignores a second tap; any other tap in `failed` clears the failure (the verb sent here replaces it).
     */
    fun smallVerb(a: SmallAct, again: Boolean = false) {
        val ex = servedExercise() ?: return
        val s = _small.value
        if (s.act is SmallActState.Busy || !BatterySmall.actDrawn(a, ex.state, s)) return
        val date = _day.value?.date ?: return
        val id = ++smallActN
        val epoch = smallEpoch
        val number = s.number ?: ex.number
        _small.value = s.copy(act = SmallActState.Busy(a, id))
        if (again) smallFocusOn(SmallFocusTarget.Verb(a))
        val sw = if (a == SmallAct.NOT_NOW) 0 else ++switchActN
        scope.launch {
            try {
                // the settings store takes the switch over from what the server said, also from a 200 that the day drops (an answer of the check sent after it);
                // only a newer "Nooit meer tonen" or "Ongedaan maken" holds it back
                val saved = batteryWrite(onBody = { body -> if (sw == switchActN) switchSaid(a, body.exercise) }) { api.putEnergyExercise(date, BatterySmall.stateOf(a), ex.part, number) }
                if (epoch != smallEpoch) return@launch
                endAct(id) { SmallActState.None }
                // dropped as older: the busy ends, no failure; the one read after the last write brings the line. Else the served state is drawn and focus goes to it.
                val served = saved?.exercise ?: return@launch
                if (visible && _check.value == null) smallFocusOn(BatterySmall.focusAfter(served))
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                smallFailOnShow = visible && _check.value == null
                if (epoch == smallEpoch) endAct(id) { SmallActState.Failed(a, id) }
            }
        }
    }

    /** The 200 of "Nooit meer tonen" says the switch is off; the 200 of "Ongedaan maken" that serves an exercise says it is on (only a switch that is on serves one). */
    private fun switchSaid(a: SmallAct, now: BatteryExercise?) {
        when {
            a == SmallAct.NEVER -> onExercisesSwitch(false)
            a == SmallAct.UNDO && now != null && now.state != ExerciseState.NEVER -> onExercisesSwitch(true)
        }
    }

    private fun endAct(id: Int, next: () -> SmallActState) {
        val s = _small.value
        val act = s.act
        val mine = (act as? SmallActState.Busy)?.id == id
        if (mine) _small.value = s.copy(act = next())
    }

    private fun bodyOf(m: EnergyMoment) = EnergyMomentInput(m.category, m.ownCategory, m.at, m.minutes)

    companion object {
        const val POLL_MS = 5 * 60_000L
        val BACKOFF_MS = listOf(10_000L, 30_000L)
        const val UNDO_MS = 10_000L
        const val RETRY_MS = 60_000L
        const val LIST_CAP = 8

        /** The app comes to the front: a day whose last answer is older than this asks again. */
        const val FRONT_MS = 30_000L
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
