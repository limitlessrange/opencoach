package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyQuestion
import dev.opencoach.mobile.api.EnergyQuestionKind
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.EnergyListPlan
import dev.opencoach.mobile.state.FocusHolder
import dev.opencoach.mobile.state.FocusRule
import dev.opencoach.mobile.state.LogResult
import dev.opencoach.mobile.state.LogTarget
import dev.opencoach.mobile.state.QuestionAnchor
import dev.opencoach.mobile.state.Said
import dev.opencoach.mobile.state.SaidKind
import dev.opencoach.mobile.text.ChartSpot
import dev.opencoach.mobile.text.DotPlace
import dev.opencoach.mobile.text.DotSpot
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.text.MarkerSpot
import dev.opencoach.mobile.text.EnergyQuestions
import dev.opencoach.mobile.text.ListItem
import dev.opencoach.mobile.text.Pt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0034 section 20.14 "The chart", "The list" and the parse rules (review S6): the pure functions of the questions, with the same cases as the
 * web's `chartSpots.test.ts` and `questions.test.tsx` ("the parser leaves out a question that cannot be drawn"). Amsterdam is one hour ahead.
 */
class EnergyQuestionsTest {
    private val off: (Long) -> Int = { 3600 }
    private val date = "2026-12-07"
    private fun at(hhmm: String) = "2026-12-07T$hhmm:00Z"
    private fun moment(id: String, hhmm: String, asked: Boolean = false) = EnergyMoment(id, EnergyCategory.NAP, null, at(hhmm), null, asked = asked)
    private fun question(id: String, hhmm: String) = EnergyQuestion(id, EnergyQuestionKind.NAP, at(hhmm), at("23:00"))
    private fun flat(level: Double) = listOf(listOf(Pt(0.0, level), Pt(1440.0, level)))
    private val h = 168.0

    private fun spots(ms: List<EnergyMoment>, qs: List<EnergyQuestion>, runs: List<List<Pt>>, now: Double? = null) =
        EnergyChart.chartSpots(ms, qs, runs, date, 1440.0, h, now, off)

    private fun dots(s: List<ChartSpot>): List<DotSpot> = s.mapNotNull { (it as? ChartSpot.Dot)?.spot }

    @Test
    fun `the dot sits on the line when nothing stands there`() {
        val d = dots(spots(emptyList(), listOf(question("q", "10:00")), flat(50.0))).single()
        assertEquals(DotPlace.LINE, d.place)
        assertEquals(0.0, d.dy)
        assertFalse(d.gap)
    }

    @Test
    fun `the dot goes above or below the line when a marker or an answered one is within 56 px and up first`() {
        val up = dots(spots(listOf(moment("m", "10:00")), listOf(question("q", "10:30")), flat(50.0))).single()
        assertEquals(DotPlace.UP, up.place)
        assertEquals(-56.0, up.dy)
        assertEquals(DotPlace.UP, dots(spots(listOf(moment("m", "10:00", true)), listOf(question("q", "10:30")), flat(50.0))).single().place)
        val down = dots(spots(listOf(moment("m", "10:00")), listOf(question("q", "10:30")), flat(90.0))).single()
        assertEquals(DotPlace.DOWN, down.place)
        assertEquals(56.0, down.dy)
    }

    @Test
    fun `a marker that answered a question is placed after the others so it is the one that moves even when it is earlier`() {
        val s = spots(listOf(moment("answered", "10:00", true), moment("plain", "10:20")), emptyList(), flat(50.0))
        fun lane(id: String) = s.mapNotNull { (it as? ChartSpot.Marker)?.spot }.first { it.moment.id == id }.lane
        assertEquals(1, lane("answered"))
        assertEquals(0, lane("plain"))
    }

    @Test
    fun `the dot is 56 px from a marker and not less`() {
        assertEquals(DotPlace.UP, dots(spots(listOf(moment("m", "10:00")), listOf(question("q", "10:55")), flat(50.0))).single().place)
        assertEquals(DotPlace.LINE, dots(spots(listOf(moment("m", "10:00")), listOf(question("q", "11:00")), flat(50.0))).single().place)
    }

    @Test
    fun `the dot is free at exactly 56 px from a marker and taken at 55`() {
        assertEquals(DotPlace.LINE, dots(spots(listOf(moment("m", "10:00")), listOf(question("q", "10:56")), flat(50.0))).single().place)
        assertEquals(DotPlace.UP, dots(spots(listOf(moment("m", "10:00")), listOf(question("q", "10:55")), flat(50.0))).single().place)
    }

