package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.DynamicTest.dynamicTest
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** ADR 0050 R5: only Apple's own 410 ends a device; everything that can be the relay's own setting is "try later". */
@org.junit.jupiter.api.Timeout(60)
class AppleAnswersTest {
    private fun reason(word: String) = """{"reason":"$word"}"""

    @TestFactory
    fun `every row of the answer table`(): List<org.junit.jupiter.api.DynamicTest> = listOf(
        Reply(200) to 201,
        Reply(410, reason("Unregistered")) to 410,
        Reply(429, reason("TooManyRequests")) to 429,
        Reply(400, reason("BadDeviceToken")) to 503,
        Reply(400, reason("DeviceTokenNotForTopic")) to 503,
        Reply(400, reason("PayloadTooLarge")) to 503,
        Reply(400, "no json at all") to 503,
        Reply(403, reason("ExpiredProviderToken")) to 503,
        Reply(403, reason("InvalidProviderToken")) to 503,
        Reply(500, reason("InternalServerError")) to 503,
        Reply(503, reason("ServiceUnavailable")) to 503,
        Reply(404) to 503,
        Reply(413, reason("PayloadTooLarge")) to 503,
        Reply(202) to 503,
        Reply(302) to 503,
    ).map { (apple, relay) ->
        dynamicTest("Apple ${apple.status} ${apple.body.take(40)} gives $relay") {
            Harness(respond = { apple }).use { h -> assertThat(h.post().status).isEqualTo(relay) }
        }
    }

    @Test
    fun `a 400 BadDeviceToken is never turned into 410, the one answer that ends a device`() {
        Harness(respond = { Reply(400, reason("BadDeviceToken")) }).use { h ->
            val statuses = (1..5).map { h.post(token = tok(it), sender = "203.0.113.$it").status }

            assertThat(statuses).containsOnly(503).doesNotContain(410)
        }
    }

    @Test
    fun `an answer of Apple that drops the connection is 503 and the relay goes on`() {
        var first = true
        Harness(
            respond = { call ->
                if (first) {
                    first = false
                    throw RuntimeException("the fake drops this call")
                }
                Reply(200).also { assertThat(call.path).startsWith("/3/device/") }
            },
        ).use { h ->
            assertThat(h.post(token = tok(1)).status).isEqualTo(503)
            assertThat(h.post(token = tok(2)).status).isEqualTo(201)
        }
    }

    @Test
    fun `no answer of Apple within the time is 503 in at most 7 seconds`() {
        Harness(respond = { Reply(200, delayMillis = 30_000) }).use { h ->
            val answer = h.post()

            assertThat(answer.status).isEqualTo(503)
            assertThat(answer.millis).describedAs("it waited for Apple, not less").isGreaterThan(6_000)
            assertThat(answer.millis).describedAs("at most 7 seconds").isLessThan(7_300)
        }
    }

    @Test
    fun `7 seconds is the limit also when the request first waited for a place among the calls to Apple`() {
        // The first 20 calls hold their places for 2 seconds and are then answered; the 21st waits about 2 seconds for a place and
        // then gets no answer: the call to Apple only has what is left of the 7 seconds.
        val held = AtomicInteger()
        Harness(respond = { if (held.incrementAndGet() <= 20) Reply(200, delayMillis = 2_000) else Reply(200, delayMillis = 30_000) }).use { h ->
            val pool = Executors.newVirtualThreadPerTaskExecutor()
            val first = (1..20).map { i -> pool.submit<Answer> { h.post(token = tok(i), sender = "203.0.113.$i") } }
            awaitTrue { held.get() >= 20 }

            val late = h.post(token = tok(99), sender = "203.0.113.99")

            assertThat(first.map { it.get().status }).containsOnly(201)
            assertThat(late.status).isEqualTo(503)
            assertThat(late.millis).describedAs("2 s of waiting and then the rest of the 7").isBetween(6_000, 7_300)
            pool.shutdownNow()
        }
    }

