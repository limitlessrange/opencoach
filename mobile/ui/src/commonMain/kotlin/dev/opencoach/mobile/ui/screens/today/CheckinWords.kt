package dev.opencoach.mobile.ui.screens.today

import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.state.CheckinAnswer
import dev.opencoach.mobile.text.CheckinLine
import dev.opencoach.mobile.ui.i18n.redesign

/**
 * The check-in card's line as words: [text] (the words only), whether "Opnieuw" follows it ([retry]) and whether a drawn tick stands before
 * it ([tick]: stored; the card draws it, 12 x 12 in `ink`, so the typed "✓ " is gone and a screen reader reads the words alone).
 */
internal data class CheckinLineText(val text: String, val retry: Boolean = false, val tick: Boolean = false)

/** The spot answers in the order of the card's track (Beter, Zelfde, Slechter, Weg). */
internal val SPOT_ORDER = listOf(BodyAnswer.BETTER, BodyAnswer.SAME, BodyAnswer.WORSE, BodyAnswer.GONE)

/** The word of an answer the way the track shows it ("Moe", "Slechter"). */
internal fun checkinAnswerWord(answer: CheckinAnswer, lang: Lang): String = when (answer) {
    is CheckinAnswer.Energy -> lang.dict.v2.energyWords.getOrNull(answer.level - 1).orEmpty()
    is CheckinAnswer.Spot -> lang.v3.answerWords.getOrNull(SPOT_ORDER.indexOf(answer.answer)).orEmpty()
}

/** Which words say [line] (ADR 0024 section 4.3 and design v5 section 13.5); [taken] is "Meegenomen · je advies blijft Rustige dag". */
internal fun checkinLineText(line: CheckinLine, lang: Lang, taken: String): CheckinLineText {
    val r = lang.redesign
    return when (line) {
        CheckinLine.Empty -> CheckinLineText("")
        CheckinLine.Counts -> CheckinLineText(r["checkin.counts"])
        CheckinLine.Provisional -> CheckinLineText(r["checkin.provisional"])
        is CheckinLine.Saved -> CheckinLineText(r[if (line.provisional) "checkin.savedProvisional" else "checkin.saved"], tick = true)
        CheckinLine.SavedShort -> CheckinLineText(r["checkin.savedShort"], tick = true)
        is CheckinLine.Taken -> CheckinLineText(taken, tick = true)
        is CheckinLine.Failed -> CheckinLineText(r.w(if (line.offline) "checkin.failedOffline" else "checkin.failed", "answer" to checkinAnswerWord(line.answer, lang)), retry = true)
        CheckinLine.Refused -> CheckinLineText(r["checkin.refused"])
        is CheckinLine.AllOnce -> CheckinLineText(bindNumber(r.w("checkin.allOnce", "n" to line.n.toString()), line.n))
        is CheckinLine.AllSaved -> CheckinLineText(bindNumber(r.w("checkin.allSaved", "n" to line.n.toString()), line.n), tick = true)
        is CheckinLine.AllFailed -> CheckinLineText(if (line.n == 1) r["checkin.allFailedOne"] else bindNumber(r.w("checkin.allFailed", "n" to line.n.toString()), line.n))
    }
}

/**
 * The number of the all-spots row's line stays with ONE neighbour, never both (a no-break space on each side made "opgeslag/en" break inside
 * the word at the largest text): the word before it ("alle 3"), or the word after it when the number starts the line ("3 spots were ...").
 */
internal fun bindNumber(text: String, n: Int): String =
    if (text.startsWith("$n ")) n.toString() + Char(0xA0) + text.removePrefix("$n ")
    else text.replaceFirst(" $n", Char(0xA0).toString() + n)

/** "Nog 3 zere plekken" / "Nog 1 zere plek": the link that opens the due spots. */
internal fun checkinSpotsLinkText(n: Int, lang: Lang): String = lang.redesign.let { if (n == 1) it["checkin.moreSpot"] else it.w("checkin.moreSpots", "n" to n.toString()) }
