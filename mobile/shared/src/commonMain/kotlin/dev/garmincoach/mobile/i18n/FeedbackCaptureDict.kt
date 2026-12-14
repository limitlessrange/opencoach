package dev.garmincoach.mobile.i18n

/**
 * App-only words of the screenshot bar (ADR 0032 section 12.5). They are NOT part of the section 8.1 dictionary ([FeedbackDict], exactly
 * twenty keys, shared with the web by the parity tests); `FeedbackCaptureWordsTest` asserts them verbatim. The bar's primary button
 * reads `feedback.title` from [FeedbackDict].
 */
class FeedbackCaptureDict(private val words: Map<String, String>) {
    operator fun get(key: String): String = words[key] ?: error("missing feedback capture word: $key")
    val keys: Set<String> get() = words.keys
}

val Lang.feedbackCapture: FeedbackCaptureDict get() = if (this == Lang.NL) NlFeedbackCapture else EnFeedbackCapture

val NlFeedbackCapture = FeedbackCaptureDict(
    mapOf(
        "feedback.capture.prompt" to "Feedback geven met deze screenshot?",
        "feedback.capture.notNow" to "Niet nu",
    ),
)

val EnFeedbackCapture = FeedbackCaptureDict(
    mapOf(
        "feedback.capture.prompt" to "Send feedback with this screenshot?",
        "feedback.capture.notNow" to "Not now",
    ),
)
