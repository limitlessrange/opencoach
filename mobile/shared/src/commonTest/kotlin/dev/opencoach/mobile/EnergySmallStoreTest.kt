package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.BatteryPart
import dev.opencoach.mobile.api.ExerciseState
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.text.BatteryRemind
import dev.opencoach.mobile.text.BatterySmall
import dev.opencoach.mobile.text.Remind
import dev.opencoach.mobile.text.RemindPlan
import dev.opencoach.mobile.text.Small
import dev.opencoach.mobile.text.SmallAct
import dev.opencoach.mobile.text.SmallActState
import dev.opencoach.mobile.text.SmallFocusTarget
import dev.opencoach.mobile.text.SmallPlan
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0035 section 12.12 (something small at a very low score, a table of states) in the day store: what is held, what is sent and in which order, what a late answer does.
 * A fake server answers with the ADR's contract fixtures (the `batteries` of a day fixture is the answer of a write that leaves that day's state); its log is what the app
 * sent. The decisions themselves are `BatterySmallTest`; here is what the store does with them in time.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EnergySmallStoreTest {
    private class Server(val scope: TestScope, answers: Map<String, Pair<Int, String>>) {
        val answers = answers.toMutableMap()
        val queue = mutableMapOf<String, MutableList<Pair<Int, String>>>()
        val delays = mutableMapOf<String, Long>()
        val delayQueue = mutableMapOf<String, MutableList<Long>>()
        val log = ConcurrentLog<String>()

        /** Requests of these lines end out of time. */
        val timeouts = mutableSetOf<String>()

        fun api() = OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += "$line ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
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

    private class Rig(val store: EnergyDayStore, val server: Server, val switched: MutableList<Boolean>)

    private val dayLine = "GET /api/energy/day"
    private val ex = "PUT /api/energy/exercise/2026-12-07"
    private val bat = "PUT /api/energy/batteries/2026-12-07"

    private fun opened(n: Int, part: String = "BODY") = """$ex {"state":"OPENED","part":"$part","number":$n}"""
    private fun said(state: String, n: Int = 1, part: String = "BODY") = """$ex {"state":"$state","part":"$part","number":$n}"""

    /** The `batteries` of a day fixture: the server's answer to a write that leaves the day in that state. */
    private fun batteriesOf(day: String): String = ApiJson.parseToJsonElement(day).jsonObject.getValue("batteries").toString()

    private val offered = Fixtures.adr35BatteryExerciseOffered
    private val openedDay = Fixtures.adr35BatteryExerciseOpened
    private val notNow = Fixtures.adr35BatteryExerciseNotNow
    private val never = Fixtures.adr35BatteryExerciseNever
    private val two = Fixtures.adr35BatteryExerciseTwo

    private fun TestScope.rig(day: String = offered, poll: Boolean = true): Rig {
        val server = Server(this, mapOf(dayLine to (200 to day), ex to (200 to batteriesOf(openedDay)), bat to (200 to batteriesOf(offered))))
        val switched = mutableListOf<Boolean>()
        return Rig(EnergyDayStore(this, server.api(), null, poll, nowMs = { 1_796_651_400_000L }, hourOf = { 20 }, onExercisesSwitch = { switched += it }), server, switched)
    }

    /** The day is read; the page is not on show (no poll, no focus). */
    private fun TestScope.loaded(day: String = offered, poll: Boolean = true): Rig = rig(day, poll).also { it.store.load(); advanceUntilIdle() }

    /** The page on show: one read, no timer run to its end; the test hides the page again at its end. */
    private fun TestScope.shown(day: String = offered): Rig {
        val r = rig(day)
        r.store.setVisible(true)
        settle(500)
        return r
    }

    private fun TestScope.settle(ms: Long = 500) {
        advanceTimeBy(ms)
        runCurrent()
    }

    private fun Rig.plan() = BatterySmall.plan(BatterySmall.served(store.day.value?.batteries, store.yesterday), store.small.value, dateError = false)
    private fun Rig.exercise() = store.day.value?.batteries?.exercise
    private fun Rig.puts() = server.log.filter { it.startsWith("PUT") }

    private val offerClosed = SmallPlan.Offer(BatteryPart.BODY, 1, open = false, showNotNow = true, busy = false, failed = null)

    // ---- the block appears, the row ----

    @Test
    fun `the block appears closed with no focus and no request`() = runTest {
        val r = shown()
        assertEquals(offerClosed, r.plan())
        assertEquals(Small(), r.store.small.value)
        assertNull(r.store.smallFocus.value, "closing the check puts focus on the heading right above: nothing moves here")
        assertEquals(0, r.puts().size)
        r.store.setVisible(false)
    }

    @Test
    fun `a tap on the row opens it at once and sends OPENED with the served number and focus stays`() = runTest {
        val r = shown()
        r.server.delays[ex] = 1_000
        r.store.smallRow()
        assertEquals(SmallPlan.Offer(BatteryPart.BODY, 1, open = true, showNotNow = false, busy = false, failed = null), r.plan(), "open at once, before the answer")
        settle(100)
        assertEquals(listOf(opened(1)), r.puts())
        settle(1_000)
        assertEquals(ExerciseState.OPENED, r.exercise()?.state, "the 200 is the day now")
        assertTrue(r.store.small.value.open, "silent: nothing visible changed")
        assertNull(r.store.smallFocus.value, "focus stays on the row")
        r.store.setVisible(false)
    }

    @Test
    fun `a tap on the row of an opened state sends nothing and a second tap closes it and sends nothing`() = runTest {
        val r = shown(openedDay)
        r.store.smallRow()
        assertEquals(true, (r.plan() as SmallPlan.Offer).open)
        settle()
        r.store.smallRow()
        assertEquals(false, (r.plan() as SmallPlan.Offer).open)
        settle()
        assertEquals(emptyList(), r.puts())
        assertEquals(false, (r.plan() as SmallPlan.Offer).showNotNow, "after opening in this visit there is only lead and row")
        r.store.setVisible(false)
    }

    @Test
    fun `Liever iets anders shows the next number at once stays open and sends OPENED with it`() = runTest {
        val r = shown(openedDay)
        r.store.smallRow()
        val shownNumbers = mutableListOf<Int>()
        for (i in 1..3) {
            r.store.smallOther()
            shownNumbers += (r.plan() as SmallPlan.Offer).number
            assertTrue((r.plan() as SmallPlan.Offer).open)
            settle()
        }
        assertEquals(listOf(3, 4, 1), shownNumbers, "after 4 comes 1")
        assertEquals(listOf(opened(3), opened(4), opened(1)), r.puts())
        r.store.setVisible(false)
    }

    // ---- said verbs ----

    @Test
    fun `a said verb is busy on its way and every other tap is ignored`() = runTest {
        val r = shown()
        r.server.delays[ex] = 1_000
        r.server.answers[ex] = 200 to batteriesOf(notNow)
        r.store.smallVerb(SmallAct.NOT_NOW)
        assertEquals(offerClosed.copy(busy = true), r.plan(), "looks as it did, only announced as disabled")
        r.store.smallVerb(SmallAct.NOT_NOW)
        r.store.smallRow()
        r.store.smallOther()
        settle(100)
        assertEquals(listOf(said("NOT_NOW")), r.puts(), "one request")
        assertEquals(false, r.store.small.value.open, "the row did not open")
        settle(1_000)
        r.store.setVisible(false)
    }

    @Test
    fun `Niet nu lands as the line of NOT_NOW and focus goes to the line`() = runTest {
        val r = shown()
        r.server.answers[ex] = 200 to batteriesOf(notNow)
        r.store.smallVerb(SmallAct.NOT_NOW)
        settle()
        assertEquals(SmallPlan.Line(ExerciseState.NOT_NOW, busy = false, failed = null), r.plan())
        assertEquals(SmallFocusTarget.Line, r.store.smallFocus.value?.target)
        assertEquals(Small(), r.store.small.value)
        assertEquals(emptyList(), r.switched, "not now does not move the switch")
        r.store.setVisible(false)
    }

    @Test
    fun `Nooit meer tonen lands as the line of NEVER and the settings store is told the switch is off`() = runTest {
        val r = shown(notNow)
        r.server.answers[ex] = 200 to batteriesOf(never)
        r.store.smallVerb(SmallAct.NEVER)
        settle()
        assertEquals(listOf(said("NEVER")), r.puts())
        assertEquals(SmallPlan.Line(ExerciseState.NEVER, busy = false, failed = null), r.plan())
        assertEquals(SmallFocusTarget.Line, r.store.smallFocus.value?.target)
        assertEquals(listOf(false), r.switched)
        assertEquals(false, BatterySmall.explains(r.plan()), "no extra sentence beside the line that says it is gone")
        r.store.setVisible(false)
    }

    @Test
    fun `Ongedaan maken gives the closed row and focus to it and from NEVER the switch is told on`() = runTest {
        val fromNotNow = shown(notNow)
        fromNotNow.server.answers[ex] = 200 to batteriesOf(offered)
        fromNotNow.store.smallVerb(SmallAct.UNDO)
        settle()
        assertEquals(listOf(said("OFFERED")), fromNotNow.puts())
        assertEquals(offerClosed, fromNotNow.plan())
        assertEquals(SmallFocusTarget.Row, fromNotNow.store.smallFocus.value?.target)
        fromNotNow.store.setVisible(false)

        val fromNever = shown(never)
        fromNever.server.answers[ex] = 200 to batteriesOf(offered)
        fromNever.store.smallVerb(SmallAct.UNDO)
        settle()
        assertEquals(offerClosed, fromNever.plan())
        assertEquals(SmallFocusTarget.Row, fromNever.store.smallFocus.value?.target)
        assertEquals(listOf(true), fromNever.switched)
        fromNever.store.setVisible(false)
    }

    @Test
    fun `a said verb that was opened elsewhere draws the served state and focus goes to the row`() = runTest {
        val r = shown()
        r.server.answers[ex] = 200 to batteriesOf(openedDay)
        r.store.smallVerb(SmallAct.NOT_NOW)
        settle()
        assertEquals(true, r.plan() is SmallPlan.Offer, "the server kept the later OPENED: nothing was stored")
        assertEquals(SmallFocusTarget.Row, r.store.smallFocus.value?.target)
        r.store.setVisible(false)
    }

    @Test
    fun `a said verb that fails says not saved sends one read and keeps the row`() = runTest {
        val cases = listOf("a 400" to (400 to """{"code":"EXERCISE_INVALID","field":"number"}"""), "a 409" to (409 to Fixtures.adr35BatteryExerciseGone), "a 500" to (500 to "{}"))
        for ((name, answer) in cases) {
            val r = shown()
            r.server.answers[ex] = answer
            val reads = r.server.count(dayLine)
            r.store.smallVerb(SmallAct.NOT_NOW)
            settle()
            assertEquals(offerClosed.copy(failed = SmallAct.NOT_NOW), r.plan(), name)
            assertEquals(reads + 1, r.server.count(dayLine), "$name: one read follows, as after every failed write")
            r.store.setVisible(false)
        }
        // no connection and out of time
        val offline = shown()
        offline.server.timeouts += ex
        offline.store.smallVerb(SmallAct.NOT_NOW)
        settle()
        assertEquals(offerClosed.copy(failed = SmallAct.NOT_NOW), offline.plan(), "out of time")
        offline.store.setVisible(false)
    }

    @Test
    fun `Opnieuw sends the same verb again with focus on its verb and a 200 ends the failure`() = runTest {
        val r = shown()
        r.server.queue[ex] = mutableListOf(500 to "{}")
        r.server.answers[ex] = 200 to batteriesOf(notNow)
        r.store.smallVerb(SmallAct.NOT_NOW)
        settle()
        assertEquals(SmallAct.NOT_NOW, (r.plan() as SmallPlan.Offer).failed)
        r.store.smallVerb(SmallAct.NOT_NOW, again = true)
        assertEquals(SmallFocusTarget.Verb(SmallAct.NOT_NOW), r.store.smallFocus.value?.target)
        assertEquals(offerClosed.copy(busy = true), r.plan(), "busy again, the failure is gone")
        settle()
        assertEquals(listOf(said("NOT_NOW"), said("NOT_NOW")), r.puts())
        assertEquals(SmallPlan.Line(ExerciseState.NOT_NOW, busy = false, failed = null), r.plan())
        r.store.setVisible(false)
    }

    @Test
    fun `any other tap in a failure takes the failure away and does what it does`() = runTest {
        val r = shown()
        r.server.queue[ex] = mutableListOf(500 to "{}")
        r.store.smallVerb(SmallAct.NOT_NOW)
        settle()
        assertEquals(SmallAct.NOT_NOW, (r.plan() as SmallPlan.Offer).failed)
        r.store.smallRow()
        assertEquals(SmallPlan.Offer(BatteryPart.BODY, 1, open = true, showNotNow = false, busy = false, failed = null), r.plan())
        r.store.setVisible(false)
    }

    // ---- silent against said ----

    @Test
    fun `a failed OPENED says nothing and the row stays open`() = runTest {
        for (answer in listOf(500 to "{}", 409 to Fixtures.adr35BatteryExerciseGone)) {
            val r = shown()
            r.server.answers[ex] = answer
            r.store.smallRow()
            val reads = r.server.count(dayLine)
            settle()
            assertEquals(SmallPlan.Offer(BatteryPart.BODY, 1, open = true, showNotNow = false, busy = false, failed = null), r.plan(), "no failure line, no closing")
            assertEquals(SmallActState.None, r.store.small.value.act)
            assertEquals(1, r.puts().size, "not sent again")
            assertEquals(reads + 1, r.server.count(dayLine), "the one read after a failed write")
            assertNull(r.store.smallFocus.value)
            r.store.setVisible(false)
        }
    }

    // ---- the sequence with the answers ----

    @Test
    fun `a said answer that an answer of the check overtakes is dropped without a failure and one read brings the line`() = runTest {
        val r = shown()
        r.server.delayQueue[ex] = mutableListOf(1_000)
        r.server.answers[ex] = 200 to batteriesOf(notNow)
        r.store.openFlow(0)
        r.store.smallVerb(SmallAct.NOT_NOW)
        settle(10)
        r.store.choose(3)
        settle(100)
        assertEquals(2, r.puts().size)
        assertEquals(said("NOT_NOW"), r.puts()[0])
        assertTrue(r.puts()[1].startsWith("$bat "), "the answer of the check is the second write")
        // the answer of the check landed first and is the newest
        assertEquals(ExerciseState.OFFERED, r.exercise()?.state)
        r.server.answers[dayLine] = 200 to notNow
        val reads = r.server.count(dayLine)
        settle(1_500)
        assertEquals(reads + 1, r.server.count(dayLine), "the one read after the last write")
        assertEquals(SmallPlan.Line(ExerciseState.NOT_NOW, busy = false, failed = null), r.plan(), "the read brings the line")
        assertNull(r.store.smallFocus.value, "no focus for an answer that was dropped, and none under the open check")
        r.store.setVisible(false)
    }

    @Test
    fun `a 200 of Nooit meer tonen that an answer of the check overtakes still tells the settings store`() = runTest {
        val r = shown(notNow)
        r.server.delayQueue[ex] = mutableListOf(1_000)
        r.server.answers[ex] = 200 to batteriesOf(never)
        r.store.smallVerb(SmallAct.NEVER)
        settle(10)
        r.store.openFlow(0)
        r.store.choose(3)
        settle(100)
        assertEquals(emptyList(), r.switched, "still on its way")
        settle(1_500)
        assertEquals(listOf(false), r.switched, "the server stored never: the day drops the answer, the switch does not")
        r.store.setVisible(false)
    }

    @Test
    fun `Liever iets anders overtaken by an answer of the check is dropped and the day owes one read`() = runTest {
        val r = shown(openedDay)
        r.store.smallRow()
        r.server.delayQueue[ex] = mutableListOf(1_000)
        // the write that was sent first is the slow one: its 200 says number 3 and lands after the answer's, which says what the server held before it (2)
        r.server.answers[ex] = 200 to batteriesOf(openedDay).replace("\"number\":2", "\"number\":3")
        r.server.answers[bat] = 200 to batteriesOf(openedDay)
        r.store.smallOther()
        settle(10)
        r.store.openFlow(0)
        r.store.choose(3)
        settle(100)
        val answered = r.store.day.value?.batteries
        assertEquals(2, answered?.exercise?.number, "the answer's 200 is the day, the older write has not landed")
        val reads = r.server.count(dayLine)
        // the owed read is slow, so that what the older 200 did to the day shows before the read lands
        r.server.delays[dayLine] = 600
        settle(950)
        assertEquals(2, r.store.day.value?.batteries?.exercise?.number, "the older 200 does not apply over the answer's (before the read lands)")
        settle(1_500)
        assertEquals(2, r.store.day.value?.batteries?.exercise?.number, "and after it")
        assertEquals(reads + 1, r.server.count(dayLine), "one read follows, as after every older answer")
        assertEquals(3, (r.plan() as SmallPlan.Offer).number, "the person's own number stays on the page")
        r.store.setVisible(false)
    }

    @Test
    fun `a read under way when Niet nu is tapped does not land over it and one read follows`() = runTest {
        val r = shown()
        r.server.delayQueue[dayLine] = mutableListOf(1_000)
        r.store.owe()
        launch { r.store.read() }
        runCurrent()
        r.server.answers[ex] = 200 to batteriesOf(notNow)
        r.store.smallVerb(SmallAct.NOT_NOW)
        settle(100)
        assertEquals(ExerciseState.NOT_NOW, r.exercise()?.state, "the 200 is the day")
        r.server.answers[dayLine] = 200 to notNow
        settle(1_500)
        assertEquals(ExerciseState.NOT_NOW, r.exercise()?.state, "the read that left before the tap never shows the old offer")
        assertEquals(SmallPlan.Line(ExerciseState.NOT_NOW, busy = false, failed = null), r.plan())
        r.store.setVisible(false)
    }

    @Test
    fun `Niet nu stored but its answer lost shows the line from the read and no failure`() = runTest {
        val r = shown()
        r.server.timeouts += ex
        r.server.answers[dayLine] = 200 to notNow
        r.store.smallVerb(SmallAct.NOT_NOW)
        settle(2_000)
        assertEquals(SmallPlan.Line(ExerciseState.NOT_NOW, busy = false, failed = null), r.plan())
        assertEquals(SmallActState.None, r.store.small.value.act)
        r.store.setVisible(false)
    }

    // ---- what a read or an answer does to what is held ----

    @Test
    fun `a read of the same part and state keeps the row open on the person's own number also busy and failed`() = runTest {
        val r = shown(openedDay)
        r.store.smallRow()
        r.store.smallOther()
        settle()
        r.store.load()
        settle()
        assertEquals(3, (r.plan() as SmallPlan.Offer).number)
        assertEquals(true, (r.plan() as SmallPlan.Offer).open)

        val busy = shown()
        busy.server.delays[ex] = 5_000
        busy.store.smallVerb(SmallAct.NOT_NOW)
        busy.store.load()
        settle(100)
        assertEquals(true, busy.plan()?.busy, "a read of the same state does not end busy")
        settle(5_000)
        busy.store.setVisible(false)

        val failed = shown()
        failed.server.queue[ex] = mutableListOf(500 to "{}")
        failed.store.smallVerb(SmallAct.NOT_NOW)
        settle()
        failed.store.load()
        settle()
        assertEquals(SmallAct.NOT_NOW, failed.plan()?.failed)
        failed.store.setVisible(false)
        r.store.setVisible(false)
    }

    @Test
    fun `the same part in another state keeps an open row and a failure only while its verb is drawn`() = runTest {
        val r = shown()
        r.store.smallRow()
        r.server.answers[dayLine] = 200 to openedDay
        r.store.load()
        settle()
        assertEquals(true, (r.plan() as SmallPlan.Offer).open, "OPENED elsewhere: it stays open")

        val f = shown()
        f.server.queue[ex] = mutableListOf(500 to "{}")
        f.store.smallVerb(SmallAct.NOT_NOW)
        settle()
        assertEquals(SmallAct.NOT_NOW, f.plan()?.failed)
        f.server.answers[dayLine] = 200 to openedDay
        f.store.load()
        settle()
        assertEquals(null, f.plan()?.failed, "OPENED draws no Niet nu: the failure of it goes")
        assertEquals(SmallActState.None, f.store.small.value.act)

        val n = shown()
        n.store.smallRow()
        n.server.answers[dayLine] = 200 to notNow
        n.store.load()
        settle()
        assertEquals(SmallPlan.Line(ExerciseState.NOT_NOW, busy = false, failed = null), n.plan(), "NOT_NOW elsewhere: the line")
        assertEquals(Small(), n.store.small.value)
        r.store.setVisible(false)
        f.store.setVisible(false)
        n.store.setVisible(false)
    }

    @Test
    fun `another part starts the new row closed with no act`() = runTest {
        val r = shown()
        r.store.smallRow()
        r.server.answers[dayLine] = 200 to two
        r.store.load()
        settle()
        assertEquals(SmallPlan.Offer(BatteryPart.FEELING, 1, open = false, showNotNow = true, busy = false, failed = null), r.plan())
        assertEquals(Small(), r.store.small.value)
        r.store.setVisible(false)
    }

    @Test
    fun `an exercise that is left out takes the block away and what was held starts again`() = runTest {
        val r = shown()
        r.store.smallRow()
        r.server.answers[dayLine] = 200 to offered.replace(Regex(""",\s*"exercise" : \{[^}]*}"""), "")
        r.store.load()
        settle()
        assertNull(r.plan())
        assertEquals(Small(), r.store.small.value)
        // and when it comes back, closed
        r.server.answers[dayLine] = 200 to offered
        r.store.load()
        settle()
        assertEquals(offerClosed, r.plan())
        r.store.setVisible(false)
    }

    @Test
    fun `the 200 of an answer carries the exercise as one object`() = runTest {
        val r = shown()
        r.server.answers[bat] = 200 to batteriesOf(two)
        r.store.openFlow(0)
        r.store.choose(3)
        settle()
        assertEquals(BatteryPart.FEELING, r.exercise()?.part, "taken over as it is: another part")
        assertEquals(Small(), r.store.small.value)
        r.store.setVisible(false)
    }

    // ---- late answers, visits, dates ----

    @Test
    fun `a said answer that lands after the visit ended or when the page is not on show moves no focus and the day takes it`() = runTest {
        val ended = shown()
        ended.server.delays[ex] = 1_000
        ended.server.answers[ex] = 200 to batteriesOf(notNow)
        ended.store.smallVerb(SmallAct.NOT_NOW)
        ended.store.energyChosen()
        settle(1_100)
        assertEquals(ExerciseState.NOT_NOW, ended.exercise()?.state, "the day takes it")
        assertNull(ended.store.smallFocus.value)
        assertEquals(Small(), ended.store.small.value)
        ended.store.setVisible(false)

        val away = shown()
        away.server.delays[ex] = 1_000
        away.server.answers[ex] = 200 to batteriesOf(notNow)
        away.store.smallVerb(SmallAct.NOT_NOW)
        away.store.setVisible(false)
        settle(1_100)
        assertEquals(ExerciseState.NOT_NOW, away.exercise()?.state)
        assertNull(away.store.smallFocus.value, "a person who is elsewhere is not moved")
    }

    @Test
    fun `a visit that ended starts with a closed row`() = runTest {
        val r = shown()
        r.store.smallRow()
        assertEquals(true, r.store.small.value.open)
        r.store.energyChosen()
        assertEquals(Small(), r.store.small.value)
        assertEquals(offerClosed, r.plan())
        r.store.setVisible(false)
    }

    @Test
    fun `another date has no block and Gisteren never has one`() = runTest {
        val r = shown()
        r.store.smallRow()
        r.server.answers[dayLine] = 200 to Fixtures.adr35BatteryDayComplete.replace("2026-12-07", "2026-12-08")
        r.store.load()
        settle()
        assertNull(r.plan())
        assertEquals(Small(), r.store.small.value)
        r.store.setVisible(false)

        val yesterday = loaded(offered, poll = false)
        assertNull(yesterday.plan(), "Gisteren: no block even when the server sends the field")
        yesterday.store.smallRow()
        yesterday.store.smallVerb(SmallAct.NOT_NOW)
        advanceUntilIdle()
        assertEquals(emptyList(), yesterday.puts(), "and nothing it could send")
    }

    @Test
    fun `the check opening while a verb is on its way changes nothing and moves no focus`() = runTest {
        val r = shown()
        r.server.delays[ex] = 1_000
        r.server.answers[ex] = 200 to batteriesOf(notNow)
        r.store.smallVerb(SmallAct.NOT_NOW)
        r.store.openFlow(0)
        assertEquals(offerClosed.copy(busy = true), r.plan(), "stays, the request runs on")
        settle(1_100)
        assertEquals(SmallPlan.Line(ExerciseState.NOT_NOW, busy = false, failed = null), r.plan())
        assertNull(r.store.smallFocus.value, "never out of the open check")
        r.store.setVisible(false)
    }

    // ---- the question about the reminder waits ----

    private fun withReminder(day: String) =
        JsonObject(ApiJson.parseToJsonElement(day).jsonObject + ("askReminderAt" to JsonPrimitive("20:00"))).toString()

    private fun Rig.remindPlan() = BatteryRemind.plan(
        store.remind.value, store.day.value?.askReminderAt, store.yesterday, cardDrawn = true, smallThere = BatterySmall.remindWaits(plan()),
    )

    @Test
    fun `the question waits while the block is there and comes back with the day without it`() = runTest {
        val r = loaded(withReminder(offered))
        assertEquals("20:00", r.store.day.value?.askReminderAt)
        assertNull(r.remindPlan(), "open: not drawn")
        r.server.answers[dayLine] = 200 to withReminder(offered.replace(Regex(""",\s*"exercise" : \{[^}]*}"""), ""))
        r.store.load()
        advanceUntilIdle()
        assertEquals(RemindPlan.Question("20:00", null, false), r.remindPlan(), "the block went: the question is asked")
    }

    @Test
    fun `a failure of the reminder stays on the page when the block comes`() = runTest {
        val noExercise = withReminder(offered.replace(Regex(""",\s*"exercise" : \{[^}]*}"""), ""))
        val r = loaded(noExercise)
        r.server.answers["PUT /api/notifications/day-check"] = 500 to "{}"
        r.store.answerReminder(true)
        advanceUntilIdle()
        assertEquals(Remind.Failed(true), r.store.remind.value)
        // the day comes with the block now (a read), and the question keeps its failure
        r.server.answers[dayLine] = 200 to withReminder(offered)
        r.store.load()
        advanceUntilIdle()
        assertEquals(ExerciseState.OFFERED, r.exercise()?.state)
        assertEquals(RemindPlan.Question("20:00", null, true), r.remindPlan(), "an answer that was not stored stays on the page")
    }

    @Test
    fun `a busy answer and the line of a yes stay while the block is there`() = runTest {
        val r = loaded(withReminder(offered))
        val barePlan = { remind: Remind -> BatteryRemind.plan(remind, "20:00", false, cardDrawn = true, smallThere = true) }
        assertEquals(RemindPlan.Question("20:00", true, false), barePlan(Remind.Busy(true, "20:00")))
        assertEquals(RemindPlan.Line("20:00"), barePlan(Remind.On("20:00")))
        assertNull(barePlan(Remind.Open))
        assertNotNull(r.store.day.value)
    }
}
