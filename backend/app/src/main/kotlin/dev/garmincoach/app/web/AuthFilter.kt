package dev.garmincoach.app.web

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.auth.AuthService
import dev.garmincoach.app.auth.AuthenticatedSession
import dev.garmincoach.app.auth.ClientType
import dev.garmincoach.app.auth.CurrentUser
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseCookie
import org.springframework.web.filter.OncePerRequestFilter
import java.time.Duration

/** Where a request's session token came from (ADR 0018 section 3: a bearer token wins over the cookie). */
data class PresentedToken(val value: String, val fromCookie: Boolean)

object SessionRequests {
    const val COOKIE_NAME = "gc_session"
    private const val SESSION_ATTRIBUTE = "dev.garmincoach.auth.session"
    private const val BEARER_PREFIX = "bearer "

    fun token(request: HttpServletRequest): PresentedToken? {
        val authorization = request.getHeader(HttpHeaders.AUTHORIZATION)
        if (authorization != null && authorization.startsWith(BEARER_PREFIX, ignoreCase = true)) {
            return PresentedToken(authorization.substring(BEARER_PREFIX.length).trim(), fromCookie = false)
        }
        val cookie = request.cookies?.firstOrNull { it.name == COOKIE_NAME } ?: return null
        return PresentedToken(cookie.value, fromCookie = true)
    }

    fun session(request: HttpServletRequest): AuthenticatedSession? = request.getAttribute(SESSION_ATTRIBUTE) as? AuthenticatedSession

    fun setSession(request: HttpServletRequest, session: AuthenticatedSession) = request.setAttribute(SESSION_ATTRIBUTE, session)

    /** The user this request acts as, set by [UserScopeFilter]: the session's user, or the owner with auth off. */
    fun currentUser(request: HttpServletRequest): CurrentUser? = request.getAttribute(CURRENT_USER_ATTRIBUTE) as? CurrentUser

    fun setCurrentUser(request: HttpServletRequest, user: CurrentUser) = request.setAttribute(CURRENT_USER_ATTRIBUTE, user)

    private const val CURRENT_USER_ATTRIBUTE = "dev.garmincoach.auth.currentUser"
}

/** The WEB session cookie (ADR 0018 section 3). */
class SessionCookies(private val properties: AuthProperties) {
    fun issue(token: String): String = build(token, ClientType.WEB.lifetime)
    fun clear(): String = build("", Duration.ZERO)

    private fun build(value: String, maxAge: Duration): String =
        ResponseCookie.from(SessionRequests.COOKIE_NAME, value)
            .httpOnly(true).secure(properties.cookieSecure).sameSite("Strict").path("/").maxAge(maxAge).build().toString()
}

/**
 * ADR 0018 section 3: with auth enabled every request under `/api` needs a valid session except login, the session
 * check and logout (logout must work for an expired session, to clear the cookie). Runs after [ApiSecurityFilter]
 * (Host/Origin/JSON first). A valid session is stored in the request for the controllers. Always registered, and a no-op unless
 * [AuthProperties.enabled] (so there is no second parsing of the property that could disagree).
 */
class AuthFilter(
    private val properties: AuthProperties,
    private val service: AuthService,
    private val cookies: SessionCookies,
) : OncePerRequestFilter(), Ordered {

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 10

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        // `properties.enabled` is the one source of truth for "auth is on" (also what /session reports).
        if (!properties.enabled) return true
        val path = request.servletPath + (request.pathInfo ?: "")
        return path != API_ROOT && !path.startsWith("$API_ROOT/")
    }

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val presented = SessionRequests.token(request)
        val session = presented?.let { service.authenticate(it.value) }
        if (session != null) {
            SessionRequests.setSession(request, session)
            // The cookie's Max-Age slides together with the server-side expiry (once an hour, when it is written).
            if (session.refreshed && presented.fromCookie && session.client == ClientType.WEB) {
                response.addHeader(HttpHeaders.SET_COOKIE, cookies.issue(presented.value))
            }
        }
        if (session == null && !isOpen(request)) {
            writeUnauthenticated(response)
            return
        }
        chain.doFilter(request, response)
    }

    private fun isOpen(request: HttpServletRequest): Boolean {
        val path = request.servletPath + (request.pathInfo ?: "")
        return when (request.method.uppercase()) {
            "POST" -> path == "/api/auth/login" || path == "/api/auth/logout"
            "GET" -> path == "/api/auth/session"
            else -> false
        }
    }

    private fun writeUnauthenticated(response: HttpServletResponse) {
        response.status = 401
        response.contentType = "application/problem+json"
        response.characterEncoding = "UTF-8"
        response.writer.write("""{"type":"about:blank","title":"Unauthorized","status":401,"code":"UNAUTHENTICATED"}""")
    }

    private companion object {
        const val API_ROOT = "/api"
    }
}
