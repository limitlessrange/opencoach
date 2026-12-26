package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.net.Socket
import java.time.Duration

/** ADR 0050 R3 and R5: a slow sender is counted before its body, and the 7 seconds of the answer start with the headers. */
@org.junit.jupiter.api.Timeout(90)
class SlowSenderTest {
    private fun pushHead(token: String, sender: String, length: Int = 200) =
        rawRequest("POST", "/v1/push/$token", headers = listOf("CF-Connecting-IP: $sender"), contentLength = length)

    @Test
    fun `a sender with more than 120 stalled bodies gets 429 at once and holds no place, another sender still gets 201`() {
        Harness().use { h ->
            val stalled = (1..120).map { i -> openSocket(h.relay.port).also { it.getOutputStream().write(pushHead(tok(i), "203.0.113.7")); it.getOutputStream().flush() } }
            try {
                awaitTrue { h.relay.requestsRunning == 120 }

                val over = openSocket(h.relay.port, timeoutMillis = 5_000).use { it.exchange(pushHead(tok(500), "203.0.113.7")) }

                assertThat(over).describedAs("the 121st request of the sender, whose body never comes").startsWith("HTTP/1.1 429")
                awaitTrue { h.relay.requestsRunning == 120 }
                assertThat(h.post(token = tok(600), sender = "203.0.113.8").status).describedAs("another sender").isEqualTo(201)
                assertThat(h.apple.calls).hasSize(1)
            } finally {
                stalled.forEach(Socket::close)
            }
        }
    }

    @Test
    fun `a body that comes late and an Apple that never answers are 503 at 7 seconds in all, counted from the headers`() {
        Harness(respond = { Reply(200, delayMillis = 30_000) }).use { h ->
            openSocket(h.relay.port, timeoutMillis = 12_000).use { socket ->
                val started = System.nanoTime()
                socket.getOutputStream().write(pushHead(tok(1), "203.0.113.1"))
                socket.getOutputStream().flush()
                Thread.sleep(3_000)

                val status = socket.exchange(bodyOf(200))
                val seconds = Duration.ofNanos(System.nanoTime() - started).toMillis() / 1000.0

                assertThat(status).startsWith("HTTP/1.1 503")
                assertThat(seconds).describedAs("seconds from the first byte to the answer").isBetween(6.7, 7.4)
            }
        }
    }

    @Test
    fun `a body that came after the 7 seconds never reaches Apple and takes none of the token's 10`() {
        Harness(options = RelayOptions(answerWithin = Duration.ofSeconds(1))).use { h ->
            val status = openSocket(h.relay.port).use { socket ->
                socket.getOutputStream().write(pushHead(tok(1), "203.0.113.1"))
                socket.getOutputStream().flush()
                Thread.sleep(1_500)
                socket.exchange(bodyOf(200))
            }

            assertThat(status).startsWith("HTTP/1.1 503")
            assertThat(h.apple.calls).isEmpty()
            val later = (1..10).map { h.post(token = tok(1), sender = "203.0.113.${it + 20}").status }
            assertThat(later).describedAs("no commit was made for the late one, so all 10 of the token's calls still pass").containsOnly(201)
        }
    }

    @Test
    fun `a body read that breaks is the sender's fault, counted and no warning`() {
        Harness().use { h ->
            val socket = openSocket(h.relay.port)
            socket.getOutputStream().write(pushHead(tok(1), "203.0.113.1"))
            socket.getOutputStream().write(bodyOf(10))
            socket.getOutputStream().flush()
            awaitTrue { h.relay.requestsRunning == 1 }
            socket.setSoLinger(true, 0) // a reset, not a polite close: the server's read throws
            socket.close()
            awaitTrue { h.relay.requestsRunning == 0 }

            h.relay.reportOutcomes()
            assertThat(h.lines.filter { "outcomes" in it }.single()).contains("body-failed=1")
            assertThat(h.lines.filter { "WARN" in it }).isEmpty()
        }
    }

    @Test
    fun `an unexpected exception is one WARN a minute, however many there are, and the count has the rest`() {
        Harness(gateway = { AppleGateway { _, _, _, _ -> throw IllegalStateException("boom") } }).use { h ->
            val statuses = (1..3).map { h.post(token = tok(it), sender = "203.0.113.$it").status }
            assertThat(statuses).containsOnly(503)

            assertThat(h.lines.filter { "WARN" in it }).hasSize(1)
            h.clock.advance(Duration.ofSeconds(61))
            h.post(token = tok(4), sender = "203.0.113.4")
            assertThat(h.lines.filter { "WARN" in it }).hasSize(2)
            h.relay.reportOutcomes()
            assertThat(h.lines.single { "outcomes" in it }).contains("error=4")
        }
    }
}
