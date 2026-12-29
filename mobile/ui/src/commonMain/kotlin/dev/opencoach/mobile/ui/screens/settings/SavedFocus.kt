package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import dev.opencoach.mobile.state.BaseForm
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * #145 (rulings 2026-12-25 §17): after a successful save the focus goes to the row that was changed, on every settings page. The
 * form says which row ([backTo], or [SavedFocus] for a change on the page itself); that row takes the focus when it is drawn
 * ([savedFocus]) and the wish is gone. Where the changed row is gone: the row that took its place, else the next row of the list,
 * else the previous one, else the list's heading ([afterRemoval]).
 */
internal object SavedFocus {
    /** One wish for the whole app: under the SwiftUI shell the form and the page with the row are separate compositions. */
    val wanted = MutableStateFlow<String?>(null)

    /**
     * A wish no row has taken does not wait: it goes when the person leaves the settings, when a new form starts and when the session
     * changes (logout, another server), so a row never takes the focus for a save of an earlier visit.
     */
    fun drop() {
        wanted.value = null
    }
}

/** The keys of the rows that take the focus. A new item is known by its name (the server gives the id). */
internal object FocusKeys {
    const val GARMIN_KEY = "garmin-key"
    const val MODEL = "model"
    const val PROFILE = "profile"
    const val MEALIE = "mealie"
    const val MEALIE_SERVER = "mealie-server"
    const val SERVER = "server"
    const val PASSWORD = "password"
    const val USER_PASSWORD = "user-password"
    const val DEVICE_CALENDARS = "device-calendars"
    const val DEVICE_OFF = "device-off"
    const val FEEDS = "feeds"
    const val MEALS = "meals"
    const val OWN = "own-activities"
    const val NOTIFY_DEVICES = "notify-devices"
    const val USERS = "users"
    const val FEEDBACK = "feedback"

    /** The fixed session just added to the coach draft: the last one of the list. */
    const val FIXED_ADDED = "fixed-added"

    /** The Taalmodel form's two picker boxes, after a row of the model list is picked. */
    const val MODEL_FIELD = "model-field"
    const val FALLBACK_FIELD = "fallback-field"

    /** The states a removal or an unlink ends: the wish waits until they are off the screen. */
    const val GARMIN_LINKED = "garmin-linked"
    const val MODEL_LINKED = "model-linked"
    const val MEALIE_LINKED = "mealie-linked"

    private const val NEW = ":new:"

    fun feed(id: Any) = "feed:$id"
    fun meal(id: Any?) = "meal:$id"
    fun own(id: Any) = "own:$id"
    fun user(id: Any) = "user:$id"
    fun workout(id: Any) = "workout:$id"
    fun notifyDevice(id: Any) = "notify-device:$id"

    /** The wish for the row of the [kind] ("feed", "own", "user") that was not there before the save. */
    fun new(kind: String, known: Collection<Any?>) = "$kind$NEW${known.joinToString(",")}"

    /** [new] after an add; with the list not read ([known] is null) any row could be taken for the new one, so the [heading]. */
    fun added(kind: String, known: Collection<Any?>?, heading: String) = if (known == null) heading else new(kind, known)

    /** The wish for [target] once [removed] has left the screen. */
    fun after(removed: String, target: String) = "$removed>$target"

    /** The wish after [gone] leaves [rows]: the next row, else the previous one, else the [heading] of the now empty list. */
    fun <T> afterRemoval(rows: List<T>, gone: T, key: (T) -> String, heading: String): String {
        val i = rows.indexOf(gone)
        val next = rows.getOrNull(i + 1) ?: rows.getOrNull(i - 1)
        return after(key(gone), next?.let(key) ?: heading)
    }

    /** Whether the row [key] is the one [wanted]; [present] are the keys on screen that a removal waits for. */
    fun matches(wanted: String, key: String, present: Collection<String> = emptyList()): Boolean {
        if ('>' in wanted) return wanted.substringAfter('>') == key && wanted.substringBefore('>') !in present
        if (NEW !in wanted) return wanted == key
        return key.startsWith(wanted.substringBefore(':') + ":") && key.substringAfter(':') !in wanted.substringAfter(NEW).split(",")
    }
}

private const val SETTLE_FRAMES = 2

/**
 * Whether this composition's page is fully on screen. Under the SwiftUI shell the form leaves with a UIKit pop that moves VoiceOver
 * itself when it ends, so a wish waits for the page's `viewDidAppear`; in the Compose chrome a drawn page is on screen.
 */
internal val LocalPageShown = staticCompositionLocalOf<StateFlow<Boolean>> { MutableStateFlow(true) }

/** #145: this form's saved row. Kept on the form, so the native bar's Opslaan says it too. */
internal fun BaseForm.focusOnSaved(key: () -> String) {
    // A form without its wish yet is a new one (one found again under its model list keeps it).
    if (whenSaved == null) SavedFocus.drop()
    whenSaved = { SavedFocus.wanted.value = key() }
}

/**
 * This row takes the focus when [match]es the wanted key. A clickable row is its own focus target; [own] is for a heading or a
 * fact, which is no Tab stop and can take the focus only while it is asked (as #129).
 */
@Composable
internal fun Modifier.savedFocus(own: Boolean = false, match: (String) -> Boolean): Modifier {
    val wanted by SavedFocus.wanted.collectAsState()
    val click = remember { ClickFocus() }
    val requester = click.requester
    var asked by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    val shown by LocalPageShown.current.collectAsState()
    // Keyed on the answer, not on the wish: a wish that waits for a removed row to leave ([FocusKeys.after]) comes true later.
    val hit = shown && wanted?.let(match) == true
    LaunchedEffect(hit) {
        if (!hit) return@LaunchedEffect
        if (own) asked = true else {
            // The page the form was on leaves in the same frame and clears the focus with it: ask once it has gone.
            repeat(SETTLE_FRAMES) { withFrameNanos { } }
            runCatching { click.request() }
            SavedFocus.wanted.value = null
        }
    }
    LaunchedEffect(asked) {
        if (!asked) return@LaunchedEffect
        repeat(SETTLE_FRAMES) { withFrameNanos { } }
        runCatching { requester.requestFocus() }
        SavedFocus.wanted.value = null
        // An attempt that did not land leaves no Tab stop behind.
        if (!held) asked = false
    }
    if (!own) return clickFocus(click)
    return focusRequester(requester)
        .onFocusChanged { if (it.isFocused) held = true else if (held) { held = false; asked = false } }
        .then(if (asked) Modifier.focusable() else Modifier)
}

@Composable
internal fun Modifier.savedFocus(key: String, present: Collection<String> = emptyList(), own: Boolean = false): Modifier =
    savedFocus(own) { FocusKeys.matches(it, key, present) }
