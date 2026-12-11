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
 * ADR 0029 section 2 with the DEFAULT `garmincoach.coach.image-hosts` (Gemini only): a connection to any other server, here the
 * loopback WireMock, is a text-only model, so a photo on either route is 422 PHOTO_UNSUPPORTED before any call is made, the chat
 * stores nothing, and text keeps working.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, PhotoUnsupportedEndToEndTest.TestConfig::class)
class PhotoUnsupportedEndToEndTest {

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
        server.stubFor(
            post(urlPathEqualTo("/v1/chat/completions")).willReturn(
                aResponse().withBody("""{"choices":[{"message":{"role":"assistant","content":"{\"items\":[{\"name\":\"Brood\",\"amount\":70,\"unit\":\"g\",\"kcal\":170,\"protein\":7,\"carbs\":30,\"fat\":2}]}"},"finish_reason":"stop"}]}"""),
            ),
        )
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
    fun `a connection to a server that is not an image host is 422 PHOTO_UNSUPPORTED on both routes, nothing is sent or stored, and text works`(output: CapturedOutput) {
        val link = call(
            "PUT", "/api/coach/connection",
            """{"provider":"openai-compatible","baseUrl":"${server.loopbackUrl}/v1/","model":"m","providerName":"Test","apiKey":"K-1234567890","structuredOutput":true}""",
        )
        assertThat(link.status).describedAs(link.contentAsString).isEqualTo(200)
        val profile = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(profile.status).describedAs(profile.contentAsString).isEqualTo(200)
        val photo = """"photo":{"mimeType":"image/png","data":"$pngBase64"}"""

        val estimate = call("POST", "/api/food/estimate", """{"text":"pindakaas","language":"nl",$photo}""")
        val chat = call("POST", "/api/coach/messages", """{"text":"kijk",$photo}""")

        assertThat(estimate.status).describedAs(estimate.contentAsString).isEqualTo(422)
        assertThat(JsonPath.read<String>(estimate.contentAsString, "$.code")).isEqualTo("PHOTO_UNSUPPORTED")
        assertThat(chat.status).describedAs(chat.contentAsString).isEqualTo(422)
        assertThat(JsonPath.read<String>(chat.contentAsString, "$.code")).isEqualTo("PHOTO_UNSUPPORTED")
        assertThat(server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions")))).isEmpty()
        assertThat(db.owner.queryForObject("SELECT count(*) FROM coach_message", Int::class.java)).isZero()
        assertThat(output.all).doesNotContain(pngBase64)

        val text = call("POST", "/api/food/estimate", """{"text":"brood","language":"nl"}""")
        assertThat(text.status).describedAs(text.contentAsString).isEqualTo(200)
    }
}
