package dev.opencoach.mobile

import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.FunctionsWire
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.settings.PlanningKept
import dev.opencoach.mobile.state.FunctionsResult
import dev.opencoach.mobile.state.FunctionsStore
import dev.opencoach.mobile.state.PlanningTapState
import dev.opencoach.mobile.text.FunctionsText
import dev.opencoach.mobile.text.PlanningLine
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
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0051 step 1, the contract and the store behind the question: the `adr51-*` fixtures decode strictly (the ADR's own, copied by the tool), an
 * older server has no `planning`, and the functions store owns the answer for the setup, the card and the switch (newest tap wins, a failed save falls
 * back to the last confirmed value, nothing is sent to a server that does not know it, the Friday is kept before it is sent).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlanningStoreTest {
    private val strict = Json { ignoreUnknownKeys = false }
    private val get = "GET /api/functions"
    private val put = "PUT /api/functions/planning"
    private val asked = "PUT /api/functions/planning/asked"

    // ---- the contract ----

    @Test
    fun `the five fixtures of the ADR decode strictly with every field of planning`() {
        val ask = strict.decodeFromString<FunctionsView>(Fixtures.adr51FunctionsPlanningAsk).planning
        assertEquals(dev.opencoach.mobile.api.PlanningView(on = false, chosen = false, ask = true, nextOn = "2026-12-06"), ask)
        val never = strict.decodeFromString<FunctionsView>(Fixtures.adr51FunctionsPlanningNever).planning
        assertEquals(dev.opencoach.mobile.api.PlanningView(on = false, chosen = false, ask = false, nextOn = "2026-12-13"), never)
        val yes = strict.decodeFromString<FunctionsView>(Fixtures.adr51FunctionsPlanningYes)
        assertEquals(true, yes.planning?.on)
        assertEquals(true, yes.planning?.chosen)
        assertEquals(false, yes.planning?.ask)
        val no = strict.decodeFromString<FunctionsView>(Fixtures.adr51FunctionsPlanningNo).planning
        assertEquals(true, no?.chosen)
        assertEquals(false, no?.on)
        val weekOff = strict.decodeFromString<FunctionsView>(Fixtures.adr51FunctionsPlanningWeekOff)
        assertEquals(false, weekOff.week.on)
        assertEquals(true, weekOff.planning?.on)
    }

    @Test
    fun `the strict wire mirror reads the same fixtures and passes planning on`() {
        val wire = strict.decodeFromString<FunctionsWire>(Fixtures.adr51FunctionsPlanningAsk)
        assertEquals(true, wire.view().planning?.ask)
    }

    @Test
    fun `an older server sends no planning and the view says so`() {
        val without = JsonObject(Json.parseToJsonElement(Fixtures.adr51FunctionsPlanningAsk).jsonObject - "planning").toString()
        assertNull(strict.decodeFromString<FunctionsView>(without).planning)
        assertNull(strict.decodeFromString<FunctionsWire>(without).view().planning)
    }

    // ---- the store ----

    private class Script(val answers: MutableMap<String, Pair<Int, String>>) {
        val log = ConcurrentLog<String>()
        val queued = mutableMapOf<String, ArrayDeque<Pair<Long, Pair<Int, String>>>>()
        fun queue(line: String, afterMs: Long, answer: Pair<Int, String>) { queued.getOrPut(line) { ArrayDeque() }.addLast(afterMs to answer) }
        fun api(scope: TestScope) = OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += "$line ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                    val next = queued[line]?.removeFirstOrNull()
                    val hit = next?.second ?: answers[line] ?: (200 to "{}")
                    next?.first?.let { delay(it) }
                    if (hit.first == 0) throw IllegalStateException("offline")
                    respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )
        fun count(prefix: String) = log.toList().count { it.startsWith(prefix) }
    }

    private class Rig(val scope: TestScope, val script: Script, var today: String, val prefs: InMemoryStore = InMemoryStore()) {
        val store = FunctionsStore(scope, script.api(scope), todayDate = { today }, kept = PlanningKept(prefs))
    }

    private fun TestScope.rig(vararg answers: Pair<String, Pair<Int, String>>, today: String = "2026-12-05") =
        Rig(this, Script(mutableMapOf(*answers)), today)

    private val ask = 200 to Fixtures.adr51FunctionsPlanningAsk
    private val yes = 200 to Fixtures.adr51FunctionsPlanningYes
    private val no = 200 to Fixtures.adr51FunctionsPlanningNo

    private suspend fun TestScope.read(r: Rig) { r.store.onForeground(); advanceUntilIdle() }

    @Test
    fun `a yes is saved with one PUT and the answer is the live view with the proposal's moment`() = runTest {
        val r = rig(get to ask, put to yes)
        read(r)
        r.store.savePlanning(true)
        advanceUntilIdle()
        assertEquals(listOf("PUT /api/functions/planning {\"on\":true}"), r.script.log.filter { it.startsWith("PUT") })
        assertEquals(true, r.store.live.value?.view?.planning?.on)
        val tap = assertNotNull(r.store.planningTap.value)
        assertEquals(PlanningTapState.DONE, tap.state)
        assertEquals(PlanningLine.SUNDAY, tap.line, "Saturday: the first proposal comes on Sunday")
    }

    @Test
    fun `the line names tonight on a Sunday before 18 00 and next Sunday after it`() = runTest {
        // the yes fixture's nextOn is 2026-12-06 or 2026-12-13; the same answer with each, on the Sunday itself
        val nextSunday = rig(get to ask, put to (200 to Fixtures.adr51FunctionsPlanningYes.replace(Regex("\"nextOn\"\\s*:\\s*\"[0-9-]+\""), "\"nextOn\" : \"2026-12-13\"")), today = "2026-12-06")
        read(nextSunday)
        nextSunday.store.savePlanning(true)
        advanceUntilIdle()
        assertEquals(PlanningLine.NEXT, nextSunday.store.planningTap.value?.line)
        val asTonight = rig(get to ask, put to (200 to Fixtures.adr51FunctionsPlanningYes.replace(Regex("\"nextOn\"\\s*:\\s*\"[0-9-]+\""), "\"nextOn\" : \"2026-12-06\"")), today = "2026-12-06")
        read(asTonight)
        asTonight.store.savePlanning(true)
        advanceUntilIdle()
        assertEquals(PlanningLine.TONIGHT, asTonight.store.planningTap.value?.line)
    }

    @Test
    fun `a yes that also turned Weekplan on says so`() = runTest {
        val r = rig(get to (200 to Fixtures.adr51FunctionsPlanningWeekOff), put to yes)
        read(r)
        r.store.savePlanning(true)
        advanceUntilIdle()
        assertEquals(PlanningLine.WEEK, r.store.planningTap.value?.line)
    }

    @Test
    fun `a no says the plan stays`() = runTest {
        val r = rig(get to ask, put to no)
        read(r)
        r.store.savePlanning(false)
        advanceUntilIdle()
        assertEquals(PlanningLine.OFF, r.store.planningTap.value?.line)
        assertEquals(false, r.store.live.value?.view?.planning?.on)
        assertEquals(true, r.store.live.value?.view?.planning?.chosen)
    }

    @Test
    fun `the newest tap wins when the answers come out of order`() = runTest {
        val r = rig(get to ask)
        read(r)
        r.script.queue(put, 100, yes)
        r.script.queue(put, 10, no)
        r.store.savePlanning(true)
        r.store.savePlanning(false)
        runCurrent()
        advanceTimeBy(50)
        assertEquals(false, r.store.live.value?.view?.planning?.on, "the later tap's answer came first and stands")
        advanceUntilIdle()
        assertEquals(false, r.store.live.value?.view?.planning?.on, "the older answer lands late and changes nothing")
        val tap = assertNotNull(r.store.planningTap.value)
        assertEquals(2L, tap.n)
        assertEquals(false, tap.on)
        assertEquals(PlanningLine.OFF, tap.line)
    }

    @Test
    fun `an older tap that fails after a newer one is saved changes nothing`() = runTest {
        val r = rig(get to ask)
        read(r)
        r.script.answers[get] = yes // the server has stored the newer yes when the failed one makes the app read again
        r.script.queue(put, 100, 500 to "{}")
        r.script.queue(put, 10, yes)
        r.store.savePlanning(false)
        r.store.savePlanning(true)
        advanceUntilIdle()
        val tap = assertNotNull(r.store.planningTap.value)
        assertEquals(PlanningTapState.DONE, tap.state, "the newest tap's result is not covered by the older failure")
        assertEquals(true, r.store.live.value?.view?.planning?.on)
    }

    @Test
    fun `a failed save gives back the last value the server confirmed and Opnieuw repeats the last tap`() = runTest {
        val r = rig(get to yes, put to (500 to "{}"))
        read(r)
        r.store.savePlanning(false)
        advanceUntilIdle()
        val tap = assertNotNull(r.store.planningTap.value)
        assertEquals(PlanningTapState.FAILED, tap.state)
        assertEquals(true, r.store.live.value?.view?.planning?.on, "still the confirmed yes: nothing says it was saved")
        r.script.answers[put] = no
        r.store.retryPlanning()
        advanceUntilIdle()
        assertEquals(PlanningTapState.DONE, r.store.planningTap.value?.state)
        assertEquals(false, r.script.log.filter { it.startsWith("PUT") }.last().contains("true"), "the retry repeated the no")
        assertEquals(false, r.store.live.value?.view?.planning?.on)
    }

    @Test
    fun `a failure reads the functions once more`() = runTest {
        val r = rig(get to ask, put to (0 to ""))
        read(r)
        val before = r.script.count("GET")
        r.store.savePlanning(true)
        advanceUntilIdle()
        assertEquals(before + 1, r.script.count("GET"))
    }

    @Test
    fun `a server without planning is sent nothing`() = runTest {
        val without = JsonObject(Json.parseToJsonElement(Fixtures.adr51FunctionsPlanningAsk).jsonObject - "planning").toString()
        val r = rig(get to (200 to without), put to yes, asked to yes)
        read(r)
        r.store.savePlanning(true)
        r.store.reportAsked("2026-12-04")
        r.store.sendAsked("2026-12-04")
        advanceUntilIdle()
        assertEquals(0, r.script.count("PUT"), "no PUT of any kind goes to an older server")
        assertNull(r.store.planningTap.value)
    }

    @Test
    fun `nothing is sent before the functions were read`() = runTest {
        val r = rig(get to ask, put to yes)
        r.store.savePlanning(true)
        advanceUntilIdle()
        assertEquals(0, r.script.count("PUT"))
    }

    @Test
    fun `the Friday is kept on the device before the report leaves`() = runTest {
        val r = rig(get to ask, asked to (200 to "{}"))
        read(r)
        r.store.reportAsked("2026-12-04")
        assertEquals("2026-12-04", PlanningKept(r.prefs).friday(), "kept at once")
        assertEquals(0, r.script.count("PUT"), "and not yet sent")
        advanceUntilIdle()
        assertEquals(listOf("PUT /api/functions/planning/asked {\"friday\":\"2026-12-04\"}"), r.script.log.filter { it.startsWith("PUT") })
    }

    @Test
    fun `a report that is lost leaves the kept Friday behind and changes no view`() = runTest {
        val r = rig(get to ask, asked to (0 to ""))
        read(r)
        val seq = r.store.live.value?.seq
        r.store.reportAsked("2026-12-04")
        advanceUntilIdle()
        assertEquals("2026-12-04", r.store.keptFriday())
        assertEquals(seq, r.store.live.value?.seq, "the answer of the report is not applied")
    }

    @Test
    fun `the live answer carries the local day it was read on and survives a failed read`() = runTest {
        val r = rig(get to ask, today = "2026-12-04")
        read(r)
        assertEquals("2026-12-04", r.store.live.value?.day)
        r.today = "2026-12-05"
        r.script.answers[get] = 500 to "{}"
        r.store.onForeground()
        advanceUntilIdle()
        assertEquals("2026-12-04", r.store.live.value?.day, "an open card keeps its answer when a read fails")
        assertEquals(true, r.store.live.value?.view?.planning?.ask)
    }

    // H11: Vandaag's own soft read (`functions.view.reloadIfStale()`, TodayScreen) is what reads an answer of an earlier local day again: Loader.isStale
    // treats a new calendar day as stale (FreshnessTest) and a read that never happened too; the live answer then carries today's day.
    @Test
    fun `the soft read of Vandaag reads when no answer is there and not again while it is fresh`() = runTest {
        val r = rig(get to ask, today = "2026-12-05")
        r.store.view.reloadIfStale()
        advanceUntilIdle()
        assertEquals(1, r.script.count("GET"))
        assertEquals("2026-12-05", r.store.live.value?.day)
        r.store.view.reloadIfStale()
        advanceUntilIdle()
        assertEquals(1, r.script.count("GET"), "an answer of today is enough")
    }

    // ---- the switch: the page's one result line ----

    @Test
    fun `the switch's save is the page's result line and Opnieuw asks the same again`() = runTest {
        val r = rig(get to ask, put to (500 to "{}"))
        read(r)
        r.store.savePlanning(true, viaSwitch = true)
        advanceUntilIdle()
        assertEquals(FunctionsResult.PlanningFailed(true), r.store.result.value)
        assertEquals(Lang.NL.onboarding["fn.saveFailed"], FunctionsText.result(FunctionsResult.PlanningFailed(true), Lang.NL))
        assertTrue(FunctionsText.retryable(FunctionsResult.PlanningFailed(true)))
        assertTrue(!FunctionsText.retryable(FunctionsResult.PlanningFailed(true, refused = true)))
        r.script.answers[put] = yes
        r.store.retry()
        advanceUntilIdle()
        val done = r.store.result.value as FunctionsResult.PlanningDone
        assertEquals(true, done.on)
        assertEquals(PlanningLine.SUNDAY, done.line)
        assertEquals(2, r.script.count("PUT /api/functions/planning {\"on\":true}"), "failed once, then saved once")
    }

    @Test
    fun `a tap on the card or the setup leaves the page's result line alone`() = runTest {
        val r = rig(get to ask, put to yes)
        read(r)
        r.store.savePlanning(true)
        advanceUntilIdle()
        assertNull(r.store.result.value)
    }
}
