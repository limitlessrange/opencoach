package dev.opencoach.mobile.ui.screens.workouts

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.ui.LocalNoGarmin
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.WorkoutSummary
import dev.opencoach.mobile.format.formatTypeKey
import dev.opencoach.mobile.api.StrengthOverview
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.i18n.strength
import dev.opencoach.mobile.i18n.workoutsScreen
import dev.opencoach.mobile.state.StrengthStore
import dev.opencoach.mobile.text.StrengthText
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.WorkoutPager
import dev.opencoach.mobile.state.WorkoutPages
import dev.opencoach.mobile.state.WorkoutsStore
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.text.WorkoutText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalInitialDetail
import dev.opencoach.mobile.ui.LocalInitialScroll
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.markAlignment
import dev.opencoach.mobile.ui.components.EmptyState
import dev.opencoach.mobile.ui.components.ErrorState
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcFilterChips
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.RootTitle
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.components.Metric
import dev.opencoach.mobile.ui.components.MetricMark
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc

/**
 * Trainingen in design v2 (system.md §2, §3; mock `workout`). iPhone: the list grouped by week (paging by `nextBefore`);
 * under the SwiftUI shell a tap pushes `workout:<id>` natively (redesign R7: native back and edge swipe), under the Compose
 * chrome the detail replaces the list with "‹ Trainingen". iPad: a 320 pt list next to the detail (the shell shows the icon
 * rail); the first workout is selected so the detail is never empty, and the back link is hidden. [pager] is the holder's
 * (`PageHolders`), so the list and its paging survive a pushed detail; null = one for this composition (the snapshots).
 */
@Composable
fun WorkoutsScreen(
    store: WorkoutsStore,
    api: OpenCoachApi,
    strength: StrengthStore? = null,
    onOpenStrength: () -> Unit = {},
    held: WorkoutPager? = null,
    /** ADR 0024 §4.2: Trainingen is a segment of Verloop, which holds the list's scroll position so a switch to Overzicht and back keeps it. */
    heldScroll: ScrollState? = null,
) {
    val scope = rememberCoroutineScope()
    val pager = remember(api, held) { held ?: WorkoutPager(scope, api) }
    val native = LocalNativeNav.current
    val pagesState by pager.state.collectAsState()
    val selected by store.selected.collectAsState()
    val regular = LocalRegular.current
    // The list's scroll position lives here, next to the pager, so it survives the detail replacing the list on iPhone
    // (back from an old workout lands where you were, not at the newest week).
    val ownScroll = rememberScrollState(LocalInitialScroll.current)
    val listScroll = heldScroll ?: ownScroll
    LaunchedEffect(pager) { if (!pager.loaded) pager.load() }
    val initialDetail = LocalInitialDetail.current
    LaunchedEffect(Unit) { initialDetail?.toLongOrNull()?.let(store::open) }

    val pages = (pagesState as? LoadState.Data)?.value
    // iPad: never an empty detail pane; select the newest workout once the list is there.
    val firstId = pages?.items?.firstOrNull()?.id
    LaunchedEffect(regular, firstId) { if (regular && store.selected.value == null && firstId != null) store.open(firstId) }

    // Kracht (ADR 0015): one door row above the list; hidden when the backend has no strength endpoint (an error answer).
    LaunchedEffect(strength) { strength?.overview?.reload() }
    val overview = strength?.overview?.state?.collectAsState()?.value
    // ADR 0033 D92: the mode decides the manual group's place, the lede and the Kracht door; not answered (yet), an error or no
    // no-Garmin environment reads as CONNECTED (nothing hidden).
    val env = LocalNoGarmin.current
    val functions = env?.functions?.view?.state?.collectAsState()?.value
    val mode = if (functions == null) GarminMode.CONNECTED else NoGarminText.mode(functions)
    val data = (overview as? LoadState.Data)?.value
    // B12 (D92): without a Garmin the door shows only when Kracht has advice or exercises (manual sessions never feed Kracht).
    val door: (@Composable () -> Unit)? =
        if (strength == null || overview is LoadState.Error) null
        else if (mode != GarminMode.CONNECTED && (data == null || (data.advice.isEmpty() && data.exercises.isEmpty()))) null
        else { { StrengthDoor(data, wide = regular, onOpen = onOpenStrength) } }
    // B13 (E31): the lede for mode NONE and PENDING is `nog.workouts.lede`; while the mode's first read runs it holds (no "je horloge" flash).
    val lede = when {
        functions is LoadState.Loading -> null
        mode != GarminMode.CONNECTED -> LocalLang.current.noGarmin["nog.workouts.lede"]
        else -> LocalLang.current.workoutsScreen.subtitle
    }

    val onAllOfType: (String) -> Unit = { type ->
        pager.load(type)
        if (!regular) store.close()
    }
    if (regular) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(Gc.spacing.list).fillMaxHeight().background(Gc.colors.surface)) {
                ListPane(pagesState, pager, selected, store::open, listScroll, wide = true, door = door, lede = lede)
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Gc.colors.hair))
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (selected != null) DetailPane(store, pages, showBack = false, onBack = store::close, onAllOfType = onAllOfType)
            }
        }
    } else if (native != null) {
        // The phone under the native shell: the list is the root; a workout is a native push (its own page, below).
        ListPane(pagesState, pager, null, { id -> native.navigate("workout", id.toString()) }, listScroll, wide = false, door = door, lede = lede)
    } else if (selected != null) {
        DetailPane(store, pages, showBack = true, onBack = store::close, onAllOfType = onAllOfType)
    } else {
        ListPane(pagesState, pager, null, store::open, listScroll, wide = false, door = door, lede = lede)
    }
}

