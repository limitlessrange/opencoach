package dev.opencoach.app.web

/** The API level this server speaks (ADR 0044 section 4). */
object ServerApi {
    /** Raised when the app needs something new from the server, ADR 0044 section 4; never lowered. */
    const val LEVEL = 1
}
