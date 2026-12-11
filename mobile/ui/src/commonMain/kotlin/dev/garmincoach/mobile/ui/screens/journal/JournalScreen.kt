package dev.garmincoach.mobile.ui.screens.journal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.BodySeverity
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.dagboek
import dev.garmincoach.mobile.state.BodyStore
import dev.garmincoach.mobile.state.DagboekStore
import dev.garmincoach.mobile.state.JournalStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.message
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.LocalRegular
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.ErrorState
import dev.garmincoach.mobile.ui.components.GcFilterChips
import dev.garmincoach.mobile.ui.components.GcSegmented
import dev.garmincoach.mobile.ui.components.RootTitle
import dev.garmincoach.mobile.ui.components.RoundIconButton
import dev.garmincoach.mobile.ui.components.Severity
import dev.garmincoach.mobile.ui.components.SkeletonPanels
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.icons.GcIcons
import dev.garmincoach.mobile.ui.theme.Gc

/**
 * Dagboek in design v2 (system.md §2, mocks `journal` and `body`): the tab holds the journal AND Lichaam, switched by
 * the quiet scope control at the top (state kept while the app runs). [startOnBody] opens on Lichaam (start tab `body`).
 */
@Composable
fun JournalScreen(
    store: JournalStore,
    api: GarminCoachApi,
    startOnBody: Boolean = false,
    onSettings: () -> Unit = {},
    onOpen: (String) -> Unit = {},
    /** The holder's stores (redesign R7, `PageHolders`): a pushed body region shares them with the page under it. Null = own ones. */
    heldExtras: DagboekStore? = null,
    heldBody: BodyStore? = null,
    /**
     * The route argument after `body` (redesign §6.6): "" = Lichaam, "add" = Lichaam with the region chips open (Plek toevoegen),
     * "<zoom key>" or "<zoom key>|<part>" = a region zoomed in (`body:<region>`, a native push of its own). Null = no body start.
     */
    bodyArg: String? = null,
) {
    val scope = rememberCoroutineScope()
    val extras = remember(store, api, heldExtras) { heldExtras ?: DagboekStore(scope, api, store) }
    val body = remember(api, heldBody) { heldBody ?: BodyStore(scope, api) }
    val zoomed = bodyArg != null && bodyArg.isNotEmpty() && bodyArg != "add"
    var scopeIndex by rememberSaveable { mutableIntStateOf(if (startOnBody || bodyArg != null) 1 else 0) }
    // A zoomed region is its own page: no scope control above it (back is the native back to Lichaam).
    val header: @Composable ColumnScope.() -> Unit = { if (!zoomed) Header(scopeIndex, { scopeIndex = it }, onSettings) }
    if (scopeIndex == 0) {
        DagboekPage(store, extras, body, header, onBody = { scopeIndex = 1 }, onOpen = onOpen)
    } else {
        BodyPage(body, header, onOpen = onOpen, start = bodyArg)
    }
}

/** Large title per scope (the native bar's under the SwiftUI shell), the settings button on the Compose chrome's phone, then the scope control. */
@Composable
private fun ColumnScope.Header(scopeIndex: Int, onScope: (Int) -> Unit, onSettings: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.dagboek
    val regular = LocalRegular.current
    // ADR 0024 §4.4: inside Verloop's Dagboek segment the segment control above is the title and the only segmented control; the scope is a
    // small row of chips under it (Dagboek | Lichaam), so the two read as one hierarchy and both stay one tap away.
    if (LocalJournalEmbedded.current) {
        androidx.compose.foundation.layout.Box(Modifier.padding(top = Gc.spacing.s4, bottom = Gc.spacing.s8)) {
            GcFilterChips(listOf(t.scopeJournal, t.scopeBody), setOf(scopeIndex), { onScope(it) }, t.scopeA11y)
        }
        return
    }
    val title = if (scopeIndex == 0) t.scopeJournal else t.scopeBody
    // Step-B review nit: the native bar's title follows the scope (Dagboek │ Lichaam).
    dev.garmincoach.mobile.ui.NativeTitle(title)
    // Design pass S10: no settings circle (the native bar owns Instellingen; the Compose chrome is only the snapshot host).
    RootTitle(title, if (scopeIndex == 0) t.subtitle else t.bodySubtitle)
    // §8.10: the scope as GcSegmented(Switch) (a 1 pt edge on the chosen segment, fixing the old hair edge).
    GcSegmented(listOf(t.scopeJournal, t.scopeBody), scopeIndex, onScope, Modifier.fillMaxWidth().padding(top = Gc.spacing.s4, bottom = Gc.spacing.s4), a11yLabel = t.scopeA11y)
}

/**
 * ADR 0024 §4.4: Dagboek is Verloop's third segment, which keeps one scroll position per segment; the Verloop root provides the Dagboek
 * segment's here. Null (a pushed Dagboek page, a body region) = the page's own.
 */
val LocalJournalEmbedded = androidx.compose.runtime.compositionLocalOf { false }

val LocalJournalScroll =androidx.compose.runtime.compositionLocalOf<androidx.compose.foundation.ScrollState?> { null }

/** A page with the header, then loading (static skeleton), error (retry) or [content]. */
@Composable
internal fun <T> ScopedPage(
    state: LoadState<T>,
    header: @Composable ColumnScope.() -> Unit,
    onRetry: () -> Unit,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    val lang = LocalLang.current
    Page(scroll = LocalJournalScroll.current) {
        header()
        when (state) {
            is LoadState.Loading -> SkeletonPanels(lang.dict.v2.loading)
            is LoadState.Error -> ErrorState(lang.dict.v2.errorTitle, state.error.message(lang), lang.dict.v2.retry, onRetry, null, null)
            is LoadState.Data -> content(state.value)
        }
    }
}

/** A section block with the v2 section gap under it. */
@Composable
internal fun ColumnScope.Block(content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.foundation.layout.Column(Modifier.padding(bottom = Gc.spacing.s8), content = content)
}

internal fun severityOf(s: BodySeverity): Severity = when (s) {
    BodySeverity.MILD -> Severity.MILD
    BodySeverity.BAD -> Severity.BAD
    else -> Severity.MODERATE
}
