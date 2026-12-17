package dev.opencoach.mobile

import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.SAVE_TIMEOUT_MS
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The check-in's two PUTs carry the 10 s limit, so a request that never answers ends (and the card shows a failed save). */
class SaveTimeoutTest {
    @Test
    fun `energy and a spot answer give up after ten seconds and the engine is told both timeouts`() = runTest {
        val seen = mutableMapOf<String, Pair<Long?, Long?>>()
        val http = HttpClient(MockEngine { req ->
            val cap = req.getCapabilityOrNull(HttpTimeoutCapability)
            seen[req.url.encodedPath] = cap?.requestTimeoutMillis to cap?.socketTimeoutMillis
            val body = if (req.url.encodedPath.startsWith("/api/checkin")) """{"date":"2026-11-22","energy":4,"updatedAt":"2026-11-22T06:00:00Z"}""" else Fixtures.bodyPut
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val api = OpenCoachApi("http://stub", http)
        api.putCheckin(4)
        api.putFollowUp("knee", BodyAnswer.SAME)
        assertEquals(10_000L, SAVE_TIMEOUT_MS)
        assertEquals(SAVE_TIMEOUT_MS to SAVE_TIMEOUT_MS, seen["/api/checkin/today"])
        assertEquals(SAVE_TIMEOUT_MS to SAVE_TIMEOUT_MS, seen["/api/body/today/knee/follow-up"])
    }
}