/**
 * `workout:<id>` (redesign R7, P15): one workout as a native push in whichever stack opened it (Trainingen, a Week day). The
 * bar's title is the activity's name as sent (fallback: Trainingen). "alle van dit type" filters the list and asks the shell for
 * `workouts`: in the Trainingen stack that is back to its root list, from any other stack (a Week day, Vandaag) the list is pushed
 * there (step-B review: popping back to Week hid the filtered list in another tab).
 */
@Composable
fun WorkoutDetailPage(store: WorkoutsStore, pager: WorkoutPager, id: Long, onBack: () -> Unit) {
    LaunchedEffect(id) { if (store.selected.value != id || store.detail.state.value !is LoadState.Data) store.open(id) }
    LaunchedEffect(pager) { if (!pager.loaded) pager.load() }
    val native = LocalNativeNav.current
    val pagesState by pager.state.collectAsState()
    val detail = (store.detail.state.collectAsState().value as? LoadState.Data)?.value?.takeIf { it.workout.id == id }
    dev.opencoach.mobile.ui.NativeTitle(detail?.workout?.name ?: detail?.workout?.typeKey?.let { formatTypeKey(it, LocalLang.current) })
    DetailPane(store, (pagesState as? LoadState.Data)?.value, showBack = false, onBack = onBack, onAllOfType = { type ->
        pager.load(type)
        if (native != null) native.navigate("workouts", "") else onBack()
    })
}

@Composable
private fun ListPane(
    state: LoadState<WorkoutPages>,
    pager: WorkoutPager,
    selected: Long?,
    onOpen: (Long) -> Unit,
    scroll: ScrollState,
    wide: Boolean,
    door: (@Composable () -> Unit)?,
    lede: String?,
) {
    val lang = LocalLang.current
    val t = lang.workoutsScreen
    if (!wide) {
        // Same as Page (gutter, max width, bottom clearance) but with the hoisted scroll state.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 1100.dp).fillMaxWidth().verticalScroll(scroll)
                    .padding(start = Gc.spacing.gutter, end = Gc.spacing.gutter, top = Gc.spacing.s12, bottom = Gc.spacing.s24 + LocalBottomClearance.current),
                verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
            ) {
                RootTitle(t.title, lede)
                ListBody(state, pager, selected, onOpen, wide = false, door = door)
            }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Column(Modifier.padding(start = Gc.spacing.s16, end = Gc.spacing.s16, top = Gc.spacing.s32, bottom = Gc.spacing.s12)) {
                RootTitle(t.title, lede)
            }
            ListBody(state, pager, selected, onOpen, wide = true, door = door)
        }
    }
}

