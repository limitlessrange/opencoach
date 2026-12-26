package dev.opencoach.app.push

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Base64url without padding (RFC 7515 section 2), the encoding of every Web Push key and the JWT. Decoding accepts padding and standard base64. */
object Base64Url {
    fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** Null when [text] is not base64 (url-safe or standard, padded or not). */
    fun decode(text: String): ByteArray? = try {
        Base64.getUrlDecoder().decode(text.trim().replace('+', '-').replace('/', '_').trimEnd('='))
    } catch (_: IllegalArgumentException) {
        null
    }
}

/**
 * NIST P-256 with JDK classes only (ADR 0031 section 4, rulings L4): the curve parameters come from the JDK's `secp256r1`;
 * the uncompressed point encoding (X9.62, 65 bytes) and the on-curve check of a received key are here, and the public point
 * of a private scalar (a VAPID key from a file holds only the scalar) is a plain double-and-add: run once per key, never on
 * data from outside.
 */
object P256 {
    val params: ECParameterSpec = AlgorithmParameters.getInstance("EC").run {
        init(ECGenParameterSpec("secp256r1"))
        getParameterSpec(ECParameterSpec::class.java)
    }
    private val p: BigInteger = (params.curve.field as ECFieldFp).p
    private val a: BigInteger = params.curve.a
    private val b: BigInteger = params.curve.b
    private const val COORDINATE = 32
    const val UNCOMPRESSED = 65

    fun generate(random: SecureRandom = SecureRandom()): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    /** The 65-byte uncompressed point `0x04 || X || Y`. */
    fun encode(point: ECPoint): ByteArray = byteArrayOf(4) + fixed(point.affineX) + fixed(point.affineY)

    fun encode(key: ECPublicKey): ByteArray = encode(key.w)

    /** The 32-byte big-endian scalar of [key]. */
    fun scalar(key: ECPrivateKey): ByteArray = fixed(key.s)

    /** A public key from its uncompressed encoding; null when it is not a point on P-256 (wrong length, prefix or curve). */
    fun publicKey(encoded: ByteArray): ECPublicKey? {
        if (encoded.size != UNCOMPRESSED || encoded[0] != 4.toByte()) return null
        val x = BigInteger(1, encoded.copyOfRange(1, 1 + COORDINATE))
        val y = BigInteger(1, encoded.copyOfRange(1 + COORDINATE, UNCOMPRESSED))
        if (x >= p || y >= p || y.pow(2).mod(p) != x.pow(3).add(a.multiply(x)).add(b).mod(p)) return null
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), params)) as ECPublicKey
    }

    /** The private key of the 32-byte scalar [d]; null when it is not in 1..n-1. */
    fun privateKey(d: ByteArray): ECPrivateKey? {
        val s = BigInteger(1, d)
        if (d.size != COORDINATE || s.signum() == 0 || s >= params.order) return null
        return KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(s, params)) as ECPrivateKey
    }

    /** d·G. */
    fun publicPoint(key: ECPrivateKey): ECPoint {
        var result = ECPoint.POINT_INFINITY
        var addend = params.generator
        var k = key.s
        while (k.signum() > 0) {
            if (k.testBit(0)) result = add(result, addend)
            addend = add(addend, addend)
            k = k.shiftRight(1)
        }
        return result
    }

    private fun add(one: ECPoint, two: ECPoint): ECPoint {
        if (one == ECPoint.POINT_INFINITY) return two
        if (two == ECPoint.POINT_INFINITY) return one
        val slope = if (one.affineX == two.affineX) {
            if (one.affineY.add(two.affineY).mod(p).signum() == 0) return ECPoint.POINT_INFINITY
            one.affineX.pow(2).multiply(BigInteger.valueOf(3)).add(a).multiply(one.affineY.shiftLeft(1).modInverse(p)).mod(p)
        } else {
            two.affineY.subtract(one.affineY).multiply(two.affineX.subtract(one.affineX).modInverse(p)).mod(p)
        }
        val x = slope.pow(2).subtract(one.affineX).subtract(two.affineX).mod(p)
        val y = slope.multiply(one.affineX.subtract(x)).subtract(one.affineY).mod(p)
        return ECPoint(x, y)
    }

    private fun fixed(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return when {
            bytes.size == COORDINATE -> bytes
            bytes.size > COORDINATE -> bytes.copyOfRange(bytes.size - COORDINATE, bytes.size)
            else -> ByteArray(COORDINATE - bytes.size) + bytes
        }
    }
}

