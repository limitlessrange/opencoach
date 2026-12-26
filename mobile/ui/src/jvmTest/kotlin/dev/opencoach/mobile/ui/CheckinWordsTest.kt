package dev.opencoach.mobile.ui

import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.CheckinAnswer
import dev.opencoach.mobile.text.CheckinLine
import dev.opencoach.mobile.ui.screens.today.checkinAnswerWord
import dev.opencoach.mobile.ui.screens.today.checkinLineText
import dev.opencoach.mobile.ui.screens.today.checkinSpotsLinkText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Which words say each line of the check-in card (v5 section 13.5), in Dutch and in English; the decisions are `CheckinCardTest`'s. */
class CheckinWordsTest {
    private val taken = "Meegenomen · je advies blijft Rustige dag"

    @Test
    fun `each line has its Dutch words`() {
        fun nl(line: CheckinLine) = checkinLineText(line, Lang.NL, taken)
        assertEquals("", nl(CheckinLine.Empty).text)
        assertEquals("Telt mee in je advies", nl(CheckinLine.Counts).text)
        assertEquals("Geeft een voorlopig advies", nl(CheckinLine.Provisional).text)
        assertEquals("Opgeslagen · telt mee in je advies", nl(CheckinLine.Saved(false)).text)
        assertEquals("Opgeslagen · je advies is voorlopig", nl(CheckinLine.Saved(true)).text)
        assertEquals("Opgeslagen", nl(CheckinLine.SavedShort).text)
        assertEquals(taken, nl(CheckinLine.Taken(false)).text)
        // A-N1: the tick is drawn by the card, so the words carry none and say whether one stands before them.
        assertTrue(listOf(CheckinLine.Saved(false), CheckinLine.Saved(true), CheckinLine.SavedShort, CheckinLine.Taken(false)).all { nl(it).tick && !nl(it).text.contains('✓') })
        assertTrue(listOf(CheckinLine.Empty, CheckinLine.Counts, CheckinLine.Provisional, CheckinLine.Failed(CheckinAnswer.Energy(2), retrying = false)).none { nl(it).tick })
        val failed = nl(CheckinLine.Failed(CheckinAnswer.Energy(2), retrying = false))
        assertEquals("‘Moe’ is niet opgeslagen", failed.text)
        assertTrue(failed.retry, "Opnieuw follows a failure")
        assertEquals("‘Slechter’ is niet opgeslagen", nl(CheckinLine.Failed(CheckinAnswer.Spot(BodyAnswer.WORSE), retrying = true)).text)
        val offline = nl(CheckinLine.Failed(CheckinAnswer.Energy(2), retrying = false, offline = true))
        assertEquals("‘Moe’ is niet opgeslagen: geen verbinding", offline.text)
        assertTrue(offline.retry, "Opnieuw follows it too")
        assertTrue(!nl(CheckinLine.Saved(false)).retry)
    }

    @Test
    fun `each line has its English words`() {
        fun en(line: CheckinLine) = checkinLineText(line, Lang.EN, "Taken in · your advice stays Easy day")
        assertEquals("Counts towards your advice", en(CheckinLine.Counts).text)
        assertEquals("Saved · counts towards your advice", en(CheckinLine.Saved(false)).text)
        assertEquals("Saved", en(CheckinLine.SavedShort).text)
        assertEquals("‘Empty’ was not saved", en(CheckinLine.Failed(CheckinAnswer.Energy(1), retrying = false)).text)
    }

    @Test
    fun `the spots link names one spot or the count and each answer has its word`() {
        assertEquals("Nog 1 zere plek", checkinSpotsLinkText(1, Lang.NL))
        assertEquals("Nog 3 zere plekken", checkinSpotsLinkText(3, Lang.NL))
        assertEquals("1 more sore spot", checkinSpotsLinkText(1, Lang.EN))
        assertEquals("3 more sore spots", checkinSpotsLinkText(3, Lang.EN))
        assertEquals("Vol", checkinAnswerWord(CheckinAnswer.Energy(5), Lang.NL))
        assertEquals("Beter", checkinAnswerWord(CheckinAnswer.Spot(BodyAnswer.BETTER), Lang.NL))
    }
}
