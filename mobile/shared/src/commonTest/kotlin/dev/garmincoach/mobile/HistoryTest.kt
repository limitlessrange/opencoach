package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.DataStatus
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.History
import dev.garmincoach.mobile.api.HistoryRange
import dev.garmincoach.mobile.api.RangeStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** ADR 0013 GET /api/history. The fixture is the ADR's own example (the stub endpoint was not built yet). */
class HistoryTest {

    @Test
    fun `the history series parses with nullable values and today's bands by factor`() {
        val history = ApiJson.decodeFromString<History>(Fixtures.historyAdr)
        assertEquals(2, history.days.size)
        assertNull(history.days[0].readinessScore)
        assertEquals(DataStatus.INSUFFICIENT_DATA, history.days[0].readinessStatus)
        assertEquals(46.0, history.days[1].hrv)
        assertEquals(RangeStatus.BELOW, history.bands.getValue(FactorKey.HRV).status)
        assertEquals(1.3, history.bands.getValue(FactorKey.LOAD).high)
    }

    @Test
    fun `the client asks for one of the fixed ranges`() = runTest {
        val urls = mutableListOf<String>()
        val api = GarminCoachApi("http://stub", HttpClient(MockEngine { req ->
            urls += req.url.encodedPathAndQuery
            respond(Fixtures.historyAdr, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }))
        api.history(HistoryRange.THREE_MONTHS)
        api.history()
        assertEquals(listOf("/api/history?days=90", "/api/history?days=28"), urls)
    }
}
