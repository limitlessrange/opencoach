package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.LogStatus
import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.api.TargetHistoryDay
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food

/** What the one button of a day sends (ADR 0022 F38: `PUT /api/food/days/{date}` takes exactly one of the two). */
enum class LogSend { COMPLETE, INCOMPLETE }

/** The phases of "Ik heb alles ingevuld" (design 8 rules above the table); no phase at all is IDLE. */
enum class LogPhase { SAVING, READING, SAVE_FAILED, READ_FAILED }

/** The section's one `saving` (design 8 rule 1): the day, what was sent and the phase. It belongs to one visit and one account. */
data class LogSaving(val date: String, val sends: LogSend, val phase: LogPhase) {
    /** The PUT or the read behind it runs: every button of the section is busy (design 8 table, "the button of another open day"). */
    val busy: Boolean get() = phase == LogPhase.SAVING || phase == LogPhase.READING
}

/** The reason line of a day (design 8 "Which days"). */
enum class LogLine { LOW, MARKED, CONFIRMED }

/** What an open day shows of the save: the lines (a polite live region), the one button's words and whether it is busy. */
data class DayLog(
    val line: LogLine,
    /** In order: the reason, then `burned.log.saveFailed`; after a stored answer whose read failed only `burned.log.readFailed`. */
    val lines: List<String>,
    val button: String,
    /** What a tap on the button sends (a failed save sends what it tried; a failed read sends nothing: the store decides from its phase). */
    val sends: LogSend,
    /** null = IDLE. */
    val phase: LogPhase?,
    val busy: Boolean,
)

/** Where focus goes when the button it was on is gone after a re-read (design 8 table, last row). */
enum class LogFocus { BUTTON, ROW, HEADING }

/**
 * "Is this day complete?" (design D98 section 8; ADR 0022 F38): which line and which button a day has, and which phase follows which event.
 * Pure: the server's `logStatus` decides; the app adds and subtracts nothing. The web twin is `lib/burned.ts`.
 */
object BurnedLog {
    /** The line of a day: never on today (the last day of the answer); `ENOUGH`, null, absent and an unknown code have none. */
    fun lineOf(d: TargetHistoryDay, isToday: Boolean): LogLine? = lineOf(d.logStatus, d.intakeKcal, isToday)

    private fun lineOf(status: LogStatus?, intakeKcal: Double?, isToday: Boolean): LogLine? {
        if (isToday) return null
        return when (status) {
            LogStatus.LOW -> if (intakeKcal != null) LogLine.LOW else null
            LogStatus.MARKED -> LogLine.MARKED
            LogStatus.CONFIRMED -> LogLine.CONFIRMED
            LogStatus.ENOUGH, LogStatus.UNKNOWN, null -> null
        }
    }

    /**
     * ADR 0022 F40: the line on a day's own page in Eten: only a day before [today], only `LOW` and `CONFIRMED` (with `MARKED` the tick
     * under it says it).
     */
    fun pageLineOf(day: FoodDay, today: String): LogLine? =
        lineOf(day.logStatus, day.totals.kcal, day.date >= today)?.takeIf { it != LogLine.MARKED }

    /** Opening rule (amends design 2): a day opens with a burned value, or with a line of the table. */
    fun canOpen(d: TargetHistoryDay, isToday: Boolean): Boolean = d.burnedKcal != null || lineOf(d, isToday) != null

    /** `CONFIRMED` offers the way back, the other two the confirmation. */
    fun sendOf(line: LogLine): LogSend = if (line == LogLine.CONFIRMED) LogSend.INCOMPLETE else LogSend.COMPLETE

    /** The log of an open day, or null (no line: no text and no button). [saving] is the section's, whichever day it is on. */
    fun view(lang: Lang, d: TargetHistoryDay, isToday: Boolean, saving: LogSaving?): DayLog? {
        val line = lineOf(d, isToday) ?: return null
        return viewOf(lang, d.date, line, d.intakeKcal, saving)
    }

    /** The same block on the day's page in Eten ([pageLineOf]). */
    fun pageView(lang: Lang, day: FoodDay, today: String, saving: LogSaving?): DayLog? {
        val line = pageLineOf(day, today) ?: return null
        return viewOf(lang, day.date, line, day.totals.kcal, saving)
    }

