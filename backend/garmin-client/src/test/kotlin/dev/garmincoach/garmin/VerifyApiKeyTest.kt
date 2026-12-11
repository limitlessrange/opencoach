package dev.garmincoach.garmin

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.net.URI
import java.time.Duration
import java.time.Instant

/** `verifyApiKey` and `invalidateToken` (ADR 0002 sections 2 and 3). */
class VerifyApiKeyTest {
    private val clock = MutableClock(Instant.parse("2026-11-18T08:00:00Z"))
    private var configuredKey: String? = "configured-key"

    @BeforeEach
    fun reset() = server.resetAll()

    private fun client(requestTimeout: Duration = Duration.ofSeconds(5)) = GarminPersonalApiClient(
        config = GarminClientConfig(baseUrl = URI.create(server.loopbackUrl), requestTimeout = requestTimeout, minRequestInterval = Duration.ZERO),
        apiKeySupplier = { configuredKey },
        clock = clock,
        sleeper = { clock.advance(it) },
    )

    private companion object {
        private val server = loopbackWireMock()

        @JvmStatic
        @AfterAll
        fun stopServer() = server.stop()

        const val TOKEN_PATH = "/personalapitoken-service/personal-api/personal-api-key/token"
    }

    private fun tokenCalls() = server.findAll(postRequestedFor(urlPathEqualTo(TOKEN_PATH)))

    private fun stubToken(status: Int = 200) =
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(status).withBody(testJwt(clock.instant().plusSeconds(86_400)))))

    @Test
    fun `verify exchanges the given key and ignores the supplier`() {
        stubToken()
        configuredKey = null

        client().verifyApiKey("candidate-key")

        val calls = tokenCalls()
        assertThat(calls).hasSize(1)
        assertThat(calls.single().getHeader("Authorization")).isEqualTo("ApiKey candidate-key")
    }

    @Test
    fun `verify does not cache the token`() {
        stubToken()
        server.stubFor(get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).willReturn(aResponse().withBody("[]")))
        val client = client()

        client.verifyApiKey("candidate-key")
        client.heartRateZones()

        val keys = tokenCalls().map { it.getHeader("Authorization") }
        assertThat(keys).containsExactly("ApiKey candidate-key", "ApiKey configured-key")
    }

    @Test
    fun `401 and 403 from the token endpoint are Unauthorized`() {
        listOf(401, 403).forEach { status ->
            server.resetAll()
            stubToken(status)
            assertThatThrownBy { client().verifyApiKey("candidate-key") }
                .describedAs("HTTP $status")
                .isInstanceOf(GarminApiException.Unauthorized::class.java)
                .hasMessageNotContaining("candidate-key")
        }
    }

    @Test
    fun `5xx and 429 from the token endpoint are not Unauthorized`() {
        stubToken(500)
        assertThatThrownBy { client().verifyApiKey("candidate-key") }.isInstanceOf(GarminApiException.HttpStatus::class.java)
        stubToken(503)
        assertThatThrownBy { client().verifyApiKey("candidate-key") }.isInstanceOf(GarminApiException.HttpStatus::class.java)
        stubToken(429)
        assertThatThrownBy { client().verifyApiKey("candidate-key") }.isInstanceOf(GarminApiException.RateLimited::class.java)
    }

    @Test
    @Timeout(20)
    fun `a token endpoint that never answers is a Transport error`() {
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withFixedDelay(3_000).withBody("x")))

        assertThatThrownBy { client(Duration.ofMillis(300)).verifyApiKey("candidate-key") }
            .isInstanceOf(GarminApiException.Transport::class.java)
    }

    /** Format validation lives in the app; this proves the exchange itself never leaks a key the JDK refuses to send. */
    @Test
    fun `a key the JDK cannot send never ends up in an exception message or cause`() {
        stubToken()
        val badKeys = listOf("FAKE\u200BKEY-7f3a91", "FAKE\nKEY-7f3a91", "FAKE\u0000KEY-7f3a91", "FAKE\uD83D\uDE00KEY-7f3a91")

        badKeys.forEach { key ->
            configuredKey = key
            listOf<() -> Unit>({ client().verifyApiKey(key) }, { client().heartRateZones() }).forEach { call ->
                val thrown = catchThrowable { call() }

                assertThat(thrown).describedAs("key with %d chars", key.length).isInstanceOf(GarminApiException::class.java)
                generateSequence(thrown) { it.cause }.forEach { e ->
                    assertThat(e.message.orEmpty()).doesNotContain("KEY-7f3a91").doesNotContain("FAKE")
                    assertThat(e.stackTraceToString()).doesNotContain("KEY-7f3a91")
                }
                assertThat(thrown.cause).describedAs("no cause chain").isNull()
            }
        }
        assertThat(tokenCalls()).describedAs("nothing was sent").isEmpty()
    }

    @Test
    fun `invalidateToken makes the next call exchange the key again`() {
        stubToken()
        server.stubFor(get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).willReturn(aResponse().withBody("[]")))
        val client = client()
        client.heartRateZones()
        client.heartRateZones()
        assertThat(tokenCalls()).describedAs("token is cached").hasSize(1)

        configuredKey = "new-key"
        client.invalidateToken()
        client.heartRateZones()

        assertThat(tokenCalls().map { it.getHeader("Authorization") }).containsExactly("ApiKey configured-key", "ApiKey new-key")
    }
}
