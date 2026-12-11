package dev.garmincoach.app.coach

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.time.Duration

private val server: WireMockServer by lazy { loopbackWireMock() }

/**
 * ADR 0021 R29.5: the turn deadline is hard. The model answers after 6 s but the deadline is 1 s (the adapter's own timeout
 * stays 90 s), so the call is cut at the deadline: 502 COACH_FAILED within a small margin of it, nothing stored.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.coach.turn-deadline=1s",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class CoachTurnDeadlineEndToEndTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    @Test
    fun `a slow model is cut at the turn deadline, 503 MODEL_BUSY because it is too slow, within a small margin, nothing stored`() {
        server.stubFor(get(urlPathEqualTo("/v1/models")).willReturn(aResponse().withBody("""{"data":[]}""")))
        server.stubFor(
            post(urlPathEqualTo("/v1/chat/completions")).willReturn(
                aResponse().withBody("""{"choices":[{"message":{"role":"assistant","content":"te laat"},"finish_reason":"stop"}]}""").withFixedDelay(6_000),
            ),
        )
        assertThat(call("PUT", "/api/coach/connection", """{"provider":"openai-compatible","baseUrl":"${server.loopbackUrl}/v1/","model":"m","providerName":null,"apiKey":null,"structuredOutput":true}""").status).isEqualTo(200)
        assertThat(
            call(
                "PUT", "/api/coach/profile",
                """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
            ).status,
        ).isEqualTo(200)

        val started = System.nanoTime()
        val r = call("POST", "/api/coach/messages", """{"text":"hallo"}""")
        val took = Duration.ofNanos(System.nanoTime() - started)

        assertThat(r.status).isEqualTo(503)
        assertThat(JsonPath.read<String>(r.contentAsString, "$.code")).isEqualTo("MODEL_BUSY")
        assertThat(took).describedAs("deadline 1 s plus a margin, far below the 6 s the model needs").isLessThan(Duration.ofSeconds(3))
        server.verify(1, postRequestedFor(urlPathEqualTo("/v1/chat/completions")))
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_message", Int::class.java)).isZero()
    }
}