    private fun viewOf(lang: Lang, date: String, line: LogLine, intakeKcal: Double?, saving: LogSaving?): DayLog {
        val mine = saving?.takeIf { it.date == date }
        val reason = when (line) {
            LogLine.LOW -> FoodText.w(lang, "burned.log.low", "kcal" to FoodText.n(intakeKcal ?: 0.0, lang))
            LogLine.MARKED -> lang.food["burned.log.marked"]
            LogLine.CONFIRMED -> lang.food["burned.log.confirmed"]
        }
        val lines = when (mine?.phase) {
            LogPhase.SAVE_FAILED -> listOf(reason, lang.food["burned.log.saveFailed"])
            LogPhase.READ_FAILED -> listOf(lang.food["burned.log.readFailed"])
            else -> listOf(reason)
        }
        val failed = mine?.phase == LogPhase.SAVE_FAILED || mine?.phase == LogPhase.READ_FAILED
        val button = when {
            failed -> lang.food["food.saveRetry"]
            line == LogLine.CONFIRMED -> lang.food["burned.log.missing"]
            else -> lang.food["burned.log.confirm"]
        }
        return DayLog(line, lines.map(FoodText::nb), button, mine?.sends ?: sendOf(line), mine?.phase, saving?.busy == true)
    }

    /** What the answer says a day is after [sends]; "IDLE when the answer already says what was sent" (SAVE_FAILED x history lands). */
    fun saysSent(h: TargetHistory, date: String, sends: LogSend): Boolean =
        h.days.firstOrNull { it.date == date }?.logStatus == sentStatus(sends)

    /**
     * The saving after a history read landed (design 8 table, "history lands"): READING and READ_FAILED end; SAVING is not changed by it (the
     * answer was sent before the 204); SAVE_FAILED ends only when the answer already says what was sent.
     */
    fun afterLanding(s: LogSaving?, h: TargetHistory): LogSaving? = landed(s) { saysSent(h, it.date, it.sends) || !hasLine(h, it.date) }

    /** [afterLanding] for a day page's read: a read of another day ends the saving, like a day without a line. */
    fun afterPageLanding(s: LogSaving?, day: FoodDay, today: String): LogSaving? = landed(s) {
        it.date != day.date || day.logStatus == sentStatus(it.sends) || pageLineOf(day, today) == null
    }

    private fun landed(s: LogSaving?, over: (LogSaving) -> Boolean): LogSaving? = when (s?.phase) {
        null -> null
        LogPhase.READING, LogPhase.READ_FAILED -> null
        LogPhase.SAVING -> s
        LogPhase.SAVE_FAILED -> if (over(s)) null else s
    }

    private fun sentStatus(sends: LogSend): LogStatus = if (sends == LogSend.COMPLETE) LogStatus.CONFIRMED else LogStatus.MARKED

    /** The day of the answer has a line (not today, not gone, not ENOUGH): a failure of a day without one ends for good, it may not come back. */
    private fun hasLine(h: TargetHistory, date: String): Boolean {
        val d = h.days.firstOrNull { it.date == date } ?: return false
        return lineOf(d, d.date == Burned.lastDate(h)) != null
    }

    /** The day [date] is closed: a failure of it ends (SAVING and READING go on). */
    fun afterClosing(s: LogSaving?, date: String): LogSaving? = if (s != null && s.date == date && !s.busy) null else s

    /** ‹ or ›: a failure ends, whatever day it was on (SAVING and READING go on). */
    fun afterWeekChange(s: LogSaving?): LogSaving? = if (s != null && !s.busy) null else s

    /** A tap on a button of [date] that sends [sends]: null = nothing happens (a save or a read runs); else the phase and whether a PUT goes out. */
    fun tap(s: LogSaving?, date: String, sends: LogSend): Tap? = when {
        s != null && s.busy -> null
        s != null && s.date == date && s.phase == LogPhase.READ_FAILED -> Tap(LogSaving(date, s.sends, LogPhase.READING), put = false)
        s != null && s.date == date && s.phase == LogPhase.SAVE_FAILED -> Tap(LogSaving(date, s.sends, LogPhase.SAVING), put = true)
        else -> Tap(LogSaving(date, sends, LogPhase.SAVING), put = true)
    }

    data class Tap(val next: LogSaving, val put: Boolean)

    /** The 204 came: READING, unless the saving was replaced or dropped meanwhile (then it stays as it is). */
    fun stored(s: LogSaving?, mine: LogSaving): LogSaving? = if (s == mine) mine.copy(phase = LogPhase.READING) else s

    /** The PUT failed. */
    fun saveFailed(s: LogSaving?, mine: LogSaving): LogSaving? = if (s == mine) mine.copy(phase = LogPhase.SAVE_FAILED) else s

    /** The read after the 204 failed: READ_FAILED only from READING and only for this saving. */
    fun readFailed(s: LogSaving?, mine: LogSaving): LogSaving? = if (s?.phase == LogPhase.READING && s.date == mine.date && s.sends == mine.sends) s.copy(phase = LogPhase.READ_FAILED) else s

    /** After a re-read the button the focus was on may be gone: its day's row if that still opens, else the section heading. */
    fun focusAfter(view: BurnedDay?): LogFocus = when {
        view?.log != null -> LogFocus.BUTTON
        view?.canOpen == true -> LogFocus.ROW
        else -> LogFocus.HEADING
    }
}
