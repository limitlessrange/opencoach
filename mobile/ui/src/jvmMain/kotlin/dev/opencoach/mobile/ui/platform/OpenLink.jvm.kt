package dev.opencoach.mobile.ui.platform

/** The desktop build (snapshots, tests) opens no other app: nothing took the link. */
internal actual fun openLink(url: String, onResult: (Boolean) -> Unit) = onResult(false)
