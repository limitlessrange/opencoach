package dev.opencoach.relay

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.function.LongSupplier

/** One line per call: `<instant> <LEVEL> <text>`. The text never holds a token, a key, a body or an address (ADR 0050 R2). */
internal class RelayLog(private val clock: Clock, private val sink: (String) -> Unit = ::println) {
    fun info(text: String) = sink("${clock.instant()} INFO $text")

    fun warn(text: String) = sink("${clock.instant()} WARN $text")
}

/** The numbers of ADR 0050 that tests may narrow; the defaults are the contract. */
internal data class RelayOptions(
    val maxRequestsAtOnce: Int = 200,
    val callsToApple: Int = 20,
    val placeWait: Duration = Duration.ofSeconds(3),
    val answerWithin: Duration = Duration.ofSeconds(7),
    val nanoTime: LongSupplier = LongSupplier(System::nanoTime),
    val reportEvery: Duration = Duration.ofMinutes(1),
)

/**
 * `POST /v1/push/{token}` and `GET /health` (ADR 0050 R1 to R5). The answer to the sender holds a status and nothing else.
 *
 * Order of the checks: path and method (404); encoding and declared size (400/413); the sender's limits (429), before the body is read; the body's
 * size (400/413); time left of the answer's 7 seconds, counted from the first line of [handle] (503); the token's and the totals' room (429);
 * a place among the calls to Apple, waiting up to [RelayOptions.placeWait] (429); the sender's refused room and the token's, recorded (429); then
 * the call. A request refused by a check never reaches Apple.
 */
