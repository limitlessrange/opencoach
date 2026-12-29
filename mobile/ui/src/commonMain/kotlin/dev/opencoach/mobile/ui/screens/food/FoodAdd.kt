package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.DisclosureArrowAtFirstLine
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import dev.opencoach.mobile.ui.components.gcClickable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.fillMaxSize
import dev.opencoach.mobile.state.PlannedFocusTarget
import dev.opencoach.mobile.text.PlannedRowMode
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.EstimateItem
import dev.opencoach.mobile.api.FoodRecentItem
import dev.opencoach.mobile.api.FoodRecipe
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.PlannedMealItem
import dev.opencoach.mobile.api.PortionWords
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.photo
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.ui.components.PhotoAttach
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.AddStep
import dev.opencoach.mobile.state.LookupState
import dev.opencoach.mobile.state.MealPage
import dev.opencoach.mobile.state.MealStack
import dev.opencoach.mobile.state.MealFocusTarget
import androidx.compose.foundation.focusable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.testTag
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.markAlignment
import dev.opencoach.mobile.state.AmountForm
import dev.opencoach.mobile.state.EstimateConfirmForm
import dev.opencoach.mobile.state.EstimateDraft
import dev.opencoach.mobile.state.EstimateState
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.QuickForm
import dev.opencoach.mobile.state.RecipeForm
import dev.opencoach.mobile.state.ScanState
import dev.opencoach.mobile.state.SearchState
import dev.opencoach.mobile.text.FoodField
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.Nova
import dev.opencoach.mobile.text.Portions
import dev.opencoach.mobile.i18n.portion
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.Segmented
import dev.opencoach.mobile.ui.components.SpinnerLine
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.theme.Gc

// The add flow (docs/design/v4/food.md section 4-5): Gepland / Zoeken / Beschrijven / Snel and the steps behind them. One
// composable serves the phone sheet (the SwiftUI shell pushes the steps natively: ROOT and STEP), the docked panel and the
// Compose chrome (DOCKED: a step replaces the pane, "‹ Zoeken" above it, the commit at the bottom).

enum class AddMode {
    /** The sheet's root page: the method panes only. */
    ROOT,
    /** A pushed step of the sheet (amount, recipe, estimate): its content only; the commit is the bar's. */
    STEP,
    /** The docked panel and the Compose chrome page: panes and steps in one place. */
    DOCKED,
}

/** Test tag of the "{name} zelf invullen" links of the estimate confirm step. */
const val ADD_OWN = "food.estimate.addOwn"
const val OWN_CANCEL = "food.estimate.addOwn.cancel"
const val DROPPED_REST = "food.estimate.droppedRest"

/** A sheet that was just presented is still moving: the picker of a "Foto" request waits for it (a picker cannot present over it). */
private const val PHOTO_SETTLE_MS = 450L

/** What the add flow asks of its host: the coach opt-in and the model link. */
class AddHooks(val onOptIn: () -> Unit, val onLinkModel: () -> Unit)

/** #236: this panel stands behind the "+" sheet; it takes no focus ask, the sheet's page does. */
internal val LocalBehindSheet = compositionLocalOf { false }

/** The add flow. [title] shows the panel title (docked); the sheet has its own bar. */
@Composable
fun AddPanel(add: FoodAddStore, food: FoodStore, hooks: AddHooks, mode: AddMode, modifier: Modifier = Modifier, title: Boolean = false, onFinished: () -> Unit = {}) {
    val step by add.step.collectAsState()
    // D97 3: the pages of "Mijn maaltijden" (list, log step, change page) are shown before the step behind them (a late estimate waits in the draft).
    val flowPage by add.meals.page.collectAsState()
    val sheetOpen by add.meals.sheetOpen.collectAsState()
    // The docked panel and the "+" sheet share one flow: while the sheet is open (it shows the pages natively) the panel behind it stays at its root.
    val mealPage = if (mode == AddMode.DOCKED) MealStack.panelPage(flowPage, sheetOpen) else flowPage
    CompositionLocalProvider(LocalBehindSheet provides (mode == AddMode.DOCKED && sheetOpen)) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when {
                mode == AddMode.STEP && mealPage != MealPage.Root -> MealPagesContent(add, food, mealPage, inline = false, onDone = onFinished)
                mode == AddMode.DOCKED && mealPage != MealPage.Root -> MealPagesContent(add, food, mealPage, inline = true, onDone = onFinished)
                mode == AddMode.STEP -> StepContent(add, step, inline = false, onDone = onFinished)
                mode == AddMode.DOCKED && step !is AddStep.Root -> StepContent(add, step, inline = true, onDone = onFinished)
                else -> RootPanes(add, food, hooks, title, docked = mode == AddMode.DOCKED)
            }
        }
    }
}

@Composable
private fun RootPanes(add: FoodAddStore, food: FoodStore, hooks: AddHooks, title: Boolean, docked: Boolean) {
    val lang = LocalLang.current
    val notice by add.meals.notice.collectAsState()
    val mealAsk by add.meals.focusAsk.collectAsState()
    val resultFocus = remember { FocusRequester() }
    // D97 3 / review S4: the result line of a saved meal takes focus in the docked panel (it has no bar to do it; a sheet shows the page natively).
    val titleFocus = remember { FocusRequester() }
    val behind = LocalBehindSheet.current
    LaunchedEffect(mealAsk?.seq) {
        val ask = mealAsk
        if (behind) return@LaunchedEffect
        if (docked && ask?.target == MealFocusTarget.RESULT) { withFrameNanos { }; runCatching { resultFocus.requestFocus() }; add.meals.focusTaken(ask.seq) }
        // The list closed to the root by itself (review S3): the panel has no bar, so its title takes the focus.
        if (docked && title && ask?.target == MealFocusTarget.ROOT_HEADING) { withFrameNanos { }; runCatching { titleFocus.requestFocus() }; add.meals.focusTaken(ask.seq) }
    }
    val dayState by food.day.state.collectAsState()
    val selected by add.method.collectAsState()
    val result by add.result.collectAsState()
    val undo by food.undo.collectAsState()
    val deleted by food.deleted.collectAsState()
    val date by add.date.collectAsState()
    // The day's planned meals decide whether Gepland exists; read through the loader so a logged meal drops it.
    val methods = remember(dayState, date) { add.methods() }
    val chose by add.chose.collectAsState()
    // F31.2: the default (Beschrijven) follows the coach profile and the model, which may arrive after the panel painted.
    val availability = add.watch.map { it.collectAsState().value }
    val method = remember(dayState, date, selected, chose, availability) { add.effectiveMethod() }
    if (title) Text(lang.food["food.add.title"], style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.testTag(MealTags.ROOT_TITLE).focusRequester(titleFocus).focusable().semantics { heading() })
    // D97 3: the notice of a closed list (the last meal was deleted) and the door "Mijn maaltijden  4 ›" stand ABOVE the methods; no door, no meals.
    MealsRootNotice(add)
    MealsDoor(add)
    // §8.4 + ADR 0024 §2 (D56 amended): the methods as GcSegmented(Switch) with the 44 pt scan button at the row's end on every pane
    // (below the segments at an accessibility size). A scan from another pane opens Zoeken, where the result and the camera state show.
    GcSegmented(
        methods.map { lang.food["food.method.$it"] }, methods.indexOf(method), { add.selectMethod(methods[it]) },
        a11yLabel = lang.food["food.add.title"],
        // Design pass S7: the four methods and the scan button on one row at 393 pt (one control, not a 2 × 2 grid).
        compact = true,
        trailing = if (add.scanner.supported) ({
            OutlineIconButton(GcIcons.Scan, lang.food["food.scan"]) { add.selectMethod(AddMethod.SEARCH); add.scanBarcode() }
        }) else null,
    )
    result?.let { line ->
        Polite(
            "✓ " + FoodText.resultLine(line.name, line.count, line.estimate, line.slot, lang),
            if (line.meal) Modifier.testTag(MealTags.RESULT).focusRequester(resultFocus).focusable() else Modifier,
        )
        // D75: the undo of a one-tap "+" lives as long as this line is the page's result line (no timer).
        val u = undo?.takeIf { it.line === line }
        if (u != null) UndoVerb(u) { add.undoResult() }
    }
    // After the undo of a "+" the pane says what was removed, like the web (the added line went with the undo).
    MealStack.deletedLine(result, notice, deleted, date)?.let { Polite("✓ " + FoodText.w(lang, "food.deleted", "name" to (it.name ?: ""))) }
    when (method) {
        AddMethod.PLANNED -> PlannedPane(add, food)
        AddMethod.SEARCH -> SearchPane(add)
        AddMethod.DESCRIBE -> DescribePane(add, hooks)
        AddMethod.QUICK -> QuickPane(add)
    }
}

