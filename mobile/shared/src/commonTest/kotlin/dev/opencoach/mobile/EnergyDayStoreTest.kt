package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.state.DayStatus
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.state.EnergyPatternsStore
import dev.opencoach.mobile.state.LogResult
import dev.opencoach.mobile.state.LogTarget
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0034 E11b: the Energie day store. The names mirror the web's `useEnergyDay` and `EnergyDayView` behaviour: a read sent during a write
 * never applies, a retry of one tap keeps its id and takes the new time, an undo waits for every PUT of that id, the poll backs off 10 s then
 * 30 s then stops. The daily check's flow and card position: `BatteryStoreTest`.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EnergyDayStoreTest {
    private class Server(val scope: TestScope, answers: Map<String, Pair<Int, String>>, val delays: MutableMap<String, Long> = mutableMapOf()) {
        /** Delays for the next calls of one line, one each (the first call takes the first); then [delays] applies. */
        val delayQueue = mutableMapOf<String, MutableList<Long>>()
        val answers = answers.toMutableMap()
        val log = ConcurrentLog<String>()
        val arrivals = ConcurrentLog<Pair<String, Long>>()

        fun api() = OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += "$line ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                    arrivals += line to scope.testScheduler.currentTime
                    val wait = this@Server.delayQueue[line]?.removeFirstOrNull() ?: this@Server.delays[line]
                    val hit = this@Server.answers[line] ?: (200 to "{}")
                    if (wait != null) delay(wait)
                    if (hit.first == 0) throw IllegalStateException("offline")
                    if (hit.first == 204) respond("", HttpStatusCode.NoContent)
                    else respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )
        fun count(prefix: String) = log.toList().count { it.startsWith(prefix) }
    }

    private val day = Fixtures.adr34EnergyDayOkFine
    private val dayLine = "GET /api/energy/day"

    private fun saved(id: String, category: String, at: String) = 200 to """{"id":"$id","category":"$category","ownCategory":null,"at":"$at","minutes":null,"date":"2026-12-07"}"""

    private class Rig(val store: EnergyDayStore, val server: Server, val clock: Clock)
    private class Clock(var ms: Long)

    private fun TestScope.rig(
        answers: Map<String, Pair<Int, String>> = mapOf("GET /api/energy/day" to (200 to Fixtures.adr34EnergyDayOkFine)),
        hour: Int = 9,
        poll: Boolean = true,
        date: String? = null,
    ): Rig {
        val server = Server(this, answers)
        // 2026-12-07T13:50:00Z
        val clock = Clock(1_796_651_400_000L)
        var n = 0
        return Rig(EnergyDayStore(this, server.api(), date, poll, nowMs = { clock.ms }, hourOf = { hour }, newId = { "id-${++n}" }), server, clock)
    }

    @Test
    fun `the day loads and shows`() = runTest {
        val r = rig()
        r.store.load()
        advanceUntilIdle()
        assertEquals(DayStatus.READY, r.store.status.value)
        assertEquals("2026-12-07", r.store.day.value?.date)
    }

    @Test
    fun `a failed first read shows the error and a failed background read keeps the view`() = runTest {
        val r = rig(mapOf(dayLine to (500 to "{}")))
        r.store.load()
        advanceUntilIdle()
        assertEquals(DayStatus.ERROR, r.store.status.value)
        r.server.answers[dayLine] = 200 to day
        r.store.retry()
        advanceUntilIdle()
        assertEquals(DayStatus.READY, r.store.status.value)
        r.server.answers[dayLine] = 0 to ""
        assertFalse(r.store.read().also { advanceUntilIdle() })
        assertEquals(DayStatus.READY, r.store.status.value)
        assertEquals("2026-12-07", r.store.day.value?.date)
    }

    @Test
    fun `a read sent during a write never applies`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day), "PUT /api/energy/moments/id-1" to saved("id-1", "VISIT", "2026-12-07T13:50:00Z")))
        r.server.delays["PUT /api/energy/moments/id-1"] = 1000
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceTimeBy(100)
        r.store.read() // the server answers the day WITHOUT the new moment (it has not seen the PUT yet)
        advanceTimeBy(100)
        assertTrue(r.store.day.value?.moments?.any { it.id == "id-1" } == true, "the optimistic moment stays while the PUT is on its way")
        advanceUntilIdle()
    }

    // ---- ADR 0048 R25 (#61): a read dropped for a write is read again once, after the last write ended ----

    private val put1 = "PUT /api/energy/moments/id-1"
    private val put2 = "PUT /api/energy/moments/id-2"

    @Test
    fun `a read dropped during a write that succeeds is read again once after the write`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day), put1 to saved("id-1", "VISIT", "2026-12-07T13:50:00Z")))
        r.server.delays[put1] = 1000
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceTimeBy(100)
        r.store.read()
        advanceTimeBy(100)
        assertEquals(2, r.server.count(dayLine), "the first read and the dropped one; nothing owed while the write is on its way")
        advanceUntilIdle()
        assertEquals(3, r.server.count(dayLine), "one read after the write ended")
    }

    @Test
    fun `a write that fails answers its dropped read with its own one read and owes nothing to the next write`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day), put1 to (500 to "{}"), put2 to saved("id-2", "NAP", "2026-12-07T13:51:00Z")))
        r.server.delays[put1] = 1000
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceTimeBy(100)
        r.store.read()
        advanceUntilIdle()
        assertEquals(3, r.server.count(dayLine), "first read, the dropped one and the failure's one read")
        r.store.logNow(LogTarget(EnergyCategory.NAP, null))
        advanceUntilIdle()
        assertEquals(3, r.server.count(dayLine), "the failed write's owed read was settled by its own read: the next write adds none")
    }

    @Test
    fun `a write that succeeds with no read dropped sends no read`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day), put1 to saved("id-1", "VISIT", "2026-12-07T13:50:00Z")))
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceUntilIdle()
        assertEquals(1, r.server.count(dayLine), "only the first read: none was dropped")
    }

    @Test
    fun `two writes at once with a dropped read send one read after the last`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day), put1 to saved("id-1", "VISIT", "2026-12-07T13:50:00Z"), put2 to saved("id-2", "VISIT", "2026-12-07T13:51:00Z")))
        r.server.delays[put1] = 1000
        r.server.delays[put2] = 3000
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        r.store.logNow(LogTarget(EnergyCategory.NAP, null))
        advanceTimeBy(100)
        r.store.read()
        advanceTimeBy(1500)
        assertEquals(2, r.server.count(dayLine), "the first write ended, the second is still under way: nothing yet")
        advanceUntilIdle()
        assertEquals(3, r.server.count(dayLine), "one read after the last write")
    }

    @Test
    fun `a read sent before a write that answers after it ended is read at once`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day), put1 to saved("id-1", "VISIT", "2026-12-07T13:50:00Z")))
        r.server.delays[dayLine] = 2000
        r.store.load()
        advanceUntilIdle()
        val before = r.server.count(dayLine)
        r.store.load()
        advanceTimeBy(100)
        r.server.delays.remove(dayLine)
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceUntilIdle()
        assertEquals(before + 2, r.server.count(dayLine), "the slow read was dropped (sent before the write ended) and one read followed")
    }

    @Test
    fun `one tap logs at now with a client id and the row appears at once`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day), "PUT /api/energy/moments/id-1" to saved("id-1", "VISIT", "2026-12-07T13:50:00Z")))
        r.server.delays["PUT /api/energy/moments/id-1"] = 1000
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        assertTrue(r.store.day.value?.moments?.any { it.id == "id-1" } == true)
        val res = r.store.result.value
        assertIs<LogResult.Logged>(res)
        assertTrue(res.undo)
        advanceUntilIdle()
        assertEquals(1, r.server.count("PUT /api/energy/moments/id-1"))
        assertTrue(r.server.log.toList().first { it.startsWith("PUT") }.contains("\"at\":\"2026-12-07T13:50:00Z\""))
    }

    @Test
    fun `the undo verb goes after ten seconds and the line stays`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day), "PUT /api/energy/moments/id-1" to saved("id-1", "VISIT", "2026-12-07T13:50:00Z")))
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceTimeBy(9_000)
        assertTrue((r.store.result.value as LogResult.Logged).undo)
        advanceTimeBy(1_500)
        assertFalse((r.store.result.value as LogResult.Logged).undo)
    }

    @Test
    fun `a retry of the same tap keeps the id and takes the new time`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day)))
        r.server.answers["PUT /api/energy/moments/id-1"] = 500 to "{}"
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceUntilIdle()
        assertIs<LogResult.Failed>(r.store.result.value)
        assertTrue(r.store.day.value?.moments?.none { it.id == "id-1" } == true, "the failed row is gone")
        r.clock.ms += 20_000
        r.server.answers["PUT /api/energy/moments/id-1"] = saved("id-1", "VISIT", "2026-12-07T13:50:20Z")
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceUntilIdle()
        val puts = r.server.log.toList().filter { it.startsWith("PUT /api/energy/moments/") }
        assertEquals(2, puts.size)
        assertTrue(puts.all { it.startsWith("PUT /api/energy/moments/id-1") }, "the same id twice")
        assertTrue(puts[0].contains("13:50:00Z") && puts[1].contains("13:50:20Z"), "the new tap takes its own time: $puts")
    }

    @Test
    fun `another category after a failed tap gets a new id`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day)))
        r.server.answers["PUT /api/energy/moments/id-1"] = 500 to "{}"
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.NAP, null))
        advanceUntilIdle()
        assertTrue(r.server.log.toList().any { it.startsWith("PUT /api/energy/moments/id-2") })
    }

    @Test
    fun `an undo waits for every PUT of that id`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day), "PUT /api/energy/moments/id-1" to saved("id-1", "VISIT", "2026-12-07T13:50:00Z")))
        r.server.delays["PUT /api/energy/moments/id-1"] = 5000
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceTimeBy(1000)
        val logged = r.store.result.value as LogResult.Logged
        r.store.undoLog(logged)
        advanceUntilIdle()
        val del = r.server.arrivals.toList().first { it.first.startsWith("DELETE") }
        assertTrue(del.second >= 5000, "the DELETE arrived at ${del.second}, before the slow PUT ended")
        assertTrue(r.store.day.value?.moments?.none { it.id == "id-1" } == true)
    }

    @Test
    fun `an undo waits for both PUTs of a retried tap when the first is slower`() = runTest {
        val put = "PUT /api/energy/moments/id-1"
        val r = rig(mapOf(dayLine to (200 to day), put to saved("id-1", "VISIT", "2026-12-07T13:50:00Z")))
        r.server.delayQueue[put] = mutableListOf(5000L, 100L) // the first PUT is slow, the retry within 60 s is fast
        r.store.load()
        advanceUntilIdle()
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceTimeBy(1000)
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null)) // the same tap again: the same id
        advanceTimeBy(300)
        val logged = r.store.result.value as LogResult.Logged
        r.store.undoLog(logged)
        advanceUntilIdle()
        val arrivals = r.server.arrivals.toList()
        assertEquals(2, arrivals.count { it.first == put }, "two PUTs of the one id")
        val del = arrivals.first { it.first.startsWith("DELETE") }
        assertTrue(del.second >= 5000, "the DELETE arrived at ${del.second}, before the slow first PUT ended")
    }

    @Test
    fun `a failed write sends one read`() = runTest {
        val r = rig(mapOf(dayLine to (200 to day)))
        r.server.answers["PUT /api/energy/moments/id-1"] = 500 to "{}"
        r.store.load()
        advanceUntilIdle()
        val before = r.server.count(dayLine)
        r.store.logNow(LogTarget(EnergyCategory.VISIT, null))
        advanceUntilIdle()
        assertEquals(before + 1, r.server.count(dayLine))
    }

    @Test
    fun `a deleted moment comes back when the delete fails`() = runTest {
        val r = rig(mapOf(dayLine to (200 to Fixtures.adr34EnergyDayOkMixed)))
        r.store.load()
        advanceUntilIdle()
        val m: EnergyMoment = r.store.day.value!!.moments.first()
        r.server.answers["DELETE /api/energy/moments/${m.id}"] = 500 to "{}"
        r.store.deleteMoment(m)
        assertTrue(r.store.day.value!!.moments.none { it.id == m.id })
        advanceUntilIdle()
        assertTrue(r.store.day.value!!.moments.any { it.id == m.id })
        assertIs<LogResult.Error>(r.store.result.value)
    }

    @Test
    fun `the poll reads every five minutes while visible and stops when hidden`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        advanceTimeBy(1)
        assertEquals(1, r.server.count(dayLine))
        advanceTimeBy(5 * 60_000)
        assertEquals(2, r.server.count(dayLine))
        r.store.setVisible(false)
        advanceTimeBy(20 * 60_000)
        assertEquals(2, r.server.count(dayLine))
        r.store.setVisible(true)
        advanceTimeBy(1)
        assertEquals(3, r.server.count(dayLine), "back on the screen reads at once")
        r.store.setVisible(false)
        advanceUntilIdle()
    }

    @Test
    fun `a failed background read backs off 10 s then 30 s then stops`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        advanceTimeBy(1)
        r.server.answers[dayLine] = 0 to ""
        advanceTimeBy(5 * 60_000)
        assertEquals(2, r.server.count(dayLine))
        advanceTimeBy(10_000)
        assertEquals(3, r.server.count(dayLine))
        advanceTimeBy(30_000)
        assertEquals(4, r.server.count(dayLine))
        advanceTimeBy(60 * 60_000)
        assertEquals(4, r.server.count(dayLine), "after the second backoff the poll stops")
        r.store.setVisible(false)
        advanceUntilIdle()
    }

    @Test
    fun `the poll never runs for a past day`() = runTest {
        val r = rig(poll = false, date = "2026-12-06")
        r.store.setVisible(true)
        advanceTimeBy(30 * 60_000)
        assertEquals(0, r.server.count(dayLine))
        r.store.load()
        advanceUntilIdle()
        assertTrue(r.server.log.toList().any { it.startsWith("GET /api/energy/day") })
    }

    // the position of the daily check's card (16:00, decided once) is tested in BatteryStoreTest

    @Test
    fun `new moment ids are different version 4 UUIDs`() {
        val a = dev.opencoach.mobile.state.EnergyIds.newMomentId()
        val b = dev.opencoach.mobile.state.EnergyIds.newMomentId()
        assertNotEquals(a, b)
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(a), a)
    }

    @Test
    fun `the patterns page shows its error only while nothing was shown`() = runTest {
        val server = Server(this, mapOf("GET /api/energy/patterns" to (500 to "{}")))
        val p = EnergyPatternsStore(this, server.api())
        p.load()
        advanceUntilIdle()
        assertEquals(DayStatus.ERROR, p.status.value)
        server.answers["GET /api/energy/patterns"] = 200 to Fixtures.adr34EnergyPatternsOk
        p.retry()
        advanceUntilIdle()
        assertEquals(DayStatus.READY, p.status.value)
        server.answers["GET /api/energy/patterns"] = 500 to "{}"
        p.load()
        advanceUntilIdle()
        assertEquals(DayStatus.READY, p.status.value, "a later failure keeps the page")
    }
}
