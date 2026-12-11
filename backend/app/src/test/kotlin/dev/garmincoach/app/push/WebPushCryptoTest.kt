package dev.garmincoach.app.push

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigInteger
import java.net.URI
import java.security.KeyPair
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.time.Instant
import java.util.Base64

/** ADR 0031 section 4 (rulings L4): RFC 8291 encryption byte for byte against Appendix A, P-256 with JDK classes, RFC 8292 VAPID. */
class WebPushCryptoTest {

    private fun b64(text: String): ByteArray = checkNotNull(Base64Url.decode(text.replace(" ", "")))

    // RFC 8291 section 5 and Appendix A, copied from the RFC (the base64url values with their line breaks removed).
    private val plaintext = b64("V2hlbiBJIGdyb3cgdXAsIEkgd2FudCB0byBiZSBhIHdhdGVybWVsb24")
    private val asPublic = b64("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIg Dll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8")
    private val asPrivate = b64("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw")
    private val uaPublic = b64("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcx aOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4")
    private val salt = b64("DGv6ra1nlYgDCS1FRnbzlw")
    private val authSecret = b64("BTBZMqHH6r4Tts7J_aSIgg")
    private val header = b64("DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z 9KsN6nGRTbVYI_c7VJSPQTBtkgcy27ml mlMoZIIgDll6e3vCYLocInmYWAmS6Tlz AC8wEqKK6PBru3jl7A8")
    private val ciphertext = b64("8pfeW0KbunFT06SuDKoJH9Ql87S1QUrd irN6GcG7sFz1y1sqLgVi1VhjVkHsUoEs bI_0LpXMuGvnzQ")
    private val section5Body = b64(
        "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27ml" +
            "mlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPT" +
            "pK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN",
    )

    private fun serverKeys(): KeyPair {
        val private = checkNotNull(P256.privateKey(asPrivate))
        val public = checkNotNull(P256.publicKey(asPublic))
        return KeyPair(public, private)
    }

    @Test
    fun `the RFC 8291 Appendix A vector encrypts byte for byte to the header plus ciphertext and to the section 5 body`() {
        // The vector is unpadded; every real push is padded (A4.1), so the padding is switched off here only.
        val body = WebPushCrypto.encrypt(plaintext, uaPublic, authSecret, paddedSize = null, serverKeys = serverKeys(), salt = salt)

        assertThat(String(plaintext, Charsets.US_ASCII)).isEqualTo("When I grow up, I want to be a watermelon")
        assertThat(header).hasSize(86)
        assertThat(body).isEqualTo(header + ciphertext)
        assertThat(body).isEqualTo(section5Body)
        // 86 header + 41 plaintext + 1 delimiter + 16 tag. (Section 5 says "Content-Length: 145"; its own body decodes to 144.)
        assertThat(body).hasSize(144)
    }