// ---- Gepland ----

@Composable
private fun PlannedPane(add: FoodAddStore, food: FoodStore) {
    val lang = LocalLang.current
    val dayState by food.day.state.collectAsState()
    val busy by food.busyPlanned.collectAsState()
    val failed by food.failedPlanned.collectAsState()
    val meals = remember(dayState) { add.planned() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        meals.forEach { meal ->
            PlannedMealRow(meal, pane = true, busy = meal.key in busy, failed = meal.key in failed) {
                if (food.needsQuick(meal)) add.quickFor(meal.recipeName, meal.slot).also { add.selectMethod(AddMethod.QUICK) } else food.eatPlanned(meal)
            }
        }
        Foot(lang.food["food.planned.paneNote"], Modifier.padding(top = 8.dp))
    }
}

/** What the day page adds to a planned row (F35); the add flow's pane passes none. [onSkip] gets true for the swipe. */
internal class PlannedSkipActions(
    val onSkip: (viaSwipe: Boolean) -> Unit,
    val onUnskip: () -> Unit,
    /** The failed line's retry repeats the failed skip or put-back instead of "Gegeten". */
    val retryIsSkip: Boolean,
    /** Where accessibility focus goes in this row, once it is on screen in the matching state. */
    val focus: PlannedFocusTarget? = null,
    val onFocusTaken: () -> Unit = {},
)

fun plannedRowTag(key: String) = "food.planned.row.$key"
fun plannedEatTag(key: String) = "food.planned.eat.$key"
fun plannedSkipTag(key: String) = "food.planned.skip.$key"
fun plannedUnskipTag(key: String) = "food.planned.unskip.$key"
fun plannedSkippedTextTag(key: String) = "food.planned.skipped.$key"

/**
 * One planned meal: "Gepland  Linzensoep" + line 2 + the outline "Gegeten" capsule (the spinner in its place while it runs).
 * On the day page ([skip] set, [pane] false) it also has the "Niet gegeten" link under line 2 and the end-to-start swipe, and a
 * skipped meal reads as one quiet line with "Terugzetten" (F35.5).
 */
// confirmValueChange is deprecated upstream, but F35.5a is built on it: the PUT starts and the veto (false) snaps the row back.
@Suppress("DEPRECATION")
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun PlannedMealRow(meal: PlannedMealItem, pane: Boolean, busy: Boolean, failed: Boolean, skip: PlannedSkipActions? = null, onEat: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val mode = if (skip == null) PlannedRowMode.EAT else FoodText.plannedRowMode(meal, pane)
    val stacked = Gc.a11y.accessibilitySize
    val key = meal.key
    val eatFocus = remember { ClickFocus() }
    val unskipFocus = remember { ClickFocus() }
    // F35.5c: after a tapped skip focus goes to "Terugzetten", after a put-back to "Gegeten" (once the row shows that state).
    LaunchedEffect(skip?.focus, mode) {
        val s = skip ?: return@LaunchedEffect
        val target = when {
            s.focus == PlannedFocusTarget.UNSKIP && mode == PlannedRowMode.SKIPPED -> unskipFocus
            s.focus == PlannedFocusTarget.EAT && mode != PlannedRowMode.SKIPPED -> eatFocus
            else -> null
        }
        if (target != null) { runCatching { target.request() }; s.onFocusTaken() }
    }
    val failedLine: @Composable () -> Unit = {
        if (failed) FailedRetry(lang.food["food.saveFailed"]) {
            val retry = if (skip != null && skip.retryIsSkip) ({ if (meal.skipped) skip.onUnskip() else skip.onSkip(false) }) else onEat
            Verb(lang.food["food.saveRetry"], onClick = retry)
        }
    }
    if (skip != null && mode == PlannedRowMode.SKIPPED) {
        val spoken = FoodText.plain("${lang.food["food.planned.skipped"]}: ${meal.recipeName}")
        val unskipSpoken = "${lang.food["food.planned.unskip"]}: ${meal.recipeName}"
        val unskip: @Composable () -> Unit = {
            Verb(lang.food["food.planned.unskip"], Modifier.clickFocus(unskipFocus).testTag(plannedUnskipTag(key)), enabled = !busy, spoken = unskipSpoken) { skip.onUnskip() }
        }
        Column(Modifier.fillMaxWidth().testTag(plannedRowTag(key))) {
            if (stacked) Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.testTag(plannedSkippedTextTag(key)).clearAndSetSemantics { contentDescription = spoken }) {
                    Text(lang.food["food.planned.skipped"], style = Gc.type.subhead, color = c.ink2)
                    dev.opencoach.mobile.ui.components.BreakText(meal.recipeName, style = Gc.type.subheadRegular, color = c.ink2)
                }
                unskip()
            } else Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(end = 8.dp).testTag(plannedSkippedTextTag(key)).clearAndSetSemantics { contentDescription = spoken }) {
                    Text(lang.food["food.planned.skipped"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(end = 8.dp))
                    dev.opencoach.mobile.ui.components.BreakText(meal.recipeName, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.weight(1f))
                }
                unskip()
            }
            failedLine()
        }
        return
    }
    val second = FoodText.plannedSecondLine(meal, lang, pane)
    val spoken = FoodText.plain("${lang.plan["today.planned"]}: ${meal.recipeName}, $second")
    val eat: @Composable () -> Unit = {
        Box(Modifier.widthIn(min = 96.dp), contentAlignment = if (stacked) Alignment.CenterStart else Alignment.CenterEnd) {
            // §8.3/§8.4: the outline Gegeten, a spinner in its place (same width) while the post runs.
            GcButton(
                lang.food["food.planned.eat"], onEat, Modifier.clickFocus(eatFocus).testTag(plannedEatTag(key)), kind = ActionKind.Secondary, busy = busy,
                spoken = "${lang.food["food.planned.eat"]}: ${meal.recipeName}",
            )
        }
    }
    // The "Niet gegeten" link: its own line under line 2, left aligned, inside the text column so the capsule column does not move.
    val skipLink: @Composable () -> Unit = {
        if (skip != null) Verb(
            lang.food["food.planned.skip"], Modifier.testTag(plannedSkipTag(key)), enabled = !busy,
            spoken = "${lang.food["food.planned.skip"]}: ${meal.recipeName}", inShape = true,
        ) { skip.onSkip(false) }
    }
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().testTag(plannedRowTag(key))) {
            // At accessibility sizes the capsule goes under the text: beside it the name would get a letter per line (F6 review M3).
            if (stacked) Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
                    Text(lang.plan["today.planned"], style = Gc.type.subhead, color = c.ink2)
                    dev.opencoach.mobile.ui.components.BreakText(meal.recipeName, style = Gc.type.subheadRegular, color = c.ink)
                    Text(second, style = Gc.type.footnote, color = c.ink2)
                }
                skipLink()
                eat()
            } else Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Column(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
                        Row {
                            Text(lang.plan["today.planned"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(end = 8.dp))
                            dev.opencoach.mobile.ui.components.BreakText(meal.recipeName, style = Gc.type.subheadRegular, color = c.ink)
                        }
                        Text(second, style = Gc.type.footnote, color = c.ink2)
                    }
                    skipLink()
                }
                eat()
            }
            failedLine()
        }
    }
    if (skip == null || mode != PlannedRowMode.EAT_SKIP) { body(); return }
    // F35.5a: swipe from the trailing to the leading edge; the PUT starts and the row snaps back (it never leaves an empty background).
    val state = androidx.compose.material3.rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            if (v == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart && !busy) skip.onSkip(true)
            false
        },
        positionalThreshold = { total -> total * SWIPE_THRESHOLD },
    )
    androidx.compose.material3.SwipeToDismissBox(
        state = state,
        modifier = Modifier.testTag(plannedSwipeTag(key)),
        enableDismissFromStartToEnd = false,
        gesturesEnabled = !busy,
        backgroundContent = {
            // Only while dragging: surface2 with the word at the trailing edge (no icon, no red: nothing is deleted).
            if (state.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart) {
                Box(Modifier.fillMaxSize().background(c.surface2).clearAndSetSemantics { }, contentAlignment = Alignment.CenterEnd) {
                    Text(lang.food["food.planned.skip"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink, modifier = Modifier.padding(end = 16.dp))
                }
            }
        },
    ) {
        Box(Modifier.background(c.bg)) { body() }
    }
}

private const val SWIPE_THRESHOLD = 0.4f
fun plannedSwipeTag(key: String) = "food.planned.swipe.$key"

// ---- Zoeken ----

