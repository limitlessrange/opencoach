package dev.garmincoach.garmin

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.time.Duration
import java.time.Instant

class BearerTokenProviderTest {
    private val clock = MutableClock(Instant.parse("2026-11-18T08:00:00Z"))
    private var key: String? = "secret-key"
    private lateinit var provider: BearerTokenProvider

    @BeforeEach
    fun start() {
        server.resetAll()
        val config = GarminClientConfig(baseUrl = URI.create(server.loopbackUrl))
        provider = BearerTokenProvider(config, { key }, clock, HttpClient.newHttpClient())
    }

    private fun stubToken(jwt: String, status: Int = 200) {
        server.stubFor(post(urlEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(status).withBody(jwt)))
    }

    private fun tokenRequests() = server.findAll(postRequestedFor(urlEqualTo(TOKEN_PATH))).size

    @Test
    fun `exchanges the key and caches the token`() {
        val jwt = testJwt(clock.instant().plus(Duration.ofHours(24)))
        stubToken(jwt)

        assertThat(provider.token()).isEqualTo(jwt)
        assertThat(provider.token()).isEqualTo(jwt)

        assertThat(tokenRequests()).isEqualTo(1)
        server.verify(
            postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withHeader("Authorization", equalTo("ApiKey secret-key"))
                .withHeader("Accept", equalTo("*/*")),
        )
    }

    @Test
    fun `renews once less than the renew window remains`() {
        stubToken(testJwt(clock.instant().plus(Duration.ofHours(24)), "first"))
        provider.token()

        clock.advance(Duration.ofHours(22))
        provider.token()
        assertThat(tokenRequests()).isEqualTo(1)

        clock.advance(Duration.ofMinutes(61)) // 59 minutes of validity left
        val second = testJwt(clock.instant().plus(Duration.ofHours(24)), "second")
        stubToken(second)
        assertThat(provider.token()).isEqualTo(second)
        assertThat(tokenRequests()).isEqualTo(2)
    }

    @Test
    fun `a short-lived token is reused for half its lifetime instead of being renewed on every call`() {
        val short = testJwt(clock.instant().plus(Duration.ofMinutes(30)), "short")
        stubToken(short)
        assertThat(provider.token()).isEqualTo(short)

        clock.advance(Duration.ofMinutes(14))
        assertThat(provider.token()).isEqualTo(short)
        assertThat(tokenRequests()).isEqualTo(1)

        clock.advance(Duration.ofMinutes(2)) // past exp - 15 min
        provider.token()
        assertThat(tokenRequests()).isEqualTo(2)
    }

    @Test
    fun `invalidate forces a new exchange`() {
        val jwt = testJwt(clock.instant().plus(Duration.ofHours(24)))
        stubToken(jwt)
        provider.invalidate(provider.token())
        provider.token()
        assertThat(tokenRequests()).isEqualTo(2)
    }

    @Test
    fun `missing key throws NoApiKey without calling Garmin`() {
        key = null
        assertThatThrownBy { provider.token() }.isInstanceOf(GarminApiException.NoApiKey::class.java)
        assertThat(tokenRequests()).isZero()
    }

    @Test
    fun `jwt without exp is an invalid response`() {
        stubToken(testJwt(null))
        assertThatThrownBy { provider.token() }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }

    @Test
    fun `body that is not a jwt is an invalid response`() {
        stubToken("not-a-jwt")
        assertThatThrownBy { provider.token() }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }

    @Test
    fun `401 and 403 on the token endpoint are unauthorized, other statuses map to their error`() {
        stubToken("denied", 401)
        assertThatThrownBy { provider.token() }.isInstanceOf(GarminApiException.Unauthorized::class.java)
        stubToken("denied", 403)
        assertThatThrownBy { provider.token() }.isInstanceOf(GarminApiException.Unauthorized::class.java)
        stubToken("slow down", 429)
        assertThatThrownBy { provider.token() }.isInstanceOf(GarminApiException.RateLimited::class.java)
        stubToken("boom", 500)
        assertThatThrownBy { provider.token() }
            .isInstanceOfSatisfying(GarminApiException.HttpStatus::class.java) { assertThat(it.status).isEqualTo(500) }
    }

    @Test
    fun `exception messages never contain the key`() {
        stubToken("denied", 401)
        assertThatThrownBy { provider.token() }.hasMessageNotContaining("secret-key")
    }

    private companion object {
        private val server = loopbackWireMock()

        const val TOKEN_PATH = "/personalapitoken-service/personal-api/personal-api-key/token"

        @JvmStatic
        @AfterAll
        fun stopServer() = server.stop()
    }
}
