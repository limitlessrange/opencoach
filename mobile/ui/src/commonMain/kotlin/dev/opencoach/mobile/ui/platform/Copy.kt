package dev.opencoach.mobile.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/** What the page calls to put a text on the clipboard; tests put a fake here (null = the system clipboard). */
internal val LocalCopier = compositionLocalOf<((String) -> Unit)?> { null }

/** Puts [text] on the system clipboard (iOS: the general pasteboard; the JVM test host: nothing). */
internal expect fun copyToClipboard(text: String)

/** A function that copies a text to the clipboard: the test's [LocalCopier] or the system's. */
@Composable
internal fun rememberCopier(): (String) -> Unit = LocalCopier.current ?: ::copyToClipboard
