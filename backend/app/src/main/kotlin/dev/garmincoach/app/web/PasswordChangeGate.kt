package dev.garmincoach.app.web

import dev.garmincoach.app.auth.AuthProperties
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.web.filter.OncePerRequestFilter

/**
 * ADR 0019 U9: while the session's user still has to change the password the admin set, every `/api` endpoint except
 * those under `/api/auth/` answers `403 PASSWORD_CHANGE_REQUIRED`. Order: ADR 0002 filter -> [AuthFilter] -> [UserScopeFilter] ->
 * this gate -> endpoint. A security control (U14): always registered, and it reads the typed [AuthProperties.enabled],
 * the same flag as [AuthFilter]; with auth disabled it does nothing.
 */
class PasswordChangeGate(private val properties: AuthProperties) : OncePerRequestFilter(), Ordered {

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 30

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        if (!properties.enabled) return true
        val path = request.servletPath + (request.pathInfo ?: "")
        val api = path == API_ROOT || path.startsWith("$API_ROOT/")
        return !api || path == AUTH_ROOT || path.startsWith("$AUTH_ROOT/")
    }

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        if (SessionRequests.session(request)?.mustChangePassword == true) {
            response.status = 403
            response.contentType = "application/problem+json"
            response.characterEncoding = "UTF-8"
            response.writer.write("""{"type":"about:blank","title":"Forbidden","status":403,"code":"PASSWORD_CHANGE_REQUIRED"}""")
            return
        }
        chain.doFilter(request, response)
    }

    private companion object {
        const val API_ROOT = "/api"
        const val AUTH_ROOT = "/api/auth"
    }
}
