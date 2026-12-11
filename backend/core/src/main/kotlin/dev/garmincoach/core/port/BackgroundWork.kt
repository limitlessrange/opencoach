package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId

/** Runs slow work off the request thread, for one user (the app's coach executor, ADR 0021 R21). Must never throw into the caller. */
fun interface BackgroundWork {
    /** Returns true when [work] was queued, false when it was dropped (e.g. the application is shutting down). */
    fun later(userId: UserId, what: String, work: () -> Unit): Boolean
}
