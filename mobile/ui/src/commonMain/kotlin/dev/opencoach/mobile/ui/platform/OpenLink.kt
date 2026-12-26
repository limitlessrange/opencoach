package dev.opencoach.mobile.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Hands [url] (a link of another app, `otpauth://...`) to the system and says whether an app took it ([onResult] runs once, on the main thread).
 * iOS: `UIApplication.open` with its completion, which says `false` when no app handles the scheme. The desktop build (snapshots, tests) opens nothing.
 */
internal expect fun openLink(url: String, onResult: (Boolean) -> Unit)

/** What the page calls to open a link; tests put a fake here. */
internal val LocalLinkOpener = staticCompositionLocalOf<(String, (Boolean) -> Unit) -> Unit> { ::openLink }
