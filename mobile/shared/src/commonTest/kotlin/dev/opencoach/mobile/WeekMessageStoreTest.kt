package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.settings.PlanningKept
import dev.opencoach.mobile.state.FunctionsResult
import dev.opencoach.mobile.state.FunctionsStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.state.PlanningTapState
import dev.opencoach.mobile.state.WeekSlot
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.text.PlanningLine
import dev.opencoach.mobile.text.PlanningRules
import dev.opencoach.mobile.text.TextFit
import dev.opencoach.mobile.text.TodayBlock
import dev.opencoach.mobile.text.TodayLayout
import dev.opencoach.mobile.text.TodayTier
import dev.opencoach.mobile.text.WeekMessageRules
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * ADR 0051 step 2, the parts around the message flow: the three new calls (what they send), the store's slots and reads (H22), the "Weer sturen" save
 * of the functions store, the place of the message among the blocks of Vandaag and the step-1 leftover (the plain space of "rond 18:00" at large text).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WeekMessageStoreTest {
    private val sunday = "2027-01-10"
    private val ax = "${Char(0xA0)}"

    private fun decode(json: String): WeekResponse = ApiJson.decodeFromString(WeekResponse.serializer(), json)

    // ---- the calls ----

    @Test
    fun `skip and looked are bodiless writes with the app origin and reopen sends the answer the line showed`() = runTest {
        val server = PlanServer { m, p, _, _ ->
            when {
                p.endsWith("/skip") || p.endsWith("/looked") -> Answer(204, "")
                p.endsWith("/reopen") -> Answer(body = Fixtures.adr51WeekMessageOpen)
                else -> Answer(404, problem("NOT_IN_TEST"))
            }.also { check(m != "GET") }
        }
        val api = server.api(this)
        api.skipPlan(412)
        api.lookedAtPlan(412)
        api.reopenPlan(412, "SKIPPED")
        advanceUntilIdle()
        assertEquals(listOf("POST /api/week/plans/412/skip", "PUT /api/week/plans/412/looked", "POST /api/week/plans/412/reopen"), server.seen.map { it.toString() })
        assertTrue(server.seen.all { it.origin == "app://garmincoach" }, "a write carries the Origin the server asks for (ADR 0002)")
        assertEquals("""{"answer":"SKIPPED"}""", server.seen.last().body)
    }

    // ---- the store ----

    private fun TestScope.store(server: PlanServer) = PlanStore(this, server.api(this), today = { sunday }, language = { "nl" })

    @Test
    fun `an answer for a week not read yet is stored as the week it names by the date and not in the selected slot`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(404, problem("NOT_IN_TEST")) }
        val s = store(server)
        val open = decode(Fixtures.adr51WeekMessageOpen)
        assertEquals(PlanText.nextWeekId(sunday), open.week, "the fixture is next week's")
        assertEquals(WeekSlot.THIS, s.selected.value)
        s.apply(open)
        assertIs<LoadState.Data<WeekResponse>>(s.loader(WeekSlot.NEXT).state.value)
        assertFalse(s.loader(WeekSlot.THIS).state.value is LoadState.Data<*>, "this week's slot did not take next week's answer")
    }

    @Test
    fun `the pull reads both weeks and a failed read keeps what is shown`() = runTest {
        var failing = false
        val thisWeek = decode(Fixtures.adr51WeekMessageNone)
        val nextWeek = decode(Fixtures.adr51WeekMessageOpen)
        val server = PlanServer { _, p, q, _ ->
            when {
                failing -> Answer(500, problem("BOOM"))
                p == "/api/week" && q.contains(nextWeek.week) -> Answer(body = Fixtures.adr51WeekMessageOpen)
                p == "/api/week" -> Answer(body = Fixtures.adr51WeekMessageNone)
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
        val s = store(server)
        s.reloadWeeksKeeping()
        advanceUntilIdle()
        assertEquals(2, server.count("GET /api/week"), "both weeks, the message is on either")
        assertEquals(thisWeek.week, (s.loader(WeekSlot.THIS).state.value as LoadState.Data).value.week)
        failing = true
        s.reloadWeeksKeeping()
        advanceUntilIdle()
        assertEquals(nextWeek.week, (s.loader(WeekSlot.NEXT).state.value as LoadState.Data).value.week, "a failed pull keeps the message, no error in its place")
    }

    @Test
    fun `reading both weeks says whether both landed`() = runTest {
        var failing = false
        val server = PlanServer { _, p, _, _ -> if (failing || p != "/api/week") Answer(500, problem("BOOM")) else Answer(body = Fixtures.adr51WeekMessageNone) }
        val s = store(server)
        assertTrue(s.readWeeks())
        failing = true
        assertFalse(s.readWeeks(), "a failed re-read is not a true state: the flow shows Opnieuw")
        assertIs<LoadState.Data<WeekResponse>>(s.loader(WeekSlot.THIS).state.value, "and what stood is kept")
    }

    // ---- the functions store: "Weer sturen" ----

    private class Rig(val scope: TestScope, val server: PlanServer) {
        val store = FunctionsStore(scope, server.api(scope), todayDate = { "2027-01-10" }, kept = PlanningKept(InMemoryStore()))
    }

    private fun TestScope.rig(putStatus: () -> Int): Rig {
        val server = PlanServer { m, p, _, _ ->
            when {
                m == "GET" && p == "/api/functions" -> Answer(body = Fixtures.adr51FunctionsPlanningPaused)
                m == "PUT" && p == "/api/functions/planning" -> if (putStatus() == 200) Answer(body = Fixtures.adr51FunctionsPlanningYes) else Answer(500, problem("BOOM"))
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
        return Rig(this, server)
    }

    @Test
    fun `Weer sturen saves planning on and the done line is the resumed one`() = runTest {
        val r = rig { 200 }
        r.store.onForeground()
        advanceUntilIdle()
        assertEquals(true, r.store.live.value?.view?.planning?.paused)
        r.store.savePlanning(true, viaSwitch = true, resume = true)
        advanceUntilIdle()
        val tap = assertNotNull(r.store.planningTap.value)
        assertEquals(PlanningTapState.DONE, tap.state)
        assertEquals(PlanningLine.RESUMED, tap.line)
        assertEquals(listOf("""{"on":true}"""), r.server.seen.filter { it.method == "PUT" }.map { it.body })
    }

    @Test
    fun `a failed Weer sturen is retried as Weer sturen and the pause line stays`() = runTest {
        var status = 500
        val r = rig { status }
        r.store.onForeground()
        advanceUntilIdle()
        r.store.savePlanning(true, viaSwitch = true, resume = true)
        advanceUntilIdle()
        assertEquals(PlanningTapState.FAILED, r.store.planningTap.value?.state)
        assertEquals(true, r.store.live.value?.view?.planning?.paused, "nothing was saved: still paused")
        val failed = r.store.result.value
        assertIs<FunctionsResult.PlanningFailed>(failed)
        assertTrue(failed.resume)
        status = 200
        r.store.retry()
        advanceUntilIdle()
        assertEquals(PlanningLine.RESUMED, r.store.planningTap.value?.line)
    }

    @Test
    fun `Weer sturen on a Sunday before 18 00 says tonight and any other day says the resumed line`() = runTest {
        val yesToday = Fixtures.adr51FunctionsPlanningYes.replace("\"nextOn\" : \"2026-12-06\"", "\"nextOn\" : \"$sunday\"")
        assertTrue(yesToday != Fixtures.adr51FunctionsPlanningYes, "the copy names today as the next proposal day")
        for ((answer, line) in listOf(yesToday to PlanningLine.TONIGHT, Fixtures.adr51FunctionsPlanningYes to PlanningLine.RESUMED)) {
            val server = PlanServer { m, p, _, _ ->
                when {
                    m == "GET" && p == "/api/functions" -> Answer(body = Fixtures.adr51FunctionsPlanningPaused)
                    m == "PUT" && p == "/api/functions/planning" -> Answer(body = answer)
                    else -> Answer(404, problem("NOT_IN_TEST"))
                }
            }
            val store = FunctionsStore(this, server.api(this), todayDate = { sunday }, kept = PlanningKept(InMemoryStore()))
            store.onForeground()
            advanceUntilIdle()
            store.savePlanning(true, viaSwitch = true, resume = true)
            advanceUntilIdle()
            assertEquals(line, store.planningTap.value?.line)
        }
    }

    // ---- the flow with the functions store: Nooit meer sturen, Zet terug, the demo server ----

    private class FlowRig(val scope: TestScope, var put: () -> Answer, var reopen: () -> Answer) {
        /** What the server serves for both weeks; with help switched off it is no message (ADR 0051 section 8.3). */
        var week = Fixtures.adr51WeekMessageSkipped
        val server = PlanServer { m, p, _, _ ->
            when {
                m == "GET" && p == "/api/functions" -> Answer(body = Fixtures.adr51FunctionsPlanningYes)
                m == "PUT" && p == "/api/functions/planning" -> put()
                m == "GET" && p == "/api/week" -> Answer(body = week)
                m == "POST" && p.endsWith("/reopen") -> reopen()
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
        val plan = PlanStore(scope, server.api(scope), today = { "2027-01-10" }, language = { "nl" })
        val fs = FunctionsStore(scope, server.api(scope), todayDate = { "2027-01-10" }, kept = PlanningKept(InMemoryStore()))
        val flow = plan.messageFlow { fs }
    }

    private fun TestScope.flowRig(put: () -> Answer = { Answer(body = Fixtures.adr51FunctionsPlanningYes) }, reopen: () -> Answer = { Answer(409, problem("UNDO_OVER")) }): FlowRig {
        val r = FlowRig(this, put, reopen)
        r.fs.onForeground(); r.plan.reload(); advanceUntilIdle()
        r.flow.frontRead(hard = false); advanceUntilIdle()
        return r
    }

    @Test
    fun `Nooit meer sturen and Zet terug put the focus on the line and the refused undo stays refused through both`() = runTest {
        val r = flowRig()
        assertEquals(dev.opencoach.mobile.text.MessageFace.SKIPPED, r.flow.stand.value?.face)
        r.flow.undo(); advanceUntilIdle()
        assertTrue(r.flow.stand.value?.undoOver == true)
        r.week = Fixtures.adr51WeekMessageNone
        r.flow.stop(); advanceUntilIdle()
        assertTrue(r.flow.stand.value?.stopped == true)
        assertEquals(dev.opencoach.mobile.state.MessageFocus.LINE, r.flow.stand.value?.focus, "after Nooit meer sturen the focus is on the line, not on Zet terug")
        assertTrue(r.flow.stand.value?.undoOver == true, "the refusal is kept while the line says Nooit meer sturen")
        val swapsAfterStop = r.flow.stand.value?.swaps ?: 0
        assertTrue(swapsAfterStop > 0, "the control that took its place rests (swaps rise)")
        r.week = Fixtures.adr51WeekMessageSkipped
        r.flow.back(); advanceUntilIdle()
        assertTrue(r.flow.stand.value?.stopped == false)
        assertEquals(dev.opencoach.mobile.state.MessageFocus.LINE, r.flow.stand.value?.focus)
        assertTrue(r.flow.stand.value?.undoOver == true, "after Zet terug the refused undo link is still gone")
        assertTrue((r.flow.stand.value?.swaps ?: 0) > swapsAfterStop, "Toch bekijken replaces Zet terug: that swap rests too")
    }

    @Test
    fun `a demo server refusing the answer gives the demo line with nothing to repeat`() = runTest {
        val r = flowRig(put = { Answer(403, problem("DEMO_READ_ONLY")) })
        r.flow.stop(); advanceUntilIdle()
        val call = r.flow.stand.value?.call
        assertTrue(call?.failed == true && call.demo, "the planning write was refused by the demo server")
        val puts = r.server.seen.count { it.method == "PUT" }
        r.flow.retry(); advanceUntilIdle()
        assertEquals(puts, r.server.seen.count { it.method == "PUT" }, "no Opnieuw on a demo server: nothing is sent again")
        val d = flowRig(reopen = { Answer(403, problem("DEMO_READ_ONLY")) })
        d.flow.undo(); advanceUntilIdle()
        assertTrue(d.flow.stand.value?.call?.demo == true, "a refused plan write says the same")
    }

    @Test
    fun `the answer of another tap from Functies is not taken for this card's`() = runTest {
        val r = flowRig()
        r.server.latency = { if (it == "/api/functions/planning") 100 else 0 }
        r.flow.stop()
        runCurrent()   // the card's own save is on its way
        r.fs.savePlanning(true, viaSwitch = true)   // the person switches it on in Functies at once: the newest tap wins there
        advanceUntilIdle()
        assertTrue(r.flow.stand.value?.call?.failed == true && r.flow.stand.value?.stopped == false, "not saved as asked here: Opnieuw")
    }

    // ---- a failed soft read keeps data only when it was answered on the same local day ----

    private val dayMs = 86_400_000L

    private fun TestScope.clocked(server: PlanServer, clock: () -> Long) =
        PlanStore(this, server.api(this), today = { sunday }, language = { "nl" }, nowMs = clock, dayOf = { it.floorDiv(dayMs) })

    @Test
    fun `a failed soft read of the weeks keeps the data of the same local day and shows the error of another day`() = runTest {
        for (laterMs in listOf(60_000L, dayMs)) {
            var failing = false
            var now = 10 * dayMs + 3_600_000L
            val server = PlanServer { _, p, _, _ -> if (failing) Answer(500, problem("BOOM")) else if (p == "/api/week") Answer(body = Fixtures.adr51WeekMessageOpen) else Answer(404, problem("X")) }
            val s = clocked(server) { now }
            s.reloadIfStale(); advanceUntilIdle()
            failing = true
            now += laterMs
            s.reloadIfStale(); advanceUntilIdle()
            val kept = s.loader(WeekSlot.NEXT).state.value is LoadState.Data
            assertEquals(laterMs < dayMs, kept, "after ${laterMs / 1000} s: the week is kept only when answered on the same day")
            if (!kept) assertIs<LoadState.Error>(s.loader(WeekSlot.NEXT).state.value)
        }
    }

    @Test
    fun `the pull of Vandaag keeps the same day's weeks on a failed read and not another day's`() = runTest {
        for (laterMs in listOf(60_000L, dayMs)) {
            var failing = false
            var now = 10 * dayMs + 3_600_000L
            val server = PlanServer { _, p, _, _ -> if (failing) Answer(500, problem("BOOM")) else if (p == "/api/week") Answer(body = Fixtures.adr51WeekMessageOpen) else Answer(404, problem("X")) }
            val s = clocked(server) { now }
            s.reloadWeeksKeeping(); advanceUntilIdle()
            failing = true
            now += laterMs
            s.reloadWeeksKeeping(); advanceUntilIdle()
            assertEquals(laterMs < dayMs, s.loader(WeekSlot.THIS).state.value is LoadState.Data, "pull after ${laterMs / 1000} s")
        }
    }

    @Test
    fun `the weeks' own hard read is an error on a failure`() = runTest {
        var failing = false
        val server = PlanServer { _, p, _, _ -> if (failing) Answer(500, problem("BOOM")) else if (p == "/api/week") Answer(body = Fixtures.adr51WeekMessageOpen) else Answer(404, problem("X")) }
        val s = store(server)
        s.reload(); advanceUntilIdle()
        failing = true
        s.reload(); advanceUntilIdle()
        assertIs<LoadState.Error>(s.loader(WeekSlot.THIS).state.value, "Week's own pull and its Opnieuw stay hard reads with their error")
    }

    // ---- the place of the message ----

    @Test
    fun `the evening note gives way to a message only on a Sunday by the local day and never by the card's place`() {
        assertTrue(WeekMessageRules.noteGivesWay(messageStands = true, today = sunday))
        assertFalse(WeekMessageRules.noteGivesWay(messageStands = true, today = "2027-01-11"), "Monday's card does not hide the note")
        assertFalse(WeekMessageRules.noteGivesWay(messageStands = false, today = sunday), "no message, the note shows")
        assertFalse(WeekMessageRules.noteGivesWay(messageStands = true, today = ""), "no date, no Sunday")
    }

    @Test
    fun `the message stands under the verdict on a phone and heads the right column on wide`() {
        val col = TodayLayout.column(goalOrder = true, checkinFirst = false, message = true)
        assertEquals(listOf(TodayBlock.HERO, TodayBlock.MESSAGE), col.take(2))
        assertEquals(listOf(TodayBlock.HERO, TodayBlock.CHECKIN, TodayBlock.MESSAGE), TodayLayout.column(true, true, message = true).take(3))
        assertEquals(listOf(TodayBlock.HERO, TodayBlock.CHECKIN, TodayBlock.MESSAGE), TodayLayout.column(true, false, large = true, message = true).take(3), "large text: the check-in moves up, the message follows it")
        assertFalse(TodayBlock.MESSAGE in TodayLayout.column(true, false), "no message, no block")
        val (left, right) = TodayLayout.wide(checkinFirst = false, message = true)
        assertEquals(TodayBlock.MESSAGE, right.first())
        assertFalse(TodayBlock.MESSAGE in left, "the left column does not move")
        assertEquals(TodayLayout.spoken(TodayTier.WIDE, true, false, message = true), left + right)
    }

    // ---- step-1 leftover: "rond 18:00" ----

    @Test
    fun `rond 18 00 is one unit for the layer that binds numbers at large text`() {
        fun units(s: String) = TextFit.numberUnits(s).map { s.substring(it.start, it.end) }
        assertTrue("rond 18:00" in units("Ik stuur je voorstel zondag rond 18:00 uur."), units("Ik stuur je voorstel zondag rond 18:00 uur.").toString())
        assertTrue("around 18:00" in units("I send it around 18:00."))
    }

    @Test
    fun `the plain line keeps the ordinary space and the default line glues the time`() {
        val glued = PlanningRules.cardLine(PlanningLine.TONIGHT, Lang.NL)
        val plain = PlanningRules.cardLine(PlanningLine.TONIGHT, Lang.NL, plain = true)
        assertTrue(glued.contains("rond${ax}18:00"), glued)
        assertTrue(plain.contains("rond 18:00"), plain)
        assertFalse(plain.contains(ax))
        assertEquals(glued.replace(ax, " "), plain)
        assertTrue(PlanningRules.switchLine(PlanningLine.SUNDAY, Lang.EN, plain = true).contains("around 18:00"))
        assertEquals("rond 18:00", PlanningRules.glueTime("rond 18:00", plain = true))
        assertEquals("rond${ax}18:00", PlanningRules.glueTime("rond 18:00"))
    }
}
