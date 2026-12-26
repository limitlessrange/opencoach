package dev.opencoach.app.web

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

/**
 * ADR 0048 R3 (amends ADR 0029 section 5): every `/api` request with a body takes at most 1 000 000 bytes, the photo routes 2 500 000
 * (and keep their 400 PHOTO_INVALID). More, declared or chunked: 413 BODY_TOO_LARGE, the connection closed, never buffered beyond the limit.
 */
class RequestBodyLimitFilterTest {
    private val filter = RequestBodyLimitFilter()
    private val photoRoutes = listOf("/api/food/estimate", "/api/coach/messages", "/api/feedback")

    private fun send(method: String, path: String, content: ByteArray, declared: Boolean): Triple<MockHttpServletRequest, MockHttpServletResponse, MockFilterChain> {
        // A chunked request has no Content-Length: the mock would otherwise derive one from its content.
        val request = object : MockHttpServletRequest(method, path) {
            override fun getContentLengthLong(): Long = if (declared) content.size.toLong() else -1L
        }
        request.servletPath = path
        request.contentType = "application/json"
        request.setContent(content)
        return Triple(request, MockHttpServletResponse(), MockFilterChain())
    }

    private fun assertTooLarge(response: MockHttpServletResponse, chain: MockFilterChain, what: String) {
        assertThat(response.status).describedAs(what).isEqualTo(413)
        assertThat(response.contentType).startsWith("application/problem+json")
        assertThat(response.contentAsString).contains("\"code\":\"BODY_TOO_LARGE\"").contains("\"detail\":\"The request body is too large\"")
        assertThat(response.getHeader("Connection")).isEqualTo("close")
        assertThat(chain.request).describedAs("$what: the chain was not called").isNull()
    }

    @Test
    fun `a declared body above 1 MB on an ordinary route is 413 BODY_TOO_LARGE and is not read`() {
        for (method in listOf("POST", "PUT", "PATCH", "DELETE")) {
            val (request, response, chain) = send(method, "/api/food/entries", ByteArray(RequestBodyLimitFilter.BODY_LIMIT + 1), declared = true)
            filter.doFilter(request, response, chain)
            assertTooLarge(response, chain, "$method declared")
        }
    }

    @Test
    fun `a chunked body above 1 MB is 413 and at most one byte more than the limit was read`() {
        val body = ByteArray(RequestBodyLimitFilter.BODY_LIMIT * 3)
        val (request, response, chain) = send("POST", "/api/food/entries", body, declared = false)
        val source = CountingInput(body)
        val chunked = object : jakarta.servlet.http.HttpServletRequestWrapper(request) {
            override fun getInputStream() = source
        }

        filter.doFilter(chunked, response, chain)

        assertTooLarge(response, chain, "chunked")
        assertThat(source.read).describedAs("the body is not buffered beyond the limit").isEqualTo(RequestBodyLimitFilter.BODY_LIMIT + 1)
    }

    @Test
    fun `a body of exactly 1 MB passes, declared and chunked, and the chunked one is handed on intact`() {
        val content = ByteArray(RequestBodyLimitFilter.BODY_LIMIT) { (it % 251).toByte() }
        val (declaredRequest, declaredResponse, declaredChain) = send("PUT", "/api/food/entries/1", content, declared = true)
        filter.doFilter(declaredRequest, declaredResponse, declaredChain)
        assertThat(declaredChain.request).isNotNull

        val (request, response, chain) = send("POST", "/api/food/entries", content, declared = false)
        filter.doFilter(request, response, chain)

        assertThat(response.status).isEqualTo(200)
        assertThat(checkNotNull(chain.request).inputStream.readAllBytes()).isEqualTo(content)
    }

    @Test
    fun `the check-in route has the limit too`() {
        val (tooLarge, tooLargeResponse, tooLargeChain) = send("PUT", "/api/checkin/today", ByteArray(RequestBodyLimitFilter.BODY_LIMIT + 1), declared = true)
        filter.doFilter(tooLarge, tooLargeResponse, tooLargeChain)
        assertTooLarge(tooLargeResponse, tooLargeChain, "check-in")

        val (ok, okResponse, okChain) = send("PUT", "/api/checkin/today", """{"energy":3}""".toByteArray(), declared = true)
        filter.doFilter(ok, okResponse, okChain)
        assertThat(okChain.request).describedAs("a small body passes").isNotNull
    }

