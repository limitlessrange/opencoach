package dev.opencoach.mobile.ui.platform

/** The JVM host only renders snapshots and runs tests: no clipboard (tests use [LocalCopier]). */
internal actual fun copyToClipboard(text: String) = Unit
