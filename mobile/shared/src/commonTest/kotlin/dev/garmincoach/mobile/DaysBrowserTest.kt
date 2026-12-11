package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.HistoryRange
import dev.garmincoach.mobile.state.DaysBrowser
import dev.garmincoach.mobile.state.LoadState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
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
class DaysBrowserTest {

    private fun TestScope.api(paths: MutableList<String>) = GarminCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
        dispatcher = StandardTestDispatcher(testScheduler)
        addHandler { req ->
            val path = req.url.encodedPathAndQuery
            paths += path
            val body = when {
                path.startsWith("/api/dashboard?date=") -> Fixtures.dashboardPast
                path.startsWith("/api/dashboard") -> Fixtures.dashboard
                path == "/api/history?days=7" -> Fixtures.history7
                path == "/api/history?days=90" -> Fixtures.history90
                else -> Fixtures.history28
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
    })))

    @Test
    fun `start loads the list today and its series and today has no next day`() = runTest {
        val paths = mutableListOf<String>()
        val b = DaysBrowser(this, api(paths))
        b.start()
        advanceUntilIdle()
        assertEquals(listOf("/api/history?days=28", "/api/dashboard", "/api/history?days=28"), paths)
        assertEquals("2026-11-22", b.selected.value)
        assertEquals("2026-11-22", b.today.value)
        assertFalse(b.canGoNext)
        assertIs<LoadState.Data<*>>(b.list.state.value)
    }

    @Test
    fun `an older day loads its dashboard and a series long enough to end at it`() = runTest {
        val paths = mutableListOf<String>()
        val b = DaysBrowser(this, api(paths))
        b.start()
        advanceUntilIdle()
        paths.clear()
        b.select("2026-11-15")
        advanceUntilIdle()
        assertEquals(listOf("/api/dashboard?date=2026-11-15", "/api/history?days=90"), paths)
        assertTrue(b.canGoNext)
    }

    @Test
    fun `the chart range the chart metric and the longer list change only what they need`() = runTest {
        val paths = mutableListOf<String>()
        val b = DaysBrowser(this, api(paths))
        b.start()
        advanceUntilIdle()
        paths.clear()
        b.setChartRange(HistoryRange.THREE_MONTHS)
        b.setChartMetric(FactorKey.RESTING_HR)
        b.setChartMetric(FactorKey.LOAD) // not a chart metric: ignored
        b.showMore()
        advanceUntilIdle()
        assertEquals(listOf("/api/history?days=90", "/api/history?days=90"), paths)
        assertEquals(FactorKey.RESTING_HR, b.chartMetric.value)
        assertEquals(HistoryRange.THREE_MONTHS, b.listRange.value)
    }

    @Test
    fun `previous and next step one calendar day`() = runTest {
        val paths = mutableListOf<String>()
        val b = DaysBrowser(this, api(paths))
        b.start()
        advanceUntilIdle()
        paths.clear()
        b.previous()
        advanceUntilIdle()
        assertEquals("/api/dashboard?date=2026-11-21", paths.first())
    }
}
