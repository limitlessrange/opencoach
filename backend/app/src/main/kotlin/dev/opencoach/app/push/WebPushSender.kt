package dev.opencoach.app.push

import dev.opencoach.app.integrations.OutboundException
import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.core.notify.PushDevice
import dev.opencoach.core.notify.PushPayload
import dev.opencoach.core.notify.port.PushFailure
import dev.opencoach.core.notify.port.PushMessage
import dev.opencoach.core.notify.port.PushResult
import dev.opencoach.core.notify.port.PushSender
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.URISyntaxException
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.util.Locale

/**
 * `garmincoach.push.*` (ADR 0031 section 4, rulings L3, A3.2). [subject] is the VAPID `sub` (`mailto:` or https), else the origin
 * the subscription was made from. [vapidPrivateKeyFile] (env `OPENCOACH_VAPID_PRIVATE_KEY_FILE`) overrides the generated key.
 * [extraHosts] adds push-service hosts to the built-in allow-list ([PushHosts]): `host` exactly, or `*.domain` for its subdomains.
 * [allowInsecureEndpoints] admits http push endpoints (still only on an allowed host): tests and the stub stack only.
 * [relay] (`OPENCOACH_PUSH_RELAY`, ADR 0050 P4) is the project's push relay for the iPhone app, see [PushRelay]; `off` = none (an empty `OPENCOACH_*` name counts as not set, so empty cannot be the way to turn it off).
 */
@ConfigurationProperties("garmincoach.push")
data class PushProperties(
    val subject: String? = null,
    val vapidPrivateKeyFile: String? = null,
    val extraHosts: List<String> = emptyList(),
    val allowInsecureEndpoints: Boolean = false,
    val sendTimeout: Duration = Duration.ofSeconds(10),
    val relay: String? = null,
) {
    fun keyFile(): Path? = vapidPrivateKeyFile?.trim()?.takeIf { it.isNotEmpty() }?.let { Path.of(it) }

    override fun toString() =
        "PushProperties(subject=$subject, extraHosts=$extraHosts, allowInsecureEndpoints=$allowInsecureEndpoints, sendTimeout=$sendTimeout)"
}

/**
 * ADR 0031 A3.2: push endpoints are an allow-list of push-service hosts. Built in: `fcm.googleapis.com`, `web.push.apple.com`
 * and `*.push.apple.com`, `*.push.services.mozilla.com`, `*.notify.windows.com`; plus the configured extra hosts. A pattern
 * `*.domain` matches the subdomains of `domain`, never `domain` itself or a name that merely ends in it. A host with a
 * trailing dot is refused (A4.4: the JWT `aud` would carry the dot).
 */
class PushHosts(extra: List<String>) {
    private val patterns: List<String> = (BUILT_IN + extra).map(::normalise).filter { it.isNotEmpty() }

    fun allowed(host: String): Boolean {
        if (host.endsWith('.')) return false
        val name = normalise(host)
        if (name.isEmpty()) return false
        return patterns.any { pattern ->
            if (pattern.startsWith("*.")) name.endsWith(pattern.substring(1)) && name.length > pattern.length - 1 else name == pattern
        }
    }

    private fun normalise(host: String) = host.trim().trimEnd('.').lowercase(Locale.ROOT)

    companion object {
        val BUILT_IN = listOf("fcm.googleapis.com", "web.push.apple.com", "*.push.apple.com", "*.push.services.mozilla.com", "*.notify.windows.com")
    }
}

/**
 * The Web Push [PushSender] (RFC 8030 delivery, RFC 8291 encryption, RFC 8292 VAPID) over [OutboundHttp] (one deadline, no
 * redirects). Only an https endpoint on an allowed push-service host is accepted, at subscribe and again at send (A3.2).
 * Nothing about the type leaves in clear text (A3.1): no `Topic` header, the one TTL of the message. The endpoint is a
 * capability URL: only its host is ever logged; p256dh and auth never.
 */
