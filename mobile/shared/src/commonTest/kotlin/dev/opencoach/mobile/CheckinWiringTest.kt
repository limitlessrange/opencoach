package dev.opencoach.mobile

import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.state.AppStores
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** #164: [AppStores] gives Vandaag's queue its way to the other pages that show a sore spot. */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckinWiringTest {
    private val stored = """{"date":"2026-12-01","partId":"knee-left","answer":"WORSE","updatedAt":"2026-12-01T07:00:00Z"}"""

    private fun TestScope.stores(log: ConcurrentLog<String>) = AppStores(
        this,
        OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { req ->
                    log += "${req.method.value} ${req.url.encodedPath}"
                    val body = if (req.url.encodedPath == "/api/body/today/knee-left/follow-up") stored else "{}"
                    respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        ),
        { "2026-12-01" },
    )

    @Test
    fun `a stored sore spot answer reads the body page's home and Kracht's advice again`() = runTest {
        val log = ConcurrentLog<String>()
        val stores = stores(log)
        advanceUntilIdle()
        val start = log.size
        stores.today.answerSpot("knee-left", BodyAnswer.WORSE)
        advanceUntilIdle()
        // Between the save and the queue's own re-read of the status (which reads more, a second later): the two reads of the wiring.
        val after = log.toList().drop(start)
        val atOnce = after.takeWhile { it != "GET /api/status" }
        assertEquals(listOf("PUT /api/body/today/knee-left/follow-up", "GET /api/home", "GET /api/strength"), atOnce, after.toString())
    }
}
