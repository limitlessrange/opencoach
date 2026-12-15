package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.FunctionSwitch
import dev.garmincoach.mobile.api.FunctionsView
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.onboarding
import dev.garmincoach.mobile.state.ActiveFunctions
import dev.garmincoach.mobile.state.FunctionKey
import dev.garmincoach.mobile.state.FunctionsResult
import dev.garmincoach.mobile.state.FunctionsStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.text.FunctionsText
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0033 O4 (client): the switches the shell, Vandaag, Meldingen and the consent card read. Any non-200 and any network failure means
 * all on and nothing hidden; a write that fails gives the switch back; the answer "no Garmin" meets a 409 while a key is stored.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FunctionsStoreTest {
    private val lenient = Json { ignoreUnknownKeys = true }

    /** One scripted server: `METHOD path` to (status, body); status 0 = the network fails; later [set] changes an answer. */
    private class Server(answers: Map<String, Pair<Int, String>>) {
        val answers = answers.toMutableMap()
        val log = ConcurrentLog<String>()
        /** `METHOD path` to answers handed out in request order before [answers]; each with the milliseconds (virtual time) it takes. */
        val queued = mutableMapOf<String, ArrayDeque<Pair<Long, Pair<Int, String>>>>()
        /** The request timeout every `GET /api/functions` carried. */
        val getTimeouts = ConcurrentLog<Long?>()
        fun queue(line: String, afterMs: Long, answer: Pair<Int, String>) { queued.getOrPut(line) { ArrayDeque() }.addLast(afterMs to answer) }
        fun api(scope: TestScope) = GarminCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += "$line ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                    if (line == "GET /api/functions") getTimeouts += req.getCapabilityOrNull(HttpTimeoutCapability)?.requestTimeoutMillis
                    // The answer is chosen when the request arrives, then it takes its time: two requests can be answered out of order.
                    val next = queued[line]?.removeFirstOrNull()
                    val hit = next?.second ?: this@Server.answers[line] ?: (200 to "{}")
                    next?.first?.let { delay(it) }
                    if (hit.first == 0) throw IllegalStateException("offline")
                    respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )
        fun count(prefix: String) = log.toList().count { it.startsWith(prefix) }
    }

    private val get = "GET /api/functions"
    private val off = 200 to Fixtures.adr33FunctionsOff
    // The answer the server sends has every part (the contract check of the app needs them), so the defaults are encoded too.
    private val wire = Json { encodeDefaults = true }
    private val allOn = 200 to wire.encodeToString(FunctionsView.serializer(), FunctionsView(week = on(), food = on(), weight = on()))
    private fun on() = dev.garmincoach.mobile.api.FunctionSwitch(on = true)

    private fun TestScope.store(server: Server, onChanged: () -> Unit = {}) = FunctionsStore(this, server.api(this), onChanged)

    @Test
    fun `a first launch draws all five tabs before anything answered`() = runTest {
        val s = store(Server(emptyMap()))
        assertEquals(ActiveFunctions.ALL_ON, s.active.value)
        assertEquals(listOf("today", "coach", "food", "week", "days"), s.active.value.tabKeys)
        assertNull(s.known.value)
    }

    @Test
    fun `the switches that answer off take their tabs out in the fixed order`() = runTest {
        val s = store(Server(mapOf(get to off)))
        s.onForeground()
        advanceUntilIdle()
        assertEquals(ActiveFunctions(week = false, food = false, weight = true), s.active.value)
        assertEquals(listOf("today", "coach", "days"), s.active.value.tabKeys)
        assertEquals(false, s.active.value.addFood)
    }

    @Test
    fun `Eten off alone leaves Week and Eten on alone leaves Week out of the tabs`() {
        assertEquals(listOf("today", "coach", "week", "days"), ActiveFunctions(food = false).tabKeys)
        assertEquals(listOf("today", "coach", "food", "days"), ActiveFunctions(week = false).tabKeys)
        assertEquals(listOf("today", "coach", "food", "week", "days"), ActiveFunctions(weight = false).tabKeys, "Gewicht has no tab")
    }

    @Test
    fun `a server error on the read hides nothing`() = runTest {
        val s = store(Server(mapOf(get to (500 to "{}"))))
        s.onForeground()
        advanceUntilIdle()
        assertTrue(s.view.state.value is LoadState.Error)
        assertEquals(ActiveFunctions.ALL_ON, s.active.value)
        assertNull(s.known.value)
    }

    @Test
    fun `a network failure on a re-read gives all on after an answer that hid parts`() = runTest {
        val server = Server(mapOf(get to off))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        assertEquals(false, s.active.value.food)
        server.answers[get] = 0 to ""
        s.onForeground()
        advanceUntilIdle()
        assertEquals(ActiveFunctions.ALL_ON, s.active.value, "unknown is all on, never a stale hide")
        assertNull(s.known.value)
    }

    @Test
    fun `while a re-read runs the last answer stays drawn`() = runTest {
        val server = Server(mapOf(get to off))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        s.onForeground()
        // The read is running (not advanced): the tabs are the last answer, not five.
        assertEquals(listOf("today", "coach", "days"), s.active.value.tabKeys)
        advanceUntilIdle()
        assertEquals(listOf("today", "coach", "days"), s.active.value.tabKeys)
    }

    @Test
    fun `a switch sends its value and takes the answer as the new view`() = runTest {
        val server = Server(mapOf(get to allOn, "PUT /api/functions/food" to off))
        var changed = 0
        val s = store(server) { changed++ }
        s.onForeground()
        advanceUntilIdle()
        s.set(FunctionKey.FOOD, false)
        assertEquals(mapOf(FunctionKey.FOOD to false), s.pending.value, "the row shows its new value at once")
        advanceUntilIdle()
        assertTrue(server.log.toList().any { it == "PUT /api/functions/food {\"on\":false}" }, server.log.toList().toString())
        assertEquals(false, s.active.value.food)
        assertEquals(FunctionsResult.Done(FunctionKey.FOOD, false), s.result.value)
        assertTrue(s.pending.value.isEmpty())
        assertEquals(1, changed, "Meldingen and the setup steps are read again")
    }

    @Test
    fun `a switch that fails with a 500 gives the switch back and offers a retry`() = runTest {
        val server = Server(mapOf(get to allOn, "PUT /api/functions/week" to (500 to "{}")))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        s.set(FunctionKey.WEEK, false)
        advanceUntilIdle()
        assertEquals(FunctionsResult.Failed(FunctionKey.WEEK, false), s.result.value)
        assertTrue(s.pending.value.isEmpty(), "the switch is back on its saved value")
        assertTrue(s.active.value.week, "nothing was hidden")
        assertTrue(FunctionsText.retryable(s.result.value ?: error("no result")))
        assertEquals(Lang.NL.let { FunctionsText.result(FunctionsResult.Failed(FunctionKey.WEEK, false), it) }, "Niet opgeslagen.")
    }

    @Test
    fun `a switch a demo server refuses says not available in the demo and offers no retry`() = runTest {
        val demo = 403 to """{"code":"DEMO_READ_ONLY"}"""
        val server = Server(mapOf(get to allOn, "PUT /api/functions/week" to demo, "PUT /api/functions/garmin" to demo))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        s.set(FunctionKey.WEEK, false)
        advanceUntilIdle()
        val r = s.result.value ?: error("no result")
        assertEquals(FunctionsResult.Failed(FunctionKey.WEEK, false, refused = true), r)
        assertTrue(s.active.value.week, "nothing was hidden")
        assertEquals("Niet beschikbaar in de demo.", FunctionsText.result(r, Lang.NL))
        assertEquals("Not available in the demo.", FunctionsText.result(r, Lang.EN))
        assertEquals(false, FunctionsText.retryable(r))
        s.answerNoGarmin()
        advanceUntilIdle()
        assertEquals(FunctionsResult.AnswerRefused, s.result.value)
        assertEquals("Niet beschikbaar in de demo.", FunctionsText.result(FunctionsResult.AnswerRefused, Lang.NL))
        assertEquals(false, FunctionsText.retryable(FunctionsResult.AnswerRefused))
    }

    @Test
    fun `a switch that fails on the network gives the switch back`() = runTest {
        val server = Server(mapOf(get to allOn, "PUT /api/functions/weight" to (0 to "")))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        s.set(FunctionKey.WEIGHT, false)
        advanceUntilIdle()
        assertEquals(FunctionsResult.Failed(FunctionKey.WEIGHT, false), s.result.value)
        assertTrue(s.pending.value.isEmpty())
        assertTrue(s.active.value.weight)
    }

    @Test
    fun `retry asks for the same value again and a success clears the failure`() = runTest {
        val server = Server(mapOf(get to allOn, "PUT /api/functions/food" to (500 to "{}")))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        s.set(FunctionKey.FOOD, false)
        advanceUntilIdle()
        server.answers["PUT /api/functions/food"] = off
        s.retry()
        advanceUntilIdle()
        assertEquals(2, server.count("PUT /api/functions/food"))
        assertEquals(FunctionsResult.Done(FunctionKey.FOOD, false), s.result.value)
        assertEquals(false, s.active.value.food)
    }

    private fun view(week: Boolean = true, food: Boolean = true, weight: Boolean = true) =
        200 to wire.encodeToString(FunctionsView.serializer(), FunctionsView(week = FunctionSwitch(week), food = FunctionSwitch(food), weight = FunctionSwitch(weight)))

    // E58 / B1 / A3: two switches saved at nearly the same time; the older write's answer arrives LAST.
    @Test
    fun `two switches answered out of order end in the state of the later write`() = runTest {
        val server = Server(mapOf(get to allOn))
        server.queue("PUT /api/functions/food", 200, view(food = false))
        server.queue("PUT /api/functions/week", 50, view(week = false, food = false))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        s.set(FunctionKey.FOOD, false)
        s.set(FunctionKey.WEEK, false)
        advanceUntilIdle()
        assertEquals(ActiveFunctions(week = false, food = false, weight = true), s.active.value, "the older answer (week on) must not win")
        assertEquals(false, s.known.value?.week?.on)
        assertEquals(FunctionsResult.Done(FunctionKey.WEEK, false), s.result.value, "the line of the write that applied")
        assertTrue(s.pending.value.isEmpty(), "both rows are back on the store's value")
        assertEquals(1, server.count(get), "no follow-up read: the answers are the views")
    }

    // E58 / B1 / A3: a read already in flight when a write is sent answers first with the state from before the write.
    @Test
    fun `a read sent before a write never overwrites the write answer`() = runTest {
        val server = Server(mapOf(get to off))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        val before = ActiveFunctions(week = false, food = false, weight = true)
        assertEquals(before, s.active.value)
        // The read leaves first and answers at 10 ms with everything on (stale); the write answers at 100 ms.
        server.queue(get, 10, allOn)
        server.queue("PUT /api/functions/food", 100, view(week = false, food = true))
        s.onForeground()
        s.set(FunctionKey.FOOD, true)
        advanceTimeBy(50)
        runCurrent()
        assertEquals(before, s.active.value, "the stale read is not applied while the write is out")
        advanceUntilIdle()
        assertEquals(ActiveFunctions(week = false, food = true, weight = true), s.active.value)
        assertEquals(FunctionsResult.Done(FunctionKey.FOOD, true), s.result.value)
    }

    @Test
    fun `a read sent after the last write applies as usual`() = runTest {
        val server = Server(mapOf(get to off, "PUT /api/functions/food" to view(week = false, food = true)))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        s.set(FunctionKey.FOOD, true)
        advanceUntilIdle()
        server.answers[get] = view(week = true, food = true)
        s.onForeground()
        advanceUntilIdle()
        assertEquals(ActiveFunctions.ALL_ON, s.active.value)
    }

    // E58: a failed write changes nothing, gives the switch back and sends ONE read (the server may have stored it).
    @Test
    fun `a failed write sends one read and changes nothing`() = runTest {
        val server = Server(mapOf(get to off, "PUT /api/functions/weight" to (500 to "{}")))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        val reads = server.count(get)
        s.set(FunctionKey.WEIGHT, false)
        advanceUntilIdle()
        assertEquals(reads + 1, server.count(get), "exactly one read after the failure")
        assertEquals(ActiveFunctions(week = false, food = false, weight = true), s.active.value, "the read says what the server has")
        assertEquals(FunctionsResult.Failed(FunctionKey.WEIGHT, false), s.result.value, "the failure line survives that read")
    }

    // E58: the done line follows the body's own value of the switch, not the value that was asked for.
    @Test
    fun `the done line follows the value of the answer body`() = runTest {
        val server = Server(mapOf(get to allOn, "PUT /api/functions/food" to view(food = true)))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        s.set(FunctionKey.FOOD, false)
        advanceUntilIdle()
        assertEquals(FunctionsResult.Done(FunctionKey.FOOD, true), s.result.value, "the server kept Eten on: the line says so")
    }

    // B4: the read gives up after 10 s (all on); the writes keep the engine's own timeout.
    @Test
    fun `the functions read carries a 10 second timeout`() = runTest {
        val server = Server(mapOf(get to off))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        assertEquals(listOf<Long?>(10_000L), server.getTimeouts.toList())
        assertEquals(false, s.active.value.food)
    }

    // The failure the timeout produces (a network error, here an offline server) is all on: the last answer does not stay.
    @Test
    fun `a read that fails on the network after an answer ends all on`() = runTest {
        val server = Server(mapOf(get to off))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        assertEquals(false, s.active.value.food)
        server.answers[get] = 0 to ""
        s.view.reload()
        advanceUntilIdle()
        assertEquals(ActiveFunctions.ALL_ON, s.active.value)
        assertNull(s.known.value)
    }

    // B2 / A2 (store part): the line of a 409 stays after the re-read turns the mode to CONNECTED.
    @Test
    fun `the 409 line stays after the re-read answers CONNECTED`() = runTest {
        val conflict = 409 to """{"code":"GARMIN_CONNECTED","message":"x"}"""
        val server = Server(mapOf(get to (200 to Fixtures.adr33FunctionsPending), "PUT /api/functions/garmin" to conflict))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        assertEquals(dev.garmincoach.mobile.api.GarminMode.PENDING, s.mode())
        server.answers[get] = 200 to Fixtures.adr33FunctionsConnectedEvidence
        s.answerNoGarmin()
        advanceUntilIdle()
        assertEquals(dev.garmincoach.mobile.api.GarminMode.CONNECTED, s.mode(), "the re-read says a key is stored")
        assertEquals(FunctionsResult.GarminConnected, s.result.value)
    }

    @Test
    fun `the answer no Garmin sends NO and a 409 says a key is stored`() = runTest {
        val conflict = 409 to """{"code":"GARMIN_CONNECTED","message":"x"}"""
        val server = Server(mapOf(get to allOn, "PUT /api/functions/garmin" to conflict))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        val reads = server.count(get)
        s.answerNoGarmin()
        advanceUntilIdle()
        assertTrue(server.log.toList().any { it == "PUT /api/functions/garmin {\"answer\":\"NO\"}" }, server.log.toList().toString())
        assertEquals(FunctionsResult.GarminConnected, s.result.value)
        assertEquals(Lang.NL.onboarding["fn.error.GARMIN_CONNECTED"], FunctionsText.result(FunctionsResult.GarminConnected, Lang.NL))
        assertEquals(reads + 1, server.count(get), "the mode is read again after the 409")
        assertTrue(!s.answering.value)
    }

    @Test
    fun `a Garmin answer that fails otherwise offers a retry`() = runTest {
        val server = Server(mapOf(get to allOn, "PUT /api/functions/garmin" to (500 to "{}")))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        val reads = server.count(get)
        s.answerNoGarmin()
        advanceUntilIdle()
        assertEquals(FunctionsResult.AnswerFailed, s.result.value)
        assertTrue(FunctionsText.retryable(FunctionsResult.AnswerFailed))
        assertEquals(reads + 1, server.count(get), "a failed answer sends exactly one re-read")
    }

    // E58 contract check (A11): a 200 that lacks the mode or a switch is no view. A write with such a body failed: the switch is back, one read.
    @Test
    fun `a write answered 200 with an empty body is a failed write and sends one read`() = runTest {
        val server = Server(mapOf(get to off, "PUT /api/functions/weight" to (200 to "{}")))
        val s = store(server)
        s.onForeground()
        advanceUntilIdle()
        val reads = server.count(get)
        s.set(FunctionKey.WEIGHT, false)
        advanceUntilIdle()
        assertEquals(FunctionsResult.Failed(FunctionKey.WEIGHT, false), s.result.value)
        assertEquals(reads + 1, server.count(get))
        assertEquals(ActiveFunctions(week = false, food = false, weight = true), s.active.value, "nothing was applied")
    }

    @Test
    fun `a read answered 200 with a body that lacks the switches is all on and known stays empty`() = runTest {
        for (body in listOf("{}", """{"garmin":"CONNECTED"}""")) {
            val s = store(Server(mapOf(get to (200 to body))))
            s.onForeground()
            advanceUntilIdle()
            assertEquals(ActiveFunctions.ALL_ON, s.active.value, body)
            assertNull(s.known.value, body)
        }
    }

    @Test
    fun `a door to a function that is off is hidden`() {
        val a = ActiveFunctions(week = false, food = false, weight = false)
        for (t in listOf("food", "food:2026-12-01", "food-target", "food-add:2026-12-01", "food-edit:7", "food-body", "week", "week:next", "weight")) {
            assertTrue(a.hides(t), t)
        }
        for (t in listOf("today", "today:week", "coach", "coach:focus", "days", "journal", "settings:coach", "strength", "workout:9")) {
            assertTrue(!a.hides(t), t)
        }
        for (t in listOf("food", "week", "weight", "food-body")) assertTrue(!ActiveFunctions.ALL_ON.hides(t), "all on hides nothing: $t")
    }

    // ---- the consent card (section 3.4) ----

    private fun decode(json: String) = lenient.decodeFromString<FunctionsView>(json)

    @Test
    fun `the consent list is composed from coachSends and names what stays out`() {
        val v = decode(Fixtures.adr33FunctionsOff)
        val nl = FunctionsText.sends(v, Lang.NL) ?: error("no list")
        // E54: GOALS stands directly before the last part, so the variant without "en" is used.
        assertEquals("je herstel, hoe je je voelde, je trainingen en hoe ze gingen (goed of zwaar, zonder je notities), je gewicht, plekken die je meldde, je dagboek, je doelen, wat je over jezelf schreef en wat je de coach vertelt", nl)
        assertEquals("Weekplan en Eten: die gaan niet mee zolang ze uit staan.", FunctionsText.offList(v, Lang.NL))
        assertEquals("Week plan and Food: those don't go along while they're off.", FunctionsText.offList(v, Lang.EN))
    }

    @Test
    fun `one function off reads in the singular and none off has no line`() {
        val one = decode(Fixtures.adr33FunctionsOff).copy(coachOff = listOf("FOOD"))
        assertEquals("Eten: gaat niet mee zolang het uit staat.", FunctionsText.offList(one, Lang.NL))
        assertEquals("Food: doesn't go along while it's off.", FunctionsText.offList(one, Lang.EN))
        assertNull(FunctionsText.offList(one.copy(coachOff = emptyList()), Lang.NL))
        assertNull(FunctionsText.offList(null, Lang.NL))
    }

    @Test
    fun `three functions off join with a comma and en`() {
        val three = decode(Fixtures.adr33FunctionsOff).copy(coachOff = listOf("WEEK", "FOOD", "WEIGHT"))
        assertEquals("Weekplan, Eten en Gewicht: die gaan niet mee zolang ze uit staan.", FunctionsText.offList(three, Lang.NL))
    }

    @Test
    fun `an unknown coachSends code gives the full optin sends and an unknown coachOff code is dropped`() {
        val v = decode(Fixtures.adr33FunctionsOff).copy(coachSends = listOf("RECOVERY", "FUTURE_PART", "CHAT"), coachOff = listOf("FUTURE_FN", "FOOD"))
        // E60: a part the app has no word for must never be missing from the card: the caller then shows the whole ADR 0021 text.
        assertNull(FunctionsText.sends(v, Lang.NL), "null makes the card say optin.sends, which names everything the coach could get")
        assertNull(FunctionsText.sends(v, Lang.EN))
        assertEquals("Eten: gaat niet mee zolang het uit staat.", FunctionsText.offList(v, Lang.NL), "Staat uit only ever narrows: the unknown code is dropped")
        assertNull(FunctionsText.sends(v.copy(coachSends = listOf("FUTURE_PART")), Lang.NL))
        assertEquals("je herstel en wat je de coach vertelt", FunctionsText.sends(v.copy(coachSends = listOf("RECOVERY", "CHAT")), Lang.NL), "known codes still compose")
    }

    @Test
    fun `the last line of the card follows Weekplan`() {
        val weekOff = decode(Fixtures.adr33FunctionsOff)
        val weekOn = decode(Fixtures.adr33FunctionsFound)
        assertEquals("Je kunt hem altijd uitzetten. Zonder coach gaat er niets naar buiten.", FunctionsText.offNote(weekOff, Lang.NL))
        assertTrue(FunctionsText.offNote(weekOn, Lang.NL).contains("maken we je week"))
        assertTrue(FunctionsText.offNote(null, Lang.NL).contains("maken we je week"), "unknown reads as before")
    }
}