class WebPushSender(
    private val keys: VapidKeyStore,
    private val http: OutboundHttp,
    private val mapper: JsonMapper,
    private val properties: PushProperties,
    private val clock: Clock,
    private val relay: PushRelay = PushRelay.parse(properties.relay, properties.allowInsecureEndpoints),
) : PushSender {
    private val hosts = PushHosts(properties.extraHosts)

    /** Where a push goes: [viaRelay] is the project's relay (ADR 0050), else a browser's push service. */
    private class Target(val uri: URI, val viaRelay: Boolean)

    override fun accepts(endpoint: String, p256dh: String, auth: String): Boolean =
        target(endpoint) != null && validKeys(p256dh, auth)

    override fun viaRelay(endpoint: String): Boolean = relay.matches(endpoint)

    override fun send(device: PushDevice, message: PushMessage): PushResult {
        val target = target(device.endpoint) ?: return PushResult.Failed(null, PushFailure.INVALID_SUBSCRIPTION)
        val uri = target.uri
        if (!validKeys(device.p256dh, device.auth)) return PushResult.Failed(null, PushFailure.INVALID_KEYS)
        // ADR 0050 P3: a push to the relay has no VAPID key and no Authorization header (no `sub`, no `aud`: the relay learns nothing about whose server this is).
        val vapid = if (target.viaRelay) null else keys.keys() ?: return PushResult.Failed(null, PushFailure.NO_VAPID_KEY)
        val json = payloadJson(message.payload)
        if (json.size > MAX_PAYLOAD_BYTES) return PushResult.Failed(null, PushFailure.PAYLOAD_TOO_LARGE)
        val body = WebPushCrypto.encrypt(json, checkNotNull(Base64Url.decode(device.p256dh)), checkNotNull(Base64Url.decode(device.auth)), paddedSize = WebPushCrypto.PADDED_PLAINTEXT)
        val headers = linkedMapOf(
            "TTL" to message.ttl.seconds.toString(),
            "Urgency" to URGENCY,
            "Content-Encoding" to "aes128gcm",
            "Content-Type" to "application/octet-stream",
        )
        if (vapid != null) {
            val subject = properties.subject?.trim()?.takeIf { it.isNotEmpty() } ?: device.origin ?: FALLBACK_SUBJECT
            headers["Authorization"] = VapidJwt.authorization(vapid, uri, subject, clock.instant())
        }
        val status = try {
            http.sendBytes("POST", uri, headers, body, properties.sendTimeout).status
        } catch (e: OutboundException) {
            log.info("Push to {} not delivered: {}", uri.host, e.kind)
            return PushResult.Failed(null, PushFailure.UNREACHABLE)
        }
        log.debug("Push to {} answered {}", uri.host, status)
        return if (target.viaRelay) relayResult(status) else serviceResult(status)
    }

    private fun serviceResult(status: Int): PushResult = when (status) {
        in 200..299 -> PushResult.Accepted(status)
        404, 410 -> PushResult.Gone(status)
        400 -> PushResult.Failed(status, PushFailure.REJECTED)
        401, 403 -> PushResult.Failed(status, PushFailure.BAD_AUTH)
        413 -> PushResult.Failed(status, PushFailure.TOO_LARGE)
        429 -> PushResult.Failed(status, PushFailure.RATE_LIMITED)
        in 500..599 -> PushResult.Failed(status, PushFailure.SERVICE_ERROR)
        else -> PushResult.Failed(status, PushFailure.UNEXPECTED)
    }

    /**
     * ADR 0050 R5: only the relay's 201 is accepted and only its 410 (Apple's own "this token is gone") ends a device; 429 is "rate limited".
     * Everything else (400, 413, 200, 204, a redirect, 401, 403, 404, 5xx) is "try later": every push has the same size and headers, so such an
     * answer is about the relay or something in front of it, never about one phone. Never a deletion, never a switch off.
     */
    private fun relayResult(status: Int): PushResult = when (status) {
        201 -> PushResult.Accepted(status)
        410 -> PushResult.Gone(status)
        429 -> PushResult.Failed(status, PushFailure.RATE_LIMITED)
        in 500..599 -> PushResult.Failed(status, PushFailure.SERVICE_ERROR)
        else -> PushResult.Failed(status, PushFailure.UNEXPECTED)
    }

    /** ADR 0031 section 6: `{type, title, body, url, tag, actions?, activityId?}`. */
    fun payloadJson(payload: PushPayload): ByteArray {
        val json = linkedMapOf<String, Any>(
            "type" to payload.type,
            "title" to payload.title,
            "body" to payload.body,
            "url" to payload.url,
            "tag" to payload.tag,
        )
        if (payload.actions.isNotEmpty()) json["actions"] = payload.actions.map { mapOf("action" to it.action, "title" to it.title) }
        payload.activityId?.let { json["activityId"] = it }
        return mapper.writeValueAsBytes(json)
    }

    private fun validKeys(p256dh: String, auth: String): Boolean {
        val key = Base64Url.decode(p256dh)
        val secret = Base64Url.decode(auth)
        return key != null && P256.publicKey(key) != null && secret != null && secret.size == WebPushCrypto.AUTH_SECRET_BYTES
    }

    /**
     * The relay's own address (P4: raw text, see [PushRelay.matches]), else https (http only with [PushProperties.allowInsecureEndpoints])
     * on an allowed push-service host, no credentials, at most 2048 characters. An address on the relay's host that is not exactly a relay
     * address is refused, whatever `extra-hosts` says. Null for anything else.
     */
    private fun target(raw: String): Target? {
        if (raw.length > MAX_ENDPOINT || raw.any { it.isISOControl() || it.isWhitespace() }) return null
        val uri = try {
            URI(raw)
        } catch (_: URISyntaxException) {
            return null
        }
        if (relay.matches(raw)) return Target(uri, viaRelay = true)
        val scheme = uri.scheme?.lowercase()
        val schemeOk = scheme == "https" || (properties.allowInsecureEndpoints && scheme == "http")
        val host = uri.host
        val allowed = schemeOk && host != null && uri.rawUserInfo == null && !relay.isRelayHost(host) && hosts.allowed(host)
        return if (allowed) Target(uri, viaRelay = false) else null
    }

    companion object {
        /** ADR 0031 section 6: the payload is at most 2 KB before padding; it must leave room for the padding delimiter (A4.1, ADR 0050 P2). */
        const val MAX_PAYLOAD_BYTES = WebPushCrypto.MAX_MESSAGE
        const val MAX_ENDPOINT = 2048
        const val URGENCY = "normal"

        /** Only when neither the config nor the subscription has a subject (rows made before origins were stored). */
        const val FALLBACK_SUBJECT = "https://garmincoach.invalid"
        private val log = LoggerFactory.getLogger(WebPushSender::class.java)
    }
}
