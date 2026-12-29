package dev.opencoach.mobile

import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.PlanningView
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.PlanningLine
import dev.opencoach.mobile.text.PlanningRules
import dev.opencoach.mobile.text.PlanningSeen
import dev.opencoach.mobile.text.SeenParts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0051 step 1 (client): every decision the question, the card and the switch make, as the pure function that makes it (a snapshot proves only
 * that a state renders): the weekend, the words of the saved answer, what the card may draw, what is kept and sent again, and "really on the screen".
 * 2026-12-04 is a Friday, 12-05 a Saturday, 12-06 a Sunday.
 */
class PlanningRulesTest {
    private val nbsp = Char(0xA0)
    private fun view(week: Boolean = true, planning: PlanningView? = PlanningView(ask = true, nextOn = "2026-12-06")) =
        FunctionsView(week = dev.opencoach.mobile.api.FunctionSwitch(on = week), planning = planning)

    // ---- H8: the weekend's Friday ----

    @Test
    fun `Friday Saturday and Sunday belong to the weekend of that Friday and no other day does`() {
        assertNull(PlanningRules.weekendFriday("2026-12-03"), "Thursday, also 23:59 of it (the date is the local one)")
        assertEquals("2026-12-04", PlanningRules.weekendFriday("2026-12-04"))
        assertEquals("2026-12-04", PlanningRules.weekendFriday("2026-12-05"))
        assertEquals("2026-12-04", PlanningRules.weekendFriday("2026-12-06"))
        assertNull(PlanningRules.weekendFriday("2026-12-07"), "Monday 00:00")
        assertNull(PlanningRules.weekendFriday("2026-12-01"))
        assertNull(PlanningRules.weekendFriday("not a date"))
    }

    @Test
    fun `the weekend across the change to summer time and the new year is still by the calendar date`() {
        assertEquals("2027-03-26", PlanningRules.weekendFriday("2027-03-28"), "the night the clock goes forward")
        assertEquals("2026-12-25", PlanningRules.weekendFriday("2026-12-27"))
        assertEquals("2027-01-01", PlanningRules.weekendFriday("2027-01-03"), "a Friday that is New Year's Day")
    }

    // ---- H12 / M5: which words ----

    @Test
    fun `the first proposal is named by nextOn and the day`() {
        assertEquals(PlanningLine.SUNDAY, PlanningRules.nextWords("2026-12-06", "2026-12-05"))
        assertEquals(PlanningLine.TONIGHT, PlanningRules.nextWords("2026-12-06", "2026-12-06"), "Sunday before 18:00: nextOn is today")
        assertEquals(PlanningLine.NEXT, PlanningRules.nextWords("2026-12-13", "2026-12-06"), "Sunday after 18:00: next Sunday")
        assertEquals(PlanningLine.SUNDAY, PlanningRules.nextWords(null, "2026-12-05"))
    }

    @Test
    fun `a no is OFF and a yes that turned Weekplan on is WEEK and else the proposal's moment`() {
        assertEquals(PlanningLine.OFF, PlanningRules.lineFor(false, weekWasOff = true, nextOn = "2026-12-06", today = "2026-12-05"))
        assertEquals(PlanningLine.WEEK, PlanningRules.lineFor(true, weekWasOff = true, nextOn = "2026-12-06", today = "2026-12-05"))
        assertEquals(PlanningLine.SUNDAY, PlanningRules.lineFor(true, weekWasOff = false, nextOn = "2026-12-06", today = "2026-12-05"))
    }

    @Test
    fun `the lines say the time as one unit that never breaks`() {
        val line = PlanningRules.cardLine(PlanningLine.SUNDAY, Lang.NL)
        assertEquals("Op zondag rond${nbsp}18:00 staat je eerste voorstel op Vandaag.", line)
        assertEquals("Vanavond rond${nbsp}18:00 staat je eerste voorstel op Vandaag.", PlanningRules.cardLine(PlanningLine.TONIGHT, Lang.NL))
        assertTrue(PlanningRules.cardLine(PlanningLine.NEXT, Lang.NL).startsWith("Volgende zondag rond${nbsp}18:00 staat"))
        assertEquals("Hulp bij plannen staat aan. Zondag rond${nbsp}18:00 komt je voorstel.", PlanningRules.switchLine(PlanningLine.SUNDAY, Lang.NL))
        assertEquals("Hulp bij plannen staat uit. Je plan en de tab Week blijven.", PlanningRules.switchLine(PlanningLine.OFF, Lang.NL))
        assertEquals("Help with planning is on. Your proposal comes on Sunday around${nbsp}18:00.", PlanningRules.switchLine(PlanningLine.SUNDAY, Lang.EN))
    }

