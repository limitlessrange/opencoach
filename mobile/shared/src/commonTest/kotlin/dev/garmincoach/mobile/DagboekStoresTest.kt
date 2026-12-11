package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.BodySeverity
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.JournalDayKey
import dev.garmincoach.mobile.api.JournalItem
import dev.garmincoach.mobile.state.BodyStore
import dev.garmincoach.mobile.state.DagboekStore
import dev.garmincoach.mobile.state.JournalStore
import dev.garmincoach.mobile.state.LoadState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DagboekStoresTest {
    private val calls = mutableListOf<String>()

    private fun TestScope.api() = GarminCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
        dispatcher = StandardTestDispatcher(testScheduler)
        addHandler { req ->
            val sent = (req.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            calls += "${req.method.value} ${req.url.encodedPath} $sent".trim()
            val body = when {
                req.url.encodedPath == "/api/home" -> Fixtures.home
                req.url.encodedPath == "/api/insights" -> Fixtures.insights
                req.url.encodedPath.startsWith("/api/body") -> Fixtures.bodyPut
                else -> Fixtures.journal
            }
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
    })))

    @Test
    fun `a rating shows the answered body and re-reads the home for the patterns`() = runTest {
        val store = BodyStore(this, api())
        store.home.reload(); advanceUntilIdle()
        var closed = false
        store.rate("gastrocnemius-right", BodyKind.STIFF, BodySeverity.MODERATE) { closed = true }
        advanceUntilIdle()
        assertTrue(closed)
        assertEquals(listOf("GET /api/home", "PUT /api/body/today/gastrocnemius-right {\"kind\":\"STIFF\",\"severity\":\"MODERATE\",\"tagActivityId\":null}", "GET /api/home"), calls)
        assertIs<LoadState.Data<*>>(store.home.state.value)
    }

    @Test
    fun `saving an item with parts sends them and refreshes how often`() = runTest {
        val api = api()
        val journal = JournalStore(this, api)
        val extras = DagboekStore(this, api, journal)
        extras.saveParts(JournalDayKey.TODAY, JournalItem.FOAM_ROLLING, "07:55", listOf("gastrocnemius-left"))
        advanceUntilIdle()
        assertEquals("PUT /api/journal/today/FOAM_ROLLING {\"time\":\"07:55\",\"parts\":[\"gastrocnemius-left\"]}", calls[0])
        assertEquals("GET /api/insights", calls[1])
        assertIs<LoadState.Data<*>>(journal.journal.state.value)
    }
}
