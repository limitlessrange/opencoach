package dev.opencoach.mobile.push

import dev.opencoach.mobile.state.ActiveFunctions

/**
 * ADR 0050 A6: what a tap on a notification opens. The extension puts the payload's `url` in the notification only when it is on [URLS] or is
 * `/workouts/<digits>` (with or without `?feel=1`); this maps that to a page, and anything else (no url, a made-up one) opens Vandaag.
 *
 * The answer is a token the Swift shell understands (`PushTapPage` in ShellModel.swift): `today`, `weight`, `journal:body`, `settings`, `energy`,
 * `workouts`, `workout:<id>`, `days`, `energy:check`, or [WAIT] (the functions are not read yet, so whether Gewicht or Energie is on is not known).
 * The same url list stands in Swift (`PushUrls`, PushCore/PushMessage.swift); each side has a test that compares its list with the urls
 * `PushWords.kt` (backend) can produce, so a new url is noticed by both (`PushUrlsDriftTest`, `PushUrlsTests`).
 */
object PushTaps {
    /** The plain urls of the list; `/workouts/<digits>[?feel=1]` is the one with a number. */
    val URLS: List<String> = listOf("/gewicht", "/body", "/settings", "/energie", "/energie?check=1", "/workouts", "/verloop")

    private const val WORKOUT = "/workouts/"
    private const val FEEL = "?feel=1"
    private const val MAX_DIGITS = 18

    const val TODAY = "today"
    const val WAIT = "wait"

    /** The token of `/energie?check=1` (Energie, and the check at the first statement); Energie off or not a tab: [TODAY], as `/energie`. */
    const val ENERGY_CHECK = "energy:check"

    /** The workout id of `/workouts/<digits>` or `/workouts/<digits>?feel=1`; null for every other text. Digits are ASCII 0-9 only. */
    fun workoutId(url: String): Long? {
        if (!url.startsWith(WORKOUT)) return null
        val rest = url.removePrefix(WORKOUT).removeSuffix(FEEL)
        if (rest.isEmpty() || rest.length > MAX_DIGITS || rest.any { it !in '0'..'9' }) return null
        return rest.toLongOrNull()
    }

    /** True when [url] is one the extension lets through. */
    fun isListed(url: String): Boolean = url in URLS || workoutId(url) != null

    /**
     * The token of the page for [url]. A function that is off (Gewicht, Energie) opens Vandaag; while the functions are not read yet ([known] false)
     * a url that depends on one answers [WAIT], so a tap from a closed app is not decided on the defaults.
     */
    fun target(url: String?, functions: ActiveFunctions, known: Boolean): String {
        if (url == null || !isListed(url)) return TODAY
        workoutId(url)?.let { return "workout:$it" }
        return when (url) {
            "/gewicht" -> gated(functions, known, "weight", "weight")
            "/energie" -> gated(functions, known, "energy", "energy")
            // ADR 0035 section 11.9: the evening reminder opens Energie with the check at the first statement (the shell leaves the flag; the store decides)
            "/energie?check=1" -> gated(functions, known, "energy", ENERGY_CHECK)
            "/body" -> "journal:body"
            "/settings" -> "settings"
            "/workouts" -> "workouts"
            "/verloop" -> "days"
            else -> TODAY
        }
    }

    private fun gated(functions: ActiveFunctions, known: Boolean, route: String, token: String): String = when {
        !known -> WAIT
        functions.hides(route) -> TODAY
        else -> token
    }
}
