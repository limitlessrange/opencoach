package dev.garmincoach.app.food

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.core.json.MiniJson
import dev.garmincoach.garmin.ApiKeySupplier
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
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO

private val server: WireMockServer by lazy { loopbackWireMock() }

/**
 * ADR 0029 section 2 through the real adapter: the person's connection (OpenAI-compatible, a host listed in
 * `garmincoach.coach.image-hosts`) gets the photo as an inline `image_url` part; any other host fails with 422 PHOTO_UNSUPPORTED
 * before a call is made. Neither the request logging nor any log line carries the image.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.coach.image-hosts=127.0.0.1",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, PhotoAdapterEndToEndTest.TestConfig::class)
class PhotoAdapterEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }
    }

    companion object {
        @JvmStatic
        @AfterAll
        fun stop() = server.stop()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: TestDatabase

    private val png: ByteArray = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
    private val pngBase64: String = Base64.getEncoder().encodeToString(png)

    @BeforeEach
    fun clean() {
        server.resetAll()
        listOf("coach_action", "coach_message", "coach_proposal", "coach_profile", "coach_connection").forEach { db.owner.update("DELETE FROM $it") }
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

    private fun link(host: String) {
        val r = call(
            "PUT", "/api/coach/connection",
            """{"provider":"openai-compatible","baseUrl":"http://$host:${server.port()}/v1/","model":"m","providerName":"Test","apiKey":"K-1234567890","structuredOutput":true}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val p = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(p.status).describedAs(p.contentAsString).isEqualTo(200)
    }

    private fun modelAnswers(content: String) {
        val body = MiniJson.write(mapOf("choices" to listOf(mapOf("message" to mapOf("role" to "assistant", "content" to content), "finish_reason" to "stop"))))
        server.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withBody(body)))
    }

    private fun estimate(text: String) = call(
        "POST", "/api/food/estimate",
        """{"text":${MiniJson.quote(text)},"language":"nl","photo":{"mimeType":"image/png","data":"$pngBase64"}}""",
    )

    private val reply = """{"items":[{"name":"Brood","amount":70,"unit":"g","kcal":170,"protein":7,"carbs":30,"fat":2,"product":null}],"assumption":"2 sneetjes"}"""

    @Test
    fun `the person's connection gets the photo as an inline image part, and no log line has it`(output: CapturedOutput) {
        link("127.0.0.1")
        modelAnswers(reply)

        val r = estimate("")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(r.contentAsString, "$.assumption")).isEqualTo("2 sneetjes")
        val sent = server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString
        assertThat(JsonPath.read<String>(sent, "$.messages[1].content[0].type")).isEqualTo("text")
        assertThat(JsonPath.read<String>(sent, "$.messages[1].content[1].type")).isEqualTo("image_url")
        assertThat(JsonPath.read<String>(sent, "$.messages[1].content[1].image_url.url")).isEqualTo("data:image/png;base64,$pngBase64")
        assertThat(JsonPath.read<String>(sent, "$.response_format.type")).isEqualTo("json_schema")
        assertThat(output.all).doesNotContain(pngBase64).doesNotContain("data:image")
    }

    @Test
    fun `the coach chat sends the photo the same way and stores only the marker`(output: CapturedOutput) {
        link("127.0.0.1")
        modelAnswers("Lekker.")

        val r = call("POST", "/api/coach/messages", """{"text":"mijn lunch","photo":{"mimeType":"image/png","data":"$pngBase64"}}""")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val sent = server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString
        val last = JsonPath.read<List<Map<String, Any?>>>(sent, "$.messages").last()
        assertThat(last["role"]).isEqualTo("user")
        val parts = last["content"] as List<*>
        assertThat((parts[0] as Map<*, *>)["text"]).isEqualTo("[foto] mijn lunch")
        assertThat(((parts[1] as Map<*, *>)["image_url"] as Map<*, *>)["url"]).isEqualTo("data:image/png;base64,$pngBase64")
        assertThat(db.owner.queryForList("SELECT text FROM coach_message WHERE role = 'USER'", String::class.java)).containsExactly("[foto] mijn lunch")
        assertThat(output.all).doesNotContain(pngBase64)
    }
}
