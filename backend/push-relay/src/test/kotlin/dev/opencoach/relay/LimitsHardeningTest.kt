package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** ADR 0050 R3 and R5 after the review of the relay: the totals, the late check of the sender, the salt, the maximum sizes and the counters under load. */
@org.junit.jupiter.api.Timeout(90)
class LimitsHardeningTest {
    private val hour = Duration.ofHours(1)

    private fun key(address: String): String = RelayServer.normalize(requireNotNull(RelayServer.parseAddress(address)))

    @Test
    fun `unknown tokens from a sender that had a push accepted have their own 500, the other senders share another 500`() {
        val limits = Limits(MutableClock())
        limits.accepted(tok(1), "friend")

        val others = (1..500).map { limits.commit(tok(1000 + it), "stranger") }
        assertThat(others).containsOnly(true)
        assertThat(limits.hasRoom(tok(2000), "stranger")).describedAs("the strangers' 501st").isFalse()

        assertThat(limits.hasRoom(tok(2000), "friend")).describedAs("the friend's room is not used up by the strangers").isTrue()
        val friends = (1..500).map { limits.commit(tok(3000 + it), "friend") }
        assertThat(friends).containsOnly(true)
        assertThat(limits.hasRoom(tok(4000), "friend")).describedAs("the friend's 501st").isFalse()
        assertThat(limits.hasRoom(tok(1), "friend")).describedAs("a known token has its own total").isTrue()
    }

    @Test
    fun `the server makes a sender trusted when Apple accepts a push of it, and not before`() {
        val clock = MutableClock()
        Harness(clock = clock, limits = Limits(clock, unknownPerHour = 3, unknownTrustedPerHour = 3), respond = { call -> if (call.path.endsWith(tok(1))) Reply(200) else Reply(400, """{"reason":"BadDeviceToken"}""") }).use { h ->
            assertThat(h.post(token = tok(1), sender = "198.51.100.1").status).isEqualTo(201)
            // The friend's first call was committed before Apple's answer, as one of a stranger: 1 of the 3 for strangers is used, 2 are left.
            assertThat(h.post(token = tok(10), sender = "198.51.100.50").status).isEqualTo(503)
            assertThat(h.post(token = tok(11), sender = "198.51.100.51").status).isEqualTo(503)
            assertThat(h.post(token = tok(12), sender = "198.51.100.52").status).describedAs("strangers: 3 used, the next is refused").isEqualTo(429)

            val friend = (20..22).map { h.post(token = tok(it), sender = "198.51.100.1").status }
            assertThat(friend).describedAs("the friend has its own 3").containsOnly(503)
            assertThat(h.post(token = tok(23), sender = "198.51.100.1").status).describedAs("the friend's 4th").isEqualTo(429)
        }
    }

    @Test
    fun `a full unknown or known total is one WARN a minute with the kind only`() {
        val clock = MutableClock()
        Harness(
            clock = clock,
            limits = Limits(clock, unknownPerHour = 2, unknownTrustedPerHour = 2, knownPerHour = 2),
            respond = { call -> if (call.path.endsWith(tok(1))) Reply(200) else Reply(400, """{"reason":"BadDeviceToken"}""") },
        ).use { h ->
            // strangers' unknown total: 2, then the 3rd and 4th are 429 with one WARN
            assertThat(h.post(token = tok(10), sender = "203.0.113.10").status).isEqualTo(503)
            assertThat(h.post(token = tok(11), sender = "203.0.113.11").status).isEqualTo(503)
            assertThat(h.post(token = tok(12), sender = "203.0.113.12").status).isEqualTo(429)
            assertThat(h.post(token = tok(13), sender = "203.0.113.13").status).isEqualTo(429)
            assertThat(h.lines.filter { "WARN" in it }).hasSize(1)

            clock.advance(Duration.ofSeconds(61))
            assertThat(h.post(token = tok(14), sender = "203.0.113.14").status).isEqualTo(429)
            assertThat(h.lines.filter { "WARN" in it }).describedAs("a minute later, once more").hasSize(2)

            // the known total: tok(1) is accepted at once (it is committed as an unknown one of a friend: a fresh hour), then 2 known calls fit
            clock.advance(hour)
            assertThat(h.post(token = tok(1), sender = "203.0.113.1").status).isEqualTo(201)
            assertThat(h.post(token = tok(1), sender = "203.0.113.2").status).isEqualTo(201)
            assertThat(h.post(token = tok(1), sender = "203.0.113.3").status).isEqualTo(201)
            val before = h.lines.count { "WARN" in it }
            assertThat(h.post(token = tok(1), sender = "203.0.113.4").status).isEqualTo(429)

            val warnings = h.lines.filter { "WARN" in it }
            assertThat(warnings).hasSize(before + 1)
            assertThat(warnings.last()).contains("for known tokens")
            val all = h.lines.joinToString("\n")
            assertThat(all).doesNotContain(tok(1)).doesNotContain("203.0.113")
        }
    }

    @Test
    fun `the sender's room for refused calls is checked again when the call to Apple starts`() {
        val clock = MutableClock()
        val limits = Limits(clock)
        val release = CountDownLatch(1)
        Harness(clock = clock, limits = limits, respond = { release.await(20, TimeUnit.SECONDS); Reply(200) }).use { h ->
            val pool = Executors.newVirtualThreadPerTaskExecutor()
            val holders = (1..20).map { i -> pool.submit<Answer> { h.post(token = tok(i), sender = "198.51.100.$i") } }
            awaitTrue { h.apple.calls.size == 20 }
            // The 21st waits for a place; while it waits, Apple refuses 20 other calls of the same sender.
            val waiting = pool.submit<Answer> { h.post(token = tok(99), sender = "203.0.113.9") }
            awaitTrue { limits.tableSizes().getValue("senders") == 21 }
            repeat(20) { limits.appleRefused(key("203.0.113.9")) }

            release.countDown()

            assertThat(holders.map { it.get().status }).containsOnly(201)
            assertThat(waiting.get().status).isEqualTo(429)
            assertThat(h.apple.calls).describedAs("the waiting call never reached Apple").hasSize(20)
            pool.shutdownNow()
        }
    }

