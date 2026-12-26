package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.Base64

/** ADR 0050 R2: no token, key, signed token, body or address in any log line; the log counts per outcome and names Apple's reason word. */
@org.junit.jupiter.api.Timeout(60)
class LogTest {
    private val tokenNumbers = mapOf(1 to Reply(200), 2 to Reply(410, """{"reason":"Unregistered"}"""), 3 to Reply(429, """{"reason":"TooManyRequests"}"""),
        4 to Reply(400, """{"reason":"BadDeviceToken"}"""), 5 to Reply(403, """{"reason":"ExpiredProviderToken"}"""), 6 to Reply(500, """{"reason":"InternalServerError"}"""),
        7 to Reply(200, delayMillis = 30_000))

    @Test
    fun `no token, key, signed token, body or address is in any log line, for success and for every failure`() {
        val body = bodyOf(300)
        val encoded = Base64.getEncoder().encodeToString(body)
        val senders = listOf("203.0.113.77", "2001:db8:abcd:1234:5678::9", "198.51.100.200")
        val respond: (Call) -> Reply = { call -> tokenNumbers[call.path.substringAfterLast('/').toInt(16)] ?: Reply(200) }
        Harness(
            options = RelayOptions(answerWithin = Duration.ofSeconds(1)),
            respond = respond,
            gateway = { real -> AppleGateway { t, b, ttl, d -> if (t == tok(9)) error("the token $t and ${b.size} bytes") else real.send(t, b, ttl, d) } },
        ).use { h ->
            val statuses = (1..9).map { h.post(token = tok(it), body = body, sender = senders[it % 3]).status }
            assertThat(statuses).containsExactly(201, 410, 429, 503, 503, 503, 503, 201, 503)
            repeat(10) { h.post(token = tok(1), body = body, sender = senders[0]) } // the token's limit
            h.post(token = tok(20), body = bodyOf(50), sender = senders[1])
            h.post(token = tok(21), body = bodyOf(3000), sender = senders[1])
            h.post(token = tok(22), encoding = null, sender = senders[1])
            h.send("GET", "/v1/nothing/${tok(23)}", sender = senders[2])
            h.relay.reportOutcomes()

            val log = h.lines.joinToString("\n")
            val secrets = (1..23).map { tok(it) } + listOf(encoded, encoded.take(40), h.key.pemBody, h.key.pemBody.take(30), "127.0.0.1", "0:0:0:0:0:0:0:1") +
                senders + listOf("2001:db8", "abcd:1234", "203.0.113", "198.51.100") +
                h.apple.calls.flatMap { listOf(it.header("authorization")!!, it.header("authorization")!!.substringAfter(' ').substringBefore('.')) } +
                listOf(String(body, Charsets.ISO_8859_1).take(20))
            secrets.forEach { assertThat(log).describedAs("the log must not hold '${it.take(24)}'").doesNotContain(it) }
            assertThat(h.lines).isNotEmpty()
        }
    }

    @Test
    fun `the log counts per outcome and names Apple's reason word`() {
        Harness(respond = { call -> tokenNumbers[call.path.substringAfterLast('/').toInt(16)] ?: Reply(200) }, options = RelayOptions(answerWithin = Duration.ofSeconds(1))).use { h ->
            h.post(token = tok(1))
            h.post(token = tok(2))
            h.post(token = tok(4))
            h.post(token = tok(4))
            h.post(token = tok(8), body = bodyOf(10))
            h.relay.reportOutcomes()

            val line = h.lines.single { "outcomes" in it }
            assertThat(line).contains("accepted=1").contains("apple-410-Unregistered=1").contains("apple-400-BadDeviceToken=2").contains("bad-request=1")
            h.relay.reportOutcomes()
            assertThat(h.lines.count { "outcomes" in it }).describedAs("nothing to report, no line").isEqualTo(1)
        }
    }

    @Test
    fun `a 403, a wrong topic and a BadDeviceToken for a known token are warnings, one a minute per kind`() {
        val answers = HashMap<Int, Reply>()
        Harness(respond = { call -> answers[call.path.substringAfterLast('/').toInt(16)] ?: Reply(200) }).use { h ->
            answers[2] = Reply(400, """{"reason":"BadDeviceToken"}""")
            h.post(token = tok(2), sender = "203.0.113.2")
            assertThat(h.lines.filter { "WARN" in it }).describedAs("BadDeviceToken of an unknown token is a made-up token, not a setting").isEmpty()

            h.post(token = tok(1), sender = "203.0.113.1") // becomes known
            answers[1] = Reply(400, """{"reason":"BadDeviceToken"}""")
            h.post(token = tok(1), sender = "203.0.113.1")
            answers[3] = Reply(400, """{"reason":"DeviceTokenNotForTopic"}""")
            h.post(token = tok(3), sender = "203.0.113.3")
            answers[4] = Reply(403, """{"reason":"InvalidProviderToken"}""")
            h.post(token = tok(4), sender = "203.0.113.4")
            answers[5] = Reply(403, """{"reason":"InvalidProviderToken"}""")
            h.post(token = tok(5), sender = "203.0.113.5") // the same kind within the minute: counted, not written again

            val warnings = h.lines.filter { "WARN" in it }
            assertThat(warnings).hasSize(3)
            assertThat(warnings.joinToString("\n")).contains("400 BadDeviceToken").contains("400 DeviceTokenNotForTopic").contains("403 InvalidProviderToken")
            h.clock.advance(Duration.ofSeconds(61))
            answers[6] = Reply(403, """{"reason":"InvalidProviderToken"}""")
            h.post(token = tok(6), sender = "203.0.113.6")
            assertThat(h.lines.count { "WARN" in it }).isEqualTo(4)
        }
    }
}
