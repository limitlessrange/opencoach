package dev.garmincoach.app.push

import dev.garmincoach.app.integrations.SealedSecret
import dev.garmincoach.app.integrations.SecretsKeyProvider
import dev.garmincoach.app.integrations.SecretsState
import dev.garmincoach.app.persistence.JdbcServerSettings
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.time.Clock
import java.time.Instant

/** The server's VAPID key pair (RFC 8292). [publicKey] is the 65-byte uncompressed point; the private key never leaves this class but to sign. */
class VapidKeyPair(internal val privateKey: ECPrivateKey, val publicKey: ByteArray) {
    val publicKeyBase64Url: String get() = Base64Url.encode(publicKey)

    override fun toString() = "VapidKeyPair(public=$publicKeyBase64Url)"

    companion object {
        /** The pair of the private scalar [d] (32 bytes); null when it is not a valid P-256 scalar. */
        fun of(d: ByteArray): VapidKeyPair? {
            val key = P256.privateKey(d) ?: return null
            return VapidKeyPair(key, P256.encode(P256.publicPoint(key)))
        }
    }
}

/**
 * The VAPID `Authorization` header of RFC 8292: `vapid t=<JWT>, k=<public key>`, the JWT ES256-signed (JDK
 * `SHA256withECDSAinP1363Format` gives the JOSE `r || s` form directly) with `aud` = the push service's origin, `exp` and `sub`.
 */
object VapidJwt {
    /** RFC 8292 section 2: at most 24 h ahead. */
    val LIFETIME: java.time.Duration = java.time.Duration.ofHours(12)

    fun authorization(keys: VapidKeyPair, endpoint: URI, subject: String, now: Instant): String =
        "vapid t=${token(keys, audience(endpoint), subject, now.plus(LIFETIME))}, k=${keys.publicKeyBase64Url}"

    /** The RFC 6454 origin of the endpoint (A3.8): `scheme://host`, with the port only when it is not the scheme's default. */
    fun audience(endpoint: URI): String {
        val scheme = endpoint.scheme.lowercase()
        val defaultPort = when (scheme) {
            "https" -> HTTPS_PORT
            "http" -> HTTP_PORT
            else -> -1
        }
        val port = endpoint.port.takeIf { it != -1 && it != defaultPort }
        return "$scheme://${endpoint.host.lowercase()}" + (port?.let { ":$it" } ?: "")
    }

    private const val HTTPS_PORT = 443
    private const val HTTP_PORT = 80

    fun token(keys: VapidKeyPair, audience: String, subject: String, expiresAt: Instant): String {
        val header = Base64Url.encode("""{"typ":"JWT","alg":"ES256"}""".toByteArray(Charsets.UTF_8))
        val claims = Base64Url.encode("""{"aud":${json(audience)},"exp":${expiresAt.epochSecond},"sub":${json(subject)}}""".toByteArray(Charsets.UTF_8))
        val signature = Signature.getInstance("SHA256withECDSAinP1363Format").run {
            initSign(keys.privateKey)
            update("$header.$claims".toByteArray(Charsets.US_ASCII))
            sign()
        }
        return "$header.$claims.${Base64Url.encode(signature)}"
    }

    private fun json(text: String): String = buildString {
        append('"')
        for (c in text) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }
}

/**
 * Where the VAPID key pair comes from (ADR 0031 section 4, rulings L3), resolved on first use and kept:
 * - `garmincoach.push.vapid-private-key-file` (env `OPENCOACH_VAPID_PRIVATE_KEY_FILE`) when set: the file holds the private
 *   scalar as base64url (32 bytes, the form `web-push generate-vapid-keys` prints); the public key is derived;
 * - else `server_setting` `push.vapid.privateKey`, sealed with the secrets key (AES-GCM, `Secrets.kt`), generated on first
 *   use (insert-if-absent, so two instances agree on one key).
 * Unavailable (null) when the file is unreadable or invalid, the secrets key is unusable, or the stored key does not open:
 * a stored key is never replaced (every subscription was made with it). The private key is never logged or returned.
 */
class VapidKeyStore(
    private val settings: JdbcServerSettings,
    private val secrets: SecretsKeyProvider,
    private val keyFile: Path?,
    private val clock: Clock,
) {
    @Volatile private var resolved: VapidKeyPair? = null

    fun keys(): VapidKeyPair? {
        resolved?.let { return it }
        return synchronized(this) { resolved ?: resolve()?.also { resolved = it } }
    }

    private fun resolve(): VapidKeyPair? {
        if (keyFile != null) return fromFile(keyFile)
        val cipher = (secrets.state() as? SecretsState.Ready)?.cipher ?: run {
            log.warn("Push is off: the secrets key is not usable, so the VAPID key cannot be stored")
            return null
        }
        settings.get(SETTING)?.let { return open(it, cipher) }
        val generated = P256.generate()
        val d = Base64Url.encode(P256.scalar(generated.private as ECPrivateKey))
        val sealed = cipher.seal(d, SERVER, SETTING)
        settings.putSecretIfAbsent(SETTING, "$VERSION:${Base64Url.encode(sealed.nonce)}:${Base64Url.encode(sealed.ciphertext)}", clock.instant())
        log.info("Generated the VAPID key pair for push notifications")
        return settings.get(SETTING)?.let { open(it, cipher) }
    }

    private fun open(stored: String, cipher: dev.garmincoach.app.integrations.SecretCipher): VapidKeyPair? {
        val parts = stored.split(':')
        val nonce = parts.getOrNull(1)?.let(Base64Url::decode)
        val text = parts.getOrNull(2)?.let(Base64Url::decode)
        val pair = if (parts.size == 3 && parts[0] == VERSION && nonce != null && text != null) {
            cipher.open(SealedSecret(nonce, text), SERVER, SETTING)?.let(Base64Url::decode)?.let(VapidKeyPair::of)
        } else {
            null
        }
        if (pair == null) log.warn("Push is off: the stored VAPID key does not open with the current secrets key")
        return pair
    }

    private fun fromFile(file: Path): VapidKeyPair? {
        val text = try {
            Files.readString(file).trim()
        } catch (e: IOException) {
            log.warn("Push is off: the VAPID private key file cannot be read ({})", e.javaClass.simpleName)
            return null
        }
        val pair = Base64Url.decode(text)?.let(VapidKeyPair::of)
        if (pair == null) log.warn("Push is off: the VAPID private key file does not hold a base64url P-256 private key")
        return pair
    }

    companion object {
        const val SETTING = "push.vapid.privateKey"
        private const val VERSION = "v1"

        /** The "owner" in the sealed value's associated data: the server, not a user (user ids are positive). */
        private const val SERVER = 0L
        private val log = LoggerFactory.getLogger(VapidKeyStore::class.java)
    }
}
