package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** ADR 0050 R5: the signed token is reused, renewed after 40 minutes, and renewed once per 20 minutes after `ExpiredProviderToken`. */
@org.junit.jupiter.api.Timeout(60)
class ProviderTokenTest {
    private fun tokenOf(h: Harness, index: Int) = h.apple.calls[index].header("authorization")!!

    @Test
    fun `one token is reused for every call within 40 minutes`() {
        Harness().use { h ->
            h.post(token = tok(1))
            h.clock.advance(Duration.ofMinutes(39).plusSeconds(59))
            h.post(token = tok(2))

            assertThat(tokenOf(h, 1)).isEqualTo(tokenOf(h, 0))
        }
    }

    @Test
    fun `the token is made again after 40 minutes, with the new time`() {
        Harness().use { h ->
            h.post(token = tok(1))
            h.clock.advance(Duration.ofMinutes(40))
            h.post(token = tok(2))

            assertThat(tokenOf(h, 1)).isNotEqualTo(tokenOf(h, 0))
            assertThat(h.apple.calls[1].jwt.iat).isEqualTo(START.epochSecond + 40 * 60)
            assertThat(h.apple.calls[1].jwt.verifies(h.key.publicKey)).isTrue()
        }
    }

    @Test
    fun `after ExpiredProviderToken the next call has a new token, and not another one within 20 minutes`() {
        Harness(respond = { Reply(403, """{"reason":"ExpiredProviderToken"}""") }).use { h ->
            assertThat(h.post(token = tok(1)).status).isEqualTo(503)
            h.clock.advance(Duration.ofSeconds(1))
            h.post(token = tok(2))
            h.clock.advance(Duration.ofMinutes(10))
            h.post(token = tok(3))

            val (first, second, third) = h.apple.calls.map { it.header("authorization") }
            assertThat(second).describedAs("renewed at once").isNotEqualTo(first)
            assertThat(third).describedAs("not again within 20 minutes").isEqualTo(second)
        }
    }

    @Test
    fun `after 20 minutes another ExpiredProviderToken renews again`() {
        Harness(respond = { Reply(403, """{"reason":"ExpiredProviderToken"}""") }).use { h ->
            h.post(token = tok(1))
            h.clock.advance(Duration.ofMinutes(20))
            h.post(token = tok(2))
            h.post(token = tok(3))

            val (_, second, third) = h.apple.calls.map { it.header("authorization") }
            assertThat(third).isNotEqualTo(second)
        }
    }

    @Test
    fun `a 403 with another reason does not renew the token`() {
        Harness(respond = { Reply(403, """{"reason":"InvalidProviderToken"}""") }).use { h ->
            h.post(token = tok(1))
            h.post(token = tok(2))

            assertThat(tokenOf(h, 1)).isEqualTo(tokenOf(h, 0))
        }
    }

    @Test
    fun `many calls at the same moment make one new token`() {
        val key = TestKey(java.nio.file.Files.createTempDirectory("relay-test-tokens"))
        val signed = AtomicInteger()
        val signer = RelaySettings.parse(
            mapOf("RELAY_APNS_KEY_FILE" to key.file.toString(), "RELAY_APNS_KEY_ID" to KEY_ID, "RELAY_APNS_TEAM_ID" to TEAM_ID, "RELAY_APNS_TOPIC" to TOPIC),
        ).key
        val tokens = ProviderTokens(KEY_ID, TEAM_ID, MutableClock()) { signed.incrementAndGet(); signer.sign(it) }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(32)
        val results = (1..32).map { pool.submit<String> { start.await(); tokens.current() } }

        start.countDown()

        assertThat(results.map { it.get() }.toSet()).hasSize(1)
        assertThat(signed.get()).isEqualTo(1)
        pool.shutdownNow()
        key.file.parent.toFile().deleteRecursively()
    }
}
