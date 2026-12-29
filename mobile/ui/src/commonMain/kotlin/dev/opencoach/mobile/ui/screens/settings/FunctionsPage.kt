package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import dev.opencoach.mobile.i18n.weekMessage
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.api.StartScreen
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.state.ActiveFunctions
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.planning
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.PlanningTapState
import dev.opencoach.mobile.text.PlanningRules
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.FunctionKey
import dev.opencoach.mobile.state.FunctionsResult
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.FunctionsText
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNoGarmin
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.LocalListInset
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.theme.Gc

// Instellingen › Functies (ADR 0033 section 3.5, design D93): one page of switch rows that each name their price, the coach row that leads to
// consent, the Garmin block, the footnote. A tap saves at once; a failed save gives the switch back with `fn.saveFailed` + `fn.retry`.

/** Test tags of the page. */
object FunctionsTags {
    const val ROW_PREFIX = "fn-row-"
    const val RESULT = "fn-result"
    const val COACH = "fn-coach"
    const val BODY_DOOR = "fn-body-door"
    const val GARMIN_TEXT = "fn-garmin-text"
    const val GARMIN_DOOR = "fn-garmin-door"
    const val GARMIN_ANSWER = "fn-garmin-answer"
    const val RETRY = "fn-load-retry"
    const val ENERGY_START = "fn-energy-start"
    /** ADR 0051 look (g): the row "Hulp bij plannen" under Weekplan. */
    const val PLANNING = "fn-planning"
    const val RESUME = "fn-planning-resume"
}

/**
 * True unless Weekplan is off (ADR 0033 E50): the coach texts that promise a week plan then read their `NoPlan` rows. While a re-read runs the last
 * answer stands; a first launch and a failed read are all on (so the originals).
 */
@Composable
internal fun weekIsOn(): Boolean = activeFunctions().week

/** The switches as the shared store has them now (all on without a store in the composition: a preview, a test of one screen). */
@Composable
internal fun activeFunctions(): dev.opencoach.mobile.state.ActiveFunctions =
    (LocalNoGarmin.current?.functions?.active ?: AllOnFlow).collectAsState().value

/** One constant flow for "no store in the composition" (not a new flow per recomposition). */
private val AllOnFlow = kotlinx.coroutines.flow.MutableStateFlow(dev.opencoach.mobile.state.ActiveFunctions.ALL_ON)

