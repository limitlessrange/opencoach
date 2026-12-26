package dev.opencoach.app.auth

/**
 * ADR 0049 section 3.4: the name of a web session's device, made at login from the `User-Agent` (the header itself is never stored). First match wins on
 * both sides, in the order of the lists; `Safari · Mac`, only one known: that one, none: null (the client then says "Browser" or "App").
 */
object DeviceLabel {
    private val BROWSERS = listOf(
        "Edg" to "Edge",
        "OPR/" to "Opera",
        "SamsungBrowser/" to "Samsung Internet",
        "Firefox/" to "Firefox",
        "FxiOS/" to "Firefox",
        "Chrome/" to "Chrome",
        "CriOS/" to "Chrome",
        "Safari/" to "Safari",
    )

    private val SYSTEMS = listOf(
        "iPhone" to "iPhone",
        "iPad" to "iPad",
        "Android" to "Android",
        "CrOS" to "ChromeOS",
        "Windows" to "Windows",
        "Macintosh" to "Mac",
        "Linux" to "Linux",
    )

    fun of(userAgent: String?): String? {
        if (userAgent.isNullOrEmpty()) return null
        val browser = BROWSERS.firstOrNull { userAgent.contains(it.first) }?.second
        val system = SYSTEMS.firstOrNull { userAgent.contains(it.first) }?.second
        return listOfNotNull(browser, system).takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
}
