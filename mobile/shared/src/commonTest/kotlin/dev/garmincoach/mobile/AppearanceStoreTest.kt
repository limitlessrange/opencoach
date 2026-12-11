package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.AccentChoice
import dev.garmincoach.mobile.api.ColourMode
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.settings.ThemeCache
import dev.garmincoach.mobile.state.DisplayStore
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
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0034 section 17 (V5-2): the colour mode and the accent of `GET/PUT /api/display`, their device cache and the store's writes.
 * The answers are the server's full view after the write (an absent key keeps, so a PUT answers every key).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AppearanceStoreTest {
    private class Server(val answers: Map<String, Pair<Int, String>>) {
        val log = ConcurrentLog<String>()
        fun api(scope: TestScope) = GarminCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += "$line ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                    val hit = answers[line] ?: (200 to "{}")
                    respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )
    }

    private fun view(mode: String = "SYSTEM", accent: String = "VOLT") =
        200 to """{"largeText":false,"startScreen":"TODAY","storedStartScreen":"TODAY","colourMode":"$mode","accent":"$accent"}"""

    private fun TestScope.store(server: Server, cache: InMemoryStore = InMemoryStore()) = DisplayStore(this, server.api(this), ThemeCache(cache))

    @Test
    fun `a cold start draws the cached theme before the network answers`() = runTest {
        val s = store(Server(emptyMap()), InMemoryStore(mapOf(ThemeCache.MODE to "DARK", ThemeCache.ACCENT to "FLARE")))
        assertEquals(ColourMode.DARK, s.view.value.effectiveMode)
        assertEquals(AccentChoice.FLARE, s.view.value.effectiveAccent)
    }

    @Test
    fun `the app stores read the cached theme from the devices preferences`() = runTest {
        val stores = dev.garmincoach.mobile.state.AppStores(this, Server(emptyMap()).api(this), prefs = InMemoryStore(mapOf(ThemeCache.MODE to "LIGHT", ThemeCache.ACCENT to "PULSE")))
        assertEquals(ColourMode.LIGHT to AccentChoice.PULSE, stores.display.view.value.let { it.effectiveMode to it.effectiveAccent })
    }

    @Test
    fun `a missing or malformed cache reads as automatic and volt`() = runTest {
        assertEquals(ColourMode.SYSTEM to AccentChoice.VOLT, store(Server(emptyMap())).view.value.let { it.effectiveMode to it.effectiveAccent })
        val bad = store(Server(emptyMap()), InMemoryStore(mapOf(ThemeCache.MODE to "sepia", ThemeCache.ACCENT to "")))
        assertEquals(ColourMode.SYSTEM to AccentChoice.VOLT, bad.view.value.let { it.effectiveMode to it.effectiveAccent })
    }

    @Test
    fun `the servers answer replaces the cached theme and is cached again`() = runTest {
        val cache = InMemoryStore(mapOf(ThemeCache.MODE to "DARK", ThemeCache.ACCENT to "FLARE"))
        val s = store(Server(mapOf("GET /api/display" to view("LIGHT", "PULSE"))), cache)
        s.read()
        advanceUntilIdle()
        assertEquals(ColourMode.LIGHT, s.view.value.colourMode)
        assertEquals(AccentChoice.PULSE, s.view.value.accent)
        assertEquals(ColourMode.LIGHT, ThemeCache(cache).mode())
        assertEquals(AccentChoice.PULSE, ThemeCache(cache).accent())
    }

    @Test
    fun `an older server without the keys reads as automatic and volt`() = runTest {
        val s = store(Server(mapOf("GET /api/display" to (200 to """{"largeText":true,"startScreen":"TODAY","storedStartScreen":"TODAY"}"""))))
        s.read()
        advanceUntilIdle()
        assertTrue(s.view.value.largeText)
        assertEquals(ColourMode.SYSTEM, s.view.value.colourMode)
        assertEquals(AccentChoice.VOLT, s.view.value.accent)
    }

    @Test
    fun `a read that answers 500 or 401 keeps the cached theme and the view`() = runTest {
        for (status in listOf(500, 401)) {
            val cache = InMemoryStore(mapOf(ThemeCache.MODE to "DARK", ThemeCache.ACCENT to "FLARE"))
            val s = store(Server(mapOf("GET /api/display" to (status to "{}"))), cache)
            s.read()
            advanceUntilIdle()
            assertEquals(ColourMode.DARK, s.view.value.effectiveMode, "view after $status")
            assertEquals(AccentChoice.FLARE, s.view.value.effectiveAccent, "view after $status")
            assertEquals(ColourMode.DARK, ThemeCache(cache).mode(), "cache after $status")
            assertEquals(AccentChoice.FLARE, ThemeCache(cache).accent(), "cache after $status")
        }
    }

    @Test
    fun `a read that answers 404 means nothing stored and uses the defaults`() = runTest {
        val cache = InMemoryStore(mapOf(ThemeCache.MODE to "DARK", ThemeCache.ACCENT to "FLARE"))
        val s = store(Server(mapOf("GET /api/display" to (404 to "{}"))), cache)
        s.read()
        advanceUntilIdle()
        assertEquals(ColourMode.SYSTEM, s.view.value.effectiveMode)
        assertEquals(AccentChoice.VOLT, ThemeCache(cache).accent())
    }

    @Test
    fun `a value a newer server sends draws as the default and is cached as it`() = runTest {
        val cache = InMemoryStore()
        val s = store(Server(mapOf("GET /api/display" to view("SEPIA", "AQUA"))), cache)
        s.read()
        advanceUntilIdle()
        assertEquals(ColourMode.UNKNOWN, s.view.value.colourMode)
        assertEquals(ColourMode.SYSTEM, s.view.value.effectiveMode)
        assertEquals(AccentChoice.VOLT, s.view.value.effectiveAccent)
        assertEquals("SYSTEM", cache.get(ThemeCache.MODE))
        assertEquals("VOLT", cache.get(ThemeCache.ACCENT))
    }

    @Test
    fun `choosing a colour mode sends only that key and draws it at once`() = runTest {
        val server = Server(mapOf("PUT /api/display" to view("DARK", "FLARE")))
        val s = store(server, InMemoryStore(mapOf(ThemeCache.ACCENT to "FLARE")))
        s.setColourMode(ColourMode.DARK)
        assertEquals(ColourMode.DARK, s.view.value.colourMode, "the page is its own preview")
        advanceUntilIdle()
        assertEquals(listOf("PUT /api/display {\"colourMode\":\"DARK\"}"), server.log.toList())
        assertFalse(s.failed.value)
    }

    @Test
    fun `choosing an accent sends only that key and caches the confirmed value`() = runTest {
        val cache = InMemoryStore()
        val server = Server(mapOf("PUT /api/display" to view("SYSTEM", "PULSE")))
        val s = store(server, cache)
        s.setAccent(AccentChoice.PULSE)
        advanceUntilIdle()
        assertEquals(listOf("PUT /api/display {\"accent\":\"PULSE\"}"), server.log.toList())
        assertEquals(AccentChoice.PULSE, ThemeCache(cache).accent())
    }

    @Test
    fun `a failed colour mode write gives the previous mode back and says so`() = runTest {
        val cache = InMemoryStore()
        val s = store(Server(mapOf("GET /api/display" to view("LIGHT", "VOLT"), "PUT /api/display" to (500 to "{}"))), cache)
        s.read()
        advanceUntilIdle()
        s.setColourMode(ColourMode.DARK)
        assertEquals(ColourMode.DARK, s.view.value.colourMode)
        advanceUntilIdle()
        assertEquals(ColourMode.LIGHT, s.view.value.colourMode)
        assertTrue(s.failed.value)
        assertEquals(ColourMode.LIGHT, ThemeCache(cache).mode(), "the cache keeps what the server last confirmed")
    }

    @Test
    fun `a failed accent write gives the previous accent back and says so`() = runTest {
        val s = store(Server(mapOf("GET /api/display" to view("SYSTEM", "FLARE"), "PUT /api/display" to (400 to """{"code":"DISPLAY_INVALID"}"""))))
        s.read()
        advanceUntilIdle()
        s.setAccent(AccentChoice.PULSE)
        advanceUntilIdle()
        assertEquals(AccentChoice.FLARE, s.view.value.accent)
        assertTrue(s.failed.value)
    }
}
