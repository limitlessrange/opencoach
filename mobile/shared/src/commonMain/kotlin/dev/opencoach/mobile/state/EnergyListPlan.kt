package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyState
import dev.opencoach.mobile.api.EnergyQuestion
import dev.opencoach.mobile.i18n.EnergyDict
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.text.EnergyQuestions
import dev.opencoach.mobile.text.ListItem

/**
 * What the list "Vandaag gedaan" draws (ADR 0034 section 20.14 "The list" and "Said and seen"): the decisions of the screen as pure functions, so
 * a test can hold each one. A port of the list part of `EnergyDayView.tsx`. Health data: nothing here logs a value, a kind or a time.
 */
data class ListPlan(
    /** Moments, question rows and the ghost of a question that is gone, by time. A moment of [items] that is not in [shown] is not drawn. */
    val items: List<ListItem>,
    /** The ids of the moments drawn: the first [EnergyDayStore.LIST_CAP], all after "Nog {n}", and a moment that a line stands under. */
    val shown: Set<String>,
    /** What "Nog {n}" says: the moments not drawn. */
    val hidden: Int,
    /** The question's line stands in the list (under its moment's row, or in the place of its question's row); else it falls back under "Wat deed je?". */
    val placed: Boolean,
) {
    /** "Nog niets vastgelegd." only when the list holds nothing at all: no moment, no question, no line. */
    val empty: Boolean get() = items.isEmpty()
}

object EnergyListPlan {
    fun plan(moments: List<EnergyMoment>, questions: List<EnergyQuestion>, anchor: QuestionAnchor?, pinned: Set<String>, showAll: Boolean, cap: Int = EnergyDayStore.LIST_CAP): ListPlan {
        val shown = EnergyQuestions.shownMomentIds(moments, showAll, pinned, cap)
        val placed = when (anchor) {
            null -> false
            is QuestionAnchor.OfMoment -> anchor.id in shown
            is QuestionAnchor.OfQuestion -> true
        }
        // a line that stands where its question's row was: the place is kept while no question of that id is served any more
        val ghost = (anchor as? QuestionAnchor.OfQuestion)?.takeIf { placed && questions.none { q -> q.id == it.id } }?.start
        return ListPlan(EnergyQuestions.listItems(moments, questions, ghost), shown, moments.size - shown.size, placed)
    }

    /** The visible words of a question's line (the store's results of section 20.14); null for an ordinary result. */
    fun lineText(words: EnergyDict, r: LogResult, categoryName: (LogTarget) -> String): String? = when (r) {
        is LogResult.Answered -> words.fill("energy.log.done", "category" to categoryName(r.target), "time" to EnergyChart.hhmm(r.question.start))
        is LogResult.Dismissed -> words["energy.question.gone"]
        is LogResult.UndoneQuestion -> words["energy.log.undone"]
        is LogResult.ErrorQuestion -> words["energy.saveFailed"]
        else -> null
    }

    /** What the status region says once (the visible line is hidden from it): `energy.log.done` with the name, or the words of the other lines and failures. */
    fun saidText(words: EnergyDict, said: Said, categoryName: (LogTarget) -> String): String = when (said.kind) {
        SaidKind.ANSWERED -> said.answered?.let { lineText(words, it, categoryName) }.orEmpty()
        SaidKind.GONE -> words["energy.question.gone"]
        SaidKind.UNDONE -> words["energy.log.undone"]
        SaidKind.SAVE_FAILED -> words["energy.saveFailed"]
        SaidKind.LOG_FAILED -> words["energy.log.failed"]
    }

    /** The place of a [FocusTarget] in the list: the key of a row that is drawn, else the heading's (section 20.14 "Focus": a target not on the page). */
    fun focusKey(target: FocusTarget, shown: Set<String>, questions: List<EnergyQuestion>): String = when (target) {
        is FocusTarget.MomentRow -> if (target.id in shown) momentKey(target.id) else HEADING_KEY
        is FocusTarget.QuestionRow -> if (questions.any { it.id == target.id }) questionKey(target.id) else HEADING_KEY
        FocusTarget.Heading -> HEADING_KEY
    }

    /** What holds focus as far as a failure's move needs to know ([FocusRule.failMoves]); [key] is a held key of [focusKey], [goneMoment] the row that goes. */
    fun holder(pageHasFocus: Boolean, key: String?, goneMoment: String?): FocusHolder = when {
        !pageHasFocus -> FocusHolder.NOTHING
        key == HEADING_KEY -> FocusHolder.HEADING
        key == LINE_KEY || (goneMoment != null && key == momentKey(goneMoment)) -> FocusHolder.GONE_ROW_OR_LINE
        else -> FocusHolder.OTHER
    }

    /**
     * How far the page scrolls so that [top]..[bottom] (a row and its line, in the viewport's own coordinates) stands inside [viewTop]..[viewBottom]
     * (the viewport without the tab bar): just far enough, never so far that the top leaves; 0 when it is there already. Positive = down.
     */
    fun scrollBy(top: Float, bottom: Float, viewTop: Float, viewBottom: Float): Float = when {
        top < viewTop -> top - viewTop
        bottom > viewBottom -> minOf(bottom - viewBottom, top - viewTop)
        else -> 0f
    }

    /**
     * The scroll after an answer (#355): the row the line stands under ([rowTop], null when the line has no row above it: it stands in the place of a
     * question that went, or under "Wat deed je?") and the line ([lineTop]..[lineBottom]) both stand inside [viewTop]..[viewBottom]. When both do not fit
     * (a short screen with large text) the line, with its undo, wins: only it is brought in. Positive = down.
     */
    fun scrollForLine(rowTop: Float?, lineTop: Float, lineBottom: Float, viewTop: Float, viewBottom: Float): Float {
        val top = if (rowTop != null && lineBottom - rowTop <= viewBottom - viewTop) minOf(rowTop, lineTop) else lineTop
        return scrollBy(top, lineBottom, viewTop, viewBottom)
    }

    /**
     * Whether a question's sheet, and the own-activity sheet that came from it, may stay open when the day is read again (section 20.14, the last row of
     * the table): not for another date, and not when the consent or Garmin is gone. A read that only drops the question leaves it open (the sheet owns a copy).
     * [openedFor] is the date the sheet was opened on.
     */
    fun questionSheetStays(openedFor: String, day: EnergyDay): Boolean =
        day.date == openedFor && day.state != EnergyState.CONSENT_MISSING && day.state != EnergyState.NO_GARMIN

    const val HEADING_KEY = "head"
    const val LINE_KEY = "line"
    fun momentKey(id: String) = "m:$id"
    fun questionKey(id: String) = "q:$id"
}
