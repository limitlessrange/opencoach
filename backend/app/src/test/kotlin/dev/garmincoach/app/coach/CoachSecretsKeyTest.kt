package dev.garmincoach.app.coach

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.integrations.IntegrationsTestClock
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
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

private val server: WireMockServer by lazy { loopbackWireMock() }

/**
 * ADR 0021 R15.1, R16.3: without a usable secrets key, a model key cannot be stored: 503 `SECRETS_KEY_MISSING`, and
 * nothing is sent to the model. A local server that needs no key needs no secrets key either, and unlinking never does.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class CoachSecretsKeyTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    @BeforeEach
    fun reset() {
        server.resetAll()
        listOf("coach_connection", "integration_secret").forEach { postgres.owner.update("DELETE FROM $it") }
        server.stubFor(get(urlPathEqualTo("/v1/models")).willReturn(aResponse().withBody("""{"data":[]}""")))
    }

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun put(key: String?) = call(
        "PUT", "/api/coach/connection",
        """{"provider":"openai-compatible","baseUrl":"${server.loopbackUrl}/v1/","model":"m","providerName":null,"apiKey":${key?.let { "\"$it\"" }},"structuredOutput":true}""",
    )

    @Test
    fun `a key cannot be stored without the secrets key, 503 SECRETS_KEY_MISSING, and nothing is sent`() {
        val r = put("a-model-key")

        assertThat(r.status).isEqualTo(503)
        assertThat(JsonPath.read<String>(r.contentAsString, "$.code")).isEqualTo("SECRETS_KEY_MISSING")
        assertThat(r.contentAsString).doesNotContain("a-model-key")
        assertThat(server.allServeEvents).isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_connection", Int::class.java)).isZero()
    }

    @Test
    fun `the 503 is judged before a bad price (ADR 0043 C10, 503 then 400), and a bad price without a key to store is 400`() {
        val bad = ""","inputUsdPerMillion":-1,"outputUsdPerMillion":1}"""
        fun putWithBadPrice(key: String?) = call(
            "PUT", "/api/coach/connection",
            """{"provider":"openai-compatible","baseUrl":"${server.loopbackUrl}/v1/","model":"m","providerName":null,"apiKey":${key?.let { "\"$it\"" }},"structuredOutput":true$bad""",
        )

        val withKey = putWithBadPrice("a-model-key")
        assertThat(withKey.status).isEqualTo(503)
        assertThat(JsonPath.read<String>(withKey.contentAsString, "$.code")).isEqualTo("SECRETS_KEY_MISSING")
        val withoutKey = putWithBadPrice(null)
        assertThat(withoutKey.status).isEqualTo(400)
        assertThat(JsonPath.read<String>(withoutKey.contentAsString, "$.code")).isEqualTo("INVALID_FORMAT")
        assertThat(server.allServeEvents).isEmpty()
    }

    @Test
    fun `a server without a key links fine, and unlinking needs no secrets key`() {
        assertThat(put(null).status).isEqualTo(200)
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/coach/connection").contentAsString, "$.apiKeySet")).isFalse()

        assertThat(call("DELETE", "/api/coach/connection").status).isEqualTo(204)
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            val directory = Files.createDirectories(Path.of("build", "secrets-test").toAbsolutePath())
            val blocker = Files.createTempFile(directory, "blocker", ".file")
            registry.add("garmincoach.secrets.key-file") { blocker.resolve("sub").resolve("secrets.key").toString() }
        }
    }
}