/** `settings-functions`: the page. [app] gives the shared stores (the switches, the body row for the startdoel door). */
@Composable
internal fun FunctionsPage(app: AppStores, open: (String, String) -> Unit, onBack: () -> Unit) {
    val lang = LocalLang.current
    val store = app.functions
    LaunchedEffect(store) { store.view.reloadIfStale(0); app.manual.body.reloadIfStale() }
    // One result line on the page at a time, and none left behind when the page is left.
    DisposableEffect(store) { onDispose { store.clearResult() } }
    val state by store.view.state.collectAsState()
    // ADR 0034 section 1.1: the consent (then the medication question) is a page pushed in this sheet while the flow is open.
    val flow by app.energy.flow.collectAsState()
    LaunchedEffect(flow != null) { if (flow != null) open("energy-consent", "") }
    // B3: the page keeps the last view it drew when a later read fails (a foreground read, the re-read after a consent write): the load error
    // is for a page that never had a view, so the done line and the focus survive a failed background read.
    var last by remember(store) { mutableStateOf<FunctionsView?>(null) }
    LaunchedEffect(state) { (state as? LoadState.Data)?.let { d -> last = d.value } }
    val shown = (state as? LoadState.Data)?.value ?: last
    // B5/A4: where focus goes once the body is on screen: the first switch after the load Retry, the retried row after a save Retry.
    var focusRow by remember(store) { mutableStateOf<FunctionKey?>(null) }
    Column(Modifier.fillMaxSize()) {
        SubBar(lang.onboarding["settings.functions"], onBack)
        Page(maxWidth = 580.dp) {
            when {
                shown != null -> FunctionsBody(app, shown, open, focusRow, { focusRow = null }, { focusRow = it })
                state is LoadState.Loading -> SkeletonPanels(lang.onboarding["settings.functions"], listOf(60, 300, 80))
                else -> {
                    Text(
                        lang.plan["settings.loadError"], style = Gc.type.subhead, color = Gc.colors.ink,
                        modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                    GcButton(lang.v4.retry, { focusRow = FunctionKey.entries.first(); store.view.reload() }, Modifier.testTag(FunctionsTags.RETRY), kind = ActionKind.Secondary)
                }
            }
        }
    }
}

@Composable
private fun FunctionsBody(app: AppStores, view: FunctionsView, open: (String, String) -> Unit, focusRow: FunctionKey?, focused: () -> Unit, askFocus: (FunctionKey) -> Unit) {
    val lang = LocalLang.current
    val store = app.functions
    val c = Gc.colors
    val pending by store.pending.collectAsState()
    val result by store.result.collectAsState()
    val answering by store.answering.collectAsState()
    val planningTap by store.planningTap.collectAsState()
    val bodyRow = (app.manual.body.state.collectAsState().value as? LoadState.Data)?.value?.body != null
    val mode = NoGarminText.mode(LoadState.Data(view))
    val env = LocalNoGarmin.current
    // D93: the error haptic when a save did not go through.
    LaunchedEffect(result) { if (result != null && FunctionsText.retryable(result as FunctionsResult)) Haptics.error() }
    // A9: one text inset for the page's free text and the Plain button (the sections draw flat at an accessibility size, so the text goes to 0).
    val inset = if (Gc.a11y.accessibilitySize) 0.dp else 16.dp
    // ADR 0034 section 1.2: on a phone-width window Energie makes six tabs (with Eten and Week on); the done line says where Week went.
    val display by app.display.view.collectAsState()
    val sixTabs = FunctionsText.energyMakesSixTabs(ActiveFunctions.of(view), compact = !LocalRegular.current)

    BreakText(lang.onboarding["fn.settings.lede"], style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(horizontal = inset))

    GcListSection {
        FunctionKey.entries.forEachIndexed { i, fn ->
            val sw = FunctionsText.switch(view, fn)
            val checked = pending[fn] ?: sw.on
            if (i > 0) Hairline(Modifier.padding(horizontal = LocalListInset.current))
            val rowFocus = remember { ClickFocus() }
            if (focusRow == fn) LaunchedEffect(focusRow) { rowFocus.request(); focused() }
            Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(FunctionsTags.ROW_PREFIX + fn.path)) {
                // A8: a row being saved is never disabled-looking (the store ignores a second tap on a switch that is pending).
                // B15: its old reason line goes at the tap: the answer will say what is true now.
                GcToggleRow(
                    // ADR 0034 section 1.1: switching Energie ON goes through the consent first (and the medication question after it).
                    FunctionsText.name(fn, lang), checked, { on -> Haptics.selection(); if (fn == FunctionKey.ENERGY && on) app.energy.requestOn() else store.set(fn, on) },
                    Modifier.clickFocus(rowFocus),
                    supporting = FunctionsText.consequence(fn, true, mode, lang),
                    supportingOff = FunctionsText.consequence(fn, false, mode, lang),
                    reason = if (fn in pending) null else FunctionsText.reason(fn, sw.why, lang),
                )
            }
            // The startdoel door sits directly under the Eten row, while Eten is on and (no Garmin or a body row exists).
            if (fn == FunctionKey.FOOD && sw.on && (mode != GarminMode.CONNECTED || bodyRow) && env != null) {
                GcListItem(
                    NoGarminText.bodyDataDoor(lang), Modifier.testTag(FunctionsTags.BODY_DOOR),
                    onClick = { app.manual.clearResults(); env.open("food-body", "") },
                )
            }
            // The start row: a second switch under Energie's own while it is on (`PUT /api/display {startScreen}`).
            if (fn == FunctionKey.ENERGY && sw.on) {
                Hairline(Modifier.padding(horizontal = LocalListInset.current))
                Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(FunctionsTags.ENERGY_START)) {
                    GcToggleRow(
                        lang.energy["fn.energy.start"], display.startsOnEnergy,
                        { on -> Haptics.selection(); app.display.setStartScreen(if (on) StartScreen.ENERGY else StartScreen.TODAY) },
                        supporting = lang.energy["fn.energy.start.sub"],
                    )
                }
            }
            val r = result
            val forRow = when (r) {
                is FunctionsResult.Done -> r.fn == fn
                is FunctionsResult.Failed -> r.fn == fn
                else -> false
            }
            if (forRow && r != null) ResultRow(r, { askFocus(fn); store.retry() }, sixTabs)
            // ADR 0051 look (g): "Hulp bij plannen" directly under Weekplan; hidden while Weekplan is off or an older server sends no `planning`.
            if (fn == FunctionKey.WEEK) {
                PlanningRules.planningOf(view)?.let { planning ->
                    Hairline(Modifier.padding(horizontal = LocalListInset.current))
                    val planningFocus = remember { ClickFocus() }
                    Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(FunctionsTags.PLANNING)) {
                        GcToggleRow(
                            lang.planning["planning.name"], planningTap?.takeIf { it.state == PlanningTapState.SAVING }?.on ?: planning.on,
                            { on -> Haptics.selection(); store.savePlanning(on, viaSwitch = true) },
                            Modifier.clickFocus(planningFocus),
                            // ADR 0051 8.2: paused = switch on with `planning.paused` as its one line (instead of `planning.on`, which VoiceOver reads as
                            // the switch's description); "Weer sturen" stands outside the label. After it `planning.on` is back, with the result line.
                            supporting = if (planning.on && planning.paused) lang.weekMessage["planning.paused"] else lang.planning["planning.on"],
                            supportingOff = lang.planning["planning.off"],
                        )
                    }
                    // Step 2 (ADR 0051 8.2, look (g)): a pause. "Weer sturen" stands outside the switch's label. Saving it says `planning.resumed`;
                    // a failed save leaves the pause line (the view is not changed).
                    if (planning.on && planning.paused) PauseRow(onResume = { Haptics.selection(); store.savePlanning(true, viaSwitch = true, resume = true) })
                    // "Opnieuw" goes as the retry starts: the focus goes to the switch it belongs to (the other rows do the same through askFocus).
                    if (r is FunctionsResult.PlanningDone || r is FunctionsResult.PlanningFailed) ResultRow(r, { planningFocus.request(); store.retry() }, sixTabs)
                }
            }
        }
        GcListItem(
            lang.onboarding["coach.name"], Modifier.testTag(FunctionsTags.COACH), value = FunctionsText.coachValue(view, lang),
            onClick = { open("coach", "") },
        )
    }

    if (mode == GarminMode.NONE || mode == GarminMode.PENDING) {
        // E53: PENDING has no lead line (the rows say `fn.why.NO_KEY` themselves); NONE keeps `fn.noGarmin`, polite. The block keeps its name.
        // The block's name is a heading in the reading order (one stop, with its role), not a description on a container.
        Column(Modifier.semantics { heading(); contentDescription = lang.onboarding["garmin.name"] }, verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
            if (mode == GarminMode.NONE) {
                Text(
                    lang.onboarding["fn.noGarmin"], style = Gc.type.subheadRegular, color = c.ink2,
                    modifier = Modifier.padding(horizontal = inset).testTag(FunctionsTags.GARMIN_TEXT).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            GcListSection {
                GcListItem(lang.onboarding["fn.connectGarmin"], Modifier.testTag(FunctionsTags.GARMIN_DOOR), onClick = { open("garmin", "") })
            }
            if (mode == GarminMode.PENDING) {
                Box(Modifier.padding(horizontal = inset)) {
                    GcButton(lang.onboarding["fn.noGarminAnswer"], { store.answerNoGarmin() }, Modifier.testTag(FunctionsTags.GARMIN_ANSWER), kind = ActionKind.Plain, busy = answering)
                }
            }
        }
    }
    // B2: the 409 line and the failed-answer line are the page's, not the Garmin block's: after a 409 the re-read says CONNECTED, the block goes,
    // and the line must stay.
    val garminResult = result
    if (garminResult == FunctionsResult.GarminConnected || garminResult == FunctionsResult.AnswerFailed || garminResult == FunctionsResult.AnswerRefused) {
        Column(Modifier.padding(horizontal = inset)) { ResultRow(garminResult, store::retry) }
    }

    BreakText(lang.onboarding["fn.settings.notify"], style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(horizontal = inset))
}

/** ADR 0051 step 2: "Weer sturen" (its own 44 pt target) under the switch; the pause line itself is the switch's own line (`planning.paused`). */
@Composable
private fun PauseRow(onResume: () -> Unit) {
    val lang = LocalLang.current
    Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4)) {
        GcButton(lang.weekMessage["planning.resume"], onResume, Modifier.testTag(FunctionsTags.RESUME), kind = ActionKind.Plain, flush = true)
    }
}

/** The one line under a saved or failed row: no rule, polite; `fn.retry` as its action when the save can be asked again. */
@Composable
private fun ResultRow(r: FunctionsResult, retry: () -> Unit, sixTabs: Boolean = false) {
    val lang = LocalLang.current
    Box(Modifier.padding(horizontal = LocalListInset.current, vertical = Gc.spacing.s4).testTag(FunctionsTags.RESULT)) {
        ResultLine(
            // At an accessibility size the plain space stands in "rond 18:00" (the no-break one broke inside the time at 320 wide); TextFit binds the phrase.
            FunctionsText.result(r, lang, sixTabs, plain = Gc.a11y.accessibilitySize), rule = false,
            action = if (FunctionsText.retryable(r)) lang.onboarding["fn.retry"] else null,
            onAction = if (FunctionsText.retryable(r)) retry else null,
        )
    }
}
