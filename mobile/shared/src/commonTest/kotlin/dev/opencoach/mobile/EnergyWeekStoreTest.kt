package dev.opencoach.mobile

import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.WeekState
import dev.opencoach.mobile.state.EnergyWeekStore
import dev.opencoach.mobile.state.WeekLanding
import dev.opencoach.mobile.state.WeekStatus
import dev.opencoach.mobile.state.WeekStep
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0034 section 23.5 and design 2026-12-28-energy-week.md section 9 (the table of reads, focus and what is heard), line for line. A fake server answers with the ADR's
 * contract fixtures; its log is what the app sent. The pages: `ok` is the newest week (`earlier` 2026-12-08, no `later`), `earlier` the week before it (both set), `empty` a
 * page with no steps at all (the oldest page: the tapped button is gone).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EnergyWeekStoreTest {
    private val line = "/api/energy/week"
    private val ok = Fixtures.adr34EnergyWeekOk
    private val earlier = Fixtures.adr34EnergyWeekEarlier
    private val oldest = Fixtures.adr34EnergyWeekEmpty

    private class Server(val scope: TestScope) {
        /** The answers of a request line (`GET /api/energy/week?end=2026-12-08`), first in first out; the last one repeats. */
        val answers = mutableMapOf<String, MutableList<Pair<Int, String>>>()
        val delays = mutableMapOf<String, MutableList<Long>>()
        val log = ConcurrentLog<String>()

        /** The answers the rig gives by default: the first `on` of a test for the same request replaces them. */
        val fresh = mutableSetOf<String>()

        fun default(request: String, body: String) { answers[request] = mutableListOf(200 to body); fresh += request }
        fun on(request: String, status: Int, body: String) {
            if (fresh.remove(request)) answers.remove(request)
            answers.getOrPut(request) { mutableListOf() } += status to body
        }
        fun slow(request: String, vararg ms: Long) { delays.getOrPut(request) { mutableListOf() } += ms.toList() }

        fun api() = OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val request = "${req.method.value} ${req.url.encodedPath}" + (req.url.parameters["end"]?.let { "?end=$it" } ?: "")
                    log += request
                    val queue = this@Server.answers[request]
                    val hit = (if (queue != null && queue.size > 1) queue.removeFirst() else queue?.firstOrNull()) ?: (200 to "{}")
                    this@Server.delays[request]?.removeFirstOrNull()?.let { delay(it) }
                    respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )

        fun count(prefix: String) = log.toList().count { it.startsWith(prefix) }
    }

    private class Rig(val store: EnergyWeekStore, val server: Server, val clock: LongArray)

    private val first = "GET /api/energy/week"
    private fun step(end: String) = "GET /api/energy/week?end=$end"

    private fun TestScope.rig(configure: Server.() -> Unit = {}): Rig {
        val server = Server(this).apply { default(first, ok); default(step("2026-12-08"), earlier); default(step("2026-12-15"), ok); configure() }
        val clock = longArrayOf(1_000_000L)
        // the page is on show with nothing over it, as in the app; a test that needs it away says so
        return Rig(EnergyWeekStore(this, server.api(), nowMs = { clock[0] }).also { it.setVisible(true) }, server, clock)
    }

    private fun TestScope.opened(configure: Server.() -> Unit = {}): Rig = rig(configure).also { it.store.open(); advanceUntilIdle() }

    private fun TestScope.settle(ms: Long) { advanceTimeBy(ms); runCurrent() }

    // ---- open ----

    @Test
    fun `the door reads the newest seven days without an end and says nothing`() = runTest {
        val r = rig()
        r.store.open()
        assertEquals(WeekStatus.LOADING, r.store.status.value)
        advanceUntilIdle()
        assertEquals(listOf(first), r.server.log.toList())
        assertEquals(WeekStatus.READY, r.store.status.value)
        assertEquals("2026-12-09", r.store.data.value?.from)
        assertNull(r.store.landing.value, "opening moves no focus and says nothing")
    }

    @Test
    fun `the door drops an older page and asks for the newest again`() = runTest {
        val r = opened()
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertEquals("2026-12-02", r.store.data.value?.from)
        r.store.open()
        assertNull(r.store.data.value, "no old page that moves under a reader: the grey blocks")
        advanceUntilIdle()
        assertEquals(listOf(first, step("2026-12-08"), first), r.server.log.toList())
        assertEquals("2026-12-09", r.store.data.value?.from)
        assertNull(r.store.busy.value)
    }

    // ---- the steps ----

    @Test
    fun `a step asks for the date that was offered and the old page stays whole until it lands`() = runTest {
        val r = opened { slow(step("2026-12-08"), 2_000) }
        r.store.step(WeekStep.EARLIER)
        runCurrent()
        assertEquals(WeekStep.EARLIER, r.store.busy.value)
        assertEquals("2026-12-09", r.store.data.value?.from, "the old page stays")
        settle(2_100)
        assertEquals("2026-12-02", r.store.data.value?.from)
        assertNull(r.store.busy.value)
        assertEquals(step("2026-12-08"), r.server.log.last())
    }

    @Test
    fun `a second tap while a step is under way sends nothing`() = runTest {
        val r = opened { slow(step("2026-12-08"), 2_000) }
        r.store.step(WeekStep.EARLIER)
        runCurrent()
        r.store.step(WeekStep.EARLIER)
        r.store.step(WeekStep.LATER)
        r.store.retryStep()
        r.store.cameToFront()
        settle(100)
        assertEquals(1, r.server.count("GET /api/energy/week?end="), "one request for the step")
        assertEquals(2, r.server.log.size)
    }

    @Test
    fun `a button that is not offered does nothing`() = runTest {
        val r = opened()
        r.store.step(WeekStep.LATER)
        advanceUntilIdle()
        assertEquals(1, r.server.log.size, "the newest page has no later")
        assertNull(r.store.busy.value)
    }

    @Test
    fun `a step that lands says the new period once when the tapped button is still there`() = runTest {
        val r = opened()
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertEquals(WeekLanding(1, announce = true, focusPeriod = false), r.store.landing.value)
        assertEquals("2026-12-02", r.store.data.value?.from)
    }

    @Test
    fun `a step whose tapped button is gone gives focus to the period and is not also a message`() = runTest {
        val r = opened { on(step("2026-12-08"), 200, oldest) }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertEquals(WeekLanding(1, announce = false, focusPeriod = true), r.store.landing.value)
    }

    @Test
    fun `later gone gives focus to the period too`() = runTest {
        val r = opened()
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        // Later was tapped and the page it comes to has no later: it is the newest week again
        r.store.step(WeekStep.LATER)
        advanceUntilIdle()
        assertEquals(WeekLanding(2, announce = false, focusPeriod = true), r.store.landing.value)
    }

    @Test
    fun `a step that fails keeps the old page and the line and the button asks again`() = runTest {
        val r = opened { on(step("2026-12-08"), 500, "{}"); on(step("2026-12-08"), 200, earlier) }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertEquals(WeekStep.EARLIER, r.store.stepFailed.value)
        assertNull(r.store.busy.value)
        assertEquals("2026-12-09", r.store.data.value?.from)
        assertEquals(WeekStatus.READY, r.store.status.value)
        assertNull(r.store.landing.value, "a failure moves no focus: it stays on the button")
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertNull(r.store.stepFailed.value, "the line goes when a read lands")
        assertEquals("2026-12-02", r.store.data.value?.from)
    }

    @Test
    fun `Opnieuw under the steps asks the failed step once more and focus goes to the period when it lands`() = runTest {
        val r = opened { on(step("2026-12-08"), 500, "{}"); on(step("2026-12-08"), 200, earlier) }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        r.store.retryStep()
        advanceUntilIdle()
        assertEquals(3, r.server.log.size)
        assertEquals(WeekLanding(1, announce = false, focusPeriod = true), r.store.landing.value)
        assertNull(r.store.stepFailed.value)
        r.store.retryStep()
        advanceUntilIdle()
        assertEquals(3, r.server.log.size, "no failed step: Opnieuw asks nothing")
    }

    @Test
    fun `Opnieuw that fails again keeps its line`() = runTest {
        val r = opened { on(step("2026-12-08"), 500, "{}") }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        r.store.retryStep()
        advanceUntilIdle()
        assertEquals(WeekStep.EARLIER, r.store.stepFailed.value)
        assertNull(r.store.busy.value)
        assertNull(r.store.landing.value)
    }

    @Test
    fun `a step that answers 400 reads the first page without an end`() = runTest {
        val r = opened {
            on(step("2026-12-08"), 400, """{"code":"INVALID_PARAMETER"}""")
            on(first, 200, ok)
        }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertEquals(listOf(first, step("2026-12-08"), first), r.server.log.toList())
        assertEquals("2026-12-09", r.store.data.value?.from)
        assertNull(r.store.stepFailed.value)
        assertNull(r.store.busy.value)
    }

    @Test
    fun `a 400 that is followed by a failure is a failed step and Opnieuw asks for the first page without an end`() = runTest {
        val r = opened {
            on(step("2026-12-08"), 400, "{}")
            on(first, 200, ok); on(first, 500, "{}"); on(first, 200, ok)
        }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertEquals(WeekStep.EARLIER, r.store.stepFailed.value)
        assertEquals("2026-12-09", r.store.data.value?.from)
        assertEquals(listOf(first, step("2026-12-08"), first), r.server.log.toList())
        r.store.retryStep()
        advanceUntilIdle()
        // the page that was asked for is out of range: Opnieuw asks for the first page, not for that date again
        assertEquals(listOf(first, step("2026-12-08"), first, first), r.server.log.toList())
        assertNull(r.store.stepFailed.value)
        assertNull(r.store.busy.value)
        assertTrue(r.store.landing.value?.focusPeriod == true)
    }

    @Test
    fun `Opnieuw after an ordinary failed step asks the date of that step`() = runTest {
        val r = opened { on(step("2026-12-08"), 500, "{}"); on(step("2026-12-08"), 200, earlier) }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertEquals(WeekStep.EARLIER, r.store.stepFailed.value)
        r.store.retryStep()
        advanceUntilIdle()
        assertEquals(listOf(first, step("2026-12-08"), step("2026-12-08")), r.server.log.toList())
        assertEquals("2026-12-02", r.store.data.value?.from)
    }

    @Test
    fun `a second failure in a row is counted again so that the error line is heard anew and focus does not move`() = runTest {
        val r = opened { on(step("2026-12-08"), 500, "{}") }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertEquals(1, r.store.failures.value)
        r.store.retryStep()
        advanceUntilIdle()
        assertEquals(2, r.store.failures.value)
        assertEquals(WeekStep.EARLIER, r.store.stepFailed.value)
        assertNull(r.store.landing.value, "focus stays on the button")
    }

    @Test
    fun `a failed read on return is not counted and says nothing`() = runTest {
        val r = opened()
        r.server.answers[first] = mutableListOf(500 to "{}")
        r.clock[0] += 60_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(0, r.store.failures.value)
    }

    @Test
    fun `a read that lands while the page is not on show announces nothing and moves no focus and nothing is kept for later`() = runTest {
        val r = opened { slow(step("2026-12-08"), 2_000) }
        r.store.step(WeekStep.EARLIER)
        runCurrent()
        r.store.setVisible(false)
        settle(2_100)
        assertEquals("2026-12-02", r.store.data.value?.from, "the page itself is current")
        assertNull(r.store.landing.value)
        r.store.setVisible(true)
        advanceUntilIdle()
        assertNull(r.store.landing.value, "dropped, not kept for the next time it is on show")
    }

    @Test
    fun `a return read of a page whose tapped button is still there leaves the last landing as it was`() = runTest {
        val r = opened()
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        val before = r.store.landing.value
        r.clock[0] += 60_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(before, r.store.landing.value, "the page of 2 to 8 December stays and nothing new lands for the reader")
    }

    @Test
    fun `a 404 on a step is a failed step and never an old server`() = runTest {
        val r = opened { on(step("2026-12-08"), 404, "{}") }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertEquals(WeekStep.EARLIER, r.store.stepFailed.value)
        assertEquals(WeekStatus.READY, r.store.status.value)
    }

    // ---- the first read ----

    @Test
    fun `a first read that fails shows the error and Opnieuw reads again with focus on the first heading`() = runTest {
        val r = rig { answers.remove(first); on(first, 500, "{}"); on(first, 200, ok) }
        r.store.open()
        advanceUntilIdle()
        assertEquals(WeekStatus.ERROR, r.store.status.value)
        r.store.retry()
        assertTrue(r.store.retrying.value, "the button stays while it is under way")
        assertEquals(WeekStatus.ERROR, r.store.status.value)
        advanceUntilIdle()
        assertEquals(WeekStatus.READY, r.store.status.value)
        assertEquals(WeekLanding(1, announce = false, focusPeriod = true), r.store.landing.value)
        assertTrue(!r.store.retrying.value)
    }

    @Test
    fun `Opnieuw that fails again stays on the button`() = runTest {
        val r = rig { answers.remove(first); on(first, 500, "{}") }
        r.store.open()
        advanceUntilIdle()
        r.store.retry()
        advanceUntilIdle()
        assertEquals(WeekStatus.ERROR, r.store.status.value)
        assertTrue(!r.store.retrying.value)
        assertNull(r.store.landing.value, "focus stays on the button")
        assertEquals(2, r.server.log.size)
    }

    @Test
    fun `a second Opnieuw while the first is under way sends nothing`() = runTest {
        val r = rig { answers.remove(first); on(first, 500, "{}"); on(first, 200, ok); slow(first, 0, 3_000) }
        r.store.open()
        advanceUntilIdle()
        r.store.retry()
        runCurrent()
        r.store.retry()
        r.store.retry()
        settle(3_100)
        assertEquals(2, r.server.log.size)
    }

    @Test
    fun `an old server that answers 404 is its own state without a retry`() = runTest {
        val r = rig { answers.remove(first); on(first, 404, "{}") }
        r.store.open()
        advanceUntilIdle()
        assertEquals(WeekStatus.OLD, r.store.status.value)
        r.store.retry()
        advanceUntilIdle()
        assertEquals(1, r.server.log.size, "no retry for a server that does not know the page")
        assertEquals(WeekStatus.OLD, r.store.status.value)
    }

    @Test
    fun `an answer the page cannot read is an error and not a page`() = runTest {
        val r = rig { answers.remove(first); on(first, 200, """{"state":"OK","from":"2026-12-09","to":"2026-12-15","days":[]}""") }
        r.store.open()
        advanceUntilIdle()
        assertEquals(WeekStatus.ERROR, r.store.status.value)
        val unknown = rig { answers.remove(first); on(first, 200, """{"state":"NEWER"}""") }
        unknown.store.open()
        advanceUntilIdle()
        assertEquals(WeekStatus.ERROR, unknown.store.status.value)
    }

    @Test
    fun `a consent that is missing is a page of its own and a consent given reads again with focus on the first heading`() = runTest {
        val r = rig { answers.remove(first); on(first, 200, Fixtures.adr34EnergyWeekConsentMissing); on(first, 200, ok) }
        r.store.open()
        advanceUntilIdle()
        assertEquals(WeekState.CONSENT_MISSING, r.store.data.value?.state)
        assertEquals(WeekStatus.READY, r.store.status.value)
        r.store.open(afterConsent = true)
        advanceUntilIdle()
        assertEquals(WeekState.OK, r.store.data.value?.state)
        assertEquals(WeekLanding(1, announce = false, focusPeriod = true), r.store.landing.value)
        assertEquals(listOf(first, first), r.server.log.toList(), "without an end, as open")
    }

    // ---- an answer that lands late ----

    @Test
    fun `an answer that lands late is dropped and never replaces a newer one`() = runTest {
        // the first read of the door is slow (older); the second is quick (newer): the older one lands last and is dropped
        val r = rig { answers.remove(first); on(first, 200, earlier); on(first, 200, ok); slow(first, 5_000, 100) }
        r.store.open()
        runCurrent()
        r.store.open()
        settle(200)
        assertEquals("2026-12-09", r.store.data.value?.from, "the newer answer (ok) is on show")
        settle(5_000)
        assertEquals("2026-12-09", r.store.data.value?.from, "the older answer (earlier) landed late and was dropped")
        assertEquals(WeekStatus.READY, r.store.status.value)
    }

    @Test
    fun `a failure that lands late changes nothing`() = runTest {
        val r = rig { answers.remove(first); on(first, 500, "{}"); on(first, 200, ok); slow(first, 5_000, 100) }
        r.store.open()
        runCurrent()
        r.store.open()
        settle(200)
        settle(5_000)
        assertEquals(WeekStatus.READY, r.store.status.value)
        assertEquals("2026-12-09", r.store.data.value?.from)
    }

    // ---- back on the page ----

    @Test
    fun `back on the page within 30 seconds reads nothing`() = runTest {
        val r = opened()
        r.store.setVisible(true)
        r.clock[0] += 29_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(1, r.server.log.size)
    }

    @Test
    fun `back on the page after 30 seconds reads the first page without an end and says nothing`() = runTest {
        val r = opened()
        r.store.setVisible(true)
        r.clock[0] += 31_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(listOf(first, first), r.server.log.toList())
        assertNull(r.store.landing.value, "quiet")
        // and the answer it got counts as the last: a second return at once reads nothing
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(2, r.server.log.size)
    }

    @Test
    fun `back on an older page reads that page and stays there`() = runTest {
        val r = opened()
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        r.store.setVisible(true)
        r.clock[0] += 31_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(step("2026-12-08"), r.server.log.last(), "the page that stands there: its own last day")
        assertEquals("2026-12-02", r.store.data.value?.from, "the page stays where it is")
    }

    @Test
    fun `a page that is not on show does not read on return`() = runTest {
        val r = opened()
        r.store.setVisible(false)
        r.clock[0] += 60_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(1, r.server.log.size)
        // the app's front word came while the page was hidden and the page is on show again a while later: a tab change alone reads nothing
        r.clock[0] += 5_000
        r.store.setVisible(true)
        r.store.setVisible(false)
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(1, r.server.log.size)
    }

    @Test
    fun `a return read while a step is under way sends nothing and the step is the newer one`() = runTest {
        val r = opened { slow(step("2026-12-08"), 2_000) }
        r.store.setVisible(true)
        r.store.step(WeekStep.EARLIER)
        runCurrent()
        r.clock[0] += 40_000
        r.store.cameToFront()
        settle(2_100)
        assertEquals(2, r.server.log.size)
        assertEquals("2026-12-02", r.store.data.value?.from)
    }

    @Test
    fun `a return read that was sent before a step lands after it and is dropped`() = runTest {
        val r = opened()
        r.server.slow(first, 3_000)
        r.store.setVisible(true)
        r.clock[0] += 31_000
        r.store.cameToFront()
        runCurrent()
        // the return read is under way and slow; the person taps Eerder (the step is the newer one)
        r.store.step(WeekStep.EARLIER)
        settle(3_500)
        assertEquals("2026-12-02", r.store.data.value?.from, "the older return answer did not replace the step's page")
        assertNull(r.store.busy.value)
    }

    @Test
    fun `a return read that fails changes nothing`() = runTest {
        val r = opened { on(first, 200, ok); on(first, 500, "{}") }
        r.store.setVisible(true)
        r.clock[0] += 31_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(WeekStatus.READY, r.store.status.value)
        assertEquals("2026-12-09", r.store.data.value?.from)
        assertNull(r.store.stepFailed.value)
        assertNull(r.store.landing.value)
    }

    @Test
    fun `a return read that lands does not move focus unless the element is gone`() = runTest {
        val r = opened()
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        val before = r.store.landing.value
        r.store.setVisible(true)
        r.clock[0] += 31_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(before, r.store.landing.value, "does not move; says nothing")
        // the page it reads now has no earlier: the button that was tapped is gone, focus goes to the period
        r.server.answers[step("2026-12-08")] = mutableListOf(200 to oldest)
        r.clock[0] += 31_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(WeekLanding(2, announce = false, focusPeriod = true, scrolls = false), r.store.landing.value, "the period, without scrolling")
    }

    @Test
    fun `a step that fails and then a return read lands clears the line`() = runTest {
        val r = opened { on(step("2026-12-08"), 500, "{}") }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        assertEquals(WeekStep.EARLIER, r.store.stepFailed.value)
        r.store.setVisible(true)
        r.clock[0] += 31_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertNull(r.store.stepFailed.value, "the line goes when a read lands")
    }

    // ---- the shell's word that the page is on show (the page's own composition does not run behind another tab) ----

    @Test
    fun `a page the shell says is hidden drops a landing although its own composition says it is on show`() = runTest {
        val r = opened { slow(step("2026-12-08"), 2_000) }
        r.store.step(WeekStep.EARLIER)
        runCurrent()
        r.store.setShellShown(false)
        settle(2_100)
        assertEquals("2026-12-02", r.store.data.value?.from, "the page itself is current")
        assertNull(r.store.landing.value, "nothing is announced and no focus moves behind another tab")
        r.store.setShellShown(true)
        advanceUntilIdle()
        assertNull(r.store.landing.value, "and it is not kept for when the page comes back")
    }

    @Test
    fun `the front word before the shell's word still reads on return and so does the other order`() = runTest {
        val r = opened()
        // in the background the shell says hidden; back in the foreground the front word comes first
        r.store.setShellShown(false)
        r.clock[0] += 60_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(1, r.server.log.size, "not on show yet: nothing is sent")
        r.store.setShellShown(true)
        advanceUntilIdle()
        assertEquals(listOf(first, first), r.server.log.toList(), "the shell's word follows at once: the read is made")
        // the other order: the shell's word first
        r.store.setShellShown(false)
        r.clock[0] += 60_000
        r.store.setShellShown(true)
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(3, r.server.log.size)
    }

    /** Away: the shell and the page's own composition both say hidden. Back, the three words come in the order given, each time exactly one read. */
    private fun TestScope.threeWords(order: List<String>, gapMs: Long = 100, composeLateMs: Long = 0): Int {
        val r = opened()
        r.store.setVisible(false)
        r.store.setShellShown(false)
        r.clock[0] += 60_000
        order.forEachIndexed { i, word ->
            if (i == order.lastIndex) r.clock[0] += composeLateMs else r.clock[0] += gapMs
            when (word) { "front" -> r.store.cameToFront(); "shell" -> r.store.setShellShown(true); else -> r.store.setVisible(true) }
        }
        advanceUntilIdle()
        return r.server.log.size
    }

    @Test
    fun `the return read is made in each of the three orders of the front the shell and the composition and exactly once`() = runTest {
        assertEquals(2, threeWords(listOf("front", "shell", "composition")), "front, shell, composition")
        assertEquals(2, threeWords(listOf("shell", "front", "composition")), "shell, front, composition")
        assertEquals(2, threeWords(listOf("shell", "composition", "front")), "shell, composition, front")
    }

    @Test
    fun `a slow first frame after the resume does not lose the return read because the limit runs only between the front and the shell`() = runTest {
        assertEquals(2, threeWords(listOf("front", "shell", "composition"), composeLateMs = 10_000))
        assertEquals(2, threeWords(listOf("shell", "front", "composition"), composeLateMs = 10_000))
    }

    @Test
    fun `a page hidden again before the last word reads nothing`() = runTest {
        val r = opened()
        r.store.setVisible(false)
        r.store.setShellShown(false)
        r.clock[0] += 60_000
        r.store.cameToFront()
        r.store.setShellShown(true)
        r.store.setShellShown(false)
        r.store.setVisible(true)
        advanceUntilIdle()
        assertEquals(1, r.server.log.size, "hidden again: the front word is dropped")
        // and a front word that is older than the limit when the shell's word comes is no return either
        val old = opened()
        old.store.setVisible(false)
        old.store.setShellShown(false)
        old.clock[0] += 60_000
        old.store.cameToFront()
        old.clock[0] += 5_000
        old.store.setShellShown(true)
        old.store.setVisible(true)
        advanceUntilIdle()
        assertEquals(1, old.server.log.size)
    }

    @Test
    fun `a tab change alone and a return within 30 seconds read nothing`() = runTest {
        val r = opened()
        r.store.setShellShown(false)
        r.clock[0] += 60_000
        r.store.setShellShown(true)
        advanceUntilIdle()
        assertEquals(1, r.server.log.size, "the page was only hidden by a tab: no front word, no read")
        val within = opened()
        within.store.setShellShown(false)
        within.clock[0] += 10_000
        within.store.cameToFront()
        within.store.setShellShown(true)
        advanceUntilIdle()
        assertEquals(1, within.server.log.size, "a return within 30 seconds reads nothing")
    }

    // ---- a return read moves the focus only when this very read took the focused button away ----

    @Test
    fun `Eerder then Later and a return read on the newest page moves no focus on any return`() = runTest {
        val r = opened()
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        r.store.step(WeekStep.LATER)
        advanceUntilIdle()
        // back on the newest page: no Later there, and the tapped button was gone already
        val landed = r.store.landing.value
        assertEquals(WeekLanding(2, announce = false, focusPeriod = true), landed)
        repeat(2) {
            r.clock[0] += 31_000
            r.store.cameToFront()
            advanceUntilIdle()
            assertEquals(landed, r.store.landing.value, "a return read takes away nothing that stood there: no new landing")
        }
    }

    // ---- an older read never lands inside a newer action ----

    @Test
    fun `a return read that lands before the step it was sent ahead of changes nothing and the step stays under way`() = runTest {
        val r = opened { slow(step("2026-12-08"), 3_000) }
        r.server.slow(first, 1_000)
        r.clock[0] += 31_000
        r.store.cameToFront()
        runCurrent()
        r.store.step(WeekStep.EARLIER)
        runCurrent()
        settle(1_100)
        assertEquals(WeekStep.EARLIER, r.store.busy.value, "the older return answer did not end the step")
        assertEquals("2026-12-09", r.store.data.value?.from)
        r.store.step(WeekStep.EARLIER)
        runCurrent()
        assertEquals(1, r.server.count(step("2026-12-08")), "a second tap meanwhile sends nothing")
        settle(2_500)
        assertNull(r.store.busy.value)
        assertEquals("2026-12-02", r.store.data.value?.from)
        assertEquals(WeekLanding(1, announce = true, focusPeriod = false), r.store.landing.value, "the period is said once")
    }

    @Test
    fun `a step that was sent before the door opened again never lands`() = runTest {
        // the step's answer is the quicker one: it lands while the door's read is still under way
        val r = opened { slow(step("2026-12-08"), 500) }
        r.server.slow(first, 1_000)
        r.store.step(WeekStep.EARLIER)
        runCurrent()
        r.store.open()
        runCurrent()
        settle(600)
        assertNull(r.store.data.value, "the old step's week is not shown on the page that was opened again")
        assertNull(r.store.landing.value, "and not announced")
        advanceUntilIdle()
        assertEquals("2026-12-09", r.store.data.value?.from, "the newest page, not the week the old step asked for")
        assertNull(r.store.busy.value)
        assertNull(r.store.landing.value, "the old step announces nothing")
        assertNull(r.store.stepFailed.value)
    }

    @Test
    fun `a step that fails late after the door opened again sets no line on the new page and sends no follow-up read`() = runTest {
        val r = opened {
            on(step("2026-12-08"), 400, """{"code":"INVALID_PARAMETER"}""")
            slow(step("2026-12-08"), 3_000)
        }
        r.store.step(WeekStep.EARLIER)
        runCurrent()
        r.store.open()
        advanceUntilIdle()
        assertNull(r.store.stepFailed.value)
        assertEquals(2, r.server.log.toList().count { it == first }, "the door's two reads only: the 400's follow-up read of the old step was never sent")
        assertEquals("2026-12-09", r.store.data.value?.from)
    }

    @Test
    fun `a second return read is not sent while the first is under way`() = runTest {
        val r = opened()
        r.server.slow(first, 2_000)
        r.clock[0] += 31_000
        r.store.cameToFront()
        runCurrent()
        r.clock[0] += 31_000
        r.store.cameToFront()
        advanceUntilIdle()
        assertEquals(2, r.server.log.size)
    }

    // ---- the line and its button stay until a read lands ----

    @Test
    fun `during a retry of a step the line stays and a failure is heard again`() = runTest {
        val r = opened { on(step("2026-12-08"), 500, "{}") }
        r.store.step(WeekStep.EARLIER)
        advanceUntilIdle()
        val heard = r.store.failures.value
        r.server.slow(step("2026-12-08"), 1_000)
        r.store.retryStep()
        runCurrent()
        assertEquals(WeekStep.EARLIER, r.store.busy.value)
        assertEquals(WeekStep.EARLIER, r.store.stepFailed.value, "the tapped button and its line do not go at the tap")
        advanceUntilIdle()
        assertEquals(WeekStep.EARLIER, r.store.stepFailed.value)
        assertEquals(heard + 1, r.store.failures.value, "a second failure in a row is heard anew")
    }
}
