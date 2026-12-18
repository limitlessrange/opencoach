package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.LogStatus
import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.Burned
import dev.opencoach.mobile.text.BurnedLog
import dev.opencoach.mobile.text.BurnedState
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.LogFocus
import dev.opencoach.mobile.text.LogLine
import dev.opencoach.mobile.text.LogPhase
import dev.opencoach.mobile.text.LogSaving
import dev.opencoach.mobile.text.LogSend
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Is this day complete?" (design D98 section 8, ADR 0022 F38): which line and button a day has, which phase follows which event, as pure functions
 * over the ADR's contract fixture `food-history-said.json` (today is Wednesday 2026-12-09: 12-07 LOW with burned, 12-08 CONFIRMED, 12-03 MARKED,
 * 12-04 LOW without burned, 12-05 no intake).
 */
class BurnedLogTest {
    private val said: TargetHistory = ApiJson.decodeFromString(TargetHistory.serializer(), Fixtures.foodHistorySaid)
    private val NB = FoodText.NBSP
    private val today = "2026-12-09"

    private fun day(date: String) = said.days.first { it.date == date }
    private fun log(date: String, saving: LogSaving? = null, lang: Lang = Lang.NL) = BurnedLog.view(lang, day(date), date == today, saving)
    private fun saving(date: String, phase: LogPhase, sends: LogSend = LogSend.COMPLETE) = LogSaving(date, sends, phase)

    // ---- which days (design 8 table) ----

    @Test
    fun `the five cases of the said fixture give the lines of the table`() {
        assertEquals(LogLine.LOW, BurnedLog.lineOf(day("2026-12-07"), false))
        assertEquals(LogLine.CONFIRMED, BurnedLog.lineOf(day("2026-12-08"), false))
        assertEquals(LogLine.MARKED, BurnedLog.lineOf(day("2026-12-03"), false))
        assertEquals(LogLine.LOW, BurnedLog.lineOf(day("2026-12-04"), false))
        assertNull(BurnedLog.lineOf(day("2026-12-05"), false), "no intake: no line")
        assertNull(BurnedLog.lineOf(day("2026-12-06"), false), "ENOUGH: no line")
    }

    @Test
    fun `today has no line and no button whatever it says`() {
        assertEquals(LogStatus.ENOUGH, day(today).logStatus)
        assertNull(BurnedLog.lineOf(day("2026-12-07"), true), "a LOW day that is today")
        assertNull(BurnedLog.lineOf(day("2026-12-08"), true), "a CONFIRMED day that is today")
        assertNull(BurnedLog.view(Lang.NL, day("2026-12-08"), true, null))
        assertNull(BurnedLog.view(Lang.NL, day("2026-12-07"), true, null))
    }

    @Test
    fun `an unknown code and an answer without the field give no line and no button`() {
        val unknown = ApiJson.decodeFromString(TargetHistory.serializer(), Fixtures.foodHistorySaid.replace("\"CONFIRMED\"", "\"SOMETHING_NEW\""))
        assertEquals(LogStatus.UNKNOWN, unknown.days.first { it.date == "2026-12-08" }.logStatus)
        assertNull(BurnedLog.lineOf(unknown.days.first { it.date == "2026-12-08" }, false))
        val older = ApiJson.decodeFromString(TargetHistory.serializer(), Fixtures.foodHistory)
        assertTrue(older.days.all { it.logStatus == null })
        assertTrue(older.days.all { BurnedLog.lineOf(it, false) == null }, "an older server: the section of before F38")
    }

    @Test
    fun `a day opens with a burned value or with a line`() {
        assertTrue(BurnedLog.canOpen(day("2026-12-04"), false), "LOW without a burned value opens")
        assertNull(day("2026-12-04").burnedKcal)
        assertTrue(BurnedLog.canOpen(day("2026-12-06"), false), "burned and no line")
        assertFalse(BurnedLog.canOpen(day("2026-12-04").copy(logStatus = LogStatus.ENOUGH), false), "no burned value and no line")
        assertFalse(BurnedLog.canOpen(day("2026-12-04").copy(logStatus = null), false))
        assertFalse(BurnedLog.canOpen(day("2026-12-04"), true), "today never opens with a line only")
    }

    @Test
    fun `the row of a day that opens only for its line is a button without a burned block`() {
        val v = Burned.dayView(Lang.NL, day("2026-12-04"), false, Burned.barMax(said))
        assertTrue(v.canOpen)
        assertFalse(v.hasBurned, "no Verbrand lines and no noParts for it")
        assertNull(v.first)
        assertNotNull(v.log)
        val w = Burned.dayView(Lang.NL, day("2026-12-07"), false, Burned.barMax(said))
        assertTrue(w.hasBurned)
        assertNotNull(w.parts)
    }

