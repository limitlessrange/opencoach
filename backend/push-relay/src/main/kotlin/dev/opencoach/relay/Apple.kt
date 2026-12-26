package dev.opencoach.relay

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.ByteBuffer
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutionException
import java.util.concurrent.Flow
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.function.LongSupplier

/** What Apple said, reduced to what the relay's answer depends on (ADR 0050 R5). */
internal sealed interface AppleAnswer {
    /** Apple's 200. */
    data object Accepted : AppleAnswer

    /** Any other answer of Apple's. [reason] is Apple's reason word, or `unknown`. */
    data class Refused(val status: Int, val reason: String) : AppleAnswer

    /** No answer within the time, a broken connection, an interrupted call. */
    data object NoAnswer : AppleAnswer
}

/** The time left for one request, from [nanoTime] (`System.nanoTime`, or a stand-in): never from the wall clock. */
internal class Deadline(private val nanoTime: LongSupplier, budget: Duration) {
    private val end = nanoTime.asLong + budget.toNanos()

    fun remainingNanos(): Long = (end - nanoTime.asLong).coerceAtLeast(0)
}

/** The call to Apple. Tests put a fake in its place; it must never throw for a failed call, only answer [AppleAnswer.NoAnswer]. */
internal fun interface AppleGateway {
    fun send(token: String, body: ByteArray, ttlSeconds: Long, deadline: Deadline): AppleAnswer
}

/**
 * The provider token (ADR 0050 R5): ES256 JWT with `kid`, `iss` and `iat`. One token is reused and made again after 40 minutes (Apple asks
 * for 20 to 60), and at once, one time per 20 minutes at most, after Apple's 403 `ExpiredProviderToken`. Many calls at one moment make one
 * new token: every method is synchronized.
 */