@Composable
private fun SearchPane(add: FoodAddStore) {
    val lang = LocalLang.current
    val state by add.search.collectAsState()
    val scan by add.scan.collectAsState()
    val recentState by add.recent.state.collectAsState()
    var focusKey by remember { mutableIntStateOf(0) }
    val loading = state is SearchState.Loading
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // §8.4: the field with its "Zoek" inside; the scan button is the method row's (every pane).
        // D91 amendment (#121): the full sentence took six lines at the largest text and jumped to one at the first letter, so the hint is shorter there.
        val name = lang.food["food.search.placeholder"]
        SearchField(
            add.query, add::setQuery, if (Gc.a11y.accessibilitySize) lang.food["food.search.placeholder.short"] else name, lang.food["food.search.submit"],
            loading = state == SearchState.Loading(false), onSubmit = add::submit, focusKey = focusKey, spokenName = name,
        )
        if (scan == ScanState.DENIED) ResultLine(lang.food["food.scan.noCamera"], action = lang.food["food.scan.allow"], onAction = { add.allowCamera() })
        // ADR 0022 F28.6a: the own products that match the field (read once per open, filtered here as you type) show first, above everything.
        val queryText by add.query.collectAsState()
        // D97 3: from 2 typed characters her saved meals come first, above "Eigen producten" and everything else, with a hairline under them.
        MealsSearchGroup(add, queryText)
        val ownState by add.ownProducts.state.collectAsState()
        val ownRows = remember(queryText, ownState) { add.ownRows(queryText) }
        if (ownRows.isNotEmpty()) {
            Column(Modifier.testTag(OwnTags.ROWS)) {
                Text(lang.food["food.own.title"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp).semantics { heading() })
                ownRows.forEach { p -> ProductRow(add, p) }
            }
            // A hairline sets the own rows apart from what Open Food Facts answers under them.
            if (state is SearchState.Results) dev.opencoach.mobile.ui.components.Hairline(Modifier.testTag(OwnTags.RULE))
        }
        when (val s = state) {
            is SearchState.Loading -> if (s.barcode) SpinnerLine(Gc.type.subheadRegular) {
                Text(lang.food["food.barcode.looking"], style = Gc.type.subheadRegular, color = Gc.colors.ink2)
            }
            is SearchState.Problem -> {
                Polite(if (s.tooShort) lang.food["error.QUERY_TOO_SHORT"] else FoodText.searchProblem(requireNotNullError(s), lang))
                when (s.code) {
                    "PRODUCT_NOT_FOUND" -> FlowVerbs {
                        // F28.6b: the typed barcode the lookup did not know, filled in; the own product comes first (the way on that keeps the code).
                        Verb(lang.food["food.own.new"], Modifier.testTag(OwnTags.NEW)) { add.openOwnForm(barcode = s.query) }
                        Verb(lang.food["food.notFound.byName"]) { add.searchByName(); focusKey++ }
                        Verb(lang.food["food.search.toQuick"]) { add.toQuick() }
                    }
                    "FOOD_RATE_LIMIT", "FOOD_SOURCE_UNAVAILABLE" -> Foot(lang.food["food.offDown.recent"])
                }
                if (s.recipes.isNotEmpty()) RecipeList(add, s.recipes)
            }
            is SearchState.None -> {
                Polite(FoodText.w(lang, "food.search.none", "q" to s.query))
                FlowVerbs {
                    // F28.6b: the search words become the name.
                    Verb(lang.food["food.own.new"], Modifier.testTag(OwnTags.NEW)) { add.openOwnForm(name = s.query) }
                    Verb(lang.food["food.search.toQuick"]) { add.toQuick() }
                }
            }
            is SearchState.Results -> {
                // F18.2: results without kcal sit below the others in a collapsed group; when none has kcal the list shows open.
                var groupOpen by remember(s) { mutableStateOf(false) }
                if (s.allUnknown) Polite(lang.food["food.search.allUnknown"], Modifier.testTag(SearchTags.ALL_UNKNOWN))
                Column {
                    s.known.forEach { p -> ProductRow(add, p) }
                    if (s.allUnknown) s.unknown.forEach { p -> ProductRow(add, p) }
                    else if (s.unknown.isNotEmpty()) {
                        NoKcalGroupHeader(FoodText.w(lang, "food.search.noKcalGroup", "n" to s.unknown.size.toString()), groupOpen) { groupOpen = !groupOpen }
                        if (groupOpen) s.unknown.forEach { p -> ProductRow(add, p) }
                    }
                }
                // F18.3: the coach can estimate what the search could not give (hidden while describing is unavailable).
                add.watch.forEach { it.collectAsState().value }
                if (s.unknown.isNotEmpty() && add.describeAvailable()) Verb(lang.food["food.search.estimate"], Modifier.testTag(SearchTags.ESTIMATE)) { add.estimateFrom(s.query.ifBlank { add.query.value }) }
                // The OFF attribution sits directly under the OFF results, before the recipes (food.md 4.4, F6 review).
                if (s.products.isNotEmpty()) Attribution(null)
                if (s.recipes.isNotEmpty()) RecipeList(add, s.recipes)
                // F28.6b: under the results, the person can make the product themselves.
                Verb(lang.food["food.own.new"], Modifier.testTag(OwnTags.NEW)) { add.openOwnForm(name = s.query) }
            }
            SearchState.Idle -> Unit
        }
        val recent = (recentState as? LoadState.Data)?.value?.items.orEmpty()
        // The recent list stays until the answer arrives (food.md 4.4).
        val showRecent = state is SearchState.Idle || state is SearchState.Loading || (state as? SearchState.Problem)?.let { it.tooShort || it.code == "FOOD_RATE_LIMIT" || it.code == "FOOD_SOURCE_UNAVAILABLE" } == true
        if (showRecent && recent.isNotEmpty()) {
            RecentList(add, recent)
            // F12.4: Open Food Facts data is shown here too when an item of the list comes from it.
            if (recent.any { it.source == dev.opencoach.mobile.api.FoodSource.OFF }) Attribution(null)
        }
        Foot(lang.food["off.privacy"], soft = true)
    }
}

internal object SearchTags {
    const val ALL_UNKNOWN = "food.search.allUnknown"
    const val GROUP = "food.search.noKcalGroup"
    const val ESTIMATE = "food.search.estimate"
}

@Composable
private fun ProductRow(add: FoodAddStore, p: dev.opencoach.mobile.api.FoodProduct) {
    val lang = LocalLang.current
    val second = FoodText.resultLine(p, lang)
    val chip = Nova.chipOf(p.nova, lang)
    PickRow(p.name, second, FoodText.plain("${p.name}, $second" + chip.spokenTail()), chip = chip) { add.openProduct(p) }
}

/** The chip's sentence at the end of a row's accessible name; the chip itself is silent. */
private fun Nova.Chip?.spokenTail(): String = this?.let { ", ${it.spoken}" }.orEmpty()

/** One control: the group title with its state as expand or collapse action (the screen reader says which). */
@Composable
private fun NoKcalGroupHeader(title: String, open: Boolean, onToggle: () -> Unit) {
    val state = LocalLang.current.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"]
    dev.opencoach.mobile.ui.components.DisclosureRow(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).gcClickable(role = Role.Button, onClick = onToggle)
            .clearAndSetSemantics {
                testTag = SearchTags.GROUP
                contentDescription = title
                role = Role.Button
                stateDescription = state
                if (open) collapse { onToggle(); true } else expand { onToggle(); true }
            },
    ) {
        Text(title, style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.weight(1f))
        DisclosureArrowAtFirstLine(open, Gc.type.subhead)
    }
}

private fun requireNotNullError(s: SearchState.Problem) = s.error ?: dev.opencoach.mobile.api.ApiException(dev.opencoach.mobile.api.ApiException.Kind.INVALID_RESPONSE)

@Composable
private fun RecipeList(add: FoodAddStore, recipes: List<FoodRecipe>) {
    val lang = LocalLang.current
    Column {
        Text(lang.food["food.search.recipes"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp).semantics { heading() })
        recipes.forEach { r ->
            val second = FoodText.recipeLine(r.kcalPerServing, lang)
            PickRow(r.name, second, FoodText.plain("${r.name}, $second")) { add.openRecipe(r) }
        }
    }
}

