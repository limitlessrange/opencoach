package dev.opencoach.mobile.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/**
 * The focus of a button or a row, asked for by the app (#145). A `clickable` takes no focus while the last input was a touch, so
 * [FocusRequester.requestFocus] answers false and VoiceOver stays where it was. [request] opens the part for this one focus; it closes
 * again when the focus leaves, so no extra Tab stop stays. The focus is the part's own (it says "focused" itself), and the ring stays
 * keyboard only ([gcFocusRing]).
 */
class ClickFocus {
    internal val requester = FocusRequester()
    private var asked = false
    private var held = false

    /** True when the focus landed. Throws as [FocusRequester.requestFocus] does when the part is not on screen. */
    fun request(): Boolean {
        asked = true
        var landed = false
        try {
            landed = requester.requestFocus()
        } finally {
            // Not landed (also: nothing to ask) leaves no Tab stop behind.
            if (!landed) asked = false
        }
        return landed
    }

    /** Stands before the click in the chain. */
    fun on(modifier: Modifier): Modifier = modifier
        .focusRequester(requester)
        .onFocusChanged { if (it.isFocused) held = true else if (held) { held = false; asked = false } }
        .focusProperties { if (asked) canFocus = true }
}

internal fun Modifier.clickFocus(focus: ClickFocus): Modifier = focus.on(this)
