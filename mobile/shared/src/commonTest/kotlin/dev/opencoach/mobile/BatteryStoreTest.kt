package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Batteries
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.text.BatteryShown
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
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0035 BT5: the daily check in the app's day store. The names mirror the web's `frontend/tests/energy/batteries.test.tsx`: one tap saves only
 * that statement and moves on, a failed save stays and says not saved, closing keeps the answers, skip stores nothing, back shows the stored
 * answer, the tenth screen asks about the limit, a date error closes the flow and reads again, the date passing closes it, the card moves up
 * after 16:00, and an older write's body never replaces a newer one. The old check endpoints are never called.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BatteryStoreTest {
    private class Server(val scope: TestScope, answers: Map<String, Pair<Int, String>>) {
        val answers = answers.toMutableMap()
        /** Answers for the next calls of one line, one each; then [answers] applies. */
        val queue = mutableMapOf<String, MutableList<Pair<Int, String>>>()
        val delays = mutableMapOf<String, Long>()
        val delayQueue = mutableMapOf<String, MutableList<Long>>()
        val log = ConcurrentLog<String>()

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
                    if (hit.first == 0) throw IllegalStateException("offline")
                    respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )
        fun count(prefix: String) = log.toList().count { it.startsWith(prefix) }
    }

    private class Rig(val store: EnergyDayStore, val server: Server)

    private val dayLine = "GET /api/energy/day"
    private val putLine = "PUT /api/energy/batteries/2026-12-07"

    /** The same date read again once it is closed: the past-day fixture (answers, not editable) on today's date, as the web's test does. */
    private val closedToday = Fixtures.adr35BatteryDayPast.replace("2026-12-03", "2026-12-07")

    private fun TestScope.rig(
        day: String = Fixtures.adr35BatteryDayNew,
        hour: Int = 9,
        poll: Boolean = true,
        date: String? = null,
        extra: Map<String, Pair<Int, String>> = emptyMap(),
    ): Rig {
        val server = Server(this, mapOf(dayLine to (200 to day), putLine to (200 to Fixtures.adr35BatteryPut200)) + extra)
        return Rig(EnergyDayStore(this, server.api(), date, poll, nowMs = { 1_796_651_400_000L }, hourOf = { hour }, newId = { "id-x" }), server)
    }

    private fun TestScope.opened(day: String = Fixtures.adr35BatteryDayNew, start: Int = 0, hour: Int = 9, extra: Map<String, Pair<Int, String>> = emptyMap()): Rig {
        val r = rig(day, hour, extra = extra)
        r.store.load()
        advanceUntilIdle()
        r.store.openFlow(start)
        return r
    }

    private fun Rig.batteries(): Batteries = assertNotNull(store.day.value?.batteries)

    /** The `batteries` object of a day fixture as a PUT's 200 body (the same shape, as the day gave it). */
    private fun batteriesOf(day: String): String = ApiJson.parseToJsonElement(day).jsonObject.getValue("batteries").toString()

    /** The day as a server without batteries gives it. */
    private fun noBatteries(day: String): String = JsonObject(ApiJson.parseToJsonElement(day).jsonObject + ("batteries" to JsonNull)).toString()

    @Test
    fun `one tap saves only that statement and moves on`() = runTest {
        val r = opened()
        r.store.choose(2)
        assertEquals(2, r.store.checkFlow.value?.busy, "the tapped answer is on its way")
        advanceUntilIdle()
        assertEquals(listOf("$putLine {\"answers\":{\"BODY_STRENGTH\":2}}"), r.server.log.toList().filter { it.startsWith("PUT") })
        val f = assertNotNull(r.store.checkFlow.value)
        assertEquals(1, f.step)
        assertNull(f.busy)
        assertTrue(f.saved, "Opgeslagen. shows on the next screen")
        assertEquals(Fixtures.adr35BatteryPut200.let { ApiJson.decodeFromString<Batteries>(it).answered }, r.batteries().answered, "the 200 body is the day's new state (no follow-up read)")
        assertEquals(1, r.server.count(dayLine))
        assertEquals(0, r.server.count("PUT /api/energy/check"), "the old check endpoints are never called")
        assertEquals(0, r.server.count("DELETE /api/energy/check"))
    }

    @Test
    fun `a failed save stays and says not saved`() = runTest {
        val r = opened(extra = mapOf(putLine to (500 to "{}")))
        val reads = r.server.count(dayLine)
        r.store.choose(3)
        advanceUntilIdle()
        val f = assertNotNull(r.store.checkFlow.value)
        assertEquals(0, f.step, "the screen stays")
        assertEquals(3, f.failed)
        assertNull(f.busy)
        assertFalse(f.saved)
        assertNull(r.batteries().items[0].answer, "the tapped answer is not shown as stored")
        assertEquals(reads + 1, r.server.count(dayLine), "a failed write sends one read")
        // "Opnieuw" sends the same answer again; on 200 the flow moves on
        r.server.answers[putLine] = 200 to Fixtures.adr35BatteryPut200
        r.store.retryChoose()
        advanceUntilIdle()
        assertEquals(2, r.server.count(putLine))
        assertEquals(1, r.store.checkFlow.value?.step)
        assertNull(r.store.checkFlow.value?.failed)
    }

    @Test
    fun `the backend not being reachable is the same failure line`() = runTest {
        val r = opened(extra = mapOf(putLine to (0 to "")))
        r.store.choose(1)
        advanceUntilIdle()
        assertEquals(1, r.store.checkFlow.value?.failed)
        assertEquals(0, r.store.checkFlow.value?.step)
    }

    @Test
    fun `any other 400 stays on the screen as not saved`() = runTest {
        val r = opened(extra = mapOf(putLine to (400 to Fixtures.adr35BatteryPutInvalid)))
        r.store.choose(1)
        advanceUntilIdle()
        assertEquals(1, r.store.checkFlow.value?.failed, "only a date error closes the flow")
        assertFalse(r.store.dateError.value)
    }

    @Test
    fun `a PUT answer that breaks the contract is a failed save`() = runTest {
        val broken = Fixtures.adr35BatteryPut200.replace("\"answer\" : 3", "\"answer\" : 7")
        assertTrue(broken != Fixtures.adr35BatteryPut200)
        val r = opened(extra = mapOf(putLine to (200 to broken)))
        r.store.choose(1)
        advanceUntilIdle()
        assertEquals(1, r.store.checkFlow.value?.failed)
        assertEquals(0, r.store.checkFlow.value?.step)
    }

    @Test
    fun `closing keeps what was answered and the card offers to continue at the first open statement`() = runTest {
        val r = opened(Fixtures.adr35BatteryDayPartial, start = 2)
        val before = r.batteries()
        r.store.closeFlow()
        assertNull(r.store.checkFlow.value)
        assertEquals(before, r.batteries(), "nothing is lost or changed by closing")
        assertEquals(0, r.server.count("PUT"))
        assertEquals(1, r.store.headingFocus.value, "focus goes to the card's heading")
        // a tap, then Sluiten: the answers stay and the card says where to continue
        r.store.openFlow(2)
        r.store.choose(2)
        advanceUntilIdle()
        r.store.closeFlow()
        assertEquals(2, r.store.headingFocus.value)
        assertEquals(BatteryShown.firstOpen(r.batteries()), BatteryShown.card(r.batteries(), null, false, false)?.verbStart)
    }

    @Test
    fun `skip stores nothing and moves on`() = runTest {
        val r = opened()
        r.store.next()
        val f = assertNotNull(r.store.checkFlow.value)
        assertEquals(1, f.step)
        assertFalse(f.saved, "no cue after a skip")
        assertEquals(0, r.server.count("PUT"))
        assertNull(r.batteries().items[0].answer, "a skipped statement stays unanswered")
    }

    @Test
    fun `back shows the stored answer selected`() = runTest {
        val r = opened(Fixtures.adr35BatteryDayPartial, start = 1)
        r.store.next()
        r.store.back()
        val f = assertNotNull(r.store.checkFlow.value)
        assertEquals(1, f.step)
        assertEquals(2, BatteryShown.stored(r.batteries(), f.step), "the stored answer of BODY_AFTER_BREAK")
        assertFalse(f.saved)
        r.store.back()
        r.store.back()
        assertEquals(0, r.store.checkFlow.value?.step, "no Vorige on screen 1")
    }

    @Test
    fun `tapping the stored answer moves on without a request and still says saved`() = runTest {
        val r = opened(Fixtures.adr35BatteryDayPartial)
        r.store.choose(3) // BODY_STRENGTH is stored as 3
        val f = assertNotNull(r.store.checkFlow.value)
        assertEquals(1, f.step)
        assertTrue(f.saved)
        advanceUntilIdle()
        assertEquals(0, r.server.count("PUT"))
    }

    @Test
    fun `during a request a second tap and the other verbs send nothing and Sluiten stays active`() = runTest {
        val r = opened()
        r.server.delays[putLine] = 1_000
        r.store.choose(1)
        advanceTimeBy(100)
        r.store.choose(2)
        r.store.next()
        r.store.back()
        assertEquals(1, r.store.checkFlow.value?.busy, "still the first tap")
        assertEquals(0, r.store.checkFlow.value?.step)
        r.store.closeFlow() // does not cancel the request
        assertNull(r.store.checkFlow.value)
        advanceUntilIdle()
        assertEquals(1, r.server.count("PUT"), "one request at a time: the second tap sent nothing")
        assertEquals(ApiJson.decodeFromString<Batteries>(Fixtures.adr35BatteryPut200).answered, r.batteries().answered, "the day takes the 200 body though the flow is closed")
        assertNull(r.store.checkFlow.value, "a late answer opens and moves nothing")
    }

    @Test
    fun `the tenth screen asks about the limit`() = runTest {
        val r = opened(start = 9)
        val b = r.batteries()
        assertEquals(9, BatteryShown.lastStep(b))
        assertTrue(BatteryShown.screen(dev.opencoach.mobile.i18n.Lang.NL, b, 9, false).tenth)
        r.store.choose(1) // Nee
        advanceUntilIdle()
        assertEquals("$putLine {\"overLimit\":false}", r.server.log.toList().single { it.startsWith("PUT") })
        assertNull(r.store.checkFlow.value, "the flow closes after the tenth screen")
        assertEquals(1, r.store.headingFocus.value)
        // the 200 body stored Nee: it shows selected, and Ja replaces it
        r.store.openFlow(9)
        assertEquals(1, BatteryShown.stored(r.batteries(), 9))
        r.store.choose(0) // Ja
        advanceUntilIdle()
        assertTrue(r.server.log.toList().contains("$putLine {\"overLimit\":true}"))
    }

    @Test
    fun `skipping the tenth screen closes the flow and stores nothing`() = runTest {
        val r = opened(start = 9)
        r.store.next()
        assertNull(r.store.checkFlow.value)
        assertEquals(1, r.store.headingFocus.value)
        assertEquals(0, r.server.count("PUT"))
    }

    @Test
    fun `a date error closes the flow and reloads the day`() = runTest {
        val r = opened(extra = mapOf(putLine to (400 to Fixtures.adr35BatteryPutInvalid.replace("\"item\"", "\"date\""))))
        val reads = r.server.count(dayLine)
        r.server.answers[dayLine] = 200 to closedToday // what a read answers once the date can no longer be changed
        r.store.choose(2)
        advanceUntilIdle()
        assertNull(r.store.checkFlow.value, "the flow closes")
        assertTrue(r.store.dateError.value, "the card says battery.error.date")
        assertEquals(reads + 1, r.server.count(dayLine), "the day is read again")
        assertEquals(1, r.store.headingFocus.value)
        assertFalse(r.batteries().editable)
        // a card for a date with nothing stored keeps its heading and the words (B8)
        val plan = assertNotNull(BatteryShown.card(null, null, false, dateError = true))
        assertTrue(plan.heading && plan.alert && plan.verb == null)
        // opening again is refused while the error stands
        r.store.openFlow(0)
        assertNull(r.store.checkFlow.value)
    }

    @Test
    fun `the date passing closes the open flow`() = runTest {
        val r = opened(Fixtures.adr35BatteryDayPartial, start = 2)
        assertNotNull(r.store.checkFlow.value)
        // the poll after midnight reads the next date: the old flow at its old step must not stay
        r.server.answers[dayLine] = 200 to Fixtures.adr35BatteryDayNew.replace("2026-12-07", "2026-12-08")
        r.store.read()
        advanceUntilIdle()
        assertEquals("2026-12-08", r.store.day.value?.date)
        assertNull(r.store.checkFlow.value)
        assertEquals(1, r.store.headingFocus.value, "the new date's card takes focus on its heading")
        assertFalse(r.store.dateError.value)
    }

    @Test
    fun `a date error from an earlier date is gone when the date changes`() = runTest {
        val r = opened(extra = mapOf(putLine to (400 to Fixtures.adr35BatteryPutInvalid.replace("\"item\"", "\"date\""))))
        r.server.answers[dayLine] = 200 to closedToday
        r.store.choose(2)
        advanceUntilIdle()
        assertTrue(r.store.dateError.value)
        r.server.answers[dayLine] = 200 to Fixtures.adr35BatteryDayNew.replace("2026-12-07", "2026-12-08")
        r.store.read()
        advanceUntilIdle()
        assertFalse(r.store.dateError.value)
    }

    @Test
    fun `a refused consent closes the flow and the re-read shows the terms again`() = runTest {
        val r = opened(extra = mapOf(putLine to (409 to """{"code":"ENERGY_CONSENT_REQUIRED","status":409}""")))
        r.server.answers[dayLine] = 200 to Fixtures.adr34EnergyDayConsentMissing
        r.store.choose(2)
        advanceUntilIdle()
        assertNull(r.store.checkFlow.value, "the whole screen gives way to the terms")
        assertEquals("CONSENT_MISSING", r.store.day.value?.state?.name)
    }

    @Test
    fun `yesterday statements and the yesterday path`() = runTest {
        val yesterday = Fixtures.adr35BatteryDayNew.replace("2026-12-07", "2026-12-06")
        val server = Server(this, mapOf(dayLine to (200 to yesterday), "PUT /api/energy/batteries/2026-12-06" to (200 to Fixtures.adr35BatteryPut200)))
        val store = EnergyDayStore(this, server.api(), "2026-12-06", false, nowMs = { 1_796_651_400_000L }, hourOf = { 9 }, newId = { "id-x" })
        store.load()
        advanceUntilIdle()
        assertTrue(store.yesterday)
        store.openFlow(0)
        store.choose(4)
        advanceUntilIdle()
        assertEquals(1, server.count("PUT /api/energy/batteries/2026-12-06 {\"answers\":{\"BODY_STRENGTH\":4}}"))
        assertEquals(0, server.count("PUT /api/energy/batteries/2026-12-07"))
        val b = assertNotNull(store.day.value?.batteries)
        val nl = BatteryShown.screen(dev.opencoach.mobile.i18n.Lang.NL, b, 0, yesterday = true)
        assertEquals("Mijn lichaam had gisteren genoeg kracht voor wat ik deed.", nl.statement)
        assertEquals("Kies hoe goed deze zin klopt voor gisteren.", nl.hint)
    }

    @Test
    fun `the card moves up after 16 00 until it is complete`() = runTest {
        val late = rig(Fixtures.adr35BatteryDayPartial, hour = 17)
        late.store.load()
        advanceUntilIdle()
        assertEquals(true, late.store.checkUp.value)
        val early = rig(Fixtures.adr35BatteryDayPartial, hour = 15)
        early.store.load()
        advanceUntilIdle()
        assertEquals(false, early.store.checkUp.value)
        val done = rig(Fixtures.adr35BatteryDayComplete, hour = 20)
        done.store.load()
        advanceUntilIdle()
        assertEquals(false, done.store.checkUp.value, "complete: the card stays in its place")
        val noCard = rig(noBatteries(Fixtures.adr35BatteryDayNew), hour = 20)
        noCard.store.load()
        advanceUntilIdle()
        assertEquals(false, noCard.store.checkUp.value, "no card (an older server): nothing moves up")
    }

    @Test
    fun `the card position is decided once the consent is not missing and never moves`() = runTest {
        val r = rig(Fixtures.adr34EnergyDayConsentMissing, hour = 17)
        r.store.load()
        advanceUntilIdle()
        assertNull(r.store.checkUp.value, "not decided while the consent is missing")
        r.server.answers[dayLine] = 200 to Fixtures.adr35BatteryDayNew
        r.store.read()
        advanceUntilIdle()
        assertEquals(true, r.store.checkUp.value)
        r.server.answers[dayLine] = 200 to Fixtures.adr35BatteryDayComplete
        r.store.read()
        advanceUntilIdle()
        assertEquals(true, r.store.checkUp.value, "a card that became complete does not move while the page is open")
    }

    @Test
    fun `responses out of order never let the older write's body replace the newer one`() = runTest {
        val r = opened()
        val newer = batteriesOf(Fixtures.adr35BatteryDayComplete)
        // the server holds the newer state, so the one read B10 sends after a dropped body (below) agrees with it
        r.server.answers[dayLine] = 200 to Fixtures.adr35BatteryDayComplete
        // the first tap's answer (3 of 10) is slow; the second tap's answer (the complete day) is quick
        r.server.queue[putLine] = mutableListOf(200 to Fixtures.adr35BatteryPut200, 200 to newer)
        r.server.delayQueue[putLine] = mutableListOf(1_000L, 50L)
        r.store.choose(1)
        advanceTimeBy(10)
        r.store.closeFlow() // Sluiten does not cancel the first request
        r.store.openFlow(1)
        r.store.choose(2)
        advanceUntilIdle()
        assertEquals(2, r.server.count("PUT"))
        val want = ApiJson.decodeFromString<Batteries>(newer).answered
        assertTrue(want != ApiJson.decodeFromString<Batteries>(Fixtures.adr35BatteryPut200).answered, "the two bodies differ")
        assertEquals(want, r.batteries().answered, "the newer write's body stands; the slow older body is dropped")
        // the slow first answer arrives last and changes no screen: the flow stays on the screen the second tap moved to (flow id guard)
        val f = assertNotNull(r.store.checkFlow.value)
        assertEquals(2, f.step, "the late answer of the first flow did not move the second one on")
        assertTrue(f.saved, "and the second tap's own cue stands")
        assertNull(f.busy)
    }

    // B10 (ADR 0035 7.9): the older write's slow body is dropped and the newer write failed, so what the server holds is unknown: one read once both settled
    @Test
    fun `a dropped body is followed by one read when the last write has settled`() = runTest {
        val r = opened()
        r.server.answers[dayLine] = 200 to Fixtures.adr35BatteryDayComplete
        r.server.queue[putLine] = mutableListOf(200 to Fixtures.adr35BatteryPut200, 500 to """{"title":"x"}""")
        r.server.delayQueue[putLine] = mutableListOf(1_000L, 50L)
        r.store.choose(1)
        advanceTimeBy(10)
        r.store.closeFlow()
        r.store.openFlow(1)
        r.store.choose(2)
        advanceUntilIdle()
        assertEquals(2, r.server.count("PUT"))
        assertEquals(3, r.server.count(dayLine), "the first load, the failed write's own read (thrown away while the first write ran) and the one read after both settled")
        assertEquals(ApiJson.decodeFromString<Batteries>(Fixtures.adr35BatteryDayComplete.let { batteriesOf(it) }).answered, r.batteries().answered, "the day shows what the server holds")
    }

    @Test
    fun `a read sent during a tap never replaces the batteries after it`() = runTest {
        val r = opened()
        r.server.delays[putLine] = 1_000
        r.server.delays[dayLine] = 2_000 // the read arrives AFTER the PUT's 200
        r.store.choose(1)
        advanceTimeBy(100)
        // the server answers this read WITHOUT the new answer (it has not seen the PUT yet), and every later one with it
        r.server.queue[dayLine] = mutableListOf(200 to Fixtures.adr35BatteryDayNew)
        r.server.answers[dayLine] = 200 to JsonObject(
            ApiJson.parseToJsonElement(Fixtures.adr35BatteryDayNew).jsonObject + ("batteries" to ApiJson.parseToJsonElement(Fixtures.adr35BatteryPut200)),
        ).toString()
        r.store.read()
        val saved = ApiJson.decodeFromString<Batteries>(Fixtures.adr35BatteryPut200).answered
        assertEquals(saved, r.batteries().answered, "the late stale read did not replace the body")
        advanceUntilIdle()
        assertEquals(3, r.server.count(dayLine), "the first load, the stale read and the one it is owed (ADR 0048 R25)")
        assertEquals(saved, r.batteries().answered)
    }

    // closing a sheet cancels its save: the read that save threw away is still owed (ADR 0048 R25)
    @Test
    fun `a write called off pays the read it dropped and sends none when nothing was dropped`() = runTest {
        val r = opened()
        val quiet = launch { r.store.write { delay(1_000) } }
        advanceTimeBy(100)
        quiet.cancel()
        advanceUntilIdle()
        assertEquals(1, r.server.count(dayLine), "nothing was owed: only the first load")
        val closed = launch { r.store.write { delay(1_000) } }
        advanceTimeBy(100)
        r.store.read() // lands during the write and is thrown away
        closed.cancel()
        advanceUntilIdle()
        assertEquals(3, r.server.count(dayLine), "the first load, the dropped read and the one it is owed")
    }

    @Test
    fun `a day of a server without batteries has no card and no flow`() = runTest {
        val r = rig(noBatteries(Fixtures.adr35BatteryDayNew))
        r.store.load()
        advanceUntilIdle()
        assertNull(r.store.day.value?.batteries)
        r.store.openFlow(0)
        assertNull(r.store.checkFlow.value)
        assertNull(BatteryShown.card(null, r.store.day.value?.check, false, false))
    }
}
