package dev.opencoach.mobile.ui.screens.onboarding

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.components.labelColumnWidth
import dev.opencoach.mobile.api.CoachStatus
import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.api.OnboardingStep
import dev.opencoach.mobile.api.PlanSource
import dev.opencoach.mobile.api.StartScreen
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.state.ActiveFunctions
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.CoachNotice
import dev.opencoach.mobile.state.FunctionKey
import dev.opencoach.mobile.state.FunctionsResult
import dev.opencoach.mobile.state.GarminKeyForm
import dev.opencoach.mobile.state.Landing
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.Slot
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.FormText
import dev.opencoach.mobile.text.FunctionsText
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.text.OnboardingText
import dev.opencoach.mobile.text.PlanningRules
import dev.opencoach.mobile.text.SettingsText
import dev.opencoach.mobile.text.StripInput
import dev.opencoach.mobile.text.StripWhere
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.Tab
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.screens.settings.DateRow
import dev.opencoach.mobile.ui.screens.settings.EnergyFlowBody
import dev.opencoach.mobile.ui.screens.settings.FormTextField
import dev.opencoach.mobile.ui.screens.settings.GARMIN_TOKEN_URL
import dev.opencoach.mobile.ui.screens.settings.OptInBody
import dev.opencoach.mobile.ui.screens.settings.errorText
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.inShape

// ADR 0033 sections 2 and 4 (design D94, client batch O5): the onboarding flow. Each step is one Compose screen; the SwiftUI shell (or, under the
// Compose chrome, `OnboardingChrome`) owns the navigation, and every button here goes through the shared OnboardingStore, which writes the step
// first and then moves. No stepper dots; the caption `step.caption` is hidden from assistive tech (the heading's label is `step.spoken`).

/** Test tags of the flow. */
object OnboardingTags {
    const val HEADING = "onboarding-heading"
    const val PRIMARY = "onboarding-primary"
    const val QUIET = "onboarding-quiet"
    const val FAILED = "onboarding-failed"
    const val ANSWER_YES = "onboarding-garmin-yes"
    const val ANSWER = "onboarding-garmin-answer"
    const val KEY_RESULT = "onboarding-key-result"
    const val SWITCH_PREFIX = "onboarding-fn-"
    const val DIRECTION = "onboarding-direction"
    const val DIRECTION_GROUP = "onboarding-direction-group"
    const val DIRECTION_LATER = "onboarding-direction-later"
    /** ADR 0051 look (a): the question about help with planning, its answer, its line and the failed line. */
    const val PLANNING = "onboarding-planning"
    const val PLANNING_ANSWER = "onboarding-planning-answer"
    const val PLANNING_LINE = "onboarding-planning-line"
    const val PLANNING_FAILED = "onboarding-planning-failed"
    const val PLANNING_RETRY = "onboarding-planning-retry"
    const val ENERGY_START = "onboarding-energy-start"
    const val RESULT = "onboarding-fn-result"
    const val PREVIEW = "onboarding-preview"
    const val TABS = "onboarding-tabs"
    const val EXAMPLE = "onboarding-example"
    const val PLANNED = "onboarding-planned"
    const val COACH_DONE = "onboarding-coach-done"
    const val SIDEBAR = "onboarding-sidebar"
    const val WELCOME_LIST = "onboarding-welcome-list"
    const val ALWAYS = "onboarding-fn-always"
    const val ASK = "onboarding-preview-ask"
    const val PREVIEW_FOOD = "onboarding-preview-food"
    const val PREVIEW_WEIGHT = "onboarding-preview-weight"
}

private const val STEP_VIEWER_PREFIX = "onboarding-"

/** The width from which the flow draws two columns (a third one on step 2: the live Vandaag). */
val ONBOARDING_WIDE = 900.dp

/**
 * One step of the flow. [openModel] pushes the existing model page (step 3 without a model); [onConnect] is where the strip's "Koppelen"
 * leads (step 1).
 */