    @Test
    fun `the open rule of the hoisted state is the rule of the row`() {
        // A re-read took the line from 12-04 (no burned value): it closes; one that keeps its line stays open.
        val open = BurnedState(week = "2026-12-07", open = setOf("2026-12-04", "2026-12-07"))
        val lostLine = said.copy(days = said.days.map { if (it.date == "2026-12-04") it.copy(logStatus = LogStatus.ENOUGH) else it })
        assertEquals(setOf("2026-12-07"), open.pruned(lostLine).open)
        assertEquals(open, open.pruned(said), "both still open")
        // The answer ends on 12-07 (it became "today"): its line is gone and it has a burned value, so it stays open; 12-04 keeps its line.
        val endsOn07 = said.copy(days = said.days.filter { it.date <= "2026-12-07" })
        assertEquals(open, open.pruned(endsOn07))
        // The same answer where 12-04 is the last day: today has no line, no burned value: it closes.
        val endsOn04 = said.copy(days = said.days.filter { it.date <= "2026-12-04" })
        assertEquals(setOf<String>(), BurnedState(open = setOf("2026-12-04")).pruned(endsOn04).open)
    }

    @Test
    fun `the words of the word column do not change`() {
        val tokens = Burned.wordTokens(Lang.NL).map { it.text }
        assertEquals(listOf("ongeveer", "gelijk", "vandaag", "loopt", "nog", "niets", "opgeschreven", "van", "Garmin", "wacht", "op", "geen", "gegevens", "niet", "volledig"), tokens)
    }

    // ---- the words of an open day (design 8, ADR 0022 section 10) ----

    @Test
    fun `a low day says what was logged and offers to confirm`() {
        val v = assertNotNull(log("2026-12-07"))
        assertEquals(listOf("Je schreef 1.300${NB}kcal op. Dat lijkt weinig voor een hele dag, dus deze dag telt niet mee."), v.lines)
        assertEquals("Ik heb alles ingevuld", v.button)
        assertEquals(LogSend.COMPLETE, v.sends)
        assertNull(v.phase)
        assertFalse(v.busy)
        assertEquals(listOf("You logged 1,300${NB}kcal. That looks low for a whole day, so this day doesn't count."), log("2026-12-07", lang = Lang.EN)?.lines)
        assertEquals("I logged everything", log("2026-12-07", lang = Lang.EN)?.button)
    }

    @Test
    fun `a marked day says so and offers to confirm`() {
        val v = assertNotNull(log("2026-12-03"))
        assertEquals(listOf("Je gaf aan dat je niet alles hebt ingevuld, dus deze dag telt niet mee."), v.lines)
        assertEquals("Ik heb alles ingevuld", v.button)
        assertEquals(LogSend.COMPLETE, v.sends)
    }

    @Test
    fun `a confirmed day says so and offers to take it back`() {
        val v = assertNotNull(log("2026-12-08"))
        assertEquals(listOf("Je gaf aan dat alles erin staat."), v.lines)
        assertEquals("Er ontbreekt nog iets", v.button)
        assertEquals(LogSend.INCOMPLETE, v.sends)
        assertEquals("Something is missing", log("2026-12-08", lang = Lang.EN)?.button)
    }

    @Test
    fun `a failed save adds its line under the reason and the button says Opnieuw`() {
        val v = assertNotNull(log("2026-12-07", saving("2026-12-07", LogPhase.SAVE_FAILED)))
        assertEquals(2, v.lines.size)
        assertTrue(v.lines[0].startsWith("Je schreef"), "the reason stays")
        assertEquals("Niet opgeslagen.", v.lines[1])
        assertEquals("Opnieuw", v.button)
        assertFalse(v.busy)
        assertEquals("Retry", log("2026-12-07", saving("2026-12-07", LogPhase.SAVE_FAILED), Lang.EN)?.button)
    }

    @Test
    fun `a failed read says only that it was saved`() {
        val v = assertNotNull(log("2026-12-07", saving("2026-12-07", LogPhase.READ_FAILED)))
        assertEquals(listOf("Opgeslagen, maar de cijfers zijn nog niet bijgewerkt."), v.lines)
        assertEquals("Opnieuw", v.button)
        assertFalse(v.lines.any { it.contains("Niet opgeslagen") }, "a 204 with a failed read never says Niet opgeslagen")
    }

