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
import kotlin.test.assertTrue

/**
 * Brief 339-E point 7 (ADR 0034 section 20.14 "The switch"): "Vragen bij opvallende momenten" in Instellingen › Energie saves by itself, one write after
 * another, the last tap wins, a failure goes back to what is stored, and a settings answer without `questions` (an older server) has no switch to tap.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EnergyQuestionsSwitchTest {
    private class Server(val scope: TestScope) {
        /** The answers of PUT /api/energy/settings in the order the writes arrive; the last one repeats. */
        val puts = mutableListOf<Pair<Int, String>>()
        val log = mutableListOf<String>()
        /** Milliseconds a PUT is held back, by the order it arrives (0-based). */
        val hold = mutableMapOf<Int, Long>()
        var getBody = settings(true)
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
        fun settings(questions: Boolean?, threshold: Int = 25, med: Boolean = false) = """{"heartRateMedication":$med,"threshold":$threshold${if (questions == null) "" else ",\"questions\":$questions"}}"""
    }

    private fun TestScope.energy(server: Server): EnergyStore {
        val api = server.api
        lateinit var e: EnergyStore
        val functions = FunctionsStore(this, api, onConsentRequired = { e.openConsent() })
        e = EnergyStore(this, api, functions, DisplayStore(this, api))
        e.settings.reload()
        return e
    }

    private fun EnergyStore.shown() = (settings.state.value as LoadState.Data).value.questions

    @Test
    fun `a tap shows at once and saves by itself`() = runTest {
        val s = Server(this).apply { puts += 200 to settings(false) }
        val e = energy(s); advanceUntilIdle()
        assertEquals(true, e.shown())
        s.hold[0] = 500
        e.setQuestions(false)
        assertEquals(false, e.shown(), "shown before the answer")
        advanceTimeBy(100)
        assertEquals(listOf("PUT /api/energy/settings {\"questions\":false}"), s.writes())
        advanceUntilIdle()
        assertEquals(false, e.shown())
        assertNull(e.failed.value)
    }

    @Test
    fun `taps while one is on its way go after it one at a time and the last tap wins`() = runTest {
        val s = Server(this).apply { puts += listOf(200 to settings(false), 200 to settings(true)); hold[0] = 1000; hold[1] = 1000 }
        val e = energy(s); advanceUntilIdle()
        e.setQuestions(false)
        advanceTimeBy(200)
        e.setQuestions(true)
        e.setQuestions(false)
        e.setQuestions(true)
        assertEquals(1, s.writes().size, "the second write waits for the first")
        advanceTimeBy(900)
        assertEquals(true, e.shown(), "the answer of the first (off) does not undo a newer tap")
        assertEquals(2, s.writes().size, "the first answered: the newest tap goes now, once")
        assertEquals("PUT /api/energy/settings {\"questions\":true}", s.writes()[1])
        advanceUntilIdle()
        assertEquals(true, e.shown())
        assertEquals(2, s.writes().size, "three taps that waited are one write")
        assertNull(e.failed.value)
    }

    @Test
    fun `a failed save puts the switch back to what is stored and says so and a new tap clears the line`() = runTest {
        val s = Server(this).apply { puts += listOf(500 to "{}", 200 to settings(false)) }
        val e = energy(s); advanceUntilIdle()
        e.setQuestions(false)
        advanceUntilIdle()
        assertEquals(true, e.shown(), "back to what is stored")
        assertEquals(EnergySection.QUESTIONS, e.failed.value)
        e.setQuestions(false)
        assertNull(e.failed.value, "a new tap clears the failure")
        advanceUntilIdle()
        assertEquals(false, e.shown())
    }

    @Test
    fun `a failure while a newer tap waits shows the newer tap and no failure and the newer tap is saved`() = runTest {
        val s = Server(this).apply { puts += listOf(500 to "{}", 200 to settings(true)); hold[0] = 500 }
        val e = energy(s); advanceUntilIdle()
        e.setQuestions(false)
        advanceTimeBy(100)
        e.setQuestions(true)
        advanceUntilIdle()
        assertEquals(true, e.shown())
        assertNull(e.failed.value, "only the last tap decides what is shown when it ends")
        assertEquals(2, s.writes().size)
        assertTrue(s.writes()[1].endsWith("{\"questions\":true}"))
    }

    @Test
    fun `a limit tap that waits for its save stays when the switch's answer comes`() = runTest {
        val s = Server(this).apply { puts += 200 to settings(false, threshold = 25); hold[0] = 500 }
        val e = energy(s); advanceUntilIdle()
        e.setQuestions(false)
        advanceTimeBy(100)
        e.stepLimit(5)
        advanceTimeBy(500)
        assertEquals(30, (e.settings.state.value as LoadState.Data).value.threshold, "the limit on screen is the newer one")
        assertEquals(false, e.shown())
    }

    private fun EnergyStore.view() = (settings.state.value as LoadState.Data).value

    @Test
    fun `an older answer to a medication save never flips the switch in either order 339H S1`() = runTest {
        for ((medHold, switchHold) in listOf(1000L to 100L, 100L to 1000L)) {
            val s = Server(this).apply {
                puts += listOf(200 to settings(true, med = true), 200 to settings(false))
                hold[0] = medHold; hold[1] = switchHold
            }
            val e = energy(s); advanceUntilIdle()
            e.setMedication(true)
            advanceTimeBy(10)
            e.setQuestions(false)
            advanceUntilIdle()
            assertEquals(false, e.shown(), "the switch stays off ($medHold, $switchHold)")
            assertEquals(true, e.view().heartRateMedication, "and the medication answer is taken over ($medHold, $switchHold)")
        }
    }

    @Test
    fun `an older answer to a limit save never flips the switch in either order 339H S1`() = runTest {
        for ((limitHold, switchHold) in listOf(2000L to 100L, 100L to 2000L)) {
            val s = Server(this).apply {
                puts += listOf(200 to settings(true, threshold = 30), 200 to settings(false))
                hold[0] = limitHold; hold[1] = switchHold
            }
            val e = energy(s); advanceUntilIdle()
            e.stepLimit(5)
            advanceTimeBy(700) // the limit's save is on its way (held)
            e.setQuestions(false)
            advanceUntilIdle()
            assertEquals(false, e.shown(), "the switch stays off ($limitHold, $switchHold)")
            assertEquals(30, e.view().threshold, "and the limit is the one saved ($limitHold, $switchHold)")
        }
    }

    @Test
    fun `settings without questions have no switch and a tap sends nothing`() = runTest {
        val s = Server(this).apply { getBody = settings(null) }
        val e = energy(s); advanceUntilIdle()
        assertNull(e.shown())
        e.setQuestions(false)
        advanceUntilIdle()
        assertEquals(0, s.writes().size)
        assertNull(e.shown())
    }
}
