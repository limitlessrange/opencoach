package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.BodyAnswer
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.TodayStore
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
import kotlin.test.assertTrue

/** Vandaag's store in design v3: status + home in parallel, re-read both after a write, "Nu ophalen" waits for the sync. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StatusStoreTest {
    private fun TestScope.api(paths: MutableList<String>, runningPolls: Int = 0, failCheckin: Boolean = false): GarminCoachApi {
        var polls = 0
        return GarminCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { req ->
                val path = req.url.encodedPath
                paths += "${req.method.value} $path"
                val body = when {
                    path == "/api/status" -> Fixtures.status
                    path == "/api/home" -> Fixtures.home
                    path == "/api/dashboard" -> Fixtures.dashboard
                    path.startsWith("/api/healing/") -> Fixtures.healing
                    path == "/api/sync" -> """{"result":"STARTED"}"""
                    path == "/api/sync/status" -> """{"enabled":true,"running":${polls++ < runningPolls}}"""
                    path.startsWith("/api/checkin") -> """{"date":"2026-11-22","energy":4,"updatedAt":"2026-11-22T06:00:00Z"}"""
                    path.startsWith("/api/body") -> Fixtures.bodyPut
                    else -> "{}"
                }
                if (failCheckin && path.startsWith("/api/checkin")) {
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
            listOf("POST /api/sync", "GET /api/sync/status", "GET /api/sync/status", "GET /api/sync/status", "GET /api/status", "GET /api/home"),
            paths,
        )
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
        assertTrue(store.failed.value.isEmpty())
    }

    @Test
    fun `a failed tap is marked failed and nothing is re-read`() = runTest {
        val paths = mutableListOf<String>()
        val store = TodayStore(this, api(paths, failCheckin = true)) { kotlinx.coroutines.delay(it) }
        store.answerEnergy(2)
        advanceUntilIdle()
        assertEquals(setOf(TodayStore.ENERGY), store.failed.value)
        assertEquals(listOf("PUT /api/checkin/today"), paths)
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
