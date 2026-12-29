package dev.opencoach.mobile

import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyQuestion
import dev.opencoach.mobile.api.EnergyQuestionKind
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.state.EnergyListPlan
import dev.opencoach.mobile.state.FocusHolder
import dev.opencoach.mobile.state.FocusTarget
import dev.opencoach.mobile.state.LogResult
import dev.opencoach.mobile.state.LogTarget
import dev.opencoach.mobile.state.QuestionAnchor
import dev.opencoach.mobile.state.Said
import dev.opencoach.mobile.state.SaidKind
import dev.opencoach.mobile.text.ListItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The decisions of the list under the chart (ADR 0034 section 20.14 "The list", "Said and seen", "Focus"): what is drawn, said, focused and scrolled to. */
class EnergyListPlanTest {
    private fun at(hhmm: String) = "2026-12-07T$hhmm:00Z"
    private fun moment(id: String, hhmm: String) = EnergyMoment(id, EnergyCategory.NAP, null, at(hhmm), null)
    private fun question(id: String, hhmm: String) = EnergyQuestion(id, EnergyQuestionKind.NAP, at(hhmm), at("23:00"))
    private val words = Lang.NL.energy
    private val nap = LogTarget(EnergyCategory.NAP, null)

    @Test
    fun `a question row stands between the moments by its start`() {
        val p = EnergyListPlan.plan(listOf(moment("a", "08:00"), moment("b", "12:00")), listOf(question("q", "10:00")), null, emptySet(), false)
        assertEquals(listOf("a", "q", "b"), p.items.map { (it as? ListItem.Moment)?.moment?.id ?: (it as ListItem.Question).question.id })
    }

    @Test
    fun `nothing at all is empty and a question or a line alone is not`() {
        assertTrue(EnergyListPlan.plan(emptyList(), emptyList(), null, emptySet(), false).empty)
        assertFalse(EnergyListPlan.plan(emptyList(), listOf(question("q", "10:00")), null, emptySet(), false).empty, "no Nog niets vastgelegd with a question")
        val line = EnergyListPlan.plan(emptyList(), emptyList(), QuestionAnchor.OfQuestion("q", at("10:00")), emptySet(), false)
        assertFalse(line.empty, "no Nog niets vastgelegd with the line of a question that is gone")
    }

    @Test
    fun `the cap counts moments only and a question row is never behind Nog n`() {
        val ms = (1..10).map { moment("m$it", "${it.toString().padStart(2, '0')}:00") }
        val p = EnergyListPlan.plan(ms, listOf(question("q", "09:30")), null, emptySet(), false)
        assertEquals(8, p.shown.size)
        assertEquals(2, p.hidden)
        assertTrue(p.items.any { it is ListItem.Question })
        assertEquals(0, EnergyListPlan.plan(ms, emptyList(), null, emptySet(), true).hidden, "after Nog n all are shown")
    }

    @Test
    fun `a moment that a line stands under is shown past the cap and a pinned one stays`() {
        val ms = (1..10).map { moment("m$it", "${it.toString().padStart(2, '0')}:00") }
        val p = EnergyListPlan.plan(ms, emptyList(), QuestionAnchor.OfMoment("m10"), setOf("m10"), false)
        assertTrue("m10" in p.shown)
        assertTrue(p.placed)
        assertEquals(1, p.hidden)
    }

    @Test
    fun `a line under a moment that is hidden is not placed and falls back under Wat deed je`() {
        val ms = (1..10).map { moment("m$it", "${it.toString().padStart(2, '0')}:00") }
        val p = EnergyListPlan.plan(ms, emptyList(), QuestionAnchor.OfMoment("m10"), emptySet(), false)
        assertFalse(p.placed)
    }

    @Test
    fun `the place of a question that is gone is kept for its line`() {
        val gone = EnergyListPlan.plan(listOf(moment("a", "08:00"), moment("b", "12:00")), emptyList(), QuestionAnchor.OfQuestion("q", at("10:00")), emptySet(), false)
        assertEquals(listOf("a", "ghost", "b"), gone.items.map { when (it) { is ListItem.Moment -> it.moment.id; is ListItem.Ghost -> "ghost"; is ListItem.Question -> "q" } })
        val back = EnergyListPlan.plan(emptyList(), listOf(question("q", "10:00")), QuestionAnchor.OfQuestion("q", at("10:00")), emptySet(), false)
        assertTrue(back.items.none { it is ListItem.Ghost }, "the question is back: its row holds the line, no second place")
    }

    @Test
    fun `the words of a question line and what the status region says once`() {
        val q = question("q", "10:00")
        val name = { _: LogTarget -> "Dutje" }
        val answered = LogResult.Answered("id", q, nap, true, 0L)
        assertEquals(words.fill("energy.log.done", "category" to "Dutje", "time" to dev.opencoach.mobile.text.EnergyChart.hhmm(q.start)), EnergyListPlan.lineText(words, answered, name), "the time of the question's start")
        assertEquals(words["energy.question.gone"], EnergyListPlan.lineText(words, LogResult.Dismissed(q, true, 0L), name))
        assertEquals(words["energy.log.undone"], EnergyListPlan.lineText(words, LogResult.UndoneQuestion(q), name))
        assertEquals(words["energy.saveFailed"], EnergyListPlan.lineText(words, LogResult.ErrorQuestion(QuestionAnchor.OfMoment("id")), name))
        assertNull(EnergyListPlan.lineText(words, LogResult.Undone, name), "an ordinary result is no question line")
        assertEquals(words["energy.log.failed"], EnergyListPlan.saidText(words, Said(SaidKind.LOG_FAILED, 1), name))
        assertEquals(words["energy.saveFailed"], EnergyListPlan.saidText(words, Said(SaidKind.SAVE_FAILED, 2), name))
        assertEquals(words["energy.question.gone"], EnergyListPlan.saidText(words, Said(SaidKind.GONE, 3), name))
        assertEquals(words["energy.log.undone"], EnergyListPlan.saidText(words, Said(SaidKind.UNDONE, 4), name))
        assertEquals(EnergyListPlan.lineText(words, answered, name), EnergyListPlan.saidText(words, Said(SaidKind.ANSWERED, 5, answered), name))
    }

