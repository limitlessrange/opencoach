package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

/** ADR 0050 R1: the paths match the whole text of the request target, as the sender wrote it; the JDK's URI parts would hide a prefix or a fragment. */
@org.junit.jupiter.api.Timeout(60)
class RequestTargetTest {
    private val token = "a".repeat(64)

    @TestFactory
    fun `a target the URI would read as another path is refused and Apple is not called`(): List<DynamicTest> = listOf(
        "POST" to "//x/v1/push/$token",
        "POST" to "//v1/push/$token",
        "POST" to "/v1/push/$token#x",
        "POST" to "/v1/push/$token#",
        "GET" to "//health",
        "GET" to "//x/health",
        "GET" to "/health#x",
        "GET" to "/health#",
    ).map { (method, target) ->
        dynamicTest("$method ${target.replace(token, "<token>")}") {
            Harness().use { h ->
                val status = openSocket(h.relay.port).use { it.exchange(rawRequest(method, target, contentLength = if (method == "POST") 200 else null), if (method == "POST") bodyOf(200) else ByteArray(0)) }

                // A newer JDK (25.0.5, not 25.0.2) answers `//..` itself with 400, before the relay sees it (R1: its own refusals are let be).
                val refusals = if (target.startsWith("//")) listOf("HTTP/1.1 404", "HTTP/1.1 400") else listOf("HTTP/1.1 404")
                assertThat(refusals).anySatisfy { assertThat(status).startsWith(it) }
                assertThat(h.apple.calls).isEmpty()
            }
        }
    }

    @Test
    fun `the plain targets still work through the same raw request`() {
        Harness().use { h ->
            val push = openSocket(h.relay.port).use { it.exchange(rawRequest("POST", "/v1/push/$token", contentLength = 200), bodyOf(200)) }
            val health = openSocket(h.relay.port).use { it.exchange(rawRequest("GET", "/health", encoding = null)) }

            assertThat(push).startsWith("HTTP/1.1 201")
            assertThat(health).startsWith("HTTP/1.1 200")
        }
    }
}