    @Test
    fun `A4_1 by default every plaintext is padded to 3072 bytes, so a short and a long message give the same body length`() {
        val short = WebPushCrypto.encrypt(byteArrayOf(1), uaPublic, authSecret, serverKeys = serverKeys(), salt = salt)
        val long = WebPushCrypto.encrypt(ByteArray(WebPushCrypto.MAX_MESSAGE) { 7 }, uaPublic, authSecret, serverKeys = serverKeys(), salt = salt)
        assertThat(short).hasSize(86 + 3072 + 16)
        assertThat(long).hasSize(short.size)
        assertThat(short.copyOf(86)).describedAs("the same header").isEqualTo(header)
        assertThatThrownBy { WebPushCrypto.encrypt(ByteArray(3072), uaPublic, authSecret, serverKeys = serverKeys(), salt = salt) }
            .describedAs("no room for the delimiter").isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `the public point derived from the RFC's private keys is the RFC's public key, and from JDK-generated pairs too`() {
        assertThat(checkNotNull(VapidKeyPair.of(asPrivate)).publicKey).isEqualTo(asPublic)
        assertThat(checkNotNull(VapidKeyPair.of(b64("q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94"))).publicKey).isEqualTo(uaPublic)
        repeat(20) {
            val pair = P256.generate()
            val derived = checkNotNull(VapidKeyPair.of(P256.scalar(pair.private as ECPrivateKey)))
            assertThat(derived.publicKey).isEqualTo(P256.encode(pair.public as ECPublicKey))
        }
    }

    @Test
    fun `a received key must be a 65-byte uncompressed point on P-256`() {
        assertThat(P256.publicKey(uaPublic)).isNotNull()
        assertThat(P256.publicKey(uaPublic.copyOf(64))).isNull()
        assertThat(P256.publicKey(byteArrayOf(3) + uaPublic.copyOfRange(1, 65))).isNull()
        val offCurve = uaPublic.copyOf().also { it[64] = (it[64] + 1).toByte() }
        assertThat(P256.publicKey(offCurve)).isNull()
        assertThat(P256.privateKey(ByteArray(32))).describedAs("zero").isNull()
        assertThat(P256.privateKey(ByteArray(31) { 1 })).isNull()
    }

    @Test
    fun `base64url decodes padded, unpadded and standard alphabets and refuses junk`() {
        val bytes = byteArrayOf(-5, -1, 0, 62, 63)
        assertThat(Base64Url.decode(Base64Url.encode(bytes))).isEqualTo(bytes)
        assertThat(Base64Url.decode(Base64.getEncoder().encodeToString(bytes))).isEqualTo(bytes)
        assertThat(Base64Url.encode(bytes)).doesNotContain("=", "+", "/")
        assertThat(Base64Url.decode("not base64 !")).isNull()
    }

    @Test
    fun `the VAPID header carries an ES256 JWT that verifies with the public key, with aud, exp and sub`() {
        val keys = checkNotNull(VapidKeyPair.of(asPrivate))
        val now = Instant.parse("2026-12-02T10:00:00Z")
        val header = VapidJwt.authorization(keys, URI("https://fcm.googleapis.com:443/fcm/send/abc"), "mailto:push@example.org", now)

        assertThat(header).startsWith("vapid t=").endsWith(", k=${Base64Url.encode(asPublic)}")
        val jwt = header.removePrefix("vapid t=").substringBefore(", k=")
        val (head, claims, signature) = jwt.split('.')
        assertThat(String(b64(head))).isEqualTo("""{"typ":"JWT","alg":"ES256"}""")
        // A3.8: the aud is the RFC 6454 origin, so the default port :443 is left out.
        assertThat(String(b64(claims))).isEqualTo("""{"aud":"https://fcm.googleapis.com","exp":${now.epochSecond + 12 * 3600},"sub":"mailto:push@example.org"}""")
        val raw = b64(signature)
        assertThat(raw).hasSize(64)
        val verified = Signature.getInstance("SHA256withECDSAinP1363Format").run {
            initVerify(P256.publicKey(asPublic))
            update("$head.$claims".toByteArray())
            verify(raw)
        }
        assertThat(verified).isTrue()
        assertThat(BigInteger(1, raw.copyOf(32)).signum()).isPositive()
        assertThat(VapidJwt.audience(URI("https://web.push.apple.com/QGuQyavXutnMH"))).isEqualTo("https://web.push.apple.com")
        assertThat(VapidJwt.audience(URI("https://Push.Example.org:8443/x"))).describedAs("another port stays").isEqualTo("https://push.example.org:8443")
        assertThat(VapidJwt.audience(URI("http://127.0.0.1:80/x"))).isEqualTo("http://127.0.0.1")
        assertThat(VapidJwt.token(keys, "https://x", "a\"b", now).split('.')[1].let { String(b64(it)) }).contains("\"sub\":\"a\\\"b\"")
    }

    @Test
    fun `the key pair never prints its private key`() {
        val keys = checkNotNull(VapidKeyPair.of(asPrivate))
        assertThat(keys.toString()).doesNotContain(Base64Url.encode(asPrivate)).contains(Base64Url.encode(asPublic))
    }
}
