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
import dev.garmincoach.app.support.TestDatabase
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

private val github: WireMockServer by lazy { loopbackWireMock() }

/** ADR 0032 section 4: a token and a repo but no `public-url`: text feedback works, screenshots are off (`screenshots: false`, a screenshot is 400). */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.feedback.github-token=github_pat_FAKE_NOURL_TOKEN",
        "garmincoach.feedback.github-repo=owner/name",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class)
class FeedbackNoPublicUrlEndToEndTest {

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
    @Autowired lateinit var db: TestDatabase

    @BeforeEach
    fun reset() {
        github.resetAll()
        github.stubFor(post(urlPathEqualTo("/repos/owner/name/issues")).willReturn(aResponse().withStatus(201).withBody("""{"number":11}""")))
        db.owner.update("DELETE FROM feedback")
    }

    private fun post(body: String) =
        mvc.perform(MockMvcRequestBuilders.post("/api/feedback").contentType(MediaType.APPLICATION_JSON).header("Origin", ALLOWED_ORIGIN).content(body)).andReturn().response

    @Test
    fun `a screenshot without a public url is 400`() {
        val info = mvc.perform(MockMvcRequestBuilders.get("/api/feedback")).andReturn().response
        assertThat(JsonPath.read<Boolean>(info.contentAsString, "$.available")).isTrue()
        assertThat(JsonPath.read<Boolean>(info.contentAsString, "$.screenshots")).isFalse()

        val response = post("""{"text":"hello","page":null,"appVersion":null,"screenshot":{"mimeType":"image/png","data":"${FeedbackImages.base64(FeedbackImages.png())}"}}""")

        assertThat(response.status).isEqualTo(400)
        assertThat(JsonPath.read<String>(response.contentAsString, "$.code")).isEqualTo("INVALID_PARAMETER")
        github.verify(0, anyRequestedFor(anyUrl()))
        assertThat(db.owner.queryForObject("SELECT count(*) FROM feedback", Long::class.java)).isZero()
    }

    @Test
    fun `text feedback still works without a public url`() {
        val response = post("""{"text":"hello there","page":"week","appVersion":null}""")

        assertThat(response.status).isEqualTo(204)
        github.verify(1, anyRequestedFor(urlPathEqualTo("/repos/owner/name/issues")))
    }
}