@Composable
private fun RecentList(add: FoodAddStore, items: List<FoodRecentItem>) {
    val lang = LocalLang.current
    val words by add.portions.list.collectAsState()
    val slot by add.recentSlot.collectAsState()
    val missing by add.recentSlotMissing.collectAsState()
    val asks by add.recentSlotAsks.collectAsState()
    val busy by add.recentBusy.collectAsState()
    val failed by add.recentFailed.collectAsState()
    Column {
        Text(lang.food["food.search.recent"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp).semantics { heading() })
        // D75 section 4: the meal the "+" adds to, above the list.
        RecentSlotMenu(slot, missing, asks, add::pickRecentSlot)
        Spacer(Modifier.height(4.dp))
        // F29 / D87: the picked meal's items first; the rest follows under a plain label (the rows already end in their own Hairline), read in
        // order, not focusable. `index` is the server position.
        FoodText.mealFirst(items, slot).forEach { (i, index, labelBefore) ->
            if (labelBefore) {
                Spacer(Modifier.height(12.dp))
                Text(lang.food["food.search.recentRest"], style = Gc.type.footnote.copy(fontWeight = FontWeight.W500), color = Gc.colors.ink2)
                Spacer(Modifier.height(4.dp))
            }
            val name = i.name?.takeIf { it.isNotBlank() } ?: lang.food["food.entry.unnamed"]
            val second = FoodText.recentLine(i, lang, words)
            val chip = Nova.recentChip(i.nova, i.source, lang)
            val spoken = FoodText.plain("$name, $second" + chip.spokenTail())
            if (add.canQuickAdd(i)) {
                val amount = FoodText.amountOrCount(i.amount, i.unit, i.portion, i.count, lang, words)
                RecentRow(
                    name, second, spoken,
                    RecentPlus(FoodText.plain(FoodText.w(lang, "food.recent.add", "name" to name, "amount" to amount)), index in busy, index in failed, { add.addRecent(index, i) }, recentAddTag(index)),
                    chip = chip,
                ) { add.openRecent(i) }
            } else PickRow(name, second, spoken, chip = chip) { add.openRecent(i) }
        }
    }
}

// ---- Beschrijven ----

@Composable
private fun DescribePane(add: FoodAddStore, hooks: AddHooks) {
    val lang = LocalLang.current
    val state by add.estimate.collectAsState()
    val text by add.estimateText.collectAsState()
    val problem = (state as? EstimateState.Problem)
    val code = problem?.error?.code
    // The coach profile and the model arrive after the pane opened; reading them through the store redraws the pane when they do.
    add.watch.forEach { it.collectAsState().value }
    val off = add.coachOff() || code == "COACH_DISABLED"
    // F5 review: a model known to be unlinked opens like COACH_DISABLED (no field, no "Schat in"); a 503 after a call keeps the field.
    val unlinkedKnown = add.modelUnlinked()
    val unlinkedAnswered = code == "COACH_UNAVAILABLE"
    // F17.4: "Foto" on the Eten day asked for the picture; the pane takes the request once, after the sheet settled.
    val photoRequested by add.photoRequested.collectAsState()
    LaunchedEffect(photoRequested, off, unlinkedKnown) {
        if (photoRequested && !off && !unlinkedKnown) {
            delay(PHOTO_SETTLE_MS)
            if (add.takePhotoRequest()) add.attachPhotoDefault()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (off) {
            Polite(lang.food["error.COACH_DISABLED"])
            CommitCapsule(lang.plan["optin.title"], busy = false, onClick = hooks.onOptIn)
            return@Column
        }
        if (unlinkedKnown) {
            Polite(lang.food["error.COACH_UNAVAILABLE"])
            Verb(lang.plan["chat.connect"] + " ›", onClick = hooks.onLinkModel)
            return@Column
        }
        FoodTextArea(
            lang.food["estimate.label"], add.estimateText, add::setEstimateText, lang.food["estimate.placeholder"], enabled = state != EstimateState.Working,
            error = if (problem?.tooShort == true) lang.food["estimate.tooShort"] else null,
        )
        val chars = FoodText.codePoints(text)
        if (chars >= 450) Foot(FoodText.w(lang, "estimate.count", "n" to chars.toString()), Modifier.padding(horizontal = 16.dp).fillMaxWidth())
        if (problem?.tooShort == true) Polite(lang.food["estimate.tooShort"], Modifier.padding(horizontal = 16.dp), Gc.type.footnote)
        // ADR 0029 section 6: the photo button (Secondary, with the camera of the day page's "Foto": #313) and, once attached, its thumbnail.
        val attached by add.photo.collectAsState()
        val unreadable by add.photoUnreadable.collectAsState()
        val preparing by add.photoPreparing.collectAsState()
        PhotoAttach(attached, add.canTakePhoto(), onPick = add::attachPhoto, onRemove = add::removePhoto, enabled = state != EstimateState.Working, preparing = preparing, icon = GcIcons.Camera)
        if (unreadable) Polite(lang.photo["photo.invalid"], Modifier.padding(horizontal = 16.dp), Gc.type.footnote)
        val provider = add.provider() ?: lang.plan["provider.unknown"]
        Foot(if (attached != null) lang.photo.w("photo.privacy", "provider" to provider) else FoodText.w(lang, "estimate.privacy", "provider" to provider))
        if (state == EstimateState.Working) {
            SpinnerLine(Gc.type.subheadRegular) {
                Text(lang.food["estimate.working"], style = Gc.type.subheadRegular, color = Gc.colors.ink2)
            }
        } else {
            problem?.error?.let { error -> Polite(FoodText.estimateProblem(error, lang)) }
            when {
                // A button that can only fail again is hidden: the limit leaves Snel, an unlinked model leaves the link.
                code == "ESTIMATE_DAILY_LIMIT" -> Verb(lang.food["food.search.toQuick"]) { add.toQuick("") }
                unlinkedAnswered -> Verb(lang.plan["chat.connect"] + " ›", onClick = hooks.onLinkModel)
                // ESTIMATE_FAILED: "Schat in" resends the field; no separate retry verb.
                else -> CommitCapsule(lang.food["estimate.submit"], busy = false, onClick = add::submitEstimate, enabled = !preparing)
            }
        }
    }
}

// ---- Snel ----

@Composable
private fun QuickPane(add: FoodAddStore) {
    val form by add.quick.collectAsState()
    val ownPending by add.ownPending.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        QuickFields(form)
        // F17.6: Snel was opened for a dropped item of a kept estimate: Annuleren brings the estimate back.
        if (ownPending) GcButton(LocalLang.current.food["food.cancel"], { add.cancelOwn() }, Modifier.fillMaxWidth().testTag(OWN_CANCEL), kind = ActionKind.Secondary)
    }
}

@Composable
private fun QuickFields(form: QuickForm) {
    val lang = LocalLang.current
    val errors by form.fieldErrors.collectAsState()
    val saving by form.saving.collectAsState()
    val slot by form.slot.collectAsState()
    val missing by form.slotMissing.collectAsState()
    val general by form.general.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FoodInput(lang.food["food.quick.name"], form.fields.name, { form.fields.name.value = it; form.edited(FoodField.NAME) }, FoodField.NAME, errors, placeholder = lang.food["food.quick.nameHint"], enabled = !saving)
        FoodInput(lang.food["food.quick.kcal"], form.fields.kcal, { form.fields.kcal.value = it; form.edited(FoodField.KCAL) }, FoodField.KCAL, errors, keyboard = KeyboardType.Decimal, enabled = !saving)
        MacroRow(form.fields, errors, saving) { form.edited(it) }
        Foot(lang.food["food.quick.macrosHint"], Modifier.padding(horizontal = 16.dp), soft = true)
        SlotPicker(slot, missing, form::slotChosen)
        general?.let { Polite(lang.food[it]) }
        CommitCapsule(lang.food["food.amount.add"], busy = saving, onClick = { form.save {} })
    }
}

@Composable
internal fun MacroRow(fields: dev.opencoach.mobile.state.NutritionFields, errors: Map<FoodField, String>, saving: Boolean, focus: FoodField? = null, edited: (FoodField) -> Unit) {
    val lang = LocalLang.current
    // Observable: the alcohol field appears when the coach supplies alcohol (ADR 0022 F32), not only when the editor opens.
    val alcoholShown by fields.alcoholShownFlow.collectAsState()
    // F33.1 (b): after a coach fill, keyboard and VoiceOver focus go to the first field it filled.
    val requesters = remember { FoodField.entries.associateWith { androidx.compose.ui.focus.FocusRequester() } }
    LaunchedEffect(focus, alcoholShown) { focus?.let { f -> requesters[f]?.requestFocus() } }
    fun req(f: FoodField) = Modifier.focusRequester(requesters.getValue(f))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Three fields in a row where they fit (a phone column); in a narrower panel they wrap instead of breaking their labels.
        AmountRow {
            FoodInput(lang.food["food.quick.protein"], fields.protein, { fields.protein.value = it; edited(FoodField.PROTEIN); edited(FoodField.MACROS) }, FoodField.PROTEIN, errors, KeyboardType.Decimal, enabled = !saving, modifier = Modifier.widthIn(min = 112.dp).weight(1f).align(Alignment.Bottom).then(req(FoodField.PROTEIN)))
            FoodInput(lang.food["food.quick.carbs"], fields.carbs, { fields.carbs.value = it; edited(FoodField.CARBS); edited(FoodField.MACROS) }, FoodField.CARBS, errors, KeyboardType.Decimal, enabled = !saving, modifier = Modifier.widthIn(min = 112.dp).weight(1f).align(Alignment.Bottom).then(req(FoodField.CARBS)))
            FoodInput(lang.food["food.quick.fat"], fields.fat, { fields.fat.value = it; edited(FoodField.FAT); edited(FoodField.MACROS) }, FoodField.FAT, errors, KeyboardType.Decimal, if (alcoholShown) ImeAction.Next else ImeAction.Done, enabled = !saving, modifier = Modifier.widthIn(min = 112.dp).weight(1f).align(Alignment.Bottom).then(req(FoodField.FAT)))
        }
        // ADR 0022 F27.6: the alcohol field only for an item that has alcohol (a new Snel entry has none).
        if (alcoholShown) FoodInput(lang.food["food.quick.alcohol"], fields.alcohol, { fields.alcohol.value = it; edited(FoodField.ALCOHOL); edited(FoodField.MACROS) }, FoodField.ALCOHOL, errors, KeyboardType.Decimal, ImeAction.Done, enabled = !saving, modifier = Modifier.fillMaxWidth().then(req(FoodField.ALCOHOL)))
        errors[FoodField.MACROS]?.let { Polite(lang.food[it], Modifier.padding(horizontal = 16.dp), Gc.type.footnote) }
    }
}