@Composable
private fun ListBody(state: LoadState<WorkoutPages>, pager: WorkoutPager, selected: Long?, onOpen: (Long) -> Unit, wide: Boolean, door: (@Composable () -> Unit)?) {
    val lang = LocalLang.current
    val t = lang.workoutsScreen
    val inset = if (wide) Modifier.padding(horizontal = Gc.spacing.s16) else Modifier
    door?.invoke()
    // ADR 0033 D92: "Zelf ingevoerd" sits above the Garmin list without a Garmin, below it with one (and then only when there are any).
    val env = LocalNoGarmin.current
    val functions = env?.functions?.view?.state?.collectAsState()?.value
    val mode = if (functions == null) GarminMode.CONNECTED else NoGarminText.mode(functions)
    LaunchedEffect(env) { env?.manual?.workouts?.reload(); env?.functions?.view?.reloadIfStale() }
    // E30: the line over the manual list lives until the person leaves Trainingen.
    DisposableEffect(env) { onDispose { env?.manual?.clearWorkoutResult() } }
    // o3-fixes-2 C10: null while the Garmin list loads, so the manual group's empty line waits for it.
    val garminRows = if (state is LoadState.Loading) null else (state as? LoadState.Data)?.value?.items?.isNotEmpty() == true
    if (env != null && mode != GarminMode.CONNECTED) Box(inset) { ManualWorkoutGroup(env, mode, garminRows = garminRows) }
    // A6: with a Garmin the group sits under the Garmin list, also when that list is empty, still loading or failed.
    // A12: the inset rides on the group itself, so a CONNECTED person without own workouts gets no empty box (the page as before O3).
    val connectedGroup: @Composable () -> Unit = { if (env != null && mode == GarminMode.CONNECTED) ManualWorkoutGroup(env, mode, inset.padding(top = Gc.spacing.s12)) }
    when (state) {
        // D92: without a Garmin the Garmin part draws nothing while it loads (the manual group above is the page).
        is LoadState.Loading -> {
            if (mode == GarminMode.CONNECTED) Box(inset) { SkeletonPanels(t.loading, listOf(220, 220)) }
            connectedGroup()
        }
        is LoadState.Error -> {
            Box(inset) { ErrorState(lang.dict.v2.errorTitle, state.error.message(lang), lang.dict.v2.retry, { pager.load() }, null, null) }
            connectedGroup()
        }
        is LoadState.Data -> {
            val pages = state.value
            val typeName = pages.type?.let { formatTypeKey(it, lang).lowercase() }
            if (pages.type != null && typeName != null) {
                // TR1: the type filter as GcFilterChips ("Alleen basketbal" chosen, "Toon alles"); either chip clears it.
                GcFilterChips(listOf(t.onlyType(typeName), t.showAllTypes), setOf(0), { pager.load(null) }, t.title, inset.padding(bottom = Gc.spacing.s8))
            }
            if (pages.items.isEmpty()) {
                // B13: without a Garmin (NONE and PENDING) the manual group above carries the empty line ("Nog geen trainingen. Voer je eerste in.").
                if (mode == GarminMode.CONNECTED) Box(inset) { EmptyState(t.emptyTitle, if (typeName != null) t.emptyType(typeName) else t.emptySentence) }
                connectedGroup()
                return
            }
            // The grouping is worked out once per loaded list, not on every recomposition.
            val weeks = remember(pages.items) { WorkoutText.weeks(pages.items) }
            weeks.forEach { week ->
                val header = WorkoutText.weekHeader(week, lang)
                if (wide) {
                    Box(Modifier.fillMaxWidth().background(Gc.colors.surface2).padding(horizontal = Gc.spacing.s16, vertical = 6.dp)) {
                        Text(header, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.semantics { heading() })
                    }
                    week.items.forEachIndexed { i, w ->
                        if (i > 0) Hairline()
                        WorkoutRow(w, selected == w.id, chevron = false) { onOpen(w.id) }
                    }
                    Hairline()
                } else {
                    GcListSection(header = header) {
                        week.items.forEach { w ->
                            val name = formatTypeKey(w.typeKey, lang)
                            GcListItem(
                                name, supporting = WorkoutText.rowDisplay(w, lang, Gc.a11y.accessibilitySize),
                                leading = { SportBar(MaterialTheme.typography.bodyLarge) }, leadingAtTop = true,
                                onClick = { onOpen(w.id) }, spoken = WorkoutText.rowSpoken(w, lang),
                            )
                        }
                    }
                }
            }
            connectedGroup()
            Column(inset.padding(top = Gc.spacing.s12, bottom = Gc.spacing.s16).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (pages.nextBefore != null) {
                    GcButton(if (pages.loadingMore) t.loadingMore else t.loadMore, { pager.loadMore() }, kind = ActionKind.Secondary, fill = true, busy = pages.loadingMore)
                    pages.moreError?.let { Text(t.loadMoreFailed, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(top = Gc.spacing.s8)) }
                } else {
                    Text(t.allLoaded, style = Gc.type.footnote, color = Gc.colors.ink2)
                }
            }
        }
    }
}

