package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.app.connection.ConnectionErrorCode
import dev.garmincoach.app.connection.ConnectionException
import dev.garmincoach.app.connection.ConnectionState
import dev.garmincoach.app.connection.GarminConnection
import dev.garmincoach.app.connection.GarminConnectionService
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.garmin.KeySource
import io.mockk.Called
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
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
import org.springframework.test.web.servlet.put
import java.time.Instant
import java.time.LocalDate

/** The REST contract of ADR 0002 section 5: status codes, `code` values and field names. */
@WebMvcTest(GarminConnectionController::class)
@Import(GarminConnectionControllerTest.Mocks::class, WebMvcCurrentUser::class)
class GarminConnectionControllerTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Mocks {
        @Bean fun connectionService(): GarminConnectionService = mockk()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var service: GarminConnectionService

    @BeforeEach
    fun reset() = clearMocks(service)

    private fun putJson(body: String) = mvc.put("/api/garmin/key") {
        contentType = MediaType.APPLICATION_JSON
        content = body
        header("Origin", ALLOWED_ORIGIN)
    }

    @Test
    fun `GET returns every field of the connection`() {
        every { service.connection(TEST_USER) } returns GarminConnection(
            state = ConnectionState.EXPIRED,
            source = KeySource.KEY_FILE,
            managedByEnvironment = false,
            keySetAt = Instant.parse("2026-11-01T08:00:00Z"),
            expiresOn = LocalDate.parse("2026-11-10"),
            daysUntilExpiry = -8,
            rejectedAt = Instant.parse("2026-11-12T08:00:00Z"),
            rejectedReason = "Token endpoint was rejected with HTTP 401",
        )

        mvc.get("/api/garmin/connection").andExpect {
            status { isOk() }
            jsonPath("$.state") { value("EXPIRED") }
            jsonPath("$.source") { value("KEY_FILE") }
            jsonPath("$.managedByEnvironment") { value(false) }
            jsonPath("$.keySetAt") { value("2026-11-01T08:00:00Z") }
            jsonPath("$.expiresOn") { value("2026-11-10") }
            jsonPath("$.daysUntilExpiry") { value(-8) }
            jsonPath("$.rejectedAt") { value("2026-11-12T08:00:00Z") }
            jsonPath("$.rejectedReason") { value("Token endpoint was rejected with HTTP 401") }
            jsonPath("$.apiKey") { doesNotExist() }
        }
    }

    @Test
    fun `GET of no connection has null source and dates`() {
        every { service.connection(TEST_USER) } returns GarminConnection(ConnectionState.NOT_CONNECTED, null, false, null, null, null, null, null)

        mvc.get("/api/garmin/connection").andExpect {
            jsonPath("$.state") { value("NOT_CONNECTED") }
            jsonPath("$.source") { value(null) }
            jsonPath("$.daysUntilExpiry") { value(null) }
        }
    }

    @Test
    fun `PUT passes key and expiry to the service and returns the connection`() {
        every { service.save(TEST_USER, "TEST-KEY-7f3a91", "2027-01-31") } returns
            GarminConnection(ConnectionState.CONNECTED, KeySource.KEY_FILE, false, Instant.parse("2026-11-18T10:00:00Z"), LocalDate.parse("2027-01-31"), 74, null, null)

        putJson("""{"apiKey":"TEST-KEY-7f3a91","expiresOn":"2027-01-31"}""").andExpect {
            status { isOk() }
            jsonPath("$.state") { value("CONNECTED") }
            jsonPath("$.expiresOn") { value("2027-01-31") }
            content { string(not(containsString("TEST-KEY-7f3a91"))) }
        }
    }

    @Test
    fun `each service error becomes its status and stable code`() {
        mapOf(
            ConnectionErrorCode.INVALID_FORMAT to 400,
            ConnectionErrorCode.MANAGED_BY_ENVIRONMENT to 409,
            ConnectionErrorCode.KEY_REJECTED to 422,
            ConnectionErrorCode.GARMIN_UNREACHABLE to 502,
        ).forEach { (code, status) ->
            every { service.save(TEST_USER, any(), any()) } throws ConnectionException(code, "fixed text")

            putJson("""{"apiKey":"TEST-KEY-7f3a91"}""").andExpect {
                status { isEqualTo(status) }
                content { contentTypeCompatibleWith("application/problem+json") }
                jsonPath("$.code") { value(code.name) }
                jsonPath("$.detail") { value("fixed text") }
                content { string(not(containsString("TEST-KEY-7f3a91"))) }
            }
        }
    }

    @Test
    fun `malformed JSON is 400 INVALID_FORMAT and does not echo the body`() {
        putJson("""{"apiKey":"TEST-KEY-7f3a91" oops""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_FORMAT") }
            content { string(not(containsString("TEST-KEY-7f3a91"))) }
        }
        verify { service wasNot Called }
    }

    @Test
    fun `a PUT without a body is 400 INVALID_FORMAT`() {
        mvc.put("/api/garmin/key") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_FORMAT") }
        }
    }

    @Test
    fun `DELETE is 204, or 409 when the environment manages the key`() {
        every { service.delete(TEST_USER) } returns Unit
        mvc.delete("/api/garmin/key") { header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isNoContent() } }

        every { service.delete(TEST_USER) } throws ConnectionException(ConnectionErrorCode.MANAGED_BY_ENVIRONMENT, "managed")
        mvc.delete("/api/garmin/key") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("MANAGED_BY_ENVIRONMENT") }
        }
    }
}
