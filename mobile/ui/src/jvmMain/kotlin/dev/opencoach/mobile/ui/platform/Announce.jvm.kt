package dev.opencoach.mobile.ui.platform

/** The JVM (snapshots, tests) has no screen reader: the live region stays, the tests can switch [Announce.forceNative]. */
internal actual val announcesNatively: Boolean = false

internal actual fun postAnnouncement(text: String) {}
