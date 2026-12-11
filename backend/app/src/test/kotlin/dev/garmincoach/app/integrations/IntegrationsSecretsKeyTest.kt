package dev.garmincoach.app.integrations

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.testUser
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.nio.file.Files
import java.nio.file.Path

/**
 * ADR 0021 section 6.1 / R15 item 1: no usable secrets key is a normal state. The key file cannot be created here (its
 * directory path runs through a regular file), so `secretsReady` is false with `UNWRITABLE`, every write that needs
 * the key answers 503 `SECRETS_KEY_MISSING`, and nothing is sent anywhere.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.integrations.allow-insecure-feeds=true",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class IntegrationsSecretsKeyTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var integrations: IntegrationsService

    @BeforeEach
    fun reset() {
        integrationsServer.resetAll()
        listOf("calendar_busy", "mealie_recipe", "mealie_connection", "calendar_feed", "integration_secret").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    @Test
    fun `without a usable key the overview says so, with the reason, and still shows the server's Mealie address`() {
        val json = JsonPath.parse(call("GET", "/api/integrations").contentAsString)

        assertThat(json.read<Boolean>("$.secretsReady")).isFalse()
        assertThat(json.read<String>("$.secretsReason")).isEqualTo("UNWRITABLE")
        assertThat(json.read<String>("$.mealie.baseUrl")).isEqualTo(integrationsServer.loopbackUrl)
        assertThat(json.read<Boolean>("$.mealie.configured")).isFalse()
    }

    @Test
    fun `adding a feed and linking Mealie are 503 SECRETS_KEY_MISSING and send nothing`() {
        integrationsServer.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withBody("{}")))

        val feed = call("POST", "/api/integrations/calendar/feeds", """{"label":"Werk","url":"${integrationsServer.loopbackUrl}/calendar/x.ics"}""")
        val mealie = call("PUT", "/api/integrations/mealie", """{"baseUrl":null,"token":"a-token"}""")

        listOf(feed, mealie).forEach {
            assertThat(it.status).isEqualTo(503)
            assertThat(it.contentType).startsWith("application/problem+json")
            assertThat(JsonPath.read<String>(it.contentAsString, "$.code")).isEqualTo("SECRETS_KEY_MISSING")
        }
        assertThat(integrationsServer.allServeEvents).isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_feed", Long::class.java)).isZero()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM integration_secret", Long::class.java)).isZero()
    }

    @Test
    fun `removing a feed or Mealie needs no key, and a refresh without a key leaves a feed alone`() {
        postgres.owner.update(
            "INSERT INTO integration_secret (user_id, ref, kind, nonce, ciphertext, created_at) SELECT id, 'r', 'CALENDAR_FEED', ?, ?, now() FROM app_user ORDER BY id LIMIT 1",
            ByteArray(12), ByteArray(4),
        )
        postgres.owner.update(
            "INSERT INTO calendar_feed (user_id, id, label, secret_ref, status, created_at) SELECT id, 5, 'Werk', 'r', 'PENDING', now() FROM app_user ORDER BY id LIMIT 1",
        )

        integrations.refreshFeed(testUser(), 5)
        assertThat(JsonPath.read<String>(call("GET", "/api/integrations").contentAsString, "$.calendar.feeds[0].status")).isEqualTo("PENDING")
        assertThat(integrationsServer.allServeEvents).isEmpty()

        assertThat(call("DELETE", "/api/integrations/calendar/feeds/5").status).isEqualTo(204)
        assertThat(call("DELETE", "/api/integrations/mealie").status).isEqualTo(204)
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            val directory = Files.createDirectories(Path.of("build", "secrets-test").toAbsolutePath())
            val blocker = Files.createTempFile(directory, "blocker", ".file")
            registry.add("garmincoach.secrets.key-file") { blocker.resolve("sub").resolve("secrets.key").toString() }
            registry.add("garmincoach.mealie.url") { integrationsServer.loopbackUrl }
        }
    }
}
