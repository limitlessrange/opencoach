package dev.garmincoach.app.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat

/** Opaque session tokens (ADR 0018 section 2): 32 random bytes as base64url; only the SHA-256 is stored. */
object SessionTokens {
    private val random = SecureRandom()
    private const val BYTES = 32
    const val MAX_LENGTH = 128

    fun generate(): String {
        val bytes = ByteArray(BYTES)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun sha256Hex(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)).let { HexFormat.of().formatHex(it) }
}