// ---- the steps ----

@Composable
private fun StepContent(add: FoodAddStore, step: AddStep, inline: Boolean, onDone: () -> Unit) {
    val lang = LocalLang.current
    // A pushed step's commit is the native bar's: the form goes in the registry the bar acts on (as the settings forms do).
    val native = dev.opencoach.mobile.ui.LocalNativeNav.current
    val form: dev.opencoach.mobile.state.SaveForm? = when (step) {
        is AddStep.Amount -> step.form
        is AddStep.Recipe -> step.form
        is AddStep.Estimate -> step.form
        is AddStep.Own -> step.form
        is AddStep.Lookup, AddStep.Root -> null
    }
    if (!inline && form != null) {
        androidx.compose.runtime.DisposableEffect(form, native) {
            native?.forms?.register(form)
            onDispose { native?.forms?.unregister(form) }
        }
    }
    if (inline) {
        val back = when (step) {
            is AddStep.Amount, is AddStep.Recipe, is AddStep.Lookup, is AddStep.Own -> lang.food["food.method.SEARCH"]
            is AddStep.Estimate -> lang.food["food.method.DESCRIBE"]
            AddStep.Root -> ""
        }
        Verb("‹ $back", spoken = back) { add.back() }
    }
    when (step) {
        is AddStep.Own -> OwnProductStep(step.form, inline, onDone)
        is AddStep.Amount -> AmountStep(add, step.form, inline, onDone)
        is AddStep.Recipe -> RecipeStep(step.form, inline, onDone)
        is AddStep.Estimate -> EstimateStep(step.form, add, inline, onDone)
        is AddStep.Lookup -> LookupStep(add, step.state)
        AddStep.Root -> Unit
    }
}

@Composable
private fun AmountStep(add: FoodAddStore, form: AmountForm, inline: Boolean, onDone: () -> Unit) {
    val lang = LocalLang.current
    val errors by form.fieldErrors.collectAsState()
    val saving by form.saving.collectAsState()
    val slot by form.slot.collectAsState()
    val missing by form.slotMissing.collectAsState()
    val general by form.general.collectAsState()
    val unit by form.fields.unit.collectAsState()
    val amountText by form.fields.amount.collectAsState()
    val kcalText by form.fields.kcal.collectAsState()
    val p = form.product
    val asPortion by form.asPortion.collectAsState()
    val countText by form.count.collectAsState()
    val words by form.portions.list.collectAsState()
    val nutrition = remember(amountText, unit, kcalText, asPortion, countText) { form.nutrition() }
    val portion = form.portion
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            dev.opencoach.mobile.ui.components.BreakText(p.name, style = Gc.type.takeaway.hyphenated(), color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
            Foot(FoodText.resultLine(p, lang))
            // #238: the only place a scanned product can show its group.
            Nova.chipOf(p.nova, lang)?.let { chip ->
                Box(Modifier.padding(top = 4.dp).clearAndSetSemantics { contentDescription = chip.spoken }) { EntryNoteLine(null, chip, 0L, chipTag = SEARCH_CHIP_TAG) }
            }
        }
        // F28.6c: after the own-product form saved, the amount step opens with its polite line.
        form.notice?.let { Polite(it, Modifier.testTag(OwnTags.SAVED)) }
        // F28.6d: the verb of an own product; an OWN entry's editor has none (the entry keeps its copy).
        // It shows only while the live product (its real barcode) is known: from the loaded own list, not from a recent item alone.
        val ownState by add.ownProducts.state.collectAsState()
        if (p.own && remember(p, ownState) { add.liveOwn(p) } != null) Verb(lang.food["food.own.edit"], Modifier.testTag(OwnTags.EDIT)) { add.editOwn(p, form.slot.value) }
        // ADR 0030: a product that carries a portion is added as a count of it, with a switch to grams.
        if (portion != null) {
            val switch = listOf(Portions.word(words, portion.name, 2.0, lang), lang.portion["portion.toGrams"])
            Segmented(switch, if (asPortion) 0 else 1, { form.setAsPortion(it == 0) }, minHeight = 44.dp, wrapAt = 1, a11yLabel = lang.food["food.amount.title"])
        }
        if (portion != null && asPortion) {
            val shown = Portions.countOf(countText)
            val word = Portions.word(words, portion.name, shown ?: 2.0, lang)
            CountStepper("$word ${p.name}", form.count, word, enabled = !saving, onText = { form.setCount(it); form.edited(FoodField.AMOUNT) }, onStep = { form.step(it); form.edited(FoodField.AMOUNT) })
            Portions.perText(words, portion, lang)?.let { Foot(it, Modifier.padding(horizontal = 16.dp), soft = true) }
            errors[FoodField.AMOUNT]?.let { Polite(lang.food[it], Modifier.padding(horizontal = 16.dp), Gc.type.footnote) }
        } else AmountRow {
            FoodInput(lang.food["food.amount.title"], form.fields.amount, { form.fields.amount.value = it; form.edited(FoodField.AMOUNT) }, FoodField.AMOUNT, errors, KeyboardType.Decimal, enabled = !saving, modifier = Modifier.widthIn(min = 140.dp).weight(1f), suffix = if (form.units.size == 1) FoodText.unitWord(form.units.first(), lang) else null)
            // A single unit sits in the field as its suffix (at an accessibility size it no longer hangs beside the field); two units are the track.
            if (form.units.size > 1) Box((if (Gc.a11y.accessibilitySize) Modifier.fillMaxWidth() else Modifier.width(150.dp)).padding(top = if (Gc.a11y.accessibilitySize) 0.dp else 24.dp)) {
                Segmented(
                    form.units.map { FoodText.unitWord(it, lang) }, form.units.indexOf(unit).coerceAtLeast(0),
                    { form.setUnit(form.units[it]); form.edited(FoodField.AMOUNT) }, minHeight = 44.dp, wrapAt = 1, a11yLabel = lang.food["food.amount.title"],
                )
            }
        }
        p.servingLabel?.let { Foot(FoodText.w(lang, "food.amount.serving", "label" to it), Modifier.padding(horizontal = 16.dp), soft = true) }
        SlotPicker(slot, missing, form::slotChosen)
        val preview = nutrition?.let { FoodText.preview(it.kcal?.let { k -> kotlin.math.round(k) }, it.protein?.let { x -> kotlin.math.round(x) }, it.carbs?.let { x -> kotlin.math.round(x) }, it.fat?.let { x -> kotlin.math.round(x) }, lang, it.alcohol) }
        if (preview != null) Text(preview, style = Gc.type.num, color = Gc.colors.ink, modifier = Modifier.semantics { contentDescription = FoodText.plain(preview) })
        // F28.5: an own product is the person's own numbers; no Open Food Facts note or attribution.
        if (!p.own) {
            Foot(lang.food["off.note"])
            Attribution(p.code)
        }
        general?.let { Polite(lang.food[it]) }
        if (inline) CommitCapsule(lang.food["food.amount.add"], busy = saving, onClick = { form.save(onDone) })
    }
}

/** Test tags of the own-product flow (F28). */
object OwnTags {
    const val SAVED = "food.own.saved"
    const val EDIT = "food.own.edit"
    const val NEW = "food.own.new"
    const val ROWS = "food.own.rows"
    /** The hairline between the own rows and the Open Food Facts results. */
    const val RULE = "food.own.rowsRule"
    const val FORM = "food.own.form"
    const val DELETE = "food.own.delete"
}