    @Test
    fun `the photo routes keep 2_5 MB and their 400 PHOTO_INVALID`() {
        for (path in photoRoutes) {
            for (declared in listOf(true, false)) {
                val (request, response, chain) = send("POST", path, ByteArray(RequestBodyLimitFilter.PHOTO_LIMIT + 1), declared)
                filter.doFilter(request, response, chain)
                assertThat(response.status).describedAs("$path declared=$declared").isEqualTo(400)
                assertThat(response.contentAsString).contains("\"code\":\"PHOTO_INVALID\"")
                assertThat(chain.request).describedAs("the chain was not called").isNull()
            }
            val (between, betweenResponse, betweenChain) = send("POST", path, ByteArray(RequestBodyLimitFilter.BODY_LIMIT + 1), declared = true)
            filter.doFilter(between, betweenResponse, betweenChain)
            assertThat(betweenChain.request).describedAs("$path takes a body above 1 MB").isNotNull

            val content = ByteArray(RequestBodyLimitFilter.PHOTO_LIMIT) { (it % 251).toByte() }
            val (exact, exactResponse, exactChain) = send("POST", path, content, declared = false)
            filter.doFilter(exact, exactResponse, exactChain)
            assertThat(exactResponse.status).isEqualTo(200)
            assertThat(checkNotNull(exactChain.request).inputStream.readAllBytes()).isEqualTo(content)
        }
    }

    @Test
    fun `a photo route that is not a POST, and a path next to one, has the ordinary limit`() {
        val (put, putResponse, putChain) = send("PUT", "/api/coach/messages", ByteArray(RequestBodyLimitFilter.BODY_LIMIT + 1), declared = true)
        filter.doFilter(put, putResponse, putChain)
        assertTooLarge(putResponse, putChain, "PUT on a photo path")

        val (open, openResponse, openChain) = send("POST", "/api/coach/messages/open", ByteArray(RequestBodyLimitFilter.BODY_LIMIT + 1), declared = true)
        filter.doFilter(open, openResponse, openChain)
        assertTooLarge(openResponse, openChain, "a path next to a photo route")
    }

    @Test
    fun `the largest legitimate body, a device calendar push of 2000 intervals, is far below the limit`() {
        val interval = """{"start":"2026-12-05T10:00:00.000+01:00","end":"2026-12-05T11:00:00.000+01:00","sport":"BASKETBALL"}"""
        val body = """{"label":"${"x".repeat(40)}","from":"2026-12-01","to":"2026-12-31","intervals":[${List(2000) { interval }.joinToString(",")}]}""".toByteArray()
        assertThat(body.size).describedAs("about 0.2 MB").isLessThan(RequestBodyLimitFilter.BODY_LIMIT / 4)

        val (request, response, chain) = send("PUT", "/api/integrations/devices/abc/push", body, declared = false)
        filter.doFilter(request, response, chain)
        assertThat(checkNotNull(chain.request).inputStream.readAllBytes()).isEqualTo(body)
    }

    @Test
    fun `GET and the paths outside api are not looked at`() {
        val (get, _, _) = send("GET", "/api/food/entries", ByteArray(0), declared = true)
        assertThat(filter.shouldNotFilter(get)).isTrue()
        val (actuator, _, _) = send("POST", "/actuator/refresh", ByteArray(0), declared = true)
        assertThat(filter.shouldNotFilter(actuator)).isTrue()
        for (method in listOf("POST", "PUT", "PATCH", "DELETE")) {
            val (request, _, _) = send(method, "/api/food/entries", ByteArray(0), declared = true)
            assertThat(filter.shouldNotFilter(request)).describedAs(method).isFalse()
        }
    }

    /** A chunked body that counts the bytes the filter takes from it. */
    private class CountingInput(private val body: ByteArray) : jakarta.servlet.ServletInputStream() {
        var read = 0
            private set
        private var position = 0
        override fun read(): Int = if (position < body.size) { read++; body[position++].toInt() and 0xff } else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position >= body.size) return -1
            val n = minOf(len, body.size - position)
            System.arraycopy(body, position, b, off, n)
            position += n
            read += n
            return n
        }
        override fun isFinished(): Boolean = position >= body.size
        override fun isReady(): Boolean = true
        override fun setReadListener(listener: jakarta.servlet.ReadListener?) = throw UnsupportedOperationException()
    }
}