@Composable
fun OnboardingStepScreen(stores: AppStores, step: OnboardingStep, openModel: () -> Unit = {}) {
    val shown = step.shown
    val store = stores.onboarding
    val functions = stores.functions
    val coach = stores.coach
    val lang = LocalLang.current
    val state by functions.view.state.collectAsState()
    val activeNow by functions.active.collectAsState()
    // One read of /api/functions per flow (A12): a later step finds the data already there; only a failed or empty store reads again.
    LaunchedEffect(functions) { if (functions.view.state.value !is LoadState.Data) functions.view.reloadIfStale(0) }
    LaunchedEffect(coach, shown) { if (shown == OnboardingStep.COACH || shown == OnboardingStep.FUNCTIONS) { coach.integrations.reloadIfStale(); coach.profile.reloadIfStale() } }
    val view = (state as? LoadState.Data)?.value
    val mode = NoGarminText.mode(state)
    // The first sync's strip is read in steps 2-3 (once, then every five seconds while it runs): ONE poll job in the store (A5). A page of an earlier
    // step may still be composed under the shown one (the SwiftUI stack), so only the page of the store's current step keeps it alive.
    val current by store.step.collectAsState()
    val onShow = current.shown == shown && (shown == OnboardingStep.FUNCTIONS || shown == OnboardingStep.COACH) && mode == GarminMode.CONNECTED
    DisposableEffect(stores.firstSync, shown, onShow) {
        if (onShow) stores.firstSync.setVisible(STEP_VIEWER_PREFIX + shown.key, true)
        onDispose { stores.firstSync.setVisible(STEP_VIEWER_PREFIX + shown.key, false) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= ONBOARDING_WIDE
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Sidebar(activeNow, Modifier.width(220.dp).fillMaxHeight())
                Box(Modifier.weight(1f)) { StepColumn(stores, shown, view, state, mode, wide = true, openModel = openModel) }
                if (shown == OnboardingStep.FUNCTIONS) Box(Modifier.weight(1f)) { LivePreview(stores, view, mode) }
            }
        } else {
            StepColumn(stores, shown, view, state, mode, wide = false, openModel = openModel)
        }
    }
}

@Composable
private fun StepColumn(stores: AppStores, step: OnboardingStep, view: FunctionsView?, state: LoadState<FunctionsView>, mode: GarminMode, wide: Boolean, openModel: () -> Unit) {
    val lang = LocalLang.current
    Page(maxWidth = if (wide) 520.dp else 580.dp) {
        // V5: the strip comes first (under the native back), then the caption and the heading.
        if (step == OnboardingStep.FUNCTIONS || step == OnboardingStep.COACH) FlowStrip(stores, mode)
        Heading(step)
        when (step) {
            OnboardingStep.GARMIN -> GarminStep(stores, view, state)
            OnboardingStep.FUNCTIONS -> FunctionsStep(stores, view, state, mode, wide)
            OnboardingStep.COACH -> CoachStep(stores, view, mode, openModel)
            else -> WelcomeStep(stores)
        }
        FailedLine(stores)
    }
}

/** The heading: the caption (hidden from assistive tech) over the h1; the h1's label is `step.spoken` ("Stap 2 van 3, Functies. Wat wil je gebruiken?"). */
@Composable
private fun Heading(step: OnboardingStep) {
    val lang = LocalLang.current
    val c = Gc.colors
    val caption = OnboardingText.caption(step, lang)
    val title = OnboardingText.title(step, lang)
    Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
        if (caption != null) Text(caption, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.clearAndSetSemantics { })
        Text(
            title, style = Gc.type.lede, color = c.ink,
            modifier = Modifier.testTag(OnboardingTags.HEADING).semantics { heading(); contentDescription = OnboardingText.spoken(step, lang) ?: title },
        )
    }
}

/** The one failure line of a navigation or of the finish (`fn.saveFailed`, `fn.retry`); the person stays where they are. */
@Composable
private fun FailedLine(stores: AppStores) {
    val lang = LocalLang.current
    val failed by stores.onboarding.failed.collectAsState()
    LaunchedEffect(failed) { if (failed) Haptics.error() }
    if (failed) {
        ResultLine(lang.onboarding["fn.saveFailed"], Modifier.testTag(OnboardingTags.FAILED), action = lang.onboarding["fn.retry"], onAction = stores.onboarding::retry, rule = false)
    }
}

// ---- the buttons: the Primary first, then the quiet one (reading order = looks) ----

@Composable
private fun Buttons(primary: String, onPrimary: () -> Unit, quiet: String?, onQuiet: (() -> Unit)?, busy: Boolean, enabled: Boolean = true, focus: ClickFocus? = null, primaryBusy: Boolean = false) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        GcButton(
            primary, onPrimary, Modifier.testTag(OnboardingTags.PRIMARY).then(if (focus != null) Modifier.clickFocus(focus) else Modifier),
            kind = ActionKind.Primary, enabled = enabled && !busy, busy = primaryBusy, fill = true,
        )
        if (quiet != null && onQuiet != null) GcButton(quiet, onQuiet, Modifier.testTag(OnboardingTags.QUIET), kind = ActionKind.Plain, enabled = !busy, fill = true)
    }
}

