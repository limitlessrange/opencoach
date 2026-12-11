package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.PartSuggestions
import dev.garmincoach.mobile.state.BodyCoachStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.doneKey
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BodyCoachStoreTest {
    private val calls = mutableListOf<String>()
    /** Statuses the next writes answer with; empty = 200 with the part's suggestions as the server holds them. */
    private val writeStatuses = ArrayDeque<HttpStatusCode>()
    private val doneOnServer = mutableSetOf<String>()

    private val id = "Pyramid"
    private val part = "lower-back"

    private fun partJson(): String {
        val base = ApiJson.decodeFromString<PartSuggestions>(Fixtures.adrBodySuggestionsPart)
        val spot = base.spot ?: error("fixture has a spot")
        val marked = spot.copy(exercises = spot.exercises.map { it.copy(doneToday = it.id in doneOnServer) })
        return ApiJson.encodeToString(PartSuggestions.serializer(), base.copy(spot = marked))
    }

    private fun TestScope.api() = GarminCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
        dispatcher = StandardTestDispatcher(testScheduler)
        addHandler { req ->
            calls += "${req.method.value} ${req.url.encodedPath}"
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when {
                req.method == HttpMethod.Get -> respond(partJson(), HttpStatusCode.OK, json)
                else -> {
                    val status = writeStatuses.removeFirstOrNull() ?: HttpStatusCode.OK
                    if (status == HttpStatusCode.OK) {
                        val exercise = req.url.encodedPath.removePrefix("/api/exercises/").removeSuffix("/done")
                        if (req.method == HttpMethod.Put) doneOnServer += exercise else doneOnServer -= exercise
                        respond(partJson(), status, json)
                    } else {
                        respond("""{"code":"BOOM"}""", status, json)
                    }
                }
            }
        }
    })))

    private fun BodyCoachStore.serverDone(): Boolean {
        val data = (part(part).state.value as LoadState.Data).value
        return data.spot?.exercises?.first { it.id == id }?.doneToday ?: false
    }

    @Test
    fun `tap Gedaan shows the mark at once and the answer confirms it`() = runTest {
        val store = BodyCoachStore(this, api())
        store.part(part)
        advanceUntilIdle()
        assertFalse(store.isDone(id, part, store.serverDone()))

        store.toggle(id, part, store.serverDone())
        // Before any answer: done as far as the screen is concerned.
        assertTrue(store.isDone(id, part, false))
        advanceUntilIdle()
        assertTrue(store.marks.value.isEmpty())
        assertTrue(store.serverDone())
        assertTrue(store.isDone(id, part, store.serverDone()))
        assertTrue(store.failed.value.isEmpty())
        assertTrue("PUT /api/exercises/$id/done" in calls)
    }

    @Test
    fun `tapping a done exercise takes the mark back with a DELETE`() = runTest {
        doneOnServer += id
        val store = BodyCoachStore(this, api())
        store.part(part)
        advanceUntilIdle()
        assertTrue(store.serverDone())

        store.toggle(id, part, store.serverDone())
        assertFalse(store.isDone(id, part, true))
        advanceUntilIdle()
        assertFalse(store.serverDone())
        assertTrue("DELETE /api/exercises/$id/done" in calls)
    }

    @Test
    fun `a failed write reverts the mark and shows not saved and retry saves it`() = runTest {
        val store = BodyCoachStore(this, api())
        store.part(part)
        advanceUntilIdle()
        writeStatuses += HttpStatusCode.InternalServerError

        store.setDone(id, part, true)
        assertTrue(store.isDone(id, part, false))
        advanceUntilIdle()
        // Reverted to what the server said, flagged with the wish to repeat.
        assertFalse(store.isDone(id, part, store.serverDone()))
        assertEquals(mapOf(doneKey(id, part) to true), store.failed.value)
        assertIs<LoadState.Data<PartSuggestions>>(store.part(part).state.value)

        store.retry(id, part)
        assertTrue(store.failed.value.isEmpty())
        assertTrue(store.isDone(id, part, false))
        advanceUntilIdle()
        assertTrue(store.serverDone())
        assertTrue(store.failed.value.isEmpty())
        assertEquals(2, calls.count { it == "PUT /api/exercises/$id/done" })
    }

    @Test
    fun `an older answer does not overwrite a newer tap`() = runTest {
        val store = BodyCoachStore(this, api())
        store.part(part)
        advanceUntilIdle()
        store.setDone(id, part, true)
        store.setDone(id, part, false)
        assertFalse(store.isDone(id, part, false))
        advanceUntilIdle()
        assertFalse(store.serverDone())
        assertTrue(store.marks.value.isEmpty())
        assertEquals(listOf("PUT", "DELETE"), calls.filter { !it.startsWith("GET") }.map { it.substringBefore(' ') })
    }

    @Test
    fun `the suggestions and an exercise load once per key`() = runTest {
        val store = BodyCoachStore(this, api())
        val a = store.part(part)
        assertEquals(a, store.part(part))
        assertEquals(store.exercise("Pyramid"), store.exercise("Pyramid"))
        advanceUntilIdle()
        assertEquals(2, calls.count { it.startsWith("GET") })
    }
}
