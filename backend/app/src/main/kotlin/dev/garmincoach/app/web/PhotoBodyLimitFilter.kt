package dev.garmincoach.app.web

import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader

/**
 * ADR 0029 section 5 (and ADR 0032 section 6, which adds `/api/feedback`): the routes that can carry a photo take a body of at most [LIMIT] bytes (1.5 MB of photo is about 2 MB of
 * base64 plus the text). Spring and Tomcat have no limit for a JSON body, and the limit of the other routes is not changed: this filter
 * looks at these two only. Runs after the login ([AuthFilter]) so that nobody unauthenticated makes the server buffer a body.
 *
 * A body that declares a larger Content-Length is refused without reading it; a chunked body (no length) is read up to [LIMIT] + 1 bytes
 * and refused when there is more, else handed on from memory. The answer is the photo's: 400 `PHOTO_INVALID` (a text alone is far below
 * the limit). The ADR 0002 filter (Host, Origin, JSON) is unchanged and runs first.
 */
@Component
class PhotoBodyLimitFilter : OncePerRequestFilter(), Ordered {

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 40

    public override fun shouldNotFilter(request: HttpServletRequest): Boolean =
        request.method != "POST" || (request.servletPath + (request.pathInfo ?: "")) !in PHOTO_ROUTES

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val declared = request.contentLengthLong
        if (declared > LIMIT) {
            refuse(response)
            return
        }
        if (declared >= 0) {
            chain.doFilter(request, response)
            return
        }
        val body = request.inputStream.readNBytes(LIMIT + 1)
        if (body.size > LIMIT) {
            refuse(response)
            return
        }
        chain.doFilter(BufferedBodyRequest(request, body), response)
    }

    private fun refuse(response: HttpServletResponse) {
        response.status = HttpServletResponse.SC_BAD_REQUEST
        response.contentType = "application/problem+json"
        response.characterEncoding = "UTF-8"
        response.setHeader("Connection", "close")
        response.writer.write(
            """{"type":"about:blank","title":"Bad Request","status":400,"detail":"The photo must be a JPEG or PNG of at most 1.5 MB and 2048 px","code":"PHOTO_INVALID"}""",
        )
    }

    private class BufferedBodyRequest(request: HttpServletRequest, private val body: ByteArray) : HttpServletRequestWrapper(request) {
        override fun getInputStream(): ServletInputStream = object : ServletInputStream() {
            private val source = ByteArrayInputStream(body)
            override fun read(): Int = source.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = source.read(b, off, len)
            override fun isFinished(): Boolean = source.available() == 0
            override fun isReady(): Boolean = true
            override fun setReadListener(listener: ReadListener?) = throw UnsupportedOperationException("blocking reads only")
        }

        override fun getReader(): BufferedReader = BufferedReader(InputStreamReader(inputStream, characterEncoding ?: "UTF-8"))
        override fun getContentLength(): Int = body.size
        override fun getContentLengthLong(): Long = body.size.toLong()
    }

    companion object {
        /** 2.5 MB. */
        const val LIMIT = 2_500_000
        private val PHOTO_ROUTES = setOf("/api/food/estimate", "/api/coach/messages", "/api/feedback")
    }
}
