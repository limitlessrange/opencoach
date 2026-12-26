package dev.opencoach.app.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * ADR 0049 section 3.1: TOTP as in RFC 6238 (HMAC-SHA-1, 6 digits, 30-second steps), with `javax.crypto.Mac` and nothing else. The secret is 20 random
 * bytes, shown as base32 without padding. Pure: no clock, no database; the caller gives the time and the last step it accepted.
 */
object Totp {
    const val STEP_SECONDS = 30L
    const val DIGITS = 6
    const val SECRET_BYTES = 20
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val random = SecureRandom()

    fun newSecret(): ByteArray = ByteArray(SECRET_BYTES).also(random::nextBytes)

    fun stepOf(at: Instant): Long = Math.floorDiv(at.epochSecond, STEP_SECONDS)

    /** The six digits of [step]: RFC 4226 dynamic truncation of HMAC-SHA-1 over the step as 8 big-endian bytes. */
    fun code(secret: ByteArray, step: Long): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(secret, "HmacSHA1"))
        val hash = mac.doFinal(ByteArray(8) { index -> (step ushr (56 - 8 * index)).toByte() })
        val offset = hash[hash.size - 1].toInt() and 0x0f
        val binary = ((hash[offset].toInt() and 0x7f) shl 24) or ((hash[offset + 1].toInt() and 0xff) shl 16) or
            ((hash[offset + 2].toInt() and 0xff) shl 8) or (hash[offset + 3].toInt() and 0xff)
        return (binary % 1_000_000).toString().padStart(DIGITS, '0')
    }

    /**
     * The step of [presented] among the step of [now] and the one before and after, or null: no match, or the matching step is not later than
     * [lastUsedStep] (a code is used once, and never an older one after a newer). All three are always computed and compared in constant time.
     */
    fun acceptedStep(secret: ByteArray, presented: String, now: Instant, lastUsedStep: Long?): Long? {
        val current = stepOf(now)
        var found: Long? = null
        for (step in current - 1..current + 1) {
            val expected = code(secret, step)
            val same = MessageDigest.isEqual(expected.toByteArray(Charsets.US_ASCII), presented.toByteArray(Charsets.US_ASCII))
            if (same && (lastUsedStep == null || step > lastUsedStep) && found == null) found = step
        }
        return found
    }

    fun base32(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size * 8 + 4) / 5)
        var buffer = 0
        var bits = 0
        for (byte in bytes) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                out.append(ALPHABET[(buffer shr (bits - 5)) and 31])
                bits -= 5
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        if (bits > 0) out.append(ALPHABET[(buffer shl (5 - bits)) and 31])
        return out.toString()
    }

    /** Null when [text] has a character outside the base32 alphabet. Padding is never there. */
    fun fromBase32(text: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (char in text) {
            val value = ALPHABET.indexOf(char)
            if (value < 0) return null
            buffer = (buffer shl 5) or value
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xff)
                bits -= 8
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        return out.toByteArray()
    }
}
