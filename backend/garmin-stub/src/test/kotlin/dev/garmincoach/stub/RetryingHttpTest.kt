package dev.garmincoach.stub

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/**
 * The flake of `StubContractTest` (CI run 46629433460): a connection that dies before any response byte fails a POST, which the
 * JDK client never retries. [RetryingHttp] repeats it once; a connection that keeps dying is still a failure.
 */
class RetryingHttpTest {
    /** A server that closes the first [dropFirst] connections without a byte and answers 200 "ok" on the next. */
    private fun withServer(dropFirst: Int, block: (URI, AtomicInteger) -> Unit) {
        val accepted = AtomicInteger()
        ServerSocket(0, 0, InetAddress.getByName("127.0.0.1")).use { socket ->
            val thread = Thread {
                try {
                    while (true) {
                        val client = socket.accept()
                        if (accepted.incrementAndGet() <= dropFirst) {
                            client.close()
                        } else {
                            val request = client.getInputStream().bufferedReader()
                            do { val line = request.readLine() } while (!line.isNullOrEmpty()) // the request head ends at the blank line
                            client.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray())
                            client.close()
                        }
                    }
                } catch (_: IOException) {
                    // the socket was closed by the test
                }
            }.apply { isDaemon = true; start() }
            try {
                block(URI.create("http://127.0.0.1:${socket.localPort}/token"), accepted)
            } finally {
                socket.close()
                thread.join(2_000)
            }
        }
    }

    private fun post(uri: URI) = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).POST(HttpRequest.BodyPublishers.noBody()).build()

    @Test
    fun `a POST whose connection died before any byte is repeated once and answered`() {
        withServer(dropFirst = 1) { uri, accepted ->
            HttpClient.newHttpClient().use { http ->
                val reply = RetryingHttp(http).send(post(uri))

                assertThat(String(reply.body())).isEqualTo("ok")
                assertThat(accepted.get()).isEqualTo(2)
            }
        }
    }

    @Test
    fun `a connection that keeps dying is a failure after the one retry`() {
        withServer(dropFirst = 5) { uri, accepted ->
            HttpClient.newHttpClient().use { http ->
                assertThatThrownBy { RetryingHttp(http).send(post(uri)) }.isInstanceOf(IOException::class.java)
                assertThat(accepted.get()).isEqualTo(2)
            }
        }
    }
}
