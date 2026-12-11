package dev.garmincoach.app.support

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID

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
