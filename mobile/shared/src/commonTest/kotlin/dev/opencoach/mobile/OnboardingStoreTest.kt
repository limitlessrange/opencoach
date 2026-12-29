package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.OnboardingStep
import dev.opencoach.mobile.api.OnboardingView
import dev.opencoach.mobile.api.SyncStatus
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.Landing
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0033 O5 (client): the onboarding flow's state. Any non-200 of the read is no flow; every navigation writes the step (back included);
 * the flow ends only through the finish; a saved key asks for one sync.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class OnboardingStoreTest {
    private class Server(answers: Map<String, Pair<Int, String>>) {
        val answers = answers.toMutableMap()
        val log = ConcurrentLog<String>()
        fun api(scope: TestScope) = OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += "$line ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                    val hit = this@Server.answers[line] ?: (200 to "{}")
                    if (hit.first == 0) throw IllegalStateException("offline")
                    respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )
        fun count(prefix: String) = log.toList().count { it.startsWith(prefix) }
    }

    private val get = "GET /api/onboarding"
    private val put = "PUT /api/onboarding"
    private val fin = "POST /api/onboarding/finish"
    private val fresh = 200 to Fixtures.adr33OnboardingNew
    private val atFunctions = 200 to Fixtures.adr33OnboardingFunctions
    private val done = 200 to Fixtures.adr33OnboardingDone

    private fun view(show: Boolean, step: String) = 200 to """{"show":$show,"step":"$step","completedAt":null,"completedVia":null}"""

    private fun TestScope.stores(server: Server) = AppStores(this, server.api(this))

    @Test
    fun `a new person opens the flow at Welkom`() = runTest {
        val server = Server(mapOf(get to fresh))
        val s = stores(server).onboarding
        assertFalse(s.show.value, "nothing is shown before the first read")
        s.read()
        advanceUntilIdle()
        assertTrue(s.show.value)
        assertEquals(OnboardingStep.WELCOME, s.step.value)
    }

    @Test
    fun `a stored step is where the flow resumes`() = runTest {
        for ((key, step) in listOf("WELCOME" to OnboardingStep.WELCOME, "GARMIN" to OnboardingStep.GARMIN, "FUNCTIONS" to OnboardingStep.FUNCTIONS, "COACH" to OnboardingStep.COACH)) {
            val server = Server(mapOf(get to view(true, key)))
            val s = stores(server).onboarding
            s.read()
            advanceUntilIdle()
            assertTrue(s.show.value, key)
            assertEquals(step, s.step.value, key)
        }
    }

    @Test
    fun `a step this app does not know resumes at Welkom`() = runTest {
        val server = Server(mapOf(get to view(true, "TEACUP")))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        assertTrue(s.show.value)
        assertEquals(OnboardingStep.WELCOME, s.step.value)
    }

    @Test
    fun `show false never opens the flow`() = runTest {
        val server = Server(mapOf(get to done))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        assertFalse(s.show.value)
    }

    @Test
    fun `any answer that is not a 200 means no flow`() = runTest {
        for (code in listOf(404, 500, 503, 401, 0)) {
            val server = Server(mapOf(get to (code to "{}")))
            val s = stores(server).onboarding
            s.read()
            advanceUntilIdle()
            assertFalse(s.show.value, "code $code")
        }
    }

    @Test
    fun `a foreground read with show false closes an open flow`() = runTest {
        val server = Server(mapOf(get to fresh))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        assertTrue(s.show.value)
        server.answers[get] = done
        s.read()
        advanceUntilIdle()
        assertFalse(s.show.value)
    }

    @Test
    fun `a start read that fails after an answer that closed the flow stays closed`() = runTest {
        val server = Server(mapOf(get to done))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        server.answers[get] = 500 to "{}"
        s.read()
        advanceUntilIdle()
        assertFalse(s.show.value)
    }

    @Test
    fun `a forward button writes the step before it moves`() = runTest {
        val server = Server(mapOf(get to fresh, put to atFunctions))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        s.go(OnboardingStep.GARMIN)
        assertEquals(OnboardingStep.WELCOME, s.step.value, "not moved before the write answered")
        advanceUntilIdle()
        assertEquals(OnboardingStep.GARMIN, s.step.value)
        assertTrue(server.log.toList().contains("PUT /api/onboarding {\"step\":\"GARMIN\"}"), server.log.toList().toString())
        assertFalse(s.failed.value)
    }

    @Test
    fun `a forward write that fails keeps the person here and shows the one failure line`() = runTest {
        val server = Server(mapOf(get to fresh, put to (500 to "{}")))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        s.go(OnboardingStep.GARMIN)
        advanceUntilIdle()
        assertEquals(OnboardingStep.WELCOME, s.step.value)
        assertTrue(s.failed.value)
        server.answers[put] = atFunctions
        s.retry()
        advanceUntilIdle()
        assertEquals(OnboardingStep.GARMIN, s.step.value)
        assertFalse(s.failed.value)
        assertEquals(2, server.count(put))
    }

    @Test
    fun `back writes the step too and a failed back write shows the failure line`() = runTest {
        val server = Server(mapOf(get to view(true, "COACH"), put to (500 to "{}")))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        s.moveTo(OnboardingStep.FUNCTIONS)
        assertEquals(OnboardingStep.FUNCTIONS, s.step.value, "the screen is already there (native back)")
        advanceUntilIdle()
        assertTrue(server.log.toList().contains("PUT /api/onboarding {\"step\":\"FUNCTIONS\"}"))
        assertTrue(s.failed.value)
        server.answers[put] = atFunctions
        s.retry()
        advanceUntilIdle()
        assertFalse(s.failed.value)
        assertEquals(2, server.count(put))
    }

    @Test
    fun `Later koppelen and Nee write the step like any button`() = runTest {
        val server = Server(mapOf(get to view(true, "GARMIN"), put to atFunctions))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        s.go(OnboardingStep.FUNCTIONS)
        advanceUntilIdle()
        assertEquals(OnboardingStep.FUNCTIONS, s.step.value)
        assertEquals(1, server.count(put))
    }

    @Test
    fun `finish from Welkom sends LATER and closes the flow`() = runTest {
        val server = Server(mapOf(get to fresh, fin to done))
        val st = stores(server)
        st.onboarding.read()
        advanceUntilIdle()
        st.onboarding.finish("LATER")
        advanceUntilIdle()
        assertTrue(server.log.toList().contains("POST /api/onboarding/finish {\"via\":\"LATER\"}"), server.log.toList().toString())
        assertFalse(st.onboarding.show.value)
        assertEquals(Landing.TODAY, st.onboarding.takeLanding())
    }

    @Test
    fun `finish from step 3 sends DONE and Kennismaken lands on the Coach tab once`() = runTest {
        val server = Server(mapOf(get to view(true, "COACH"), fin to done))
        val st = stores(server)
        st.onboarding.read()
        advanceUntilIdle()
        st.onboarding.finish("DONE", Landing.COACH)
        advanceUntilIdle()
        assertTrue(server.log.toList().contains("POST /api/onboarding/finish {\"via\":\"DONE\"}"))
        assertFalse(st.onboarding.show.value)
        assertEquals(Landing.COACH, st.onboarding.takeLanding())
        assertEquals(Landing.TODAY, st.onboarding.takeLanding(), "the landing is taken once")
    }

    @Test
    fun `a finish that fails keeps the flow open with the failure line and a retry`() = runTest {
        val server = Server(mapOf(get to view(true, "COACH"), fin to (500 to "{}")))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        s.finish("DONE")
        advanceUntilIdle()
        assertTrue(s.show.value)
        assertTrue(s.failed.value)
        server.answers[fin] = done
        s.retry()
        advanceUntilIdle()
        assertFalse(s.show.value)
        assertEquals(2, server.count(fin))
    }

    @Test
    fun `the path Ja plus key plus functions plus coach ends with DONE`() = runTest {
        val server = Server(mapOf(get to fresh, put to atFunctions, fin to done, "POST /api/sync" to (202 to """{"result":"STARTED"}"""), "GET /api/sync/status" to (200 to Fixtures.adr33SyncStatusBackfill)))
        val st = stores(server)
        val s = st.onboarding
        s.read(); advanceUntilIdle()
        s.go(OnboardingStep.GARMIN); advanceUntilIdle()
        s.keySaved(); advanceUntilIdle()
        s.go(OnboardingStep.FUNCTIONS); advanceUntilIdle()
        s.go(OnboardingStep.COACH); advanceUntilIdle()
        s.finish("DONE"); advanceUntilIdle()
        assertFalse(s.show.value)
        assertEquals(1, server.count("POST /api/sync"))
        assertEquals(listOf("GARMIN", "FUNCTIONS", "COACH"), server.log.toList().filter { it.startsWith(put) }.map { it.substringAfter("\"step\":\"").substringBefore('"') })
    }

    @Test
    fun `the path Ja plus Later koppelen skips the key and sends no sync`() = runTest {
        val server = Server(mapOf(get to fresh, put to atFunctions, fin to done))
        val s = stores(server).onboarding
        s.read(); advanceUntilIdle()
        s.go(OnboardingStep.GARMIN); advanceUntilIdle()
        s.go(OnboardingStep.FUNCTIONS); advanceUntilIdle()
        s.go(OnboardingStep.COACH); advanceUntilIdle()
        s.finish("DONE"); advanceUntilIdle()
        assertFalse(s.show.value)
        assertEquals(0, server.count("POST /api/sync"))
    }

    @Test
    fun `the path Nee answers NO and ends with DONE without a key`() = runTest {
        val server = Server(mapOf(get to fresh, put to atFunctions, fin to done, "PUT /api/functions/garmin" to (200 to Fixtures.adr33FunctionsNone)))
        val st = stores(server)
        val s = st.onboarding
        s.read(); advanceUntilIdle()
        s.go(OnboardingStep.GARMIN); advanceUntilIdle()
        st.functions.answerGarmin("NO"); advanceUntilIdle()
        s.go(OnboardingStep.FUNCTIONS); advanceUntilIdle()
        s.go(OnboardingStep.COACH); advanceUntilIdle()
        s.finish("DONE"); advanceUntilIdle()
        assertTrue(server.log.toList().contains("PUT /api/functions/garmin {\"answer\":\"NO\"}"), server.log.toList().toString())
        assertFalse(s.show.value)
        assertEquals(0, server.count("PUT /api/garmin/key"))
    }

    @Test
    fun `a saved key asks for one sync and 409 counts as a start`() = runTest {
        val server = Server(mapOf("POST /api/sync" to (409 to """{"code":"SYNC_ALREADY_RUNNING"}"""), "GET /api/sync/status" to (200 to Fixtures.adr33SyncStatusBackfill)))
        val st = stores(server)
        st.onboarding.keySaved()
        advanceUntilIdle()
        assertTrue(st.onboarding.savedKey.value)
        assertEquals(1, server.count("POST /api/sync"))
        assertEquals(409, st.onboarding.syncAnswer.value?.error?.status)
        assertNotNull(st.firstSync.status.value, "the strip is read right after")
    }

    @Test
    fun `a sync that answers 503 is kept for the existing sync words`() = runTest {
        val server = Server(mapOf("POST /api/sync" to (503 to """{"code":"SYNC_DISABLED"}""")))
        val st = stores(server)
        st.onboarding.keySaved()
        advanceUntilIdle()
        assertEquals(503, st.onboarding.syncAnswer.value?.error?.status)
        assertTrue(st.onboarding.savedKey.value, "no auto-advance and the key stays saved")
        assertEquals(OnboardingStep.WELCOME, st.onboarding.step.value)
    }

    @Test
    fun `the direction track writes the profile with the default pace and gives it back on failure`() = runTest {
        val server = Server(mapOf("PUT /api/coach/profile" to (500 to "{}")))
        val st = stores(server)
        st.coach.profile.set(profile())
        st.onboarding.chooseDirection(WeightDirection.LOSE)
        advanceUntilIdle()
        assertTrue(server.log.toList().any { it.startsWith("PUT /api/coach/profile") && it.contains("\"weightDirection\":\"LOSE\"") }, server.log.toList().toString())
        assertNull(st.onboarding.direction.value)
        assertTrue(st.onboarding.directionFailed.value)
    }

    @Test
    fun `a new store has no flow of the previous person`() = runTest {
        val server = Server(mapOf(get to fresh))
        val first = stores(server)
        first.onboarding.read()
        advanceUntilIdle()
        assertTrue(first.onboarding.show.value)
        val second = stores(server)
        assertFalse(second.onboarding.show.value)
        assertEquals(OnboardingStep.WELCOME, second.onboarding.step.value)
        assertFalse(second.onboarding.savedKey.value)
    }

    @Test
    fun `the contract fixtures decode`() {
        val v = ApiJson.decodeFromString(OnboardingView.serializer(), Fixtures.adr33OnboardingDone)
        assertFalse(v.show)
        assertEquals(OnboardingStep.COACH, v.step)
        assertEquals("DONE", v.completedVia)
        assertEquals(OnboardingStep.UNKNOWN, ApiJson.decodeFromString(OnboardingView.serializer(), """{"show":true,"step":"X"}""").step)
    }

    // ---- the first-sync read ----

    private fun status(active: Boolean, complete: Boolean, daysIn: Int = 5): String =
        ApiJson.encodeToString(SyncStatus.serializer(), ApiJson.decodeFromString(SyncStatus.serializer(), Fixtures.adr33SyncStatusBackfill).let {
            it.copy(backfill = it.backfill?.copy(active = active, complete = complete, daysIn = daysIn))
        })

    @Test
    fun `the first sync is read again while it is active and stops when it is not`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (200 to status(active = true, complete = false))))
        val pauses = ConcurrentLog<Long>()
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this)) { pauses += it; if (pauses.toList().size == 2) server.answers["GET /api/sync/status"] = 200 to status(active = false, complete = true, daysIn = 10) }
        store.poll()
        assertEquals(listOf(5_000L, 5_000L), pauses.toList())
        assertEquals(3, server.count("GET /api/sync/status"))
        assertTrue(store.sawDone.value, "Vandaag shows Alles binnen in the session that saw it finish")
    }

    @Test
    fun `a step write that answers show false closes the flow`() = runTest {
        val server = Server(mapOf(get to fresh, put to done))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        s.go(OnboardingStep.GARMIN)
        advanceUntilIdle()
        assertFalse(s.show.value)
    }

    @Test
    fun `a read sent before a write never applies`() = runTest {
        val server = Server(mapOf(get to fresh, put to atFunctions))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        assertTrue(s.show.value, "the flow is open")
        // The read is sent first, the write after it: the read's answer (show false) is older than the write and is dropped.
        server.answers[get] = done
        s.read()
        s.go(OnboardingStep.GARMIN)
        advanceUntilIdle()
        assertTrue(s.show.value, "the older read did not close the flow")
        assertEquals(OnboardingStep.GARMIN, s.step.value)
    }

    @Test
    fun `a failed foreground read keeps an open flow where it is`() = runTest {
        val server = Server(mapOf(get to atFunctions))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        server.answers[get] = 500 to "{}"
        s.read()
        advanceUntilIdle()
        assertTrue(s.show.value, "E64: only a 200 with show false closes an open flow")
        assertEquals(OnboardingStep.FUNCTIONS, s.step.value)
    }

    @Test
    fun `the landing is set before the flow closes and put back when the finish fails`() = runTest {
        val server = Server(mapOf(get to atFunctions, fin to (500 to "{}")))
        val s = stores(server).onboarding
        s.read()
        advanceUntilIdle()
        s.finish("DONE", Landing.COACH)
        advanceUntilIdle()
        assertTrue(s.show.value, "a failed finish keeps the flow")
        assertEquals(Landing.TODAY, s.takeLanding(), "the failed finish did not leave a landing behind")
        server.answers[fin] = done
        s.finish("DONE", Landing.COACH)
        advanceUntilIdle()
        assertFalse(s.show.value)
        assertEquals(Landing.COACH, s.takeLanding())
    }

    // ---- one poll job (A5, E61) ----

    @Test
    fun `two screens that show the strip run one poll with one GET per interval`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (200 to status(active = true, complete = false))))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.setVisible("vandaag", true)
        store.setVisible("step", true)
        store.start()
        runCurrent()
        advanceTimeBy(11_000)
        runCurrent()
        assertEquals(3, server.count("GET /api/sync/status"), "reads at 0 s, 5 s and 10 s from ONE job")
        store.setVisible("vandaag", false)
        assertTrue(store.polling, "the step still shows the strip")
        store.setVisible("step", false)
        assertFalse(store.polling, "hidden everywhere: no poll")
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(3, server.count("GET /api/sync/status"))
    }

    @Test
    fun `the shell hiding the Vandaag tab stops the poll though its composition never said so and showing it starts it again 358`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (200 to status(active = true, complete = false))))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.setVisible(dev.opencoach.mobile.state.FirstSyncStore.TODAY_VIEWER, true) // the tab's own composition registered
        runCurrent()
        assertTrue(store.polling)
        store.setTodayShown(false) // another tab was chosen: only the shell's word arrives
        assertFalse(store.polling, "a tab that is not on show polls nothing")
        val reads = server.count("GET /api/sync/status")
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(reads, server.count("GET /api/sync/status"))
        store.restart() // the app comes to the front while the tab is hidden
        assertFalse(store.polling, "a return to the front starts nothing for a hidden tab")
        store.setTodayShown(true)
        runCurrent()
        assertTrue(store.polling, "back on the tab the poll goes on")
        store.setVisible(dev.opencoach.mobile.state.FirstSyncStore.TODAY_VIEWER, false)
    }

    @Test
    fun `a flow step still polls while the Vandaag tab is hidden behind its cover`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (200 to status(active = true, complete = false))))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.setVisible(dev.opencoach.mobile.state.FirstSyncStore.TODAY_VIEWER, true)
        store.setVisible("step", true)
        store.setTodayShown(false)
        assertTrue(store.polling, "the step shows the strip")
        store.setVisible("step", false)
        assertFalse(store.polling)
        store.setVisible(dev.opencoach.mobile.state.FirstSyncStore.TODAY_VIEWER, false)
    }

    @Test
    fun `a poll that gave up starts again on the foreground while a strip is visible`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (500 to "{}")))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.setVisible("vandaag", true)
        advanceTimeBy(41_000)
        runCurrent()
        assertFalse(store.polling, "three failures stop it")
        assertEquals(3, server.count("GET /api/sync/status"))
        server.answers["GET /api/sync/status"] = 200 to status(active = true, complete = false)
        store.restart()
        runCurrent()
        assertEquals(4, server.count("GET /api/sync/status"), "the foreground read it again")
        store.setVisible("vandaag", false)
    }

    @Test
    fun `the foreground does not start a poll when no strip is visible`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (200 to status(active = true, complete = false))))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.restart()
        advanceUntilIdle()
        assertEquals(0, server.count("GET /api/sync/status"))
    }

    @Test
    fun `a failed first sync read backs off 10 s then 30 s and then stops`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (500 to "{}")))
        val pauses = ConcurrentLog<Long>()
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this)) { pauses += it }
        store.poll()
        assertEquals(listOf(10_000L, 30_000L), pauses.toList())
        assertEquals(3, server.count("GET /api/sync/status"))
    }

    @Test
    fun `Vandaag reads again when the days with data change and when the sync ends`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (200 to status(active = true, complete = false))))
        var progress = 0
        var round = 0
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this), onProgress = { progress++ }) {
            round++
            server.answers["GET /api/sync/status"] = 200 to when (round) {
                1 -> status(active = true, complete = false)
                else -> status(active = false, complete = true, daysIn = 10)
            }
        }
        store.poll()
        assertEquals(1, progress, "the sync ended: one re-read (the unchanged poll did not count)")
    }

    @Test
    fun `a first sync that was never seen active does not say it finished`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (200 to status(active = false, complete = true, daysIn = 10))))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.poll()
        assertFalse(store.sawDone.value)
    }

    private fun idle(running: Boolean): String =
        ApiJson.encodeToString(SyncStatus.serializer(), ApiJson.decodeFromString(SyncStatus.serializer(), Fixtures.adr33SyncStatusBackfill).copy(backfill = null, running = running))

    @Test
    fun `the poll goes on while a run is under way though the first sync is not active`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (200 to idle(running = true))))
        var progress = 0
        var round = 0
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this), onProgress = { progress++ }) {
            round++
            if (round == 2) server.answers["GET /api/sync/status"] = 200 to idle(running = false)
        }
        store.poll()
        assertEquals(3, server.count("GET /api/sync/status"), "two reads under way, one after the run ended")
        assertEquals(1, progress, "the run ended: Vandaag reads its status again")
    }

    @Test
    fun `an idle sync status ends the poll after one read`() = runTest {
        val server = Server(mapOf("GET /api/sync/status" to (200 to idle(running = false))))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.poll()
        assertEquals(1, server.count("GET /api/sync/status"))
    }

    @Test
    fun `after Nu ophalen started a run the polling starts again while Vandaag shows the strip`() = runTest {
        val server = Server(mapOf("POST /api/sync" to (200 to """{"result":"STARTED"}"""), "GET /api/sync/status" to (200 to idle(running = false))))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.setVisible("vandaag", true)
        runCurrent()
        assertFalse(store.polling, "the first read was idle: the poll ended")
        server.answers["GET /api/sync/status"] = 200 to idle(running = true)
        store.retry()
        runCurrent()
        assertTrue(store.polling, "the run is followed again")
        store.setVisible("vandaag", false)
    }

    @Test
    fun `Nu ophalen with no strip on show does not start a poll`() = runTest {
        val server = Server(mapOf("POST /api/sync" to (200 to """{"result":"STARTED"}"""), "GET /api/sync/status" to (200 to idle(running = true))))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.retry()
        advanceUntilIdle()
        assertFalse(store.polling)
    }

    /** "Starten lukte niet" is about the start only: a run that started and then failed to fetch says nothing here. */
    @Test
    fun `a start that worked says nothing when the fetching then fails`() = runTest {
        val ran = ApiJson.decodeFromString(SyncStatus.serializer(), idle(running = false))
        val failed = ApiJson.encodeToString(SyncStatus.serializer(), ran.copy(lastRun = dev.opencoach.mobile.api.SyncRun(9, "MANUAL", "FAILED", "2026-12-01T10:00:00Z")))
        val server = Server(mapOf("POST /api/sync" to (200 to """{"result":"STARTED"}"""), "GET /api/sync/status" to (200 to failed)))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.retry()
        advanceUntilIdle()
        assertNull(store.retryNote.value)
    }

    @Test
    fun `Nu ophalen asks for a sync and reads again and 409 is a start`() = runTest {
        val server = Server(mapOf("POST /api/sync" to (409 to """{"code":"SYNC_ALREADY_RUNNING"}"""), "GET /api/sync/status" to (200 to status(active = true, complete = false))))
        val store = dev.opencoach.mobile.state.FirstSyncStore(this, server.api(this))
        store.retry()
        advanceUntilIdle()
        assertEquals(1, server.count("POST /api/sync"))
        assertNull(store.retryNote.value)
        assertEquals(1, server.count("GET /api/sync/status"))
    }
}
