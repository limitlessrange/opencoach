package dev.garmincoach.core.feedback

import java.time.ZoneId

/** The errors of `POST /api/feedback` (ADR 0032 section 6). [message] is fixed text; the code is the enum name. Nothing the person typed is ever in it. */
enum class FeedbackError(val message: String) {
    INVALID_PARAMETER("The feedback must have 1 to 2000 characters of text, a valid page and version, and a screenshot only when screenshots are on"),
    FEEDBACK_DAILY_LIMIT("The daily limit of feedback is reached"),
    FEEDBACK_FAILED("The feedback could not be sent"),
    FEEDBACK_UNAVAILABLE("Feedback is not turned on for this server"),
}

class FeedbackException(val error: FeedbackError) : RuntimeException(error.message)

/**
 * A screenshot that was checked and re-encoded as JPEG without metadata (ADR 0032 section 3). `javax.imageio` stays in `app`: core only
 * ever sees the bytes. The bytes are never printed.
 */
class FeedbackScreenshot(val jpeg: ByteArray) {
    override fun toString() = "FeedbackScreenshot(${jpeg.size} bytes)"
}

/**
 * What the person sent (ADR 0032 section 2). [screenshot] is a supplier, called only after every field check passed, so that the check
 * order of section 6 holds (shape 400, then the screenshot's own 400 PHOTO_INVALID, then the limit); null = no screenshot.
 */
class FeedbackRequest(
    val text: String?,
    val page: String?,
    val appVersion: String?,
    val screenshot: (() -> FeedbackScreenshot)? = null,
) {
    // The text is the person's: never in a log line or an exception message.
    override fun toString() = "FeedbackRequest(${text?.length ?: 0} chars)"
}

/** What the server adds (ADR 0032 section 2). [client] is `app` or `web`; [serverVersion] is `<version>[ <sha7>]`. */
data class FeedbackContext(val username: String, val client: String, val zone: ZoneId, val serverVersion: String)

/**
 * The feedback switches (ADR 0032 section 4). [available] = a token and a valid repo; [publicUrl] is the base of the screenshot link (null = screenshots off).
 * Core never sees the token: the issue tracker adapter holds it.
 */
data class FeedbackSettings(
    val available: Boolean,
    val publicUrl: String?,
    val dailyLimit: Int = DEFAULT_DAILY_LIMIT,
    val label: String = "feedback",
) {
    val screenshots: Boolean get() = available && !publicUrl.isNullOrBlank()

    companion object {
        const val DEFAULT_DAILY_LIMIT = 5
    }
}