// ---- Welkom ----

@Composable
private fun WelcomeStep(stores: AppStores) {
    val lang = LocalLang.current
    val o = lang.onboarding
    val store = stores.onboarding
    val busy by store.busy.collectAsState()
    BreakText(o["welcome.lede"], style = Gc.type.body, color = Gc.colors.ink)
    // A plain ruled list: no numerals, no icons, no checkmarks (D94: the caption numbers the steps later).
    Column(Modifier.testTag(OnboardingTags.WELCOME_LIST)) {
        val keys = listOf("welcome.step.garmin", "welcome.step.functions", "welcome.step.coach")
        keys.forEachIndexed { i, key ->
            if (i > 0) Hairline()
            BreakText(o[key], style = Gc.type.body, color = Gc.colors.ink, modifier = Modifier.padding(vertical = Gc.spacing.s12))
        }
    }
    BreakText(o["welcome.time"], style = Gc.type.footnote, color = Gc.colors.ink2)
    Buttons(o["welcome.start"], { store.go(OnboardingStep.GARMIN) }, o["welcome.later"], { store.finish("LATER") }, busy)
}

// ---- Stap 1: Garmin ----

@Composable
private fun GarminStep(stores: AppStores, view: FunctionsView?, state: LoadState<FunctionsView>) {
    val lang = LocalLang.current
    val o = lang.onboarding
    val store = stores.onboarding
    val functions = stores.functions
    val busy by store.busy.collectAsState()
    val savedKey by store.savedKey.collectAsState()
    val result by functions.result.collectAsState()
    val answering by functions.answering.collectAsState()
    if (view == null) {
        if (state is LoadState.Loading) SkeletonPanels(o["garmin.title"], listOf(60, 120))
        else AskTrack(stores, answering, result)
        return
    }
    val sub = OnboardingText.garminSub(view, savedKey)
    // The Ja / Nee track stays above every sub-state but the connected one (ADR 0033 section 2.3: "Ja" then "Nee" or back rewrites the answer);
    // only the part under it swaps in place (D94).
    if (sub != dev.opencoach.mobile.text.GarminSub.CONNECTED) {
        val selected = when {
            view.garminAnswer == "YES" -> 0
            view.garminAnswer == "NO" || sub == dev.opencoach.mobile.text.GarminSub.NONE -> 1
            else -> null
        }
        AskTrack(stores, answering, result, selected, lede = sub == dev.opencoach.mobile.text.GarminSub.ASK)
    }
    when (sub) {
        dev.opencoach.mobile.text.GarminSub.ASK -> {}
        dev.opencoach.mobile.text.GarminSub.KEY -> KeyForm(stores, busy)
        dev.opencoach.mobile.text.GarminSub.NONE -> {
            Text(lang.onboarding["nogarmin.title"], style = Gc.type.bodyStrong, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
            FactGroup(listOf(lang.onboarding["nogarmin.works.label"] to lang.onboarding["nogarmin.works"], lang.onboarding["nogarmin.not.label"] to lang.onboarding["nogarmin.not"]))
            BreakText(lang.onboarding["nogarmin.later"], style = Gc.type.footnote, color = Gc.colors.ink2)
            Buttons(lang.onboarding["nogarmin.next"], { store.go(OnboardingStep.FUNCTIONS) }, null, null, busy)
        }
        dev.opencoach.mobile.text.GarminSub.CONNECTED -> Connected(stores, busy, savedKey)
    }
}

/** Sub-state 1: the question and its Ja / Nee track; the answer is written at the tap and the step then shows its next sub-state. */
@Composable
private fun AskTrack(stores: AppStores, answering: Boolean, result: FunctionsResult?, selected: Int? = null, lede: Boolean = true) {
    val lang = LocalLang.current
    val o = lang.onboarding
    val functions = stores.functions
    LaunchedEffect(result) { if (result == FunctionsResult.AnswerFailed) Haptics.error() }
    if (lede) BreakText(o["garmin.ask.lede"], style = Gc.type.body, color = Gc.colors.ink)
    GcSegmented(
        listOf(o["garmin.yes"], o["garmin.no"]), selected,
        { i -> Haptics.selection(); functions.answerGarmin(if (i == 0) "YES" else "NO") },
        Modifier.testTag(OnboardingTags.ANSWER), a11yLabel = o["garmin.title"], enabled = !answering,
        style = dev.opencoach.mobile.ui.components.SegmentStyle.Answer,
    )
    val r = result
    if (r == FunctionsResult.AnswerFailed) {
        ResultLine(FunctionsText.result(r, lang), action = o["fn.retry"], onAction = functions::retry, rule = false)
    } else if (r == FunctionsResult.AnswerRefused) {
        ResultLine(FunctionsText.result(r, lang), rule = false)
    }
}

/** Sub-state 2: the four facts, the key and its optional expiry, "Hoe maak ik een sleutel?", "Koppelen" and "Later koppelen". */
@Composable
private fun KeyForm(stores: AppStores, busy: Boolean) {
    val lang = LocalLang.current
    val o = lang.onboarding
    val f = lang.forms
    val scope = rememberCoroutineScope()
    val store = stores.onboarding
    val form = remember(stores.garmin) { GarminKeyForm(scope, stores.api, stores.garmin) }
    val saving by form.saving.collectAsState()
    val canSave by form.canSave.collectAsState()
    val expires by form.expiresOn.collectAsState()
    val errors by form.errors.collectAsState()
    val native = LocalNativeNav.current
    val uri = LocalUriHandler.current
    var how by remember { mutableStateOf(false) }
    LaunchedEffect(errors) { if (errors.isNotEmpty()) Haptics.error() }
    // A12: onDone also runs for a LEAVE (the key is managed by the environment): no "saved" and no sync then.
    val save: () -> Unit = { form.save { if (form.accepted) { Haptics.success(); store.keySaved() } } }
    BreakText(o["garmin.lede"], style = Gc.type.body, color = Gc.colors.ink)
    Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
        FactGroup(listOf("read", "own", "hidden", "revoke").map { o["garmin.fact.$it.label"] to o["garmin.fact.$it"] })
    }
    errors.firstOrNull { it.slot == Slot.TOP }?.let { ResultLine(FormText.message(it, lang, false, null), Modifier.testTag(OnboardingTags.KEY_RESULT), rule = false) }
    FormTextField(
        f["garmin.keyLabel"], form.key, form::setKey, enabled = !saving, error = form.errorText(Slot.KEY),
        secret = true, ime = ImeAction.Done, onDone = save,
    )
    Text(f["garmin.expiryLabel"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.semantics { heading() })
    Panel(padding = false) { DateRow(f["garmin.expiryRow"], expires, enabled = !saving) { form.setExpiresOn(it) } }
    GcButton(o["garmin.how"], { how = !how }, kind = ActionKind.Plain, expanded = how)
    if (how) {
        val open = { if (native != null) native.navigate("safari", GARMIN_TOKEN_URL) else uri.openUri(GARMIN_TOKEN_URL) }
        val link = SpanStyle(color = Gc.colors.ink, fontWeight = FontWeight(600), textDecoration = TextDecoration.Underline)
        val hint = buildAnnotatedString {
            append(f["garmin.hintBefore"])
            withLink(LinkAnnotation.Clickable("garmin-token", TextLinkStyles(link)) { open() }) { append(f["garmin.hintLink"]) }
            append(f["garmin.hintAfter"])
        }
        Text(hint, style = Gc.type.footnote, color = Gc.colors.ink2)
    }
    Buttons(
        o["garmin.connect"], save, o["garmin.later"], { store.go(OnboardingStep.FUNCTIONS) },
        busy, enabled = canSave && !saving, primaryBusy = saving,
    )
}

/** Sub-state 4: `garmin.ok` and "Verder" (no auto-advance); a sync that did not start says so with the existing sync words. */
@Composable
private fun Connected(stores: AppStores, busy: Boolean, savedKey: Boolean) {
    val lang = LocalLang.current
    val o = lang.onboarding
    val store = stores.onboarding
    val answer by store.syncAnswer.collectAsState()
    val focus = remember { ClickFocus() }
    // After an accepted key the focus moves to the new Primary (the screen's next step), as the strip and the line appear under it.
    LaunchedEffect(savedKey) { if (savedKey) runCatching { focus.request() } }
    ResultLine(o["garmin.ok"], Modifier.testTag(OnboardingTags.KEY_RESULT))
    answer?.let { a ->
        if (a.error?.status != 409 && a.result?.result != "STARTED") {
            Text(SettingsText.syncResult(a.result, a.error, lang), style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
    Buttons(o["garmin.next"], { store.go(OnboardingStep.FUNCTIONS) }, null, null, busy, focus = focus)
}

/** The label/value pairs of one group (B5, system.md 15.2): one label column, as wide as the longest label of the GROUP plus 12, so all texts start on one edge. */
@Composable
internal fun FactGroup(facts: List<Pair<String, String>>) {
    val column = labelColumnWidth(facts.map { it.first }, Gc.type.subhead, 120.dp)
    facts.forEach { (label, value) -> Fact(label, value, column) }
}

/** A label/value pair: the label ink2 over (and at an accessibility size, stacked with) the value; one reading stop. */
@Composable
private fun Fact(label: String, value: String, column: androidx.compose.ui.unit.Dp) {
    val c = Gc.colors
    if (Gc.a11y.accessibilitySize) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }) {
            Text(label, style = Gc.type.subhead, color = c.ink2)
            Text(value, style = Gc.type.subheadRegular, color = c.ink)
        }
        return
    }
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.Top) {
        Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.width(column))
        Text(value, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f))
    }
}

