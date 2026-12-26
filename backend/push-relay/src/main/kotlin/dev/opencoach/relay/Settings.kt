package dev.opencoach.relay

import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.nio.file.Files
import java.nio.file.Path
import java.security.AlgorithmParameters
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/** A setting that is missing or wrong. The message names the setting and never its value (ADR 0050 R2). */
internal class SettingsException(val setting: String, reason: String) : Exception("$setting $reason")

/** The signing key of Apple's `.p8` file. It signs and does nothing else; it has no way to print itself. */
internal class ApnsSigningKey private constructor(private val key: PrivateKey) {
    /** ES256 as a JWS wants it: the raw `r || s` form, which the JDK gives directly. */
    fun sign(data: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSAinP1363Format").run {
        initSign(key)
        update(data)
        sign()
    }

    override fun toString() = "ApnsSigningKey(redacted)"

    companion object {
        private const val MAX_FILE_BYTES = 16_384L
        private const val PEM_BEGIN = "-----BEGIN PRIVATE KEY-----"
        private const val PEM_END = "-----END PRIVATE KEY-----"

        private val p256: ECParameterSpec = AlgorithmParameters.getInstance("EC").run {
            init(ECGenParameterSpec("secp256r1"))
            getParameterSpec(ECParameterSpec::class.java)
        }

        /** @throws SettingsException naming [setting]; the file's content and the cause's message are never copied into it. */
        fun load(setting: String, file: Path): ApnsSigningKey {
            val text = try {
                if (Files.size(file) > MAX_FILE_BYTES) throw SettingsException(setting, "is not an EC P-256 private key in PKCS#8 PEM form (a .p8 file)")
                Files.readString(file)
            } catch (_: IOException) {
                throw SettingsException(setting, "cannot be read")
            } catch (_: RuntimeException) {
                throw SettingsException(setting, "cannot be read")
            }
            val notAKey = SettingsException(setting, "is not an EC P-256 private key in PKCS#8 PEM form (a .p8 file)")
            val begin = text.indexOf(PEM_BEGIN)
            val end = text.indexOf(PEM_END)
            if (begin < 0 || end < begin) throw notAKey
            val der = try {
                Base64.getMimeDecoder().decode(text.substring(begin + PEM_BEGIN.length, end))
            } catch (_: IllegalArgumentException) {
                throw notAKey
            }
            val key = try {
                KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(der))
            } catch (_: GeneralSecurityException) {
                throw notAKey
            }
            if (key !is ECPrivateKey || key.params.order != p256.order || key.params.curve != p256.curve) throw notAKey
            val signing = ApnsSigningKey(key)
            try {
                signing.sign(ByteArray(1))
            } catch (_: GeneralSecurityException) {
                throw notAKey
            }
            return signing
        }
    }
}

/** The settings of one start (ADR 0050 R2, R3, R6). [toString] holds no value that could be a secret. */
internal class RelaySettings(
    val key: ApnsSigningKey,
    val keyId: String,
    val teamId: String,
    val topic: String,
    /** `scheme://host[:port]` of Apple, without a trailing slash. */
    val appleOrigin: String,
    val clientAddressHeader: String?,
    val bind: String,
    val port: Int,
) {
    override fun toString() = "RelaySettings(redacted)"

    companion object {
        const val DEFAULT_APPLE_HOST = "https://api.push.apple.com"
        const val DEFAULT_BIND = "127.0.0.1"
        const val DEFAULT_PORT = 8095
        private const val MAX_PORT = 65_535
        private val ID = Regex("[A-Za-z0-9]{1,32}")
        private val TOPIC = Regex("[A-Za-z0-9.-]{1,255}")
        private val HEADER_NAME = Regex("[A-Za-z0-9-]{1,64}")
        private val LOOPBACK_HOSTS = setOf("127.0.0.1", "localhost", "[::1]")

        /** @throws SettingsException with a message that names the setting and holds no value. */
        fun parse(env: Map<String, String>): RelaySettings {
            fun value(name: String) = env[name]?.takeIf { it.isNotBlank() }
            fun required(name: String) = value(name) ?: throw SettingsException(name, "is not set")

            val keyFile = required("RELAY_APNS_KEY_FILE")
            val keyId = required("RELAY_APNS_KEY_ID")
            val teamId = required("RELAY_APNS_TEAM_ID")
            val topic = required("RELAY_APNS_TOPIC")
            // These go into a JWT and a header unescaped: a strict form keeps that true by construction.
            if (!ID.matches(keyId)) throw SettingsException("RELAY_APNS_KEY_ID", "must be letters and digits only")
            if (!ID.matches(teamId)) throw SettingsException("RELAY_APNS_TEAM_ID", "must be letters and digits only")
            if (!TOPIC.matches(topic)) throw SettingsException("RELAY_APNS_TOPIC", "must be a bundle identifier")
            val origin = origin(value("RELAY_APNS_HOST") ?: DEFAULT_APPLE_HOST)
            val header = value("RELAY_CLIENT_ADDRESS_HEADER")?.trim()
            if (header != null && !HEADER_NAME.matches(header)) throw SettingsException("RELAY_CLIENT_ADDRESS_HEADER", "must be a header name")
            val port = value("RELAY_PORT")?.let { text ->
                text.toIntOrNull()?.takeIf { it in 0..MAX_PORT } ?: throw SettingsException("RELAY_PORT", "must be a port number (0-65535)")
            } ?: DEFAULT_PORT
            // Last: the first four are what a person forgets, and an unreadable file is the likeliest mount mistake.
            val key = ApnsSigningKey.load("RELAY_APNS_KEY_FILE", Path.of(keyFile))
            return RelaySettings(key, keyId, teamId, topic, origin, header, value("RELAY_BIND") ?: DEFAULT_BIND, port)
        }

        /** https only; http only for a loopback host (tests). An origin has no path, query, fragment or user info. */
        private fun origin(text: String): String {
            val bad = SettingsException("RELAY_APNS_HOST", "must be an https origin (http only for a loopback host)")
            val uri = try {
                URI(text.trim())
            } catch (_: URISyntaxException) {
                throw bad
            }
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase() ?: throw bad
            if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) throw bad
            if (!uri.rawPath.isNullOrEmpty() && uri.rawPath != "/") throw bad
            if (scheme != "https" && !(scheme == "http" && host in LOOPBACK_HOSTS)) throw bad
            return "$scheme://$host" + (if (uri.port != -1) ":${uri.port}" else "")
        }
    }
}
