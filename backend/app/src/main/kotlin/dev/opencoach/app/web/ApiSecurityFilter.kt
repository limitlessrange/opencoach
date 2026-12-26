package dev.opencoach.app.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.InvalidMediaTypeException
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/** `garmincoach.security.*` (ADR 0002 section 6, ADR 0012 section 3). Hosts are compared without port. */
@ConfigurationProperties("garmincoach.security")
data class SecurityProperties(
    val allowedHosts: List<String> = listOf("localhost", "127.0.0.1", "[::1]", "backend"),
    val allowedOrigins: List<String> = listOf(
        "http://localhost:3000",
        "http://127.0.0.1:3000",
        "http://localhost:8080",
        "http://127.0.0.1:8080",
        // The native iPhone/iPad app (ADR 0012). Browsers never send an `app:` origin, so web pages cannot use it.
        "app://garmincoach",
    ),
)

/**
 * Protects every path under `/api` against DNS rebinding and cross-site requests (ADR 0002 section 6):
 * 1. `Host` and `X-Forwarded-Host` must be allowed hosts (all methods),
 * 2. state-changing methods need an allowed `Origin`,
 * 3. a request body must be JSON.
 * Rejections never echo request data and never log it.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@EnableConfigurationProperties(SecurityProperties::class)
class ApiSecurityFilter(properties: SecurityProperties) : OncePerRequestFilter() {

    private val allowedHosts = properties.allowedHosts.map { it.lowercase() }.toSet()
    private val allowedOrigins = properties.allowedOrigins.map { it.lowercase().trimEnd('/') }.toSet()

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        val path = request.servletPath + (request.pathInfo ?: "")
        return path != API_ROOT && !path.startsWith("$API_ROOT/")
    }

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val rejection = reject(request)
        if (rejection == null) {
            chain.doFilter(request, response)
        } else {
            log.warn("Rejected {} {}: {}", request.method, loggedPath(request), rejection.rule)
            writeProblem(response, rejection)
        }
    }

    /** The path for the log. The last part of an export download is a live ticket (ADR 0049): it never goes to a log, so that part is left off. */
    private fun loggedPath(request: HttpServletRequest): String {
        val path = request.servletPath + (request.pathInfo ?: "")
        return if (path.startsWith("$EXPORT_DOWNLOAD_ROOT/")) EXPORT_DOWNLOAD_ROOT else path
    }

    private fun reject(request: HttpServletRequest): Rejection? {
        if (!hostAllowed(request.getHeader("Host") ?: request.serverName)) return Rejection.HOST
        val forwarded = request.getHeaders("X-Forwarded-Host").toList().flatMap { it.split(',') }
        if (forwarded.any { !hostAllowed(it) }) return Rejection.FORWARDED_HOST
        val method = request.method.uppercase()
        if (method in STATE_CHANGING) {
            val origin = request.getHeader("Origin")
            if (origin == null || origin.trim().lowercase().trimEnd('/') !in allowedOrigins) return Rejection.ORIGIN
        }
        if (method in WITH_BODY && hasBody(request) && !isJson(request.contentType)) return Rejection.NOT_JSON
        return null
    }

    /** `host`, `host:port`, `[v6]` or `[v6]:port`; anything else (userinfo, junk after the port) is not allowed. */
    private fun hostAllowed(hostHeader: String): Boolean {
        val match = HOST_WITH_PORT.matchEntire(hostHeader.trim().lowercase()) ?: return false
        return match.groupValues[1] in allowedHosts
    }

    /** A body is present when the length is known and positive, or the transfer is chunked. */
    private fun hasBody(request: HttpServletRequest): Boolean =
        request.contentLengthLong > 0 || request.getHeader("Transfer-Encoding")?.contains("chunked", ignoreCase = true) == true

    private fun isJson(contentType: String?): Boolean {
        if (contentType == null) return false
        return try {
            MediaType.APPLICATION_JSON.equalsTypeAndSubtype(MediaType.parseMediaType(contentType))
        } catch (_: InvalidMediaTypeException) {
            false
        }
    }

    private fun writeProblem(response: HttpServletResponse, rejection: Rejection) {
        response.status = rejection.status.value()
        response.contentType = "application/problem+json"
        response.characterEncoding = "UTF-8"
        response.writer.write(
            """{"type":"about:blank","title":"${rejection.status.reasonPhrase}","status":${rejection.status.value()},""" +
                """"detail":"${rejection.detail}","code":"${rejection.code}"}""",
        )
    }

    private enum class Rejection(val status: HttpStatus, val code: String, val detail: String, val rule: String) {
        HOST(HttpStatus.FORBIDDEN, "ORIGIN_NOT_ALLOWED", "Host not allowed", "host"),
        FORWARDED_HOST(HttpStatus.FORBIDDEN, "ORIGIN_NOT_ALLOWED", "Host not allowed", "forwarded host"),
        ORIGIN(HttpStatus.FORBIDDEN, "ORIGIN_NOT_ALLOWED", "Origin not allowed", "origin"),
        NOT_JSON(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "Request body must be application/json", "content type"),
    }

    private companion object {
        const val API_ROOT = "/api"
        const val EXPORT_DOWNLOAD_ROOT = "/api/account/export"
        val HOST_WITH_PORT = Regex("""(\[[0-9a-f:.]+]|[^:\[\]@/\\\s]+)(?::\d*)?""")
        val STATE_CHANGING = setOf("POST", "PUT", "PATCH", "DELETE")
        val WITH_BODY = setOf("POST", "PUT", "PATCH")
        val log = LoggerFactory.getLogger(ApiSecurityFilter::class.java)
    }
}
