package dev.opencoach.app.web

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
 * ADR 0048 R3 (amends ADR 0029 section 5): every `/api` request with a body (POST, PUT, PATCH, DELETE) has a limit. The routes that can
 * carry a photo (ADR 0029 section 5, and `/api/feedback` of ADR 0032 section 6) take at most [PHOTO_LIMIT] bytes (1.5 MB of photo is
 * about 2 MB of base64 plus the text) and answer 400 `PHOTO_INVALID`; every other route takes at most [BODY_LIMIT] bytes and answers
 * 413 `BODY_TOO_LARGE`. Spring and Tomcat have no limit for a JSON body. The largest body a client sends legitimately is a device
 * calendar push of the 2000 intervals [dev.opencoach.core.calendar.DevicePush] allows, about 0.2 MB.
 *
 * A body that declares a larger Content-Length is refused without reading it; a chunked body (no length) is read up to the limit + 1
 * bytes and refused when there is more, else handed on from memory: never buffered beyond the limit. The connection is closed after
 * a refusal. Runs after the login ([AuthFilter]), so an unauthenticated request is refused with 401 before its body is read, except `POST /api/auth/login`
 * and `/logout`, which [AuthFilter] leaves open: they buffer at most [BODY_LIMIT] bytes. The ADR 0002 filter
 * (Host, Origin, JSON) is unchanged and runs first.
 */
@Component
class RequestBodyLimitFilter : OncePerRequestFilter(), Ordered {

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 40

    public override fun shouldNotFilter(request: HttpServletRequest): Boolean =
        request.method !in METHODS_WITH_BODY || !path(request).startsWith("/api/")

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val photo = request.method == "POST" && path(request) in PHOTO_ROUTES
        val limit = if (photo) PHOTO_LIMIT else BODY_LIMIT
        val declared = request.contentLengthLong
        if (declared > limit) {
            refuse(response, photo)
            return
        }
        if (declared >= 0) {
            chain.doFilter(request, response)
            return
        }
        val body = request.inputStream.readNBytes(limit + 1)
        if (body.size > limit) {
            refuse(response, photo)
            return
        }
        chain.doFilter(BufferedBodyRequest(request, body), response)
    }

    private fun path(request: HttpServletRequest) = request.servletPath + (request.pathInfo ?: "")

    private fun refuse(response: HttpServletResponse, photo: Boolean) {
        response.status = if (photo) HttpServletResponse.SC_BAD_REQUEST else HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE
        response.contentType = "application/problem+json"
        response.characterEncoding = "UTF-8"
        response.setHeader("Connection", "close")
        response.writer.write(
            if (photo) {
                """{"type":"about:blank","title":"Bad Request","status":400,"detail":"The photo must be a JPEG or PNG of at most 1.5 MB and 2048 px","code":"PHOTO_INVALID"}"""
            } else {
                """{"type":"about:blank","title":"Content Too Large","status":413,"detail":"The request body is too large","code":"BODY_TOO_LARGE"}"""
            },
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
        /** 2.5 MB: the photo routes. */
        const val PHOTO_LIMIT = 2_500_000

        /** 1 MB: every other `/api` request with a body. */
        const val BODY_LIMIT = 1_000_000
        private val METHODS_WITH_BODY = setOf("POST", "PUT", "PATCH", "DELETE")
        private val PHOTO_ROUTES = setOf("/api/food/estimate", "/api/coach/messages", "/api/feedback")
    }
}
