package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

/** ADR 0050 R3: every limit alone, at its edge and after the hour (a sliding window; the time is the test's clock). */
@org.junit.jupiter.api.Timeout(60)
class LimitsTest {
    private val hour = Duration.ofHours(1)

    @Test
    fun `a device token gets 10 an hour, the 11th is 429 and does not reach Apple, and after the hour it passes`() {
        Harness().use { h ->
            val statuses = (1..10).map { h.post(sender = "203.0.113.$it").status }
            assertThat(statuses).containsOnly(201)

            assertThat(h.post(sender = "203.0.113.11").status).isEqualTo(429)
            assertThat(h.apple.calls).hasSize(10)
            h.clock.advance(hour.minusSeconds(1))
            assertThat(h.post(sender = "203.0.113.12").status).describedAs("one second early").isEqualTo(429)
            h.clock.advance(Duration.ofSeconds(1))
            assertThat(h.post(sender = "203.0.113.13").status).isEqualTo(201)
        }
    }

    @Test
    fun `a sender gets 120 an hour, the 121st is 429, and after the hour it passes`() {
        Harness().use { h ->
            val statuses = (1..120).map { h.post(token = tok(it)).status }
            assertThat(statuses).containsOnly(201)

            assertThat(h.post(token = tok(121)).status).isEqualTo(429)
            assertThat(h.apple.calls).hasSize(120)
            h.clock.advance(hour)
            assertThat(h.post(token = tok(122)).status).isEqualTo(201)
        }
    }

    @Test
    fun `a sender whose calls Apple refused 20 times an hour, 400 or 410, is 429 from the 21st`() {
        Harness(respond = { call -> if (call.path.endsWith("0")) Reply(410, """{"reason":"Unregistered"}""") else Reply(400, """{"reason":"BadDeviceToken"}""") }).use { h ->
            val statuses = (1..20).map { h.post(token = tok(it * 16 + it % 2)).status }
            assertThat(statuses.toSet()).containsExactlyInAnyOrder(503, 410)

            assertThat(h.post(token = tok(999)).status).isEqualTo(429)
            assertThat(h.apple.calls).hasSize(20)
            assertThat(h.post(token = tok(1000), sender = "203.0.113.200").status).describedAs("another sender is not affected").isEqualTo(503)
            h.clock.advance(hour)
            assertThat(h.post(token = tok(1001)).status).isEqualTo(503)
        }
    }

    @Test
    fun `Apple's 429 and 503 count for the token`() {
        for (apple in listOf(429, 503)) {
            Harness(respond = { Reply(apple) }).use { h ->
                repeat(10) { h.post(sender = "203.0.113.$it") }

                assertThat(h.post(sender = "203.0.113.99").status).describedAs("Apple $apple").isEqualTo(429)
                assertThat(h.apple.calls).hasSize(10)
            }
        }
    }

    @Test
    fun `a request refused by the token's limit uses up the sender's count and nothing of the totals`() {
        val clock = MutableClock()
        // Apple refuses every token, so none is ever known and all use the unknown total, narrowed here to 12.
        Harness(clock = clock, limits = Limits(clock, unknownPerHour = 12), respond = { Reply(400, """{"reason":"BadDeviceToken"}""") }).use { h ->
            repeat(10) { assertThat(h.post(token = tok(1), sender = "203.0.113.${it + 1}").status).isEqualTo(503) }
            repeat(5) { assertThat(h.post(token = tok(1), sender = "203.0.113.${it + 20}").status).isEqualTo(429) }

            // 10 of the 12 are used by the first token. If the 5 refused ones had used some, there would be no room for two more.
            assertThat(h.post(token = tok(2), sender = "203.0.113.101").status).isEqualTo(503)
            assertThat(h.post(token = tok(2), sender = "203.0.113.102").status).isEqualTo(503)
            assertThat(h.post(token = tok(2), sender = "203.0.113.103").status).describedAs("12 are used now").isEqualTo(429)
        }
    }

    @Test
    fun `a request refused by the token's limit is counted for its sender`() {
        Harness().use { h ->
            repeat(10) { assertThat(h.post(token = tok(1), sender = "203.0.113.${it + 1}").status).isEqualTo(201) }
            repeat(5) { assertThat(h.post(token = tok(1), sender = "203.0.113.50").status).isEqualTo(429) }

            // 5 of the sender's 120 are used by the refused ones: 115 more pass, the 116th does not.
            val passed = (1..115).map { h.post(token = tok(1000 + it), sender = "203.0.113.50").status }
            assertThat(passed).containsOnly(201)
            assertThat(h.post(token = tok(2000), sender = "203.0.113.50").status).isEqualTo(429)
        }
    }

    @Test
    fun `made-up tokens from many senders use up the 500 for unknown tokens and a known token still passes`() {
        Harness().use { h ->
            val known = tok(0xcafe)
            assertThat(h.post(token = known, sender = "198.51.100.1").status).isEqualTo(201)
            h.apple.respond = { Reply(400, """{"reason":"BadDeviceToken"}""") }

            // 499 more unknown tokens, each from its own address: 500 with the first one.
            val made = (1..499).map { h.post(token = tok(it), sender = "10.${it / 250}.${it % 250}.1").status }
            assertThat(made).containsOnly(503)
            val next = h.post(token = tok(5000), sender = "10.9.9.9")
            assertThat(next.status).describedAs("the 501st unknown token").isEqualTo(429)
            assertThat(h.apple.calls).hasSize(500)

            h.apple.respond = { Reply(200) }
            assertThat(h.post(token = known, sender = "198.51.100.2").status).describedAs("a known token passes").isEqualTo(201)
            h.clock.advance(hour)
            assertThat(h.post(token = tok(5001), sender = "10.9.9.10").status).describedAs("after the hour").isEqualTo(201)
        }
    }

