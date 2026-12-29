package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.ui.components.ErrorState
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.theme.Gc

/** The active language; every screen reads its words through it so a switch re-renders everything. */
val LocalLang = compositionLocalOf { Lang.NL }

/** Regular width (iPad, ≥ 700 pt): two columns, sidebar. */
val LocalRegular = compositionLocalOf { false }

/**
 * How many in-Compose sheets are up (an Energie sheet adds one while it is shown). The shell hides its tab bar while this is above 0, so a
 * sheet covers the whole screen (design review E11b S5). Null outside the app shell.
 */
val LocalSheetCount = compositionLocalOf<androidx.compose.runtime.MutableState<Int>?> { null }

/** Room the screen leaves at the bottom (the floating tab bar on iPhone). */
val LocalBottomClearance = compositionLocalOf<Dp> { 0.dp }

/**
 * The [LocalBottomClearance] of a native screen (ADR 0024 §4.1, step-B review): the bottom safe area (tab bar, home indicator)
 * plus 16, never the keyboard. `safeDrawing` includes the IME, and the screen root's `imePadding` already shrinks the viewport by
 * the keyboard, so a clearance with the IME in it gave every page a keyboard-high dead band and floated the chat composer a
 * keyboard above the keyboard. With the keyboard up the clearance is 16 (the keyboard covers the tab bar and the home indicator).
 */
fun bottomClearance(safeDrawing: WindowInsets, ime: WindowInsets, density: Density): Dp =
    with(density) { safeDrawing.exclude(ime).getBottom(density).toDp() } + 16.dp

/** Debug: a sub-page to open at start (launch argument `-initialDetail`: a workout id or an effect card id). */
val LocalInitialDetail = compositionLocalOf<String?> { null }

/** #90: under the native shell, the shell says the domain switcher stands in the page (not in the bar); see `SwitcherPlace`. */
val LocalDomainSwitcherInPage = compositionLocalOf { false }

/** Debug: the scroll offset a page starts at (launch argument `-initialScroll`, for screenshots of long pages). */
val LocalInitialScroll = compositionLocalOf { 0 }

/**
 * Native navigation (design v4 §9 P1, shell spike): set when a SwiftUI NavigationStack owns push/pop. [navigate] pushes
 * `(route, arg)`; screens then drop their own back links.
 */
class NativeNav(
    val navigate: (String, String) -> Unit,
    val back: () -> Unit,
    /** ADR 0021 R32: the settings form on screen; the shell's Annuleren / Opslaan act on it. */
    val forms: dev.opencoach.mobile.state.FormRegistry? = null,
    /** A native `confirmationDialog` (title, destructive verb, optional message, what the verb does); null = the page draws its own. */
    val confirm: ((String, String, String?, () -> Unit) -> Unit)? = null,
    /** Redesign R3: the native bar's title of this page when it is only known once the data is there (a workout's name). */
    val title: ((String) -> Unit)? = null,
)
val LocalNativeNav = compositionLocalOf<NativeNav?> { null }

/**
 * ADR 0033 (D92): what the no-Garmin screens need besides their own stores: the mode, the manual entries and the two form routes
 * (`manual-workout`, `food-body`; [open] takes route and argument). Null = nothing (a CONNECTED user's screens are unchanged).
 */
class NoGarminEnv(
    val functions: dev.opencoach.mobile.state.FunctionsStore,
    val manual: dev.opencoach.mobile.state.ManualStore,
    val open: (String, String) -> Unit,
)
val LocalNoGarmin = compositionLocalOf<NoGarminEnv?> { null }

/**
 * D82 (notifications.md 3.1): what the workout detail's feel block needs to show the due spots of Vandaag: the Today store (its status
 * is the source; loaded when absent) and the door `spot:<part>` that pushes the spot's page over the current stack. Null = no rows.
 */
class SpotDoor(val today: dev.opencoach.mobile.state.TodayStore, val open: (String) -> Unit)
val LocalSpotDoor = compositionLocalOf<SpotDoor?> { null }

