package dev.garmincoach.mobile.i18n

/**
 * The words of feedback as a GitHub issue: ADR 0032 section 8.1 table, copied verbatim, key by key. `{n}`, `{max}` and `{limit}` are
 * placeholders. `FeedbackWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one character
 * or one key. The backend sends codes only (`FEEDBACK_DAILY_LIMIT`, ...); these are the words.
 */
class FeedbackDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test. */
    operator fun get(key: String): String = words[key] ?: error("missing feedback word: $key")
    val keys: Set<String> get() = words.keys

    /** [key] with its `{name}` placeholders filled. */
    fun w(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { acc, (name, value) -> acc.replace("{$name}", value) }
}

val Lang.feedback: FeedbackDict get() = if (this == Lang.NL) NlFeedback else EnFeedback

val NlFeedback = FeedbackDict(
    mapOf(
        "feedback.group" to "Feedback",
        "feedback.title" to "Feedback geven",
        "feedback.intro" to "Wat valt je op, wat werkt niet, wat kan beter? Je feedback komt als issue op GitHub bij de maker van OpenCoach.",
        "feedback.text" to "Je feedback",
        "feedback.counter" to "{n}/{max}",
        "feedback.counterSpoken" to "{n} van {max} tekens",
        "feedback.sends" to "Meegestuurd: je gebruikersnaam, de pagina waar je was en de versie van de app. Verder alleen wat je hier typt of toevoegt.",
        "feedback.screenshot.add" to "Screenshot toevoegen",
        "feedback.screenshot.remove" to "Screenshot weghalen",
        "feedback.screenshot.preparing" to "Screenshot voorbereiden…",
        "feedback.screenshot.alt" to "Je screenshot",
        "feedback.screenshot.warning" to "Een screenshot kan gezondheidsgegevens laten zien. Hij gaat niet naar GitHub: alleen de beheerder van OpenCoach kan hem bekijken, en na 30 dagen wordt hij gewist.",
        "feedback.send" to "Versturen",
        "feedback.sending" to "Versturen…",
        "feedback.sent" to "Bedankt, je feedback is binnen.",
        "feedback.again" to "Nog iets sturen",
        "feedback.error.FEEDBACK_DAILY_LIMIT" to "Je hebt vandaag al {limit} keer feedback gestuurd. Morgen kan het weer.",
        "feedback.error.FEEDBACK_FAILED" to "Versturen lukte niet. Je tekst staat er nog; probeer het straks opnieuw.",
        "feedback.error.FEEDBACK_UNAVAILABLE" to "Feedback geven staat op deze server niet aan.",
        "feedback.error.PHOTO_INVALID" to "Deze afbeelding kan ik niet lezen. Kies een andere.",
    ),
)

val EnFeedback = FeedbackDict(
    mapOf(
        "feedback.group" to "Feedback",
        "feedback.title" to "Send feedback",
        "feedback.intro" to "What stands out, what doesn't work, what could be better? Your feedback arrives as an issue on GitHub for the maker of OpenCoach.",
        "feedback.text" to "Your feedback",
        "feedback.counter" to "{n}/{max}",
        "feedback.counterSpoken" to "{n} of {max} characters",
        "feedback.sends" to "Sent along: your username, the page you were on and the app version. Nothing else but what you type or add here.",
        "feedback.screenshot.add" to "Add a screenshot",
        "feedback.screenshot.remove" to "Remove screenshot",
        "feedback.screenshot.preparing" to "Preparing screenshot…",
        "feedback.screenshot.alt" to "Your screenshot",
        "feedback.screenshot.warning" to "A screenshot can show health data. It does not go to GitHub: only the OpenCoach admin can view it, and it is deleted after 30 days.",
        "feedback.send" to "Send",
        "feedback.sending" to "Sending…",
        "feedback.sent" to "Thanks, your feedback is in.",
        "feedback.again" to "Send something else",
        "feedback.error.FEEDBACK_DAILY_LIMIT" to "You've sent feedback {limit} times today. You can send more tomorrow.",
        "feedback.error.FEEDBACK_FAILED" to "Sending didn't work. Your text is still here; try again later.",
        "feedback.error.FEEDBACK_UNAVAILABLE" to "Feedback is not turned on for this server.",
        "feedback.error.PHOTO_INVALID" to "I can't read this image. Choose another one.",
    ),
)
