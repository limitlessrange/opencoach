package dev.garmincoach.app.web

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.auth.AuthRepository
import dev.garmincoach.app.auth.CurrentUser
import dev.garmincoach.app.persistence.UserScope
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.web.filter.OncePerRequestFilter

/**
 * ADR 0019 U2: runs every `/api` request inside the [UserScope] of the user it acts as, so the database shows that
 * user's rows only. Runs after [AuthFilter]: with auth enabled that is the session's user (no session = no scope = no
 * data); with auth disabled it is the owner (U1). Always registered and decided by the typed [AuthProperties.enabled]
 * (U14), the same flag that [AuthFilter] reads.
 */
class UserScopeFilter(
    private val properties: AuthProperties,
    private val users: AuthRepository,
) : OncePerRequestFilter(), Ordered {

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 20

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        val path = request.servletPath + (request.pathInfo ?: "")
        return path != API_ROOT && !path.startsWith("$API_ROOT/")
    }

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val user = currentUser(request)
        if (user == null) {
            chain.doFilter(request, response)
            return
        }
        SessionRequests.setCurrentUser(request, user)
        UserScope.run(user.id) { chain.doFilter(request, response) }
    }

    private fun currentUser(request: HttpServletRequest): CurrentUser? =
        if (properties.enabled) {
            SessionRequests.session(request)?.user
        } else {
            users.findOwner()?.let { CurrentUser(it.id, it.username, it.role) }
        }

    private companion object {
        const val API_ROOT = "/api"
    }
}
