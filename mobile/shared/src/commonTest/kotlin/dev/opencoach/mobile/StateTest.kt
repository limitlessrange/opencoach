package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.JournalDayKey
import dev.opencoach.mobile.api.JournalItem
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.DaysStore
import dev.opencoach.mobile.state.JournalStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.Loader
import dev.opencoach.mobile.state.message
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StateTest {

    private fun TestScope.stubApi(paths: MutableList<String> = mutableListOf(), answer: (HttpMethod, String) -> Pair<HttpStatusCode, String>) =
        OpenCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
            // The engine runs on the test scheduler, so advanceUntilIdle() also waits for the answers.
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { req ->
                paths += "${req.method.value} ${req.url.encodedPathAndQuery}"
                val (status, body) = answer(req.method, req.url.encodedPathAndQuery)
                respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        })))

    @Test
    fun `a loader goes from loading to data and keeps the data while it refreshes`() = runTest {
        var n = 0
        val loader = Loader(this) { ++n }
        assertIs<LoadState.Loading>(loader.state.value)
        loader.reload()
        advanceUntilIdle()
        assertEquals(LoadState.Data(1), loader.state.value)
        loader.reload()
        assertEquals(LoadState.Data(1, refreshing = true), loader.state.value)
        advanceUntilIdle()
        assertEquals(LoadState.Data(2), loader.state.value)
    }

    @Test
    fun `a failed load is an error with a sentence in the active language`() = runTest {
        val loader = Loader<Int>(this) { throw ApiException(ApiException.Kind.NETWORK) }
        loader.reload()
        advanceUntilIdle()
        val error = assertIs<LoadState.Error>(loader.state.value).error
        assertEquals("Kan de server niet bereiken.", error.message(Lang.NL))
        assertEquals("The request was blocked. Reload the page and try again.", ApiException(ApiException.Kind.HTTP, 403, "ORIGIN_NOT_ALLOWED").message(Lang.EN))
    }

    /** ADR 0048 R31 (#97): a server that does not answer is told in words for anyone, whichever surface says it. */
    @Test
    fun `a server that does not answer is told in the same two sentences everywhere`() {
        val nl = "Kan de server niet bereiken. Probeer het zo nog eens."
        val en = "Can't reach the server. Try again in a moment."
        assertEquals(nl, "${Lang.NL.dict.day.unreachable} ${Lang.NL.dict.day.unreachableHint}")
        assertEquals(en, "${Lang.EN.dict.day.unreachable} ${Lang.EN.dict.day.unreachableHint}")
        // The settings forms say it too, as one sentence pair.
        val form = dev.opencoach.mobile.state.FormError(dev.opencoach.mobile.state.Slot.TOP, dev.opencoach.mobile.state.Msg.BACKEND_UNREACHABLE)
        assertEquals(nl, dev.opencoach.mobile.text.FormText.message(form, Lang.NL))
        assertEquals("Cannot reach the server. Try again in a moment.", dev.opencoach.mobile.text.FormText.message(form, Lang.EN))
        // The error page of the component gallery: its title and cause read as the same two sentences.
        assertEquals("Probeer het zo nog eens.", Lang.NL.dict.v2.errorCause)
        assertEquals("Try again in a moment.", Lang.EN.dict.v2.errorCause)
    }

    @Test
    fun `no word of the day and form dictionaries says backend or asks whether it runs`() {
        val words = listOf(Lang.NL, Lang.EN).flatMap { l ->
            val d = l.dict.day
            listOf(d.unreachable, d.unreachableHint, l.dict.v2.errorTitle, l.dict.v2.errorCause) + l.forms.keys.map { k -> l.forms[k] }
        }
        words.forEach { w ->
            assertEquals(false, w.contains("backend", ignoreCase = true), w)
            assertEquals(false, w.contains("Draait die", ignoreCase = true) || w.contains("Is it running", ignoreCase = true), w)
            assertEquals(false, w.contains("Controleer of", ignoreCase = true) && w.contains("draait", ignoreCase = true), w)
            assertEquals(false, w.contains("Check that", ignoreCase = true) && w.contains("running", ignoreCase = true), w)
        }
    }

    @Test
    fun `a read that another read replaced counts as landed and an error does not`() = runTest {
        var n = 0
        val loader = Loader(this) { kotlinx.coroutines.delay(100); ++n }
        var landed: Boolean? = null
        val waiter = launch { landed = loader.reloadAndAwait() }
        runCurrent()
        loader.reload() // the end of "Nu ophalen", say: it replaces the read the check-in waits for
        advanceUntilIdle()
        waiter.join()
        assertEquals(true, landed)
        assertEquals(LoadState.Data(1), loader.state.value)
        val failing = Loader<Int>(this) { throw ApiException(ApiException.Kind.NETWORK) }
        var failedLanded: Boolean? = null
        launch { failedLanded = failing.reloadAndAwait() }
        advanceUntilIdle()
        assertEquals(false, failedLanded)
    }

    @Test
    fun `days start at today and step back and forth never past today`() = runTest {
        val paths = mutableListOf<String>()
        val api = stubApi(paths) { _, path ->
            HttpStatusCode.OK to if (path == "/api/dashboard") Fixtures.dashboard
            else Fixtures.dashboard.replace("\"date\":\"2026-11-22\"", "\"date\":\"${path.substringAfter("date=")}\"")
        }
        val days = DaysStore(this, api)
        days.day.reload(); advanceUntilIdle()
        assertEquals("2026-11-22", days.date.value)
        assertFalse(days.canGoNext)
        days.next(); advanceUntilIdle()
        days.previous(); advanceUntilIdle()
        assertEquals("2026-11-21", days.date.value)
        assertTrue(days.canGoNext)
        days.next(); advanceUntilIdle()
        assertEquals(listOf("GET /api/dashboard", "GET /api/dashboard?date=2026-11-21", "GET /api/dashboard?date=2026-11-22"), paths)
    }

    @Test
    fun `a journal tap puts an item that is not logged and deletes one that is showing the answer`() = runTest {
        val paths = mutableListOf<String>()
        val journal = JournalStore(this, stubApi(paths) { _, _ -> HttpStatusCode.OK to Fixtures.journal })
        journal.toggle(JournalDayKey.TODAY, JournalItem.ALCOHOL, logged = false); advanceUntilIdle()
        journal.toggle(JournalDayKey.YESTERDAY, JournalItem.SPORTS_MASSAGE, logged = true); advanceUntilIdle()
        assertEquals(listOf("PUT /api/journal/today/ALCOHOL", "DELETE /api/journal/yesterday/SPORTS_MASSAGE"), paths)
        assertIs<LoadState.Data<*>>(journal.journal.state.value)
        assertEquals(null, journal.action.error.value)
    }

    @Test
    fun `a rejected journal write is kept as the action error and the journal is re-read`() = runTest {
        val paths = mutableListOf<String>()
        val journal = JournalStore(this, stubApi(paths) { method, _ ->
            if (method == HttpMethod.Put) HttpStatusCode.Forbidden to """{"code":"ORIGIN_NOT_ALLOWED"}""" else HttpStatusCode.OK to Fixtures.journal
        })
        journal.toggle(JournalDayKey.TODAY, JournalItem.SAUNA, logged = false); advanceUntilIdle()
        assertEquals("ORIGIN_NOT_ALLOWED", journal.action.error.value?.code)
        assertEquals(listOf("PUT /api/journal/today/SAUNA", "GET /api/journal"), paths)
    }

    @Test
    fun `a read takes its start number before its request leaves and the data on show carries that one`() = runTest {
        var clock = 0L
        val gate = kotlinx.coroutines.CompletableDeferred<Int>()
        var sawAtFetch = -1L
        lateinit var loader: Loader<Int>
        loader = Loader(this, stamp = { ++clock }) { sawAtFetch = loader.startedAt; gate.await() }
        assertEquals(0L, loader.startedAt, "nothing answered yet")
        loader.reload() // starts at 1
        clock += 10 // time passes while the request is out (a store lands, other reads start)
        runCurrent()
        gate.complete(5)
        advanceUntilIdle()
        assertEquals(LoadState.Data(5), loader.state.value)
        assertEquals(1L, loader.startedAt, "the number is the start of the read, not the moment its answer arrived")
        assertEquals(0L, sawAtFetch, "and it is taken before the fetch runs")
    }

    @Test
    fun `a release build reads none of the debug launch arguments and a debug build reads all five`() {
        val args = mapOf("initialTab" to "days", "initialDetail" to "cijfers", "initialScroll" to "2400", "uiTestToday" to "2026-12-01", "uiTestMinute" to "720")
        fun read(s: AppSettings) = listOf(s.initialTab, s.initialDetail, s.initialScroll, s.pinnedToday, s.pinnedMinute)
        assertEquals(listOf(null, null, 0, null, null), read(AppSettings(InMemoryStore(args), debugArguments = false)))
        assertEquals(listOf("days", "cijfers", 2400, "2026-12-01", 720), read(AppSettings(InMemoryStore(args), debugArguments = true)))
    }

    @Test
    fun `a pinned date and minute are read only when well formed`() {
        assertEquals(null, AppSettings(InMemoryStore()).pinnedToday)
        assertEquals(null, AppSettings(InMemoryStore()).pinnedMinute)
        val pinned = AppSettings(InMemoryStore(mapOf("uiTestToday" to "2026-12-01", "uiTestMinute" to "720")))
        assertEquals("2026-12-01", pinned.pinnedToday)
        assertEquals(720, pinned.pinnedMinute)
        val bad = AppSettings(InMemoryStore(mapOf("uiTestToday" to "tomorrow", "uiTestMinute" to "2000")))
        assertEquals(null, bad.pinnedToday)
        assertEquals(null, bad.pinnedMinute)
    }

    @Test
    fun `settings keep a valid server address and the language`() {
        val settings = AppSettings(InMemoryStore())
        // ADR 0044 D10: nothing is configured until the person types a server or taps "Probeer de demo".
        assertEquals("", settings.serverUrl.value)
        assertEquals(Lang.NL, settings.lang.value)
        assertTrue(settings.setServerUrl(" 192.168.1.20:8080/ "))
        assertEquals("http://192.168.1.20:8080", settings.serverUrl.value)
        assertFalse(settings.setServerUrl("not a url"))
        assertFalse(settings.setServerUrl(":8080"))
        assertEquals("http://192.168.1.20:8080", settings.serverUrl.value)
        settings.setLang(Lang.EN)
        assertEquals(Lang.EN, AppSettings(InMemoryStore(mapOf("lang" to "en"))).lang.value)
    }

    @Test
    fun `a read that fails keeps the data and with sameDay only when it was answered on the same local day`() = runTest {
        val day = 86_400_000L
        for (sameDay in listOf(true, false)) for (soft in listOf(true, false)) for (gap in listOf(60_000L, day)) {
            var now = 5 * day + 1_000L
            var fail = false
            val loader = Loader(this, { now }, { it.floorDiv(day) }) { if (fail) throw ApiException(ApiException.Kind.NETWORK) else "answer" }
            val read = { if (soft) loader.reloadIfStale(keepOnError = true, sameDay = sameDay) else loader.reload(keepOnError = true, sameDay = sameDay) }
            read()
            advanceUntilIdle()
            assertIs<LoadState.Data<String>>(loader.state.value)
            fail = true
            now += gap
            read()
            advanceUntilIdle()
            val case = "sameDay=$sameDay soft=$soft gap=$gap"
            if (gap < day || !sameDay) assertIs<LoadState.Data<String>>(loader.state.value, "$case: kept") else assertIs<LoadState.Error>(loader.state.value, "$case: the error shows")
        }
    }
}
