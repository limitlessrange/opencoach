package dev.garmincoach.app.feedback

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.containing
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.http.Fault
import dev.garmincoach.app.integrations.OutboundHttp
import dev.garmincoach.app.support.CLOSED_LOOPBACK_URL
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.core.port.IssueResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.time.Duration

private val github: WireMockServer by lazy { loopbackWireMock() }

/**
 * ADR 0032 section 4 against a WireMock "GitHub" (never the real API): the request, the outcome per status, one attempt, no redirect, and that the
 * token appears nowhere but in the Authorization header: not in a log line, not in an exception message, not in the result.
 */
@ExtendWith(OutputCaptureExtension::class)
class GitHubIssueClientTest {

    private val token = "github_pat_FAKE_TOKEN_0123456789abcdef"
    private val issues = "/repos/owner/name/issues"

    private fun client(token: String = this.token, timeout: Duration = Duration.ofSeconds(2), apiUrl: String = github.loopbackUrl) = GitHubIssueClient(
        http = OutboundHttp(timeout, 1024 * 1024),
        mapper = JsonMapper.builder().build(),
        apiUrl = URI.create(apiUrl),
        repo = "owner/name",
        token = token,
        userAgent = "GarminCoach/1.2.3 (self-hosted)",
        timeout = timeout,
    )

    private fun create(client: GitHubIssueClient = client()) = client.create("Feedback: hello", "the body", listOf("feedback"))

    @BeforeEach
    fun reset() = github.resetAll()

    @Test
    fun `posts to repos owner name issues with the bearer token, the api version, the user agent, json and the feedback label`() {
        github.stubFor(post(urlPathEqualTo(issues)).willReturn(aResponse().withStatus(201).withBody("""{"number":42,"html_url":"https://example.invalid/42"}""")))

        create()

        github.verify(
            1,
            postRequestedFor(urlPathEqualTo(issues))
                .withHeader("Authorization", equalTo("Bearer $token"))
                .withHeader("Accept", equalTo("application/vnd.github+json"))
                .withHeader("X-GitHub-Api-Version", equalTo("2022-11-28"))
                .withHeader("User-Agent", equalTo("GarminCoach/1.2.3 (self-hosted)"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson("""{"title":"Feedback: hello","body":"the body","labels":["feedback"]}""", false, false)),
        )
    }

    @Test
    fun `201 returns the issue number`() {
        github.stubFor(post(urlPathEqualTo(issues)).willReturn(aResponse().withStatus(201).withBody("""{"id":9,"number":42}""")))

        assertThat(create()).isEqualTo(IssueResult.Created(42))
    }

    @Test
    fun `401, 403, 404, 410, 422 and 500 are Failed with their status`() {
        for (status in listOf(401, 403, 404, 410, 422, 500)) {
            github.resetAll()
            github.stubFor(post(urlPathEqualTo(issues)).willReturn(aResponse().withStatus(status).withBody("""{"message":"nope"}""")))

            assertThat(create()).describedAs("status $status").isEqualTo(IssueResult.Failed(status))
            github.verify(1, postRequestedFor(urlPathEqualTo(issues))) // one attempt, no retry
        }
    }

    @Test
    fun `a 201 without a number or with a number that is not an integer is Failed`() {
        for (body in listOf("""{"id":1}""", """{"number":"42"}""", """{"number":4.5}""", """{"number":0}""", "not json", "")) {
            github.resetAll()
            github.stubFor(post(urlPathEqualTo(issues)).willReturn(aResponse().withStatus(201).withBody(body)))

            assertThat(create()).describedAs("body $body").isEqualTo(IssueResult.Failed(201))
        }
    }

    @Test
    fun `a timeout is Failed after one attempt`() {
        github.stubFor(post(urlPathEqualTo(issues)).willReturn(aResponse().withStatus(201).withBody("""{"number":1}""").withFixedDelay(3000)))

        val started = System.nanoTime()
        val result = create(client(timeout = Duration.ofMillis(500)))

        assertThat(result).isEqualTo(IssueResult.Failed(null))
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2))
        github.verify(1, postRequestedFor(urlPathEqualTo(issues)))
    }

    @Test
    fun `a connection reset is Failed after one attempt, and so is a closed port`() {
        github.stubFor(post(urlPathEqualTo(issues)).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)))
        assertThat(create()).isEqualTo(IssueResult.Failed(null))
        github.verify(1, postRequestedFor(urlPathEqualTo(issues)))

        assertThat(create(client(apiUrl = CLOSED_LOOPBACK_URL))).isEqualTo(IssueResult.Failed(null))
    }

    @Test
    fun `a 301 is not followed`() {
        github.stubFor(post(urlPathEqualTo(issues)).willReturn(aResponse().withStatus(301).withHeader("Location", "${github.loopbackUrl}/moved")))
        github.stubFor(get(urlPathEqualTo("/moved")).willReturn(aResponse().withStatus(201).withBody("""{"number":5}""")))
        github.stubFor(post(urlPathEqualTo("/moved")).willReturn(aResponse().withStatus(201).withBody("""{"number":5}""")))

        assertThat(create()).isEqualTo(IssueResult.Failed(301))
        assertThat(github.allServeEvents.map { it.request.url }).containsExactly(issues)
    }

    @Test
    fun `the token never appears in a log line, an exception message or the result, also a token the http client itself rejects`(output: CapturedOutput) {
        // U+200B inside the token: the JDK refuses the header value; whatever fails must not print the token.
        val odd = "github_pat_ODD​TOKEN_9876543210"
        val rejected = create(client(token = odd))
        github.stubFor(post(urlPathEqualTo(issues)).willReturn(aResponse().withStatus(401).withBody("""{"message":"Bad credentials"}""")))
        val refused = create()
        github.stubFor(post(urlPathEqualTo(issues)).willReturn(aResponse().withStatus(201).withBody("""{"number":3}""")))
        val created = create()

        assertThat(rejected).isEqualTo(IssueResult.Failed(null))
        assertThat(refused).isEqualTo(IssueResult.Failed(401))
        assertThat(created).isEqualTo(IssueResult.Created(3))
        for (secret in listOf(token, "FAKE_TOKEN", "github_pat_ODD", "TOKEN_9876543210")) {
            assertThat(output.all).describedAs("log output").doesNotContain(secret)
            assertThat(listOf(rejected, refused, created).joinToString()).describedAs("results").doesNotContain(secret)
            assertThat(client().toString()).describedAs("toString of the client").doesNotContain(secret)
        }
        // What is logged: the status and the hint for a refused token, nothing of the issue.
        assertThat(output.all).contains("Feedback to GitHub failed: status 401", "check OPENCOACH_FEEDBACK_GITHUB_TOKEN", "Feedback to GitHub failed: unreachable")
            .doesNotContain("Feedback: hello", "the body")
    }

    companion object {
        @JvmStatic
        @AfterAll
        fun stop() = github.stop()
    }
}
