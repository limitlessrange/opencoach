package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.app.connection.ConnectionState
import dev.garmincoach.app.connection.GarminConnection
import dev.garmincoach.app.connection.GarminConnectionService
import dev.garmincoach.app.scheduling.SyncRequestResult
import dev.garmincoach.app.scheduling.SyncScheduler
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import io.mockk.Called
import io.mockk.clearMocks
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put

/** ADR 0002 section 6: every rule has a request that is rejected and a request that passes. */
@WebMvcTest(controllers = [SyncController::class, GarminConnectionController::class])
@Import(ApiSecurityFilterTest.Mocks::class, WebMvcCurrentUser::class)
class ApiSecurityFilterTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Mocks {
        @Bean fun syncService(): SyncService = mockk()
        @Bean fun syncScheduler(): SyncScheduler = mockk(relaxed = true)
        @Bean fun connectionService(): GarminConnectionService = mockk()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var scheduler: SyncScheduler
    @Autowired lateinit var connections: GarminConnectionService

    private val connected = GarminConnection(ConnectionState.CONNECTED, null, false, null, null, null, null, null)

    @BeforeEach
    fun reset() {
        clearMocks(scheduler, connections)
        every { scheduler.requestRun(TEST_USER, SyncTrigger.MANUAL) } returns SyncRequestResult.Started
        every { connections.connection(TEST_USER) } returns connected
        every { connections.save(TEST_USER, any(), any()) } returns connected
        every { connections.delete(TEST_USER) } returns Unit
    }

    private fun MockMvc.putKey(origin: String? = ALLOWED_ORIGIN, host: String? = null, forwardedHost: String? = null, contentType: String? = "application/json", body: String = """{"apiKey":"TEST-KEY-7f3a91"}""") =
        put("/api/garmin/key") {
            if (contentType != null) this.contentType = MediaType.parseMediaType(contentType)
            content = body
            if (origin != null) header("Origin", origin)
            if (host != null) header("Host", host)
            if (forwardedHost != null) header("X-Forwarded-Host", forwardedHost)
        }

