package dev.garmincoach.mobile.ui

import androidx.compose.ui.window.ComposeUIViewController
import androidx.compose.runtime.LaunchedEffect
import dev.garmincoach.mobile.auth.platformTokenStore
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.platformStore
import platform.UIKit.UIViewController

/** The one host of the process: settings in NSUserDefaults, the stores outside every composition (D19). */
internal val iosHost: AppHost by lazy {
    // The token is in the Keychain; the same store lets the settings delete it when the server address changes.
    val tokens = platformTokenStore()
    val settings = AppSettings(platformStore(), tokens)
    // UI tests (`-today 2026-12-01 -minute 720`) pin the clock to the fixture server's day; without the arguments it is the device's.
    val today = settings.pinnedToday
    val minute = settings.pinnedMinute
    AppHost(settings, tokens = tokens, todayDate = today?.let { d -> { d } }, minuteOfDay = minute?.let { m -> { m } })
}

/** The app for the Swift shell (iosApp/). Settings live in NSUserDefaults; nothing else is stored. */
fun MainViewController(): UIViewController = ComposeUIViewController {
    LaunchedEffect(Unit) { iosHost.auth.start() }
    App(iosHost.settings, host = iosHost)
}
