package dev.opencoach.app.push

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.app.integrations.SecretsKeyProvider
import dev.opencoach.app.persistence.JdbcServerSettings
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.core.notify.Highlight
import dev.opencoach.core.notify.NotifyActivity
import dev.opencoach.core.notify.PushAction
import dev.opencoach.core.notify.PushContent
import dev.opencoach.core.notify.PushDevice
import dev.opencoach.core.notify.PushPayload
import dev.opencoach.core.notify.PushType
import dev.opencoach.core.notify.PushWords
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.notify.port.PushFailure
import dev.opencoach.core.notify.port.PushMessage
import dev.opencoach.core.notify.port.PushResult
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
import java.time.LocalDate
import java.time.LocalTime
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
    private fun sender(file: Path? = keyFile, insecure: Boolean = true, extra: List<String> = listOf("127.0.0.1"), relay: String? = null) = WebPushSender(
        VapidKeyStore(unusedSettings, SecretsKeyProvider(null, dir.resolve("secrets.key")), file, clock),
        OutboundHttp(),
        JsonMapper.builder().build(),
        PushProperties(subject = null, extraHosts = extra, allowInsecureEndpoints = insecure, relay = relay),
        clock,
    )

    /** ADR 0050: the project's relay is the WireMock server; an address there is `/v1/push/` and 64 hex characters. */
    private val relayToken = "0123456789abcdef".repeat(4)
    private val relayPath = "/v1/push/$relayToken"
    private fun relayDevice() = device("${server.loopbackUrl}$relayPath")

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
        server.stubFor(post(urlPathMatching("/v1/push/.*")).willReturn(aResponse().withStatus(201)))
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
    fun `A4_1 a T5, a T1 with actions and the test push have the same request body length, padded to 2048 bytes`() {
        val week = PushWords.payload(dev.opencoach.core.notify.PushContent.Week(4, 12_000.0, 42_000.0, 2), "nl", details = false)
        val messages = listOf(PushMessage(week, PushType.TTL), message, PushMessage(PushWords.test("en"), PushType.TTL))
        for (m in messages) assertThat(sender().send(device(), m)).isEqualTo(PushResult.Accepted(201))

        val bodies = server.allServeEvents.map { it.request.body }
        assertThat(bodies.map { it.size }).describedAs("one size on the wire").containsOnly(86 + 2048 + 16)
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
    fun `without a usable VAPID key or with a payload over 2 KB nothing is sent`() {
        val broken = dir.resolve("broken.key").also { Files.writeString(it, "not a key") }
        assertThat(sender(broken).send(device(), message)).isEqualTo(PushResult.Failed(null, PushFailure.NO_VAPID_KEY))
        assertThat(sender(dir.resolve("missing.key")).send(device(), message)).isEqualTo(PushResult.Failed(null, PushFailure.NO_VAPID_KEY))
        val big = PushMessage(payload.copy(body = "x".repeat(2100)), PushType.TTL)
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

    @Test
    fun `P2 every push template, in both languages, with details on and the longest values, fits the one padded size`() {
        val sender = sender()
        val longestWeek = PushContent.Week(count = Int.MAX_VALUE, seconds = 999 * 3600.0 + 59 * 60.0, meters = 99_999_999.0, previousCount = Int.MAX_VALUE)
        val payloads = buildList {
            for (language in listOf("nl", "en")) {
                for (kind in PlannedKind.entries) {
                    val typeKey = kind.typeKeys.firstOrNull() ?: "unmapped_sport"
                    val activity = NotifyActivity(Long.MAX_VALUE, typeKey, now, LocalDate.of(2026, 12, 2), 999 * 3600.0 + 59 * 60.0, 99_999_999.0)
                    for (yesterday in listOf(false, true)) {
                        for (highlight in listOf(null, Highlight.LongestYear, Highlight.LongestMonth, Highlight.CountMonth(Int.MAX_VALUE))) {
                            add(PushWords.payload(PushContent.Workouts(listOf(activity), yesterday, highlight), language, details = true))
                        }
                    }
                }
                add(PushWords.payload(PushContent.Workouts(List(99) { NotifyActivity(it + 1L, "running", now, LocalDate.of(2026, 12, 2), 60.0, null) }, false, null), language, details = true))
                add(PushWords.payload(PushContent.WeighIn, language, details = true))
                add(PushWords.payload(PushContent.WeighInExtra, language, details = true))
                add(PushWords.payload(PushContent.BodyCheck, language, details = true))
                add(PushWords.payload(PushContent.Garmin, language, details = true))
                add(PushWords.payload(longestWeek, language, details = true))
                add(PushWords.payload(PushContent.EnergyLow(LocalTime.of(23, 59), 100), language, details = true))
                add(PushWords.test(language))
            }
        }
        assertThat(payloads).hasSizeGreaterThan(100)

        val sizes = payloads.map { sender.payloadJson(it).size }
        assertThat(sizes.max()).describedAs("the longest rendered payload, in bytes").isLessThanOrEqualTo(WebPushSender.MAX_PAYLOAD_BYTES)
        assertThat(WebPushSender.MAX_PAYLOAD_BYTES).describedAs("one record of 2048 bytes, minus the padding delimiter").isEqualTo(2047)
        for (payload in payloads) {
            val body = WebPushCrypto.encrypt(sender.payloadJson(payload), browserPublic, authSecret, paddedSize = WebPushCrypto.PADDED_PLAINTEXT)
            assertThat(body).hasSize(2150)
        }
        // 2868 characters in base64, which leaves over 1 KB of Apple's 4096 bytes for the rest of its message.
        assertThat(java.util.Base64.getEncoder().encodeToString(ByteArray(2150)).length).isEqualTo(2868)
    }

    @Test
    fun `P3 a push to the relay has no Authorization header and needs no VAPID key, with the aes128gcm body, the TTL and 2150 bytes`() {
        val withKey = sender(relay = server.loopbackUrl)
        assertThat(withKey.send(relayDevice(), message)).isEqualTo(PushResult.Accepted(201))
        val withoutKey = sender(file = dir.resolve("missing.key"), relay = server.loopbackUrl)
        assertThat(withoutKey.send(relayDevice(), message)).describedAs("no VAPID key on this server").isEqualTo(PushResult.Accepted(201))

        server.verify(2, postRequestedFor(urlPathEqualTo(relayPath)).withHeader("TTL", equalTo("43200")).withHeader("Content-Encoding", equalTo("aes128gcm")))
        for (event in server.allServeEvents) {
            val request = event.request
            assertThat(request.containsHeader("Authorization")).describedAs("the relay learns nothing about whose server this is").isFalse()
            assertThat(request.body).hasSize(2150)
            assertThat(String(decrypt(request.body))).contains("Training binnengekomen")
        }
    }

    @Test
    fun `P3 a push to a browser's service still carries the VAPID Authorization header, also when a relay is set`() {
        assertThat(sender(relay = "https://push.opencoach.nl").send(device(), message)).isEqualTo(PushResult.Accepted(201))
        assertThat(server.allServeEvents.single().request.getHeader("Authorization")).startsWith("vapid t=")
    }

    @Test
    fun `P4 only a relay address that is exactly the relay, v1 push and 64 to 200 lowercase hex characters is accepted`() {
        val key = Base64Url.encode(browserPublic)
        val auth = Base64Url.encode(authSecret)
        val relay = "https://push.opencoach.nl"
        val hex64 = "0123456789abcdef".repeat(4)
        val ok = "$relay/v1/push/$hex64"
        val strict = sender(insecure = false, extra = emptyList(), relay = relay)
        for (endpoint in listOf(ok, "$relay/v1/push/${"a".repeat(200)}", "$relay/v1/push/${"a".repeat(64)}")) {
            assertThat(strict.accepts(endpoint, key, auth)).describedAs(endpoint).isTrue()
            assertThat(strict.viaRelay(endpoint)).describedAs("$endpoint is the relay's").isTrue()
        }
        val lookalikes = mapOf(
            "https://push.example/v1/push/$hex64" to "another host",
            "https://push.opencoach.nl.evil.example/v1/push/$hex64" to "the relay's name as a prefix",
            "https://evil.example/https://push.opencoach.nl/v1/push/$hex64" to "the relay inside a path",
            "https://user@push.opencoach.nl/v1/push/$hex64" to "user info",
            "https://push.opencoach.nl@evil.example/v1/push/$hex64" to "the relay as the user name of another host",
            "https://push.opencoach.nl:8443/v1/push/$hex64" to "a port",
            "https://PUSH.opencoach.nl/v1/push/$hex64" to "an upper-case host",
            "$relay/v1/push/${hex64.uppercase()}" to "an upper-case token",
            "$ok?x=1" to "a query",
            "$ok#x" to "a fragment",
            "$relay/v1/push/../push/$hex64" to "a dot segment before the token",
            "$relay/v1/push/$hex64/.." to "a dot segment after the token",
            "$relay/v1/push/%61${hex64.drop(1)}" to "a percent escape",
            "$relay/v1/push/${"a".repeat(63)}" to "63 characters",
            "$relay/v1/push/${"a".repeat(201)}" to "201 characters",
            "$ok/" to "a trailing slash",
            "$relay/v1/push/" to "no token",
            "$relay/v1/push//$hex64" to "an empty segment",
            "$relay//v1/push/$hex64" to "a double slash",
            "http://push.opencoach.nl/v1/push/$hex64" to "http",
            "$relay/v2/push/$hex64" to "another version",
            "$ok " to "a trailing space",
            "$ok\n" to "a trailing newline",
        )
        for ((endpoint, why) in lookalikes) {
            assertThat(strict.accepts(endpoint, key, auth)).describedAs(why).isFalse()
            assertThat(strict.send(device(endpoint), message)).describedAs("$why, stored and sent").isEqualTo(PushResult.Failed(null, PushFailure.INVALID_SUBSCRIPTION))
        }
        assertThat(server.allServeEvents).describedAs("nothing was sent").isEmpty()
    }

    @Test
    fun `P4 the relay's host never takes the browsers' path, also when extra-hosts names it`() {
        val key = Base64Url.encode(browserPublic)
        val auth = Base64Url.encode(authSecret)
        val relay = "https://push.opencoach.nl"
        val hex64 = "0123456789abcdef".repeat(4)
        val naming = sender(insecure = false, extra = listOf("push.opencoach.nl", "*.opencoach.nl"), relay = relay)
        val onTheRelaysHost = listOf(
            "$relay/other/path", "$relay/v1/push/${"a".repeat(63)}", "$relay/v1/push/$hex64/", "$relay/v1/push/$hex64?x=1", "$relay/", relay,
            "https://push.opencoach.nl:8443/v1/push/$hex64", "https://PUSH.opencoach.nl/v1/push/$hex64", "https://push.opencoach.nl./v1/push/$hex64",
        )
        for (endpoint in onTheRelaysHost) assertThat(naming.accepts(endpoint, key, auth)).describedAs(endpoint).isFalse()
        assertThat(naming.accepts("https://eu.opencoach.nl/x", key, auth)).describedAs("another host the pattern names still works as before").isTrue()
        assertThat(naming.accepts("$relay/v1/push/$hex64", key, auth)).describedAs("the relay's own address").isTrue()
        assertThat(naming.send(device("$relay/other/path"), message)).isEqualTo(PushResult.Failed(null, PushFailure.INVALID_SUBSCRIPTION))
    }

    @Test
    fun `P4 with the relay off or empty a relay address is refused`() {
        val key = Base64Url.encode(browserPublic)
        val auth = Base64Url.encode(authSecret)
        val address = "https://push.opencoach.nl/v1/push/${"0123456789abcdef".repeat(4)}"
        for (empty in listOf(null, "", "  ", "off", " OFF ", "false")) {
            val without = sender(insecure = false, extra = emptyList(), relay = empty)
            assertThat(without.accepts(address, key, auth)).isFalse()
            assertThat(without.viaRelay(address)).isFalse()
        }
        assertThat(sender(relay = server.loopbackUrl).accepts("${server.loopbackUrl}$relayPath", key, auth)).describedAs("the relay set: accepted").isTrue()
    }

    @Test
    fun `R5 only the relay's 201 is accepted and only its 410 deletes the device, every other answer rests it and never ends it`() {
        val statuses = listOf(201, 410, 429, 503, 500, 404, 401, 403, 405, 400, 413, 200, 202, 204, 302)
        val outcomes = statuses.associateWith { status ->
            server.stubFor(post(urlPathMatching("/v1/push/.*")).willReturn(aResponse().withStatus(status)))
            sender(relay = server.loopbackUrl).send(relayDevice(), message)
        }
        assertThat(outcomes).isEqualTo(
            mapOf(
                201 to PushResult.Accepted(201),
                410 to PushResult.Gone(410),
                429 to PushResult.Failed(429, PushFailure.RATE_LIMITED),
                503 to PushResult.Failed(503, PushFailure.SERVICE_ERROR),
                500 to PushResult.Failed(500, PushFailure.SERVICE_ERROR),
                404 to PushResult.Failed(404, PushFailure.UNEXPECTED),
                401 to PushResult.Failed(401, PushFailure.UNEXPECTED),
                403 to PushResult.Failed(403, PushFailure.UNEXPECTED),
                405 to PushResult.Failed(405, PushFailure.UNEXPECTED),
                400 to PushResult.Failed(400, PushFailure.UNEXPECTED),
                413 to PushResult.Failed(413, PushFailure.UNEXPECTED),
                200 to PushResult.Failed(200, PushFailure.UNEXPECTED),
                202 to PushResult.Failed(202, PushFailure.UNEXPECTED),
                204 to PushResult.Failed(204, PushFailure.UNEXPECTED),
                302 to PushResult.Failed(302, PushFailure.UNEXPECTED),
            ),
        )
        val rested = statuses.filter { it != 201 && it != 410 }.map { (outcomes.getValue(it) as PushResult.Failed).reason }
        assertThat(rested.map { it.permanent }).describedAs("these rest the device for 30 minutes (A3.3), they never switch it off").containsOnly(false)
        assertThat(rested.map { it.deviceFault }).describedAs("and they are written as a failure, which is what rests it").containsOnly(true)
    }

    @Test
    fun `R5 the browsers' services keep the rules of ADR 0031, a 400 or a 413 there still turns the device off`() {
        val outcomes = listOf(200, 201, 202, 400, 404, 410, 413).associateWith { status ->
            server.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(status)))
            sender().send(device(), message)
        }
        assertThat(outcomes).isEqualTo(
            mapOf(
                200 to PushResult.Accepted(200),
                201 to PushResult.Accepted(201),
                202 to PushResult.Accepted(202),
                400 to PushResult.Failed(400, PushFailure.REJECTED),
                404 to PushResult.Gone(404),
                410 to PushResult.Gone(410),
                413 to PushResult.Failed(413, PushFailure.TOO_LARGE),
            ),
        )
    }

    @Test
    fun `P3 a push to the relay sends exactly these headers, also with a VAPID subject configured, and neither the subject nor the device's origin is in any value`() {
        val subject = "mailto:owner-of-this-server@example.org"
        val origin = "https://coach.example"
        val sender = WebPushSender(
            VapidKeyStore(unusedSettings, SecretsKeyProvider(null, dir.resolve("secrets.key")), keyFile, clock),
            OutboundHttp(),
            JsonMapper.builder().build(),
            PushProperties(subject = subject, extraHosts = listOf("127.0.0.1"), allowInsecureEndpoints = true, relay = server.loopbackUrl),
            clock,
        )
        assertThat(device().origin).isEqualTo(origin)

        assertThat(sender.send(relayDevice(), message)).isEqualTo(PushResult.Accepted(201))

        val request = server.allServeEvents.single().request
        val names = request.headers.keys().map { it.lowercase() }.toSet()
        // Ours: TTL, Urgency, Content-Encoding, Content-Type. The rest is the JDK's own on plain http to a loopback server (its h2c upgrade).
        assertThat(names).describedAs("the header names, all of them").isEqualTo(
            setOf("ttl", "urgency", "content-encoding", "content-type", "content-length", "host", "user-agent", "connection", "upgrade", "http2-settings"),
        )
        val values = request.headers.all().flatMap { it.values() }
        assertThat(values.none { it.contains("owner-of-this-server") || it.contains("example.org") || it.contains("coach.example") }).describedAs("no sender in any value").isTrue()
        assertThat(String(request.body, Charsets.ISO_8859_1)).doesNotContain("owner-of-this-server").doesNotContain("coach.example")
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
        assertThat(plain).describedAs("A4.1: padded to the fixed size").hasSize(2048)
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
