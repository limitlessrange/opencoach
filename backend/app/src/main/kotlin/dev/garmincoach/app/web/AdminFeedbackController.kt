package dev.garmincoach.app.web

import dev.garmincoach.app.auth.AuthException
import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.auth.Role
import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.feedback.FeedbackService
import dev.garmincoach.core.model.UserId
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** 404 `FEEDBACK_SCREENSHOT_NOT_FOUND`: no such user, row or screenshot, or purged. Fixed text, the ids are never echoed. */
class FeedbackScreenshotNotFoundException : RuntimeException("This screenshot does not exist or has been deleted")

/**
 * ADR 0032 section 6 and ADR 0019 U20: the ONE admin read of another user's data, a screenshot the sender chose to send to the admins. By sender
 * id and the row's random id (from the issue link); there is no list endpoint and no other table is reachable. Checks in this order: logins off
 * -> `404 AUTH_DISABLED`, no session -> `401`, not an ADMIN -> `403 ADMIN_REQUIRED` (also for a non-admin's own row), then the ids. The read
 * runs in the sender's [UserScope] and nowhere else; afterwards the request's scope is the admin's again. Always registered (ADR 0019 U14).
 */
@RestController
@RequestMapping("/api/admin/feedback")
class AdminFeedbackController(private val service: FeedbackService, private val auth: AuthProperties) {

    @GetMapping("/{userId}/{id}/screenshot")
    fun screenshot(@PathVariable userId: String, @PathVariable id: String, http: HttpServletRequest): ResponseEntity<ByteArray> {
        requireAdmin(http)
        val sender = userId.toLongOrNull()?.takeIf { it > 0 } ?: throw FeedbackScreenshotNotFoundException()
        val row = id.takeIf { CANONICAL_UUID.matches(it) }?.let(UUID::fromString) ?: throw FeedbackScreenshotNotFoundException()
        val image = UserScope.run(sender) { service.screenshot(UserId(sender), row) } ?: throw FeedbackScreenshotNotFoundException()
        return ResponseEntity.ok()
            .contentType(MediaType.IMAGE_JPEG)
            .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
            .header("X-Content-Type-Options", "nosniff")
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
            .body(image.jpeg)
    }

    private fun requireAdmin(http: HttpServletRequest) {
        if (!auth.enabled) throw AuthException.authDisabled()
        val user = SessionRequests.session(http)?.user ?: throw AuthException.unauthenticated()
        if (user.role != Role.ADMIN) throw AuthException.adminRequired()
    }

    private companion object {
        val CANONICAL_UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    }
}
