package dev.opencoach.relay

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

const val TOPIC = "com.example.testapp"
const val KEY_ID = "ABC123DEFG"
const val TEAM_ID = "TEAM123456"
val START: Instant = Instant.parse("2026-12-23T10:00:00Z")

/** Waits at most [seconds] for [condition]; fails the test instead of waiting for ever. */
fun awaitTrue(seconds: Long = 15, condition: () -> Boolean) {
    val end = System.nanoTime() + Duration.ofSeconds(seconds).toNanos()
    while (!condition()) {
        check(System.nanoTime() < end) { "condition not met within $seconds seconds" }
        Thread.sleep(10)
    }
}

/** The token of a phone: 64 hex characters, made from [n]. */
fun tok(n: Int): String = "%064x".format(n)

/** A body of [size] bytes that is not all one value, so a cut or shifted copy shows. */
fun bodyOf(size: Int): ByteArray = ByteArray(size) { (it * 31 + 7).toByte() }

/** A clock that moves only when the test says so. */
class MutableClock(start: Instant = START) : Clock() {
    @Volatile private var now = start

    fun advance(by: Duration) {
        now = now.plus(by)
    }

    override fun instant(): Instant = now

    override fun getZone() = ZoneOffset.UTC

    override fun withZone(zone: java.time.ZoneId?): Clock = this
}

/** A test key pair in the form of Apple's `.p8` file (PKCS#8 PEM), written under [dir]. */
class TestKey(dir: Path, name: String = "AuthKey_TEST.p8") {
    val file: Path = dir.resolve(name)
    val publicKey: ECPublicKey

    init {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        publicKey = pair.public as ECPublicKey
        val pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.private.encoded) + "\n-----END PRIVATE KEY-----\n"
        Files.writeString(file, pem)
    }

    /** The private key's PEM body, for a log search. */
    val pemBody: String get() = Files.readString(file).lines().filter { it.isNotBlank() && !it.startsWith("-----") }.joinToString("")
}

/** A provider token taken apart; [verifies] checks its ES256 signature with [key]. */
class Jwt(val text: String) {
    private val parts = text.split('.')
    val header: String = String(Base64.getUrlDecoder().decode(parts[0]), Charsets.UTF_8)
    val claims: String = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
    val iat: Long get() = Regex(""""iat":(\d+)""").find(claims)!!.groupValues[1].toLong()

    fun verifies(key: ECPublicKey): Boolean = Signature.getInstance("SHA256withECDSAinP1363Format").run {
        initVerify(key)
        update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
        verify(Base64.getUrlDecoder().decode(parts[2]))
    }
}

/** What the fake Apple saw. Header names are lower case. */
class Call(val method: String, val path: String, val headers: Map<String, List<String>>, val body: ByteArray, val remotePort: Int) {
    fun header(name: String): String? = headers[name.lowercase()]?.singleOrNull()
    val json: String get() = String(body, Charsets.UTF_8)
    val jwt: Jwt get() = Jwt(header("authorization")!!.removePrefix("bearer "))
}

/** What the fake Apple answers: [status], an optional [body] and a [delayMillis] before it (a long one = no answer in time). */
data class Reply(val status: Int, val body: String = "", val delayMillis: Long = 0, val headers: Map<String, String> = emptyMap())

/** Apple, as a local HTTP server on a loopback port, answering whatever the test says. Nothing here leaves the machine. */
class FakeApple(var respond: (Call) -> Reply = { Reply(200) }) : AutoCloseable {
    val calls = CopyOnWriteArrayList<Call>()
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    val origin: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.executor = Executors.newVirtualThreadPerTaskExecutor()
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
    }

    private fun handle(exchange: HttpExchange) {
        val out = ByteArrayOutputStream()
        exchange.requestBody.use { it.transferTo(out) }
        val call = Call(
            exchange.requestMethod,
            exchange.requestURI.rawPath,
            exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.toList() },
            out.toByteArray(),
            exchange.remoteAddress.port,
        )
        calls += call
        val reply = respond(call)
        try {
            if (reply.delayMillis > 0) Thread.sleep(reply.delayMillis)
            reply.headers.forEach { (k, v) -> exchange.responseHeaders.add(k, v) }
            val bytes = reply.body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(reply.status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) }
        } catch (_: java.io.IOException) {
            // the relay gave up
        } finally {
            exchange.close()
        }
    }

    override fun close() = server.stop(0)
}

/** The answer of the relay under test: only a status. */
class Answer(val status: Int, val millis: Long)

/**
 * The relay under test with a fake Apple, a test key, a clock of the test's and its log in [lines]. [header] is the sender-address header the relay
 * is set to read; [sender] is what [post] puts in it unless it is told otherwise.
 */
internal class Harness(
    val clock: MutableClock = MutableClock(),
    options: RelayOptions = RelayOptions(),
    limits: Limits = Limits(clock),
    header: String? = "CF-Connecting-IP",
    respond: (Call) -> Reply = { Reply(200) },
    gateway: ((AppleGateway) -> AppleGateway)? = null,
    signer: ((ByteArray) -> ByteArray)? = null,
) : AutoCloseable {
    val dir: Path = Files.createTempDirectory("relay-test")
    val key = TestKey(dir)
    val apple = FakeApple(respond)
    val lines = CopyOnWriteArrayList<String>()
    val tokens = ProviderTokens(KEY_ID, TEAM_ID, clock, signer ?: RelaySettings.parse(env()).key::sign)
    private val client = AppleClient(apple.origin, TOPIC, tokens, clock)
    val relay: RelayServer = RelayServer("127.0.0.1", 0, gateway?.invoke(client) ?: client, tokens::canSign, limits, clock, RelayLog(clock, lines::add), header, options).start()
    private val http: HttpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()

    fun env(extra: Map<String, String> = emptyMap()): Map<String, String> = mapOf(
        "RELAY_APNS_KEY_FILE" to key.file.toString(),
        "RELAY_APNS_KEY_ID" to KEY_ID,
        "RELAY_APNS_TEAM_ID" to TEAM_ID,
        "RELAY_APNS_TOPIC" to TOPIC,
        "RELAY_APNS_HOST" to apple.origin,
    ) + extra

    val url: String get() = "http://127.0.0.1:${relay.port}"

    fun post(
        token: String = tok(1),
        body: ByteArray = bodyOf(200),
        ttl: String? = "3600",
        sender: String? = "203.0.113.1",
        encoding: String? = "aes128gcm",
        path: String = "/v1/push/$token",
        extra: Map<String, String> = emptyMap(),
    ): Answer = send("POST", path, body, ttl, sender, encoding, extra)

    fun send(method: String, path: String, body: ByteArray = ByteArray(0), ttl: String? = null, sender: String? = null, encoding: String? = null, extra: Map<String, String> = emptyMap()): Answer {
        val builder = HttpRequest.newBuilder(URI.create(url + path)).method(method, if (method == "POST") HttpRequest.BodyPublishers.ofByteArray(body) else HttpRequest.BodyPublishers.noBody())
        encoding?.let { builder.header("Content-Encoding", it) }
        ttl?.let { builder.header("TTL", it) }
        sender?.let { builder.header("CF-Connecting-IP", it) }
        extra.forEach { (k, v) -> builder.header(k, v) }
        val started = System.nanoTime()
        val response = http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray())
        check(response.body().isEmpty()) { "an answer of the relay has no body" }
        return Answer(response.statusCode(), Duration.ofNanos(System.nanoTime() - started).toMillis())
    }

    override fun close() {
        relay.close()
        apple.close()
        dir.toFile().deleteRecursively()
    }
}