/**
 * The own-product form (ADR 0022 F28.6c, d), a pushed step of the add sheet: name, brand and barcode, the unit track, the values per 100 with
 * the label hint under them. Docked, the commit is its capsule; under the native bar it is the bar's Opslaan. A changing form (PUT) also offers
 * Verwijderen, confirmed with `food.edit.deleteConfirm` and `food.own.deleteNote`.
 */
@Composable
private fun OwnProductStep(form: dev.opencoach.mobile.state.OwnProductForm, inline: Boolean, onDone: () -> Unit) {
    val lang = LocalLang.current
    val errors by form.fieldErrors.collectAsState()
    val saving by form.saving.collectAsState()
    val deleting by form.deleting.collectAsState()
    val general by form.general.collectAsState()
    val unit by form.unit.collectAsState()
    val busy = saving || deleting
    val confirmer = dev.opencoach.mobile.ui.screens.settings.rememberConfirmer()
    Column(Modifier.testTag(OwnTags.FORM), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // The title is the pushed page's bar title; only the docked (inline) panel draws it in the page.
        if (inline) Text(lang.food["food.own.formTitle"], style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
        // The name is required: no "may stay empty" example (only brand and barcode carry it); at an accessibility size it grows to 3 lines.
        FoodInput(lang.food["food.quick.name"], form.name, { form.name.value = it; form.edited(FoodField.NAME) }, FoodField.NAME, errors, enabled = !busy, lines = if (Gc.a11y.accessibilitySize) 1..3 else 1..1)
        FoodInput(lang.food["food.own.brand"], form.brand, { form.brand.value = it; form.edited(FoodField.BRAND) }, FoodField.BRAND, errors, placeholder = lang.food["food.quick.nameHint"], enabled = !busy)
        FoodInput(lang.food["food.own.barcode"], form.barcode, { form.barcode.value = it.filter { c -> c in '0'..'9' }.take(14); form.edited(FoodField.BARCODE) }, FoodField.BARCODE, errors, keyboard = KeyboardType.Number, placeholder = lang.food["food.quick.nameHint"], enabled = !busy)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // "Gemeten in" is a field label (the same style as the labels above the fields).
            Text(lang.food["food.own.unit"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(start = Gc.spacing.s16))
            val units = listOf(FoodUnit.G, FoodUnit.ML)
            Segmented(units.map { FoodText.unitWord(it, lang) }, units.indexOf(unit).coerceAtLeast(0), { form.setUnit(units[it]) }, minHeight = 44.dp, a11yLabel = lang.food["food.own.unit"])
        }
        // "Per 100 g" heads the group of values: flush with the box edge, ink, 600, with more space above than between fields.
        Text(form.per100Title(), style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink, modifier = Modifier.padding(top = 12.dp).semantics { heading() })
        FoodInput(lang.food["food.quick.kcal"], form.kcal, { form.kcal.value = it; form.edited(FoodField.KCAL) }, FoodField.KCAL, errors, keyboard = KeyboardType.Decimal, enabled = !busy)
        // F28.6c: the alcohol field is always offered here (the person copies the label); the four are a 2 x 2 grid (one per row at an accessibility size).
        val protein = @Composable { m: Modifier -> FoodInput(lang.food["food.quick.protein"], form.protein, { form.protein.value = it; form.edited(FoodField.PROTEIN) }, FoodField.PROTEIN, errors, KeyboardType.Decimal, enabled = !busy, modifier = m) }
        val carbs = @Composable { m: Modifier -> FoodInput(lang.food["food.quick.carbs"], form.carbs, { form.carbs.value = it; form.edited(FoodField.CARBS) }, FoodField.CARBS, errors, KeyboardType.Decimal, enabled = !busy, modifier = m) }
        val fat = @Composable { m: Modifier -> FoodInput(lang.food["food.quick.fat"], form.fat, { form.fat.value = it; form.edited(FoodField.FAT) }, FoodField.FAT, errors, KeyboardType.Decimal, enabled = !busy, modifier = m) }
        val alcohol = @Composable { m: Modifier -> FoodInput(lang.food["food.quick.alcohol"], form.alcohol, { form.alcohol.value = it; form.edited(FoodField.ALCOHOL) }, FoodField.ALCOHOL, errors, KeyboardType.Decimal, ImeAction.Done, enabled = !busy, modifier = m) }
        if (Gc.a11y.accessibilitySize) {
            protein(Modifier.fillMaxWidth()); carbs(Modifier.fillMaxWidth()); fat(Modifier.fillMaxWidth()); alcohol(Modifier.fillMaxWidth())
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { protein(Modifier.weight(1f)); carbs(Modifier.weight(1f)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { fat(Modifier.weight(1f)); alcohol(Modifier.weight(1f)) }
        }
        errors[FoodField.MACROS]?.let { Polite(lang.food[it], Modifier.padding(horizontal = 16.dp), Gc.type.footnote) }
        Foot(lang.food["food.own.labelHint"], Modifier.padding(horizontal = 16.dp), soft = true)
        general?.let { Polite(lang.food[it]) }
        if (inline) CommitCapsule(lang.food["food.save"], busy = saving, onClick = { form.save(onDone) })
        val editing = form.editing
        if (editing != null) {
            dev.opencoach.mobile.ui.screens.settings.ConfirmCard(confirmer)
            Verb(lang.food["food.edit.delete"], Modifier.testTag(OwnTags.DELETE), enabled = !busy, color = Gc.colors.ink) {
                val name = editing.name
                confirmer.ask(FoodText.w(lang, "food.edit.deleteConfirm", "name" to name), lang.food["food.edit.delete"], lang.food["food.own.deleteNote"]) { form.delete(onDone) }
            }
        }
    }
}

@Composable
private fun RecipeStep(form: RecipeForm, inline: Boolean, onDone: () -> Unit) {
    val lang = LocalLang.current
    val errors by form.fieldErrors.collectAsState()
    val saving by form.saving.collectAsState()
    val slot by form.slot.collectAsState()
    val missing by form.slotMissing.collectAsState()
    val general by form.general.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(form.recipe.name, style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
        FoodInput(lang.food["food.edit.servings"], form.servings, { form.servings.value = it; form.edited(FoodField.AMOUNT) }, FoodField.AMOUNT, errors, KeyboardType.Decimal, enabled = !saving)
        // A live preview of what the server will compute from the typed servings.
        val servingsText by form.servings.collectAsState()
        val preview = remember(servingsText) { form.nutrition()?.let { FoodText.preview(whole(it.kcal), whole(it.protein), whole(it.carbs), whole(it.fat), lang) } }
        if (preview != null) Text(preview, style = Gc.type.num, color = Gc.colors.ink, modifier = Modifier.semantics { contentDescription = FoodText.plain(preview) })
        SlotPicker(slot, missing, form::slotChosen)
        Foot(lang.food["food.edit.recipeNote"])
        general?.let { Polite(lang.food[it]) }
        if (inline) CommitCapsule(lang.food["food.amount.add"], busy = saving, onClick = { form.save(onDone) })
    }
}

@Composable
private fun EstimateStep(form: EstimateConfirmForm, add: FoodAddStore, inline: Boolean, onDone: () -> Unit) {
    val lang = LocalLang.current
    val drafts by form.drafts.collectAsState()
    val saving by form.saving.collectAsState()
    val slot by form.slot.collectAsState()
    val missing by form.slotMissing.collectAsState()
    val partial by form.partial.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text(lang.food["estimate.confirmHeading"], style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
            Foot(lang.food["estimate.confirmLead"])
            // ADR 0029 section 5: the model's one clause about what it assumed, quiet, under the lead.
            form.assumption?.takeIf { it.isNotBlank() }?.let { Foot(it, Modifier.padding(top = 2.dp), soft = true) }
        }
        partial?.let { (saved, total) -> Polite(FoodText.w(lang, "estimate.partial", "saved" to saved.toString(), "total" to total.toString())) }
        SlotPicker(slot, missing, form::slotChosen)
        if (drafts.isEmpty()) {
            Polite(lang.food["estimate.empty"])
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Verb(lang.food["estimate.again"]) { add.describeAgain() }
                Verb(lang.food["food.search.toQuick"]) { add.toQuick() }
            }
        } else Column {
            val words by form.portions.list.collectAsState()
            // Keyed by the draft: choosing another product (ADR 0029 P6) puts a new draft in the same place.
            drafts.forEach { d -> key(d) { EstimateItemRow(d, words, saving, onLeave = { form.leaveOut(d.key) }, onChoose = { form.choose(d.key, it) }) } }
        }
        // F17.1: the dropped items by name, and a link per name (at most 3) to Snel with it filled in and the meal kept.
        // F17.6: when `dropped` is larger than the names, the rest has its own line after the named one.
        val dropped by form.droppedState.collectAsState()
        val named = FoodText.droppedNamedLine(dropped.names, lang)
        if (named != null) {
            Foot(named)
            FoodText.droppedLine(dropped.unnamed, lang)?.let { Foot(it, Modifier.testTag(DROPPED_REST)) }
        } else FoodText.droppedLine(dropped.count, lang)?.let { Foot(it) }
        if (named != null) dropped.names.take(3).forEach { n ->
            Verb(FoodText.w(lang, "estimate.addOwn", "name" to n), Modifier.testTag(ADD_OWN)) { add.addOwn(n) }
        } else if (dropped.count > 0) Verb(lang.food["estimate.addOwnPlain"], Modifier.testTag(ADD_OWN)) { add.addOwn(null) }
        // F5 re-check: the bottom row is Annuleren | "3 toevoegen" (the short label), never the long one beside another button.
        if (inline && drafts.isNotEmpty()) {
            val cancel: @Composable (Modifier) -> Unit = { m -> GcButton(lang.food["food.cancel"], { add.back() }, m, kind = ActionKind.Secondary, enabled = !saving) }
            val commit: @Composable () -> Unit = { CommitCapsule(FoodText.w(lang, "estimate.addShort", "n" to drafts.size.toString()), busy = saving, onClick = { form.save(onDone) }) }
            // Stacked at an accessibility size (the commit first): side by side both labels break inside their words.
            if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { commit(); cancel(Modifier.fillMaxWidth()) }
            else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                cancel(Modifier.weight(1f))
                Box(Modifier.weight(1f)) { commit() }
            }
        }
    }
}

