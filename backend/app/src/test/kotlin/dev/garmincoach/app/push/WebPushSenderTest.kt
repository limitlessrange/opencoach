package dev.garmincoach.app.push

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import dev.garmincoach.app.integrations.OutboundHttp
import dev.garmincoach.app.integrations.SecretsKeyProvider
import dev.garmincoach.app.persistence.JdbcServerSettings
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.core.notify.PushAction
import dev.garmincoach.core.notify.PushDevice
import dev.garmincoach.core.notify.PushPayload
import dev.garmincoach.core.notify.PushType
import dev.garmincoach.core.notify.PushWords
import dev.garmincoach.core.port.PushFailure
import dev.garmincoach.core.port.PushMessage
import dev.garmincoach.core.port.PushResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.slf4j.LoggerFactory
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import tools.jackson.databind.json.JsonMapper
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPair
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * ADR 0031 section 4 (rulings L4) and A3 against a WireMock push service: the request (aes128gcm body that the subscriber can
 * decrypt, one TTL, Urgency, no Topic, VAPID Authorization), the outcome per status, and the push-host allow-list (A3.2).
 * The WireMock host 127.0.0.1 is allowed only through `extra-hosts`. Nothing logs the endpoint's path, p256dh or auth.
 * No real push service is called.
 */
