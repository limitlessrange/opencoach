package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Base64

/** ADR 0050 R1 and R7: what a good request becomes at Apple. */
@org.junit.jupiter.api.Timeout(60)
class ForwardingTest {
    @Test
    fun `a good request reaches Apple with the exact path, headers and message of R7`() {
        Harness().use { h ->
            val body = bodyOf(2150)
            val answer = h.post(token = tok(0xabc), body = body, ttl = "3600")

            assertThat(answer.status).isEqualTo(201)
            val call = h.apple.calls.single()
            assertThat(call.method).isEqualTo("POST")
            assertThat(call.path).isEqualTo("/3/device/${tok(0xabc)}")
            assertThat(call.header("apns-topic")).isEqualTo(TOPIC)
            assertThat(call.header("apns-push-type")).isEqualTo("alert")
            assertThat(call.header("apns-priority")).isEqualTo("10")
            assertThat(call.header("apns-expiration")).isEqualTo((START.epochSecond + 3600).toString())
            assertThat(call.json).startsWith(
                """{"aps":{"alert":{"title":"OpenCoach","loc-key":"push.generic"},"sound":"default","mutable-content":1},"e":"""",
            )
            val encoded = Regex(""""e":"([^"]*)"}$""").find(call.json)!!.groupValues[1]
            assertThat(Base64.getDecoder().decode(encoded)).isEqualTo(body)
        }
    }

    @Test
    fun `Apple gets exactly the apns headers of R7 and never a collapse id`() {
        Harness().use { h ->
            h.post(token = tok(1), ttl = "60")

            val call = h.apple.calls.single()
            assertThat(call.headers.keys.filter { it.startsWith("apns-") })
                .containsExactlyInAnyOrder("apns-topic", "apns-push-type", "apns-priority", "apns-expiration")
            assertThat(call.headers.keys).doesNotContain("apns-collapse-id")
            assertThat(call.header("apns-expiration")).isEqualTo((START.epochSecond + 60).toString())
        }
    }

    @Test
    fun `the provider token is an ES256 JWT with kid, iss and iat whose signature verifies with the public key`() {
        Harness().use { h ->
            h.post()

            val jwt = h.apple.calls.single().jwt
            assertThat(jwt.header).isEqualTo("""{"alg":"ES256","kid":"$KEY_ID"}""")
            assertThat(jwt.claims).isEqualTo("""{"iss":"$TEAM_ID","iat":${START.epochSecond}}""")
            assertThat(jwt.verifies(h.key.publicKey)).isTrue()
        }
    }

    @Test
    fun `the biggest message of 2200 bytes makes a request to Apple of at most 4096 bytes`() {
        Harness().use { h ->
            assertThat(h.post(body = bodyOf(RelayServer.MAX_BODY)).status).isEqualTo(201)

            val sent = h.apple.calls.single().body.size
            assertThat(sent).isLessThanOrEqualTo(4096)
            assertThat(sent).describedAs("the message is not cut: 2936 characters of base64 are in it").isGreaterThan(2936)
        }
    }

    @Test
    fun `the TTL becomes the expiration, 12 hours at most, and 12 hours when it is missing, negative or text`() {
        Harness().use { h ->
            val cases = listOf("60" to 60L, "0" to 0L, null to 43_200L, "-5" to 43_200L, "abc" to 43_200L, "46800" to 43_200L, "99999999999999999999999" to 43_200L)
            cases.forEachIndexed { i, (ttl, seconds) ->
                assertThat(h.post(token = tok(i + 1), ttl = ttl).status).describedAs("TTL $ttl").isEqualTo(201)
                val expected = if (seconds == 0L) 0L else START.epochSecond + seconds
                assertThat(h.apple.calls[i].header("apns-expiration")).describedAs("TTL $ttl").isEqualTo(expected.toString())
            }
        }
    }

    @Test
    fun `the client asks Apple for HTTP2 and reuses its connection for the next call`() {
        Harness().use { h ->
            h.post(token = tok(1))
            h.post(token = tok(2))

            val (first, second) = h.apple.calls
            // Over plain http (tests only) the JDK client asks for h2c by an upgrade; with https it negotiates h2 itself.
            assertThat(first.header("upgrade")).isEqualTo("h2c")
            assertThat(second.remotePort).describedAs("one connection").isEqualTo(first.remotePort)
        }
    }

    @Test
    fun `a redirect of Apple is not followed and answers 503`() {
        Harness(respond = { Reply(302, headers = mapOf("Location" to "/elsewhere")) }).use { h ->
            assertThat(h.post().status).isEqualTo(503)

            assertThat(h.apple.calls.map { it.path }).containsExactly("/3/device/${tok(1)}")
        }
    }

    @Test
    fun `the health check is 200 while the key can sign and 503 when it can not`() {
        Harness().use { h -> assertThat(h.send("GET", "/health").status).isEqualTo(200) }
        Harness(signer = { throw java.security.SignatureException("no") }).use { h ->
            assertThat(h.send("GET", "/health").status).isEqualTo(503)
        }
    }
}
