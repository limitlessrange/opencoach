package dev.garmincoach.mobile.ui.screens.days

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.state.DaysBrowser
import dev.garmincoach.mobile.ui.LocalRegular
import dev.garmincoach.mobile.ui.theme.Gc

/**
 * One day of Verloop (design v3 §3: the v2 `day` detail, kept), opened from a Verloop day row. iPhone: the details with
 * "‹ Verloop" back to the Verloop root. iPad: the shell's icon rail, a 320 pt day list and the details side by side.
 */
@Composable
fun DaysScreen(api: GarminCoachApi, date: String, onBack: () -> Unit, browser: DaysBrowser? = null) {
    val scope = rememberCoroutineScope()
    // The holder's browser (redesign R7, `PageHolders`) survives a recreated view controller; null = one for this composition.
    val held = remember(api, browser) { browser ?: DaysBrowser(scope, api) }
    DaysContent(held, date, onBack)
}

@Composable
private fun DaysContent(browser: DaysBrowser, date: String, onBack: () -> Unit) {
    LaunchedEffect(browser, date) {
        browser.start()
        browser.select(date)
    }

    if (LocalRegular.current) {
        Row(Modifier.fillMaxSize()) {
            DayList(browser, Modifier.width(Gc.spacing.list).fillMaxHeight(), onOpen = browser::select)
            Box(Modifier.width(1.dp).fillMaxHeight().background(Gc.colors.hair))
            Box(Modifier.weight(1f).fillMaxHeight()) { DayDetail(browser, onBack = onBack) }
        }
    } else {
        DayDetail(browser, onBack = onBack)
    }
}
