package dev.garmincoach.garmin

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID

fun fixture(name: String): String =
    (object {}.javaClass.getResourceAsStream("/fixtures/$name")
        ?: error("Missing fixture $name")).use { String(it.readAllBytes(), Charsets.UTF_8) }

/** A JWT-shaped token (`header.payload.signature`, base64url) carrying the given `exp` claim. */
fun testJwt(expiresAt: Instant?, id: String = "t"): String {
    val encoder = Base64.getUrlEncoder().withoutPadding()
    fun part(json: String) = encoder.encodeToString(json.toByteArray())
    val claims = buildString {
        append("""{"jti":"$id"""")
        if (expiresAt != null) append(""","exp":${expiresAt.epochSecond}""")
        append("}")
    }
    return "${part("""{"alg":"HS256","typ":"JWT"}""")}.${part(claims)}.${part("signature")}"
}

/** A clock tests can move forward. */
class MutableClock(private var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone() = ZoneOffset.UTC
    override fun withZone(zone: java.time.ZoneId?): Clock = this

    fun advance(duration: Duration) {
        now += duration
    }
}

/**
 * Starts a WireMock server bound to the loopback literal `127.0.0.1` only. The default `dynamicPort()` binds the
 * wildcard address with SO_REUSEADDR, so another process can bind `127.0.0.1` on the same port and the kernel then
 * routes our loopback connections to it. A second bind to `127.0.0.1` on a taken port is refused, so this cannot be
 * hijacked. The identity check below is a readiness check only: it proves the server answers on [loopbackUrl].
 */
fun loopbackWireMock(): WireMockServer {
    val server = WireMockServer(options().bindAddress("127.0.0.1").dynamicPort())
    server.start()
    try {
        val id = UUID.randomUUID().toString()
        val path = "/__identity/$id"
        val stub = server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withBody(id)))
        val response = try {
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build().use { client ->
                client.send(
                    HttpRequest.newBuilder(URI.create("${server.loopbackUrl}$path")).timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.ofString(),
                )
            }
        } catch (e: Exception) {
            throw IllegalStateException("WireMock identity check on ${server.loopbackUrl} failed", e)
        }
        server.removeStub(stub)
        server.resetRequests() // keep the identity probe out of the request journal tests assert on
        check(response.body() == id) {
            "WireMock identity check failed on ${server.loopbackUrl}: expected $id, got HTTP ${response.statusCode()} ${response.body()}"
        }
    } catch (e: Throwable) {
        server.stop()
        throw e
    }
    return server
}

/** The only URL tests may hand to code under test: the literal loopback address, never `localhost`. */
val WireMockServer.loopbackUrl: String get() = "http://127.0.0.1:${port()}"

/** An address where nothing listens: port 1 is privileged and never handed out as an ephemeral port. */
const val CLOSED_LOOPBACK_URL = "http://127.0.0.1:1"
