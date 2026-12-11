package dev.garmincoach.app.feedback

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.util.UUID

private val github: WireMockServer by lazy { loopbackWireMock() }

/**
 * ADR 0032 sections 4 and 6 with NO token on the server (logins off, the owner acts): feedback is off, so `GET` says so, `POST` answers 503
 * `FEEDBACK_UNAVAILABLE` before it looks at the body's fields, and not one request reaches "GitHub" (WireMock). With logins off the admin route is
 * 404 `AUTH_DISABLED`.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.feedback.github-repo=owner/name",
        "garmincoach.feedback.public-url=https://garmin.example.org",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class)
class FeedbackUnavailableEndToEndTest {

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun githubUrl(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.feedback.api-url") { github.loopbackUrl }
        }

        @JvmStatic
        @AfterAll
        fun stop() = github.stop()
    }

    @Autowired lateinit var mvc: MockMvc

    @BeforeEach
    fun reset() {
        github.resetAll()
        github.stubFor(post(urlPathEqualTo("/repos/owner/name/issues")).willReturn(aResponse().withStatus(201).withBody("""{"number":1}""")))
    }

    @Test
    fun `without a token GET says unavailable, POST answers 503 and WireMock saw no request`() {
        val info = mvc.perform(MockMvcRequestBuilders.get("/api/feedback")).andReturn().response
        assertThat(info.status).isEqualTo(200)
        assertThat(JsonPath.read<Boolean>(info.contentAsString, "$.available")).isFalse()
        assertThat(JsonPath.read<Boolean>(info.contentAsString, "$.screenshots")).describedAs("screenshots are off when feedback is off").isFalse()
        assertThat(JsonPath.read<Int>(info.contentAsString, "$.dailyLimit")).isEqualTo(5)

        for (body in listOf("""{"text":"hello","page":null,"appVersion":null}""", """{"text":"","page":"Bad Page","appVersion":null}""")) {
            val response = mvc.perform(
                MockMvcRequestBuilders.post("/api/feedback").contentType(MediaType.APPLICATION_JSON).header("Origin", ALLOWED_ORIGIN).content(body),
            ).andReturn().response
            assertThat(response.status).isEqualTo(503)
            assertThat(JsonPath.read<String>(response.contentAsString, "$.code")).isEqualTo("FEEDBACK_UNAVAILABLE")
        }

        github.verify(0, anyRequestedFor(anyUrl()))
    }

    @Test
    fun `logins off answer 404 AUTH_DISABLED on the admin screenshot route`() {
        val response = mvc.perform(MockMvcRequestBuilders.get("/api/admin/feedback/1/${UUID.randomUUID()}/screenshot")).andReturn().response

        assertThat(response.status).isEqualTo(404)
        assertThat(JsonPath.read<String>(response.contentAsString, "$.code")).isEqualTo("AUTH_DISABLED")
    }
}