    private fun org.springframework.test.web.servlet.ResultActionsDsl.rejectedWith(httpStatus: Int, code: String, key: String? = "TEST-KEY-7f3a91") = andExpect {
        status { isEqualTo(httpStatus) }
        content { contentTypeCompatibleWith("application/problem+json") }
        jsonPath("$.code") { value(code) }
        if (key != null) content { string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(key))) }
    }

    // --- rule 1: Host and X-Forwarded-Host, all methods ---

    @Test
    fun `a Host outside the allowlist is rejected, also on GET`() {
        mvc.get("/api/garmin/connection") { header("Host", "rebind.evil.example") }.rejectedWith(403, "ORIGIN_NOT_ALLOWED")
        verify { connections wasNot Called }
    }

    @Test
    fun `an allowed Host passes, with and without port and in IPv6 form`() {
        listOf("localhost", "localhost:8080", "LOCALHOST:3000", "127.0.0.1:8080", "[::1]:8080", "[::1]", "backend:8080").forEach { host ->
            mvc.get("/api/garmin/connection") { header("Host", host) }.andExpect { status { isOk() } }
        }
    }

    @Test
    fun `a Host that only starts with an allowed name is rejected`() {
        listOf("localhost.evil.example", "localhost:80@evil.example", "evil.example:localhost", "localhostx").forEach { host ->
            mvc.get("/api/garmin/connection") { header("Host", host) }.rejectedWith(403, "ORIGIN_NOT_ALLOWED")
        }
    }

    @Test
    fun `an X-Forwarded-Host outside the allowlist is rejected even when Host is fine`() {
        mvc.get("/api/garmin/connection") {
            header("Host", "backend:8080")
            header("X-Forwarded-Host", "rebind.evil.example")
        }.rejectedWith(403, "ORIGIN_NOT_ALLOWED")
        mvc.get("/api/garmin/connection") {
            header("Host", "backend:8080")
            header("X-Forwarded-Host", "localhost:3000, rebind.evil.example")
        }.rejectedWith(403, "ORIGIN_NOT_ALLOWED")
        verify { connections wasNot Called }
    }

    @Test
    fun `an allowed X-Forwarded-Host from the Next proxy passes`() {
        mvc.get("/api/garmin/connection") {
            header("Host", "backend:8080")
            header("X-Forwarded-Host", "localhost:3000")
        }.andExpect { status { isOk() } }
    }

    @Test
    fun `paths outside api are not filtered`() {
        mvc.get("/elsewhere") { header("Host", "rebind.evil.example") }.andExpect { status { isNotFound() } }
    }

    // --- rule 2: Origin on state-changing methods ---

    @Test
    fun `a POST without Origin is rejected, and the sync does not start`() {
        mvc.post("/api/sync").rejectedWith(403, "ORIGIN_NOT_ALLOWED", key = null)
        verify { scheduler wasNot Called }
    }

    @Test
    fun `a POST with an Origin outside the allowlist is rejected`() {
        mvc.post("/api/sync") { header("Origin", "https://evil.example") }.rejectedWith(403, "ORIGIN_NOT_ALLOWED", key = null)
        mvc.post("/api/sync") { header("Origin", "null") }.rejectedWith(403, "ORIGIN_NOT_ALLOWED", key = null)
        mvc.post("/api/sync") { header("Origin", "http://localhost:9999") }.rejectedWith(403, "ORIGIN_NOT_ALLOWED", key = null)
        verify { scheduler wasNot Called }
    }

    @Test
    fun `a POST with an allowed Origin passes`() {
        listOf("http://localhost:3000", "http://127.0.0.1:3000", "http://localhost:8080", "http://127.0.0.1:8080").forEach { origin ->
            mvc.post("/api/sync") { header("Origin", origin) }.andExpect { status { isAccepted() } }
        }
    }

    @Test
    fun `a PUT without or with a bad Origin is rejected and the key is not handed to the service`() {
        mvc.putKey(origin = null).rejectedWith(403, "ORIGIN_NOT_ALLOWED")
        mvc.putKey(origin = "https://evil.example").rejectedWith(403, "ORIGIN_NOT_ALLOWED")
        verify { connections wasNot Called }
    }

    @Test
    fun `a PUT from the native app origin passes, a page-like origin with the same name does not`() {
        mvc.putKey(origin = "app://garmincoach").andExpect { status { isOk() } }
        verify(exactly = 1) { connections.save(TEST_USER, "TEST-KEY-7f3a91", null) }
        listOf("http://garmincoach", "https://garmincoach", "app://garmincoach.evil.example", "app://evil.example").forEach { origin ->
            mvc.putKey(origin = origin).rejectedWith(403, "ORIGIN_NOT_ALLOWED")
        }
        verify(exactly = 1) { connections.save(TEST_USER, any(), any()) }
        confirmVerified(connections) // and no save for any other user
    }

    @Test
    fun `a DELETE without or with a bad Origin is rejected`() {
        mvc.delete("/api/garmin/key").rejectedWith(403, "ORIGIN_NOT_ALLOWED")
        mvc.delete("/api/garmin/key") { header("Origin", "https://evil.example") }.rejectedWith(403, "ORIGIN_NOT_ALLOWED")
        verify { connections wasNot Called }
    }

    @Test
    fun `a DELETE with an allowed Origin passes`() {
        mvc.delete("/api/garmin/key") { header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isNoContent() } }
        verify(exactly = 1) { connections.delete(TEST_USER) }
    }

    @Test
    fun `GET needs no Origin`() {
        mvc.get("/api/garmin/connection").andExpect { status { isOk() } }
    }

    // --- rule 3: JSON only ---

    @Test
    fun `a PUT with a non-JSON body is 415`() {
        mvc.putKey(contentType = "text/plain").rejectedWith(415, "UNSUPPORTED_MEDIA_TYPE")
        mvc.putKey(contentType = "application/x-www-form-urlencoded", body = "apiKey=TEST-KEY-7f3a91").rejectedWith(415, "UNSUPPORTED_MEDIA_TYPE")
        mvc.putKey(contentType = null).rejectedWith(415, "UNSUPPORTED_MEDIA_TYPE")
        verify { connections wasNot Called }
    }

    @Test
    fun `a PUT with a JSON body passes, charset parameter included`() {
        mvc.putKey().andExpect { status { isOk() } }
        mvc.putKey(contentType = "application/json;charset=UTF-8").andExpect { status { isOk() } }
        verify(exactly = 2) { connections.save(TEST_USER, "TEST-KEY-7f3a91", null) }
    }

    @Test
    fun `a POST with a text body is 415 but a POST without any body passes`() {
        mvc.post("/api/sync") {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.TEXT_PLAIN
            content = "x"
        }.rejectedWith(415, "UNSUPPORTED_MEDIA_TYPE", key = null)
        mvc.post("/api/sync") { header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isAccepted() } }
    }
}