/** The text flow of a plain item (no count): one shared flow, so a row allocates nothing per recomposition. */
private val NoText = MutableStateFlow("")

@Composable
private fun EstimateItemRow(d: EstimateDraft, words: List<PortionWords>, saving: Boolean, onLeave: () -> Unit, onChoose: (EstimateItem) -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val choosing by d.choosing.collectAsState()
    val chosen by d.chosen.collectAsState()
    val unsure = FoodText.estimateUnsure(d.picked, chosen)
    val productLine = FoodText.estimateProductLine(d.picked, lang, chosen)
    val editing by d.editing.collectAsState()
    val errors by d.errors.collectAsState()
    val general by d.general.collectAsState()
    val name by d.fields.name.collectAsState()
    val amount by d.fields.amount.collectAsState()
    val unit by d.fields.unit.collectAsState()
    val kcal by d.fields.kcal.collectAsState()
    val protein by d.fields.protein.collectAsState()
    val alcohol by d.fields.alcohol.collectAsState()
    val countText by (d.counted?.count ?: NoText).collectAsState()
    val portionName by (d.counted?.name ?: NoText).collectAsState()
    val sizeBad by d.sizeBad.collectAsState()
    val item = remember(name, amount, unit, kcal, protein, alcohol, countText, portionName) { d.current() }
    val counted = d.counted
    // ADR 0030: "[−] [4] [+] plakjes" right on the row; the word follows the number (singular for exactly 1).
    val shown = Portions.countOf(countText)
    val word = counted?.let { Portions.word(words, portionName, shown ?: 2.0, lang) }.orEmpty()
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = FoodText.estimateItemSpoken(item, lang, words, productLine) }) {
            // At an accessibility size the kcal goes under the name: beside it the name gets a few letters a line.
            if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth()) {
                dev.opencoach.mobile.ui.components.BreakText(item.name, style = Gc.type.subheadRegular.hyphenated(), color = c.ink)
                Text(FoodText.kcalText(item.kcal, lang), style = entryNum(), color = c.ink)
            } else Row(Modifier.fillMaxWidth()) {
                Text(item.name, style = Gc.type.subheadRegular.hyphenated(), color = c.ink, modifier = Modifier.weight(1f))
                Text(FoodText.kcalText(item.kcal, lang), style = entryNum(), color = c.ink, softWrap = false)
            }
            // ADR 0042 section 8, N19: the item's NOVA chip, read-only ("± NOVA 4" for the model's estimate), inline at the end of the note line (it drops under at AX); "Aanpassen" keeps it.
            if (counted == null) EntryNoteLine(FoodText.estimateItemLine(item, lang), Nova.chipOf(item.nova, lang), 0L, chipTag = novaEstimateChipTag(d.key), noteColor = c.ink2)
        }
        if (counted != null) {
            CountStepper("$word ${item.name}", counted.count, word, enabled = !saving, onText = d::setCount, onStep = d::step)
            // The count's note line carries the chip at its end (spoken with the item above, so this node is silent).
            EntryNoteLine(FoodText.estimateItemLine(item, lang), Nova.chipOf(item.nova, lang), 0L, Modifier.clearAndSetSemantics { }, novaEstimateChipTag(d.key), c.ink2)
            // The amount line belongs to the count here; a size out of range has its own line under the size field (PortionFields).
            if (!sizeBad) errors[FoodField.AMOUNT]?.let { Polite(lang.food[it], style = Gc.type.footnote) }
        }
        if (productLine != null) EstimateProductRow(d, productLine, unsure || FoodText.estimateLookupFailed(d.picked), item.name, enabled = !saving)
        if (choosing) EstimateOptions(d, enabled = !saving, onChoose)
        // ADR 0041 section 8: the item's vitamins and minerals, collapsed, read-only; they follow the kcal ("Aanpassen" scales them with it, a unit change
        // drops them). Open for editing, the block moves below the fields (review A1 S8), above "Weglaten".
        if (!editing) MicrosItemBlock(item.micros, "estimate.${d.key}")
        general?.let { Polite(lang.food[it], style = Gc.type.footnote) }
        // An open item hides "Aanpassen" (F5 review): its fields are already there, and "Weglaten" moves below them (F6 nit).
        // The two verbs stack at an accessibility size: side by side "Weglaten" breaks inside its word.
        val verbs: @Composable () -> Unit = {
            Verb(lang.food["estimate.edit"], Modifier.clearAndSetSemantics { contentDescription = "${lang.food["estimate.edit"]}: ${item.name}" }) { d.editing.value = true }
            Verb(lang.food["estimate.remove"], Modifier.clearAndSetSemantics { contentDescription = "${lang.food["estimate.remove"]}: ${item.name}" }, enabled = !saving, color = Gc.colors.ink, onClick = onLeave)
        }
        if (!editing) { if (Gc.a11y.accessibilitySize) Column { verbs() } else Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { verbs() } }
        if (editing) {
            Column(Modifier.padding(top = if (choosing) 16.dp else 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FoodInput(lang.food["food.quick.name"], d.fields.name, { d.fields.name.value = it; d.errors.value -= FoodField.NAME }, FoodField.NAME, errors, enabled = !saving)
                // ADR 0030: a counted item edits the portion (kind, grams or ml per portion) instead of an amount; the count is on the row.
                if (counted != null) PortionFields(d, words, errors, enabled = !saving)
                else AmountRow {
                    FoodInput(lang.food["food.amount.title"], d.fields.amount, { d.setAmount(it) }, FoodField.AMOUNT, errors, KeyboardType.Decimal, enabled = !saving, modifier = Modifier.widthIn(min = 140.dp).weight(1f))
                    Box((if (Gc.a11y.accessibilitySize) Modifier.fillMaxWidth() else Modifier.width(170.dp)).padding(top = if (Gc.a11y.accessibilitySize) 0.dp else 24.dp)) {
                        val units = listOf(FoodUnit.G, FoodUnit.ML, FoodUnit.SERVING)
                        Segmented(units.map { FoodText.unitWord(it, lang) }, units.indexOf(unit).coerceAtLeast(0), { d.fields.unit.value = units[it]; d.errors.value -= FoodField.AMOUNT }, minHeight = 44.dp, wrapAt = 1, a11yLabel = lang.food["food.amount.title"])
                    }
                }
                FoodInput(lang.food["food.quick.kcal"], d.fields.kcal, { d.fields.kcal.value = it; d.errors.value -= FoodField.KCAL; d.typedNutrition() }, FoodField.KCAL, errors, KeyboardType.Decimal, enabled = !saving)
                MacroRow(d.fields, errors, saving) { d.errors.value -= it; d.typedNutrition() }
                MicrosItemBlock(item.micros, "estimate.${d.key}")
                Verb(lang.food["estimate.remove"], Modifier.clearAndSetSemantics { contentDescription = "${lang.food["estimate.remove"]}: ${item.name}" }, enabled = !saving, color = Gc.colors.ink, onClick = onLeave)
            }
        }
        Box(Modifier.fillMaxWidth().padding(top = 8.dp).clip(Gc.shapes.inner).background(c.hair).padding(top = 0.5.dp))
    }
}

/** Test tags of the products of an estimated item (ADR 0029 P6), by the item's key. */
internal const val ESTIMATE_CHECK_TAG = "estimate.option.check"

