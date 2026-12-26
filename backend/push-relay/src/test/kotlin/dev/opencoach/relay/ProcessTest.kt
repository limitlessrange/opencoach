package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The relay as the image runs it: its own JVM, started through `main`, with the environment as its only input. */
class RelayProcess(env: Map<String, String>) : AutoCloseable {
    val output = CopyOnWriteArrayList<String>()
    private val process: Process = ProcessBuilder(
        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
        "-Xmx128m", "-XX:TieredStopAtLevel=1", "-cp", System.getProperty("java.class.path"), "dev.opencoach.relay.MainKt",
    ).redirectErrorStream(true).apply {
        environment().clear()
        environment().putAll(env)
    }.start()

    init {
        Thread {
            // At most 200 lines are kept, each cut at 500 characters: the output of a child can not grow the test's memory.
            process.inputStream.bufferedReader().forEachLine { if (output.size < 200) output += it.take(500) }
        }.apply { isDaemon = true }.start()
    }

    /** The port of the "listening on" line, or null when there is none within [seconds]. */
    fun awaitPort(seconds: Long = 20): Int? {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (System.nanoTime() < end && process.isAlive) {
            output.firstNotNullOfOrNull { Regex("listening on 127\\.0\\.0\\.1:(\\d+)").find(it)?.groupValues?.get(1)?.toInt() }?.let { return it }
            Thread.sleep(20)
        }
        return output.firstNotNullOfOrNull { Regex("listening on 127\\.0\\.0\\.1:(\\d+)").find(it)?.groupValues?.get(1)?.toInt() }
    }

    /** SIGTERM, as `docker stop` sends it. */
    fun terminate() {
        process.destroy()
    }

    fun exitCode(seconds: Long): Int? = if (process.waitFor(seconds, TimeUnit.SECONDS)) process.exitValue() else null

    override fun close() {
        if (process.isAlive) process.destroyForcibly()
        process.waitFor(5, TimeUnit.SECONDS)
    }
}

@org.junit.jupiter.api.Timeout(90)
class ProcessTest {
    @TempDir
    lateinit var dir: Path

    private fun env(apple: String = "http://127.0.0.1:9", extra: Map<String, String> = emptyMap(), key: TestKey = TestKey(dir)) = mapOf(
        "RELAY_APNS_KEY_FILE" to key.file.toString(),
        "RELAY_APNS_KEY_ID" to KEY_ID,
        "RELAY_APNS_TEAM_ID" to TEAM_ID,
        "RELAY_APNS_TOPIC" to TOPIC,
        "RELAY_APNS_HOST" to apple,
        "RELAY_PORT" to "0",
    ) + extra

    @Test
    fun `a missing setting ends the process with exit code 2 and one line that names it and holds no value`() {
        val secretKeyId = "SECRETKEYID99"
        RelayProcess(env(extra = mapOf("RELAY_APNS_KEY_ID" to secretKeyId, "RELAY_APNS_TOPIC" to "")).minus("RELAY_APNS_TEAM_ID")).use { p ->
            assertThat(p.exitCode(20)).isEqualTo(2)

            assertThat(p.output).hasSize(1)
            assertThat(p.output.single()).isEqualTo("push-relay: RELAY_APNS_TEAM_ID is not set")
        }
    }

    @Test
    fun `a file that is no key ends the process with exit code 2, naming the setting and none of the file`() {
        val file = dir.resolve("notakey.p8")
        java.nio.file.Files.writeString(file, "FILECONTENTMARKER")
        RelayProcess(env(extra = mapOf("RELAY_APNS_KEY_FILE" to file.toString()))).use { p ->
            assertThat(p.exitCode(20)).isEqualTo(2)

            assertThat(p.output.single()).startsWith("push-relay: RELAY_APNS_KEY_FILE ").doesNotContain("FILECONTENTMARKER").doesNotContain(file.toString())
        }
    }