// ---- Stap 2: Functies ----

@Composable
private fun FlowStrip(stores: AppStores, mode: GarminMode) {
    val lang = LocalLang.current
    val status by stores.firstSync.status.collectAsState()
    val retrying by stores.firstSync.retrying.collectAsState()
    val note by stores.firstSync.retryNote.collectAsState()
    val input = StripInput(mode, status?.backfill, status?.running == true, status?.lastRun, StripWhere.FLOW)
    val strip = OnboardingText.strip(lang, input) ?: return
    // A failed first sync is, first, a key that Garmin rejected or that ran out (E62): the key's state is read only then.
    val failed = strip.kind == dev.opencoach.mobile.text.StripKind.FAILED
    LaunchedEffect(stores.garmin, failed) { if (failed) stores.garmin.connection.reloadIfStale() }
    val keyState = (stores.garmin.connection.state.collectAsState().value as? LoadState.Data)?.value?.takeIf { !it.managedByEnvironment }?.state
    WeekStrip(strip, retrying = retrying, note = note, onRetry = stores.firstSync::retry, onConnect = { stores.onboarding.go(OnboardingStep.GARMIN) }, keyState = keyState)
}

@Composable
private fun FunctionsStep(stores: AppStores, view: FunctionsView?, state: LoadState<FunctionsView>, mode: GarminMode, wide: Boolean) {
    val lang = LocalLang.current
    val o = lang.onboarding
    val store = stores.onboarding
    val functions = stores.functions
    val busy by store.busy.collectAsState()
    val pending by functions.pending.collectAsState()
    val result by functions.result.collectAsState()
    val active by functions.active.collectAsState()
    LaunchedEffect(result) { if (result != null && FunctionsText.retryable(result as FunctionsResult)) Haptics.error() }
    // ADR 0034 section 1.1: "Energie aan" opens the consent (then the medication question) first; it takes the place of the step's list while it is open.
    val energy = stores.energy
    val energyFlow by energy.flow.collectAsState()
    val display by stores.display.view.collectAsState()
    DisposableEffect(energy) { onDispose { energy.dismiss() } }
    if (energyFlow != null) {
        EnergyFlowBody(energy, energyFlow)
        return
    }
    BreakText(o[if (mode == GarminMode.NONE || mode == GarminMode.PENDING) "fn.lede.noGarmin" else "fn.lede"], style = Gc.type.body, color = Gc.colors.ink)
    if (view == null) {
        if (state is LoadState.Loading) SkeletonPanels(o["fn.title"], listOf(220))
        else Text(lang.plan["settings.loadError"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
    } else {
        Text(o["fn.always"], style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.testTag(OnboardingTags.ALWAYS))
        Panel(padding = false) {
            FunctionKey.flow.forEachIndexed { i, fn ->
                val sw = FunctionsText.switch(view, fn)
                val checked = pending[fn] ?: sw.on
                if (i > 0) Hairline(Modifier.padding(start = Gc.spacing.panel))
                Box(Modifier.padding(horizontal = Gc.spacing.panel, vertical = Gc.spacing.s4).testTag(OnboardingTags.SWITCH_PREFIX + fn.path)) {
                    GcToggleRow(
                        FunctionsText.name(fn, lang), checked,
                        { on -> Haptics.selection(); if (fn == FunctionKey.ENERGY && on) energy.requestOn() else functions.set(fn, on) },
                        supporting = FunctionsText.consequence(fn, true, mode, lang),
                        supportingOff = FunctionsText.consequence(fn, false, mode, lang),
                        reason = if (fn in pending) null else FunctionsText.reason(fn, sw.why, lang),
                    )
                }
                // "Begin de app met Energie": a second switch under Energie's own while it is on (`PUT /api/display {startScreen}`).
                if (fn == FunctionKey.ENERGY && sw.on) {
                    Hairline(Modifier.padding(start = Gc.spacing.panel))
                    Box(Modifier.padding(horizontal = Gc.spacing.panel, vertical = Gc.spacing.s4).testTag(OnboardingTags.ENERGY_START)) {
                        GcToggleRow(
                            lang.energy["fn.energy.start"], display.startsOnEnergy,
                            { on -> Haptics.selection(); stores.display.setStartScreen(if (on) StartScreen.ENERGY else StartScreen.TODAY) },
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
                if (forRow && r != null) {
                    Box(Modifier.padding(horizontal = Gc.spacing.panel, vertical = Gc.spacing.s4).testTag(OnboardingTags.RESULT)) {
                        ResultLine(
                            FunctionsText.result(r, lang), rule = false,
                            action = if (FunctionsText.retryable(r)) o["fn.retry"] else null,
                            onAction = if (FunctionsText.retryable(r)) ({ functions.retry() }) else null,
                        )
                    }
                }
            }
        }
        // ADR 0051 look (a): the question about help with planning, only while Weekplan is on and the server knows it (an older server: none).
        val planning = PlanningRules.planningOf(view)
        // Both questions are a group of their own under the switches: 24 above each (the page's 16 and 8 more), clearly further than the answer line
        // stands from its own choice (8).
        planning?.let { PlanningTrack(functions, it, Modifier.padding(top = Gc.spacing.s8)) }
        // The direction track shows only while Eten or Gewicht is on (it speaks of the weight).
        if (active.food || active.weight) DirectionTrack(stores, if (planning != null) Modifier.padding(top = Gc.spacing.s8) else Modifier)
    }
    if (!wide) PhonePreview(view, active)
    Buttons(o["fn.next"], { store.go(OnboardingStep.COACH) }, null, null, busy)
}

@Composable
private fun DirectionTrack(stores: AppStores, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val o = lang.onboarding
    val store = stores.onboarding
    val chosen by store.direction.collectAsState()
    val failed by store.directionFailed.collectAsState()
    val profile = (stores.coach.profile.state.collectAsState().value as? LoadState.Data)?.value
    val selected = chosen ?: profile?.let { FoodText.profileDirection(it) }
    val directions = listOf(WeightDirection.LOSE, WeightDirection.HOLD, WeightDirection.GAIN)
    LaunchedEffect(failed) { if (failed) Haptics.error() }
    Column(modifier.testTag(OnboardingTags.DIRECTION_GROUP), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        Text(o["fn.dir.title"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.semantics { heading() })
        GcSegmented(
            directions.map { OnboardingText.directionLabel(it, lang) }, directions.indexOf(selected).takeIf { it >= 0 },
            { i -> Haptics.selection(); store.chooseDirection(directions[i]) }, Modifier.testTag(OnboardingTags.DIRECTION),
            a11yLabel = o["fn.dir.title"], compact = true, enabled = profile != null,
        )
        // The same words, size and colour as under the planning question ("Mag later." stands once in each, on one screen).
        Text(o["fn.dir.later"], style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.testTag(OnboardingTags.DIRECTION_LATER))
        if (failed) ResultLine(o["fn.saveFailed"], rule = false, action = o["fn.retry"], onAction = { chosen?.let { store.chooseDirection(it) } })
    }
}

/**
 * The tab bar as it will be (D94): an opaque capsule of the tabs on show, hidden from assistive tech (the `fn.done.*` line announces the change),
 * with `fn.tabs` over it and `fn.today` under it. At an accessibility size the bar is the sentence `fn.tabs.spoken`. The tabs grow and shrink in 220 ms
 * (cut under Reduce Motion). It is drawn from the shared functions store: no request of its own (E63).
 */
@Composable
private fun PhonePreview(view: FunctionsView?, active: ActiveFunctions) {
    val lang = LocalLang.current
    val c = Gc.colors
    val tabs = Tab.visible(active)
    Column(Modifier.fillMaxWidth().testTag(OnboardingTags.PREVIEW), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        if (Gc.a11y.accessibilitySize) {
            Text(OnboardingText.tabsSpoken(tabs.map { it.label(lang) }, lang), style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.testTag(OnboardingTags.TABS))
        } else {
            Text(OnboardingText.todayLine(view, lang), style = Gc.type.subheadRegular, color = c.ink2)
            Column(Modifier.clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                Text(lang.onboarding["fn.tabs"], style = Gc.type.footnote, color = c.ink2)
                Row(
                    Modifier.fillMaxWidth().testTag(OnboardingTags.TABS)
                        .background(c.surface, Gc.shapes.capsule).border(0.5.dp, c.hair, Gc.shapes.capsule)
                        .then(if (Gc.a11y.reduceMotion) Modifier else Modifier.animateContentSize(tween(220)))
                        .padding(horizontal = Gc.spacing.s12, vertical = Gc.spacing.s8),
                    horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEach { t ->
                        val on = t == Tab.TODAY
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(if (on) GcIcons.CairnFilled else t.icon, null, tint = if (on) c.ink else c.ink2)
                            Text(t.label(lang), style = Gc.type.tab, color = if (on) c.ink else c.ink2, maxLines = 1)
                        }
                    }
                }
            }
        }
        // At an accessibility size the line is read after the spoken bar, as one sentence group.
        if (Gc.a11y.accessibilitySize) Text(OnboardingText.todayLine(view, lang), style = Gc.type.subheadRegular, color = c.ink2)
    }
}

/** The wide flow's third area (E63: a picture, not a second app): Vandaag as it will be, from the flow's own stores, hidden from assistive tech. */
@Composable
private fun LivePreview(stores: AppStores, view: FunctionsView?, mode: GarminMode) {
    val lang = LocalLang.current
    val c = Gc.colors
    val active by stores.functions.active.collectAsState()
    val status by stores.firstSync.status.collectAsState()
    // ADR 0048 R21: the preview reads the week once itself when nothing has read it yet (a failed read leaves the example).
    LaunchedEffect(stores.plan, active.week) { if (active.week) stores.plan.thisWeek.reloadIfStale() }
    val week = (stores.plan.thisWeek.state.collectAsState().value as? LoadState.Data)?.value
    val first = OnboardingText.firstSyncHeadline(status?.backfill, mode)
    Column(
        Modifier.fillMaxSize().padding(Gc.spacing.s24).testTag(OnboardingTags.PREVIEW).clearAndSetSemantics { },
        verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
    ) {
        Text(lang.onboarding["fn.preview"], style = Gc.type.footnote, color = c.ink2)
        Panel {
            Text(lang.dict.common.nav.today, style = Gc.type.title3, color = c.ink)
            if (first) {
                Text(lang.onboarding["today.first"], style = Gc.type.body, color = c.ink)
                Text(lang.onboarding["today.firstDeck"], style = Gc.type.subheadRegular, color = c.ink2)
            } else if (mode == GarminMode.NONE || mode == GarminMode.PENDING) {
                // No Garmin: Vandaag asks how you feel (the real empty state, not an invented one).
                Column(Modifier.testTag(OnboardingTags.ASK)) {
                    Text(lang.noGarmin["nog.ask.s1"], style = Gc.type.body, color = c.ink)
                    Text(lang.noGarmin["nog.ask.s2"], style = Gc.type.subheadRegular, color = c.ink2)
                }
            }
            // Only the Gepland row has no honest empty state: it shows an example, named so (fn.example, ink3).
            // ADR 0048 R21: with a plan row for today (the plan store already holds the week; nothing is requested here) that row is drawn
            // and the example stays away.
            if (active.week) {
                val planned = OnboardingText.previewPlanned(week?.acceptedToday, week?.accepted?.source == PlanSource.FALLBACK, lang)
                if (planned != null) {
                    Column(Modifier.testTag(OnboardingTags.PLANNED)) {
                        Text(lang.plan["today.planned"], style = Gc.type.subhead, color = c.ink2)
                        Text(planned, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink)
                    }
                } else {
                    Column(Modifier.testTag(OnboardingTags.EXAMPLE)) {
                        Text(lang.plan["today.planned"], style = Gc.type.subhead, color = c.ink2)
                        Text(lang.plan["kind.WALK"] + " · " + lang.plan["intensity.EASY"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink)
                        Text(lang.onboarding["fn.example"], style = Gc.type.footnote, color = c.ink3)
                    }
                }
            }
            if (active.food) PreviewRow(OnboardingText.previewFood(lang), OnboardingTags.PREVIEW_FOOD)
            if (active.weight) PreviewRow(OnboardingText.previewWeight(view, mode, lang), OnboardingTags.PREVIEW_WEIGHT)
        }
    }
}

/** #187.2: built like the Gepland row above it: the label, and under it what Vandaag will show. */
@Composable
private fun PreviewRow(line: OnboardingText.PreviewLine, tag: String) {
    val c = Gc.colors
    Column(Modifier.testTag(tag)) {
        Text(line.label, style = Gc.type.subhead, color = c.ink2)
        if (line.quiet) Text(line.value, style = Gc.type.subheadRegular, color = c.ink2)
        else Text(line.value, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink)
    }
}

/**
 * The wide flow's sidebar (D94, A4): the real app sidebar, opaque, the tabs on show with their icons and labels (Vandaag selected), growing and
 * shrinking as the switches change; not a stepper, and hidden from assistive tech (the heading and the `fn.done.*` line say it).
 */
@Composable
private fun Sidebar(active: ActiveFunctions, modifier: Modifier) {
    val lang = LocalLang.current
    val c = Gc.colors
    Column(
        modifier.background(c.surface).padding(Gc.spacing.s20).testTag(OnboardingTags.SIDEBAR).clearAndSetSemantics { }
            .then(if (Gc.a11y.reduceMotion) Modifier else Modifier.animateContentSize(tween(220))),
        verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
    ) {
        Tab.visible(active).forEach { t ->
            val on = t == Tab.TODAY
            Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (on) GcIcons.CairnFilled else t.icon, null, tint = if (on) c.ink else c.ink2)
                Text(t.label(lang), style = Gc.type.subhead.copy(fontWeight = if (on) FontWeight(600) else FontWeight.Normal).inShape(), color = if (on) c.ink else c.ink2)
            }
        }
    }
}

// ---- Stap 3: De coach ----

@Composable
private fun CoachStep(stores: AppStores, view: FunctionsView?, mode: GarminMode, openModel: () -> Unit) {
    val lang = LocalLang.current
    val o = lang.onboarding
    val store = stores.onboarding
    val coach = stores.coach
    val busy by store.busy.collectAsState()
    val saving by coach.saving.collectAsState()
    val notice by coach.notice.collectAsState()
    val integrations = (coach.integrations.state.collectAsState().value as? LoadState.Data)?.value
    val status: CoachStatus? = integrations?.coach
    // Step 3 starts from the server's own answer: a coach already on shows "De coach staat aan" and Kennismaken, never the consent again.
    var justOn by remember { mutableStateOf(false) }
    val on = justOn || (view?.coach?.on ?: status?.enabled) == true
    val focus = remember { ClickFocus() }
    LaunchedEffect(justOn) { if (justOn) runCatching { focus.request() } }
    LaunchedEffect(notice) { if (notice == CoachNotice.FAILED) Haptics.error() }
    when {
        on -> {
            ResultLine(lang.plan["coach.onDone"], Modifier.testTag(OnboardingTags.COACH_DONE))
            Buttons(o["coach.meet"], { store.finish("DONE", Landing.COACH) }, o["coach.toToday"], { store.finish("DONE") }, busy, focus = focus)
        }
        status == null -> SkeletonPanels(lang.plan["optin.title"], listOf(220))
        !status.available -> {
            BreakText(o["coach.noModel"], style = Gc.type.body, color = Gc.colors.ink)
            Buttons(o["coach.connect"], openModel, o["coach.later"], { store.finish("DONE") }, busy)
        }
        else -> {
            OptInBody(status, error = if (notice == CoachNotice.FAILED) lang.plan["action.notSaved"] else null)
            Buttons(
                lang.plan["optin.confirm"], { coach.clearNotice(); coach.setEnabled(true) { Haptics.success(); justOn = true } },
                o["coach.without"], { store.finish("DONE") }, busy || saving, primaryBusy = saving,
            )
        }
    }
}

/**
 * The flow under the Compose chrome (the JVM snapshots and tests; the SwiftUI shell has its own cover, a NavigationStack): the current step with
 * "‹ Terug" (every step but Welkom; Welkom has no back, and no step has a close button).
 */
@Composable
fun OnboardingChrome(stores: AppStores) {
    val lang = LocalLang.current
    val step by stores.onboarding.step.collectAsState()
    Column(Modifier.fillMaxSize().background(Gc.colors.bg)) {
        if (step.shown != OnboardingStep.WELCOME) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = Gc.spacing.gutter)
                    .gcClickable(role = Role.Button) { stores.onboarding.moveTo(step.shown.previous ?: OnboardingStep.WELCOME) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Larger than the default the arrow and the word are the one back part of the app (14f); at the usual size nothing moves.
                if (Gc.a11y.scale(dev.opencoach.mobile.ui.theme.TextStyleKey.Body) > 1f) dev.opencoach.mobile.ui.components.BackText("‹ ${lang.onboarding["step.back"]}")
                else {
                    Text("‹ ", style = Gc.type.title3, color = Gc.colors.ink)
                    Text(lang.onboarding["step.back"], style = Gc.type.body, color = Gc.colors.ink)
                }
            }
        }
        Box(Modifier.weight(1f)) { OnboardingStepScreen(stores, step) }
    }
}
