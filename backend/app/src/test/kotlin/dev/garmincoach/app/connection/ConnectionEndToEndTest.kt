package dev.garmincoach.app.connection

import dev.garmincoach.app.support.testUser
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.TOKEN_PATH
import dev.garmincoach.app.support.stubActivityFile
import dev.garmincoach.app.support.stubFixtures
import dev.garmincoach.app.support.stubToken
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import java.nio.file.Files
import java.nio.file.Path

private const val KEY = "TEST-KEY-7f3a91"
private const val OTHER_KEY = "TEST-KEY-b2c4d6"

/**
 * ADR 0002 end to end: REST -> service -> real key file -> Garmin client -> WireMock, with Postgres for the metadata.
 * The `apiKeySupplier` bean points at a temp file and an empty environment, so no real key or file is ever touched.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.backfill-days=3",
        "garmincoach.sync.per-day-backfill-days=2",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
        "garmincoach.garmin.request-timeout=1s",
        "logging.level.dev.garmincoach=DEBUG",
        "logging.level.org.springframework.web=DEBUG",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, ConnectionEndToEndTest.TempKeyFile::class)
@ExtendWith(OutputCaptureExtension::class)
class ConnectionEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TempKeyFile {
        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), keyFile)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @Autowired lateinit var syncService: SyncService

    @BeforeEach
    fun reset() {
        garmin.resetAll()
        Files.deleteIfExists(keyFile)
        jdbc.update("DELETE FROM garmin_connection")
    }

    private fun MockMvc.putKey(key: String, expiresOn: String? = null) = put("/api/garmin/key") {
        json(if (expiresOn == null) """{"apiKey":"$key"}""" else """{"apiKey":"$key","expiresOn":"$expiresOn"}""")
    }

    private fun MockHttpServletRequestDsl.json(body: String, origin: String = ALLOWED_ORIGIN) {
        contentType = MediaType.APPLICATION_JSON
        content = body
        header("Origin", origin)
    }

    private fun MockMvc.deleteKey() = delete("/api/garmin/key") { header("Origin", ALLOWED_ORIGIN) }

    private fun syncEnabled(): Boolean = mvc.get("/api/sync/status").andReturn().response.contentAsString.contains("\"enabled\":true")

    private fun runSync() = (syncService.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run

    private fun tokenKeys() = garmin.allServeEvents.reversed()
        .filter { it.request.url.startsWith(TOKEN_PATH) }.map { it.request.getHeader("Authorization") }

    // --- success, and taking effect without a restart (ADR section 3) ---

    @Test
    fun `saving a key enables sync at once and deleting it disables sync again, without a restart`() {
        garmin.stubToken()
        assertThat(syncEnabled()).describedAs("sync enabled before any key").isFalse()
        mvc.get("/api/garmin/connection").andExpect {
            status { isOk() }
            jsonPath("$.state") { value("NOT_CONNECTED") }
            jsonPath("$.source") { value(null) }
        }

        mvc.putKey(KEY, "2099-01-31").andExpect {
            status { isOk() }
            jsonPath("$.state") { value("CONNECTED") }
            jsonPath("$.source") { value("KEY_FILE") }
            jsonPath("$.managedByEnvironment") { value(false) }
            jsonPath("$.expiresOn") { value("2099-01-31") }
            jsonPath("$.rejectedAt") { value(null) }
        }

        assertThat(Files.readString(keyFile)).isEqualTo(KEY)
        assertThat(syncEnabled()).describedAs("sync enabled after the key was saved").isTrue()
        mvc.get("/api/garmin/connection").andExpect { jsonPath("$.state") { value("CONNECTED") } }

        mvc.deleteKey().andExpect { status { isNoContent() } }

        assertThat(keyFile).doesNotExist()
        assertThat(syncEnabled()).describedAs("sync enabled after the key was deleted").isFalse()
        mvc.get("/api/garmin/connection").andExpect {
            jsonPath("$.state") { value("NOT_CONNECTED") }
            jsonPath("$.expiresOn") { value(null) }
        }
    }

    @Test
    fun `a new key invalidates the cached token, so the next sync exchanges the new key`() {
        garmin.stubToken()
        garmin.stubFixtures()
        garmin.stubActivityFile()
        mvc.putKey(KEY).andExpect { status { isOk() } }
        val first = runSync()
        assertThat(first.status).describedAs("run error: ${first.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(tokenKeys()).describedAs("verify + one exchange for the sync").containsExactly("ApiKey $KEY", "ApiKey $KEY")

        mvc.putKey(OTHER_KEY).andExpect { status { isOk() } }
        val second = runSync()

        assertThat(second.status).describedAs("run error: ${second.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        // Without invalidateToken() the 10-year token of the first key would be reused: no exchange after the verify.
        assertThat(tokenKeys().drop(2)).containsExactly("ApiKey $OTHER_KEY", "ApiKey $OTHER_KEY")
    }

    // --- INVALID (ADR section 3) ---

    @Test
    fun `when Garmin rejects the saved key during a sync the state becomes INVALID, and saving a good key repairs it`() {
        garmin.stubToken()
        mvc.putKey(KEY).andExpect { status { isOk() } }
        garmin.stubFor(get(urlPathMatching("/.*-service/.*")).willReturn(aResponse().withStatus(401)))

        val run = runSync()

        assertThat(run.status).isNotEqualTo(SyncRunStatus.SUCCEEDED)
        mvc.get("/api/garmin/connection").andExpect {
            jsonPath("$.state") { value("INVALID") }
            jsonPath("$.rejectedAt") { isNotEmpty() }
            jsonPath("$.rejectedReason") { isNotEmpty() }
            content { string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(KEY))) }
        }

        garmin.resetAll()
        garmin.stubToken()
        mvc.putKey(OTHER_KEY).andExpect {
            status { isOk() }
            jsonPath("$.state") { value("CONNECTED") }
            jsonPath("$.rejectedAt") { value(null) }
        }
    }

    @Test
    fun `a key whose expiry date has passed is EXPIRED`() {
        garmin.stubToken()

        mvc.putKey(KEY, "2020-01-31").andExpect {
            status { isOk() }
            jsonPath("$.state") { value("EXPIRED") }
            jsonPath("$.daysUntilExpiry") { isNumber() }
        }
    }

    // --- failures write nothing (ADR section 2) ---

    @Test
    fun `Garmin 401 and 403 are 422 KEY_REJECTED and nothing is saved`() {
        listOf(401, 403).forEach { status ->
            garmin.resetAll()
            garmin.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(status)))

            mvc.putKey(KEY).andExpect {
                status { isEqualTo(422) }
                content { contentTypeCompatibleWith("application/problem+json") }
                jsonPath("$.code") { value("KEY_REJECTED") }
            }
            assertNothingSaved()
        }
    }

    @Test
    fun `a Garmin 5xx or timeout is 502 GARMIN_UNREACHABLE and nothing is saved`() {
        garmin.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(500)))
        mvc.putKey(KEY).andExpect {
            status { isEqualTo(502) }
            jsonPath("$.code") { value("GARMIN_UNREACHABLE") }
        }
        assertNothingSaved()

        garmin.resetAll()
        garmin.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withFixedDelay(3_000).withBody("x")))
        mvc.putKey(KEY).andExpect {
            status { isEqualTo(502) }
            jsonPath("$.code") { value("GARMIN_UNREACHABLE") }
        }
        assertNothingSaved()
    }

    @Test
    fun `a bad format is 400 INVALID_FORMAT and makes no network call`() {
        garmin.stubToken()

        mvc.putKey("two words").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_FORMAT") }
        }
        mvc.put("/api/garmin/key") { json("""{"apiKey":"$KEY","expiresOn":"not-a-date"}""") }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_FORMAT") }
        }

        assertThat(garmin.allServeEvents).isEmpty()
        assertNothingSaved()
    }

    private fun assertNothingSaved() {
        assertThat(keyFile).doesNotExist()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM garmin_connection", Int::class.java)).isZero()
    }

    // --- the key never leaves (ADR section 4) ---

    @Test
    fun `the key never appears in a response body, the logs or the database`(output: CapturedOutput) {
        val responses = mutableListOf<String>()
        fun record(actions: org.springframework.test.web.servlet.ResultActionsDsl) {
            responses += actions.andReturn().response.contentAsString
        }

        // success
        garmin.stubToken()
        record(mvc.putKey(KEY, "2099-01-31"))
        record(mvc.get("/api/garmin/connection"))
        record(mvc.get("/api/sync/status"))
        // 422, both statuses
        listOf(401, 403).forEach { status ->
            garmin.resetAll()
            garmin.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(status).withBody("echo ApiKey $KEY")))
            record(mvc.putKey(KEY))
        }
        // 502, a 5xx that echoes the key in its body, and a timeout
        garmin.resetAll()
        garmin.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(500).withBody("echo ApiKey $KEY")))
        record(mvc.putKey(KEY))
        garmin.resetAll()
        garmin.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withFixedDelay(3_000).withBody("x")))
        record(mvc.putKey(KEY))
        // 400
        record(mvc.putKey("white space $KEY"))
        record(mvc.put("/api/garmin/key") { json("""{"apiKey":"$KEY","expiresOn":"$KEY"}""") })
        record(mvc.put("/api/garmin/key") { json("""{"apiKey":"$KEY" broken""") })
        // filter rejections
        record(mvc.put("/api/garmin/key") { json("""{"apiKey":"$KEY"}""", origin = "https://evil.example") })
        record(mvc.put("/api/garmin/key") { json("""{"apiKey":"$KEY"}"""); header("Host", "rebind.evil.example") })
        record(mvc.put("/api/garmin/key") { json("""{"apiKey":"$KEY"}"""); header("X-Forwarded-Host", "rebind.evil.example") })
        record(mvc.put("/api/garmin/key") { json("apiKey=$KEY"); contentType = MediaType.TEXT_PLAIN })
        record(mvc.put("/api/garmin/key") { content = """{"apiKey":"$KEY"}"""; contentType = MediaType.APPLICATION_JSON })

        // keys outside printable ASCII: the JDK would refuse them as a header value and quote them in its message
        garmin.resetAll()
        garmin.stubToken()
        val unicodeBodies = listOf(
            "LEAKA9\\u200BLEAKB9", // zero-width space
            "LEAKA9\\u00e9LEAKB9", // e acute
            "LEAKA9\\uD83D\\uDE00LEAKB9", // emoji
            "LEAKA9\\u00A0LEAKB9", // no-break space
            "LEAKA9\\u0000LEAKB9", // NUL
            "LEAKA9\\u007FLEAKB9", // DEL
            "LEAKA9\\u2028LEAKB9", // line separator
        ).map { escaped ->
            val response = mvc.put("/api/garmin/key") { json("""{"apiKey":"$escaped"}""") }
                .andExpect {
                    status { isBadRequest() }
                    jsonPath("$.code") { value("INVALID_FORMAT") }
                }
            record(response)
            escaped
        }
        assertThat(garmin.allServeEvents).describedAs("no network call for a malformed key").isEmpty()
        assertThat(unicodeBodies).hasSize(7)

        assertThat(responses).hasSize(15 + 7)
        responses.forEach { assertThat(it).doesNotContain(KEY).doesNotContain("LEAKA9").doesNotContain("LEAKB9") }
        assertThat(output.all).describedAs("captured logs").doesNotContain(KEY).doesNotContain("LEAKA9").doesNotContain("LEAKB9")
        assertThat(output.all).describedAs("no unhandled exception was logged").doesNotContain("Unhandled exception")
        assertThat(jdbc.queryForList("SELECT to_jsonb(g)::text FROM garmin_connection g", String::class.java).joinToString())
            .doesNotContain(KEY)
        // the successful save is in the logs, but only as an event
        assertThat(output.all).contains("Garmin API key saved")
    }

    companion object {
        private val garmin = loopbackWireMock()
        private val keyDir: Path = Files.createTempDirectory("garmincoach-key")
        private val keyFile: Path = keyDir.resolve("garmin").resolve("key")

        @JvmStatic
        @DynamicPropertySource
        fun garminUrl(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { garmin.loopbackUrl }
        }

        @JvmStatic
        @AfterAll
        fun cleanUp() {
            garmin.stop()
            keyDir.toFile().deleteRecursively()
        }
    }
}