    @Test
    fun `the setup says nothing of the future until the server has the answer`() {
        assertNull(PlanningRules.setupLine(null, Lang.NL), "Mag later. stands there")
        assertTrue(PlanningRules.setupLine(true, Lang.NL)!!.startsWith("Elke zondag krijg je een voorstel"))
        assertTrue(PlanningRules.setupLine(false, Lang.NL)!!.startsWith("Goed, je plant zelf."))
    }

    // ---- H3 / H5: when there is a row at all ----

    @Test
    fun `an older server or Weekplan off gives no planning to draw`() {
        assertNull(PlanningRules.planningOf(view(planning = null)), "an older server: no question, no row")
        assertNull(PlanningRules.planningOf(view(week = false)), "Weekplan off: no row")
        assertNull(PlanningRules.planningOf(null))
        assertEquals(true, PlanningRules.planningOf(view())?.ask)
    }


    // ---- H11: only an answer of today ----

    @Test
    fun `an answer is live on the day it was read`() {
        assertTrue(PlanningRules.isLive("2026-12-05", "2026-12-05"))
        assertFalse(PlanningRules.isLive("2026-12-04", "2026-12-05"))
        assertFalse(PlanningRules.isLive(null, "2026-12-05"), "nothing read yet")
    }

    @Test
    fun `the card wants to be there only from a live answer in a weekend that asks`() {
        val ask = view()
        assertTrue(PlanningRules.wanted(ask, live = true, friday = "2026-12-04", kept = null))
        assertFalse(PlanningRules.wanted(ask, live = false, friday = "2026-12-04", kept = null), "a cached or earlier-day view never draws it")
        assertFalse(PlanningRules.wanted(ask, live = true, friday = null, kept = null), "a weekday")
        assertFalse(PlanningRules.wanted(view(planning = PlanningView(ask = false)), live = true, friday = "2026-12-04", kept = null))
        assertFalse(PlanningRules.wanted(view(planning = null), live = true, friday = "2026-12-04", kept = null))
        assertFalse(PlanningRules.wanted(view(week = false), live = true, friday = "2026-12-04", kept = null), "Weekplan off")
    }

    // ---- H9: the kept Friday ----

    @Test
    fun `a Friday of an earlier weekend on the device keeps the question away and is sent again`() {
        assertFalse(PlanningRules.keptOther(null, "2026-12-04"))
        assertFalse(PlanningRules.keptOther("2026-12-04", "2026-12-04"), "this weekend's own report")
        assertTrue(PlanningRules.keptOther("2026-11-27", "2026-12-04"))
        assertFalse(PlanningRules.wanted(view(), live = true, friday = "2026-12-04", kept = "2026-11-27"))
        assertEquals("2026-11-27", PlanningRules.resend("2026-11-27", "2026-12-04", neverAnswered = true, sentThisVisit = false))
        assertEquals("2026-11-27", PlanningRules.resend("2026-11-27", null, neverAnswered = true, sentThisVisit = false), "on a weekday too (H9: any day)")
        assertNull(PlanningRules.resend("2026-11-27", "2026-12-04", neverAnswered = true, sentThisVisit = true), "once per visit")
        assertNull(PlanningRules.resend("2026-11-27", "2026-12-04", neverAnswered = false, sentThisVisit = false), "the person did answer")
        assertNull(PlanningRules.resend("2026-12-04", "2026-12-04", neverAnswered = true, sentThisVisit = false), "the same weekend is not a lost report")
        assertNull(PlanningRules.resend(null, "2026-12-04", neverAnswered = true, sentThisVisit = false))
    }

    @Test
    fun `never answered is the live answer's own chosen flag on any weekday`() {
        assertTrue(PlanningRules.neverAnswered(view(planning = PlanningView(chosen = false)), live = true))
        assertFalse(PlanningRules.neverAnswered(view(planning = PlanningView(chosen = true, on = true)), live = true))
        assertFalse(PlanningRules.neverAnswered(view(planning = PlanningView(chosen = false)), live = false), "an answer of an earlier day is not read from")
        assertFalse(PlanningRules.neverAnswered(view(planning = null), live = true), "an older server")
        assertTrue(PlanningRules.neverAnswered(view(week = false, planning = PlanningView(chosen = false)), live = true), "whatever Weekplan says")
    }

    // ---- H10 and 8.1: the latch ----