    @Test
    fun `the call to Apple that is interrupted answers no answer and does not throw`() {
        Harness(respond = { Reply(200, delayMillis = 30_000) }).use { h ->
            val client = AppleClient(h.apple.origin, TOPIC, h.tokens, h.clock)
            var answer: AppleAnswer? = null
            val failure = arrayOfNulls<Throwable>(1)
            val thread = Thread {
                try {
                    answer = client.send(tok(1), bodyOf(200), 60, Deadline({ System.nanoTime() }, Duration.ofSeconds(7)))
                } catch (e: Throwable) {
                    failure[0] = e
                }
            }
            thread.start()
            awaitTrue { h.apple.calls.isNotEmpty() }
            thread.interrupt()
            thread.join(2_000)

            assertThat(thread.isAlive).isFalse()
            assertThat(failure[0]).isNull()
            assertThat(answer).isEqualTo(AppleAnswer.NoAnswer)
        }
    }

    @Test
    fun `an unexpected exception is 503 with one log line of the class name only, and the server goes on`() {
        val secret = tok(0x5ec7e7)
        var calls = 0
        Harness(gateway = { real -> AppleGateway { t, b, ttl, d -> if (++calls == 1) throw IllegalStateException("token $secret leaked") else real.send(t, b, ttl, d) } }).use { h ->
            assertThat(h.post(token = tok(1)).status).isEqualTo(503)
            assertThat(h.post(token = tok(2)).status).isEqualTo(201)

            val warnings = h.lines.filter { "WARN" in it }
            assertThat(warnings).hasSize(1)
            assertThat(warnings.single()).endsWith("unexpected exception java.lang.IllegalStateException")
            assertThat(h.lines.joinToString("\n")).doesNotContain(secret)
        }
    }

    @Test
    fun `Apple's reason is read from a small JSON answer, at most 1 KB of it, and unknown when it does not match`() {
        val padding = " ".repeat(2_000)
        val cases = listOf(
            """{"reason": "BadDeviceToken"}""" to "BadDeviceToken",
            """{"reason" : "Unregistered","timestamp":1}""" to "Unregistered",
            """{"reason":"has space"}""" to "unknown",
            """{"reason":"${"A".repeat(65)}"}""" to "unknown",
            """{"reason":"Bad1"}""" to "unknown",
            """$padding{"reason":"TooLate"}""" to "unknown",
            "" to "unknown",
        )
        cases.forEach { (answer, word) ->
            Harness(respond = { Reply(400, answer) }).use { h ->
                h.post()
                h.relay.reportOutcomes()

                assertThat(h.lines.last()).describedAs(answer.trim().take(30)).contains("apple-400-$word=1")
            }
        }
    }

    @Test
    fun `a place among the 20 calls is waited for, and when none comes within 3 seconds the answer is 429 and Apple is not called`() {
        val release = CountDownLatch(1)
        val reached = AtomicInteger()
        Harness(respond = { reached.incrementAndGet(); release.await(20, TimeUnit.SECONDS); Reply(200) }).use { h ->
            val pool = Executors.newVirtualThreadPerTaskExecutor()
            val running = (1..20).map { i -> pool.submit<Answer> { h.post(token = tok(i), sender = "203.0.113.$i") } }
            awaitTrue { reached.get() >= 20 }

            val twentyFirst = h.post(token = tok(21), sender = "203.0.113.21")

            assertThat(twentyFirst.status).isEqualTo(429)
            assertThat(twentyFirst.millis).describedAs("it waited about 3 seconds").isBetween(2_800, 4_500)
            assertThat(h.apple.calls).hasSize(20)
            release.countDown()
            assertThat(running.map { it.get().status }).containsOnly(201)
            // The refused request used up nothing of its token's 10: all 10 calls still pass.
            val afterwards = (1..10).map { h.post(token = tok(21), sender = "203.0.113.${100 + it}").status }
            assertThat(afterwards).containsOnly(201)
            pool.shutdownNow()
        }
    }
}