/** Hands [text] to the native bar as this page's title (no-op under the Compose chrome or while [text] is null). */
@Composable
fun NativeTitle(text: String?) {
    val nav = LocalNativeNav.current
    androidx.compose.runtime.LaunchedEffect(nav, text) { if (text != null && text.isNotBlank()) nav?.title?.invoke(text) }
}

/** True under the SwiftUI shell, whose bar owns the title, the back button and (on tab roots) the toolbar (redesign R2, R3). */
@Composable
fun nativeChrome(): Boolean = LocalNativeNav.current != null

/** Which text field of one screen has the focus; every text field reports through [textFocus]. */
class TextFocus {
    private val focused = mutableSetOf<Any>()
    val typing: Boolean get() = focused.isNotEmpty()
    fun set(field: Any, isFocused: Boolean) { if (isFocused) focused.add(field) else focused.remove(field) }
}

val LocalTextFocus = staticCompositionLocalOf<TextFocus?> { null }

/** On every text field: tells the screen's [TextFocus] whether this field has the focus. */
@Composable
fun Modifier.textFocus(): Modifier {
    val holder = LocalTextFocus.current ?: return this
    val field = remember { Any() }
    DisposableEffect(holder) { onDispose { holder.set(field, false) } }
    return onFocusChanged { holder.set(field, it.isFocused) }
}

/**
 * #233 (a): a turn of the screen puts the keyboard away. Turned with the keyboard up, the iPad kept the keyboard's room and left the
 * lower half blank until a field was tapped again. Only while a text field has the focus: a button keeps it (keyboard, Full Keyboard Access).
 */
@Composable
fun KeyboardAwayOnTurn(landscape: Boolean, text: TextFocus) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val last = remember { mutableStateOf(landscape) }
    LaunchedEffect(landscape) {
        if (last.value != landscape) {
            last.value = landscape
            if (text.typing) {
                focus.clearFocus(force = true)
                keyboard?.hide()
            }
        }
    }
}

/**
 * Like Messages: a tap on something that is not itself tappable, and the start of a drag, put the keyboard away (the focus
 * moves off the field). A button or a field consumes its own tap, so those never get here. Observes only, consumes nothing.
 * The drag is read in the Initial pass (the scroll consumes it later); programmatic scrolls are not touches and never dismiss.
 */
@Composable
fun Modifier.dismissKeyboardOnTapOrDrag(): Modifier {
    val focus = LocalFocusManager.current
    return this
        .pointerInput(focus) { detectTapGestures { focus.clearFocus() } }
        .pointerInput(focus) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var dragging = false
                while (!dragging) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        dragging = true
                        focus.clearFocus()
                    }
                }
            }
        }
}

/** A scrolling page with the v2 gutter and a readable maximum width; [scroll] = a hoisted scroll state (Vandaag's fold fit reads it). */
@Composable
fun Page(maxWidth: Dp = 1100.dp, scroll: ScrollState? = null, top: Dp = Gc.spacing.s12, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = maxWidth).fillMaxWidth().dismissKeyboardOnTapOrDrag().verticalScroll(scroll ?: rememberScrollState(LocalInitialScroll.current))
                .padding(start = Gc.spacing.gutter, end = Gc.spacing.gutter, top = top, bottom = Gc.spacing.s24 + LocalBottomClearance.current),
            verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
            content = content,
        )
    }
}

/** Loading (static skeleton), error (v2 error state with retry) or the content of a LoadState. */
@Composable
fun <T> Loaded(state: LoadState<T>, loading: String, failed: String, onRetry: () -> Unit, content: @Composable (T) -> Unit) {
    val lang = LocalLang.current
    when (state) {
        is LoadState.Loading -> Page { SkeletonPanels(loading) }
        is LoadState.Error -> Page { ErrorState(failed, state.error.message(lang), lang.dict.v2.retry, onRetry, null, null) }
        is LoadState.Data -> content(state.value)
    }
}