internal class RelayServer(
    bind: String,
    port: Int,
    private val apple: AppleGateway,
    private val canSign: () -> Boolean,
    private val limits: Limits,
    private val clock: Clock,
    private val log: RelayLog,
    private val clientAddressHeader: String? = null,
    private val options: RelayOptions = RelayOptions(),
) : AutoCloseable {
    private val server: HttpServer = HttpServer.create(InetSocketAddress(bind, port), 0)
    private val executor: ExecutorService = Executors.newVirtualThreadPerTaskExecutor()
    private val requestsAtOnce = Semaphore(options.maxRequestsAtOnce)
    private val places = Semaphore(options.callsToApple, true) // fair: first come, first served (R3)
    private val outcomes = Outcomes()
    private val warnings = HashMap<String, Long>()
    private val reporter: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "relay-outcomes").apply { isDaemon = true } }

    init {
        // A full total is the relay's own news: one WARN a minute per kind, with the kind only (no token, no address).
        limits.onTotalFull = { kind -> warn("full-$kind", "the hour's room for $kind tokens is used up: 429 until it frees") }
    }

    val port: Int get() = server.address.port

    /** How many requests are being handled now (the cap is [RelayOptions.maxRequestsAtOnce]). */
    val requestsRunning: Int get() = options.maxRequestsAtOnce - requestsAtOnce.availablePermits()

    fun start(): RelayServer {
        server.executor = executor
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
        val every = options.reportEvery.toMillis().coerceAtLeast(1)
        reporter.scheduleAtFixedRate({ reportOutcomes() }, every, every, TimeUnit.MILLISECONDS)
        return this
    }

    /** Stops listening, lets running requests finish for up to [delaySeconds], then ends. */
    fun stop(delaySeconds: Int) {
        reporter.shutdownNow()
        server.stop(delaySeconds)
        executor.shutdownNow()
        reportOutcomes()
    }

    override fun close() = stop(0)

    /** Writes the count per outcome since the last report, when there is one. */
    fun reportOutcomes() {
        val counts = outcomes.drain()
        if (counts.isNotEmpty()) log.info("outcomes " + counts.entries.joinToString(" ") { "${it.key}=${it.value}" })
    }

    private fun handle(exchange: HttpExchange) {
        // One clock for the whole answer: it starts here, with the headers in, so the body and the waiting are inside the 7 seconds (R5).
        val deadline = Deadline(options.nanoTime, options.answerWithin)
        val status = try {
            if (requestsAtOnce.tryAcquire()) {
                try {
                    route(exchange, deadline)
                } finally {
                    requestsAtOnce.release()
                }
            } else {
                outcomes.count("busy")
                SERVICE_UNAVAILABLE
            }
        } catch (e: Throwable) {
            // Whatever it was, the server goes on. The class name only: a message could hold a token or a body.
            outcomes.count("error")
            warn("unexpected-${e.javaClass.name}", "unexpected exception ${e.javaClass.name}")
            SERVICE_UNAVAILABLE
        }
        try {
            exchange.sendResponseHeaders(status, -1)
        } catch (_: IOException) {
            // The sender is gone.
        } finally {
            exchange.close()
        }
    }

    private fun route(exchange: HttpExchange, deadline: Deadline): Int {
        // The whole text of the request target, as the sender wrote it. The URI's own parts would hide things: `//x/v1/push/..` reads as a host
        // `x` and a path, `#x` as a fragment, a bare `?` as no query.
        val target = exchange.requestURI.toString()
        if (exchange.requestMethod == "GET" && target == HEALTH_PATH) return if (canSign()) OK else SERVICE_UNAVAILABLE
        val token = if (exchange.requestMethod == "POST") PUSH_PATH.matchEntire(target)?.groupValues?.get(1) else null
        return if (token == null) notFound() else push(exchange, token, deadline)
    }

    private fun notFound(): Int {
        outcomes.count("not-found")
        return NOT_FOUND
    }

    private fun push(exchange: HttpExchange, token: String, deadline: Deadline): Int {
        val encodings = exchange.requestHeaders["Content-Encoding"]
        if (encodings == null || encodings.size != 1 || !encodings[0].trim().equals("aes128gcm", ignoreCase = true)) return refused("bad-request", BAD_REQUEST)
        val declared = exchange.requestHeaders.getFirst("Content-Length")?.trim()?.toLongOrNull()
        if (declared != null && declared > MAX_BODY) return refused("too-large", PAYLOAD_TOO_LARGE)
        if (declared != null && declared < MIN_BODY) return refused("bad-request", BAD_REQUEST)
        // The sender is counted BEFORE the body is read (R3): a sender with slow bodies can hold no more than its 120 an hour of the request threads.
        val sender = senderOf(exchange)
        if (!limits.admitSender(sender)) return refused("limit-sender", TOO_MANY_REQUESTS)
        // Never more than MAX_BODY + 1 bytes are read, however long the sender goes on (a chunked body has no declared length).
        val body = try {
            exchange.requestBody.readNBytes(MAX_BODY + 1)
        } catch (_: IOException) {
            // The sender's connection broke or was cut off (maxReqTime): its fault, counted and not a warning.
            return refused("body-failed", BAD_REQUEST)
        }
        if (body.size > MAX_BODY) return refused("too-large", PAYLOAD_TOO_LARGE)
        if (body.size < MIN_BODY) return refused("bad-request", BAD_REQUEST)
        val ttl = ttlSeconds(exchange.requestHeaders.getFirst("TTL"))
        // A body that came so late that nothing is left of the 7 seconds: no commit, no call to Apple.
        if (deadline.remainingNanos() <= 0) return refused("too-slow", SERVICE_UNAVAILABLE)

        if (!limits.hasRoom(token, sender)) return refused("limit-token", TOO_MANY_REQUESTS)
        val wait = minOf(options.placeWait.toNanos(), deadline.remainingNanos())
        if (!places.tryAcquire(wait, TimeUnit.NANOSECONDS)) return refused("limit-places", TOO_MANY_REQUESTS)
        try {
            if (!limits.commit(token, sender)) return refused("limit-late", TOO_MANY_REQUESTS)
            val wasKnown = limits.isKnown(token)
            return answer(apple.send(token, body, ttl, deadline), sender, token, wasKnown)
        } finally {
            places.release()
        }
    }

    private fun refused(outcome: String, status: Int): Int {
        outcomes.count(outcome)
        return status
    }

    /** R5: only Apple's own 410 ends a device; everything that can also be a wrong setting of the relay is "try later". */
    private fun answer(answer: AppleAnswer, sender: String, token: String, wasKnown: Boolean): Int = when (answer) {
        AppleAnswer.Accepted -> {
            limits.accepted(token, sender)
            outcomes.count("accepted")
            CREATED
        }
        AppleAnswer.NoAnswer -> refused("apple-no-answer", SERVICE_UNAVAILABLE)
        is AppleAnswer.Refused -> {
            val (status, reason) = answer
            if (status == GONE || status == BAD_REQUEST) limits.appleRefused(sender)
            outcomes.count("apple-$status-$reason")
            // A wrong topic, key or environment is the relay's own setting: somebody has to look.
            if (status == FORBIDDEN || reason == "DeviceTokenNotForTopic" || (reason == "BadDeviceToken" && wasKnown)) {
                warn("apple-$status-$reason", "Apple answered $status $reason: check the relay's key, topic and environment")
            }
            when (status) {
                GONE -> GONE
                TOO_MANY_REQUESTS -> TOO_MANY_REQUESTS
                else -> SERVICE_UNAVAILABLE
            }
        }
    }

    /** One WARN per kind a minute: a flood of one fault must not fill the disk. The count per outcome has the rest. */
    private fun warn(kind: String, text: String) {
        val now = clock.millis()
        val send = synchronized(warnings) {
            val last = warnings[kind]
            (last == null || now - last >= WARN_SPACING_MS || now < last).also { if (it) warnings[kind] = now }
        }
        if (send) log.warn(text)
    }

    /** R1: `TTL` in seconds; missing, not a number or over 12 hours = 12 hours. 0 stays 0: Apple tries once and does not keep it. */
    private fun ttlSeconds(header: String?): Long {
        val text = header?.trim() ?: return MAX_TTL_SECONDS
        if (!TTL_DIGITS.matches(text)) return MAX_TTL_SECONDS
        return text.toLong().coerceAtMost(MAX_TTL_SECONDS)
    }

    /** R3: the address in the configured header when it holds exactly one address, else the connection's. IPv6 per /64. */
    private fun senderOf(exchange: HttpExchange): String {
        val name = clientAddressHeader
        if (name != null) {
            val values = exchange.requestHeaders[name]
            if (values != null && values.size == 1) parseAddress(values[0])?.let { return normalize(it) }
        }
        return exchange.remoteAddress.address?.let(::normalize) ?: "unknown"
    }

    companion object {
        const val MIN_BODY = 104
        const val MAX_BODY = 2200
        const val MAX_TTL_SECONDS = 43_200L
        private const val WARN_SPACING_MS = 60_000L
        private const val OK = 200
        private const val CREATED = 201
        private const val BAD_REQUEST = 400
        private const val FORBIDDEN = 403
        private const val NOT_FOUND = 404
        private const val GONE = 410
        private const val PAYLOAD_TOO_LARGE = 413
        private const val TOO_MANY_REQUESTS = 429
        private const val SERVICE_UNAVAILABLE = 503
        private const val HEALTH_PATH = "/health"
        private val PUSH_PATH = Regex("/v1/push/([0-9a-f]{64,200})")
        private val TTL_DIGITS = Regex("[0-9]{1,18}")
        private val ADDRESS_CHARS = Regex("[0-9A-Fa-f:.]{2,45}")
        private val IPV4 = Regex("(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])(\\.(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])){3}")

        /** An address in text, or null. Only literals are ever parsed: a name is never looked up. */
        internal fun parseAddress(text: String): InetAddress? {
            val value = text.trim()
            if (!ADDRESS_CHARS.matches(value)) return null
            return try {
                when {
                    ':' in value -> InetAddress.getByName("[$value]") // the brackets make a bad literal an error, never a lookup
                    IPV4.matches(value) -> InetAddress.getByAddress(value.split('.').map { it.toInt().toByte() }.toByteArray())
                    else -> null
                }
            } catch (_: UnknownHostException) {
                null
            }
        }

        /** IPv4 as it is, an IPv4-mapped IPv6 address as its IPv4, other IPv6 as its /64. */
        internal fun normalize(address: InetAddress): String {
            val bytes = address.address
            return when {
                address is Inet4Address -> "v4:" + bytes.joinToString(".") { (it.toInt() and 0xff).toString() }
                address is Inet6Address && bytes.size == 16 && bytes.take(10).all { it == 0.toByte() } && bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte() ->
                    "v4:" + bytes.drop(12).joinToString(".") { (it.toInt() and 0xff).toString() }
                else -> "v6:" + bytes.take(8).joinToString("") { "%02x".format(it) }
            }
        }
    }
}

/** The count per outcome since the last report. The names are fixed words and Apple's status and reason word: nothing of a request. */
internal class Outcomes {
    private val counts = HashMap<String, Int>()

    @Synchronized
    fun count(outcome: String) {
        counts.merge(outcome, 1, Int::plus)
    }

    @Synchronized
    fun drain(): Map<String, Int> = counts.toSortedMap().also { counts.clear() }
}
