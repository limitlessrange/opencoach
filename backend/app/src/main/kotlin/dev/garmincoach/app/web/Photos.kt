package dev.garmincoach.app.web

import dev.garmincoach.core.coach.port.ModelImage
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.imageio.stream.MemoryCacheImageOutputStream

/** ADR 0029 section 5: `photo` of `POST /api/food/estimate` and `POST /api/coach/messages`. [data] is standard base64 of the JPEG or PNG. */
data class PhotoBody(val mimeType: String? = null, val data: String? = null) {
    // The body is never printed: a data class would put the whole image in a log line or an exception message.
    override fun toString() = "PhotoBody(${mimeType ?: "null"}, ${data?.length ?: 0} chars)"
}

/** 400 `PHOTO_INVALID`: the message is fixed text, never a detail of the photo. */
class PhotoInvalidException : RuntimeException("The photo must be a JPEG or PNG of at most 1.5 MB and 2048 px")

/**
 * ADR 0029 section 5: the checks of a photo before anything else happens: JPEG or PNG by its magic bytes (and the declared
 * type must agree), at most [MAX_BYTES] decoded, at most [MAX_EDGE] px on the long edge, and decodable. `javax.imageio` stays here:
 * core only ever sees the checked [ModelImage]. The photo is not kept anywhere; the caller passes it on for one model call.
 */
object Photos {
    const val MAX_BYTES = 1_500_000
    const val MAX_EDGE = 2048
    private const val SUBSAMPLE = 8
    private const val JPEG_QUALITY = 0.85f
    private val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** Null when [photo] is null. @throws PhotoInvalidException */
    fun check(photo: PhotoBody?): ModelImage? {
        if (photo == null) return null
        val mime = photo.mimeType
        val encoded = photo.data
        if (encoded.isNullOrEmpty() || (mime != "image/jpeg" && mime != "image/png")) throw PhotoInvalidException()
        if (encoded.length > MAX_BYTES / 3 * 4 + 4) throw PhotoInvalidException() // decoded size is known to be too large: do not decode it
        val bytes = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            throw PhotoInvalidException()
        }
        return checkedImage(mime, bytes)
    }

    /** Size, magic bytes (they must agree with [mime]) and dimensions of decoded [bytes]. @throws PhotoInvalidException */
    private fun checkedImage(mime: String, bytes: ByteArray): ModelImage {
        if (bytes.size > MAX_BYTES) throw PhotoInvalidException()
        val magic = when (mime) {
            "image/jpeg" -> JPEG
            "image/png" -> PNG
            else -> throw PhotoInvalidException()
        }
        if (bytes.size < magic.size || !bytes.copyOfRange(0, magic.size).contentEquals(magic)) throw PhotoInvalidException()
        checkDimensions(bytes)
        return ModelImage(mime, bytes)
    }

    /**
     * ADR 0032 section 3: a checked [image] decoded in memory and written again as JPEG (quality [JPEG_QUALITY]) with NO metadata: EXIF, GPS and
     * every other APP block of the original are gone because only the pixels are copied. A transparent PNG goes on white. Memory streams on
     * purpose (no `imageio*.tmp` file). The image is checked here again (size, magic bytes, dimensions) BEFORE the full decode, so no caller can
     * hand an unchecked image to the decoder (ADR 0032 section 11.3). @throws PhotoInvalidException when the image is not valid or cannot be decoded.
     */
    fun reencodeJpeg(image: ModelImage): ByteArray {
        val decoded = decode(checkedImage(image.mimeType, image.bytes).bytes)
        val flat = BufferedImage(decoded.width, decoded.height, BufferedImage.TYPE_INT_RGB)
        val g = flat.createGraphics()
        try {
            g.color = Color.WHITE
            g.fillRect(0, 0, flat.width, flat.height)
            g.drawImage(decoded, 0, 0, null)
        } finally {
            g.dispose()
        }
        val writer = ImageIO.getImageWritersByFormatName("jpeg").takeIf { it.hasNext() }?.next() ?: throw PhotoInvalidException()
        try {
            val out = ByteArrayOutputStream()
            MemoryCacheImageOutputStream(out).use { stream ->
                writer.output = stream
                val param = writer.defaultWriteParam.also {
                    it.compressionMode = ImageWriteParam.MODE_EXPLICIT
                    it.compressionQuality = JPEG_QUALITY
                }
                writer.write(null, IIOImage(flat, null, null), param)
            }
            return out.toByteArray()
        } catch (_: IOException) {
            throw PhotoInvalidException()
        } finally {
            writer.dispose()
        }
    }

    /** One full decode in memory (a memory-cache stream: no `imageio*.tmp` file). */
    private fun decode(bytes: ByteArray): BufferedImage {
        try {
            MemoryCacheImageInputStream(ByteArrayInputStream(bytes)).use { input ->
                val reader = ImageIO.getImageReaders(input).takeIf { it.hasNext() }?.next() ?: throw PhotoInvalidException()
                try {
                    reader.setInput(input, true, true)
                    return reader.read(0)
                } finally {
                    reader.dispose()
                }
            }
        } catch (_: IOException) {
            throw PhotoInvalidException()
        } catch (_: RuntimeException) {
            // ImageIO readers throw IllegalArgumentException/IndexOutOfBounds on corrupt data (and PhotoInvalidException above): all the same answer.
            throw PhotoInvalidException()
        }
    }

    /** The header gives the size, so an oversized image is refused before it is decoded; then one full decode proves that it is readable. */
    private fun checkDimensions(bytes: ByteArray) {
        try {
            // Memory cache on purpose: ImageIO.createImageInputStream would spool the photo to an imageio*.tmp file (ADR 0029 section 4: never stored).
            MemoryCacheImageInputStream(ByteArrayInputStream(bytes)).use { input ->
                val reader = ImageIO.getImageReaders(input).takeIf { it.hasNext() }?.next() ?: throw PhotoInvalidException()
                try {
                    reader.setInput(input, true, true)
                    val width = reader.getWidth(0)
                    val height = reader.getHeight(0)
                    if (width < 1 || height < 1 || maxOf(width, height) > MAX_EDGE) throw PhotoInvalidException()
                    // Subsampled decode: still proves the data is readable, at about 1/64 of the memory.
                    val param = reader.defaultReadParam.also { it.setSourceSubsampling(SUBSAMPLE, SUBSAMPLE, 0, 0) }
                    reader.read(0, param)
                } finally {
                    reader.dispose()
                }
            }
        } catch (_: IOException) {
            throw PhotoInvalidException()
        } catch (_: RuntimeException) {
            // ImageIO readers throw IllegalArgumentException/IndexOutOfBounds on corrupt data (and the checks above throw PhotoInvalidException): all the same answer.
            throw PhotoInvalidException()
        }
    }
}