@ExtendWith(OutputCaptureExtension::class)
class WebPushSenderTest {
    private val now = Instant.parse("2026-12-02T10:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val dir: Path = Files.createTempDirectory("push-sender")
    private val vapid: KeyPair = P256.generate()
    private val keyFile: Path = dir.resolve("vapid.key").also { Files.writeString(it, Base64Url.encode(P256.scalar(vapid.private as ECPrivateKey))) }

    /** The browser's side: its key pair and auth secret. */
    private val browser: KeyPair = P256.generate()
    private val browserPublic = P256.encode(browser.public as ECPublicKey)
    private val authSecret = ByteArray(16) { (it * 7 + 3).toByte() }

    private val unusedSettings = JdbcServerSettings(NamedParameterJdbcTemplate(DriverManagerDataSource()))
    private fun sender(file: Path? = keyFile, insecure: Boolean = true, extra: List<String> = listOf("127.0.0.1")) = WebPushSender(
        VapidKeyStore(unusedSettings, SecretsKeyProvider(null, dir.resolve("secrets.key")), file, clock),
        OutboundHttp(),
        JsonMapper.builder().build(),
        PushProperties(subject = null, extraHosts = extra, allowInsecureEndpoints = insecure),
        clock,
    )

    private val path = "/push/v2/SECRET-CAPABILITY-TOKEN-123"
    private fun device(endpoint: String = "${server.loopbackUrl}$path") = PushDevice(
        1, endpoint, Base64Url.encode(browserPublic), Base64Url.encode(authSecret), "Mac", "https://coach.example", true, now, null, null,
    )

    private val payload = PushPayload(
        "workout", "Training binnengekomen", "Hoe ging het?", "/workouts/42?feel=1", "workout",
        listOf(PushAction("GOOD", "Ging goed"), PushAction("HARD", "Zwaar")), 42,
    )
    private val message = PushMessage(payload, PushType.TTL)

    @BeforeEach
    fun reset() {
        server.resetAll()
        server.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(201)))
    }

    @Test
    fun `a 201 is accepted, and the request carries the one TTL, Urgency, no Topic, the aes128gcm body and the VAPID header`() {
        assertThat(sender().send(device(), message)).isEqualTo(PushResult.Accepted(201))

        server.verify(
            postRequestedFor(urlPathEqualTo(path))
                .withHeader("TTL", equalTo("43200"))
                .withHeader("Urgency", equalTo("normal"))
                .withoutHeader("Topic")
                .withHeader("Content-Encoding", equalTo("aes128gcm"))
                .withHeader("Content-Type", equalTo("application/octet-stream")),
        )
        val request = server.allServeEvents.single().request
        val authorization = request.getHeader("Authorization")
        assertThat(authorization).startsWith("vapid t=").endsWith(", k=${Base64Url.encode(P256.encode(vapid.public as ECPublicKey))}")
        val claims = String(checkNotNull(Base64Url.decode(authorization.removePrefix("vapid t=").substringBefore(", k=").split('.')[1])))
        assertThat(claims).isEqualTo("""{"aud":"${server.loopbackUrl}","exp":${now.epochSecond + 12 * 3600},"sub":"https://coach.example"}""")

        val json = String(decrypt(request.body), Charsets.UTF_8)
        assertThat(json).isEqualTo(
            """{"type":"workout","title":"Training binnengekomen","body":"Hoe ging het?","url":"/workouts/42?feel=1","tag":"workout",""" +
                """"actions":[{"action":"GOOD","title":"Ging goed"},{"action":"HARD","title":"Zwaar"}],"activityId":42}""",
        )
    }

    @Test
    fun `a payload without actions or activity id leaves both out, the configured subject wins, and nothing about the type is in clear text`() {
        val test = PushWords.test("nl")
        val withSubject = WebPushSender(
            VapidKeyStore(unusedSettings, SecretsKeyProvider(null, dir.resolve("secrets.key")), keyFile, clock), OutboundHttp(), JsonMapper.builder().build(),
            PushProperties(subject = "mailto:push@example.org", extraHosts = listOf("127.0.0.1"), allowInsecureEndpoints = true), clock,
        )
        assertThat(withSubject.send(device(), PushMessage(test, PushType.TTL))).isEqualTo(PushResult.Accepted(201))

        val request = server.allServeEvents.single().request
        assertThat(request.getHeader("TTL")).describedAs("A3.1: the same TTL as a workout push").isEqualTo("43200")
        assertThat(request.containsHeader("Topic")).isFalse()
        assertThat(request.headers.all().joinToString { it.key() + "=" + it.values().joinToString() }).doesNotContain("test", "workout")
        assertThat(String(decrypt(request.body))).isEqualTo("""{"type":"test","title":"Testmelding","body":"Zo ziet een melding van OpenCoach eruit.","url":"/settings","tag":"test"}""")
        assertThat(String(checkNotNull(Base64Url.decode(request.getHeader("Authorization").removePrefix("vapid t=").split('.')[1])))).contains("\"sub\":\"mailto:push@example.org\"")
    }

    @Test
    fun `A4_1 a T5, a T1 with actions and the test push have the same request body length, padded to 3072 bytes`() {
        val week = PushWords.payload(dev.garmincoach.core.notify.PushContent.Week(4, 12_000.0, 42_000.0, 2), "nl", details = false)
        val messages = listOf(PushMessage(week, PushType.TTL), message, PushMessage(PushWords.test("en"), PushType.TTL))
        for (m in messages) assertThat(sender().send(device(), m)).isEqualTo(PushResult.Accepted(201))

        val bodies = server.allServeEvents.map { it.request.body }
        assertThat(bodies.map { it.size }).describedAs("one size on the wire").containsOnly(86 + 3072 + 16)
        assertThat(bodies.map { decrypt(it).size }.distinct()).describedAs("the messages themselves differ").hasSize(3)
        assertThat(sender().payloadJson(week).size).isLessThan(sender().payloadJson(payload).size)
    }

    @Test
    fun `404 and 410 are gone, 400 401 403 413 are permanent, 429 5xx and the rest pass`() {
        val outcomes = listOf(404, 410, 429, 500, 503, 413, 401, 403, 400, 405).associateWith { status ->
            server.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(status)))
            sender().send(device(), message)
        }
        assertThat(outcomes).isEqualTo(
            mapOf(
                404 to PushResult.Gone(404),
                410 to PushResult.Gone(410),
                429 to PushResult.Failed(429, PushFailure.RATE_LIMITED),
                500 to PushResult.Failed(500, PushFailure.SERVICE_ERROR),
                503 to PushResult.Failed(503, PushFailure.SERVICE_ERROR),
                413 to PushResult.Failed(413, PushFailure.TOO_LARGE),
                401 to PushResult.Failed(401, PushFailure.BAD_AUTH),
                403 to PushResult.Failed(403, PushFailure.BAD_AUTH),
                400 to PushResult.Failed(400, PushFailure.REJECTED),
                405 to PushResult.Failed(405, PushFailure.UNEXPECTED),
            ),
        )
        assertThat(outcomes.values.filterIsInstance<PushResult.Failed>().filter { it.reason.permanent }.map { it.status })
            .describedAs("A3.3: the device is turned off for these").containsExactlyInAnyOrder(413, 401, 403, 400)
    }

    @Test
    fun `a push service that cannot be reached is a failure that is kept, not a gone subscription`() {
        assertThat(sender().send(device("http://127.0.0.1:9/push/x"), message)).isEqualTo(PushResult.Failed(null, PushFailure.UNREACHABLE))
    }

    @Test
    fun `without a usable VAPID key or with a payload over 3 KB nothing is sent`() {
        val broken = dir.resolve("broken.key").also { Files.writeString(it, "not a key") }
        assertThat(sender(broken).send(device(), message)).isEqualTo(PushResult.Failed(null, PushFailure.NO_VAPID_KEY))
        assertThat(sender(dir.resolve("missing.key")).send(device(), message)).isEqualTo(PushResult.Failed(null, PushFailure.NO_VAPID_KEY))
        val big = PushMessage(payload.copy(body = "x".repeat(3100)), PushType.TTL)
        assertThat(sender().send(device(), big)).isEqualTo(PushResult.Failed(null, PushFailure.PAYLOAD_TOO_LARGE))
        assertThat(server.allServeEvents).isEmpty()
    }

    @Test
    fun `A3_2 a subscription is accepted only on an allowed push-service host, https, no credentials, a P-256 key and a 16-byte secret`() {
        val key = Base64Url.encode(browserPublic)
        val auth = Base64Url.encode(authSecret)
        val strict = sender(insecure = false, extra = emptyList())
        val allowed = listOf(
            "https://fcm.googleapis.com/fcm/send/abc",
            "https://web.push.apple.com/QGuQyavXutnMH",
            "https://api.push.apple.com/3/device/x",
            "https://updates.push.services.mozilla.com/wpush/v2/gAAA",
            "https://wns2-par02p.notify.windows.com/w/?token=x",
            "https://FCM.GoogleAPIs.com/fcm/send/upper",
        )
        for (endpoint in allowed) assertThat(strict.accepts(endpoint, key, auth)).describedAs(endpoint).isTrue()
        val refused = listOf(
            "http://fcm.googleapis.com/fcm/send/abc" to "http",
            "https://10.0.0.5/push" to "a private IP",
            "https://192.168.1.20:8443/push" to "a private IP with a port",
            "https://127.0.0.1/push" to "loopback",
            "https://[::1]/push" to "IPv6 loopback",
            "https://postgres/push" to "a docker name",
            "https://backend:8080/api/sync" to "a docker name with a port",
            "https://169.254.169.254/latest" to "link-local metadata",
            "https://push.example/x" to "any other host",
            "https://evilfcm.googleapis.com/x" to "a look-alike of an exact host",
            "https://fcm.googleapis.com./fcm/send/dot" to "A4.4: a trailing dot (the aud would carry it)",
            "https://updates.push.services.mozilla.com./wpush/v2/x" to "A4.4: a trailing dot on a *. host",
            "https://push.apple.com/x" to "the bare domain of a *. pattern",
            "https://push.apple.com.evil.example/x" to "an allowed name as a prefix",
            "https://user:pw@fcm.googleapis.com/x" to "credentials",
            "https:///nohost" to "no host",
            "https://fcm.googleapis.com/x y" to "whitespace",
            "https://fcm.googleapis.com/" + "x".repeat(2100) to "too long",
        )
        for ((endpoint, why) in refused) assertThat(strict.accepts(endpoint, key, auth)).describedAs(why).isFalse()
        assertThat(strict.accepts("https://fcm.googleapis.com/x", Base64Url.encode(browserPublic.copyOf(64)), auth)).isFalse()
        assertThat(strict.accepts("https://fcm.googleapis.com/x", key, Base64Url.encode(ByteArray(15)))).isFalse()
        assertThat(strict.accepts("https://fcm.googleapis.com/x", "%%%", auth)).isFalse()
    }

    @Test
    fun `A3_2 extra-hosts adds exact hosts and subdomain patterns, and http is still only with the test switch`() {
        val key = Base64Url.encode(browserPublic)
        val auth = Base64Url.encode(authSecret)
        val extra = sender(insecure = false, extra = listOf("push.example.org", "*.relay.example.net"))
        assertThat(extra.accepts("https://push.example.org/x", key, auth)).isTrue()
        assertThat(extra.accepts("https://eu.relay.example.net/x", key, auth)).isTrue()
        assertThat(extra.accepts("https://relay.example.net/x", key, auth)).isFalse()
        assertThat(extra.accepts("https://sub.push.example.org/x", key, auth)).isFalse()
        assertThat(extra.accepts("http://push.example.org/x", key, auth)).isFalse()
        assertThat(sender(insecure = true).accepts("http://127.0.0.1:1/push", key, auth)).isTrue()
        assertThat(sender(insecure = true, extra = emptyList()).accepts("http://127.0.0.1:1/push", key, auth)).describedAs("not in the list").isFalse()
    }

    @Test
    fun `A3_2 a stored device on a host that is not allowed is refused at send, without a request`() {
        val result = sender(extra = emptyList()).send(device(), message)
        assertThat(result).isEqualTo(PushResult.Failed(null, PushFailure.INVALID_SUBSCRIPTION))
        assertThat(PushFailure.INVALID_SUBSCRIPTION.permanent).isTrue()
        val dotted = sender(extra = emptyList()).send(device("https://fcm.googleapis.com./fcm/send/x"), message)
        assertThat(dotted).describedAs("A4.4: a stored trailing-dot host").isEqualTo(PushResult.Failed(null, PushFailure.INVALID_SUBSCRIPTION))
        assertThat(server.allServeEvents).isEmpty()
    }

    @Test
    fun `the logs never hold the endpoint path, the p256dh, the auth secret or the VAPID private key`(output: CapturedOutput) {
        val logger = LoggerFactory.getLogger(WebPushSender::class.java) as Logger
        val level = logger.level
        logger.level = Level.DEBUG
        try {
            sender().send(device(), message)
            sender().send(device("http://127.0.0.1:9/push/SECRET-CAPABILITY-TOKEN-123"), message)
            server.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(410)))
            sender().send(device(), message)
        } finally {
            logger.level = level
        }
        assertThat(output.all).contains("127.0.0.1")
            .doesNotContain("SECRET-CAPABILITY-TOKEN")
            .doesNotContain(Base64Url.encode(browserPublic))
            .doesNotContain(Base64Url.encode(authSecret))
            .doesNotContain(Files.readString(keyFile))
    }

    /** The subscriber's side of RFC 8291, written out here: ECDH with the browser's private key, the same HKDF steps, AES-GCM. */
    private fun decrypt(body: ByteArray): ByteArray {
        val buffer = ByteBuffer.wrap(body)
        val salt = ByteArray(16).also(buffer::get)
        assertThat(buffer.int).isEqualTo(4096)
        val keyId = ByteArray(buffer.get().toInt()).also(buffer::get)
        val record = ByteArray(buffer.remaining()).also(buffer::get)
        val secret = KeyAgreement.getInstance("ECDH").run {
            init(browser.private)
            doPhase(P256.publicKey(keyId), true)
            generateSecret()
        }
        fun hmac(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }
        val ikm = hmac(hmac(authSecret, secret), "WebPush: info".toByteArray() + byteArrayOf(0) + browserPublic + keyId + byteArrayOf(1))
        val prk = hmac(salt, ikm)
        val cek = hmac(prk, "Content-Encoding: aes128gcm".toByteArray() + byteArrayOf(0, 1)).copyOf(16)
        val nonce = hmac(prk, "Content-Encoding: nonce".toByteArray() + byteArrayOf(0, 1)).copyOf(12)
        val plain = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, nonce))
            doFinal(record)
        }
        // RFC 8188 section 2: the plaintext, the 0x02 delimiter of the last record, then zero padding.
        val delimiter = plain.indexOfLast { it != 0.toByte() }
        assertThat(plain[delimiter]).describedAs("the last-record delimiter").isEqualTo(2.toByte())
        assertThat(plain).describedAs("A4.1: padded to the fixed size").hasSize(3072)
        return plain.copyOf(delimiter)
    }

    companion object {
        private val server = loopbackWireMock()

        @JvmStatic
        @AfterAll
        fun stop() {
            server.stop()
        }
    }
}