    @Test
    fun `SIGTERM stops the relay within 10 seconds and a running request still gets its answer`() {
        FakeApple { Reply(200, delayMillis = 1_500) }.use { apple ->
            RelayProcess(env(apple.origin)).use { p ->
                val port = p.awaitPort()
                assertThat(port).describedAs("the relay's output: ${p.output}").isNotNull()
                val pool = Executors.newVirtualThreadPerTaskExecutor()
                val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/v1/push/${tok(1)}"))
                    .header("Content-Encoding", "aes128gcm")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(bodyOf(200))).build()
                val answer = pool.submit<Int> {
                    HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build().send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
                }
                awaitTrue { apple.calls.isNotEmpty() }
                val sentAt = System.nanoTime()

                p.terminate()

                assertThat(answer.get(10, TimeUnit.SECONDS)).describedAs("the request that was running").isEqualTo(201)
                assertThat(p.exitCode(10)).describedAs("143 = ended by SIGTERM, 0 = ended by its own hook").isIn(0, 143)
                assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - sentAt)).isLessThan(10)
                pool.shutdownNow()
            }
        }
    }

    @Test
    fun `a sender that is slow with its headers or its body is cut off after about 3 seconds`() {
        RelayProcess(env()).use { p ->
            val port = p.awaitPort()
            assertThat(port).describedAs("the relay's output: ${p.output}").isNotNull()
            val pool = Executors.newVirtualThreadPerTaskExecutor()
            fun secondsUntilClosed(head: String): Long {
                Socket("127.0.0.1", port!!).use { socket ->
                    socket.soTimeout = 25_000
                    socket.getOutputStream().write(head.toByteArray())
                    socket.getOutputStream().flush()
                    val started = System.nanoTime()
                    try {
                        socket.getInputStream().read() // -1 when the relay closes the connection; a byte would be an answer
                    } catch (_: SocketTimeoutException) {
                        return Long.MAX_VALUE
                    } catch (_: java.io.IOException) {
                        // a reset is also a close
                    }
                    return TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)
                }
            }
            val path = "/v1/push/${tok(1)}"
            val slowHeaders = pool.submit<Long> { secondsUntilClosed("POST $path HTTP/1.1\r\nHost: relay\r\nContent-Enc") }
            val slowBody = pool.submit<Long> {
                secondsUntilClosed("POST $path HTTP/1.1\r\nHost: relay\r\nContent-Encoding: aes128gcm\r\nContent-Length: 500\r\n\r\n0123456789")
            }

            // maxReqTime is 3 seconds, and the JDK's timer ticks once a second: 3 to 5 seconds (the 7 seconds of the answer must have room after it).
            assertThat(slowHeaders.get()).describedAs("seconds until the relay closed a connection with half a request").isBetween(2, 6)
            assertThat(slowBody.get()).describedAs("seconds until the relay closed a connection with half a body").isBetween(2, 6)
            pool.shutdownNow()
        }
    }

    @Test
    fun `a request head of 20 KB is refused and one of 10 KB is not, the JDK's limit set to 16 KB at start`() {
        RelayProcess(env()).use { p ->
            val port = p.awaitPort()
            assertThat(port).describedAs("the relay's output: ${p.output}").isNotNull()
            // The JDK refuses a head over its limit by closing the connection: a reset or an end without a status line.
            fun statusOf(headerBytes: Int): String = try {
                openSocket(requireNotNull(port)).use { it.exchange(rawRequest("GET", "/health", headers = listOf("X-Pad: " + "a".repeat(headerBytes)), encoding = null)) }
            } catch (_: java.net.SocketException) {
                "(reset)"
            }

            assertThat(statusOf(10_000)).startsWith("HTTP/1.1 200")
            assertThat(statusOf(20_000)).describedAs("no 200 for a head over the limit").doesNotStartWith("HTTP/1.1 200")
        }
    }

    @Test
    fun `the server closes a connection over 500 open ones at once`() {
        RelayProcess(env()).use { p ->
            val port = p.awaitPort()
            assertThat(port).describedAs("the relay's output: ${p.output}").isNotNull()
            val sockets = ArrayList<Socket>()
            try {
                repeat(540) {
                    sockets += openSocket(requireNotNull(port), timeoutMillis = 10)
                    if (it % 50 == 49) Thread.sleep(100) // the accept loop and the backlog get time
                }
                Thread.sleep(1_000)

                val closed = sockets.count { socket ->
                    try {
                        // 1 ms each: the count ends well before the JDK's 10-second tick, which closes connections that said nothing.
                        socket.soTimeout = 1
                        socket.getInputStream().read() == -1
                    } catch (_: SocketTimeoutException) {
                        false // still open: nothing to read
                    } catch (_: java.io.IOException) {
                        true
                    }
                }

                assertThat(closed).describedAs("of 540 connections, those over 500 are closed by the server").isBetween(30, 40)
            } finally {
                sockets.forEach(Socket::close)
            }
        }
    }

    @Test
    fun `the image holds the JVM to half of the memory`() {
        val dockerfile = java.nio.file.Files.readString(Path.of("Dockerfile"))

        assertThat(dockerfile).contains("-XX:MaxRAMPercentage=50").doesNotContain("MaxRAMPercentage=75")
    }
}
