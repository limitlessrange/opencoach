package dev.garmincoach.app.web

import dev.garmincoach.app.feedback.FeedbackImages
import dev.garmincoach.app.feedback.containsBytes
import dev.garmincoach.core.coach.port.ModelImage
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.awt.Color
import javax.imageio.ImageIO

/** ADR 0032 section 3: [Photos.reencodeJpeg] keeps the pixels and nothing else: no Exif, no GPS, alpha on white, in memory, JPEG out. */
class PhotosReencodeTest {

    private fun read(bytes: ByteArray) = checkNotNull(ImageIO.read(ByteArrayInputStream(bytes)))

    @Test
    fun `a jpeg with an exif block comes out as jpeg without it`() {
        val original = FeedbackImages.jpegWithExif()

        val out = Photos.reencodeJpeg(checkNotNull(Photos.check(PhotoBody("image/jpeg", FeedbackImages.base64(original)))))

        assertThat(out.take(3)).containsExactly(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
        assertThat(out.containsBytes("Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1))).isFalse()
        assertThat(out.containsBytes(FeedbackImages.GPS_MARKER.toByteArray(Charsets.ISO_8859_1))).isFalse()
        val image = read(out)
        assertThat(image.width).isEqualTo(64)
        assertThat(image.height).isEqualTo(48)
    }

    @Test
    fun `a transparent png goes onto white`() {
        val out = Photos.reencodeJpeg(ModelImage("image/png", FeedbackImages.transparentPng()))

        val corner = Color(read(out).getRGB(2, 2))
        assertThat(listOf(corner.red, corner.green, corner.blue)).allSatisfy { assertThat(it).isGreaterThan(240) }
        val inside = Color(read(out).getRGB(32, 24))
        assertThat(inside.blue).isGreaterThan(inside.red) // the opaque blue rectangle is still there
    }

    @Test
    fun `an unchecked image over 2048 px, over 1_5 MB or with a mismatching type is PhotoInvalid before any decode`() {
        val tooWide = FeedbackImages.png(Photos.MAX_EDGE + 1, 8)
        assertThatThrownBy { Photos.reencodeJpeg(ModelImage("image/png", tooWide)) }.isInstanceOf(PhotoInvalidException::class.java)
        val tooBig = FeedbackImages.png() + ByteArray(Photos.MAX_BYTES)
        assertThatThrownBy { Photos.reencodeJpeg(ModelImage("image/png", tooBig)) }.isInstanceOf(PhotoInvalidException::class.java)
        assertThatThrownBy { Photos.reencodeJpeg(ModelImage("image/jpeg", FeedbackImages.png())) }.isInstanceOf(PhotoInvalidException::class.java)
        assertThatThrownBy { Photos.reencodeJpeg(ModelImage("image/gif", FeedbackImages.png())) }.isInstanceOf(PhotoInvalidException::class.java)
    }

    @Test
    fun `bytes that are not an image are PhotoInvalid`() {
        assertThatThrownBy { Photos.reencodeJpeg(ModelImage("image/jpeg", byteArrayOf(1, 2, 3))) }.isInstanceOf(PhotoInvalidException::class.java)
    }
}