internal class ProviderTokens(
    private val keyId: String,
    private val teamId: String,
    private val clock: Clock,
    private val sign: (ByteArray) -> ByteArray,
) {
    init {
        // Both go into the JSON below without escaping; Settings only lets this form through.
        require(SAFE.matches(keyId) && SAFE.matches(teamId)) { "key id and team id must be letters and digits" }
    }

    private var token: String? = null
    private var madeAt: Instant = Instant.EPOCH
    private var lastForcedRenewal: Instant? = null

    @Synchronized
    fun current(): String {
        val now = clock.instant()
        val age = Duration.between(madeAt, now)
        token?.let { if (!age.isNegative && age < RENEW_AFTER) return it }
        return make(now)
    }

    /** Apple said `ExpiredProviderToken` for [used]. Renews unless [used] is already replaced or it was renewed this way in the last 20 minutes. */
    @Synchronized
    fun expired(used: String) {
        if (token != used) return
        val now = clock.instant()
        val last = lastForcedRenewal
        if (last != null && Duration.between(last, now) < FORCED_RENEWAL_SPACING) return
        lastForcedRenewal = now
        make(now)
    }

    /** True when the key can sign right now (`GET /health`). */
    fun canSign(): Boolean = try {
        current()
        true
    } catch (_: Exception) {
        false
    }

    private fun make(now: Instant): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"ES256","kid":"$keyId"}""".toByteArray(Charsets.US_ASCII))
        val claims = encoder.encodeToString("""{"iss":"$teamId","iat":${now.epochSecond}}""".toByteArray(Charsets.US_ASCII))
        val signature = sign("$header.$claims".toByteArray(Charsets.US_ASCII))
        return "$header.$claims.${encoder.encodeToString(signature)}".also {
            token = it
            madeAt = now
        }
    }

    companion object {
        val RENEW_AFTER: Duration = Duration.ofMinutes(40)
        val FORCED_RENEWAL_SPACING: Duration = Duration.ofMinutes(20)
        private val SAFE = Regex("[A-Za-z0-9]{1,32}")
    }
}

/** The Apple message of ADR 0050 R7. */
internal object ApnsMessage {
    /**
     * `aps` with the generic alert, and `e`: the Web Push body in base64. No JSON escaping is needed and none is done, by construction: the
     * fixed text has no character that JSON escapes, and standard base64 uses only letters, digits, `+`, `/` and `=`.
     * Largest case: 2200 bytes become 2936 characters, plus about 110 of JSON: far below Apple's 4096 (a test holds it).
     */
    fun json(body: ByteArray): ByteArray {
        val encoded = Base64.getEncoder().encodeToString(body)
        return """{"aps":{"alert":{"title":"OpenCoach","loc-key":"push.generic"},"sound":"default","mutable-content":1},"e":"$encoded"}"""
            .toByteArray(Charsets.US_ASCII)
    }
}

/**
 * The first [limit] bytes of an answer. The rest is read and dropped, never kept: cancelling the body instead (`BodyHandlers.limiting`) made the
 * whole call fail on the JDK's HTTP/1.1 client, and the status would be lost.
 */
private class FirstBytes(private val limit: Int) : HttpResponse.BodySubscriber<ByteArray> {
    private val result = CompletableFuture<ByteArray>()
    private val kept = ByteArrayOutputStream()

    override fun getBody(): CompletionStage<ByteArray> = result

    override fun onSubscribe(subscription: Flow.Subscription) = subscription.request(Long.MAX_VALUE)

    override fun onNext(item: List<ByteBuffer>) {
        for (buffer in item) {
            val take = minOf(buffer.remaining(), limit - kept.size())
            if (take > 0) kept.write(ByteArray(take).also(buffer::get))
            buffer.position(buffer.limit())
        }
    }

    override fun onError(throwable: Throwable) {
        result.completeExceptionally(throwable)
    }

    override fun onComplete() {
        result.complete(kept.toByteArray())
    }
}

/**
 * HTTP/2 to Apple, one client at a time (so one reused connection), no redirects. [origin] is `scheme://host[:port]` as [RelaySettings] made it.
 * The whole call, answer body included, ends at the request's [Deadline].
 *
 * Two things go beyond one call (ADR 0050 R5). A push that was never sent because the new connection had no free stream is tried again, within
 * the same deadline, after [retryPause]; nothing else is ever tried again. After [TIMEOUTS_BEFORE_NEW_CLIENT] timeouts in a row the client is
 * replaced by [newClient]'s next one, because a connection that died silently stays in the pool of the old one; the old one finishes the
 * calls that run on it ([HttpClient.shutdown], which does not wait).
 *
 * A call does not start with [minimumLeft] or less to go: Apple could take the push while the relay already says "try later", and it would come
 * twice. [say] gets one line at the first new try of a client and one at each replacement, so that a JDK that words its failure differently shows.
 */
internal class AppleClient(
    private val origin: String,
    private val topic: String,
    private val tokens: ProviderTokens,
    private val clock: Clock,
    private val newClient: () -> HttpClient = { newHttpClient() },
    private val retryPause: () -> Duration = { Duration.ofMillis(ThreadLocalRandom.current().nextLong(RETRY_PAUSE_MIN_MS, RETRY_PAUSE_MAX_MS + 1)) },
    private val minimumLeft: Duration = Duration.ZERO,
    private val say: (String) -> Unit = {},
) : AppleGateway {
    private val lock = Any()
    private var http: HttpClient = newClient()
    private var retrySaidFor: HttpClient? = null
    private var timeoutsInARow = 0

    /** How the one try ended. */
    private sealed interface Try {
        class Answered(val response: HttpResponse<ByteArray>) : Try

        /** The JDK could not give the request a stream: nothing went over the wire. */
        data object NothingSent : Try

        data object Failed : Try
    }

    override fun send(token: String, body: ByteArray, ttlSeconds: Long, deadline: Deadline): AppleAnswer {
        if (deadline.remainingNanos() <= minimumLeft.toNanos()) return AppleAnswer.NoAnswer
        val jwt = tokens.current()
        val expiration = (if (ttlSeconds == 0L) 0L else clock.instant().epochSecond + ttlSeconds).toString()
        val message = ApnsMessage.json(body)
        while (true) {
            val remaining = deadline.remainingNanos()
            if (remaining <= minimumLeft.toNanos()) return AppleAnswer.NoAnswer
            val request = HttpRequest.newBuilder(URI.create("$origin/3/device/$token"))
                .timeout(Duration.ofNanos(remaining))
                .header("authorization", "bearer $jwt")
                .header("apns-topic", topic)
                .header("apns-push-type", "alert")
                .header("apns-priority", "10")
                .header("apns-expiration", expiration)
                .POST(HttpRequest.BodyPublishers.ofByteArray(message))
                .build()
            val client = synchronized(lock) { http }
            when (val tried = attempt(client, request, remaining)) {
                is Try.Answered -> {
                    resetTimeouts(client)
                    return answerOf(tried.response, jwt)
                }
                Try.Failed -> return AppleAnswer.NoAnswer
                Try.NothingSent -> try {
                    sayRetry(client)
                    Thread.sleep(minOf(retryPause().toNanos(), deadline.remainingNanos()).let { Duration.ofNanos(it) })
                } catch (_: InterruptedException) {
                    return AppleAnswer.NoAnswer
                }
            }
        }
    }

    private fun sayRetry(client: HttpClient) {
        val first = synchronized(lock) { (retrySaidFor !== client).also { retrySaidFor = client } }
        if (first) say("the connection to Apple had no free stream: tried again (said once per client)")
    }

    private fun attempt(client: HttpClient, request: HttpRequest, remaining: Long): Try {
        // At most 1 KB of Apple's small JSON answer is read: the reason word is all that is used.
        val future = client.sendAsync(request, HttpResponse.BodyHandler { FirstBytes(MAX_ANSWER_BYTES) })
        return try {
            Try.Answered(future.get(remaining, TimeUnit.NANOSECONDS))
        } catch (_: TimeoutException) {
            future.cancel(true)
            timedOut(client)
            Try.Failed
        } catch (_: InterruptedException) {
            // The thread is the relay's own request thread and nothing above this reads its flag: leaving it set would only make the
            // answer to the sender fail. The call is given up.
            future.cancel(true)
            Try.Failed
        } catch (e: ExecutionException) {
            when {
                noStreamFree(e) -> Try.NothingSent
                causedBy(e) { it is HttpTimeoutException } -> {
                    timedOut(client)
                    Try.Failed
                }
                else -> Try.Failed
            }
        } catch (_: CancellationException) {
            Try.Failed
        }
    }

    private fun answerOf(response: HttpResponse<ByteArray>, jwt: String): AppleAnswer {
        val status = response.statusCode()
        if (status == STATUS_OK) return AppleAnswer.Accepted
        val reason = REASON.find(String(response.body(), Charsets.UTF_8))?.groupValues?.get(1) ?: "unknown"
        if (status == STATUS_FORBIDDEN && reason == "ExpiredProviderToken") tokens.expired(jwt)
        return AppleAnswer.Refused(status, reason)
    }

    private fun resetTimeouts(client: HttpClient) = synchronized(lock) {
        if (client === http) timeoutsInARow = 0
    }

    /** Counts a timeout of a call on [client]; at the third in a row the client is replaced (a timeout of an old client counts for nothing). */
    private fun timedOut(client: HttpClient) {
        val old = synchronized(lock) {
            if (client !== http) return
            timeoutsInARow++
            if (timeoutsInARow < TIMEOUTS_BEFORE_NEW_CLIENT) return
            timeoutsInARow = 0
            http.also { http = newClient() }
        }
        old.shutdown()
        say("$TIMEOUTS_BEFORE_NEW_CLIENT timeouts in a row: a new connection to Apple")
    }

    companion object {
        /** Apple's wait for a call that went wrong: nothing sent, so nothing can arrive twice. */
        private const val RETRY_PAUSE_MIN_MS = 50L
        private const val RETRY_PAUSE_MAX_MS = 200L
        internal const val TIMEOUTS_BEFORE_NEW_CLIENT = 3
        private const val MAX_ANSWER_BYTES = 1024
        private const val STATUS_OK = 200
        private const val STATUS_FORBIDDEN = 403
        private const val NO_STREAM_MESSAGE = "too many concurrent streams"
        private val REASON = Regex(""""reason"\s*:\s*"([A-Za-z]{1,64})"""")
        private val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(3)

        /**
         * Only the JDK's own `IOException("too many concurrent streams")` (Http2Connection.reserveStream0, JDK 25), which it throws before
         * anything is sent: a plain IOException with exactly that text, anywhere in the chain of causes. A subclass (a timeout, a broken
         * connection) or any other text is not it.
         */
        internal fun noStreamFree(failure: Throwable): Boolean = causedBy(failure) { it.javaClass == IOException::class.java && it.message == NO_STREAM_MESSAGE }

        private fun causedBy(failure: Throwable, test: (Throwable) -> Boolean): Boolean {
            var current: Throwable? = failure
            var depth = 0
            while (current != null && depth < MAX_CAUSE_DEPTH) {
                if (test(current)) return true
                current = current.cause
                depth++
            }
            return false
        }

        private const val MAX_CAUSE_DEPTH = 8

        fun newHttpClient(): HttpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_2)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(CONNECT_TIMEOUT)
            .build()
    }
}
