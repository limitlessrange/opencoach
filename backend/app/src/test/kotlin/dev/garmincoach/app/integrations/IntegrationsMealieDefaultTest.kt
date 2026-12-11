package dev.garmincoach.app.integrations

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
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
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/** ADR 0021 section 6.3: `baseUrl: null` uses the server's `GARMINCOACH_MEALIE_URL`. */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.integrations.fetch-timeout=1s",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class IntegrationsMealieDefaultTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired @Qualifier("integrationsExecutor") lateinit var executor: ExecutorService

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
    fun `a PUT without an address uses the server default, and the overview shows it before and after`() {
        assertThat(JsonPath.read<String>(call("GET", "/api/integrations").contentAsString, "$.mealie.baseUrl")).isEqualTo(integrationsServer.loopbackUrl)
        integrationsServer.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withBody("{}")))
        integrationsServer.stubFor(get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withBody("""{"total_pages":1,"items":[{"id":"r1","name":"Soep"}]}""")))

        val response = call("PUT", "/api/integrations/mealie", """{"baseUrl":null,"token":"default-token"}""")

        assertThat(response.status).isEqualTo(200)
        assertThat(JsonPath.read<String>(response.contentAsString, "$.baseUrl")).isEqualTo(integrationsServer.loopbackUrl)
        executor.submit {}.get(30, TimeUnit.SECONDS)
        assertThat(JsonPath.read<Int>(call("GET", "/api/integrations").contentAsString, "$.mealie.recipeCount")).isEqualTo(1)
        integrationsServer.verify(getRequestedFor(urlPathEqualTo("/api/users/self")).withHeader("Authorization", equalTo("Bearer default-token")))
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.mealie.url") { integrationsServer.loopbackUrl }
        }
    }
}
