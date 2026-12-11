package dev.garmincoach.app.web

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.Random
import javax.imageio.ImageIO

/** ADR 0029 section 5: the photo checks (JPEG/PNG by magic bytes, 2048 px, 1.5 MB decoded, decodable) and the 2.5 MB body limit of the two routes. */
class PhotosTest {
    private fun image(width: Int, height: Int, format: String, noise: Boolean = false): ByteArray {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        if (noise) {
            val random = Random(7)
            for (x in 0 until width) for (y in 0 until height) img.setRGB(x, y, random.nextInt())
        }
        return ByteArrayOutputStream().also { check(ImageIO.write(img, format, it)) }.toByteArray()
    }

    private fun body(bytes: ByteArray, mime: String) = PhotoBody(mime, Base64.getEncoder().encodeToString(bytes))

    private fun invalid(photo: PhotoBody?) = assertThatThrownBy { Photos.check(photo) }.isInstanceOf(PhotoInvalidException::class.java)

    @Test
    fun `checking a photo writes nothing to disk, not even ImageIO's cache file (ADR 0029 section 4)`() {
        val jpeg = body(image(300, 200, "jpg"), "image/jpeg") // built before the cache directory is watched: writing a test image may use it
        val noisy = image(300, 200, "png", noise = true)
        val png = body(noisy, "image/png")
        val truncated = body(noisy.copyOf(noisy.size / 2), "image/png")
        val dir = java.nio.file.Files.createTempDirectory("photo-cache-test").toFile()
        val before = ImageIO.getCacheDirectory()
        val useCache = ImageIO.getUseCache()
        try {
            ImageIO.setUseCache(true)
            ImageIO.setCacheDirectory(dir)
            // ImageIO's file cache creates (and on close deletes) its temp file, so an empty directory afterwards proves nothing. The directory is
            // therefore removed: any attempt to spool the photo to disk fails, and a photo that is still accepted never touched the disk.
            check(dir.delete())

            assertThat(Photos.check(jpeg)).isNotNull
            assertThat(Photos.check(png)).isNotNull
            invalid(truncated) // refused for its content, not because the cache failed: a truncated image is the only reason left
            assertThat(dir).doesNotExist()
        } finally {
            ImageIO.setCacheDirectory(before)
            ImageIO.setUseCache(useCache)
            dir.deleteRecursively()
        }
    }

    @Test
    fun `no photo is no image`() {
        assertThat(Photos.check(null)).isNull()
    }

    @Test
    fun `a JPEG and a PNG within the limits are accepted and keep their bytes and type`() {
        val jpeg = image(300, 200, "jpg")
        val png = image(64, 64, "png")

        val a = Photos.check(body(jpeg, "image/jpeg"))
        val b = Photos.check(body(png, "image/png"))

        assertThat(a?.mimeType).isEqualTo("image/jpeg")
        assertThat(a?.bytes).isEqualTo(jpeg)
        assertThat(b?.mimeType).isEqualTo("image/png")
        assertThat(b?.bytes).isEqualTo(png)
    }

    @Test
    fun `2048 px on the long edge is the limit, either side`() {
        assertThat(Photos.check(body(image(2048, 10, "png"), "image/png"))).isNotNull
        assertThat(Photos.check(body(image(10, 2048, "png"), "image/png"))).isNotNull
        invalid(body(image(2049, 10, "png"), "image/png"))
        invalid(body(image(10, 2049, "png"), "image/png"))
    }

    @Test
    fun `1_5 MB decoded is the limit`() {
        val png = image(40, 40, "png")
        val atLimit = png.copyOf(Photos.MAX_BYTES) // the reader stops at IEND: trailing bytes do not matter
        val over = png.copyOf(Photos.MAX_BYTES + 1)

        assertThat(Photos.check(body(atLimit, "image/png"))).isNotNull
        invalid(body(over, "image/png"))
        invalid(body(image(800, 800, "png", noise = true), "image/png")) // a real photo-like image that is about 1.9 MB
    }

