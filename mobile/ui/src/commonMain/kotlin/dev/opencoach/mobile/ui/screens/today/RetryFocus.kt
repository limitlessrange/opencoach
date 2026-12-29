package dev.opencoach.mobile.ui.screens.today

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import dev.opencoach.mobile.state.SaverView
import dev.opencoach.mobile.text.CheckinCard
import dev.opencoach.mobile.ui.components.ClickFocus

/**
 * The card's focus rule for "Opnieuw" (v5 section 13.5 "Spoken"), for the two pages that draw the same line: when "Opnieuw" stored the
 * answer, the focus goes to the chosen word of the track ([track] is on that segment only), but only when it was still on "Opnieuw" when the
 * track turned stored (the button leaves the tree in that pass); failed again, or the person moved on: nowhere. Returns the callback that
 * tells it whether the button has the focus (`CheckinStatusRow`'s `onRetryFocus`).
 */
@Composable
internal fun rememberRetryFocus(view: SaverView, key: String, track: ClickFocus): (Boolean) -> Unit {
    val onRetry = remember { booleanArrayOf(false) }
    val state = view.tracks[key]
    val wasOnRetry = onRetry[0]
    LaunchedEffect(state) {
        if (CheckinCard.focusTrackAfterRetry(wasOnRetry, state)) track.focusSelected()
    }
    return { onRetry[0] = it }
}
