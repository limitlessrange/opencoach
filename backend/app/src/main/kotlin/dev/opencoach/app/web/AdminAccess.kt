package dev.opencoach.app.web

import dev.opencoach.app.auth.AuthException
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.auth.CurrentUser
import dev.opencoach.app.auth.Role
import jakarta.servlet.http.HttpServletRequest

/**
 * The checks of the admin endpoints that use it ([AdminUsersController], [AdminSecurityController]; the feedback and coach
 * controllers keep their own copy), in this order (ADR 0019 section 6): auth disabled -> `404 AUTH_DISABLED`, no
 * session -> `401 UNAUTHENTICATED`, not an ADMIN -> `403 ADMIN_REQUIRED`. The role is the session's, read from the
 * database on every request.
 */
internal fun requireAdmin(properties: AuthProperties, http: HttpServletRequest): CurrentUser {
    if (!properties.enabled) throw AuthException.authDisabled()
    val user = SessionRequests.session(http)?.user ?: throw AuthException.unauthenticated()
    if (user.role != Role.ADMIN) throw AuthException.adminRequired()
    return user
}