    @Test
    fun `something that is not a JPEG or PNG is refused, whatever its declared type`() {
        val png = image(20, 20, "png")
        val jpeg = image(20, 20, "jpg")
        invalid(body("GIF89a-not-an-image".toByteArray(), "image/jpeg"))
        invalid(body(png, "image/jpeg")) // magic bytes and the declared type must agree
        invalid(body(jpeg, "image/png"))
        invalid(body(png, "image/gif"))
        invalid(body(png, "IMAGE/PNG"))
        invalid(PhotoBody(null, Base64.getEncoder().encodeToString(png)))
        invalid(PhotoBody("image/png", null))
        invalid(PhotoBody("image/png", ""))
        invalid(PhotoBody("image/png", "%%% not base64 %%%"))
        invalid(PhotoBody())
    }

    @Test
    fun `a header with truncated or garbled data is not decodable`() {
        val png = image(200, 200, "png", noise = true)
        invalid(body(png.copyOf(png.size / 2), "image/png"))
        val jpeg = image(200, 200, "jpg", noise = true)
        invalid(body(jpeg.copyOf(60), "image/jpeg"))
        invalid(body(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0, 0, 0, 0), "image/jpeg"))
    }

    @Test
    fun `a base64 string far above the limit is refused before it is decoded, and PhotoBody never prints its data`() {
        invalid(PhotoBody("image/jpeg", "A".repeat(3_000_000)))
        assertThat(PhotoBody("image/jpeg", "SECRETDATA").toString()).doesNotContain("SECRETDATA")
    }

    // ------------------------------------------------------------------------------------------------ the body limit

    private fun post(path: String, content: ByteArray, declared: Boolean): Triple<MockHttpServletRequest, MockHttpServletResponse, MockFilterChain> {
        // A chunked request has no Content-Length: the mock would otherwise derive one from its content.
        val request = object : MockHttpServletRequest("POST", path) {
            override fun getContentLengthLong(): Long = if (declared) content.size.toLong() else -1L
        }
        request.servletPath = path
        request.contentType = "application/json"
        request.setContent(content)
        return Triple(request, MockHttpServletResponse(), MockFilterChain())
    }

    private val filter = PhotoBodyLimitFilter()

    @Test
    fun `a body above 2_5 MB on the photo routes is 400 PHOTO_INVALID, declared or chunked, and never reaches the controller`() {
        for (path in listOf("/api/food/estimate", "/api/coach/messages")) {
            for (declared in listOf(true, false)) {
                val (request, response, chain) = post(path, ByteArray(PhotoBodyLimitFilter.LIMIT + 1), declared)

                filter.doFilter(request, response, chain)

                assertThat(response.status).describedAs("$path declared=$declared").isEqualTo(400)
                assertThat(response.contentAsString).contains("\"code\":\"PHOTO_INVALID\"")
                assertThat(chain.request).describedAs("the chain was not called").isNull()
            }
        }
    }

    @Test
    fun `a body of exactly 2_5 MB passes, and a chunked body is handed on intact from memory`() {
        val content = ByteArray(PhotoBodyLimitFilter.LIMIT) { (it % 251).toByte() }
        val (declaredRequest, declaredResponse, declaredChain) = post("/api/food/estimate", content, declared = true)
        filter.doFilter(declaredRequest, declaredResponse, declaredChain)
        assertThat(declaredChain.request).isNotNull

        val (request, response, chain) = post("/api/coach/messages", content, declared = false)
        filter.doFilter(request, response, chain)

        assertThat(response.status).isEqualTo(200)
        val passed = checkNotNull(chain.request)
        assertThat(passed.inputStream.readAllBytes()).isEqualTo(content)
    }

    @Test
    fun `other routes keep their limit, which is none, and GET is not looked at`() {
        val (request, response, chain) = post("/api/food/entries", ByteArray(PhotoBodyLimitFilter.LIMIT + 1), declared = true)
        assertThat(filter.shouldNotFilter(request)).isTrue()
        filter.doFilter(request, response, chain)
        assertThat(chain.request).isNotNull

        val get = MockHttpServletRequest("GET", "/api/coach/messages").also { it.servletPath = "/api/coach/messages" }
        assertThat(filter.shouldNotFilter(get)).isTrue()
        val open = MockHttpServletRequest("POST", "/api/coach/messages/open").also { it.servletPath = "/api/coach/messages/open" }
        assertThat(filter.shouldNotFilter(open)).isTrue()
    }
}
