package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import java.net.Socket

/** ADR 0050 R1: the paths, the encoding and the size of a request; a request refused here never reaches Apple. */
@org.junit.jupiter.api.Timeout(60)
class RequestChecksTest {
    private val hex64 = "a".repeat(64)

    @TestFactory
    fun `bad paths and methods are 404 and Apple is not called`(): List<DynamicTest> = listOf(
        "POST" to "/v1/push/${"A".repeat(64)}",
        "POST" to "/v1/push/${"a".repeat(63)}",
        "POST" to "/v1/push/${"a".repeat(201)}",
        "POST" to "/v1/push/$hex64/",
        "POST" to "/v1/push/%61${"a".repeat(63)}",
        "POST" to "/v1/push/${"a".repeat(63)}%2F",
        "POST" to "/v1/push/$hex64?x=1",
        "POST" to "/v1/push/${"g".repeat(64)}",
        "POST" to "/v1/push/",
        "POST" to "/v1/push",
        "POST" to "/v2/push/$hex64",
        "POST" to "/V1/push/$hex64",
        "POST" to "/health",
        "POST" to "/",
        "GET" to "/v1/push/$hex64",
        "PUT" to "/v1/push/$hex64",
        "DELETE" to "/v1/push/$hex64",
        "HEAD" to "/health",
        "GET" to "/health/",
        "GET" to "/health?x",
        "GET" to "/3/device/$hex64",
    ).map { (method, path) ->
        dynamicTest("$method ${path.replace(Regex("a{20,}"), "a*${path.count { it == 'a' }}")}") {
            Harness().use { h ->
                val answer = h.send(method, path, bodyOf(200), ttl = "60", encoding = "aes128gcm")

                assertThat(answer.status).isEqualTo(404)
                assertThat(h.apple.calls).isEmpty()
            }
        }
    }

    @Test
    fun `a bare question mark after the token is a query too, 404 (the JDK client would drop it, so a raw request is sent)`() {
        Harness().use { h ->
            Socket("127.0.0.1", h.relay.port).use { socket ->
                socket.soTimeout = 10_000
                socket.getOutputStream().write("POST /v1/push/$hex64? HTTP/1.1\r\nHost: relay\r\nContent-Encoding: aes128gcm\r\nContent-Length: 0\r\n\r\n".toByteArray())
                socket.getOutputStream().flush()

                assertThat(socket.getInputStream().bufferedReader().readLine()).startsWith("HTTP/1.1 404")
                assertThat(h.apple.calls).isEmpty()
            }
        }
    }

    @Test
    fun `63 and 201 characters are refused and 64 and 200 are accepted`() {
        Harness().use { h ->
            assertThat(h.post(path = "/v1/push/${"a".repeat(64)}").status).isEqualTo(201)
            assertThat(h.post(path = "/v1/push/${"b".repeat(200)}").status).isEqualTo(201)
            assertThat(h.post(path = "/v1/push/${"c".repeat(63)}").status).isEqualTo(404)
            assertThat(h.post(path = "/v1/push/${"d".repeat(201)}").status).isEqualTo(404)
        }
    }

    @Test
    fun `a body of 103 bytes is 400 and 104 passes, 2200 passes and 2201 is 413`() {
        Harness().use { h ->
            assertThat(h.post(token = tok(1), body = bodyOf(103)).status).isEqualTo(400)
            assertThat(h.post(token = tok(2), body = bodyOf(104)).status).isEqualTo(201)
            assertThat(h.post(token = tok(3), body = bodyOf(2200)).status).isEqualTo(201)
            assertThat(h.post(token = tok(4), body = bodyOf(2201)).status).isEqualTo(413)
            assertThat(h.post(token = tok(5), body = bodyOf(0)).status).isEqualTo(400)
            assertThat(h.apple.calls).hasSize(2)
        }
    }

    @Test
    fun `a missing, wrong or doubled Content-Encoding is 400`() {
        Harness().use { h ->
            assertThat(h.post(token = tok(1), encoding = null).status).isEqualTo(400)
            assertThat(h.post(token = tok(2), encoding = "gzip").status).isEqualTo(400)
            assertThat(h.post(token = tok(3), encoding = "aesgcm").status).isEqualTo(400)
            assertThat(h.post(token = tok(4), encoding = "aes128gcm, gzip").status).isEqualTo(400)
            assertThat(h.post(token = tok(5), encoding = "AES128GCM").status).isEqualTo(201)
            assertThat(h.apple.calls).hasSize(1)
        }
    }

    @Test
    fun `a chunked body that never ends is 413 after 2201 bytes and the rest is never read`() {
        Harness().use { h ->
            Socket("127.0.0.1", h.relay.port).use { socket ->
                socket.soTimeout = 10_000
                val out = socket.getOutputStream()
                out.write(
                    ("POST /v1/push/$hex64 HTTP/1.1\r\nHost: relay\r\nContent-Encoding: aes128gcm\r\nTransfer-Encoding: chunked\r\n\r\n").toByteArray(),
                )
                // 3 chunks of 1000 bytes, and never the last chunk (size 0): the sender goes on forever.
                repeat(3) {
                    out.write("3e8\r\n".toByteArray())
                    out.write(bodyOf(1000))
                    out.write("\r\n".toByteArray())
                }
                out.flush()

                val statusLine = socket.getInputStream().bufferedReader().readLine()

                assertThat(statusLine).startsWith("HTTP/1.1 413")
                assertThat(h.apple.calls).isEmpty()
            }
        }
    }

    @Test
    fun `a declared length over 2200 is 413 without reading the body`() {
        Harness().use { h ->
            Socket("127.0.0.1", h.relay.port).use { socket ->
                socket.soTimeout = 10_000
                socket.getOutputStream().write(
                    ("POST /v1/push/$hex64 HTTP/1.1\r\nHost: relay\r\nContent-Encoding: aes128gcm\r\nContent-Length: 4000000000\r\n\r\n").toByteArray(),
                )
                socket.getOutputStream().flush()

                assertThat(socket.getInputStream().bufferedReader().readLine()).startsWith("HTTP/1.1 413")
                assertThat(h.apple.calls).isEmpty()
            }
        }
    }

    @Test
    fun `no answer of the relay has a body, so none names a reason`() {
        Harness(respond = { Reply(400, """{"reason":"BadDeviceToken"}""") }).use { h ->
            // Harness.send checks that the body of every answer is empty.
            assertThat(h.post(token = tok(1)).status).isEqualTo(503)
            assertThat(h.post(token = tok(2), body = bodyOf(10)).status).isEqualTo(400)
            assertThat(h.post(token = tok(3), body = bodyOf(3000)).status).isEqualTo(413)
            assertThat(h.send("GET", "/nothing").status).isEqualTo(404)
        }
    }
}