    @Test
    fun `focus goes to the row when it is on the page and else to the heading`() {
        val qs = listOf(question("q", "10:00"))
        val shown = setOf("m1")
        assertEquals("m:m1", EnergyListPlan.focusKey(FocusTarget.MomentRow("m1"), shown, qs))
        assertEquals(EnergyListPlan.HEADING_KEY, EnergyListPlan.focusKey(FocusTarget.MomentRow("m9"), shown, qs), "a moment behind Nog n is not on the page")
        assertEquals("q:q", EnergyListPlan.focusKey(FocusTarget.QuestionRow("q"), shown, qs))
        assertEquals(EnergyListPlan.HEADING_KEY, EnergyListPlan.focusKey(FocusTarget.QuestionRow("gone"), shown, qs))
        assertEquals(EnergyListPlan.HEADING_KEY, EnergyListPlan.focusKey(FocusTarget.Heading, shown, qs))
    }

    @Test
    fun `what holds focus for a failure is read from the page the heading and the row or line that goes`() {
        assertEquals(FocusHolder.NOTHING, EnergyListPlan.holder(false, "m:a", "a"))
        assertEquals(FocusHolder.HEADING, EnergyListPlan.holder(true, EnergyListPlan.HEADING_KEY, null))
        assertEquals(FocusHolder.GONE_ROW_OR_LINE, EnergyListPlan.holder(true, EnergyListPlan.LINE_KEY, null))
        assertEquals(FocusHolder.GONE_ROW_OR_LINE, EnergyListPlan.holder(true, "m:a", "a"))
        assertEquals(FocusHolder.OTHER, EnergyListPlan.holder(true, "m:b", "a"))
        assertEquals(FocusHolder.OTHER, EnergyListPlan.holder(true, null, "a"), "focus on a control we do not track is another control")
    }

    @Test
    fun `a question's sheet stays on its day and goes with another date with the consent or with Garmin`() {
        fun day(json: String) = dev.opencoach.mobile.api.ApiJson.decodeFromString<dev.opencoach.mobile.api.EnergyDay>(json)
        val ok = day(Fixtures.adr34EnergyDayQuestions)
        assertTrue(EnergyListPlan.questionSheetStays(ok.date, ok), "the same day, readable: stays (a read that drops the question leaves it open)")
        assertFalse(EnergyListPlan.questionSheetStays("2026-12-06", ok), "another date")
        val noConsent = day(Fixtures.adr34EnergyDayConsentMissing)
        assertFalse(EnergyListPlan.questionSheetStays(noConsent.date, noConsent), "the consent is gone")
        val noGarmin = day(Fixtures.adr34EnergyDayNoGarmin)
        assertFalse(EnergyListPlan.questionSheetStays(noGarmin.date, noGarmin), "Garmin is gone")
    }

    @Test
    fun `355 the row above the line comes into view with it and when both do not fit the line wins`() {
        // the row stands above the window, the line inside: both fit in 700, so the page goes up to the row
        assertEquals(-60f, EnergyListPlan.scrollForLine(-60f, 40f, 120f, 0f, 700f))
        // the line is behind the bar: down just far enough, the row (at 500) stays in
        assertEquals(120f, EnergyListPlan.scrollForLine(500f, 700f, 820f, 0f, 700f))
        // row and line are 750 apart and the window is 700 (a short screen, large text): the line, with its undo, wins; the row may leave
        assertEquals(150f, EnergyListPlan.scrollForLine(100f, 750f, 850f, 0f, 700f), "the line's bottom goes to the bar")
        assertEquals(-40f, EnergyListPlan.scrollForLine(-40f, 500f, 600f, 0f, 700f), "both fit: the row's top is the reference")
        // no row above the line (it stands in the place of a question that went): the line alone, as before
        assertEquals(0f, EnergyListPlan.scrollForLine(null, 400f, 500f, 0f, 700f))
        assertEquals(120f, EnergyListPlan.scrollForLine(null, 700f, 820f, 0f, 700f))
        // the line itself is above the window: up to it
        assertEquals(-30f, EnergyListPlan.scrollForLine(null, -30f, 50f, 0f, 700f))
    }

    @Test
    fun `the page scrolls just far enough that row and line stand above the tab bar`() {
        assertEquals(0f, EnergyListPlan.scrollBy(400f, 600f, 0f, 700f), "already there")
        assertEquals(120f, EnergyListPlan.scrollBy(500f, 820f, 0f, 700f), "down by what is behind the bar")
        assertEquals(300f, EnergyListPlan.scrollBy(300f, 1200f, 0f, 700f), "never so far that the top leaves")
        assertEquals(-40f, EnergyListPlan.scrollBy(-40f, 100f, 0f, 700f), "up when the top is above")
    }
}
