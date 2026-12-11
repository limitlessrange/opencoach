package dev.garmincoach.garmin

import org.slf4j.LoggerFactory
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64

/** Exchanges the API key for a JWT, caches it in memory and renews it shortly before it expires. */
internal class BearerTokenProvider(
    private val config: GarminClientConfig,
    private val apiKeySupplier: ApiKeySupplier,
    private val clock: Clock,
    private val httpClient: HttpClient,
) {
    /** Renew at [renewAt] = `exp - min(tokenRenewBefore, lifetime / 2)`, so a short-lived token is not renewed on every call. */
    private class Token(val value: String, val renewAt: Instant)

    private var cached: Token? = null

    @Synchronized
    fun token(): String {
        cached?.takeIf { it.renewAt > clock.instant() }?.let { return it.value }
        return exchange().also { cached = it }.value
    }

    /** Drops [rejected] so the next [token] call fetches a fresh one; a newer cached token is kept. */
    @Synchronized
    fun invalidate(rejected: String) {
        if (cached?.value == rejected) cached = null
    }

    /** Forgets the cached token, e.g. after the API key changed. */
    @Synchronized
    fun invalidate() {
        cached = null
    }

    /** Exchanges [key] for a token and throws it away: touches neither the cache nor the supplier. */
    fun verify(key: String) {
        exchange(key)
    }

    private fun exchange(): Token {
        val key = apiKeySupplier.apiKey() ?: throw GarminApiException.NoApiKey("No Garmin Personal API key is configured")
        return exchange(key)
    }

    /**
     * Anything that is not a [GarminApiException] (e.g. the JDK rejecting the header value, whose message quotes it)
     * is replaced by a fixed-message exception without a cause: the key must never reach an exception chain.
     */
    private fun exchange(key: String): Token = try {
        exchangeUnguarded(key)
    } catch (e: GarminApiException) {
        throw e
    } catch (e: Exception) {
        throw GarminApiException.Transport("Token request failed: ${e.javaClass.simpleName}", null)
    }

    private fun exchangeUnguarded(key: String): Token {
        val request = HttpRequest.newBuilder(URI.create(config.baseUrl.toString().trimEnd('/') + TOKEN_PATH))
            .timeout(config.requestTimeout)
            .header("Authorization", "ApiKey $key")
            .header("Accept", "*/*")
            .POST(HttpRequest.BodyPublishers.noBody())
            .build()
        log.info("POST {}", TOKEN_PATH)
        val response = httpClient.sendWithin(request, HttpResponse.BodyHandlers.ofString(), config.requestTimeout, "Token request")
        if (response.statusCode() !in 200..299) {
            throw httpFailure(response.statusCode(), response.body(), "Token endpoint", tokenEndpoint = true)
        }
        val jwt = response.body().trim()
        val expiresAt = expiry(jwt)
        val lifetime = Duration.between(clock.instant(), expiresAt).coerceAtLeast(Duration.ZERO)
        return Token(jwt, expiresAt - minOf(config.tokenRenewBefore, lifetime.dividedBy(2)))
    }

    private fun expiry(jwt: String): Instant {
        val payload = jwt.split('.').getOrNull(1)
            ?: throw GarminApiException.InvalidResponse("Token endpoint did not return a JWT")
        val exp = try {
            mapper.readTree(Base64.getUrlDecoder().decode(payload)).path("exp")
        } catch (e: IllegalArgumentException) {
            throw GarminApiException.InvalidResponse("JWT payload is not base64url", e)
        } catch (e: JacksonException) {
            throw GarminApiException.InvalidResponse("JWT payload is not JSON", e)
        }
        if (!exp.isNumber) throw GarminApiException.InvalidResponse("JWT has no numeric exp claim")
        return Instant.ofEpochSecond(exp.asLong())
    }

    private companion object {
        const val TOKEN_PATH = "/personalapitoken-service/personal-api/personal-api-key/token"
        val mapper: JsonMapper = JsonMapper.builder().build()
        val log = LoggerFactory.getLogger(BearerTokenProvider::class.java)
    }
}
