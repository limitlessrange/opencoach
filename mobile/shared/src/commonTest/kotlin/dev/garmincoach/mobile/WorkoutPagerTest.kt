package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.WorkoutPager
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WorkoutPagerTest {
    private fun item(id: Long, start: String) =
        """{"id":$id,"typeKey":"running","startTime":"${start}Z","startTimeLocal":"$start","durationSeconds":1800}"""

    private fun page(ids: List<Pair<Long, String>>, next: String?) =
        """{"workouts":[${ids.joinToString(",") { item(it.first, it.second) }}],"nextBefore":${next?.let { "\"$it\"" } ?: "null"},"types":[{"typeKey":"running","count":3}]}"""

    private fun TestScope.api(paths: MutableList<String>, answer: (String) -> Pair<HttpStatusCode, String>) =
        GarminCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { req ->
                paths += req.url.encodedPathAndQuery
                val (status, body) = answer(req.url.encodedPathAndQuery)
                respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        })))

    @Test
    fun `load more passes the cursor back verbatim and appends without duplicates`() = runTest {
        val paths = mutableListOf<String>()
        val pager = WorkoutPager(this, api(paths) { path ->
            HttpStatusCode.OK to if ("before=" in path) {
                page(listOf(2L to "2026-11-10T08:00:00", 3L to "2026-11-09T08:00:00"), null)
            } else {
                page(listOf(1L to "2026-11-20T08:00:00", 2L to "2026-11-10T08:00:00"), "2026-11-10T08:00:00Z_2")
            }
        })
        pager.load()
        advanceUntilIdle()
        pager.loadMore()
        advanceUntilIdle()
        val pages = assertIs<LoadState.Data<dev.garmincoach.mobile.state.WorkoutPages>>(pager.state.value).value
        assertEquals(listOf(1L, 2L, 3L), pages.items.map { it.id })
        assertNull(pages.nextBefore)
        assertEquals(listOf("/api/workouts", "/api/workouts?before=2026-11-10T08%3A00%3A00Z_2"), paths)
        // Nothing more to load: no request.
        pager.loadMore()
        advanceUntilIdle()
        assertEquals(2, paths.size)
    }

    @Test
    fun `a type filter starts over and a failed next page keeps what was loaded`() = runTest {
        val paths = mutableListOf<String>()
        val pager = WorkoutPager(this, api(paths) { path ->
            if ("before=" in path) HttpStatusCode.InternalServerError to """{"code":"BOOM"}"""
            else HttpStatusCode.OK to page(listOf(5L to "2026-11-20T08:00:00"), "c1")
        })
        pager.load("running")
        advanceUntilIdle()
        pager.loadMore()
        advanceUntilIdle()
        val pages = assertIs<LoadState.Data<dev.garmincoach.mobile.state.WorkoutPages>>(pager.state.value).value
        assertEquals("running", pages.type)
        assertEquals(listOf(5L), pages.items.map { it.id })
        assertEquals(500, pages.moreError?.status)
        assertEquals("c1", pages.nextBefore)
        assertEquals("/api/workouts?type=running", paths.first())
        assertEquals("/api/workouts?type=running&before=c1", paths.last())
    }
}
