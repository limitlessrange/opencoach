package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.APP_ORIGIN
import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.ConnectionState
import dev.garmincoach.mobile.api.GarminCoachApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Instellingen's two calls: POST /api/sync with the app Origin (ADR 0012 §3) and GET /api/garmin/connection. */
class SettingsApiTest {
    private val requests = ConcurrentLog<HttpRequestData>()

    private fun api(status: HttpStatusCode, body: String) = GarminCoachApi("http://localhost:18381", HttpClient(MockEngine { req ->
        requests += req
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }))

    @Test
    fun `sync now posts with the app Origin and no body`() = runTest {
        val result = api(HttpStatusCode.Accepted, """{"result":"STARTED"}""").requestSync()
        assertEquals("STARTED", result.result)
        val req = requests.single()
        assertEquals(HttpMethod.Post, req.method)
        assertEquals("http://localhost:18381/api/sync", req.url.toString())
        assertEquals(APP_ORIGIN, req.headers[HttpHeaders.Origin])
    }

    @Test
    fun `a sync already running arrives as a 409`() = runTest {
        val e = assertFailsWith<ApiException> { api(HttpStatusCode.Conflict, """{"result":"ALREADY_RUNNING"}""").requestSync() }
        assertEquals(409, e.status)
    }

    @Test
    fun `the Garmin connection is a plain GET of the state`() = runTest {
        val c = api(HttpStatusCode.OK, Fixtures.garminConnection).garminConnection()
        assertEquals(ConnectionState.CONNECTED, c.state)
        assertEquals("http://localhost:18381/api/garmin/connection", requests.single().url.toString())
        assertNull(requests.single().headers[HttpHeaders.Origin])
    }
}