    @Test
    fun `the dot is free at exactly 28 px from the dot of now and taken at 27`() {
        val now = 10.0 * 60 + 60
        assertEquals(DotPlace.LINE, dots(spots(emptyList(), listOf(question("q", "10:00")), flat(50.0), now + 28)).single().place)
        assertEquals(DotPlace.UP, dots(spots(emptyList(), listOf(question("q", "10:00")), flat(50.0), now + 27)).single().place)
    }

    @Test
    fun `the dot keeps 28 px from the dot of now on the line and none on yesterday`() {
        val now = 10.0 * 60 + 60
        assertEquals(DotPlace.UP, dots(spots(emptyList(), listOf(question("q", "10:00")), flat(50.0), now + 20)).single().place)
        assertEquals(DotPlace.LINE, dots(spots(emptyList(), listOf(question("q", "10:00")), flat(50.0), now + 40)).single().place)
        assertEquals(DotPlace.LINE, dots(spots(emptyList(), listOf(question("q", "10:00")), flat(50.0), null)).single().place)
    }

    @Test
    fun `the dot rests on the base line in a data gap`() {
        val d = dots(spots(emptyList(), listOf(question("q", "10:00")), listOf(listOf(Pt(0.0, 50.0), Pt(300.0, 50.0))))).single()
        assertTrue(d.gap)
        assertEquals(100.0, d.top)
    }

    @Test
    fun `a dot with no free place is dropped and never folded into a plus N`() {
        val crowded = spots(listOf(moment("a", "10:00"), moment("b", "10:15")), listOf(question("q", "10:10"), question("r", "10:12")), flat(50.0))
        val one = dots(crowded).single() // exactly one dot, not none: the first takes its place, the second finds line, up and down taken
        assertEquals("q", one.question.id)
        assertEquals(DotPlace.DOWN, one.place)
        assertEquals(2, crowded.count { it is ChartSpot.Marker }, "a dot never moves or folds a marker")
    }

    @Test
    fun `reading order is by time with a dot before a marker at the same time`() {
        val s = spots(listOf(moment("m", "10:00"), moment("n", "12:00")), listOf(question("q", "10:00"), question("r", "11:00")), flat(50.0))
        val order = s.map { if (it is ChartSpot.Dot) "q:${it.spot.question.id}" else "m:${(it as ChartSpot.Marker).spot.moment.id}" }
        assertEquals(listOf("q:q", "m:m", "q:r", "m:n"), order)
    }

    @Test
    fun `the dot does not stand under a marker that a falling line brings to its height - 40 px between the centres in any place 339H S7`() {
        // a phone's plot of 313 px; the marker of 13:30 has the line, the answered one of 11:00 went up, so the dot of 12:00 has only "down" left
        val ms = listOf(moment("line", "12:30"), moment("up", "10:00", true))
        val q = listOf(question("q", "11:00"))
        val atPhone = { runs: List<List<Pt>> -> dots(EnergyChart.chartSpots(ms, q, runs, date, 313.0, h, null, off)) }
        assertEquals(listOf(DotPlace.DOWN), atPhone(flat(52.0)).map { it.place })
        // the line falls from 52 at 12:00 to 32 at 13:30: that marker is then 30 px from the place below the line, so the dot has none
        val falling = listOf(listOf(Pt(0.0, 52.0), Pt(720.0, 52.0), Pt(810.0, 32.0), Pt(1440.0, 32.0)))
        assertEquals(emptyList(), atPhone(falling))
    }

    @Test
    fun `the dot does not stand on a second marker in a data gap which is drawn on the base line too 339H S7`() {
        val early = listOf(listOf(Pt(0.0, 50.0), Pt(300.0, 50.0)))
        val s = EnergyChart.chartSpots(listOf(moment("a", "10:00"), moment("b", "10:50")), listOf(question("q", "11:10")), early, date, 1440.0, h, null, off)
        assertEquals(emptyList(), dots(s))
    }

