package dev.opencoach.mobile

import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.state.FetchFailure
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.TodayStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Vandaag's store in design v3: status + home in parallel, re-read both after a write, "Nu ophalen" waits for the sync. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StatusStoreTest {
    private fun TestScope.api(
        paths: MutableList<String>, runningPolls: Int = 0, failCheckin: Boolean = false,
        syncResult: () -> String = { "STARTED" }, failSync: () -> Boolean = { false },
        /** How long each check-in PUT takes (a slow line); [open] counts the PUTs under way for one path at a time. */
        putMs: Long = 0, open: MutableMap<String, IntArray> = mutableMapOf(),
        /** A spot's follow-up PUT answers 500 while this says so. */
        failFollowUp: () -> Boolean = { false },
        /** The body the status read answers with. */
        statusBody: () -> String = { Fixtures.status },
        /** A spot's follow-up PUT answers 409 NO_FOLLOW_UP (the spot was removed elsewhere) while this says so. */
        refuseFollowUp: () -> Boolean = { false },
        /** ADR 0048 R29: the status read BEFORE the tap (the mark): a body, or null = the read fails. */
        markBody: String? = """{"enabled":true,"running":false}""",
        /** The status read after the tap, by the number of the beat (0 = the first): a body, or null = the read fails. Default: running for [runningPolls] beats. */
        beatBody: ((Int) -> String?)? = null,
        /** `POST /api/sync` answers 409 (a run is under way) instead of STARTED. */
        syncConflict: Boolean = false,
    ): OpenCoachApi {
        var polls = 0
        var posted = false
        return OpenCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { req ->
                val path = req.url.encodedPath
                paths += "${req.method.value} $path"
                if (req.method.value == "PUT" && putMs > 0) {
                    // [now, most at once]
                    val c = open.getOrPut(path) { IntArray(2) }
                    c[0]++; c[1] = maxOf(c[1], c[0])
                    kotlinx.coroutines.delay(putMs)
                    c[0]--
                }
                if (syncConflict && path == "/api/sync") {
                    posted = true
                    return@addHandler respond("""{"code":"SYNC_ALREADY_RUNNING"}""", HttpStatusCode.Conflict, headersOf(HttpHeaders.ContentType, "application/json"))
                }
                val body = when {
                    path == "/api/status" -> statusBody()
                    path == "/api/home" -> Fixtures.home
                    path == "/api/dashboard" -> Fixtures.dashboard
                    path.startsWith("/api/healing/") -> Fixtures.healing
                    path == "/api/sync" -> { posted = true; """{"result":"${syncResult()}"}""" }
                    path == "/api/sync/status" -> {
                        val answer: String? = when {
                            !posted -> markBody
                            beatBody != null -> beatBody(polls++)
                            else -> """{"enabled":true,"running":${polls++ < runningPolls}}"""
                        }
                        if (answer == null) return@addHandler respond("""{"code":"BOOM"}""", HttpStatusCode.InternalServerError, headersOf(HttpHeaders.ContentType, "application/json"))
                        answer
                    }
                    path.startsWith("/api/checkin") -> """{"date":"2026-11-22","energy":4,"updatedAt":"2026-11-22T06:00:00Z"}"""
                    path.startsWith("/api/body") -> Fixtures.bodyPut
                    else -> "{}"
                }
                if (refuseFollowUp() && path.endsWith("/follow-up")) {
                    return@addHandler respond("""{"code":"NO_FOLLOW_UP"}""", HttpStatusCode.Conflict, headersOf(HttpHeaders.ContentType, "application/json"))
                }
                if ((failCheckin && path.startsWith("/api/checkin")) || (failSync() && path == "/api/sync") || (failFollowUp() && path.endsWith("/follow-up"))) {
                    respond("""{"code":"BOOM"}""", HttpStatusCode.InternalServerError, headersOf(HttpHeaders.ContentType, "application/json"))
                } else {
                    respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
        })))
    }

    @Test
    fun `today loads status home and the dashboard`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths)) {}
        store.reload()
        advanceUntilIdle()
        assertIs<LoadState.Data<*>>(store.status.state.value)
        assertIs<LoadState.Data<*>>(store.home.state.value)
        // ADR 0027: the coach's note is read with Vandaag (a failed or empty answer shows nothing).
        assertEquals(setOf("GET /api/status", "GET /api/home", "GET /api/dashboard", "GET /api/coach/note"), paths.toSet())
    }

    @Test
    fun `saving the strip writes energy and answers then re-reads status and home`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths)) {}
        store.saveCheckIn(4, mapOf("gastrocnemius-right" to BodyAnswer.SAME))
        advanceUntilIdle()
        assertEquals(
            listOf("PUT /api/checkin/today", "PUT /api/body/today/gastrocnemius-right/follow-up", "GET /api/status", "GET /api/home"),
            paths,
        )
    }

    @Test
    fun `fetch now asks for a sync waits until it stops running and re-reads`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, runningPolls = 2)) {}
        store.fetchNow()
        assertTrue(store.syncing.value)
        advanceUntilIdle()
        assertFalse(store.syncing.value)
        assertEquals(
            listOf("GET /api/sync/status", "POST /api/sync", "GET /api/sync/status", "GET /api/sync/status", "GET /api/sync/status", "GET /api/status", "GET /api/home"),
            paths,
        )
    }

    // D16 (amended 2026-12-16): a failed refresh is a flag in the store, read by Vandaag and Verloop.

    @Test
    fun `a fetch whose request fails sets the failed flag with the age on show and re-reads nothing`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, failSync = { true })) {}
        store.reload()
        advanceUntilIdle()
        paths.clear()
        store.fetchNow()
        advanceUntilIdle()
        val shown = (store.status.state.value as LoadState.Data).value.lastSyncedAt
        assertEquals(FetchFailure(shown), store.fetchFailure.value)
        assertFalse(store.syncing.value)
        assertEquals(listOf("GET /api/sync/status", "POST /api/sync"), paths)
    }

    @Test
    fun `a sync the server answers DISABLED counts as failed and is not polled`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, syncResult = { "DISABLED" })) {}
        store.fetchNow()
        advanceUntilIdle()
        assertTrue(store.fetchFailure.value != null)
        assertEquals(listOf("GET /api/sync/status", "POST /api/sync"), paths)
    }

    // ADR 0048 R29 (app): a run that ended FAILED, being the run this tap started or found running, is a failed fetch.
    private fun runJson(id: Int, status: String, running: Boolean = false, ended: Boolean = true): String {
        val finished = if (ended) ",\"finishedAt\":\"2026-12-21T06:01:00Z\"" else ""
        return "{\"enabled\":true,\"running\":$running,\"lastRun\":{\"id\":$id,\"trigger\":\"MANUAL\",\"status\":\"$status\",\"startedAt\":\"2026-12-21T06:00:00Z\"$finished}}"
    }

    private val ranBefore = runJson(4, "SUCCEEDED")
    private val running = runJson(5, "RUNNING", running = true, ended = false)

    private fun TestScope.fetch(mark: String? = ranBefore, beat: (Int) -> String?): Pair<TodayStore, List<String>> {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, markBody = mark, beatBody = beat)) {}
        store.fetchNow()
        return store to paths
    }

    @Test
    fun `a run that started with the tap and ended FAILED sets the failed flag with the age on show`() = runTest {
        val (store, paths) = fetch { if (it == 0) running else runJson(5, "FAILED") }
        advanceUntilIdle()
        assertEquals(FetchFailure(null), store.fetchFailure.value, "no status was read before: never synced")
        assertEquals(2, paths.count { it == "GET /api/sync/status" } - 1, "two beats after the mark")
        assertFalse(store.syncing.value)
    }

    @Test
    fun `a run that ended SUCCEEDED PARTIAL or with a word the app does not know is no failure`() = runTest {
        listOf("SUCCEEDED", "PARTIAL", "SOMETHING_NEW").forEach { word ->
            val (store, _) = fetch { runJson(5, word) }
            advanceUntilIdle()
            assertNull(store.fetchFailure.value, word)
        }
    }

    @Test
    fun `the run that had already ended FAILED before the tap is not ours`() = runTest {
        val (store, _) = fetch(mark = runJson(5, "FAILED")) { runJson(5, "FAILED") }
        advanceUntilIdle()
        assertNull(store.fetchFailure.value)
    }

    @Test
    fun `a run that was already running when tapped and then ended FAILED counts`() = runTest {
        val (store, _) = fetch(mark = running) { runJson(5, "FAILED") }
        advanceUntilIdle()
        assertTrue(store.fetchFailure.value != null)
    }

    // ADR 0048 R29 (#98): a 409 on the POST is the person's own run under way; it is followed like a start.
    private fun TestScope.fetch409(mark: String?, beat: (Int) -> String?): Pair<TodayStore, MutableList<String>> {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, markBody = mark, beatBody = beat, syncConflict = true)) {}
        store.fetchNow()
        return store to paths
    }

    @Test
    fun `a 409 while our own run is going and then ends FAILED is a failed fetch`() = runTest {
        val (store, paths) = fetch409(running) { if (it == 0) running else runJson(5, "FAILED") }
        advanceUntilIdle()
        assertEquals(FetchFailure(null), store.fetchFailure.value)
        assertFalse(store.syncing.value)
        assertEquals(2, paths.count { it == "GET /api/sync/status" } - 1, "polled two beats after the 409")
    }

    @Test
    fun `a 409 while our own run is going and then ends SUCCEEDED is no failure and the page is re-read`() = runTest {
        val (store, paths) = fetch409(running) { if (it == 0) running else runJson(5, "SUCCEEDED") }
        advanceUntilIdle()
        assertNull(store.fetchFailure.value)
        assertFalse(store.syncing.value)
        assertTrue("GET /api/status" in paths, "re-read once the run is over: $paths")
    }

    @Test
    fun `a 409 whose first read says not running with the run of before the tap is someone elses and ends at once`() = runTest {
        val (store, paths) = fetch409(ranBefore) { ranBefore }
        advanceUntilIdle()
        assertNull(store.fetchFailure.value, "no claim")
        assertFalse(store.syncing.value, "the control is back")
        assertEquals(listOf("GET /api/sync/status", "POST /api/sync", "GET /api/sync/status"), paths, "one read, no re-read")
    }

    @Test
    fun `a 409 with an unknown baseline claims nothing and is not settled at once but re-read`() = runTest {
        val (store, paths) = fetch409(null) { runJson(5, "FAILED") }
        advanceUntilIdle()
        assertNull(store.fetchFailure.value, "the first good beat is the mark and claims nothing")
        assertFalse(store.syncing.value)
        assertTrue("GET /api/status" in paths, "the page is re-read once: $paths")
        val (later, _) = fetch409(null) { if (it == 0) running else runJson(5, "FAILED") }
        advanceUntilIdle()
        assertTrue(later.fetchFailure.value != null, "a run seen running and then FAILED is still ours")
    }

    @Test
    fun `a failing read of the mark is no failure and the first good beat becomes the mark`() = runTest {
        val (store, _) = fetch(mark = null) { runJson(5, "FAILED") }
        advanceUntilIdle()
        assertNull(store.fetchFailure.value, "what the first beat shows ended before it: no claim")
        val (later, _) = fetch(mark = null) { if (it == 0) running else runJson(5, "FAILED") }
        advanceUntilIdle()
        assertTrue(later.fetchFailure.value != null, "a run seen running and then FAILED is ours")
    }

    @Test
    fun `a failed status read at a beat is tried again at the next one`() = runTest {
        val (store, paths) = fetch { if (it == 0) null else runJson(5, "FAILED") }
        advanceUntilIdle()
        assertTrue(store.fetchFailure.value != null)
        assertEquals(3, paths.count { it == "GET /api/sync/status" }, "the mark and two beats")
    }

    @Test
    fun `the next start clears the failed flag and a fetch that works leaves it clear`() = runTest {
        var failing = true
        val store = TodayStore(this, api(mutableListOf(), failSync = { failing })) {}
        store.fetchNow()
        advanceUntilIdle()
        assertTrue(store.fetchFailure.value != null)
        failing = false
        store.fetchNow()
        assertNull(store.fetchFailure.value, "starting clears it")
        advanceUntilIdle()
        assertNull(store.fetchFailure.value, "and it worked")
    }

    // ADR 0051 H22: a fetch asked for on Vandaag opens a front read when it has ended, whatever came of it.
    @Test
    fun `every outcome of a fetch asked for on Vandaag raises frontFetches once when it has ended`() = runTest {
        fun ran(word: String, conflict: Boolean = false) = api(mutableListOf(), markBody = running, beatBody = { if (it == 0) running else runJson(5, word) }, syncConflict = conflict)
        val outcomes = mapOf(
            "ended" to ran("SUCCEEDED"),
            "ended with a failure" to ran("FAILED"),
            "409 and followed to its end" to ran("SUCCEEDED", conflict = true),
            "did not start" to api(mutableListOf(), failSync = { true }),
            "switched off" to api(mutableListOf(), syncResult = { "DISABLED" }),
            "409 of someone else's run" to api(mutableListOf(), markBody = ranBefore, beatBody = { ranBefore }, syncConflict = true),
        )
        for ((outcome, api) in outcomes) {
            val store = TodayStore(this, api) {}
            store.fetchNow(front = true)
            assertEquals(0, store.frontFetches.value, "$outcome: not at the start")
            advanceUntilIdle()
            assertEquals(1, store.frontFetches.value, outcome)
            assertFalse(store.syncing.value, outcome)
            assertEquals(outcome in setOf("ended with a failure", "did not start", "switched off"), store.fetchFailure.value != null, "$outcome: the failure said")
        }
    }

    @Test
    fun `a fetch asked for elsewhere leaves frontFetches alone`() = runTest {
        for (fails in listOf(false, true)) {
            val store = TodayStore(this, api(mutableListOf(), failSync = { fails })) {}
            store.fetchNow()
            advanceUntilIdle()
            assertEquals(0, store.frontFetches.value, "failed $fails")
            assertFalse(store.syncing.value)
        }
    }

    @Test
    fun `the failure shows only while the status carries the sync time it failed on`() {
        val failure = FetchFailure("2026-11-22T06:12:00Z")
        assertTrue(failure.shows("2026-11-22T06:12:00Z"))
        assertFalse(failure.shows("2026-11-22T07:40:00Z"), "a newer sync time: data arrived after all")
        assertTrue(FetchFailure(null).shows(null), "never synced")
        assertFalse(FetchFailure(null).shows("2026-11-22T07:40:00Z"))
    }

    @Test
    fun `a healing page loads once per part`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths)) {}
        store.healing("gastrocnemius-right")
        store.healing("gastrocnemius-right")
        advanceUntilIdle()
        assertEquals(listOf("GET /api/healing/gastrocnemius-right"), paths)
    }

    @Test
    fun `each check-in tap saves on its own and the verdict is re-read once after the last tap`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths)) { kotlinx.coroutines.delay(it) }
        store.answerEnergy(3)
        advanceTimeBy(500)
        store.answerSpot("gastrocnemius-right", BodyAnswer.SAME)
        advanceUntilIdle()
        assertEquals(
            listOf("PUT /api/checkin/today", "PUT /api/body/today/gastrocnemius-right/follow-up", "GET /api/status", "GET /api/home"),
            paths,
        )
        assertEquals(setOf(TodayStore.ENERGY, "gastrocnemius-right"), store.saved.value)
        assertTrue(store.checkinView.value.heldKeys.isEmpty())
    }

    @Test
    fun `a failed tap is marked failed and nothing is re-read`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, failCheckin = true)) { kotlinx.coroutines.delay(it) }
        store.answerEnergy(2)
        advanceUntilIdle()
        assertEquals(setOf(TodayStore.ENERGY), store.checkinView.value.heldKeys)
        assertEquals(listOf("PUT /api/checkin/today"), paths)
    }

    // ---- The check-in queue lives in the store, per day (v5 section 13.5) ----

    private val part = "gastrocnemius-right"
    private fun served(energy: Int? = null, date: String = "2026-11-22"): dev.opencoach.mobile.api.Status {
        val json = Fixtures.status.replaceFirst("\"date\": \"2026-11-22\"", "\"date\": \"$date\"").replace("\"energy\": null", "\"energy\": ${energy ?: "null"}")
        return dev.opencoach.mobile.api.ApiJson.decodeFromString(json)
    }

    @Test
    fun `the spot page and the card never have two requests for one part under way at once`() = runTest {
        val open = mutableMapOf<String, IntArray>()
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, putMs = 5000, open = open)) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        val card = store.checkinQueue(served())
        card.attach("visit 1", { listOf(TodayStore.ENERGY, part) }, { true })
        card.tap(part, dev.opencoach.mobile.state.CheckinAnswer.Spot(BodyAnswer.SAME))
        advanceTimeBy(1000)
        store.answerSpot(part, BodyAnswer.BETTER) // the spot page, while the card's request runs
        advanceTimeBy(1000)
        assertEquals(1, paths.count { it == "PUT /api/body/today/$part/follow-up" }, "the second tap waits")
        advanceUntilIdle()
        assertEquals(2, paths.count { it == "PUT /api/body/today/$part/follow-up" })
        assertEquals(1, open.getValue("/api/body/today/$part/follow-up")[1], "never two at once")
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Spot(BodyAnswer.BETTER), card.view.value.picked[part], "the last tap decides")
    }

    @Test
    fun `a refusal plans the re-read and the served status then stops asking the spot`() = runTest {
        var refuse = false
        var removed = false
        val paths = mutableListOf<String>()
        val spotless = dev.opencoach.mobile.api.ApiJson.encodeToString(
            dev.opencoach.mobile.api.Status.serializer(), served().let { it.copy(recovery = it.recovery.copy(spots = emptyList())) },
        )
        val store = TodayStore(this, api(paths, refuseFollowUp = { refuse }, statusBody = { if (removed) spotless else Fixtures.status })) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        val before = (store.status.state.value as LoadState.Data).value
        assertTrue(dev.opencoach.mobile.text.CheckinCard.questions(before, false).any { it.key == part }, "the spot is asked before")
        store.checkinQueue(before).attach("visit 1", { listOf(TodayStore.ENERGY, part) }, { true })
        refuse = true
        store.answerSpot(part, BodyAnswer.WORSE)
        advanceTimeBy(100)
        assertTrue(store.checkinView.value.tracks[part] is dev.opencoach.mobile.state.TrackState.Refused, "refused")
        paths.clear()
        removed = true // the server no longer lists the spot
        advanceTimeBy(1000)
        assertEquals(emptyList(), paths.filter { it == "GET /api/status" }, "not before the wait")
        advanceUntilIdle()
        assertEquals(1, paths.count { it == "GET /api/status" }, "the re-read ran after the wait")
        val after = (store.status.state.value as LoadState.Data).value
        assertFalse(dev.opencoach.mobile.text.CheckinCard.questions(after, false).any { it.key == part }, "the served status stops asking the spot")
    }

    @Test
    fun `an answer given on the spot page is selected on the card after going back and Meegenomen can still come`() = runTest {
        val store = TodayStore(this, api(mutableListOf())) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        val ids = listOf(TodayStore.ENERGY, part)
        store.checkinQueue(served()).attach("visit 1", { ids }, { true }) // the card, then the spot page
        store.answerSpot(part, BodyAnswer.BETTER)
        advanceUntilIdle()
        val back = store.checkinQueue(served()) // the card again: the page was popped, not a new visit
        back.attach("visit 1", { ids }, { true })
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Spot(BodyAnswer.BETTER), back.view.value.picked[part])
        back.tap(TodayStore.ENERGY, dev.opencoach.mobile.state.CheckinAnswer.Energy(3))
        advanceUntilIdle()
        assertTrue(back.view.value.complete, "the spot counts as stored")
    }

    @Test
    fun `the queue view is one flow that follows the queue to the next day`() = runTest {
        val store = TodayStore(this, api(mutableListOf(), failFollowUp = { true })) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        assertTrue(store.checkinView.value.tracks.isEmpty(), "no queue yet")
        store.answerSpot(part, BodyAnswer.WORSE)
        advanceUntilIdle()
        assertEquals(setOf(part), store.checkinView.value.heldKeys, "the failed answer is in the flow")
        val failed = store.checkinView.value.tracks[part] as dev.opencoach.mobile.state.TrackState.Failed
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Spot(BodyAnswer.WORSE), failed.value)
        // A new day: the old queue ends, the flow is the new queue's (nothing held), and its taps show in the same flow.
        store.checkinQueue(served(date = "2026-11-23"))
        assertTrue(store.checkinView.value.heldKeys.isEmpty(), "the new day's queue holds nothing")
        store.checkinQueue(served(date = "2026-11-23")).tap(part, dev.opencoach.mobile.state.CheckinAnswer.Spot(BodyAnswer.SAME))
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Spot(BodyAnswer.SAME), store.checkinView.value.picked[part])
        advanceUntilIdle()
    }

    @Test
    fun `the body page queue shows a tap at once and its failure and Opnieuw sends the same answer again`() = runTest {
        val paths = mutableListOf<String>()
        var down = true
        val store = TodayStore(this, api(paths, putMs = 3000, failFollowUp = { down })) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        val queue = dev.opencoach.mobile.state.BodyQueue(store.checkinView, store.status.state, { store.checkinQueue(it) }, { store.retry(it) })
        val body = dev.opencoach.mobile.state.BodyStore(this, api(paths), answerVia = store::answerSpot, queue = queue)
        (store.status.state.value as dev.opencoach.mobile.state.LoadState.Data).value.let { queue.serve(it) }
        body.answer(part, BodyAnswer.WORSE)
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Spot(BodyAnswer.WORSE), queue.view.value.picked[part], "shown at once, before it is stored")
        advanceUntilIdle()
        assertTrue(queue.view.value.tracks[part] is dev.opencoach.mobile.state.TrackState.Failed, "the failure is in the page's view")
        down = false
        paths.clear()
        queue.retry(part)
        advanceUntilIdle()
        assertEquals(listOf("PUT /api/body/today/$part/follow-up"), paths.filter { it.startsWith("PUT") }, "the same answer, once")
        assertTrue(queue.view.value.heldKeys.isEmpty())
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Spot(BodyAnswer.WORSE), queue.view.value.picked[part])
    }

    @Test
    fun `a check-in made elsewhere shows as stored when the status is read again`() = runTest {
        val store = TodayStore(this, api(mutableListOf())) {}
        store.reload()
        advanceUntilIdle()
        assertNull(store.checkinQueue(served()).view.value.picked[TodayStore.ENERGY])
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Energy(4), store.checkinQueue(served(energy = 4)).view.value.picked[TodayStore.ENERGY])
    }

    @Test
    fun `a new day ends the old queue so a tap waiting in it is never sent`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, putMs = 5000)) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        val old = store.checkinQueue(served())
        old.tap(TodayStore.ENERGY, dev.opencoach.mobile.state.CheckinAnswer.Energy(2))
        old.tap(TodayStore.ENERGY, dev.opencoach.mobile.state.CheckinAnswer.Energy(3))
        advanceTimeBy(1000)
        val today = store.checkinQueue(served(date = "2026-11-23"))
        assertTrue(today !== old)
        advanceUntilIdle()
        assertEquals(1, paths.count { it == "PUT /api/checkin/today" })
    }

    @Test
    fun `a log-out with a tap waiting sends nothing more and the tap is not shown as stored`() = runTest {
        val paths = mutableListOf<String>()
        var session = true
        val store = TodayStore(this, api(paths, putMs = 5000), sessionAlive = { session }) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        val queue = store.checkinQueue(served())
        queue.tap(TodayStore.ENERGY, dev.opencoach.mobile.state.CheckinAnswer.Energy(2))
        queue.tap(TodayStore.ENERGY, dev.opencoach.mobile.state.CheckinAnswer.Energy(3))
        advanceTimeBy(1000)
        session = false // the person logged out: the stores are rebuilt for the next login
        advanceUntilIdle()
        assertEquals(1, paths.count { it == "PUT /api/checkin/today" })
        assertEquals(1, paths.count { it == "GET /api/status" }, "no re-read after the log-out (the one read is the first load)")
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Energy(2), queue.view.value.picked[TodayStore.ENERGY], "Oké was never sent, so it is not the answer shown")
    }

    @Test
    fun `ready without a user name still sends Moe and Oke in order and Oke is stored`() = runTest {
        // A launch on a bad line ends Ready without a name (the session check timed out): `noteAllowed` is false, the session is the same one.
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, putMs = 3000), noteAllowed = { false }, sessionAlive = { true }) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        val queue = store.checkinQueue(served())
        queue.tap(TodayStore.ENERGY, dev.opencoach.mobile.state.CheckinAnswer.Energy(2))
        queue.tap(TodayStore.ENERGY, dev.opencoach.mobile.state.CheckinAnswer.Energy(3))
        advanceUntilIdle()
        assertEquals(2, paths.count { it == "PUT /api/checkin/today" }, "Moe, then Oké")
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Energy(3), queue.view.value.picked[TodayStore.ENERGY])
        assertEquals(dev.opencoach.mobile.state.TrackState.Saved, queue.view.value.tracks[TodayStore.ENERGY])
    }

    @Test
    fun `a failed spot answered on the body page loses its failure and Meegenomen can come`() = runTest {
        val paths = mutableListOf<String>()
        var down = true
        val store = TodayStore(this, api(paths, failFollowUp = { down })) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        val ids = listOf(TodayStore.ENERGY, part)
        val card = store.checkinQueue(served())
        card.attach("visit 1", { ids }, { true })
        card.tap(part, dev.opencoach.mobile.state.CheckinAnswer.Spot(BodyAnswer.SAME))
        advanceUntilIdle()
        assertEquals(setOf(part), store.checkinView.value.heldKeys, "the card says it failed")
        down = false
        // The body page's row (Lichaam › "Vandaag nog te beantwoorden") answers through the same queue.
        val body = dev.opencoach.mobile.state.BodyStore(this, api(paths), answerVia = store::answerSpot)
        body.answer(part, BodyAnswer.BETTER)
        advanceUntilIdle()
        assertTrue(store.checkinView.value.heldKeys.isEmpty(), "answered elsewhere: the failure is gone")
        card.tap(TodayStore.ENERGY, dev.opencoach.mobile.state.CheckinAnswer.Energy(3))
        advanceUntilIdle()
        assertTrue(card.view.value.complete, "Meegenomen can come")
    }

    @Test
    fun `the body page answer waits behind a running request of the same part and never crosses it`() = runTest {
        val open = mutableMapOf<String, IntArray>()
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, putMs = 5000, open = open)) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        store.checkinQueue(served()).tap(part, dev.opencoach.mobile.state.CheckinAnswer.Spot(BodyAnswer.SAME))
        advanceTimeBy(1000)
        dev.opencoach.mobile.state.BodyStore(this, api(paths), answerVia = store::answerSpot).answer(part, BodyAnswer.BETTER)
        advanceUntilIdle()
        assertEquals(1, open.getValue("/api/body/today/$part/follow-up")[1], "never two at once")
        assertEquals(2, paths.count { it == "PUT /api/body/today/$part/follow-up" })
    }

    @Test
    fun `own save Moe then a status read after it with Fris selects Fris and a status read before it changes nothing`() = runTest {
        val paths = mutableListOf<String>()
        var energyOnServer = "null"
        val store = TodayStore(this, api(paths, statusBody = { Fixtures.status.replace("\"energy\": null", "\"energy\": $energyOnServer") })) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        val first = (store.status.state.value as LoadState.Data).value
        val readBefore = store.status.startedAt
        val queue = store.checkinQueue(first)
        queue.tap(TodayStore.ENERGY, dev.opencoach.mobile.state.CheckinAnswer.Energy(2))
        advanceUntilIdle() // stored; the re-read follows and the server (the mock) still says nothing
        // A status read that started before the save, served late with Fris: changes nothing.
        energyOnServer = "4"
        val late = dev.opencoach.mobile.api.ApiJson.decodeFromString<dev.opencoach.mobile.api.Status>(Fixtures.status.replace("\"energy\": null", "\"energy\": 4"))
        queue.serve(dev.opencoach.mobile.text.CheckinCard.stored(late), readBefore)
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Energy(2), queue.view.value.picked[TodayStore.ENERGY])
        // The next read starts after the save: Fris is what the server holds.
        store.status.reload()
        advanceUntilIdle()
        val newer = (store.status.state.value as LoadState.Data).value
        assertTrue(store.status.startedAt > readBefore)
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Energy(4), store.checkinQueue(newer).view.value.picked[TodayStore.ENERGY])
        store.newVisit()
        assertEquals(dev.opencoach.mobile.state.CheckinAnswer.Energy(4), store.checkinQueue(newer).view.value.picked[TodayStore.ENERGY], "and in a new visit")
    }

    @Test
    fun `leaving the card within 1_2 s of a tap still re-reads the verdict once`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths)) { kotlinx.coroutines.delay(it) }
        store.reload()
        advanceUntilIdle()
        paths.clear()
        store.checkinQueue(served()).tap(TodayStore.ENERGY, dev.opencoach.mobile.state.CheckinAnswer.Energy(3))
        advanceTimeBy(300) // the card is gone: the store holds the queue
        advanceUntilIdle()
        assertEquals(1, paths.count { it == "GET /api/status" })
    }

    @Test
    fun `a new visit clears the saved lines and counts up`() = runTest {
        val store = TodayStore(this, api(mutableListOf())) {}
        store.answerEnergy(4)
        advanceUntilIdle()
        store.newVisit()
        assertTrue(store.saved.value.isEmpty())
        assertEquals(1, store.visit.value)
    }
}
