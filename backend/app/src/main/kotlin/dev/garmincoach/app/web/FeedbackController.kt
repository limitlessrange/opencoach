package dev.garmincoach.app.web

import dev.garmincoach.app.auth.ClientType
import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.app.food.AppVersion
import dev.garmincoach.core.feedback.FeedbackContext
import dev.garmincoach.core.feedback.FeedbackRequest
import dev.garmincoach.core.feedback.FeedbackScreenshot
import dev.garmincoach.core.feedback.FeedbackService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** ADR 0032 section 6: `screenshot` has the shape of ADR 0029's photo (JPEG or PNG, base64). Unknown fields are ignored. */
class FeedbackBody(
    val text: String? = null,
    val page: String? = null,
    val appVersion: String? = null,
    val screenshot: PhotoBody? = null,
) {
    // The text is the person's and the screenshot is an image: neither goes into a log line or an exception message.
    override fun toString() = "FeedbackBody(${text?.length ?: 0} chars, screenshot=${screenshot != null})"
}

data class FeedbackInfoResponse(val available: Boolean, val screenshots: Boolean, val dailyLimit: Int)

/**
 * Feedback as a GitHub issue (ADR 0032 section 6). Check order: auth (the filters), available (503), the fields (400), the screenshot (400
 * PHOTO_INVALID: checked and re-encoded as JPEG without metadata, section 3), the daily limit (429), GitHub (502). The username and the client
 * type come from the session; with logins off they are the owner's name and `web`.
 */
@RestController
@RequestMapping("/api/feedback")
class FeedbackController(private val service: FeedbackService, private val sync: SyncProperties) {

    @GetMapping
    fun info(): FeedbackInfoResponse = FeedbackInfoResponse(service.available, service.screenshots, service.dailyLimit)

    @PostMapping
    fun send(@RequestBody body: FeedbackBody, http: HttpServletRequest): ResponseEntity<Void> {
        val user = checkNotNull(SessionRequests.currentUser(http)) { "no current user on a data request" }
        val client = if (SessionRequests.session(http)?.client == ClientType.APP) "app" else "web"
        val photo = body.screenshot
        val screenshot: (() -> FeedbackScreenshot)? = photo?.let { { FeedbackScreenshot(Photos.reencodeJpeg(checkNotNull(Photos.check(it)))) } }
        service.send(
            http.userId(),
            FeedbackContext(user.username, client, sync.zone, AppVersion.serverVersion()),
            FeedbackRequest(body.text, body.page, body.appVersion, screenshot),
        )
        return ResponseEntity.noContent().build()
    }
}