internal object EstimateTags {
    fun productLine(key: Int) = "estimate.$key.product"
    fun choose(key: Int) = "estimate.$key.choose"
    fun option(key: Int, index: Int) = "estimate.$key.option.$index"
}

/**
 * ADR 0029 P6: which product the item is, or that there are products to choose from (ink 600 until the person has answered), and the verb that opens
 * the list, on one row where they fit. The line is spoken with the item above it. After a tap in the list the focus comes back to the verb: the row
 * that had it is gone.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun EstimateProductRow(d: EstimateDraft, line: String, unsure: Boolean, name: String, enabled: Boolean) {
    val lang = LocalLang.current
    val c = Gc.colors
    val choosing by d.choosing.collectAsState()
    val focus = remember { ClickFocus() }
    LaunchedEffect(d, choosing) { if (!choosing && d.takeRefocus()) focus.request() }
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        dev.opencoach.mobile.ui.components.BreakText(
            line, Modifier.clearAndSetSemantics { testTag = EstimateTags.productLine(d.key) },
            if (unsure) Gc.type.footnote.copy(fontWeight = FontWeight(600)) else Gc.type.footnote, if (unsure) c.ink else c.ink2,
        )
        if (d.picked.options.any { it.product != null }) {
            val word = lang.photo[if (unsure) "estimate.pickProduct" else "estimate.otherProduct"]
            val state = lang.redesign[if (choosing) "disclosure.expanded" else "disclosure.collapsed"]
            Verb(
                word,
                Modifier.clickFocus(focus).semantics {
                    testTag = EstimateTags.choose(d.key)
                    stateDescription = state
                    if (choosing) collapse { d.choosing.value = false; true } else expand { d.choosing.value = true; true }
                },
                enabled = enabled, spoken = "$word: $name", expanded = choosing,
            ) { d.choosing.value = !choosing }
        }
    }
}

/**
 * ADR 0029 P6: the products the item can be and, last, the coach's own estimate: name, brand and kcal per 100; the current one is bold with a check.
 * Indented, so the rows never read as more items of the meal. The Open Food Facts attribution closes the list (ODbL).
 */
@Composable
private fun EstimateOptions(d: EstimateDraft, enabled: Boolean, onChoose: (EstimateItem) -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    Column(Modifier.fillMaxWidth().padding(start = 16.dp)) {
        Text(lang.photo["estimate.options"], style = Gc.type.footnote.copy(fontWeight = FontWeight(500)), color = c.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp).semantics { heading() })
        d.picked.options.forEachIndexed { i, option ->
            val current = option.product?.code == d.picked.product?.code
            val name = if (option.product == null) lang.food["estimate.confirmHeading"] else option.name
            val second = FoodText.estimatePerHundredLine(option, lang)
            if (i > 0) Box(Modifier.fillMaxWidth().background(c.hair).padding(top = 0.5.dp))
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).gcClickable(role = Role.RadioButton, enabled = enabled) { onChoose(option) }
                    .clearAndSetSemantics { testTag = EstimateTags.option(d.key, i); contentDescription = FoodText.plain("$name, $second"); role = Role.RadioButton; selected = current }
                    .padding(vertical = 6.dp),
                verticalAlignment = markAlignment(),
            ) {
                Column(Modifier.weight(1f)) {
                    val style = Gc.type.subheadRegular.hyphenated()
                    dev.opencoach.mobile.ui.components.BreakText(
                        name, style = if (current) style.copy(fontWeight = FontWeight(600)) else style, color = c.ink,
                        onTextLayout = dev.opencoach.mobile.ui.components.probeLayout("estimate.option.name.$i"),
                    )
                    dev.opencoach.mobile.ui.components.BreakText(second, style = Gc.type.footnote, color = c.ink2)
                }
                // The check stands beside the chosen product at the end of its row, level with the first line of the name, never alone on a line above it (C16).
                if (current) Icon(
                    GcIcons.Check, contentDescription = null, tint = c.ink,
                    modifier = Modifier.padding(start = 12.dp).atFirstLine(Gc.type.subheadRegular, gcIconSize(18.dp)).size(gcIconSize(18.dp)).testTag(ESTIMATE_CHECK_TAG),
                )
                // Larger than the default: an option that is not chosen keeps the room of the check, so its name wraps the same before and after a tap (system.md 15.2); at the default size nothing changed (F8).
                else if (Gc.a11y.scale(dev.opencoach.mobile.ui.theme.TextStyleKey.Body) > 1f) Spacer(Modifier.padding(start = 12.dp).size(gcIconSize(18.dp)))
            }
        }
        Attribution(null, Modifier.padding(top = 4.dp, bottom = 8.dp))
    }
}

/** The phone sheet's root (`food-add`, [step] false) and its pushed steps (`food-amount`, `food-recipe`, `food-estimate`, [step] true). */
@Composable
fun FoodAddRoute(add: FoodAddStore, food: FoodStore, hooks: AddHooks, date: String?, step: Boolean, onFinished: () -> Unit = {}) {
    LaunchedEffect(date) { if (date != null) add.ensureOpen(date) }
    dev.opencoach.mobile.ui.Page(maxWidth = 580.dp) { AddPanel(add, food, hooks, if (step) AddMode.STEP else AddMode.ROOT, onFinished = onFinished) }
}

private fun whole(v: Double?): Double? = v?.let { kotlin.math.round(it) }

// ---- the product step after a scan ----

/** Test tags of the product step's states. */
object LookupTags {
    const val LOADING = "food.lookup.loading"
    const val SLOW = "food.lookup.slow"
    const val NOT_FOUND = "food.lookup.notFound"
    const val PROBLEM = "food.lookup.problem"
    const val SCAN_AGAIN = "food.lookup.scanAgain"
    const val RETRY = "food.lookup.retry"
    const val DESCRIBE = "food.lookup.describe"
    const val QUICK = "food.lookup.quick"
}

/**
 * The step a scan opens. Loading: a calm skeleton card and `food.barcode.looking`; after 3 s the escape hatches (Beschrijven, Snel) appear
 * under it. Not found and the failures: one sentence and the way on. The scanned digits are never shown (the user's rule); a found
 * product replaces this step with the amount step, whose commit is the bar's (or the capsule under the Compose chrome).
 */
@Composable
private fun LookupStep(add: FoodAddStore, state: LookupState) {
    val lang = LocalLang.current
    when (state) {
        is LookupState.Loading -> Column(Modifier.testTag(LookupTags.LOADING), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(Gc.colors.surface).padding(Gc.spacing.panel), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Band(220.dp, 22.dp)
                Band(140.dp, 14.dp)
                Band(null, 44.dp)
                Band(180.dp, 18.dp)
            }
            SpinnerLine(Gc.type.subheadRegular) {
                Polite(lang.food["food.barcode.looking"], style = Gc.type.subheadRegular)
            }
            if (state.slow) Column(Modifier.testTag(LookupTags.SLOW)) {
                Polite(lang.food["food.barcode.slow"], style = Gc.type.footnote)
                Verb(lang.food["food.method.DESCRIBE"], Modifier.testTag(LookupTags.DESCRIBE)) { add.describeInstead() }
                Verb(lang.food["food.method.QUICK"], Modifier.testTag(LookupTags.QUICK)) { add.quickInstead() }
            }
        }
        LookupState.NotFound -> Column(Modifier.testTag(LookupTags.NOT_FOUND), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Polite(lang.food["food.barcode.notFound"])
            // F28.6b: the scanned code fills the form (it was never shown before; it is the person's own product's barcode now).
            Verb(lang.food["food.own.new"], Modifier.testTag(OwnTags.NEW)) { add.openOwnFormForScan() }
            Verb(lang.food["food.scan.again"], Modifier.testTag(LookupTags.SCAN_AGAIN)) { add.scanBarcode() }
            Verb(lang.food["food.method.DESCRIBE"], Modifier.testTag(LookupTags.DESCRIBE)) { add.describeInstead() }
            Verb(lang.food["food.method.QUICK"], Modifier.testTag(LookupTags.QUICK)) { add.quickInstead() }
        }
        is LookupState.Problem -> Column(Modifier.testTag(LookupTags.PROBLEM), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Polite(lang.food[if (state.code == "FOOD_RATE_LIMIT") "error.FOOD_RATE_LIMIT" else "error.FOOD_SOURCE_UNAVAILABLE"])
            Verb(lang.food["food.saveRetry"], Modifier.testTag(LookupTags.RETRY)) { add.retryLookup() }
            Verb(lang.food["food.method.DESCRIBE"], Modifier.testTag(LookupTags.DESCRIBE)) { add.describeInstead() }
            Verb(lang.food["food.method.QUICK"], Modifier.testTag(LookupTags.QUICK)) { add.quickInstead() }
        }
    }
}
