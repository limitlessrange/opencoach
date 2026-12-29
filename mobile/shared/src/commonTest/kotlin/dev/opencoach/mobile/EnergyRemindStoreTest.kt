package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.NotificationSettings
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.state.FocusRule
import dev.opencoach.mobile.state.RemindFocus
import dev.opencoach.mobile.state.RemindHolder
import dev.opencoach.mobile.state.RemindMove
import dev.opencoach.mobile.text.BatteryRemind
import dev.opencoach.mobile.text.Remind
import dev.opencoach.mobile.text.RemindPlan
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0035 section 11.12 (the reminder question in the card, a table of states) and section 11.13 (`?check=1`, one flag per tap) in the day store.
 * A fake server answers; its log is what the app sent. The decisions themselves are `BatteryRemindTest`; here is what the store does with them in time.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EnergyRemindStoreTest {
    private class Server(val scope: TestScope, answers: Map<String, Pair<Int, String>>) {
        val answers = answers.toMutableMap()
        val queue = mutableMapOf<String, MutableList<Pair<Int, String>>>()
        val delays = mutableMapOf<String, Long>()
        val delayQueue = mutableMapOf<String, MutableList<Long>>()
        val log = ConcurrentLog<String>()
        /** Requests of these lines end out of time (the engine's own clock is not the test's: the limit itself is asserted from the request's capability). */
        val timeouts = mutableSetOf<String>()
        /** Of every `GET /api/energy/day`, in order: did it carry `questions=new`. */
        val asks = ConcurrentLog<Boolean>()

        fun api() = OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += "$line ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                    if (line == "GET /api/energy/day") asks += (req.url.parameters["questions"] == "new")
                    val wait = this@Server.delayQueue[line]?.removeFirstOrNull() ?: this@Server.delays[line]
                    val hit = this@Server.queue[line]?.removeFirstOrNull() ?: this@Server.answers[line] ?: (200 to "{}")
                    if (wait != null) delay(wait)
                    if (line in this@Server.timeouts) throw io.ktor.client.plugins.HttpRequestTimeoutException(req.url.toString(), 15_000L)
                    respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )

        fun count(prefix: String) = log.toList().count { it.startsWith(prefix) }
    }

    private class Rig(val store: EnergyDayStore, val server: Server, val adopted: MutableList<NotificationSettings>)

    private val dayLine = "GET /api/energy/day"
    private val putLine = "PUT /api/notifications/day-check"
    private val yes = """$putLine {"on":true}"""
    private val no = """$putLine {"on":false}"""

    private fun TestScope.rig(day: String = Fixtures.adr35BatteryAskNew, poll: Boolean = true, answer: String = Fixtures.adr35NotificationsDayCheckOn): Rig {
        val server = Server(this, mapOf(dayLine to (200 to day), putLine to (200 to answer)))
        val adopted = mutableListOf<NotificationSettings>()
        return Rig(EnergyDayStore(this, server.api(), null, poll, nowMs = { 1_796_651_400_000L }, hourOf = { 20 }, onDayCheckAnswered = { adopted += it }), server, adopted)
    }

    /** The day is read and nothing else runs (the page is not on show: no poll). */
    private fun TestScope.loaded(day: String = Fixtures.adr35BatteryAskNew, poll: Boolean = true, answer: String = Fixtures.adr35NotificationsDayCheckOn): Rig {
        val r = rig(day, poll, answer)
        r.store.load()
        advanceUntilIdle()
        return r
    }

    /** The page on show: one read, no timer run to its end (the poll would never be idle); the test hides the page again at its end. */
    private fun TestScope.shown(day: String = Fixtures.adr35BatteryAskNew, answer: String = Fixtures.adr35NotificationsDayCheckOn): Rig {
        val r = rig(day, true, answer)
        r.store.setVisible(true)
        advanceTimeBy(500)
        runCurrent()
        return r
    }

    private fun TestScope.settle(ms: Long = 500) {
        advanceTimeBy(ms)
        runCurrent()
    }

    private fun Rig.plan() = BatteryRemind.plan(store.remind.value, store.day.value?.askReminderAt, store.yesterday, cardDrawn = true)

    private val dropped = Fixtures.adr35BatteryAskNew.replace("\"askReminderAt\" : \"20:00\"", "\"askReminderAt\" : null")

    // ---- the table of section 11.12 ----

    @Test
    fun `the question is there while the day carries the field and an old server has none`() = runTest {
        val r = loaded()
        assertEquals(Remind.Open, r.store.remind.value)
        assertEquals(RemindPlan.Question("20:00", null, false), r.plan())
        val old = loaded(Fixtures.adr35BatteryDayNew)
        assertNull(old.plan(), "a server without the field looks as before")
        old.store.answerReminder(true)
        advanceUntilIdle()
        assertEquals(0, old.server.count(putLine), "nothing to answer, nothing sent")
        assertEquals(Remind.Open, old.store.remind.value)
    }

    @Test
    fun `a yes is busy on its way and then the line with the time of the answer and focus goes to it`() = runTest {
        val r = shown()
        r.server.delays[putLine] = 1_000
        r.store.answerReminder(true)
        assertEquals(Remind.Busy(true, "20:00"), r.store.remind.value)
        assertEquals(RemindPlan.Question("20:00", true, false), r.plan(), "both verbs are announced as disabled while it is on its way")
        settle(1_100)
        assertEquals(listOf(yes), r.server.log.filter { it.startsWith("PUT") })
        assertEquals(Remind.On("20:00"), r.store.remind.value)
        assertEquals(RemindPlan.Line("20:00"), r.plan())
        assertEquals(RemindFocus.LINE, r.store.remindFocus.value?.target)
        assertEquals(1, r.adopted.size, "the notification store has the 200")
        r.store.setVisible(false)
    }

    @Test
    fun `a no takes the block away and focus goes to Wat is dit directly above it and not to the heading`() = runTest {
        val r = shown()
        val before = r.store.headingFocus.value
        r.store.answerReminder(false)
        settle()
        assertEquals(listOf(no), r.server.log.filter { it.startsWith("PUT") })
        assertEquals(Remind.Done, r.store.remind.value)
        assertNull(r.plan())
        assertEquals(before, r.store.headingFocus.value, "the heading can be a screen away: nothing scrolls to it")
        assertEquals(RemindFocus.WHAT, r.store.remindFocus.value?.target)
        assertEquals(RemindMove.AFTER_ANSWER, r.store.remindFocus.value?.move)
        r.store.setVisible(false)
    }

    @Test
    fun `a yes without a device opens Meldingen and coming back shows no line`() = runTest {
        val r = shown(answer = Fixtures.adr35NotificationsDayCheckOnNoDevice)
        assertEquals(0, r.store.openMeldingen.value)
        r.store.answerReminder(true)
        settle()
        assertEquals(1, r.store.openMeldingen.value)
        assertEquals(Remind.Done, r.store.remind.value)
        assertNull(r.plan(), "the line would not be true yet")
        assertEquals(false, r.adopted.single().reachesDevice)
        r.store.setVisible(false)
    }

    @Test
    fun `an answer that lands while the page is not on show moves nothing`() = runTest {
        val r = loaded(answer = Fixtures.adr35NotificationsDayCheckOnNoDevice)
        r.store.answerReminder(true)
        advanceUntilIdle()
        assertEquals(0, r.store.openMeldingen.value, "no page opens under a person who is elsewhere")
        assertEquals(Remind.Done, r.store.remind.value)
        val on = loaded()
        on.store.answerReminder(true)
        advanceUntilIdle()
        assertEquals(Remind.On("20:00"), on.store.remind.value)
        assertNull(on.store.remindFocus.value)
    }

    @Test
    fun `a failed answer says not saved sends no read and Opnieuw sends the same answer`() = runTest {
        for (said in listOf(true, false)) {
            val r = loaded()
            r.server.queue[putLine] = mutableListOf(500 to "{}")
            val reads = r.server.count(dayLine)
            r.store.answerReminder(said)
            advanceUntilIdle()
            assertEquals(Remind.Failed(said), r.store.remind.value)
            assertEquals(RemindPlan.Question("20:00", null, true), r.plan())
            assertEquals(reads, r.server.count(dayLine), "a failed PUT reads nothing")
            assertEquals(0, r.adopted.size)
            r.store.retryReminder()
            assertEquals(Remind.Busy(said, "20:00"), r.store.remind.value)
            advanceUntilIdle()
            val puts = r.server.log.filter { it.startsWith("PUT") }
            assertEquals(2, puts.size)
            assertEquals(puts[0], puts[1], "the same answer again")
            assertEquals(if (said) Remind.On("20:00") else Remind.Done, r.store.remind.value)
        }
    }

    @Test
    fun `an answer that lands while the check is open moves no focus out of it`() = runTest {
        for (said in listOf(true, false)) {
            val r = shown()
            r.server.delays[putLine] = 1_000
            val heading = r.store.headingFocus.value
            r.store.answerReminder(said)
            r.store.openFlow(0)
            settle(1_100)
            assertEquals(if (said) Remind.On("20:00") else Remind.Done, r.store.remind.value, "the answer is in")
            assertNull(r.store.remindFocus.value, "focus stays on the statement")
            assertEquals(heading, r.store.headingFocus.value, "and does not go to the heading")
            assertNotNull(r.store.checkFlow.value, "the check stays open")
            r.store.setVisible(false)
        }
    }

    @Test
    fun `a failed answer puts focus back on its own verb when Opnieuw is tapped`() = runTest {
        val r = shown()
        r.server.queue[putLine] = mutableListOf(500 to "{}")
        r.store.answerReminder(false)
        settle()
        r.store.retryReminder()
        assertEquals(RemindFocus.NO, r.store.remindFocus.value?.target)
        r.store.setVisible(false)
    }

    @Test
    fun `two quick taps send one answer`() = runTest {
        val r = loaded()
        r.server.delays[putLine] = 1_000
        r.store.answerReminder(true)
        r.store.answerReminder(true)
        r.store.answerReminder(false)
        advanceUntilIdle()
        assertEquals(listOf(yes), r.server.log.filter { it.startsWith("PUT") })
    }

    @Test
    fun `a read sent before the answer that lands after it does not bring the question back`() = runTest {
        for (said in listOf(true, false)) {
            val r = loaded()
            r.server.delayQueue[dayLine] = mutableListOf(1_000)
            r.store.owe()
            launch { r.store.read() }
            runCurrent()
            r.store.answerReminder(said)
            advanceTimeBy(100)
            runCurrent()
            assertEquals(if (said) Remind.On("20:00") else Remind.Done, r.store.remind.value, "the answer is in")
            advanceTimeBy(1_100)
            runCurrent()
            assertEquals("20:00", r.store.day.value?.askReminderAt, "the late read still carries the field (it was sent before the answer)")
            val plan = r.plan()
            assertTrue(plan !is RemindPlan.Question, "the question is not back: $plan")
            assertEquals(if (said) RemindPlan.Line("20:00") else null, plan)
        }
    }

    @Test
    fun `a read that drops the field while the answer is on its way leaves the block until the answer lands`() = runTest {
        val r = loaded()
        r.server.delays[putLine] = 2_000
        r.store.answerReminder(true)
        r.server.answers[dayLine] = 200 to dropped
        r.store.owe()
        launch { r.store.read() }
        settle(500)
        assertNull(r.store.day.value?.askReminderAt)
        assertEquals(RemindPlan.Question("20:00", true, false), r.plan(), "busy stands")
        settle(2_000)
        assertEquals(Remind.On("20:00"), r.store.remind.value)
    }

    @Test
    fun `a failure whose field a read dropped goes with its block and focus that stood on it goes to Wat is dit`() = runTest {
        val r = shown()
        r.server.queue[putLine] = mutableListOf(500 to "{}")
        r.store.answerReminder(true)
        settle()
        assertEquals(Remind.Failed(true), r.store.remind.value)
        val before = r.store.headingFocus.value
        r.server.answers[dayLine] = 200 to dropped
        r.store.owe()
        launch { r.store.read() }
        settle()
        assertNull(r.plan(), "answered on another device: no block, no failure line")
        assertEquals(before, r.store.headingFocus.value)
        assertEquals(RemindFocus.WHAT, r.store.remindFocus.value?.target)
        assertEquals(RemindMove.AFTER_READ, r.store.remindFocus.value?.move, "only when focus really stood on the block: the screen decides")
        r.store.setVisible(false)
    }

    @Test
    fun `an answer that fails after the field went leaves no failure line`() = runTest {
        val r = loaded()
        r.server.delays[putLine] = 1_000
        r.server.queue[putLine] = mutableListOf(500 to "{}")
        r.store.answerReminder(true)
        r.server.answers[dayLine] = 200 to dropped
        r.store.owe()
        launch { r.store.read() }
        settle(2_000)
        assertNull(r.plan())
        assertEquals(Remind.Open, r.store.remind.value)
    }

    @Test
    fun `another date ends the question and a late answer reaches only the notification store`() = runTest {
        val r = loaded()
        r.server.delays[putLine] = 2_000
        r.store.answerReminder(true)
        r.server.answers[dayLine] = 200 to Fixtures.adr35BatteryAskNew.replace("2026-12-28", "2026-12-29")
        r.store.owe()
        launch { r.store.read() }
        settle(500)
        assertEquals(Remind.Open, r.store.remind.value, "the new date starts at the question")
        assertEquals(RemindPlan.Question("20:00", null, false), r.plan())
        settle(2_000)
        assertEquals(Remind.Open, r.store.remind.value, "the old date's answer changes nothing on this page")
        assertEquals("20:00", r.store.day.value?.askReminderAt, "and the new date's own question stays")
        assertEquals(1, r.adopted.size)
        assertEquals(0, r.store.openMeldingen.value)
    }

    @Test
    fun `an answer that lands after the visit ended reaches only the notification store`() = runTest {
        val r = shown(answer = Fixtures.adr35NotificationsDayCheckOnNoDevice)
        r.server.delays[putLine] = 1_000
        r.store.answerReminder(true)
        r.store.energyChosen()
        assertEquals(Remind.Open, r.store.remind.value, "the visit is over: the question starts again")
        settle(1_100)
        assertEquals(1, r.adopted.size, "also when the visit is over")
        assertEquals(Remind.Open, r.store.remind.value)
        assertEquals(0, r.store.openMeldingen.value, "no page opens for a visit that is over")
        assertNull(r.store.remindFocus.value)
        r.store.setVisible(false)
    }

    @Test
    fun `consent that is gone ends an answer on its way and the late answer reaches only the notification store`() = runTest {
        val r = loaded()
        r.server.delays[putLine] = 2_000
        r.store.answerReminder(true)
        r.server.answers[dayLine] = 200 to Fixtures.adr34EnergyDayConsentMissing.replace("2026-12-07", "2026-12-28")
        r.store.owe()
        launch { r.store.read() }
        settle(500)
        assertEquals(Remind.Open, r.store.remind.value)
        assertNull(BatteryRemind.plan(r.store.remind.value, r.store.day.value?.askReminderAt, false, cardDrawn = false), "no card, no block")
        settle(2_000)
        assertEquals(Remind.Open, r.store.remind.value)
        assertEquals(1, r.adopted.size)
    }

    @Test
    fun `the line follows the settings at Meldingen while the visit lasts and a question or a done stays`() = runTest {
        val on = Fixtures.adr35NotificationsDayCheckOn.let { ApiJson.decodeFromString(NotificationSettings.serializer(), it) }
        val r = loaded()
        r.store.answerReminder(true)
        advanceUntilIdle()
        r.store.settingsSaid(on)
        assertEquals(Remind.On("20:00"), r.store.remind.value)
        r.store.settingsSaid(on.copy(dayCheckAt = "19:30"))
        assertEquals(Remind.On("19:30"), r.store.remind.value, "the quiet hours moved the time: the line says the new one")
        r.store.settingsSaid(on.copy(dayCheckAt = null))
        assertEquals(Remind.On("19:30"), r.store.remind.value, "no time in the answer: the line keeps its own")
        r.store.settingsSaid(on.copy(reachesDevice = null))
        assertEquals(Remind.On("20:00"), r.store.remind.value, "a server that does not say counts as reaching a device")
        r.store.settingsSaid(on.copy(reachesDevice = false))
        assertEquals(Remind.Done, r.store.remind.value, "no device gets it any more: the line would not be true")
        assertNull(r.plan())
        val off = loaded()
        off.store.answerReminder(true)
        advanceUntilIdle()
        off.store.settingsSaid(on.copy(types = on.types.copy(dayCheck = false)))
        assertEquals(Remind.Done, off.store.remind.value, "the switch is off")
        val fresh = loaded()
        fresh.store.settingsSaid(on.copy(types = on.types.copy(dayCheck = false), dayCheckAt = "19:30", reachesDevice = false))
        assertEquals(Remind.Open, fresh.store.remind.value, "the question is still the question")
        val busy = loaded()
        busy.server.delays[putLine] = 1_000
        busy.store.answerReminder(true)
        busy.store.settingsSaid(on.copy(reachesDevice = false))
        assertEquals(Remind.Busy(true, "20:00"), busy.store.remind.value, "an answer on its way is not touched")
        advanceUntilIdle()
    }

    @Test
    fun `Gisteren has no block and answers nothing`() = runTest {
        val r = loaded(poll = false)
        assertNull(r.plan(), "a past day's page never draws the block")
        assertTrue(BatteryRemind.plan(Remind.Open, "20:00", yesterday = true, cardDrawn = true) == null)
        r.store.answerReminder(true)
        r.store.checkTapped(choiceFollows = false)
        advanceUntilIdle()
        assertEquals(0, r.server.count(putLine))
        assertNull(r.store.checkFlow.value)
    }

    // ---- point 16: the cells of the table that had no test, the held day, the time limit ----

    /** A rig whose question stands in [state]: `failed` (a 500), `on` (a yes with a device) or `done` (a no). */
    private fun TestScope.inState(state: String): Rig {
        val r = loaded()
        when (state) {
            "failed" -> { r.server.queue[putLine] = mutableListOf(500 to "{}"); r.store.answerReminder(true) }
            "on" -> r.store.answerReminder(true)
            else -> r.store.answerReminder(false)
        }
        advanceUntilIdle()
        return r
    }

    private fun TestScope.readOf(r: Rig, day: String) {
        r.server.answers[dayLine] = 200 to day
        r.store.owe()
        launch { r.store.read() }
    }

    @Test
    fun `another verb in failed sends that verb`() = runTest {
        val r = inState("failed")
        assertEquals(Remind.Failed(true), r.store.remind.value)
        r.store.answerReminder(false)
        assertEquals(Remind.Busy(false, "20:00"), r.store.remind.value)
        advanceUntilIdle()
        assertEquals(listOf(yes, no), r.server.log.filter { it.startsWith("PUT") }, "the yes failed, the no goes")
        assertEquals(Remind.Done, r.store.remind.value)
    }

    @Test
    fun `another date from failed on and done starts at the question`() = runTest {
        for (state in listOf("failed", "on", "done")) {
            val r = inState(state)
            readOf(r, Fixtures.adr35BatteryAskNew.replace("2026-12-28", "2026-12-29"))
            settle()
            assertEquals(Remind.Open, r.store.remind.value, state)
            assertEquals(RemindPlan.Question("20:00", null, false), r.plan(), state)
        }
    }

    @Test
    fun `consent gone from failed ends it and from on and done changes nothing`() = runTest {
        val gone = Fixtures.adr34EnergyDayConsentMissing.replace("2026-12-07", "2026-12-28")
        for ((state, after) in listOf("failed" to Remind.Open, "on" to Remind.On("20:00"), "done" to Remind.Done)) {
            val r = inState(state)
            readOf(r, gone)
            settle()
            assertEquals(after, r.store.remind.value, state)
        }
    }

    @Test
    fun `an answered question is off the held day at once and the next visit does not ask it again before its read lands`() = runTest {
        for (said in listOf(true, false)) {
            val r = loaded()
            r.store.answerReminder(said)
            advanceUntilIdle()
            assertNull(r.store.day.value?.askReminderAt, "the 200 took the field off the day it holds")
            // the next visit: its read is held, or fails
            r.server.queue[dayLine] = mutableListOf(500 to "{}")
            r.store.energyChosen()
            assertEquals(Remind.Open, r.store.remind.value)
            assertNull(r.plan(), "no question while the read is out: $said")
            r.server.delays[dayLine] = 5_000
            r.store.owe()
            launch { r.store.read() }
            settle(500)
            assertNull(r.plan(), "nor while it is held")
            advanceUntilIdle()
        }
    }

    @Test
    fun `an answer that lands after the visit ended also takes the field off the held day`() = runTest {
        val r = loaded()
        r.server.delays[putLine] = 1_000
        r.store.answerReminder(false)
        r.store.energyChosen()
        assertEquals(RemindPlan.Question("20:00", null, false), r.plan(), "the new visit asks until the answer is in")
        settle(1_100)
        assertNull(r.plan(), "and not after it")
    }

    @Test
    fun `a PUT that ends out of time is failed with its answer and sends no read`() = runTest {
        for (said in listOf(true, false)) {
            val r = loaded()
            r.server.timeouts += putLine
            val reads = r.server.count(dayLine)
            r.store.answerReminder(said)
            advanceUntilIdle()
            assertEquals(Remind.Failed(said), r.store.remind.value)
            assertEquals(RemindPlan.Question("20:00", null, true), r.plan())
            assertEquals(reads, r.server.count(dayLine), "no read follows a time-out")
            assertEquals(0, r.adopted.size)
        }
    }

    @Test
    fun `the move of focus around the block follows the rule of point 16`() {
        // a sheet of the page or the open check stops every move but the person's own tap
        for (holder in RemindHolder.entries) {
            assertTrue(FocusRule.remindMoves(RemindMove.OWN, blocked = false, holder = holder))
            assertEquals(false, FocusRule.remindMoves(RemindMove.AFTER_ANSWER, blocked = true, holder = holder), "answer, blocked, $holder")
            assertEquals(false, FocusRule.remindMoves(RemindMove.AFTER_READ, blocked = true, holder = holder), "read, blocked, $holder")
        }
        // after the answer: on the block or on nothing; never out of another control
        assertTrue(FocusRule.remindMoves(RemindMove.AFTER_ANSWER, false, RemindHolder.BLOCK))
        assertTrue(FocusRule.remindMoves(RemindMove.AFTER_ANSWER, false, RemindHolder.NOTHING))
        assertEquals(false, FocusRule.remindMoves(RemindMove.AFTER_ANSWER, false, RemindHolder.OTHER))
        // after a read: only from the block
        assertTrue(FocusRule.remindMoves(RemindMove.AFTER_READ, false, RemindHolder.BLOCK))
        assertEquals(false, FocusRule.remindMoves(RemindMove.AFTER_READ, false, RemindHolder.NOTHING))
        assertEquals(false, FocusRule.remindMoves(RemindMove.AFTER_READ, false, RemindHolder.OTHER))
    }

    // ---- section 11.13: the tap on a reminder ----

    @Test
    fun `the tap with the page on show reads again and opens the check at the first statement`() = runTest {
        val r = loaded()
        val reads = r.server.count(dayLine)
        r.store.checkTapped(choiceFollows = false)
        assertNull(r.store.checkFlow.value, "nothing opens before the read lands")
        advanceUntilIdle()
        assertEquals(reads + 1, r.server.count(dayLine))
        assertEquals(0, assertNotNull(r.store.checkFlow.value).step)
    }

    @Test
    fun `the tap with yesterday's day still in the store waits for the read`() = runTest {
        val r = loaded(Fixtures.adr35BatteryAskNew.replace("2026-12-28", "2026-12-27"))
        r.server.delays[dayLine] = 1_000
        r.server.answers[dayLine] = 200 to Fixtures.adr35BatteryAskNew
        r.store.checkTapped(choiceFollows = false)
        settle(500)
        assertEquals("2026-12-27", r.store.day.value?.date)
        assertNull(r.store.checkFlow.value, "the old day opens nothing")
        settle(1_000)
        assertEquals("2026-12-28", r.store.day.value?.date)
        assertEquals(0, assertNotNull(r.store.checkFlow.value).step)
    }

    @Test
    fun `a read that was already on its way at the tap does not take the flag and the next one does`() = runTest {
        val r = loaded()
        r.server.delayQueue[dayLine] = mutableListOf(1_000, 1_000)
        r.store.owe()
        launch { r.store.read() }
        runCurrent()
        r.store.checkTapped(choiceFollows = false)
        settle(1_100)
        assertNull(r.store.checkFlow.value, "sent before the tap: it never takes the flag")
        settle(1_100)
        assertNotNull(r.store.checkFlow.value, "the read sent after it does")
    }

    @Test
    fun `with one answer stored the tap opens nothing`() = runTest {
        val r = loaded(Fixtures.adr35BatteryAskPartial)
        r.store.checkTapped(choiceFollows = false)
        advanceUntilIdle()
        assertNull(r.store.checkFlow.value)
        r.store.load()
        advanceUntilIdle()
        assertNull(r.store.checkFlow.value, "the flag was used up by that read")
    }

    @Test
    fun `a day without batteries or a complete one opens nothing`() = runTest {
        val none = JsonObject(ApiJson.parseToJsonElement(Fixtures.adr35BatteryAskNew).jsonObject + ("batteries" to JsonNull)).toString()
        for (day in listOf(Fixtures.adr35BatteryAskComplete, none)) {
            val r = loaded(day)
            r.store.checkTapped(choiceFollows = false)
            advanceUntilIdle()
            assertNull(r.store.checkFlow.value)
        }
    }

    @Test
    fun `a failed read leaves the flag and the next read takes it`() = runTest {
        val r = loaded()
        r.server.queue[dayLine] = mutableListOf(500 to "{}")
        r.store.checkTapped(choiceFollows = false)
        advanceUntilIdle()
        assertNull(r.store.checkFlow.value)
        r.store.retry()
        advanceUntilIdle()
        assertEquals(0, assertNotNull(r.store.checkFlow.value).step)
    }

    @Test
    fun `the tab choice that follows a tap is the tap's own and the next choice ends the visit`() = runTest {
        val r = loaded()
        r.store.checkTapped(choiceFollows = true)
        r.store.energyChosen()
        r.store.load()
        advanceUntilIdle()
        assertNotNull(r.store.checkFlow.value, "the choice the tap made keeps the flag")
        val other = loaded()
        other.store.checkTapped(choiceFollows = true)
        other.store.energyChosen()
        other.store.energyChosen()
        other.store.load()
        advanceUntilIdle()
        assertNull(other.store.checkFlow.value, "a visit that began again took the flag away")
    }

    @Test
    fun `a tap from another tab sends its own asking read when the store still stands visible`() = runTest {
        val r = rig()
        // the store is stale: it was told visible and never heard that the person left (the hidden tab's composition does not run), the last answer is young
        r.store.setVisible(true)
        settle(500)
        assertEquals(listOf(true), r.server.asks.toList())
        settle(10_000)
        r.store.checkTapped(choiceFollows = true)
        r.store.energyChosen()
        r.store.setVisible(true) // the screen's own word: no change, so it sends nothing
        settle(500)
        assertEquals(listOf(true, true), r.server.asks.toList(), "exactly one more read, asking")
        assertNotNull(r.store.checkFlow.value, "the check opens")
        r.store.setVisible(false)
    }

    @Test
    fun `the normal order of a tap from another tab sends one asking read and the poll runs on`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        settle(500)
        r.store.setVisible(false)
        settle(1_000)
        val before = r.server.asks.toList().size
        r.store.checkTapped(choiceFollows = true)
        r.store.energyChosen()
        r.store.setVisible(true)
        settle(500)
        assertEquals(listOf(true), r.server.asks.toList().drop(before), "exactly one read, asking")
        assertNotNull(r.store.checkFlow.value)
        settle(299_000)
        assertEquals(before + 1, r.server.asks.toList().size, "not yet: the poll is five minutes after the read")
        settle(2_000)
        assertEquals(listOf(true, false), r.server.asks.toList().drop(before), "the poll goes on with its plain read")
        r.store.setVisible(false)
    }

    @Test
    fun `a tap whose read failed while the store was hidden asks again on the return`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        settle(500)
        r.store.setVisible(false)
        r.server.queue[dayLine] = mutableListOf(500 to "{}")
        val before = r.server.asks.toList().size
        r.store.checkTapped(choiceFollows = true)
        r.store.energyChosen()
        settle(500)
        assertNull(r.store.checkFlow.value)
        r.store.setVisible(true)
        settle(500)
        assertEquals(listOf(true, true), r.server.asks.toList().drop(before), "the failed tap read, then the return's own asking read")
        assertNotNull(r.store.checkFlow.value)
        r.store.setVisible(false)
    }

    @Test
    fun `leaving the tab stops the poll behind it`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        settle(500)
        r.store.setVisible(false)
        val n = r.server.asks.toList().size
        settle(700_000)
        assertEquals(n, r.server.asks.toList().size, "no read behind another tab")
    }

    @Test
    fun `one flag per tap and a flow that is open stays as it is`() = runTest {
        val r = loaded()
        r.store.checkTapped(choiceFollows = false)
        advanceUntilIdle()
        assertNotNull(r.store.checkFlow.value)
        r.store.closeFlow()
        r.store.load()
        advanceUntilIdle()
        assertNull(r.store.checkFlow.value, "the second read does not open it again")
        r.store.openFlow(0)
        val open = r.store.checkFlow.value
        r.store.checkTapped(choiceFollows = false)
        advanceUntilIdle()
        assertEquals(open, r.store.checkFlow.value, "an open check is not opened anew")
    }
}
