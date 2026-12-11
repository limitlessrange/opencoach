package dev.garmincoach.mobile.ui.theme

import androidx.compose.runtime.Composable

/** The JVM target (tests, desktop preview) has no Dynamic Type: the defaults. */
@Composable
actual fun rememberPlatformA11y(): PlatformA11y = PlatformA11y()
