package dev.opencoach.app.web

import dev.opencoach.app.settings.DemoProperties
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.web.filter.OncePerRequestFilter

/**
 * ADR 0044 section 5.1 D4: in demo mode these requests answer `403 DEMO_READ_ONLY` before the controller runs: the ones that would
 * lock the next visitor out or make the server call an address a visitor typed. Runs after [AuthFilter], so an unauthenticated request
 * keeps its 401. Always registered, and a no-op unless [DemoProperties.enabled] (D15: one source of truth, like [AuthFilter]).
 */
class DemoReadOnlyFilter(private val demo: DemoProperties) : OncePerRequestFilter(), Ordered {

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 45

    override fun shouldNotFilter(request: HttpServletRequest): Boolean = !demo.enabled || !(path(request).startsWith("/api/"))

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        if (SessionRequests.session(request) != null && refused(request.method.uppercase(), path(request))) {
            response.status = 403
            response.contentType = "application/problem+json"
            response.characterEncoding = "UTF-8"
            response.writer.write("""{"type":"about:blank","title":"Not available in the demo","status":403,"code":"DEMO_READ_ONLY"}""")
            return
        }
        chain.doFilter(request, response)
    }

    private fun path(request: HttpServletRequest) = request.servletPath + (request.pathInfo ?: "")

    companion object {
        private val WRITES = setOf("POST", "PUT", "DELETE")

        /** [path] equals [root] or lies below it. */
        private fun under(path: String, root: String) = path == root || path.startsWith("$root/")

        private val DEVICE_TEST = Regex("/api/notifications/devices/[^/]+/test")

        fun refused(method: String, path: String): Boolean = when {
            method == "PUT" && path == "/api/auth/password" -> true
            method == "POST" && path == "/api/auth/logout-all" -> true
            method in WRITES && under(path, "/api/admin/users") -> true
            // ADR 0049: the demo account is shared; nobody exports or deletes it (the export and the delete are POSTs).
            method in WRITES && under(path, "/api/account") -> true
            // ADR 0049 section 3: the sessions are other visitors' devices (every method, GET too), and nobody sets a second step on the shared account.
            under(path, "/api/auth/sessions") -> true
            method == "POST" && under(path, "/api/auth/second-factor") -> true
            (method == "PUT" || method == "DELETE") && path == "/api/garmin/key" -> true
            (method == "PUT" || method == "DELETE") && path == "/api/coach/connection" -> true
            method == "POST" && path == "/api/coach/connection/models" -> true
            method == "PUT" && path == "/api/admin/mealie" -> true
            (method == "PUT" || method == "DELETE") && path == "/api/integrations/mealie" -> true
            method == "POST" && path == "/api/integrations/calendar/feeds" -> true
            method == "PUT" && under(path, "/api/integrations/calendar/devices") -> true
            method == "POST" && path == "/api/notifications/devices" -> true
            method == "POST" && DEVICE_TEST.matches(path) -> true
            method == "POST" && path == "/api/feedback" -> true
            // D15: one visitor must not switch functions off, or erase the energy data, for everyone until the reset.
            method == "PUT" && under(path, "/api/functions") -> true
            method == "DELETE" && path == "/api/energy" -> true
            else -> false
        }
    }
}