    @Test
    fun `while a save or its read runs every button of the section is busy and keeps its words`() {
        for (phase in listOf(LogPhase.SAVING, LogPhase.READING)) {
            val s = saving("2026-12-07", phase)
            val mine = assertNotNull(log("2026-12-07", s))
            val other = assertNotNull(log("2026-12-08", s))
            assertTrue(mine.busy && other.busy, "$phase: the button of another open day is busy too")
            assertEquals("Ik heb alles ingevuld", mine.button, "the same words while it is busy")
            assertEquals("Er ontbreekt nog iets", other.button)
            assertEquals(listOf("Je gaf aan dat alles erin staat."), other.lines, "the other day shows its own line")
        }
    }

    @Test
    fun `a failure of one day is not shown on another and does not make it busy`() {
        val s = saving("2026-12-07", LogPhase.SAVE_FAILED)
        val other = assertNotNull(log("2026-12-08", s))
        assertEquals(listOf("Je gaf aan dat alles erin staat."), other.lines)
        assertEquals("Er ontbreekt nog iets", other.button)
        assertFalse(other.busy)
        assertNull(other.phase)
    }

    // ---- the phases (design 8 tables) ----

    @Test
    fun `a tap while a save or its read runs does nothing`() {
        assertNull(BurnedLog.tap(saving("2026-12-07", LogPhase.SAVING), "2026-12-07", LogSend.COMPLETE))
        assertNull(BurnedLog.tap(saving("2026-12-07", LogPhase.READING), "2026-12-08", LogSend.INCOMPLETE), "the other day's button is busy too")
    }

    @Test
    fun `a tap from idle saves and the same tap after a failed save sends the same`() {
        val first = assertNotNull(BurnedLog.tap(null, "2026-12-07", LogSend.COMPLETE))
        assertEquals(saving("2026-12-07", LogPhase.SAVING), first.next)
        assertTrue(first.put)
        val again = assertNotNull(BurnedLog.tap(saving("2026-12-07", LogPhase.SAVE_FAILED), "2026-12-07", LogSend.COMPLETE))
        assertEquals(saving("2026-12-07", LogPhase.SAVING), again.next)
        assertTrue(again.put, "the same PUT")
    }

    @Test
    fun `a tap after a failed read reads and sends nothing`() {
        val t = assertNotNull(BurnedLog.tap(saving("2026-12-07", LogPhase.READ_FAILED), "2026-12-07", LogSend.COMPLETE))
        assertEquals(saving("2026-12-07", LogPhase.READING), t.next)
        assertFalse(t.put, "READING, no PUT")
    }

    @Test
    fun `a tap on another day after a failure saves that day and the failure is gone`() {
        for (phase in listOf(LogPhase.SAVE_FAILED, LogPhase.READ_FAILED)) {
            val t = assertNotNull(BurnedLog.tap(saving("2026-12-07", phase), "2026-12-08", LogSend.INCOMPLETE))
            assertEquals(saving("2026-12-08", LogPhase.SAVING, LogSend.INCOMPLETE), t.next, "$phase")
            assertTrue(t.put)
        }
    }

    @Test
    fun `a read that lands ends reading and a failed read but not a save under way`() {
        assertNull(BurnedLog.afterLanding(saving("2026-12-07", LogPhase.READING), said))
        assertNull(BurnedLog.afterLanding(saving("2026-12-07", LogPhase.READ_FAILED), said))
        val saving = saving("2026-12-07", LogPhase.SAVING)
        assertEquals(saving, BurnedLog.afterLanding(saving, said), "sent before the 204: not applied to the phase")
    }

    @Test
    fun `a failed save ends only when the answer already says what was sent`() {
        val failed = saving("2026-12-07", LogPhase.SAVE_FAILED, LogSend.COMPLETE)
        assertEquals(failed, BurnedLog.afterLanding(failed, said), "12-07 is still LOW: it stays")
        val confirmed = said.copy(days = said.days.map { if (it.date == "2026-12-07") it.copy(logStatus = LogStatus.CONFIRMED) else it })
        assertNull(BurnedLog.afterLanding(failed, confirmed))
        val takeBack = saving("2026-12-08", LogPhase.SAVE_FAILED, LogSend.INCOMPLETE)
        assertEquals(takeBack, BurnedLog.afterLanding(takeBack, said), "12-08 is still CONFIRMED")
        val marked = said.copy(days = said.days.map { if (it.date == "2026-12-08") it.copy(logStatus = LogStatus.MARKED) else it })
        assertNull(BurnedLog.afterLanding(takeBack, marked))
    }

