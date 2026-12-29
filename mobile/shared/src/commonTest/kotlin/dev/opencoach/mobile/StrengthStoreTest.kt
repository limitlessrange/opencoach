package dev.opencoach.mobile

import dev.opencoach.mobile.api.AdviceKind
import dev.opencoach.mobile.api.AdviceState
import dev.opencoach.mobile.api.StrengthExerciseDetail
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.StrengthOverview
import dev.opencoach.mobile.api.StrengthRange
import dev.opencoach.mobile.api.StrengthSettingsInput
import dev.opencoach.mobile.state.AdviceDecision
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.StrengthStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StrengthStoreTest {
    private val calls = mutableListOf<String>()
    /** Statuses the next writes answer with; empty = 200 with the overview minus the decided advice. */
    private val writeStatuses = ArrayDeque<HttpStatusCode>()
    private val decided = mutableSetOf<String>()
    /** Milliseconds the next writes take before they answer; empty = at once. */
    private val writeDelays = ArrayDeque<Long>()

    private val benchId = "UPDATE_WORKOUT:BENCH_PRESS.DUMBBELL_BENCH_PRESS:24801123073"
    private val squatId = "ADD_WEIGHT:SQUAT.GOBLET_SQUAT:24781100000"

    private fun overviewAfterDecisions(): String {
        val o = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adrStrengthOverview)
        val advice = o.advice.filter { it.id !in decided }
        val open = advice.map { it.exerciseKey }.toSet()
        return ApiJson.encodeToString(StrengthOverview.serializer(), o.copy(advice = advice, exercises = o.exercises.map { it.copy(openAdvice = it.exerciseKey in open) }))
    }

    private fun TestScope.api() = OpenCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
        dispatcher = StandardTestDispatcher(testScheduler)
        addHandler { req ->
            calls += "${req.method.value} ${req.url.encodedPath}"
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when {
                req.method == HttpMethod.Get && req.url.encodedPath == "/api/strength" -> respond(overviewAfterDecisions(), HttpStatusCode.OK, json)
                req.method == HttpMethod.Get -> respond(Fixtures.adrStrengthExercise, HttpStatusCode.OK, json)
                req.url.encodedPath.startsWith("/api/strength/advice/") -> {
                    val status = writeStatuses.removeFirstOrNull() ?: HttpStatusCode.OK
                    writeDelays.removeFirstOrNull()?.let { kotlinx.coroutines.delay(it) }
                    if (status == HttpStatusCode.OK) {
                        val id = listOf(benchId, squatId).first { req.url.encodedPath.contains(it.substringAfter(':').substringBefore(':')) }
                        if (req.method == HttpMethod.Delete) decided -= id else decided += id
                        respond(overviewAfterDecisions(), status, json)
                    } else {
                        respond("""{"code":"BOOM"}""", status, json)
                    }
                }
                else -> respond(Fixtures.adrStrengthExercise, HttpStatusCode.OK, json)
            }
        }
    })))

    private fun StrengthStore.advice() = ((overview.state.value as LoadState.Data).value).advice.map { it.id }
    private fun StrengthStore.openFlags() = ((overview.state.value as LoadState.Data).value).exercises.associate { it.exerciseKey to it.openAdvice }

    @Test
    fun `tap Done removes the advice at once and the answer keeps it gone`() = runTest {
        val store = StrengthStore(this, api())
        store.overview.reload()
        advanceUntilIdle()
        assertEquals(listOf(benchId, squatId), store.advice())

        store.done(benchId)
        // Before any answer: gone from the list, and its exercise no longer says "Voorstel open".
        assertEquals(listOf(squatId), store.advice())
        assertFalse(store.openFlags().getValue("BENCH_PRESS.DUMBBELL_BENCH_PRESS"))
        advanceUntilIdle()
        assertEquals(listOf(squatId), store.advice())
        assertTrue(store.failed.value.isEmpty())
        assertTrue(calls.any { it.startsWith("PUT ") && it.endsWith("/done") })
    }

    @Test
    fun `tap Dismiss writes dismiss and removes the advice`() = runTest {
        val store = StrengthStore(this, api())
        store.overview.reload()
        advanceUntilIdle()
        store.dismiss(squatId)
        assertEquals(listOf(benchId), store.advice())
        advanceUntilIdle()
        assertEquals(listOf(benchId), store.advice())
        assertTrue(calls.any { it.startsWith("PUT ") && it.endsWith("/dismiss") })
    }

    @Test
    fun `a failed write puts the advice back where it was and marked as not saved and retry saves it`() = runTest {
        val store = StrengthStore(this, api())
        store.overview.reload()
        advanceUntilIdle()
        writeStatuses += HttpStatusCode.InternalServerError

        store.done(benchId)
        assertEquals(listOf(squatId), store.advice())
        advanceUntilIdle()
        // Restored in its original place, flagged with the decision to repeat.
        assertEquals(listOf(benchId, squatId), store.advice())
        assertEquals(mapOf(benchId to AdviceDecision.DONE), store.failed.value)
        assertTrue(store.openFlags().getValue("BENCH_PRESS.DUMBBELL_BENCH_PRESS"))
        assertIs<LoadState.Data<StrengthOverview>>(store.overview.state.value)

        store.retry(benchId)
        assertEquals(listOf(squatId), store.advice())
        assertTrue(store.failed.value.isEmpty())
        advanceUntilIdle()
        assertEquals(listOf(squatId), store.advice())
        assertTrue(store.failed.value.isEmpty())
        assertEquals(2, calls.count { it.startsWith("PUT ") && it.endsWith("/done") })
    }

    @Test
    fun `a slow answer to one tap does not bring back another decided advice`() = runTest {
        val store = StrengthStore(this, api())
        store.overview.reload()
        advanceUntilIdle()
        store.done(benchId)
        store.dismiss(squatId)
        assertEquals(emptyList(), store.advice())
        advanceUntilIdle()
        assertEquals(emptyList(), store.advice())
    }

    @Test
    fun `the decided suggestions of the overview decode with their button`() {
        val o = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adrStrengthOverview)
        assertEquals(listOf(AdviceState.DISMISSED), o.decided.map { it.decision })
    }

    @Test
    fun `put back deletes the decision opens the suggestion again and says so once`() = runTest {
        val store = StrengthStore(this, api())
        store.overview.reload()
        advanceUntilIdle()
        store.done(benchId)
        advanceUntilIdle()
        var back = 0
        store.putBack(benchId) { back++ }
        store.putBack(benchId) { back++ }
        advanceUntilIdle()
        assertEquals(1, back)
        assertTrue(benchId in store.advice())
        assertEquals(1, calls.count { it.startsWith("DELETE /api/strength/advice/") })
    }

    @Test
    fun `a failed put back is marked and saves on the next try`() = runTest {
        val store = StrengthStore(this, api())
        store.overview.reload()
        advanceUntilIdle()
        store.done(benchId)
        advanceUntilIdle()
        writeStatuses += HttpStatusCode.InternalServerError
        var back = 0
        store.putBack(benchId) { back++ }
        advanceUntilIdle()
        assertEquals(setOf(benchId), store.putBackFailed.value)
        assertEquals(0, back)
        assertTrue(benchId !in store.advice())
        store.putBack(benchId) { back++ }
        advanceUntilIdle()
        assertTrue(store.putBackFailed.value.isEmpty())
        assertEquals(1, back)
    }

    @Test
    fun `an answer that lands after that of a later tap is read again`() = runTest {
        val store = StrengthStore(this, api())
        store.overview.reload()
        advanceUntilIdle()
        writeDelays += 1_000L
        store.done(benchId)
        store.dismiss(squatId)
        advanceUntilIdle()
        assertEquals(2, calls.count { it == "GET /api/strength" }, "the first answer came last: the server is asked how it stands now")
        assertEquals(emptyList(), store.advice())
    }

    @Test
    fun `an exercise is read per range and saving its settings reads the ranges and the overview again`() = runTest {
        val store = StrengthStore(this, api())
        val key = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"
        val loader = store.exercise(key, StrengthRange.SIX_MONTHS)
        advanceUntilIdle()
        assertIs<LoadState.Data<StrengthExerciseDetail>>(loader.state.value)
        assertEquals(loader, store.exercise(key, StrengthRange.SIX_MONTHS))
        store.exercise(key, StrengthRange.YEAR)
        advanceUntilIdle()
        calls.clear()

        var saved = false
        val job = launchSave(store, key) { saved = it }
        advanceUntilIdle()
        job.join()
        assertTrue(saved)
        assertEquals(2, calls.count { it.startsWith("GET /api/strength/exercises/") })
        assertTrue("GET /api/strength" in calls)
        assertTrue(calls.any { it == "PUT /api/strength/exercises/$key/settings" })
    }

    private fun TestScope.launchSave(store: StrengthStore, key: String, done: (Boolean) -> Unit) =
        launch { done(store.saveSettings(key, StrengthSettingsInput(6, 10, 4, 2.5))) }

    @Test
    fun `an unknown kind of advice still decodes and is listed`() = runTest {
        val o = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adrStrengthOverview.replace("ADD_WEIGHT\",", "SWAP_EXERCISE\","))
        assertEquals(AdviceKind.UNKNOWN, o.advice.last().kind)
        runCurrent()
    }
}