    @Test
    fun `the card is drawn when wanted and nothing ranks above it and then stays for the visit`() {
        assertTrue(PlanningRules.latch(latched = false, wanted = true, higher = false))
        assertFalse(PlanningRules.latch(latched = false, wanted = true, higher = true), "a change proposal comes first")
        assertFalse(PlanningRules.latch(latched = false, wanted = false, higher = false))
        assertTrue(PlanningRules.latch(latched = true, wanted = false, higher = true), "a proposal that arrives later waits for the next visit")
        assertFalse(PlanningRules.latch(latched = false, wanted = true, higher = false, waiting = true), "the week's first read or a saving tap has not ended")
        assertTrue(PlanningRules.latch(latched = true, wanted = true, higher = false, waiting = true), "a card already on show stays")
    }

    @Test
    fun `a re-read with ask false takes a card away only at the top of the page and with nothing tapped`() {
        assertFalse(PlanningRules.stays(latched = true, wanted = false, tapped = false, atTop = true))
        assertTrue(PlanningRules.stays(latched = true, wanted = false, tapped = false, atTop = false), "the person is reading lower down")
        assertTrue(PlanningRules.stays(latched = true, wanted = false, tapped = true, atTop = true), "the line stays")
        assertTrue(PlanningRules.stays(latched = true, wanted = true, tapped = false, atTop = true))
        assertFalse(PlanningRules.stays(latched = false, wanted = true, tapped = true, atTop = true), "nothing on show to keep")
    }

    // ---- H8: really on the screen ----

    @Test
    fun `a part is inside when it stands completely in the page above what covers the foot`() {
        assertTrue(PlanningSeen.inside(top = 100f, bottom = 150f, viewTop = 0f, viewBottom = 800f, coveredBottom = 0f, fullHeight = 50f))
        assertTrue(PlanningSeen.inside(top = 0f, bottom = 50f, viewTop = 0f, viewBottom = 800f, coveredBottom = 0f, fullHeight = 50f), "exactly at the top edge")
        assertTrue(PlanningSeen.inside(top = 700f, bottom = 716f, viewTop = 0f, viewBottom = 800f, coveredBottom = 80f, fullHeight = 16f))
        assertFalse(PlanningSeen.inside(top = 700f, bottom = 730f, viewTop = 0f, viewBottom = 800f, coveredBottom = 80f, fullHeight = 30f), "under the floating tab bar does not count")
        assertFalse(PlanningSeen.inside(top = 10f, bottom = 10f, viewTop = 0f, viewBottom = 800f, coveredBottom = 0f, fullHeight = 0f), "a part without height is not seen")
    }

    @Test
    fun `a part the page cuts is not inside though its clipped top or foot lies on the edge`() {
        // What the screen delivers: boundsInRoot is clipped by the scroll area, so a button with 1 px showing under the top bar has top = the edge
        // and a height of 1 against its own 50. The old check (top >= viewTop) let it through.
        assertFalse(PlanningSeen.inside(top = 0f, bottom = 1f, viewTop = 0f, viewBottom = 800f, coveredBottom = 0f, fullHeight = 50f), "1 px of the button under the top edge")
        assertFalse(PlanningSeen.inside(top = 0f, bottom = 49f, viewTop = 0f, viewBottom = 800f, coveredBottom = 0f, fullHeight = 50f), "the first pixel row cut")
        assertFalse(PlanningSeen.inside(top = 784f, bottom = 800f, viewTop = 0f, viewBottom = 800f, coveredBottom = 0f, fullHeight = 50f), "cut at the foot of a screen with no bar")
        assertFalse(PlanningSeen.inside(top = 700f, bottom = 720f, viewTop = 0f, viewBottom = 800f, coveredBottom = 80f, fullHeight = 50f), "cut by the bar's margin")
    }

    @Test
    fun `a second runs only inside and with the app in front`() {
        assertTrue(PlanningSeen.running(inside = true, inFront = true))
        assertFalse(PlanningSeen.running(inside = true, inFront = false))
        assertFalse(PlanningSeen.running(inside = false, inFront = true))
        assertEquals(1000L, PlanningSeen.SEEN_MS)
    }

    @Test
    fun `the whole card is seen when the last of its three parts had its second and only once`() {
        val parts = SeenParts(3)
        assertFalse(parts.complete(0))
        assertFalse(parts.complete(2), "not at the same moment, but one is still missing")
        assertFalse(parts.isDone(1))
        assertTrue(parts.complete(1))
        assertFalse(parts.complete(1), "reported once")
        assertTrue(parts.isDone(0) && parts.isDone(1) && parts.isDone(2))
    }
}