    @Test
    fun `a failed save of a day without a line any more ends for good and does not come back with the line`() {
        val failed = saving("2026-12-07", LogPhase.SAVE_FAILED, LogSend.COMPLETE)
        fun with(f: (dev.opencoach.mobile.api.TargetHistoryDay) -> dev.opencoach.mobile.api.TargetHistoryDay) =
            said.copy(days = said.days.map { if (it.date == "2026-12-07") f(it) else it })
        // The day is ENOUGH, has no status, or is gone from the answer: the failure ends.
        val enough = BurnedLog.afterLanding(failed, with { it.copy(logStatus = LogStatus.ENOUGH) })
        assertNull(enough)
        assertNull(BurnedLog.afterLanding(failed, with { it.copy(logStatus = null) }))
        assertNull(BurnedLog.afterLanding(failed, said.copy(days = said.days.filter { it.date != "2026-12-07" })))
        // The day is today (the last day of the answer): no line, the failure ends.
        assertNull(BurnedLog.afterLanding(failed, said.copy(days = said.days.filter { it.date <= "2026-12-07" })))
        // Later the day has its line again: the saving is null, nothing shows "Niet opgeslagen." again.
        assertNull(BurnedLog.afterLanding(enough, said))
        // The other phases do not follow this rule: SAVING stays, READING ends as always.
        val saving = saving("2026-12-07", LogPhase.SAVING)
        assertEquals(saving, BurnedLog.afterLanding(saving, with { it.copy(logStatus = LogStatus.ENOUGH) }))
        assertNull(BurnedLog.afterLanding(saving("2026-12-07", LogPhase.READING), with { it.copy(logStatus = LogStatus.ENOUGH) }))
    }

    @Test
    fun `closing a day or changing the week ends a failure and not a save that runs`() {
        val failed = saving("2026-12-07", LogPhase.SAVE_FAILED)
        assertNull(BurnedLog.afterClosing(failed, "2026-12-07"))
        assertEquals(failed, BurnedLog.afterClosing(failed, "2026-12-08"), "another day's closing leaves it")
        assertNull(BurnedLog.afterWeekChange(failed))
        assertNull(BurnedLog.afterWeekChange(saving("2026-12-07", LogPhase.READ_FAILED)))
        for (phase in listOf(LogPhase.SAVING, LogPhase.READING)) {
            val s = saving("2026-12-07", phase)
            assertEquals(s, BurnedLog.afterClosing(s, "2026-12-07"), "$phase goes on when the day is closed")
            assertEquals(s, BurnedLog.afterWeekChange(s), "$phase goes on when the week changes")
        }
    }

    @Test
    fun `the answers of the PUT and of the read move only the saving they belong to`() {
        val mine = saving("2026-12-07", LogPhase.SAVING)
        assertEquals(LogPhase.READING, BurnedLog.stored(mine, mine)?.phase)
        assertEquals(LogPhase.SAVE_FAILED, BurnedLog.saveFailed(mine, mine)?.phase)
        assertNull(BurnedLog.stored(null, mine), "dropped meanwhile: stays dropped")
        assertNull(BurnedLog.saveFailed(null, mine))
        val other = saving("2026-12-08", LogPhase.SAVING)
        assertEquals(other, BurnedLog.stored(other, mine), "replaced meanwhile: untouched")
        val reading = saving("2026-12-07", LogPhase.READING)
        assertEquals(LogPhase.READ_FAILED, BurnedLog.readFailed(reading, reading)?.phase)
        assertNull(BurnedLog.readFailed(null, reading))
        val landed: LogSaving? = null
        assertEquals(landed, BurnedLog.readFailed(landed, reading), "the read landed through another read: nothing to fail")
    }

    // ---- focus (design 8 table, last row) ----

    @Test
    fun `focus on a button that is gone goes to the row of its day else to the heading`() {
        val stay = Burned.dayView(Lang.NL, day("2026-12-07"), false, 1.0)
        assertEquals(LogFocus.BUTTON, BurnedLog.focusAfter(stay))
        val lostLine = Burned.dayView(Lang.NL, day("2026-12-07").copy(logStatus = LogStatus.ENOUGH), false, 1.0)
        assertEquals(LogFocus.ROW, BurnedLog.focusAfter(lostLine), "it still has a burned value: its row")
        val gone = Burned.dayView(Lang.NL, day("2026-12-04").copy(logStatus = LogStatus.ENOUGH), false, 1.0)
        assertEquals(LogFocus.HEADING, BurnedLog.focusAfter(gone), "nothing to open any more: the heading")
        assertEquals(LogFocus.HEADING, BurnedLog.focusAfter(null), "the day left the answer")
        val nowToday = Burned.dayView(Lang.NL, day("2026-12-07"), true, 1.0)
        assertEquals(LogFocus.ROW, BurnedLog.focusAfter(nowToday), "the day is now today: no line, but burned")
    }
}
