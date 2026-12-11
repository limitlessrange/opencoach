package dev.garmincoach.app.web

import dev.garmincoach.app.auth.AuthException
import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.auth.CurrentUser
import dev.garmincoach.app.auth.Role
import dev.garmincoach.app.auth.UserAccount
import dev.garmincoach.app.auth.UserAdminService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.HandlerMapping
import java.time.Instant

/**
 * `POST /api/admin/users`. Fields are read as plain JSON values so that a wrong type is a `400 INVALID_USER`, never a
 * coerced value; `toString` hides the password so that logging the request can never leak it.
 */
class CreateUserRequest(val username: Any? = null, val initialPassword: Any? = null, val role: Any? = null) {
    override fun toString() = "CreateUserRequest(***)"
}

class SetDisabledRequest(val disabled: Any? = null) {
    override fun toString() = "SetDisabledRequest(***)"
}

class ResetPasswordRequest(val initialPassword: Any? = null) {
    override fun toString() = "ResetPasswordRequest(***)"
}

/** One user in `GET /api/admin/users` (ADR 0019 U8); never a key or a hash. */
data class AdminUserResponse(
    val id: Long,
    val username: String,
    val role: String,
    val createdAt: Instant,
    val disabled: Boolean,
    val hasGarminKey: Boolean,
    val lastSyncAt: Instant?,
    val mustChangePassword: Boolean,
)

/**
 * User management (ADR 0019 section 6, U8). Checks in this order: auth disabled -> `404 AUTH_DISABLED` (the typed
 * [AuthProperties.enabled], U14), no session -> `401 UNAUTHENTICATED`, not an ADMIN -> `403 ADMIN_REQUIRED`, then the
 * request. The role is the session's, read from the database on every request. Always registered (U14).
 */
@RestController
@RequestMapping("/api/admin/users")
class AdminUsersController(
    private val service: UserAdminService,
    private val properties: AuthProperties,
) {

    @GetMapping
    fun list(http: HttpServletRequest): List<AdminUserResponse> {
        requireAdmin(http)
        return service.list().map { it.toResponse() }
    }

    @PostMapping
    fun create(@RequestBody request: CreateUserRequest, http: HttpServletRequest): ResponseEntity<AdminUserResponse> {
        requireAdmin(http)
        val username = request.username as? String
        val password = request.initialPassword as? String
        val role = Role.entries.firstOrNull { it.name == request.role }
        if (username == null || password == null || role == null) throw AuthException.invalidUser()
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(username, password, role).toResponse())
    }

    @PutMapping("/{id}/disabled")
    fun setDisabled(@PathVariable id: String, @RequestBody request: SetDisabledRequest, http: HttpServletRequest): ResponseEntity<Void> {
        val actor = requireAdmin(http)
        val userId = existingUser(id) // U17: USER_NOT_FOUND before the shape
        val disabled = request.disabled as? Boolean ?: throw AuthException.invalidUser()
        service.setDisabled(actor, userId, disabled)
        return ResponseEntity.noContent().build()
    }

    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: String, http: HttpServletRequest): ResponseEntity<Void> {
        val actor = requireAdmin(http)
        service.delete(actor, userId(id))
        return ResponseEntity.noContent().build()
    }

    @PutMapping("/{id}/password")
    fun resetPassword(@PathVariable id: String, @RequestBody request: ResetPasswordRequest, http: HttpServletRequest): ResponseEntity<Void> {
        requireAdmin(http)
        val userId = existingUser(id) // U17: USER_NOT_FOUND before the shape
        val password = request.initialPassword as? String ?: throw AuthException.invalidUser()
        service.resetPassword(userId, password)
        return ResponseEntity.noContent().build()
    }

    /**
     * A body that is not a JSON object of the expected shape (also an unreadable one) is an invalid user request. The
     * body is read before the method runs, so the checks that come before the shape are repeated here to keep their
     * precedence: auth, admin and, on `PUT /{id}/...`, the id (ADR 0019 U17, U19.4: an unknown id is `404
     * USER_NOT_FOUND` even with an unparseable body).
     */
    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun unreadable(http: HttpServletRequest): ResponseEntity<ProblemDetail> {
        val e = try {
            requireAdmin(http)
            pathId(http)?.let(::existingUser)
            AuthException.invalidUser()
        } catch (refused: AuthException) {
            refused
        }
        return ResponseEntity.status(e.status).body(ProblemDetail.forStatus(e.status).also { it.setProperty("code", e.code) })
    }

    private fun requireAdmin(http: HttpServletRequest): CurrentUser {
        if (!properties.enabled) throw AuthException.authDisabled()
        val user = SessionRequests.session(http)?.user ?: throw AuthException.unauthenticated()
        if (user.role != Role.ADMIN) throw AuthException.adminRequired()
        return user
    }

    /** The raw `{id}` of the matched mapping, or null on a path without one (`POST /api/admin/users`). */
    private fun pathId(http: HttpServletRequest): String? =
        (http.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) as? Map<*, *>)?.get("id") as? String

    /** Anything but a positive id cannot name a user: the same 404 as an unknown one. */
    private fun userId(raw: String): Long = raw.toLongOrNull()?.takeIf { it > 0 } ?: throw AuthException.userNotFound()

    /** The id of an existing user, else 404 USER_NOT_FOUND. */
    private fun existingUser(raw: String): Long = userId(raw).also(service::requireUser)

    private fun UserAccount.toResponse() = AdminUserResponse(
        id = id,
        username = username,
        role = role.name,
        createdAt = createdAt,
        disabled = disabled,
        hasGarminKey = hasGarminKey,
        lastSyncAt = lastSyncAt,
        mustChangePassword = mustChangePassword,
    )
}
