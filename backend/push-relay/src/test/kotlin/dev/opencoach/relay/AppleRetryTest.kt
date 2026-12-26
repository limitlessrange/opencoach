package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.Authenticator
import java.net.CookieHandler
import java.net.ConnectException
import java.net.ProxySelector
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpHeaders
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSession

/** A reply of the stand-in client: a status and a body. */
private class StandInResponse(private val status: Int, private val text: String = "") : HttpResponse<ByteArray> {
    override fun statusCode() = status

    override fun request(): HttpRequest = throw UnsupportedOperationException()

    override fun previousResponse(): Optional<HttpResponse<ByteArray>> = Optional.empty()

    override fun headers(): HttpHeaders = HttpHeaders.of(emptyMap()) { _, _ -> true }

    override fun body(): ByteArray = text.toByteArray()

    override fun sslSession(): Optional<SSLSession> = Optional.empty()

    override fun uri(): URI = URI.create("http://127.0.0.1/")

    override fun version(): HttpClient.Version = HttpClient.Version.HTTP_2
}

/** An [HttpClient] that answers from [script] (given the number of the call, from 1) and counts its calls and its shutdowns. Nothing leaves the process. */
private class StandInClient(private val script: (Int) -> CompletableFuture<HttpResponse<ByteArray>>) : HttpClient() {
    val calls = AtomicInteger()
    val shutdowns = AtomicInteger()
    val shutdownsNow = AtomicInteger()

    override fun cookieHandler(): Optional<CookieHandler> = Optional.empty()

    override fun connectTimeout(): Optional<Duration> = Optional.empty()

    override fun followRedirects(): Redirect = Redirect.NEVER

    override fun proxy(): Optional<ProxySelector> = Optional.empty()

    override fun sslContext(): SSLContext = SSLContext.getDefault()

    override fun sslParameters(): SSLParameters = SSLParameters()

    override fun authenticator(): Optional<Authenticator> = Optional.empty()

    override fun version(): Version = Version.HTTP_2

    override fun executor(): Optional<Executor> = Optional.empty()

    override fun <T> send(request: HttpRequest, responseBodyHandler: HttpResponse.BodyHandler<T>): HttpResponse<T> = throw UnsupportedOperationException()

    @Suppress("UNCHECKED_CAST")
    override fun <T> sendAsync(request: HttpRequest, responseBodyHandler: HttpResponse.BodyHandler<T>): CompletableFuture<HttpResponse<T>> =
        script(calls.incrementAndGet()) as CompletableFuture<HttpResponse<T>>

    override fun <T> sendAsync(
        request: HttpRequest,
        responseBodyHandler: HttpResponse.BodyHandler<T>,
        pushPromiseHandler: HttpResponse.PushPromiseHandler<T>?,
    ): CompletableFuture<HttpResponse<T>> = sendAsync(request, responseBodyHandler)

    override fun shutdown() {
        shutdowns.incrementAndGet()
    }

    override fun shutdownNow() {
        shutdownsNow.incrementAndGet()
    }
}

private fun answer(status: Int, text: String = ""): CompletableFuture<HttpResponse<ByteArray>> = CompletableFuture.completedFuture(StandInResponse(status, text))

private fun failure(error: Throwable): CompletableFuture<HttpResponse<ByteArray>> = CompletableFuture.failedFuture(error)

private fun never(): CompletableFuture<HttpResponse<ByteArray>> = CompletableFuture()

/**
 * ADR 0050 R5: one kind of failure is tried again by the relay (a push that was never sent because the connection had no free stream), nothing else
 * is; and after 3 timeouts in a row the client is replaced.
 */
@org.junit.jupiter.api.Timeout(60)
class AppleRetryTest {
    private val noStream = "too many concurrent streams"

    private fun deadline(millis: Long = 7_000) = Deadline({ System.nanoTime() }, Duration.ofMillis(millis))

    private fun tokens() = ProviderTokens(KEY_ID, TEAM_ID, MutableClock()) { ByteArray(64) }

    private fun apple(
        clients: MutableList<StandInClient>,
        pause: Duration = Duration.ofMillis(5),
        minimumLeft: Duration = Duration.ZERO,
        said: MutableList<String> = mutableListOf(),
        script: (Int) -> CompletableFuture<HttpResponse<ByteArray>>,
    ): AppleClient {
        val total = AtomicInteger() // the calls are numbered over all the clients that are made
        return AppleClient(
            "http://127.0.0.1:9", TOPIC, tokens(), MutableClock(),
            newClient = { StandInClient { script(total.incrementAndGet()) }.also(clients::add) }, retryPause = { pause },
            minimumLeft = minimumLeft, say = { said += it },
        )
    }

    @Test
    fun `no call starts with too little time left, not the first one and not a new try`() {
        val clients = mutableListOf<StandInClient>()
        val first = apple(clients, minimumLeft = Duration.ofMillis(500)) { answer(200) }
        assertThat(send(first, millis = 400)).isEqualTo(AppleAnswer.NoAnswer)
        assertThat(clients.single().calls.get()).describedAs("Apple was not called").isEqualTo(0)

        clients.clear()
        val again = apple(clients, pause = Duration.ofMillis(300), minimumLeft = Duration.ofMillis(500)) { n -> if (n == 1) failure(IOException(noStream)) else answer(200) }
        assertThat(send(again, millis = 700)).isEqualTo(AppleAnswer.NoAnswer)
        assertThat(clients.single().calls.get()).describedAs("no new try in the last half second").isEqualTo(1)
    }

