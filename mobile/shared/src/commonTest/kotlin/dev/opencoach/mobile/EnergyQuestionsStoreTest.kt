package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyQuestion
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.state.FocusTarget
import dev.opencoach.mobile.state.LogResult
import dev.opencoach.mobile.state.LogTarget
import dev.opencoach.mobile.state.QuestionAnchor
import dev.opencoach.mobile.state.QuestionFail
import dev.opencoach.mobile.state.SaidKind
import dev.opencoach.mobile.state.anchor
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0034 section 20.14 (batch 339-D): the questions in [EnergyDayStore]. The cases carry the names of the web's `questions.test.tsx` (the review's
 * M1-M5, S2-S7 and nits); each is one cell of the state table or one bullet under it.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EnergyQuestionsStoreTest {
    private val q1 = "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b01" // NAP 09:00-09:40Z, 40 minutes
    private val q2 = "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b02" // DOWN 11:00-11:45Z, 52 -> 43
    private val dayLine = "GET /api/energy/day"
    private val visit = LogTarget(EnergyCategory.VISIT, null)
    private val nap = LogTarget(EnergyCategory.NAP, null)

    /** The ADR fixture of the day with questions, keeping only the questions named (the fixture's own moment stays). */
    private fun dayJson(vararg keep: String, date: String? = null, withAnswer: Boolean = false): String {
        val o = ApiJson.parseToJsonElement(Fixtures.adr34EnergyDayQuestions).jsonObject
        val qs = o.getValue("questions").jsonArray.filter { it.jsonObject.getValue("id").jsonPrimitive.content in keep }
        // the day after a tile was stored: the answer's moment is on it (what the quiet read brings)
        val answer = """{"id":"id-1","category":"VISIT","ownCategory":null,"at":"2026-12-07T09:00:00Z","minutes":40,"asked":true}"""
        val moments = if (withAnswer) JsonArray(o.getValue("moments").jsonArray + ApiJson.parseToJsonElement(answer)) else o.getValue("moments")
        val base = o + ("questions" to JsonArray(qs)) + ("moments" to moments)
        return JsonObject(if (date != null) base + ("date" to kotlinx.serialization.json.JsonPrimitive(date)) else base).toString()
    }

    private fun movedJson(id: String, at: String, minutes: Int?, category: String = "VISIT", asked: Boolean = true) =
        200 to """{"id":"$id","category":"$category","ownCategory":null,"at":"$at","minutes":${minutes ?: "null"},"date":"2026-12-07","asked":$asked}"""

    private class Srv(val scope: TestScope) {
        val answers = mutableMapOf<String, MutableList<Pair<Int, String>>>()
        val delays = mutableMapOf<String, MutableList<Long>>()
        val log = ConcurrentLog<String>()
        val arrivals = ConcurrentLog<Pair<String, Long>>()

        /** The next calls of a line answer in this order; the last answer repeats. */
        fun on(line: String, vararg a: Pair<Int, String>) { answers[line] = a.toMutableList() }
        fun slow(line: String, vararg ms: Long) { delays[line] = ms.toMutableList() }

        fun api() = OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += "${req.method.value} ${req.url.encodedPath}${if (req.url.encodedQuery.isEmpty()) "" else "?" + req.url.encodedQuery} ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                    arrivals += line to scope.testScheduler.currentTime
                    val wait = delays[line]?.let { if (it.size > 1) it.removeFirst() else it.firstOrNull() }
                    val queue = answers[line]
                    val hit = queue?.let { if (it.size > 1) it.removeFirst() else it.first() } ?: (200 to "{}")
                    if (wait != null) delay(wait)
                    if (hit.first == 0) throw IllegalStateException("offline")
                    if (hit.first == 204) respond("", HttpStatusCode.NoContent)
                    else respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )

        fun reads() = log.filter { it.startsWith(dayLinePrefix) }
        fun count(prefix: String) = log.count { it.startsWith(prefix) }
        fun at(line: String) = arrivals.filter { it.first == line }.map { it.second }
        private val dayLinePrefix = "GET /api/energy/day"
    }

    private class Rig(val store: EnergyDayStore, val srv: Srv, val clock: LongArray)

    private fun TestScope.rig(poll: Boolean = true, date: String? = null, day: String = dayJson(q1, q2)): Rig {
        val srv = Srv(this)
        srv.on(dayLine, 200 to day)
        val clock = longArrayOf(1_796_651_400_000L) // 2026-12-07T13:50:00Z
        var n = 0
        return Rig(EnergyDayStore(this, srv.api(), date, poll, nowMs = { clock[0] }, hourOf = { 9 }, newId = { "id-${++n}" }), srv, clock)
    }

    private fun Rig.question(id: String): EnergyQuestion = checkNotNull(store.questions.value.firstOrNull { it.id == id }) { "no question $id on show" }
    private fun Rig.ids() = store.questions.value.map { it.id }
    private suspend fun TestScope.loaded(r: Rig): Rig { r.store.load(); advanceUntilIdle(); return r }

    private val put1 = "PUT /api/energy/moments/id-1"
    private val put2 = "PUT /api/energy/moments/id-2"
    private fun nothingPut(q: String) = "PUT /api/energy/questions/$q/nothing"
    private fun nothingDel(q: String) = "DELETE /api/energy/questions/$q/nothing"
    private val del1 = "DELETE /api/energy/moments/id-1"

    // ---- which read asks ----

    @Test
    fun `the first read asks with questions=new and a poll read does not and a return asks again`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        assertTrue(r.srv.reads()[0].contains("questions=new"))
        advanceTimeBy(EnergyDayStore.POLL_MS + 1000)
        assertEquals(2, r.srv.reads().size)
        assertFalse(r.srv.reads()[1].contains("questions"), "a poll never asks")
        r.store.setVisible(false)
        r.store.setVisible(true)
        runCurrent()
        assertTrue(r.srv.reads()[2].contains("questions=new"), "every setVisible(true) asks")
        r.store.setVisible(false)
    }

    @Test
    fun `358 a hidden Gisteren told by the shell directly drops the question's line and its undo and polls nothing`() = runTest {
        val r = rig(poll = false, date = "2026-12-06", day = dayJson(q1, date = "2026-12-06"))
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        val owner = dev.opencoach.mobile.state.EnergyYesterdayOwner { r.store }
        val store = owner.open("2026-12-06")
        r.store.load()
        advanceUntilIdle()
        owner.setVisible(true) // the shell's word, no composition involved
        runCurrent()
        r.store.answerQuestion(r.question(q1), nap)
        advanceUntilIdle()
        assertTrue(store.result.value.anchor() != null, "the question's line with its undo is on show")
        assertTrue(store.said.value != null)
        val readsBefore = r.srv.reads().size
        owner.setVisible(false)
        assertNull(store.result.value, "hidden: the line and its undo go")
        assertNull(store.said.value)
        advanceTimeBy(EnergyDayStore.POLL_MS * 3)
        assertEquals(readsBefore, r.srv.reads().size, "and nothing is read behind the other tab")
    }

    @Test
    fun `358 a closed Gisteren is let go and a new opening hides the one before`() = runTest {
        val r = rig(poll = false, date = "2026-12-06", day = dayJson(q1, date = "2026-12-06"))
        val first = r.store
        val second = rig(poll = false, date = "2026-12-06", day = dayJson(q1, date = "2026-12-06")).store
        val made = mutableListOf(first, second)
        val owner = dev.opencoach.mobile.state.EnergyYesterdayOwner { made.removeFirst() }
        assertFalse(owner.isOpen)
        assertEquals(first, owner.open("2026-12-06"))
        owner.setVisible(true)
        assertEquals(second, owner.open("2026-12-06"), "a new store per opening")
        owner.close(first) // the first page's late dispose never lets go of the second
        assertTrue(owner.isOpen)
        owner.close(second)
        assertFalse(owner.isOpen, "a closed page keeps no old day alive")
        owner.setVisible(true) // nothing is open: nothing happens, nothing throws
        runCurrent()
        assertEquals(0, r.srv.reads().size)
    }

    @Test
    fun `an old server sends no questions in the day and the screen has no dot and no row`() = runTest {
        val r = loaded(rig(day = """{"date":"2026-12-07","state":"OK"}"""))
        assertEquals(emptyList(), r.store.questions.value)
        assertFalse(r.store.seenQuestion.value)
    }

    @Test
    fun `an applied asking read shows its questions and an answer without asking shows only what was known`() = runTest {
        val r = rig(day = dayJson(q1))
        r.srv.on(dayLine, 200 to dayJson(q1), 200 to dayJson(q1, q2))
        r.store.setVisible(true)
        runCurrent()
        assertEquals(listOf(q1), r.ids())
        advanceTimeBy(EnergyDayStore.POLL_MS + 1000)
        assertEquals(listOf(q1), r.ids(), "a read without asking that brings a question we never served shows nothing new")
        assertEquals(setOf(q1), r.store.knownIds)
        r.store.setVisible(false)
    }

    @Test
    fun `a question that a logged moment hid when the page opened comes at the next return and not at once`() = runTest {
        val r = rig()
        r.srv.on(dayLine, 200 to dayJson(q2), 200 to dayJson(q1, q2), 200 to dayJson(q1, q2))
        r.store.setVisible(true)
        runCurrent()
        assertEquals(listOf(q2), r.ids())
        advanceTimeBy(EnergyDayStore.POLL_MS + 1000)
        assertEquals(listOf(q2), r.ids())
        r.store.setVisible(false)
        r.store.setVisible(true)
        runCurrent()
        assertEquals(listOf(q1, q2), r.ids(), "the return asks and the row comes at once")
        r.store.setVisible(false)
    }

    @Test
    fun `an answer for another date than before shows none of its questions`() = runTest {
        val r = loaded(rig())
        assertEquals(2, r.ids().size)
        r.srv.on(dayLine, 200 to dayJson(q1, q2, date = "2026-12-08"))
        r.store.read()
        advanceUntilIdle()
        assertEquals(emptyList(), r.ids())
    }

    @Test
    fun `a return while an asking read is on its way does not clear the flag and one more asking read follows`() = runTest {
        val r = rig()
        r.srv.slow(dayLine, 1000)
        r.store.load()
        runCurrent()
        advanceTimeBy(500)
        r.store.owe() // the return came while the read is in flight
        advanceTimeBy(600)
        r.srv.delays.clear()
        advanceUntilIdle()
        assertEquals(2, r.srv.reads().size)
        assertTrue(r.srv.reads().all { it.contains("questions=new") })
        r.store.load() // no longer owed from before: this one is its own ask
        advanceUntilIdle()
    }

    @Test
    fun `a failed asking read is tried again after 10 s and 30 s by the poll's one timer and then no more`() = runTest {
        val r = rig()
        r.srv.on(dayLine, 500 to "{}")
        r.store.setVisible(true)
        runCurrent()
        assertEquals(1, r.srv.reads().size)
        advanceTimeBy(10_001)
        assertEquals(2, r.srv.reads().size)
        advanceTimeBy(30_001)
        assertEquals(3, r.srv.reads().size)
        advanceTimeBy(600_000)
        assertEquals(3, r.srv.reads().size, "then the poll stops until the screen comes back")
        assertTrue(r.srv.reads().all { it.contains("questions=new") }, "each retry still asks: the flag is only cleared by an applied asking read")
        r.store.setVisible(false)
    }

    @Test
    fun `an asking read that fails outside the poll's tick goes on with one timer of 10 s`() = runTest {
        val r = rig()
        r.srv.on(dayLine, 200 to dayJson(q1, q2), 500 to "{}", 200 to dayJson(q1, q2))
        r.store.setVisible(true)
        runCurrent()
        r.store.retry() // Opnieuw: asks, fails
        runCurrent()
        assertEquals(2, r.srv.reads().size)
        advanceTimeBy(10_001)
        assertEquals(3, r.srv.reads().size, "the hand-over: the first backoff step")
        assertTrue(r.srv.reads()[2].contains("questions=new"))
        advanceTimeBy(EnergyDayStore.POLL_MS - 5_000)
        assertEquals(3, r.srv.reads().size, "one timer: the first poll timer of the page was replaced, not kept beside it")
        r.store.setVisible(false)
    }

    @Test
    fun `Gisteren has no poll and a failed first read is not tried again by itself`() = runTest {
        val r = rig(poll = false, date = "2026-12-06")
        r.srv.on(dayLine, 500 to "{}")
        r.store.load()
        advanceTimeBy(600_000)
        assertEquals(1, r.srv.reads().size)
        assertTrue(r.srv.reads()[0].contains("date=2026-12-06") && r.srv.reads()[0].contains("questions=new"), "it asks when it opens")
    }

    @Test
    fun `the app coming to the front asks only when the last answer is older than 30 s`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        r.clock[0] += 20_000
        r.store.cameToFront()
        runCurrent()
        assertEquals(1, r.srv.reads().size, "20 s old: nothing")
        r.clock[0] += 20_000
        r.store.cameToFront()
        runCurrent()
        assertEquals(2, r.srv.reads().size)
        assertTrue(r.srv.reads()[1].contains("questions=new"))
        r.store.setVisible(false)
        r.clock[0] += 60_000
        r.store.cameToFront()
        runCurrent()
        assertEquals(2, r.srv.reads().size, "not on show: nothing")
    }

    // ---- a tile ----

    @Test
    fun `a tile answers the question and the PUT carries its id and start and minutes and the question and dot and row go`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.on(dayLine, 200 to dayJson(q2))
        val q = r.question(q1)
        r.store.answerQuestion(q, visit)
        assertEquals(listOf(q2), r.ids())
        val m = checkNotNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        assertTrue(m.asked)
        assertEquals("2026-12-07T09:00:00Z", m.at)
        assertEquals(40, m.minutes)
        val line = r.store.result.value
        assertIs<LogResult.Answered>(line)
        assertEquals(QuestionAnchor.OfMoment("id-1"), line.anchor())
        assertEquals(FocusTarget.MomentRow("id-1"), r.store.focus.value?.target)
        advanceTimeBy(1000)
        assertEquals("""{"category":"VISIT","ownCategory":null,"at":"2026-12-07T09:00:00Z","minutes":40,"question":"$q1"}""", r.srv.log.first { it.startsWith(put1) }.removePrefix("$put1 "))
        assertEquals(SaidKind.ANSWERED, r.store.said.value?.kind)
    }

    @Test
    fun `a moment without a question sends its four keys as before and no question key`() = runTest {
        val r = loaded(rig())
        r.store.logNow(visit)
        advanceUntilIdle()
        assertEquals("""{"category":"VISIT","ownCategory":null,"at":"2026-12-07T13:50:00Z","minutes":null}""", r.srv.log.first { it.startsWith(put1) }.removePrefix("$put1 "))
    }

    @Test
    fun `after a write while a question is known one quiet read follows and it does not ask`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.store.answerQuestion(r.question(q1), visit)
        advanceUntilIdle()
        assertEquals(2, r.srv.reads().size, "the first read and exactly one quiet read, not two (S7)")
        assertFalse(r.srv.reads()[1].contains("questions"))
    }

    @Test
    fun `a tile for a question whose row a read took away while its sheet was open still answers it`() = runTest {
        val r = loaded(rig())
        val q = r.question(q1)
        r.srv.on(dayLine, 200 to dayJson(q2))
        r.store.read()
        advanceUntilIdle()
        assertEquals(listOf(q2), r.ids())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.store.answerQuestion(q, visit)
        advanceUntilIdle()
        assertEquals(1, r.srv.count(put1), "the answer is sent from the sheet's own copy")
    }

    @Test
    fun `a tile that fails puts dot and row back with the failure in the row and asks focus to move only when free`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, 500 to "{}")
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        assertEquals(setOf(q1, q2), r.ids().toSet())
        assertEquals(QuestionFail.LOG, r.store.failures.value[q1])
        assertNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        assertNull(r.store.result.value, "the line goes with the failure")
        val f = checkNotNull(r.store.focus.value)
        assertEquals(FocusTarget.QuestionRow(q1), f.target)
        assertTrue(f.onlyIfFree)
        assertEquals("id-1", f.goneMoment)
        assertEquals(SaidKind.LOG_FAILED, r.store.said.value?.kind)
        advanceUntilIdle()
    }

    @Test
    fun `a failure of one question's answer leaves another question's line alone`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40).let { 500 to "{}" })
        r.srv.slow(put1, 1000)
        r.srv.on("PUT /api/energy/moments/id-2", movedJson("id-2", "2026-12-07T11:00:00Z", 45))
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        r.store.answerQuestion(r.question(q2), nap)
        advanceTimeBy(2000)
        assertEquals(QuestionFail.LOG, r.store.failures.value[q1])
        val line = r.store.result.value
        assertIs<LogResult.Answered>(line)
        assertEquals(q2, line.question.id, "the second question's line stays")
        advanceUntilIdle()
    }

    // ---- Niets bijzonders ----

    @Test
    fun `Niets bijzonders puts the question aside and says so and its place holds the line`() = runTest {
        val r = loaded(rig())
        r.srv.on(dayLine, 200 to dayJson(q2))
        val q = r.question(q1)
        r.store.answerNothing(q)
        assertEquals(listOf(q2), r.ids())
        val line = r.store.result.value
        assertIs<LogResult.Dismissed>(line)
        assertEquals(QuestionAnchor.OfQuestion(q1, q.start), line.anchor())
        assertEquals(FocusTarget.Heading, r.store.focus.value?.target)
        assertEquals(SaidKind.GONE, r.store.said.value?.kind)
        advanceTimeBy(1000)
        assertEquals(1, r.srv.count(nothingPut(q1)))
    }

    @Test
    fun `Niets bijzonders that fails puts the row back with its failure and the line is gone`() = runTest {
        val r = loaded(rig())
        r.srv.on(nothingPut(q1), 500 to "{}")
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        assertEquals(QuestionFail.SAVE, r.store.failures.value[q1])
        assertTrue(q1 in r.ids())
        assertNull(r.store.result.value)
        assertEquals(FocusTarget.QuestionRow(q1), r.store.focus.value?.target)
        assertEquals(SaidKind.SAVE_FAILED, r.store.said.value?.kind)
        advanceUntilIdle()
    }

    @Test
    fun `a second tap on Niets bijzonders is the same write`() = runTest {
        val r = loaded(rig())
        val q = r.question(q1)
        r.store.answerNothing(q)
        r.store.answerNothing(q)
        advanceUntilIdle()
        assertEquals(2, r.srv.count(nothingPut(q1)), "the same route and no body: the server says 204 to both")
    }

    // ---- undo ----

    @Test
    fun `355 an undo of an answer with an edit waiting behind the first PUT sends the first PUT and the DELETE and never the edit`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.slow(put1, 1000)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        val moment = checkNotNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        launch { r.store.saveMoment(moment, "2026-12-07T09:05:00Z", 30) }
        advanceTimeBy(100)
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered))
        advanceUntilIdle()
        val order = r.srv.log.filter { it.startsWith("PUT /api/energy/moments") || it.startsWith("DELETE") }
        assertEquals(listOf(put1, "$del1?undo=true"), order.map { it.substringBefore(" {").trim() }, "the skipped edit was never sent: $order")
        assertNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
    }

    @Test
    fun `undo after a tile deletes the moment with undo=true after the PUT ended and the question is back`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.slow(put1, 1000)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered))
        assertTrue(q1 in r.ids(), "dot and row are back at once")
        assertNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        assertIs<LogResult.UndoneQuestion>(r.store.result.value)
        assertEquals(FocusTarget.QuestionRow(q1), r.store.focus.value?.target)
        assertEquals(SaidKind.UNDONE, r.store.said.value?.kind)
        advanceUntilIdle()
        val order = r.srv.log.filter { it.startsWith("PUT /api/energy/moments") || it.startsWith("DELETE") }
        assertEquals(listOf(put1, "$del1?undo=true"), order.map { it.substringBefore(" {").trim() })
        assertTrue(r.srv.at(del1).single() >= 1000, "the DELETE arrived only after the PUT ended, at ${r.srv.at(del1)}")
    }

    @Test
    fun `undo while the PUT is open and then another tile are two ids and the DELETE names the first`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.on(put2, movedJson("id-2", "2026-12-07T09:00:00Z", 40))
        r.srv.slow(put1, 1000)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered))
        r.store.answerQuestion(r.question(q1), nap)
        advanceUntilIdle()
        assertEquals(1, r.srv.count(put2), "the retired id is not used again")
        assertEquals(1, r.srv.count("$del1?undo=true"))
    }

    @Test
    fun `every tap for one question sends the same id until its undo`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.slow(put1, 1000)
        val q = r.question(q1)
        r.store.answerQuestion(q, visit)
        advanceTimeBy(100)
        r.store.answerQuestion(q, nap) // another tile or a double tap
        advanceUntilIdle()
        assertEquals(2, r.srv.count(put1))
        assertEquals(0, r.srv.count(put2))
    }

    @Test
    fun `undo after Niets bijzonders deletes the nothing mark after its PUT and the question is back`() = runTest {
        val r = loaded(rig())
        r.srv.slow(nothingPut(q1), 1000)
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        r.store.undoDismiss(checkNotNull(r.store.result.value as? LogResult.Dismissed))
        assertTrue(q1 in r.ids())
        assertIs<LogResult.UndoneQuestion>(r.store.result.value)
        assertEquals(FocusTarget.QuestionRow(q1), r.store.focus.value?.target)
        advanceUntilIdle()
        val order = r.srv.log.filter { it.contains("/nothing") }.map { it.substringBefore(" {").trim() }
        assertEquals(listOf(nothingPut(q1), nothingDel(q1)), order, "the DELETE waits for the PUT")
        assertTrue(r.srv.at(nothingDel(q1)).single() >= 1000, "it arrived only after the PUT ended, at ${r.srv.at(nothingDel(q1))}")
    }

    @Test
    fun `M1 Niets bijzonders after an undo waits for the undo's DELETE and the screen does not wait`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.slow("$del1?undo=true".substringBefore("?"), 1000)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered))
        advanceTimeBy(100)
        r.store.answerNothing(r.question(q1))
        assertIs<LogResult.Dismissed>(r.store.result.value, "the screen answers at once")
        assertEquals(0, r.srv.count(nothingPut(q1)), "the server only puts an OPEN question aside: the PUT waits")
        advanceUntilIdle()
        val times = r.srv.at(nothingPut(q1))
        assertEquals(1, times.size)
        assertTrue(times.single() >= 1000, "the PUT arrived after the DELETE ended, at ${times.single()}")
    }

    @Test
    fun `M1 a tile after an undo does not wait for its DELETE`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.on(put2, movedJson("id-2", "2026-12-07T09:00:00Z", 40))
        r.srv.slow("DELETE /api/energy/moments/id-1", 1000)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered))
        advanceTimeBy(100)
        r.store.answerQuestion(r.question(q1), nap)
        advanceUntilIdle()
        assertTrue(r.srv.at(put2).single() < 1000)
    }

    @Test
    fun `M2a Niets bijzonders then undo then the PUT fails leaves no failure line`() = runTest {
        val r = loaded(rig())
        r.srv.on(nothingPut(q1), 500 to "{}")
        r.srv.slow(nothingPut(q1), 1000)
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        r.store.undoDismiss(checkNotNull(r.store.result.value as? LogResult.Dismissed))
        advanceUntilIdle()
        assertEquals(emptyMap(), r.store.failures.value)
        assertIs<LogResult.UndoneQuestion>(r.store.result.value)
    }

    @Test
    fun `M2b Niets bijzonders then undo then a tile then the first PUT fails does not bring the question back`() = runTest {
        val r = loaded(rig())
        r.srv.on(nothingPut(q1), 500 to "{}")
        r.srv.slow(nothingPut(q1), 2000)
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.on(dayLine, 200 to dayJson(q2))
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        r.store.undoDismiss(checkNotNull(r.store.result.value as? LogResult.Dismissed))
        r.store.answerQuestion(r.question(q1), visit)
        advanceUntilIdle()
        assertFalse(q1 in r.ids())
        assertEquals(emptyMap(), r.store.failures.value)
    }

    @Test
    fun `M2c Niets bijzonders then undo then a tile then the undo's DELETE fails leaves the tile's line`() = runTest {
        val r = loaded(rig())
        r.srv.on(nothingDel(q1), 500 to "{}")
        r.srv.slow(nothingDel(q1), 1500)
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        r.store.undoDismiss(checkNotNull(r.store.result.value as? LogResult.Dismissed))
        advanceTimeBy(100)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(5000)
        assertIs<LogResult.Answered>(r.store.result.value)
        assertEquals(emptyMap(), r.store.failures.value)
        advanceUntilIdle()
    }

    @Test
    fun `undo of Niets bijzonders that fails and the question goes again and its place says so`() = runTest {
        val r = loaded(rig())
        r.srv.on(nothingDel(q1), 500 to "{}")
        r.srv.on(dayLine, 200 to dayJson(q2))
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        r.store.undoDismiss(checkNotNull(r.store.result.value as? LogResult.Dismissed))
        advanceTimeBy(100)
        assertFalse(q1 in r.ids())
        val line = r.store.result.value
        assertIs<LogResult.ErrorQuestion>(line)
        assertEquals(QuestionAnchor.OfQuestion(q1, "2026-12-07T09:00:00Z"), line.anchor())
        assertEquals(SaidKind.SAVE_FAILED, r.store.said.value?.kind)
        advanceUntilIdle()
    }

    @Test
    fun `undo of a tile that fails and the moment is back and the question goes again and the line stands under the moment`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.on("DELETE /api/energy/moments/id-1", 500 to "{}")
        r.srv.on(dayLine, 200 to dayJson(q2, withAnswer = true))
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(500)
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered))
        advanceTimeBy(500)
        assertNotEquals(null, r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        assertFalse(q1 in r.ids())
        assertEquals(QuestionAnchor.OfMoment("id-1"), r.store.result.value.anchor())
        assertTrue("id-1" in r.store.pinned.value)
        advanceUntilIdle()
    }

    @Test
    fun `the verb goes after 10 seconds and the line stays`() = runTest {
        val r = loaded(rig())
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(EnergyDayStore.UNDO_MS - 1)
        assertTrue((r.store.result.value as LogResult.Dismissed).undo)
        advanceTimeBy(2)
        val line = r.store.result.value
        assertIs<LogResult.Dismissed>(line)
        assertFalse(line.undo)
        advanceUntilIdle()
    }

    // ---- an asked moment: edit, delete, undo of the delete ----

    @Test
    fun `an asked moment keeps asked from a 200 and an edit names the question while this page knows it`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.on(dayLine, 200 to dayJson(q2, withAnswer = true))
        r.store.answerQuestion(r.question(q1), visit)
        advanceUntilIdle()
        val m = checkNotNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        assertTrue(m.asked)
        r.store.saveMoment(m, "2026-12-07T09:05:00Z", 30)
        assertTrue(r.srv.log.last { it.startsWith(put1) }.endsWith(""""question":"$q1"}"""))
        // a moment this page did not answer never names a question
        val other = EnergyMoment("id-9", EnergyCategory.NAP, null, "2026-12-07T10:00:00Z", null, asked = true)
        r.srv.on("PUT /api/energy/moments/id-9", movedJson("id-9", "2026-12-07T10:05:00Z", 30))
        r.store.saveMoment(other, "2026-12-07T10:05:00Z", 30)
        assertFalse(r.srv.log.last { it.startsWith("PUT /api/energy/moments/id-9") }.contains("question"))
    }

    @Test
    fun `undo of the delete of an asked moment waits for the DELETE and names the question or else the moment's own id`() = runTest {
        val r = loaded(rig())
        val fixtureMoment = checkNotNull(r.store.day.value?.moments?.firstOrNull { it.asked })
        r.srv.slow("DELETE /api/energy/moments/${fixtureMoment.id}", 1000)
        r.srv.on("PUT /api/energy/moments/${fixtureMoment.id}", movedJson(fixtureMoment.id, fixtureMoment.at, fixtureMoment.minutes, "VISIT"))
        r.store.deleteMoment(fixtureMoment)
        advanceTimeBy(100)
        r.store.undoDelete(fixtureMoment)
        advanceUntilIdle()
        val calls = r.srv.log.filter { it.contains(fixtureMoment.id) }.map { it.substringBefore(" ").trim() }
        assertEquals(listOf("DELETE", "PUT"), calls, "the DELETE must not come after the PUT")
        assertTrue(r.srv.at("PUT /api/energy/moments/${fixtureMoment.id}").single() >= 1000, "the PUT is sent only after the DELETE ended")
        assertTrue(r.srv.log.last { it.startsWith("PUT") }.endsWith(""""question":"${fixtureMoment.id}"}"""), "no question has this moment: its own id only says asked")
    }

    @Test
    fun `undo of the delete of a moment this page answered with a tile names that question`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:00:00Z", 40))
        r.srv.on(dayLine, 200 to dayJson(q2, withAnswer = true))
        r.store.answerQuestion(r.question(q1), visit)
        advanceUntilIdle()
        val m = checkNotNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        r.store.deleteMoment(m)
        advanceUntilIdle()
        r.store.undoDelete(m)
        advanceUntilIdle()
        assertTrue(r.srv.log.last { it.startsWith(put1) }.endsWith(""""question":"$q1"}"""))
    }

    // ---- 355: the first PUT of an answer fails and its waiting edit fails too (20.14, "A save that fails when its sheet is closed") ----

    /** An answer whose first PUT (slow) fails, with an edit of the moment waiting behind it; the edit fails too. Returns the moment as the edit was started from it. */
    private suspend fun TestScope.answerThenFailingEdit(r: Rig, closeSheet: Boolean): EnergyMoment {
        r.srv.on(put1, 500 to "{}")
        r.srv.slow(put1, 1000, 1)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        val moment = checkNotNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        val sheet = launch { runCatching { r.store.saveMoment(moment, "2026-12-07T09:05:00Z", 30) } }
        advanceTimeBy(100)
        if (closeSheet) sheet.cancel()
        advanceTimeBy(5000)
        runCurrent()
        return moment
    }

    private fun Rig.assertQuestionBackWithItsFailure() {
        assertTrue(q1 in ids(), "the question is back")
        assertEquals(QuestionFail.LOG, store.failures.value[q1], "with its failure in its own row")
        assertEquals(SaidKind.LOG_FAILED, store.said.value?.kind)
        assertNull(store.day.value?.moments?.firstOrNull { it.id == "id-1" }, "the moment the server never had is gone")
        assertNull(store.result.value, "and that is all that is said: no line on the page")
    }

    @Test
    fun `355 a failed first PUT and a failed waiting edit with the sheet closed put the question back with its failure and no line on the page`() = runTest {
        val r = loaded(rig())
        answerThenFailingEdit(r, closeSheet = true)
        assertEquals(2, r.srv.count(put1), "the first PUT and the edit both went")
        r.assertQuestionBackWithItsFailure()
    }

    @Test
    fun `355 a failed first PUT and a failed waiting edit with the sheet open put the question back and the sheet says its own failure`() = runTest {
        val r = loaded(rig())
        answerThenFailingEdit(r, closeSheet = false)
        r.assertQuestionBackWithItsFailure()
    }

    @Test
    fun `355 a failed answer and a failed edit after Niets bijzonders restore nothing because the answer is no longer the newest act`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, 500 to "{}")
        r.srv.slow(put1, 1000, 1)
        val q = r.question(q1)
        r.srv.slow(dayLine, 1_000_000) // the reads the writes owe land later: the page is looked at before them
        r.store.answerQuestion(q, visit)
        advanceTimeBy(100)
        val moment = checkNotNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        val sheet = launch { runCatching { r.store.saveMoment(moment, "2026-12-07T09:05:00Z", 30) } }
        advanceTimeBy(100)
        sheet.cancel()
        r.store.answerNothing(q) // the newest act on this question
        advanceTimeBy(5000)
        runCurrent()
        assertFalse(q1 in r.ids(), "the question stays away: it was put aside after the answer")
        assertNull(r.store.failures.value[q1])
    }

    @Test
    fun `355 a failed answer and a failed edit after an undo of the answer restore no failure`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, 500 to "{}")
        r.srv.slow(put1, 1000, 1)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        val moment = checkNotNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        val sheet = launch { runCatching { r.store.saveMoment(moment, "2026-12-07T09:05:00Z", 30) } }
        advanceTimeBy(100)
        sheet.cancel()
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered))
        advanceUntilIdle()
        assertTrue(q1 in r.ids(), "the question is back by the undo")
        assertNull(r.store.failures.value[q1], "and carries no failure")
        assertNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
    }

    @Test
    fun `355 Opslaan again in the open sheet that succeeds takes the question and its failure away and the line of the status region`() = runTest {
        val r = loaded(rig())
        val moment = answerThenFailingEdit(r, closeSheet = false)
        r.assertQuestionBackWithItsFailure()
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:05:00Z", 30))
        r.srv.on(dayLine, 200 to dayJson(q2, withAnswer = true))
        r.store.saveMoment(moment, "2026-12-07T09:05:00Z", 30)
        advanceUntilIdle()
        assertFalse(q1 in r.ids(), "the question is answered after all")
        assertNull(r.store.failures.value[q1])
        assertNull(r.store.said.value, "the status region no longer says that it was not saved")
        assertTrue(r.store.day.value?.moments?.any { it.id == "id-1" } == true, "the answer's moment is on the page")
    }

    @Test
    fun `355 Opslaan again that succeeds leaves a line that is not the failure in the status region`() = runTest {
        val r = loaded(rig())
        val moment = answerThenFailingEdit(r, closeSheet = false)
        r.store.answerNothing(r.question(q2)) // another question's line stands now
        r.srv.on(dayLine, 200 to dayJson(withAnswer = true)) // the read that follows has neither question
        r.srv.on(put1, movedJson("id-1", "2026-12-07T09:05:00Z", 30))
        r.store.saveMoment(moment, "2026-12-07T09:05:00Z", 30)
        advanceUntilIdle()
        assertEquals(SaidKind.GONE, r.store.said.value?.kind, "only the failure's own line is taken away")
    }

    // ---- the page around it ----

    @Test
    fun `a tab that goes hidden drops the line of a question and its undo and keeps a failure in its row`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        r.srv.on(nothingPut(q1), 500 to "{}")
        r.srv.on(put1, movedJson("id-1", "2026-12-07T11:00:00Z", 45))
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        assertEquals(QuestionFail.SAVE, r.store.failures.value[q1])
        r.store.answerQuestion(r.question(q2), nap)
        assertIs<LogResult.Answered>(r.store.result.value)
        r.store.setVisible(false)
        assertNull(r.store.result.value)
        assertNull(r.store.said.value)
        assertEquals(QuestionFail.SAVE, r.store.failures.value[q1], "a failure stays")
        advanceUntilIdle()
    }

    @Test
    fun `the status region is emptied when a question's sheet opens`() = runTest {
        val r = loaded(rig())
        r.store.answerNothing(r.question(q1))
        assertNotEquals(null, r.store.said.value)
        r.store.openQuestion(r.question(q2))
        assertNull(r.store.said.value)
        r.store.answerNothing(r.question(q2))
        assertEquals(SaidKind.GONE, r.store.said.value?.kind)
        advanceUntilIdle()
    }

    @Test
    fun `the same words twice are said twice because every line counts`() = runTest {
        val r = loaded(rig())
        r.srv.on(dayLine, 200 to dayJson(q1, q2))
        r.store.answerNothing(r.question(q1))
        val first = checkNotNull(r.store.said.value).n
        r.store.answerNothing(r.question(q2))
        val second = checkNotNull(r.store.said.value).n
        assertEquals(SaidKind.GONE, r.store.said.value?.kind)
        assertNotEquals(first, second)
        advanceUntilIdle()
    }

    @Test
    fun `S4 an old failure line does not come back when the server serves the question again`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, 500 to "{}")
        r.srv.on(dayLine, 200 to dayJson(q1, q2), 200 to dayJson(q2), 200 to dayJson(q1, q2))
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100) // the failure's own re-read still serves it
        assertEquals(QuestionFail.LOG, r.store.failures.value[q1])
        r.store.read() // a read that no longer serves it: its failure line goes with it
        advanceTimeBy(100)
        assertFalse(q1 in r.ids())
        assertEquals(emptyMap(), r.store.failures.value)
        r.store.read()
        advanceUntilIdle()
        assertTrue(q1 in r.ids(), "served again and still known")
        assertEquals(emptyMap(), r.store.failures.value)
    }

    @Test
    fun `opening a question's row with a failure takes the failure line away`() = runTest {
        val r = loaded(rig())
        r.srv.on(nothingPut(q1), 500 to "{}")
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        assertEquals(QuestionFail.SAVE, r.store.failures.value[q1])
        r.store.openQuestion(r.question(q1))
        assertEquals(emptyMap(), r.store.failures.value)
        advanceUntilIdle()
    }

    @Test
    fun `another day coming in takes lines and failures away`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, moved1)
        r.srv.on(dayLine, 200 to dayJson(q2, withAnswer = true))
        r.store.answerQuestion(r.question(q1), visit)
        advanceUntilIdle()
        assertEquals(setOf("id-1"), r.store.pinned.value, "a moment is pinned by its line")
        assertNotEquals(null, r.store.result.value.anchor())
        r.srv.on(dayLine, 200 to dayJson(q1, q2, date = "2026-12-08"))
        r.store.read()
        advanceUntilIdle()
        assertNull(r.store.result.value.anchor())
        assertNull(r.store.said.value)
        assertEquals(emptySet(), r.store.pinned.value)
    }

    @Test
    fun `an asking read of another day with questions sets seen at once so putting the only one aside is announced 339H M1`() = runTest {
        val r = loaded(rig())
        assertTrue(r.store.seenQuestion.value)
        r.srv.on(dayLine, 200 to dayJson(q1, q2, date = "2026-12-08"))
        r.store.owe()
        r.store.read()
        advanceUntilIdle()
        assertEquals(2, r.ids().size)
        assertTrue(r.store.seenQuestion.value, "the old day's part went before the new questions were shown")
    }

    @Test
    fun `an asking read of another day without questions leaves seen false 339H M1`() = runTest {
        val r = loaded(rig())
        r.srv.on(dayLine, 200 to dayJson(date = "2026-12-08"))
        r.store.owe()
        r.store.read()
        advanceUntilIdle()
        assertEquals(emptyList(), r.ids())
        assertFalse(r.store.seenQuestion.value)
    }

    @Test
    fun `the consent gone takes a question's line away for good`() = runTest {
        val r = loaded(rig())
        r.srv.on(nothingPut(q1), 500 to "{}")
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        r.srv.on(dayLine, 200 to Fixtures.adr34EnergyDayConsentMissing)
        r.store.read()
        advanceUntilIdle()
        assertEquals(emptyMap(), r.store.failures.value)
        assertNull(r.store.result.value)
        assertEquals(emptyList(), r.ids())
        assertFalse(r.store.seenQuestion.value)
    }

    @Test
    fun `the Garmin link gone takes the questions and their lines away`() = runTest {
        val r = loaded(rig())
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        r.srv.on(dayLine, 200 to Fixtures.adr34EnergyDayNoGarmin)
        r.store.read()
        advanceUntilIdle()
        assertNull(r.store.result.value)
        assertEquals(emptyList(), r.ids())
    }

    @Test
    fun `a question seen on the page marks the explanation for this visit and a hidden tab keeps it`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        assertTrue(r.store.seenQuestion.value)
        r.store.setVisible(false)
        assertTrue(r.store.seenQuestion.value, "Control Centre or an alert also hides: the questions stay on show, so does the explanation")
        r.store.setVisible(true)
        assertTrue(r.store.seenQuestion.value)
        runCurrent()
        r.store.setVisible(false)
    }

    @Test
    fun `a moment pinned by a line stays pinned while the page is hidden`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        r.store.answerQuestion(r.question(q1), visit)
        assertTrue("id-1" in r.store.pinned.value)
        r.store.setVisible(false)
        assertTrue("id-1" in r.store.pinned.value, "only a new day, consent or Garmin gone clears the pins")
        advanceUntilIdle()
    }

    @Test
    fun `Gisteren asks on opening and not on a return and a hidden Gisteren drops its line`() = runTest {
        val r = rig(poll = false, date = "2026-12-06")
        r.store.load()
        r.store.setVisible(true)
        advanceUntilIdle()
        assertEquals(1, r.srv.reads().size, "opening asks once, not twice")
        r.store.answerNothing(r.question(q1))
        assertIs<LogResult.Dismissed>(r.store.result.value)
        r.store.setVisible(false)
        assertNull(r.store.result.value, "hiding drops the line on Gisteren too")
        r.store.setVisible(true)
        advanceUntilIdle()
        assertFalse(r.srv.reads().last().contains("questions=new"), "a return to Gisteren does not ask: the quiet read after the write is the last one")
    }

    @Test
    fun `Gisteren back on show with questions reads once plainly so a switched off question goes and nothing new comes and there is no poll 339H part 2 S2`() = runTest {
        val r = rig(poll = false, date = "2026-12-06")
        r.store.load()
        r.store.setVisible(true)
        advanceUntilIdle()
        assertEquals(2, r.ids().size)
        val before = r.srv.reads().size
        r.store.setVisible(false)
        r.srv.on(dayLine, 200 to dayJson(q2))
        r.store.setVisible(true)
        advanceUntilIdle()
        assertEquals(before + 1, r.srv.reads().size, "one read on the return")
        assertFalse(r.srv.reads().last().contains("questions=new"), "a plain read")
        assertEquals(1, r.ids().size, "the question that went is gone")
        advanceTimeBy(600_000)
        assertEquals(before + 1, r.srv.reads().size, "no poll")
    }

    @Test
    fun `a failure while the page is hidden sends no request of focus and hiding takes the last one back`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        r.store.answerNothing(r.question(q2))
        assertEquals(FocusTarget.Heading, r.store.focus.value?.target)
        r.store.setVisible(false)
        assertNull(r.store.focus.value, "a rebuilt screen must not move focus for an old action")
        r.srv.on(nothingPut(q1), 500 to "{}")
        r.store.answerNothing(r.question(q1))
        advanceTimeBy(100)
        assertEquals(QuestionFail.SAVE, r.store.failures.value[q1], "its row keeps the failure")
        assertNull(r.store.focus.value?.takeIf { it.onlyIfFree }, "no request of focus for a failure while hidden")
        advanceUntilIdle()
    }

    @Test
    fun `a day for another date takes the last request of focus back`() = runTest {
        val r = loaded(rig())
        r.store.answerNothing(r.question(q1))
        advanceUntilIdle()
        assertNotEquals(null, r.store.focus.value)
        r.srv.on(dayLine, 200 to dayJson(q1, q2, date = "2026-12-08"))
        r.store.read()
        assertNull(r.store.focus.value)
        advanceUntilIdle()
    }

    // ---- the retry rules after the review of the app's store (brief 339-F, M1 a to g) ----

    private val moved1 = movedJson("id-1", "2026-12-07T09:00:00Z", 40)

    @Test
    fun `a non asking read that was open when a return came is followed by one asking read that is tried again after 10 s and 30 s and then no more`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        r.srv.on(dayLine, 200 to dayJson(q1, q2), 500 to "{}")
        r.srv.slow(dayLine, 1000)
        advanceTimeBy(EnergyDayStore.POLL_MS + 100) // the poll's read is on its way, without asking
        assertEquals(2, r.srv.reads().size)
        assertFalse(r.srv.reads()[1].contains("questions"))
        r.store.owe() // a return came while it is open
        r.srv.delays.clear()
        advanceTimeBy(1000) // it lands at 301 000: one asking read follows at once and fails
        assertEquals(3, r.srv.reads().size)
        assertTrue(r.srv.reads()[2].contains("questions=new"))
        advanceTimeBy(10_000)
        assertEquals(4, r.srv.reads().size, "10 s later")
        advanceTimeBy(30_000)
        assertEquals(5, r.srv.reads().size, "30 s after that")
        advanceTimeBy(600_000)
        assertEquals(5, r.srv.reads().size, "then none")
        assertTrue(r.srv.reads().drop(2).all { it.contains("questions=new") })
        r.store.setVisible(false)
    }

    @Test
    fun `a tile's quiet read that is open while the page is hidden and shown again and then fails is followed by one asking read after 10 s`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        r.srv.on(put1, moved1)
        r.srv.slow(put1, 500)
        r.srv.on(dayLine, 500 to "{}")
        r.srv.slow(dayLine, 1000)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(700) // the write ended at 500: the quiet read is open until 1500
        assertEquals(2, r.srv.reads().size)
        r.store.setVisible(false)
        r.store.setVisible(true)
        advanceTimeBy(100)
        assertEquals(2, r.srv.reads().size, "the open read holds the place")
        advanceTimeBy(1000) // it failed at 1500
        assertEquals(2, r.srv.reads().size)
        advanceTimeBy(9_000)
        assertEquals(2, r.srv.reads().size, "not before 10 s")
        advanceTimeBy(1_000)
        assertEquals(3, r.srv.reads().size)
        assertFalse(r.srv.reads()[1].contains("questions"))
        assertTrue(r.srv.reads()[2].contains("questions=new"))
        r.store.setVisible(false)
        advanceUntilIdle()
    }

    @Test
    fun `an older read that lands while the quiet read of a write is open adds no read after the write`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, moved1)
        r.srv.slow(put1, 1000)
        r.srv.slow(dayLine, 3000, 5000)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(500)
        launch { r.store.read() } // sent while the write is open: lands at 3500, while the quiet read (1000 to 6000) is open
        advanceTimeBy(600)
        assertEquals(3, r.srv.reads().size, "the first read, the older one and the quiet one")
        advanceTimeBy(10_000)
        assertEquals(3, r.srv.reads().size, "the quiet read covers the older one: exactly one read after the write")
        advanceUntilIdle()
    }

    @Test
    fun `a quiet read that failed with an older read covered by it is paid by the end of the next write with one read`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, moved1)
        r.srv.slow(put1, 1000)
        r.srv.slow(dayLine, 3000, 5000)
        r.srv.on(dayLine, 200 to dayJson(q1, q2), 500 to "{}")
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(500)
        launch { r.store.read() }
        advanceTimeBy(10_000) // the older read landed at 3500 (covered), the quiet one failed at 6000
        assertEquals(3, r.srv.reads().size)
        r.srv.delays.clear()
        r.store.write { }
        runCurrent()
        assertEquals(4, r.srv.reads().size, "the debt is paid once, by the next write's end")
        advanceUntilIdle()
    }

    @Test
    fun `an applied read pays the debt of a quiet read that failed so the next write sends no extra read`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, moved1)
        r.srv.slow(put1, 1000)
        r.srv.slow(dayLine, 3000, 5000)
        r.srv.on(dayLine, 200 to dayJson(q1, q2), 500 to "{}")
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(500)
        launch { r.store.read() }
        advanceTimeBy(10_000)
        assertEquals(3, r.srv.reads().size)
        r.srv.delays.clear()
        r.srv.on(dayLine, 200 to dayJson(q1, q2))
        assertTrue(r.store.read(), "a poll's read that applies")
        assertEquals(4, r.srv.reads().size)
        r.store.write { }
        runCurrent()
        assertEquals(4, r.srv.reads().size, "nothing is owed any more")
        advanceUntilIdle()
    }

    @Test
    fun `a cancelled read that covered a dropped one gives no debt to a later failed read`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        r.srv.slow(dayLine, 302_000, 5_000)
        r.srv.on(dayLine, 200 to dayJson(q1, q2), 200 to dayJson(q1, q2), 500 to "{}") // the older read, the poll's, the return's
        launch { r.store.write { delay(1000) } } // a write that is not a tile's
        advanceTimeBy(100)
        launch { r.store.read() } // sent during the write, lands at 302 100
        advanceTimeBy(300_000) // t=300 100: the write ended at 1000, the poll's read (300 000 to 305 000) is open
        advanceTimeBy(2_900) // the older read landed at 302 100 while the poll's read is open: covered by it
        r.store.setVisible(false) // the poll's read is cancelled
        r.store.setVisible(true) // the asking read of the return fails at 308 000
        advanceTimeBy(6_000)
        assertEquals(4, r.srv.reads().size, "first, older, poll, return")
        r.srv.delays.clear()
        r.store.write { }
        runCurrent()
        assertEquals(4, r.srv.reads().size, "no debt for a read nobody needs")
        r.store.setVisible(false)
        advanceUntilIdle()
    }

    @Test
    fun `a failed asking read is tried again also while an older read is owed and no write is open`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        r.srv.on(put1, moved1)
        r.srv.slow(put1, 1000)
        r.srv.slow(dayLine, 3000, 5000)
        r.srv.on(dayLine, 200 to dayJson(q1, q2), 500 to "{}", 200 to dayJson(q1, q2))
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(300)
        r.store.owe()
        launch { r.store.read() } // asks, sent during the write, lands at 3300 while the quiet read (asking, 1000 to 6000) is open
        advanceTimeBy(1000)
        assertEquals(3, r.srv.reads().size)
        advanceTimeBy(4800) // the quiet read failed at 6000: owed by the covered read, nothing open
        assertEquals(3, r.srv.reads().size)
        advanceTimeBy(9800)
        assertEquals(3, r.srv.reads().size, "not before 10 s after the failure")
        advanceTimeBy(300)
        assertEquals(4, r.srv.reads().size)
        assertTrue(r.srv.reads()[3].contains("questions=new"))
        r.store.setVisible(false)
        advanceUntilIdle()
    }

    @Test
    fun `a write that is open while the page is hidden and shown again is followed by one asking read after it ends`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        r.srv.on(put1, moved1)
        r.srv.slow(put1, 1000)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        r.store.setVisible(false)
        r.store.setVisible(true)
        advanceTimeBy(100)
        assertEquals(2, r.srv.reads().size, "the return's read is sent during the write and never applies")
        advanceTimeBy(1500) // the write ended at 1000
        assertEquals(3, r.srv.reads().size)
        assertTrue(r.srv.reads()[2].contains("questions=new"))
        advanceTimeBy(60_000)
        assertEquals(3, r.srv.reads().size, "and no more")
        r.store.setVisible(false)
    }

    @Test
    fun `an undo whose DELETE failed keeps the question's id so a later delete and its undo still name the question`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, moved1)
        r.srv.on(dayLine, 200 to dayJson(q2, withAnswer = true))
        r.store.answerQuestion(r.question(q1), visit)
        advanceUntilIdle()
        r.srv.on(del1, 500 to "{}")
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered))
        advanceUntilIdle()
        val m = checkNotNull(r.store.day.value?.moments?.firstOrNull { it.id == "id-1" })
        assertTrue(m.asked)
        r.srv.on(del1, 204 to "")
        r.store.deleteMoment(m)
        advanceUntilIdle()
        r.store.undoDelete(m)
        advanceUntilIdle()
        assertTrue(r.srv.log.last { it.startsWith(put1) }.endsWith(""""question":"$q1"}"""))
    }

    @Test
    fun `a put that failed but was stored is found by the read and the question and its failure line go`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, 500 to "{}")
        r.srv.on(dayLine, 200 to dayJson(q2, withAnswer = true))
        r.store.answerQuestion(r.question(q1), visit)
        advanceUntilIdle()
        assertFalse(q1 in r.ids())
        assertEquals(emptyMap(), r.store.failures.value)
        assertEquals("id-1", r.store.day.value?.moments?.firstOrNull { it.id == "id-1" }?.id)
        assertTrue(r.store.day.value?.moments?.first { it.id == "id-1" }?.asked == true)
    }

    // ---- the other rules of the store (each with a revert line) ----

    @Test
    fun `a failed asking read while the page is hidden is not tried again by itself`() = runTest {
        val r = rig()
        r.srv.on(dayLine, 500 to "{}")
        r.store.load()
        advanceTimeBy(600_000)
        assertEquals(1, r.srv.reads().size)
    }

    @Test
    fun `a failed read of Gisteren that is on show is not tried again by itself`() = runTest {
        val r = rig(poll = false, date = "2026-12-06")
        r.srv.on(dayLine, 500 to "{}")
        r.store.setVisible(true)
        r.store.load()
        advanceTimeBy(600_000)
        assertEquals(1, r.srv.reads().size)
    }

    @Test
    fun `an old server's day gives a write no extra read and its moment no question key`() = runTest {
        val r = loaded(rig(day = """{"date":"2026-12-07","state":"OK"}"""))
        r.srv.on(put1, moved1)
        r.store.logNow(visit)
        advanceUntilIdle()
        assertEquals(1, r.srv.reads().size, "no question is known: no quiet read")
        assertFalse(r.srv.log.first { it.startsWith(put1) }.contains("question"))
    }

    // ---- the app coming to the front and the undos of one question (review S3 and S6) ----

    @Test
    fun `to the front while the first read is open the read goes on and one asking read follows it`() = runTest {
        val r = rig()
        r.srv.slow(dayLine, 1000)
        r.store.setVisible(true)
        runCurrent()
        advanceTimeBy(500)
        r.store.cameToFront() // the last answer is older than 30 s (none yet)
        runCurrent()
        assertEquals(1, r.srv.reads().size, "the open read is not cancelled for a new one")
        advanceTimeBy(600) // it landed at 1000: its questions are on show
        assertEquals(2, r.ids().size)
        assertEquals(2, r.srv.reads().size)
        assertTrue(r.srv.reads()[1].contains("questions=new"))
        advanceTimeBy(2_000)
        assertEquals(2, r.srv.reads().size, "exactly one")
        r.store.setVisible(false)
        advanceUntilIdle()
    }

    @Test
    fun `hiding and returning at once while a read is open sends one asking read and does not wait five minutes`() = runTest {
        val r = rig()
        r.srv.slow(dayLine, 1000)
        r.store.setVisible(true)
        runCurrent()
        advanceTimeBy(100)
        r.store.setVisible(false)
        r.store.setVisible(true)
        advanceTimeBy(100)
        assertEquals(2, r.srv.reads().size, "one asking read at once, not a wait of five minutes")
        assertTrue(r.srv.reads()[1].contains("questions=new"))
        advanceTimeBy(2_000)
        assertEquals(2, r.ids().size)
        assertEquals(2, r.srv.reads().size)
        r.store.setVisible(false)
        advanceUntilIdle()
    }

    @Test
    fun `to the front while a write's quiet read is open one asking read follows it`() = runTest {
        val r = rig()
        r.store.setVisible(true)
        runCurrent()
        r.srv.on(put1, moved1)
        r.srv.slow(dayLine, 1000)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100) // the quiet read is open (it started with the write's end)
        assertEquals(2, r.srv.reads().size)
        r.clock[0] += 60_000
        r.store.cameToFront()
        advanceTimeBy(100)
        assertEquals(2, r.srv.reads().size, "no second read beside the open one")
        advanceTimeBy(1_500)
        assertEquals(3, r.srv.reads().size)
        assertTrue(r.srv.reads()[2].contains("questions=new"))
        r.store.setVisible(false)
        advanceUntilIdle()
    }

    @Test
    fun `Niets bijzonders waits for every undo of its question that is still open`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, moved1)
        r.srv.on(put2, movedJson("id-2", "2026-12-07T09:00:00Z", 40))
        r.srv.slow("DELETE /api/energy/moments/id-1", 3000)
        r.srv.slow("DELETE /api/energy/moments/id-2", 1000)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered)) // DELETE id-1 until 3100
        advanceTimeBy(100)
        r.store.answerQuestion(r.question(q1), nap)
        advanceTimeBy(100)
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered)) // DELETE id-2 until 1300
        advanceTimeBy(100)
        r.store.answerNothing(r.question(q1))
        assertIs<LogResult.Dismissed>(r.store.result.value, "the screen does not wait")
        advanceTimeBy(1_500) // the second undo has ended, the first has not
        assertEquals(0, r.srv.count(nothingPut(q1)))
        advanceUntilIdle()
        assertTrue(r.srv.at(nothingPut(q1)).single() >= 3000, "after both DELETEs, at ${r.srv.at(nothingPut(q1))}")
    }

    @Test
    fun `a tile that fails after Niets bijzonders on the same question brings no row and no failure back`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, 500 to "{}")
        r.srv.slow(put1, 1000)
        r.srv.on(dayLine, 200 to dayJson(q2))
        r.srv.slow(dayLine, 500) // the failure's own read lands after the check
        val q = r.question(q1)
        r.store.answerQuestion(q, visit)
        advanceTimeBy(200)
        r.store.answerNothing(q)
        advanceTimeBy(900) // the tile failed at 1000
        assertFalse(q1 in r.ids())
        assertEquals(emptyMap(), r.store.failures.value)
        assertIs<LogResult.Dismissed>(r.store.result.value)
        advanceUntilIdle()
    }

    @Test
    fun `an undo of a tile that fails after a newer tile leaves the newer tile's line`() = runTest {
        val r = loaded(rig())
        r.srv.on(put1, moved1)
        r.srv.on(put2, movedJson("id-2", "2026-12-07T09:00:00Z", 40))
        r.srv.on(del1, 500 to "{}")
        r.srv.slow(del1, 1500)
        r.store.answerQuestion(r.question(q1), visit)
        advanceTimeBy(100)
        r.store.undoAnswer(checkNotNull(r.store.result.value as? LogResult.Answered))
        advanceTimeBy(100)
        r.store.answerQuestion(r.question(q1), nap)
        advanceTimeBy(1_600) // the first undo's DELETE failed at 1600
        val line = r.store.result.value
        assertIs<LogResult.Answered>(line)
        assertEquals("id-2", line.id)
        advanceUntilIdle()
    }

    // ---- the settings write ----

    @Test
    fun `the switch sends only questions and the day read of an old server has none`() = runTest {
        val srv = Srv(this)
        srv.on("PUT /api/energy/settings", 200 to """{"heartRateMedication":null,"threshold":25,"questions":false}""")
        val saved = srv.api().putEnergySettings(questions = false)
        assertEquals(false, saved.questions)
        assertEquals("""{"questions":false}""", srv.log.single().removePrefix("PUT /api/energy/settings "))
    }
}
