package dev.opencoach.mobile.ui.screens.today

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/** ADR 0048 R32: how often the page reads the device's clock again while it is on screen. */
const val DEVICE_MINUTE_TICK_MS = 60_000L

/**
 * The device's minute of the day for the rows of Vandaag that depend on the time ("tijd voorbij", the current planned meal): read when the
 * page is drawn, when it comes back to the front (the app returns, `ON_RESUME`) and once a minute while it stays (a session can end with no
 * data change). The tick runs only while [visible] (the page on show): a Vandaag kept alive under another page or tab does not tick, and
 * reads the clock once when it is shown again. When the composition ends (the page is not kept) nothing ticks either.
 */
@Composable
internal fun rememberDeviceMinute(visible: Boolean = true, read: () -> Int): Int {
    val readNow by rememberUpdatedState(read)
    var minute by remember { mutableIntStateOf(read()) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) minute = readNow() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        minute = readNow()
        while (true) {
            delay(DEVICE_MINUTE_TICK_MS)
            minute = readNow()
        }
    }
    return minute
}