    @Test
    fun `a new try is said once per client and a replaced client is said, without a token`() {
        val clients = mutableListOf<StandInClient>()
        val said = mutableListOf<String>()
        val client = apple(clients, said = said) { n -> if (n <= 3) failure(IOException(noStream)) else if (n <= 6) never() else answer(200) }

        repeat(3) { send(client, millis = 200) }
        assertThat(send(client)).isEqualTo(AppleAnswer.Accepted)

        assertThat(said).containsExactly(
            "the connection to Apple had no free stream: tried again (said once per client)",
            "3 timeouts in a row: a new connection to Apple",
        )
    }

    private fun send(client: AppleClient, millis: Long = 7_000) = client.send(tok(1), bodyOf(200), 60, deadline(millis))

    @Test
    fun `a push that found no free stream is tried again after a short wait and then accepted`() {
        val clients = mutableListOf<StandInClient>()
        val client = apple(clients) { n -> if (n == 1) failure(IOException(noStream)) else answer(200) }

        assertThat(send(client)).isEqualTo(AppleAnswer.Accepted)

        assertThat(clients.single().calls.get()).isEqualTo(2)
    }

    @Test
    fun `the no-stream failure is also found when the future wraps it`() {
        val clients = mutableListOf<StandInClient>()
        val client = apple(clients) { n -> if (n == 1) failure(CompletionException(IOException(noStream))) else answer(200) }

        assertThat(send(client)).isEqualTo(AppleAnswer.Accepted)
        assertThat(clients.single().calls.get()).isEqualTo(2)
    }

    @Test
    fun `any other failure is called exactly once and is no answer`() {
        val failures = listOf(
            IOException("connection reset by peer"),
            IOException("too many concurrent streams, really"), // another text
            ConnectException(noStream), // the same text, another kind of failure
            HttpTimeoutException("request timed out"),
            IllegalStateException(noStream),
        )
        for (error in failures) {
            val clients = mutableListOf<StandInClient>()
            val client = apple(clients) { failure(error) }

            assertThat(send(client)).describedAs(error.toString()).isEqualTo(AppleAnswer.NoAnswer)

            assertThat(clients.single().calls.get()).describedAs("calls for $error").isEqualTo(1)
        }
    }

    @Test
    fun `a call that gets no answer in time is not tried again`() {
        val clients = mutableListOf<StandInClient>()
        val client = apple(clients) { never() }

        assertThat(send(client, millis = 300)).isEqualTo(AppleAnswer.NoAnswer)

        assertThat(clients.single().calls.get()).isEqualTo(1)
    }

    @Test
    fun `the tries stay inside the one deadline`() {
        val clients = mutableListOf<StandInClient>()
        val client = apple(clients, pause = Duration.ofMillis(60)) { failure(IOException(noStream)) }

        val started = System.nanoTime()
        val result = send(client, millis = 500)
        val millis = Duration.ofNanos(System.nanoTime() - started).toMillis()

        assertThat(result).isEqualTo(AppleAnswer.NoAnswer)
        assertThat(millis).describedAs("it kept trying until the deadline, and not past it").isBetween(450L, 800L)
        assertThat(clients.single().calls.get()).isGreaterThan(2)
    }

    @Test
    fun `the wait before a new try is 50 to 200 milliseconds, with spread, by default`() {
        val clients = mutableListOf<StandInClient>()
        val plain = AppleClient("http://127.0.0.1:9", TOPIC, tokens(), MutableClock(), newClient = { StandInClient { n -> if (n < 6) failure(IOException(noStream)) else answer(200) }.also(clients::add) })

        val started = System.nanoTime()
        assertThat(send(plain)).isEqualTo(AppleAnswer.Accepted)
        val millis = Duration.ofNanos(System.nanoTime() - started).toMillis()

        assertThat(clients.single().calls.get()).isEqualTo(6)
        assertThat(millis).describedAs("5 waits of 50 to 200 ms").isBetween(250L, 1_300L)
    }

    @Test
    fun `after 3 timeouts in a row the client is replaced, the old one is shut down gently, and the new one is used`() {
        val clients = mutableListOf<StandInClient>()
        val client = apple(clients) { n -> if (n <= 3) never() else answer(200) }

        repeat(3) { assertThat(send(client, millis = 100)).isEqualTo(AppleAnswer.NoAnswer) }

        assertThat(clients).describedAs("a second client was made at the third timeout").hasSize(2)
        assertThat(clients[0].shutdowns.get()).isEqualTo(1)
        assertThat(clients[0].shutdownsNow.get()).describedAs("running calls of the old client are let finish").isEqualTo(0)
        assertThat(send(client)).isEqualTo(AppleAnswer.Accepted)
        assertThat(clients[1].calls.get()).describedAs("the next call went over the new client").isEqualTo(1)
        assertThat(clients[0].calls.get()).isEqualTo(3)
    }

    @Test
    fun `an answer of any status resets the count of timeouts`() {
        val clients = mutableListOf<StandInClient>()
        val client = apple(clients) { n -> if (n == 3) answer(503, """{"reason":"ServiceUnavailable"}""") else never() }

        repeat(2) { send(client, millis = 100) }
        assertThat(send(client, millis = 100)).isEqualTo(AppleAnswer.Refused(503, "ServiceUnavailable"))
        repeat(2) { send(client, millis = 100) }

        assertThat(clients).describedAs("2 + answer + 2 timeouts is never 3 in a row").hasSize(1)
    }
}