    @Test
    fun `known tokens together get 5000 an hour and unknown ones 500, each total at its edge, with the contract's defaults`() {
        // Without HTTP: 5000 calls through the server would only make the test slow; the same Limits object is what the server asks.
        val clock = MutableClock()
        val limits = Limits(clock)
        val unknown = (1..500).map { limits.commit(tok(it)) }
        assertThat(unknown).containsOnly(true)
        assertThat(limits.hasRoom(tok(501))).describedAs("the 501st unknown token").isFalse()

        (10_001..15_000).forEach { limits.accepted(tok(it)) }
        val known = (10_001..15_000).map { limits.commit(tok(it)) }
        assertThat(known).containsOnly(true)
        limits.accepted(tok(15_001))
        assertThat(limits.hasRoom(tok(15_001))).describedAs("the 5001st known call").isFalse()
        assertThat(limits.hasRoom(tok(10_001)) || limits.commit(tok(10_001))).isFalse()

        clock.advance(hour)
        assertThat(limits.hasRoom(tok(501))).isTrue()
        assertThat(limits.hasRoom(tok(15_001))).isTrue()
    }

    @Test
    fun `IPv6 addresses in one 64 count as one sender, another 64 is another sender`() {
        Harness().use { h ->
            val statuses = (1..120).map { h.post(token = tok(it), sender = "2001:db8:1:2:${it.toString(16)}::${it.toString(16)}").status }
            assertThat(statuses).containsOnly(201)

            assertThat(h.post(token = tok(500), sender = "2001:db8:1:2:ffff:ffff:ffff:ffff").status).describedAs("same /64").isEqualTo(429)
            assertThat(h.post(token = tok(501), sender = "2001:db8:1:3::1").status).describedAs("another /64").isEqualTo(201)
        }
    }

    @Test
    fun `an IPv4-mapped IPv6 address counts as its IPv4 address`() {
        Harness().use { h ->
            repeat(60) { assertThat(h.post(token = tok(it + 1), sender = "192.0.2.7").status).isEqualTo(201) }
            repeat(60) { assertThat(h.post(token = tok(it + 100), sender = "::ffff:192.0.2.7").status).isEqualTo(201) }

            assertThat(h.post(token = tok(300), sender = "192.0.2.7").status).isEqualTo(429)
        }
    }

    @Test
    fun `a header that is not exactly one address is the connection's address`() {
        Harness().use { h ->
            val notAddresses = listOf("203.0.113.1, 203.0.113.2", "example.com", "999.1.1.1", "1234", "dead:beef", "203.0.113.1%25eth0", "")
            // Every one of them is the same sender here: the connection's. 120 of its count are used by these 7 and by 113 more.
            notAddresses.forEachIndexed { i, text -> assertThat(h.post(token = tok(i + 1), sender = text).status).describedAs(text).isEqualTo(201) }
            repeat(113) { assertThat(h.post(token = tok(100 + it), sender = null).status).isEqualTo(201) }

            assertThat(h.post(token = tok(999), sender = "not an address").status).isEqualTo(429)
            assertThat(h.post(token = tok(998), sender = "203.0.113.5").status).describedAs("a real address is another sender").isEqualTo(201)
        }
    }

    @Test
    fun `a table drops its oldest entry at its maximum, so the first token is forgotten`() {
        val clock = MutableClock()
        Harness(clock = clock, limits = Limits(clock, maxEntries = 3)).use { h ->
            repeat(10) { h.post(token = tok(1), sender = "203.0.113.${it + 1}") }
            assertThat(h.post(token = tok(1), sender = "203.0.113.50").status).isEqualTo(429)

            for (n in 2..4) h.post(token = tok(n), sender = "203.0.113.${n + 60}")

            assertThat(h.post(token = tok(1), sender = "203.0.113.51").status).describedAs("its count was dropped with its entry").isEqualTo(201)
        }
    }

    @Test
    fun `the 200 requests at once cap answers the 201st with 503`() {
        val release = java.util.concurrent.CountDownLatch(1)
        // The waiting requests have 6 seconds for a place here, so that none of the 200 leaves before the 201st has come.
        Harness(options = RelayOptions(placeWait = Duration.ofSeconds(6)), respond = { release.await(20, java.util.concurrent.TimeUnit.SECONDS); Reply(200) }).use { h ->
            val pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()
            val running = (1..200).map { i -> pool.submit<Answer> { h.post(token = tok(i), sender = "10.0.${i / 250}.${i % 250}") } }
            val limit = System.nanoTime() + Duration.ofSeconds(5).toNanos()
            while (h.relay.requestsRunning < 200 && System.nanoTime() < limit) Thread.sleep(10)
            assertThat(h.relay.requestsRunning).isEqualTo(200)

            val over = h.post(token = tok(1000), sender = "10.1.0.1")

            assertThat(over.status).isEqualTo(503)
            assertThat(h.apple.calls).hasSize(20)
            release.countDown()
            assertThat(running.map { it.get().status }).containsOnly(201)
            pool.shutdownNow()
        }
    }
}