    @Test
    fun `the plot never draws a dot outside it where there is no room above or below`() {
        // a plot of 100 px: line at the top (level 100) has no room above, line at the bottom none below; a marker beside forces the dot off the line
        val top = dots(EnergyChart.chartSpots(listOf(moment("m", "10:00")), listOf(question("q", "10:30")), flat(100.0), date, 1440.0, 100.0, null, off)).single()
        assertEquals(DotPlace.DOWN, top.place)
        val bottom = dots(EnergyChart.chartSpots(listOf(moment("m", "10:00")), listOf(question("q", "10:30")), flat(0.0), date, 1440.0, 100.0, null, off)).single()
        assertEquals(DotPlace.UP, bottom.place)
    }

    @Test
    fun `the chart's alternative names the times of the questions only when there are some`() {
        val day = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayQuestions)
        assertTrue(EnergyChart.chartAlt(Lang.EN, day, false, emptyList(), off, listOf("11:00", "12:00")).contains("Questions around: 11:00, 12:00."))
        assertFalse(EnergyChart.chartAlt(Lang.EN, day, false, emptyList(), off).contains("Questions around"))
    }

    @Test
    fun `a row is the question's minutes and a question stands before a moment at the same time in the list`() {
        assertEquals(40, EnergyQuestions.minutes(EnergyQuestion("q", EnergyQuestionKind.NAP, at("09:00"), at("09:40"))))
        val items = EnergyQuestions.listItems(listOf(moment("m", "10:00")), listOf(question("q", "10:00")))
        assertEquals(listOf("question", "moment"), items.map { if (it is ListItem.Question) "question" else "moment" })
        val ghost = EnergyQuestions.listItems(listOf(moment("m", "10:00")), emptyList(), ghost = at("09:00"))
        assertEquals(listOf("ghost", "moment"), ghost.map { if (it is ListItem.Ghost) "ghost" else "moment" })
    }

    @Test
    fun `the cap of 8 counts moments and a pinned moment and Nog n stay shown`() {
        val ms = (1..10).map { moment("m$it", "0${it % 10}:00".padStart(5, '0')) }
        assertEquals(8, EnergyQuestions.shownMomentIds(ms, false, emptySet(), 8).size)
        assertEquals(setOf("m9"), EnergyQuestions.shownMomentIds(ms, false, setOf("m9"), 8) - EnergyQuestions.shownMomentIds(ms, false, emptySet(), 8))
        assertEquals(10, EnergyQuestions.shownMomentIds(ms, true, emptySet(), 8).size)
    }

    // ---- the parse rules (review S6) ----

    private fun q(kind: EnergyQuestionKind, before: Int? = null, after: Int? = null, start: String = at("09:00"), end: String = at("09:40"), id: String = "q") = EnergyQuestion(id, kind, start, end, before, after)

    @Test
    fun `DOWN and UP need both levels and NAP REST and STRESS stay with none`() {
        assertEquals(0, EnergyQuestions.usable(listOf(q(EnergyQuestionKind.DOWN), q(EnergyQuestionKind.UP, before = 40), q(EnergyQuestionKind.DOWN, after = 40, id = "x"))).size)
        assertEquals(1, EnergyQuestions.usable(listOf(q(EnergyQuestionKind.DOWN, 52, 43))).size)
        assertEquals(3, EnergyQuestions.usable(listOf(q(EnergyQuestionKind.NAP, id = "a"), q(EnergyQuestionKind.REST, id = "b"), q(EnergyQuestionKind.STRESS, id = "c"))).size)
    }

    @Test
    fun `an end that is not after its start and a second question with the same id are left out`() {
        assertEquals(0, EnergyQuestions.usable(listOf(q(EnergyQuestionKind.NAP, end = at("09:00")), q(EnergyQuestionKind.NAP, start = at("10:00"), end = at("09:00"), id = "z"))).size)
        assertEquals(listOf("a"), EnergyQuestions.usable(listOf(q(EnergyQuestionKind.NAP, id = "a"), q(EnergyQuestionKind.REST, id = "a"))).map { it.id })
    }

    @Test
    fun `a kind this app does not know and a time that is no instant draw no dot and no row`() {
        assertEquals(0, EnergyQuestions.usable(listOf(q(EnergyQuestionKind.UNKNOWN))).size)
        assertEquals(0, EnergyQuestions.usable(listOf(q(EnergyQuestionKind.NAP, start = "soon"))).size)
        assertEquals(emptyList(), EnergyQuestions.usable(null))
    }

    @Test
    fun `a failed answer moves focus only when no sheet is open and focus stands on nothing or the heading or what goes`() {
        assertTrue(FocusRule.failMoves(false, FocusHolder.NOTHING))
        assertTrue(FocusRule.failMoves(false, FocusHolder.HEADING))
        assertTrue(FocusRule.failMoves(false, FocusHolder.GONE_ROW_OR_LINE))
        assertFalse(FocusRule.failMoves(false, FocusHolder.OTHER))
        assertFalse(FocusRule.failMoves(true, FocusHolder.NOTHING))
    }

    // ---- a broken question never fails the day (review S2) ----

    private fun dayWith(questions: String?): String {
        val tail = if (questions == null) "" else ",\"questions\":$questions"
        return "{\"date\":\"2026-12-07\",\"state\":\"OK\"$tail}"
    }

    private val goodNap = """{"id":"a","kind":"NAP","start":"2026-12-07T09:00:00Z","end":"2026-12-07T09:40:00Z"}"""

    @Test
    fun `a day without questions reads as null and an empty list stays empty`() {
        assertEquals(null, ApiJson.decodeFromString<EnergyDay>(dayWith(null)).questions)
        assertEquals(emptyList(), ApiJson.decodeFromString<EnergyDay>(dayWith("[]")).questions)
    }

    @Test
    fun `a question of a kind this app does not know reads as UNKNOWN and stays in the list`() {
        val unknown = """{"id":"b","kind":"FUTURE","start":"2026-12-07T10:00:00Z","end":"2026-12-07T10:40:00Z"}"""
        val qs = checkNotNull(ApiJson.decodeFromString<EnergyDay>(dayWith("[$goodNap,$unknown]")).questions)
        assertEquals(listOf(EnergyQuestionKind.NAP, EnergyQuestionKind.UNKNOWN), qs.map { it.kind })
    }

    @Test
    fun `a broken entry is left out and the others and the day stay`() {
        val noStart = """{"id":"c","kind":"NAP","end":"2026-12-07T10:40:00Z"}"""
        val fraction = """{"id":"d","kind":"DOWN","start":"2026-12-07T10:00:00Z","end":"2026-12-07T10:40:00Z","before":52.5,"after":43}"""
        val notObject = "42"
        val day = ApiJson.decodeFromString<EnergyDay>(dayWith("[$noStart,$goodNap,$fraction,$notObject]"))
        assertEquals(listOf("a"), day.questions?.map { it.id })
        assertEquals("2026-12-07", day.date)
    }

    @Test
    fun `a questions value that is no list reads as null and never fails the day`() {
        for (bad in listOf("\"soon\"", "{}", "null", "7")) {
            val day = ApiJson.decodeFromString<EnergyDay>(dayWith(bad))
            assertEquals(null, day.questions, bad)
            assertEquals("2026-12-07", day.date)
        }
    }

    // ---- redacted (review S7) ----

    @Test
    fun `the new classes that hold a time a level or an activity print none of it`() {
        val q = EnergyQuestion("secret-q", EnergyQuestionKind.DOWN, "2026-12-07T09:41:00Z", "2026-12-07T10:20:00Z", 52, 43)
        val answered = LogResult.Answered("id-1", q, LogTarget(EnergyCategory.VISIT, null), true, 1L)
        val m = EnergyMoment("id-2", EnergyCategory.NAP, null, "2026-12-07T09:41:00Z", 40, asked = true)
        val dot = DotSpot(q, 12.5, 61.25, false, DotPlace.UP, -56.0)
        val printed = listOf(
            answered, Said(SaidKind.ANSWERED, 1, answered), QuestionAnchor.OfQuestion("secret-q", q.start), ListItem.Ghost(q.start), ListItem.Moment(m),
            ListItem.Question(q), LogResult.Dismissed(q, true, 1L), LogResult.UndoneQuestion(q), LogResult.ErrorQuestion(QuestionAnchor.OfQuestion("secret-q", q.start)),
            dot, ChartSpot.Dot(dot), ChartSpot.Marker(MarkerSpot(m, 1, 20.0, 30.0, false, 0, 0.0)),
            EnergyListPlan.plan(listOf(m), listOf(q), QuestionAnchor.OfQuestion("secret-q", q.start), emptySet(), false),
        ).map { it.toString() }
        for (s in printed) {
            for (secret in listOf("09:41", "10:20", "VISIT", "NAP", "DOWN", "52", "43", "61.25", "61", "12.5", "secret-q")) assertFalse(s.contains(secret), "$s holds $secret")
        }
    }
}