/** The way into Kracht: "Kracht · 2 voorstellen open ›", a row like a workout row (at least 56 pt). */
@Composable
private fun StrengthDoor(overview: StrengthOverview?, wide: Boolean, onOpen: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val t = lang.strength
    val preview = StrengthText.doorPreview(overview, lang)
    if (wide) {
        Box(Modifier.background(c.surface).padding(horizontal = Gc.spacing.s16)) { GcListItem(t.doorTitle, supporting = preview, onClick = onOpen) }
        Hairline()
    } else {
        GcListSection { GcListItem(t.doorTitle, supporting = preview, onClick = onOpen) }
    }
}

internal const val SPORT_BAR_TAG = "sport-bar"

/**
 * Trainingen's sport bar (14e): a data mark beside a row, 4 wide (growing with the text) and as high as the first line of the row's name. Its slot
 * is the 12 of the mark it replaces, so the words do not move.
 */
@Composable
internal fun SportBar(nameStyle: TextStyle, modifier: Modifier = Modifier) {
    val color = Metric.LOAD.color(Gc.colors)
    // The first line as it is drawn (its spare leading is trimmed, so it is less than the style's `lineHeight`), as `tickTop` measures it.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val height = remember(nameStyle, density) {
        val line = measurer.measure("0\n0", nameStyle)
        with(density) { (line.getLineBottom(0) - line.getLineTop(0)).toDp() }
    }
    Box(modifier.width(12.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = gcIconSize(4.dp), height = height).background(color, RoundedCornerShape(1.dp)).clearAndSetSemantics { testTag = SPORT_BAR_TAG })
    }
}

/** The tag of the › of a [WorkoutRow] (a position test finds it by it). */
internal const val WORKOUT_ROW_CHEVRON_TAG = "workout-row-chevron"

/** One workout: the load mark, the type in words, "za 21 nov · 0:56 · 7,5 km". At least 56 pt high. */
@Composable
internal fun WorkoutRow(w: WorkoutSummary, on: Boolean, chevron: Boolean, onClick: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val name = formatTypeKey(w.typeKey, lang)
    val meta = WorkoutText.rowDisplay(w, lang, Gc.a11y.accessibilitySize)
    val spoken = WorkoutText.rowSpoken(w, lang)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).background(if (on) c.surface2 else c.surface)
            .gcClickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { selected = on; contentDescription = spoken; role = Role.Button }
            .padding(horizontal = Gc.spacing.s16, vertical = 10.dp),
        // The marks stand at the FIRST line of the name at an accessibility size, where the name wraps (#323, review 5).
        verticalAlignment = markAlignment(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SportBar(Gc.type.bodyStrong, Modifier.align(Alignment.Top))
        Column(Modifier.weight(1f)) {
            Text(name, style = Gc.type.bodyStrong, color = c.ink)
            Text(meta, style = Gc.type.footnote, color = c.ink2)
        }
        if (chevron) Icon(GcIcons.ChevronRight, contentDescription = null, tint = c.ink2, modifier = Modifier.atFirstLine(Gc.type.bodyStrong, gcIconSize(18.dp)).size(gcIconSize(18.dp)).testTag(WORKOUT_ROW_CHEVRON_TAG))
    }
}

@Composable
private fun DetailPane(store: WorkoutsStore, pages: WorkoutPages?, showBack: Boolean, onBack: () -> Unit, onAllOfType: (String) -> Unit) {
    val lang = LocalLang.current
    val t = lang.workoutsScreen
    val state by store.detail.state.collectAsState()
    Page {
        if (showBack) {
            Box(Modifier.heightIn(min = Gc.spacing.target).gcClickable(role = Role.Button, onClick = onBack), contentAlignment = Alignment.CenterStart) {
                dev.opencoach.mobile.ui.components.BackText("‹ ${t.back}")
            }
        }
        when (val s = state) {
            is LoadState.Loading -> SkeletonPanels(t.loading, listOf(120, 160, 320, 300))
            is LoadState.Error ->
                if (s.error.status == 404) EmptyState(t.notFoundTitle, t.notFoundSentence)
                else ErrorState(t.detailError, s.error.message(lang), lang.dict.v2.retry, store.detail::reload, null, null)
            is LoadState.Data -> {
                val detail = s.value
                val typeKey = detail.workout.typeKey ?: detail.comparison.typeKey
                val count = pages?.types?.firstOrNull { it.typeKey == typeKey }?.count
                WorkoutDetailContent(detail, count, typeKey?.let { k -> { onAllOfType(k) } }, store)
            }
        }
    }
}