/**
 * Message encryption for Web Push (RFC 8291) in the `aes128gcm` content coding (RFC 8188), one record, JDK crypto only:
 * ECDH P-256, HKDF-SHA-256 (written out with HMAC: extract and one expand block), AES-128-GCM. Tested byte for byte with
 * the RFC 8291 Appendix A vector.
 */
object WebPushCrypto {
    const val RECORD_SIZE = 4096
    const val AUTH_SECRET_BYTES = 16
    private const val SALT_BYTES = 16
    private const val TAG_BYTES = 16
    private const val KEY_BYTES = 16
    private const val NONCE_BYTES = 12
    private val random = SecureRandom()

    /**
     * ADR 0031 A4.1: every record's plaintext is padded to this many bytes (the message, the 0x02 delimiter, zeros), so every
     * push has the same size on the wire. The record is 2048 + 16 bytes, the body 2150 (2868 in base64): inside the 4 KB of the push
     * services, and of Apple's message once the relay has wrapped it (ADR 0050 P2, which amends A4.1: it was 3072).
     */
    const val PADDED_PLAINTEXT = 2048

    /** The longest message that fits [PADDED_PLAINTEXT] with its delimiter. */
    const val MAX_MESSAGE = PADDED_PLAINTEXT - 1

    /**
     * The body of the push request: header (salt, rs, keyid = [serverKeys]' public key) and the one encrypted record. The
     * record's plaintext is [plaintext], 0x02 and zero bytes up to [paddedSize] (RFC 8188 section 2); null = no padding
     * (only the RFC 8291 Appendix A vector test).
     */
    fun encrypt(
        plaintext: ByteArray,
        userAgentPublic: ByteArray,
        authSecret: ByteArray,
        paddedSize: Int? = PADDED_PLAINTEXT,
        serverKeys: KeyPair = P256.generate(random),
        salt: ByteArray = ByteArray(SALT_BYTES).also(random::nextBytes),
    ): ByteArray {
        val uaKey = requireNotNull(P256.publicKey(userAgentPublic)) { "The subscription key is not a P-256 point" }
        require(authSecret.size == AUTH_SECRET_BYTES) { "The auth secret is 16 bytes" }
        require(salt.size == SALT_BYTES) { "The salt is 16 bytes" }
        val recordPlaintext = (paddedSize ?: (plaintext.size + 1))
        require(plaintext.size + 1 <= recordPlaintext) { "The message is longer than the padded size" }
        require(recordPlaintext + TAG_BYTES <= RECORD_SIZE) { "The message does not fit one record" }
        val serverPublic = P256.encode(serverKeys.public as ECPublicKey)

        val ecdhSecret = KeyAgreement.getInstance("ECDH").run {
            init(serverKeys.private)
            doPhase(uaKey, true)
            generateSecret()
        }
        val prkKey = hmac(authSecret, ecdhSecret)
        val keyInfo = ascii("WebPush: info") + ZERO + userAgentPublic + serverPublic
        val ikm = hmac(prkKey, keyInfo + ONE)
        val prk = hmac(salt, ikm)
        val cek = hmac(prk, ascii("Content-Encoding: aes128gcm") + ZERO + ONE).copyOf(KEY_BYTES)
        val nonce = hmac(prk, ascii("Content-Encoding: nonce") + ZERO + ONE).copyOf(NONCE_BYTES)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
        val record = cipher.doFinal(plaintext + LAST_RECORD + ByteArray(recordPlaintext - plaintext.size - 1))

        val header = ByteBuffer.allocate(SALT_BYTES + 4 + 1 + serverPublic.size)
            .put(salt).putInt(RECORD_SIZE).put(serverPublic.size.toByte()).put(serverPublic).array()
        return header + record
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.US_ASCII)

    private val ZERO = byteArrayOf(0)
    private val ONE = byteArrayOf(1)

    /** 0x02: the padding delimiter of the last (and only) record. */
    private val LAST_RECORD = byteArrayOf(2)
}
