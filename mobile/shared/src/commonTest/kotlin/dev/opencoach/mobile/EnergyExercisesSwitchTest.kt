package dev.opencoach.mobile

import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.state.DisplayStore
import dev.opencoach.mobile.state.EnergySection
import dev.opencoach.mobile.state.EnergyStore
import dev.opencoach.mobile.state.FunctionsStore
import dev.opencoach.mobile.state.LoadState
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
import kotlin.test.assertNull

/**
 * ADR 0035 section 12.7 and 12.12 "Settings": "Iets kleins bij een laag cijfer" in Instellingen › Energie saves as the questions switch does (one implementation for both),
 * sends only its own field, never goes along with another save, and takes over the 200 of "Nooit meer tonen" and its undo unless a tap of the person's own is not stored yet.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EnergyExercisesSwitchTest {
    private class Server(val scope: TestScope) {
        val puts = mutableListOf<Pair<Int, String>>()
        val log = mutableListOf<String>()
        val hold = mutableMapOf<Int, Long>()
        var getBody = settings(questions = true, exercises = true)
        private var arrived = 0
        val api = OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += "$line ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                    if (line == "PUT /api/energy/settings") {
                        val n = arrived++
                        hold[n]?.let { delay(it) }
                        val (code, body) = puts.getOrElse(n) { puts.last() }
                        respond(body, HttpStatusCode.fromValue(code), headersOf(HttpHeaders.ContentType, "application/json"))
                    } else respond(if (line == "GET /api/energy/settings") getBody else "{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )
        fun writes() = log.filter { it.startsWith("PUT /api/energy/settings") }
    }

    private companion object {
        fun settings(questions: Boolean?, exercises: Boolean?, threshold: Int = 25) =
            """{"heartRateMedication":false,"threshold":$threshold${if (questions == null) "" else ",\"questions\":$questions"}${if (exercises == null) "" else ",\"exercises\":$exercises"}}"""
    }

    private fun TestScope.energy(server: Server): EnergyStore {
        val api = server.api
        lateinit var e: EnergyStore
        val functions = FunctionsStore(this, api, onConsentRequired = { e.openConsent() })
        e = EnergyStore(this, api, functions, DisplayStore(this, api))
        e.settings.reload()
        return e
    }

    private fun EnergyStore.view() = (settings.state.value as LoadState.Data).value
    private fun EnergyStore.exercises() = view().exercises
    private fun EnergyStore.questions() = view().questions

    @Test
    fun `a tap shows at once and saves by itself with its own field and nothing else`() = runTest {
        val s = Server(this).apply { puts += 200 to settings(true, false); hold[0] = 500 }
        val e = energy(s); advanceUntilIdle()
        assertEquals(true, e.exercises())
        e.setExercises(false)
        assertEquals(false, e.exercises(), "shown before the answer")
        advanceTimeBy(100)
        assertEquals(listOf("PUT /api/energy/settings {\"exercises\":false}"), s.writes())
        advanceUntilIdle()
        assertEquals(false, e.exercises())
        assertEquals(true, e.questions(), "the other switch is as it was")
        assertNull(e.failed.value)
    }

    @Test
    fun `the two switches are two writes that never carry each other's field`() = runTest {
        val s = Server(this).apply { puts += listOf(200 to settings(true, false), 200 to settings(false, false)); hold[0] = 500 }
        val e = energy(s); advanceUntilIdle()
        e.setExercises(false)
        advanceTimeBy(100)
        e.setQuestions(false)
        advanceUntilIdle()
        assertEquals(listOf("PUT /api/energy/settings {\"exercises\":false}", "PUT /api/energy/settings {\"questions\":false}"), s.writes())
    }

    @Test
    fun `a limit save and a medication save never send the exercise switch`() = runTest {
        val s = Server(this).apply { puts += 200 to settings(true, true, threshold = 30) }
        val e = energy(s); advanceUntilIdle()
        e.stepLimit(5)
        advanceTimeBy(2_000)
        e.setMedication(true)
        advanceUntilIdle()
        assertEquals(2, s.writes().size)
        for (w in s.writes()) assertEquals(false, w.contains("exercises"), w)
        assertEquals(true, e.exercises())
    }

    @Test
    fun `a failed save puts the switch back and says so at its own section and not at the questions`() = runTest {
        val s = Server(this).apply { puts += 500 to "{}" }
        val e = energy(s); advanceUntilIdle()
        e.setExercises(false)
        advanceUntilIdle()
        assertEquals(true, e.exercises(), "back to what is stored")
        assertEquals(EnergySection.EXERCISES, e.failed.value)
        e.setExercises(false)
        assertNull(e.failed.value, "a new tap clears the failure")
    }

    @Test
    fun `settings without exercises have no switch and a tap sends nothing`() = runTest {
        val s = Server(this).apply { getBody = settings(true, null) }
        val e = energy(s); advanceUntilIdle()
        assertNull(e.exercises())
        e.setExercises(false)
        e.exercisesSaid(false)
        advanceUntilIdle()
        assertEquals(0, s.writes().size)
        assertNull(e.exercises(), "the day's answer does not invent a switch the server never had")
    }

    // ---- what the day says ----

    @Test
    fun `the 200 of never and of its undo is taken over as that one field`() = runTest {
        val s = Server(this)
        val e = energy(s); advanceUntilIdle()
        e.exercisesSaid(false)
        assertEquals(false, e.exercises())
        assertEquals(true, e.questions(), "only that one field")
        e.exercisesSaid(true)
        assertEquals(true, e.exercises())
        assertEquals(0, s.writes().size, "taking it over saves nothing")
    }

    @Test
    fun `a tap that is still unsaved is never taken over by the answer of the day`() = runTest {
        val s = Server(this).apply { puts += 200 to settings(true, false); hold[0] = 1_000 }
        val e = energy(s); advanceUntilIdle()
        e.setExercises(false)
        advanceTimeBy(100)
        e.exercisesSaid(true)
        assertEquals(false, e.exercises(), "on its way: the person's own tap stays")
        advanceUntilIdle()
        assertEquals(false, e.exercises())
        // a tap that waits behind the one on its way is unsaved too
        val s2 = Server(this).apply { puts += listOf(200 to settings(true, false), 200 to settings(true, true)); hold[0] = 1_000 }
        val e2 = energy(s2); advanceUntilIdle()
        e2.setExercises(false)
        advanceTimeBy(100)
        e2.setExercises(true)
        e2.exercisesSaid(false)
        assertEquals(true, e2.exercises(), "the waiting tap stays")
        advanceUntilIdle()
        assertEquals(true, e2.exercises())
    }

    @Test
    fun `an answer that lands while a tap is unsaved becomes what is stored and a failed save falls back to it`() = runTest {
        // "Nooit meer tonen" is slow; the person switches it off in the settings, that save runs; the 200 of never lands; the save then fails
        val s = Server(this).apply { puts += 500 to "{}"; hold[0] = 1_000 }
        val e = energy(s); advanceUntilIdle()
        e.setExercises(false)
        advanceTimeBy(100)
        e.exercisesSaid(false)
        assertEquals(false, e.exercises(), "the tap stays shown")
        advanceUntilIdle()
        assertEquals(EnergySection.EXERCISES, e.failed.value, "the save failed")
        assertEquals(false, e.exercises(), "back to what the server said last: off, not the old on")
    }

    @Test
    fun `a day that says it before the settings were read changes nothing`() = runTest {
        val s = Server(this)
        val e = energy(s)
        e.exercisesSaid(false)
        advanceUntilIdle()
        assertEquals(true, e.exercises(), "the read that follows is the truth")
    }
}