    @Test
    fun `hashes are salted, no table key holds a token or an address, and two relays make different keys`() {
        val token = tok(0xabc)
        val address = "203.0.113.77"
        val tables = (1..2).map {
            Limits(MutableClock()).also { limits ->
                limits.admitSender(key(address))
                limits.commit(token, key(address))
                limits.accepted(token, key(address))
            }.tableKeys()
        }

        assertThat(tables[0]).isNotEmpty()
        assertThat(tables[0]).describedAs("the same token and address under another salt").doesNotContainAnyElementsOf(tables[1])
        for (stored in tables.flatten()) {
            assertThat(stored).isNotEqualTo(token).isNotEqualTo(key(address)).isNotEqualTo(address).doesNotContain(token).doesNotContain(address)
        }
    }

    @Test
    fun `the senders, tokens, known tokens and trusted senders tables each stop at their maximum`() {
        val limits = Limits(MutableClock(), maxEntries = 3)

        for (n in 1..10) {
            limits.admitSender("sender$n")
            limits.commit(tok(n), "sender$n")
            limits.accepted(tok(n), "sender$n")
        }

        assertThat(limits.tableSizes()).isEqualTo(mapOf("senders" to 3, "tokens" to 3, "known" to 3, "trusted" to 3))
        assertThat(limits.isKnown(tok(1))).describedAs("the oldest is dropped").isFalse()
        assertThat(limits.isKnown(tok(10))).isTrue()
    }

    @Test
    fun `requests at the edge of a counter at the same moment let exactly the limit through`() {
        val pool = Executors.newFixedThreadPool(64)
        try {
            repeat(60) {
                val limits = Limits(MutableClock())
                val start = CountDownLatch(1)
                val tokenPasses = (1..64).map { pool.submit<Boolean> { start.await(); limits.commit(tok(1)) } }
                val senderPasses = (1..64).map { pool.submit<Boolean> { start.await(); limits.admitSender("one sender") } }
                start.countDown()

                assertThat(tokenPasses.count { it.get() }).describedAs("a token's 10 an hour").isEqualTo(10)
                assertThat(senderPasses.count { it.get() }).describedAs("64 at once, the sender's 120 is not reached").isEqualTo(64)
            }
            repeat(30) {
                val limits = Limits(MutableClock())
                val start = CountDownLatch(1)
                val senderPasses = (1..300).map { pool.submit<Boolean> { start.await(); limits.admitSender("one sender") } }
                start.countDown()

                assertThat(senderPasses.count { it.get() }).describedAs("a sender's 120 an hour").isEqualTo(120)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `21 calls that failed by exception or by timeout leave every place free, so the next call is 201`() {
        val failing = AtomicBoolean(true)
        Harness(
            options = RelayOptions(answerWithin = Duration.ofMillis(300)),
            respond = { if (failing.get()) Reply(200, delayMillis = 30_000) else Reply(200) },
            gateway = { real -> AppleGateway { t, b, ttl, d -> if (failing.get() && t.takeLast(2).toInt(16) % 2 == 1) error("the call fails") else real.send(t, b, ttl, d) } },
        ).use { h ->
            val statuses = (1..21).map { h.post(token = tok(it), sender = "203.0.113.$it").status }
            assertThat(statuses).describedAs("11 exceptions and 10 timeouts").containsOnly(503)

            failing.set(false)
            val next = h.post(token = tok(100), sender = "203.0.113.100")

            assertThat(next.status).isEqualTo(201)
            assertThat(next.millis).describedAs("no wait for a place").isLessThan(1_500)
        }
    }

    @Test
    fun `the outcomes are reported on a schedule, without anybody asking`() {
        Harness(options = RelayOptions(reportEvery = Duration.ofMillis(100))).use { h ->
            h.post()

            awaitTrue(seconds = 5) { h.lines.any { "outcomes" in it && "accepted=1" in it } }
        }
    }

    @Test
    fun `without a configured header the sender header of the request is ignored, every request is the connection's`() {
        Harness(header = null).use { h ->
            val statuses = (1..120).map { h.post(token = tok(it), sender = "203.0.113.$it").status }
            assertThat(statuses).containsOnly(201)

            assertThat(h.post(token = tok(500), sender = "203.0.113.200").status).describedAs("all 121 came from the one connection address").isEqualTo(429)
        }
    }

    @Test
    fun `two values of the sender header are not an address, the connection's address counts`() {
        Harness().use { h ->
            val statuses = (1..120).map { h.post(token = tok(it), sender = null).status }
            assertThat(statuses).containsOnly(201)

            val doubled = openSocket(h.relay.port).use { socket ->
                socket.exchange(rawRequest("POST", "/v1/push/${tok(500)}", headers = listOf("CF-Connecting-IP: 198.51.100.7", "CF-Connecting-IP: 198.51.100.8"), contentLength = 200), bodyOf(200))
            }
            assertThat(doubled).describedAs("counted as the connection's, which is used up").startsWith("HTTP/1.1 429")

            val single = openSocket(h.relay.port).use { socket ->
                socket.exchange(rawRequest("POST", "/v1/push/${tok(501)}", headers = listOf("CF-Connecting-IP: 198.51.100.7"), contentLength = 200), bodyOf(200))
            }
            assertThat(single).describedAs("one value is an address of its own").startsWith("HTTP/1.1 201")
        }
    }
}
