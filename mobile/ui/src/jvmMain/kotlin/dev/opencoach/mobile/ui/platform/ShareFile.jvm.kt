package dev.opencoach.mobile.ui.platform

/** The desktop build (snapshots, tests) has no share sheet: it closes at once. */
internal actual fun shareFile(path: String, anchor: ShareAnchor, onClosed: (Boolean) -> Unit) = onClosed(false)
