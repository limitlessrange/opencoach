package dev.opencoach.app.integrations

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import dev.opencoach.app.support.CLOSED_LOOPBACK_URL
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.transactionsWithoutDatabase
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.transaction.IllegalTransactionStateException
import java.net.InetAddress
import java.net.URI
import java.time.Duration

/** ADR 0021 section 6.1: 15 s (here shorter), 5 MB (here smaller), no cross-host redirect, no link-local host. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OutboundHttpTest {
    private val server: WireMockServer = loopbackWireMock()
    private val http = OutboundHttp(timeout = Duration.ofMillis(800), maxBodyBytes = 1024)
    private val anyScheme: (String?) -> Boolean = { it == "http" || it == "https" }

    @AfterAll
    fun stop() = server.stop()

    @BeforeEach
    fun reset() = server.resetAll()

    private fun uri(path: String) = URI.create(server.loopbackUrl + path)

    private fun kindOf(block: () -> Any?): OutboundException.Kind =
        (catchThrowable(block) as OutboundException).kind

    private fun catchThrowable(block: () -> Any?): Throwable = try {
        block()
        error("expected an OutboundException")
    } catch (e: OutboundException) {
        e
    }

    @Test
    fun `a 200 reply is returned with its body, a 404 as a reply and not as an error`() {
        server.stubFor(get(urlPathEqualTo("/ok")).willReturn(aResponse().withBody("hello")))
        server.stubFor(get(urlPathEqualTo("/gone")).willReturn(aResponse().withStatus(404)))

        assertThat(String(http.get(uri("/ok"), emptyMap(), anyScheme).body)).isEqualTo("hello")
        assertThat(http.get(uri("/gone"), emptyMap(), anyScheme).status).isEqualTo(404)
    }

    @Test
    fun `a redirect to the same host is followed`() {
        server.stubFor(get(urlPathEqualTo("/old")).willReturn(aResponse().withStatus(302).withHeader("Location", "/new")))
        server.stubFor(get(urlPathEqualTo("/new")).willReturn(aResponse().withBody("moved")))

        assertThat(String(http.get(uri("/old"), emptyMap(), anyScheme).body)).isEqualTo("moved")
    }

    @Test
    fun `a redirect to another host is refused and never requested`() {
        // "127.1" and "127.0.0.1" are different hosts to the rule, though both reach this server: a wrongly followed redirect would hit /elsewhere.
        val other = "http://127.1:${server.port()}/elsewhere"
        server.stubFor(get(urlPathEqualTo("/old")).willReturn(aResponse().withStatus(302).withHeader("Location", other)))
        server.stubFor(get(urlPathEqualTo("/elsewhere")).willReturn(aResponse().withBody("must not be fetched")))

        assertThat(kindOf { http.get(uri("/old"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.REFUSED)
        server.verify(0, getRequestedFor(urlPathEqualTo("/elsewhere")))
    }

    @Test
    fun `a redirect to a scheme the caller does not allow is refused`() {
        server.stubFor(get(urlPathEqualTo("/old")).willReturn(aResponse().withStatus(302).withHeader("Location", "ftp://127.0.0.1/x")))

        assertThat(kindOf { http.get(uri("/old"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.REFUSED)
    }

    @Test
    fun `a redirect loop ends as unreachable after a few hops`() {
        server.stubFor(get(urlPathEqualTo("/loop")).willReturn(aResponse().withStatus(302).withHeader("Location", "/loop")))

        assertThat(kindOf { http.get(uri("/loop"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.UNREACHABLE)
        assertThat(server.allServeEvents.size).isLessThanOrEqualTo(5)
    }

    @Test
    fun `link-local and metadata addresses are refused before any connection`() {
        listOf("http://169.254.169.254/latest/meta-data/", "http://169.254.0.1/x", "http://[fe80::1]/x").forEach { url ->
            assertThat(kindOf { http.get(URI.create(url), emptyMap(), anyScheme) }).describedAs(url).isEqualTo(OutboundException.Kind.REFUSED)
        }
        assertThat(http.isRefusedHost("169.254.169.254")).isTrue()
        assertThat(http.isRefusedHost("127.0.0.1")).isFalse()
    }

    @Test
    fun `a name that resolves to a link-local address is refused`() {
        val resolving = OutboundHttp(resolve = { listOf(InetAddress.getByAddress("evil.example", byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte()))) })

        assertThat(kindOf { resolving.get(URI.create("https://evil.example/x"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.REFUSED)
        assertThat(resolving.isRefusedHost("evil.example")).isTrue()
    }

    @Test
    fun `a body over the limit is TOO_LARGE, one at the limit is fine`() {
        server.stubFor(get(urlPathEqualTo("/big")).willReturn(aResponse().withBody("x".repeat(1025))))
        server.stubFor(get(urlPathEqualTo("/edge")).willReturn(aResponse().withBody("x".repeat(1024))))

        assertThat(kindOf { http.get(uri("/big"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.TOO_LARGE)
        assertThat(http.get(uri("/edge"), emptyMap(), anyScheme).body).hasSize(1024)
    }

    @Test
    fun `a body over the limit without a declared length is TOO_LARGE too`() {
        server.stubFor(get(urlPathEqualTo("/chunked")).willReturn(aResponse().withBody("x".repeat(5000)).withChunkedDribbleDelay(5, 10)))

        assertThat(kindOf { http.get(uri("/chunked"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.TOO_LARGE)
    }

    @Test
    fun `a slow reply is unreachable after the timeout`() {
        server.stubFor(get(urlPathEqualTo("/slow")).willReturn(aResponse().withFixedDelay(5000).withBody("late")))

        assertThat(kindOf { http.get(uri("/slow"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.UNREACHABLE)
    }

    @Test
    fun `a body that stalls half way is unreachable after the timeout`() {
        server.stubFor(get(urlPathEqualTo("/stall")).willReturn(aResponse().withBody("x".repeat(800)).withChunkedDribbleDelay(8, 8000)))

        assertThat(kindOf { http.get(uri("/stall"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.UNREACHABLE)
    }

    @Test
    fun `the deadline is one for the whole call, redirect hops and body included`() {
        // Each hop answers after 500 ms (under the 800 ms timeout): four hops would take 2 s if every hop got a fresh timeout.
        for (i in 0..3) {
            server.stubFor(get(urlPathEqualTo("/hop$i")).willReturn(aResponse().withFixedDelay(500).withStatus(302).withHeader("Location", "/hop${i + 1}")))
        }
        server.stubFor(get(urlPathEqualTo("/hop4")).willReturn(aResponse().withBody("end")))
        val started = System.nanoTime()

        assertThat(kindOf { http.get(uri("/hop0"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.UNREACHABLE)

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1500))
    }

    @Test
    fun `an interrupted thread is INTERRUPTED, not unreachable, and stays interrupted`() {
        server.stubFor(get(urlPathEqualTo("/ok")).willReturn(aResponse().withBody("hello")))
        server.stubFor(get(urlPathEqualTo("/slow")).willReturn(aResponse().withFixedDelay(5000).withBody("late")))
        try {
            Thread.currentThread().interrupt()
            assertThat(kindOf { http.get(uri("/ok"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.INTERRUPTED)
            assertThat(Thread.interrupted()).describedAs("the flag is kept for the caller").isTrue()

            // Interrupted while waiting for the reply.
            val interrupter = Thread.currentThread()
            val timer = java.util.Timer(true).also { it.schedule(object : java.util.TimerTask() { override fun run() = interrupter.interrupt() }, 200) }
            assertThat(kindOf { http.get(uri("/slow"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.INTERRUPTED)
            timer.cancel()
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `an interrupt while the body dribbles in is INTERRUPTED too, not a failure of the host`() {
        server.stubFor(get(urlPathEqualTo("/dribble")).willReturn(aResponse().withBody("x".repeat(800)).withChunkedDribbleDelay(8, 8000)))
        val interrupter = Thread.currentThread()
        val timer = java.util.Timer(true).also { it.schedule(object : java.util.TimerTask() { override fun run() = interrupter.interrupt() }, 300) }
        try {
            assertThat(kindOf { OutboundHttp(timeout = Duration.ofSeconds(10), maxBodyBytes = 1024).get(uri("/dribble"), emptyMap(), anyScheme) })
                .isEqualTo(OutboundException.Kind.INTERRUPTED)
            assertThat(Thread.interrupted()).describedAs("the flag is kept").isTrue()
        } finally {
            timer.cancel()
            Thread.interrupted()
        }
    }

    @Test
    fun `a closed port is unreachable`() {
        assertThat(kindOf { http.get(URI.create(CLOSED_LOOPBACK_URL + "/x"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.UNREACHABLE)
    }

    @Test
    fun `an unresolvable name is unreachable and not refused`() {
        assertThat(kindOf { http.get(URI.create("http://does-not-exist.invalid/x"), emptyMap(), anyScheme) }).isEqualTo(OutboundException.Kind.UNREACHABLE)
        assertThat(http.isRefusedHost("does-not-exist.invalid")).isFalse()
    }

    @Test
    fun `send does not follow redirects`() {
        server.stubFor(get(urlPathEqualTo("/old")).willReturn(aResponse().withStatus(302).withHeader("Location", "/new")))

        assertThat(http.send("GET", uri("/old")).status).isEqualTo(302)
    }

    @Test
    fun `nothing is sent while a database transaction is open`() {
        server.stubFor(get(urlPathEqualTo("/ok")).willReturn(aResponse().withBody("hello")))

        assertThatThrownBy { transactionsWithoutDatabase().execute { http.get(uri("/ok"), emptyMap(), anyScheme) } }.isInstanceOf(IllegalTransactionStateException::class.java)
        assertThatThrownBy { transactionsWithoutDatabase().execute { http.send("GET", uri("/ok")) } }.isInstanceOf(IllegalTransactionStateException::class.java)

        assertThat(server.allServeEvents).isEmpty()
    }

    @Test
    fun `exceptions never carry the address`() {
        val e = catchThrowable { http.get(URI.create("http://169.254.169.254/secret-token-123"), emptyMap(), anyScheme) }

        assertThat(e.message).doesNotContain("169.254", "secret-token-123")
        assertThatThrownBy { throw e }.hasNoCause()
    }
}
