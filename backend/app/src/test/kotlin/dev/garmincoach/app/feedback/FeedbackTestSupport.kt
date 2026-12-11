package dev.garmincoach.app.feedback

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO

/** Test images for the feedback tests (ADR 0032 section 3). No real photo: a few coloured rectangles. */
internal object FeedbackImages {
    /** What a phone puts into a JPEG: an APP1 block that starts with `Exif\0\0` and carries a GPS-looking marker. */
    const val GPS_MARKER = "GPS-LAT-52.3702N-LON-4.8952E"

    private fun draw(type: Int, width: Int, height: Int): BufferedImage = BufferedImage(width, height, type).also { image ->
        val g = image.createGraphics()
        g.color = Color(200, 40, 40)
        g.fillRect(0, 0, width, height)
        g.color = Color(30, 90, 220)
        g.fillRect(width / 4, height / 4, width / 2, height / 2)
        g.dispose()
    }

    fun png(width: Int = 64, height: Int = 48): ByteArray = ByteArrayOutputStream().also { ImageIO.write(draw(BufferedImage.TYPE_INT_RGB, width, height), "png", it) }.toByteArray()

    /** A PNG whose top-left quarter is fully transparent. */
    fun transparentPng(): ByteArray {
        val image = draw(BufferedImage.TYPE_INT_ARGB, 64, 48)
        for (x in 0 until 32) for (y in 0 until 24) image.setRGB(x, y, 0x00000000)
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    fun plainJpeg(width: Int = 64, height: Int = 48): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(draw(BufferedImage.TYPE_INT_RGB, width, height), "jpg", it) }.toByteArray()

    /** [plainJpeg] with an Exif APP1 block (with a GPS marker inside) right after SOI, like a camera's file. */
    fun jpegWithExif(): ByteArray {
        val plain = plainJpeg()
        val payload = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + GPS_MARKER.toByteArray(Charsets.ISO_8859_1)
        val length = payload.size + 2
        val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + payload
        return plain.copyOfRange(0, 2) + app1 + plain.copyOfRange(2, plain.size)
    }

    fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
}

/** True when [haystack] contains [needle] as a byte sequence. */
internal fun ByteArray.containsBytes(needle: ByteArray): Boolean {
    if (needle.isEmpty()) return true
    outer@ for (i in 0..size - needle.size) {
        for (j in needle.indices) if (this[i + j] != needle[j]) continue@outer
        return true
    }
    return false
}
