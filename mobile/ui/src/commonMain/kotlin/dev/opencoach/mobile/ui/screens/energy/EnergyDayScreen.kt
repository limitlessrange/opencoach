package dev.opencoach.mobile.ui.screens.energy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.dotsBound
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.key
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.traversalIndex
import dev.opencoach.mobile.ui.platform.Announce
import kotlinx.coroutines.delay
import dev.opencoach.mobile.api.ApiException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import dev.opencoach.mobile.ui.i18n.redesign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyState
import dev.opencoach.mobile.api.OutlookLevel
import dev.opencoach.mobile.api.OutlookState
import dev.opencoach.mobile.format.formatDayHeading
import dev.opencoach.mobile.text.EnergyShown
import dev.opencoach.mobile.text.EnergyWeekShown
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.state.DayStatus
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.state.EnergyStore
import dev.opencoach.mobile.state.LogResult
import dev.opencoach.mobile.state.LogTarget
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.text.EnergyGlyph
import dev.opencoach.mobile.text.EnergyText
import dev.opencoach.mobile.text.EnergyOwnName
import dev.opencoach.mobile.text.named
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.RuledText
import dev.opencoach.mobile.ui.components.Metric
import dev.opencoach.mobile.ui.components.drawMetricShape
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import dev.opencoach.mobile.api.EnergyQuestion
import dev.opencoach.mobile.state.EnergyListPlan
import dev.opencoach.mobile.state.FocusRule
import dev.opencoach.mobile.state.QuestionAnchor
import dev.opencoach.mobile.state.QuestionFail
import dev.opencoach.mobile.state.anchor
import dev.opencoach.mobile.text.EnergyQuestions
import dev.opencoach.mobile.text.ListItem
import dev.opencoach.mobile.ui.LocalBottomClearance

/** Where the page's focus stands, as far as a failure's move needs to know (section 20.14 "Focus"): [page] = something on it has focus, [key] = which of our rows. */
private class FocusLedger {
    var page = false
    var key: String? = null

    /** The row that held focus last and has not given it to another control since: when a read takes it away, focus goes to the list's heading. */
    var last: String? = null

    /** The keys of what is on the list now (rows, the heading, the verb of a line). */
    var present: Set<String> = emptySet()
}

/** The line of a question and the page's box, for the scroll that brings row and line above the tab bar. */
private class LineBox {
    var viewport: LayoutCoordinates? = null
    var line: LayoutCoordinates? = null

    /** The placed rows by their key ([EnergyListPlan.momentKey], [EnergyListPlan.questionKey]): the scroll picks the one the line stands under. */
    val rows = mutableMapOf<String, LayoutCoordinates>()
}

private fun Modifier.trackLedger(ledger: FocusLedger, key: String): Modifier =
    onFocusChanged {
        if (it.isFocused) { ledger.key = key; ledger.last = key }
        else {
            if (ledger.key == key) ledger.key = null
            // focus left a row that is still on the list: it went to another control. A row that is gone keeps `last`: the page hands its focus on.
            if (ledger.last == key && key in ledger.present) ledger.last = null
        }
    }

/**
 * "Afspraken lezen" on Energie and its patterns page: the consent steps are a settings page (`settings-energy-consent`), opened once
 * (a second tap while the flow is open would push the page twice).
 */
internal const val CONSENT_ROUTE = "settings:energy-consent"

internal fun readConsent(energy: EnergyStore, open: (String) -> Unit) {
    if (energy.flow.value != null) return
    energy.openConsent()
    open(CONSENT_ROUTE)
}

/** Test tags of the Energie day. */
internal object DayTags {
    const val ROOT = "energy-day"
    const val NUMBER = "energy-number"
    const val CHART = "energy-chart"
    const val MARKER = "energy-marker"
    const val LIST_HEADING = "energy-list-heading"
    const val LOG = "energy-log"
    const val UNDO = "energy-undo"
    const val RESULT = "energy-result"
    const val CHECK = "energy-check"
    const val ROWS = "energy-rows"
    const val OUTLOOK_LINE = "energy-outlook-line"
    const val DATE = "energy-date"
    const val YESTERDAY = "energy-yesterday"
    const val PATTERNS_DOOR = "energy-patterns-door"
    const val WEEK_DOOR = "energy-week-door"
    const val CONNECT_GARMIN = "energy-connect-garmin"
    const val SETTINGS_DOOR = "energy-settings-door"
    const val GRID = "energy-grid"
    /** #94: under "Je hebt 5 eigen activiteiten", the way to Instellingen › Energie. */
    const val GRID_DOOR = "energy-grid-door"
    /** The twelve pictures of an own activity (`ICON_PREFIX + EnergyIcon.name`) and the line under them when none is chosen. */
    const val ICON_PREFIX = "energy-own-icon."
    const val ICON_ERROR = "energy-own-icon-error"
    const val OWN = "energy-own"
    const val OWN_SAVE = "energy-own-save"
    const val ADD_OWN = "energy-add-own"
    const val MOMENT = "energy-moment"
    const val MOMENT_SAVE = "energy-moment-save"
    const val MOMENT_DELETE = "energy-moment-delete"
    const val OUTLOOK = "energy-outlook"
    const val EFFECT = "energy-effect"
    const val SHEET_CLOSE = "energy-sheet-close"
    const val RETRY = "energy-retry"
    const val CONSENT_READ = "energy-consent-read"
    const val MORE = "energy-more"
    const val EXPLAIN = "energy-explain"

    /** The questions about a moment that stands out (ADR 0034 section 20.14): a dot in the chart, a row and a line in the list, the sheet. */
    const val DOT = "energy-dot"
    const val Q_ROW = "energy-question-row"
    const val Q_LINE = "energy-question-line"
    const val Q_LINE_UNDO = "energy-question-undo"
    const val Q_FAIL = "energy-question-fail"
    const val STATUS = "energy-status"
    const val Q_SHEET = "energy-question-sheet"
    const val Q_NOTHING = "energy-question-nothing"
    const val EXPLAIN4 = "energy-explain-4"
    const val EXPLAIN_AHEAD = "energy-explain-ahead"
    const val AHEAD = "energy-look-ahead"
    const val OUTLOOK_LIKE = "energy-outlook-like-today"
    const val Q_LINE_ROOM = "energy-question-undo-room"
    const val MOMENT_ROW = "energy-moment-row"
    const val Q_SIGN = "energy-question-sign"
}

/** The JVM snapshots open a sheet at start ("grid", "outlook", "moment:<id>"); the app never sets it. */
object EnergyStart {
    var sheet: String? = null

    /** The JVM snapshots open "Wat is dit?" at start. */
    var explain: Boolean = false

    /** The JVM snapshots open the check's flow on this 0-based screen; the app never sets it. */
    var flow: Int? = null

    /** With [flow]: the screen shows the "Opgeslagen." cue, a failed answer (its index) or an answer on its way (its index). */
    var flowSaved: Boolean = false
    var flowFailed: Int? = null
    var flowBusy: Int? = null
}

private sealed interface DaySheet {
    data object Grid : DaySheet
    /**
     * "Eigen activiteit": from the grid, or from a question's sheet ([question] set: the sheet holds the question and a tile made here answers it). Not a data
     * class: the screen asks whether THIS sheet is still the open one when a category has been made (a cancelled one answers nothing).
     */
    class Own(val question: EnergyQuestion? = null) : DaySheet
    /** [ahead]: the look-ahead sentence was there when the sheet opened; what was so then stays so until it closes, whatever a later read brings (ADR 0034 section 22.5). */
    data class Outlook(val ahead: Boolean) : DaySheet
    data class MomentOf(val moment: EnergyMoment?, val target: LogTarget?) : DaySheet

    /** A question's sheet owns a COPY of its question from the tap until it closes (section 20.14): a read that takes the question away leaves it open. */
    data class Question(val question: EnergyQuestion) : DaySheet
}

private const val DASH = "—"
private const val ANNOUNCE_DELAY_MS = 500L

/**
 * The Energie tab and "Gisteren" (ADR 0034 sections 4-6, design 3; port of `EnergyDayView.tsx`). [visible] is the shell's word that this
 * screen is on show: only then does the poll run. [yesterday] is a past day: no poll, no number, a new moment needs its time first.
 */
@Composable
fun EnergyDayScreen(
    store: EnergyDayStore,
    energy: EnergyStore,
    visible: Boolean,
    open: (String) -> Unit,
    yesterday: Boolean = false,
    /** The JVM snapshots start with this sheet open ("grid", "outlook", "moment:<id>"). */
    startSheet: String? = null,
    /** The JVM snapshots start with the check's flow open at this 0-based screen. */
    startFlow: Int? = null,
) {
    val words = LocalLang.current.energy
    val status by store.status.collectAsState()
    val day by store.day.collectAsState()
    LaunchedEffect(visible, yesterday) {
        // "Gisteren" has no poll and asks on opening only; it still says whether it is on show, so that hiding drops a question's line there too
        if (yesterday) { if (store.day.value == null) store.load(); store.setVisible(visible) } else store.setVisible(visible)
    }
    // A consent given again (the flow closes): the day is read once more.
    val flow by energy.flow.collectAsState()
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(flow) {
        if (flow != null) wasOpen = true else if (wasOpen) { wasOpen = false; store.retry() }
    }
    val shown = day
    Box(Modifier.fillMaxSize().testTag(DayTags.ROOT)) {
        when {
            shown != null -> DayBody(store, shown, yesterday, open, energy, startSheet, startFlow, visible)
            status == DayStatus.ERROR -> Page(maxWidth = 640.dp) {
                Text(words["energy.error"], style = ET.text, color = Gc.colors.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                GcButton(words["energy.retry"], { store.retry() }, Modifier.heightIn(min = 56.dp).testTag(DayTags.RETRY), kind = ActionKind.Secondary)
                Doors(open, patterns = false)
            }
            else -> Page(maxWidth = 640.dp) { SkeletonPanels(words["energy.title"]) }
        }
    }
}

@Composable
private fun Doors(open: (String) -> Unit, patterns: Boolean) {
    val words = LocalLang.current.energy
    val doors: @Composable () -> Unit = {
        GcListSection {
            if (patterns) GcListItem(words["energy.week.door"], Modifier.heightIn(min = 56.dp).testTag(DayTags.WEEK_DOOR), onClick = { open("energy-week") })
            if (patterns) GcListItem(words["energy.patterns.title"], Modifier.heightIn(min = 56.dp).testTag(DayTags.PATTERNS_DOOR), onClick = { open("energy-patterns") })
            GcListItem(words["energy.settingsDoor"], Modifier.heightIn(min = 56.dp).testTag(DayTags.SETTINGS_DOOR), onClick = { open("settings:energy") })
        }
    }
    InEnergyText(doors)
}

/**
 * This page's text stops growing at AX3 (ET); a door's `body` went on to 53 beside heads of 37 (#283). At an accessibility size a list row takes the page's text:
 * the doors, and "Garmin koppelen" (an Energie screen uses no other text role, system.md 15.2).
 */
@Composable
private fun InEnergyText(content: @Composable () -> Unit) {
    if (Gc.a11y.accessibilitySize) MaterialTheme(typography = MaterialTheme.typography.copy(bodyLarge = ET.text), content = content) else content()
}

@Composable
private fun DayBody(store: EnergyDayStore, day: EnergyDay, yesterday: Boolean, open: (String) -> Unit, energy: EnergyStore, startSheet: String?, startFlow: Int?, visible: Boolean) {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    val cats by store.categories.collectAsState()
    val result by store.result.collectAsState()
    val up by store.checkUp.collectAsState()
    val flow by store.checkFlow.collectAsState()
    val questions by store.questions.collectAsState()
    val fails by store.failures.collectAsState()
    val pinned by store.pinned.collectAsState()
    val said by store.said.collectAsState()
    val seenQuestion by store.seenQuestion.collectAsState()
    val focusReq by store.focus.collectAsState()
    val scrollTick by store.scrollToLine.collectAsState()
    LaunchedEffect(startFlow) {
        if (startFlow != null) {
            store.openFlow(startFlow)
            if (EnergyStart.flowSaved || EnergyStart.flowFailed != null || EnergyStart.flowBusy != null) store.forSnapshotFlowState(EnergyStart.flowSaved, EnergyStart.flowFailed, EnergyStart.flowBusy)
        }
    }
    val consentMissing = day.state == EnergyState.CONSENT_MISSING
    var sheet by remember { mutableStateOf<DaySheet?>(null) }
    var showAll by remember { mutableStateOf(false) }
    val pageScope = rememberCoroutineScope()
    val logFocus = remember { ClickFocus() }
    // the "+N" marker on the chart: expand the list, scroll to its heading and give the heading focus (design review E11b M3)
    var jump by remember { mutableStateOf(0) }
    val listFocus = remember { FocusRequester() }
    val listView = remember { BringIntoViewRequester() }
    LaunchedEffect(jump) {
        if (jump > 0) {
            listView.bringIntoView()
            listFocus.requestFocus()
        }
    }
    LaunchedEffect(startSheet) {
        sheet = when {
            startSheet == "grid" -> DaySheet.Grid
            startSheet == "outlook" -> DaySheet.Outlook(EnergyShown.lookAheadShown(day, yesterday))
            startSheet == "own" -> DaySheet.Own()
            // the own-activity sheet that stands over a question's (the JVM snapshots)
            startSheet?.startsWith("question-own:") == true -> questions.firstOrNull { it.id == startSheet.substringAfter(':') }?.let { DaySheet.Own(it) }
            startSheet?.startsWith("moment:") == true -> day.moments.firstOrNull { it.id == startSheet.substringAfter(':') }?.let { DaySheet.MomentOf(it, null) }
            startSheet?.startsWith("question:") == true -> questions.firstOrNull { it.id == startSheet.substringAfter(':') }?.let { DaySheet.Question(it) }
            else -> null
        }
    }
    LaunchedEffect(consentMissing) { if (!consentMissing) store.loadCategories() }
    // A question's sheet and the own-activity sheet from it go with another day, the consent or Garmin (section 20.14, last row); a read that only drops the
    // question leaves them open. Before the early return below: with the consent gone nothing of the sheet may wait for the consent to come back.
    var questionDate by remember { mutableStateOf(day.date) }
    LaunchedEffect(day.date, day.state) {
        val s = sheet
        val ofQuestion = s is DaySheet.Question || (s is DaySheet.Own && s.question != null)
        if (ofQuestion && !EnergyListPlan.questionSheetStays(questionDate, day)) sheet = null
    }
    // The part that opened a question's sheet (a dot or a row) takes the focus back when the sheet is closed with "Sluiten"; gone, the list's heading does.
    val opener = remember { arrayOfNulls<ClickFocus>(1) }
    var restoreTick by remember { mutableStateOf(0) }
    val dotFocus = remember { mutableMapOf<String, ClickFocus>() }
    LaunchedEffect(restoreTick) {
        if (restoreTick == 0) return@LaunchedEffect
        // after the update that took the sheet away and gave the page back to the accessibility tree
        withFrameNanos { }
        withFrameNanos { }
        val landed = runCatching { opener[0]?.request() == true }.getOrDefault(false)
        if (!landed) runCatching { listFocus.requestFocus() }
    }

    val ownList: List<EnergyOwnName> = day.ownCategories.map { EnergyOwnName(it.id, it.name, it.icon) } + (cats?.own ?: emptyList()).map { it.named() }
    fun nameOf(m: EnergyMoment) = EnergyChart.categoryName(lang, m, ownList)
    fun glyphOf(m: EnergyMoment): EnergyGlyph = m.category?.takeIf { it != EnergyCategory.UNKNOWN }?.let { EnergyGlyph.Fixed(it) }
        ?: EnergyGlyph.Picture(ownList.firstOrNull { it.id == m.ownCategory }?.icon ?: EnergyIcon.STAR)
    fun pick(target: LogTarget) {
        if (yesterday) sheet = DaySheet.MomentOf(null, target) else { sheet = null; Haptics.selection(); store.logNow(target) }
    }

    // ---- blocks ----
    val dateLine: @Composable () -> Unit = {
        val date: @Composable (Modifier) -> Unit = { m ->
            Text(formatDayHeading(day.date, lang).replaceFirstChar { ch -> ch.uppercase() }, style = ET.smallStrong, color = c.ink2, modifier = m.semantics { heading() }.testTag(DayTags.DATE))
        }
        val back: @Composable () -> Unit = {
            if (!yesterday) Row(
                Modifier.heightIn(min = 56.dp).gcClickable(role = Role.Button) { open("energy-yesterday:${EnergyChart.yesterdayOf(day.date)}") }.testTag(DayTags.YESTERDAY),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Under the date (accessibility size) the arrow starts where the date starts: placed by its stroke, not by its box. The chevron is drawn
                // from 8 of 24 (its round cap reaches 0.875 further left), so it moves left by its own air, size x (8 - 0.875) / 24.
                val arrow = gcIconSize(20.dp)
                EnergyPathIcon(EnergyPaths.CHEVRON_LEFT, c.ink, gcIconSize(20.dp), if (Gc.a11y.accessibilitySize) Modifier.offset(x = -(arrow * ((8f - 0.875f) / 24f))) else Modifier)
                Text(words["energy.yesterday"], style = ET.smallStrong, color = c.ink)
            }
        }
        // At an accessibility size the way to yesterday stands under the date: beside it "donderdag" had half a line.
        if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth()) {
            date(Modifier.fillMaxWidth())
            back()
        } else Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            date(Modifier.weight(1f))
            back()
        }
    }

    if (consentMissing) {
        Page(maxWidth = 640.dp) {
            dateLine()
            Text(words["energy.consentMissing"], style = ET.text, color = c.ink)
            // The flow alone draws nothing here: its page lives in the settings stack, so the button opens it there.
            GcButton(words["energy.consentMissing.read"], { readConsent(energy, open) }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(DayTags.CONSENT_READ), kind = ActionKind.Primary, fill = true)
            Text(words["energy.consentMissing.kept"], style = ET.small, color = c.ink2)
        }
        return
    }

    val stale = day.now?.stale == true
    val usual = day.usual
    val outlook = day.outlook
    // D17: while the usual band is still learning, that counter is the only one; the outlook's own LEARNING/WAITING line waits
    val outlookShown = EnergyShown.outlookShown(day, yesterday)
    // ADR 0034 section 22: the look-ahead sentence (what is drawn has U+00A0 inside "rond 16:30"; VoiceOver gets plain spaces)
    val ahead = EnergyShown.lookAheadShown(day, yesterday)
    val aheadDrawn = EnergyShown.lookAheadText(lang, day, yesterday, glue = true)
    val aheadSpoken = EnergyShown.lookAheadText(lang, day, yesterday, glue = false)
    val comparison = when {
        usual != null && usual.valid && usual.comparison != null && words.has("energy.usual.${usual.comparison}") ->
            words.fill("energy.usual.${usual.comparison}", "low" to usual.low.toString(), "high" to usual.high.toString())
        usual != null && !usual.valid -> words.fill("energy.usual.learning", "n" to usual.days.toString())
        else -> null
    }
    val checkUp = up == true

    // ---- the questions about a moment that stands out (ADR 0034 section 20.14) ----
    val anchor = result.anchor()
    val plan = EnergyListPlan.plan(day.moments, questions, anchor, pinned, showAll)
    val ledger = remember { FocusLedger() }
    val lineBox = remember { LineBox() }
    val rowFocus = remember { mutableMapOf<String, ClickFocus>() }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val clearance = LocalBottomClearance.current
    // the check's full-screen flow counts as a sheet: a failure never takes focus to a row behind it
    val sheetOpen by rememberUpdatedState(sheet != null || flow != null)
    // the page's own sheets alone (not the check): the reminder's answer moves no focus and opens no Meldingen over one (ADR 0035 point 16)
    val pageSheetOpen by rememberUpdatedState(sheet != null)
    val visibleNow by rememberUpdatedState(visible)
    // the page's scroll for the block of something small (ADR 0035 12.12 "Scrolling"): the same box and the same tab bar clearance as the line of a question
    val clearancePx by rememberUpdatedState(with(density) { clearance.toPx() })
    val pageScroll = remember(scroll) { PageScroll(scroll, { lineBox.viewport }, { clearancePx }) }
    // the keys of what stands on the list (a moment only when shown); written while composing, read by the effect below and by the focus callbacks
    ledger.present = buildSet {
        add(EnergyListPlan.HEADING_KEY); add(EnergyListPlan.LINE_KEY)
        plan.items.forEach { when (it) {
            is ListItem.Question -> add(EnergyListPlan.questionKey(it.question.id))
            is ListItem.Moment -> if (it.moment.id in plan.shown) add(EnergyListPlan.momentKey(it.moment.id))
            is ListItem.Ghost -> Unit
        } }
    }
    // A focused row that a read (or a failed undo) takes away hands its focus to the list's heading (section 20.14 "Focus"); not while a sheet or the flow is
    // open, not while hidden, not when something else took the focus meanwhile.
    LaunchedEffect(ledger.present) {
        val gone = ledger.last ?: return@LaunchedEffect
        if (gone in ledger.present) return@LaunchedEffect
        ledger.last = null
        withFrameNanos { }
        withFrameNanos { }
        withFrameNanos { }
        if (sheetOpen || !visibleNow || ledger.key != null) return@LaunchedEffect
        runCatching { listFocus.requestFocus() }
    }
    val planNow by rememberUpdatedState(plan)
    val questionsNow by rememberUpdatedState(questions)
    // one-shot, as the check's card does: a screen made later starts at the request it finds and never moves focus for an old action
    val handledFocus = remember { intArrayOf(store.focus.value?.n ?: 0) }
    val handledScroll = remember { intArrayOf(store.scrollToLine.value) }
    fun moveFocusTo(key: String) {
        val landed = key != EnergyListPlan.HEADING_KEY && runCatching { rowFocus[key]?.request() == true }.getOrDefault(false)
        if (!landed) runCatching { listFocus.requestFocus() }
    }
    // the number of the last request of focus that was dealt with (moved, or refused by the rule): the scroll of the same answer waits for it
    val focusDone = remember { mutableStateOf(handledFocus[0]) }
    LaunchedEffect(focusReq?.n) {
        val req = focusReq ?: return@LaunchedEffect
        if (req.n <= handledFocus[0]) return@LaunchedEffect
        handledFocus[0] = req.n
        // after the update that placed the target
        withFrameNanos { }
        withFrameNanos { }
        try {
            if (req.onlyIfFree && !FocusRule.failMoves(sheetOpen, EnergyListPlan.holder(ledger.page, ledger.key, req.goneMoment))) return@LaunchedEffect
            moveFocusTo(EnergyListPlan.focusKey(req.target, planNow.shown, questionsNow))
        } finally {
            focusDone.value = maxOf(focusDone.value, req.n)
        }
    }
    // a finger on the page since the answer: the second scroll below leaves the person's own scroll alone
    val touchedPage = remember { BooleanArray(1) }
    LaunchedEffect(scroll) { scroll.interactionSource.interactions.collect { if (it is DragInteraction.Start) touchedPage[0] = true } }
    LaunchedEffect(scrollTick) {
        if (scrollTick <= handledScroll[0]) return@LaunchedEffect
        handledScroll[0] = scrollTick
        touchedPage[0] = false
        // the answer's own request of focus (the store makes it with the scroll), if any
        val focusOfAnswer = store.focus.value?.n ?: 0
        withFrameNanos { }
        withFrameNanos { }
        suspend fun bringLineIn() {
            val v = lineBox.viewport
            val l = lineBox.line
            if (v != null && l != null && v.isAttached && l.isAttached) {
                // clipBounds = false: a line below the window is cut to nothing by the default, and nothing would scroll
                val b = v.localBoundingBoxOf(l, clipBounds = false)
                // the row above the line comes in with it; when both do not fit, the line (with its undo) wins
                val rowKey = when (val a = anchor) {
                    is QuestionAnchor.OfQuestion -> EnergyListPlan.questionKey(a.id)
                    is QuestionAnchor.OfMoment -> EnergyListPlan.momentKey(a.id)
                    else -> null
                }
                val rowTop = if (!plan.placed || rowKey == null) null else lineBox.rows[rowKey]?.takeIf { it.isAttached }?.let { v.localBoundingBoxOf(it, clipBounds = false).top }
                val d = EnergyListPlan.scrollForLine(rowTop, b.top, b.bottom, 0f, v.size.height - with(density) { clearance.toPx() })
                // without animation: an undo nobody sees is no undo
                if (d != 0f) scroll.scrollBy(d)
            }
        }
        bringLineIn()
        // The focus that came with the same answer brings its own target into view and would take the line out again: wait until that focus has moved
        // and the scroll it started has ended (not a number of frames), then bring the line in once more.
        // (a bound only so that a request of focus that is taken back, as when the page is hidden, can never leave this waiting)
        withTimeoutOrNull(2_000) {
            snapshotFlow { focusDone.value >= focusOfAnswer }.first { it }
            withFrameNanos { }
            snapshotFlow { scroll.isScrollInProgress }.first { !it }
        }
        if (!touchedPage[0]) bringLineIn()
    }
    fun openQuestion(q: EnergyQuestion, from: ClickFocus?) {
        store.openQuestion(q)
        store.loadCategories()
        opener[0] = from
        questionDate = day.date
        sheet = DaySheet.Question(q)
    }
    fun closeQuestion() { sheet = null; restoreTick += 1 }
    fun categoryName(t: LogTarget) = t.category?.let { words["energy.cat.${it.name}"] } ?: t.own?.name ?: ownList.firstOrNull { it.id == t.ownCategory }?.name.orEmpty()
    val saidSentence = said?.let { EnergyListPlan.saidText(words, it, ::categoryName) }.orEmpty()
    val saidNow by rememberUpdatedState(saidSentence)
    // Said once per `Said.n`, never while hidden or before a question was seen. VoiceOver drops an announcement that comes just before a focus change, and the
    // store's request of focus lands two frames after the answer: so it waits three frames and then 500 ms (the focus move is spoken first, the sentence queues behind it).
    LaunchedEffect(said?.n) {
        if (said == null || !seenQuestion || !Announce.native) return@LaunchedEffect
        withFrameNanos { }; withFrameNanos { }; withFrameNanos { }
        delay(ANNOUNCE_DELAY_MS)
        if (visibleNow && saidNow.isNotEmpty()) Announce.say(saidNow)
    }
    // a question's line, wherever it stands (under its row, in its place, or under "Wat deed je?"): the visible text is hidden from the status region, the verb is not
    val questionLine: @Composable (LogResult) -> Unit = { r ->
        val text = EnergyListPlan.lineText(words, r, ::categoryName).orEmpty()
        val verb = r is LogResult.Answered || r is LogResult.Dismissed
        QuestionLine(
            text, verb, (r as? LogResult.Answered)?.undo ?: (r as? LogResult.Dismissed)?.undo ?: false,
            onUndo = { when (r) { is LogResult.Answered -> store.undoAnswer(r); is LogResult.Dismissed -> store.undoDismiss(r); else -> Unit } },
            onVerbGone = {
                // the verb went (10 s) while it held focus: the new row, or the list's heading
                when (val cur = store.result.value) {
                    is LogResult.Answered -> if (r is LogResult.Answered && cur.id == r.id) moveFocusTo(EnergyListPlan.momentKey(cur.id))
                    is LogResult.Dismissed -> if (r is LogResult.Dismissed && cur.question.id == r.question.id) moveFocusTo(EnergyListPlan.HEADING_KEY)
                    else -> Unit
                }
            },
            ledger = ledger,
            modifier = Modifier.onGloballyPositioned { lineBox.line = it },
        )
    }

    val numberBlock: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            dateLine()
            val now = day.now
            if (!yesterday) {
                if (day.state == EnergyState.OK && now != null) {
                    NumberBlock(now.level, EnergyChart.aroundTime(lang, now.at), EnergyChart.ageText(lang, now.ageMinutes), stale)
                    if (stale) RuledText(words["energy.stale"])
                    else {
                        if (now.level <= day.threshold) Text(words.fill("energy.belowLimit", "n" to day.threshold.toString()), style = ET.textStrong, color = c.ink)
                        if (comparison != null) Text(comparison, style = ET.text, color = c.ink)
                    }
                    // ADR 0034 section 22.5: the last sentence under the number; not a live region, nothing is announced when it comes or goes
                    // at large text the even 8 cannot be seen between two paragraphs (their line height is trimmed there): 12 more above it and above what follows
                    val air = if (aheadDrawn != null && Gc.a11y.accessibilitySize) Gc.spacing.s12 else 0.dp
                    if (aheadDrawn != null) Text(aheadDrawn, style = ET.text, color = c.ink, modifier = Modifier.padding(top = air).clearAndSetSemantics { testTag = DayTags.AHEAD; contentDescription = aheadSpoken.orEmpty() })
                    if (outlookShown != null) Box(Modifier.padding(top = air)) { OutlookLine(outlookShown) { sheet = DaySheet.Outlook(ahead) } }
                    Explain(fourth = seenQuestion && !yesterday, ahead = ahead)
                } else {
                    Text(if (day.state == EnergyState.NO_GARMIN) EnergyText.noGarmin(lang) else words["energy.none"], style = ET.text, color = c.ink)
                    if (outlookShown != null) OutlookLine(outlookShown) { sheet = DaySheet.Outlook(ahead) }
                    if (day.state == EnergyState.NO_GARMIN) InEnergyText { GcListSection { GcListItem(words["energy.noGarmin.connect"], Modifier.heightIn(min = 56.dp).testTag(DayTags.CONNECT_GARMIN), onClick = { open("settings:garmin-key") }) } }
                }
            }
        }
    }

    val plot = (day.state == EnergyState.OK || yesterday) && EnergyChart.hasPlot(day)
    val listTitle = words[if (yesterday) "energy.moments.titleYesterday" else "energy.moments.title"]
    val chartBlock: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(Gc.spacing.panel), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            if (plot) EnergyPlot(day, yesterday, ::nameOf, ::glyphOf, onOpen = { sheet = DaySheet.MomentOf(it, null) }, onMore = { showAll = true; jump += 1 }, questions = questions, onAsk = ::openQuestion, dotFocus = { id -> dotFocus.getOrPut(id) { ClickFocus() } })
            Text(listTitle, style = ET.textStrong, color = c.ink, modifier = Modifier.padding(top = if (plot) Gc.spacing.s8 else 0.dp).bringIntoViewRequester(listView).focusRequester(listFocus).trackLedger(ledger, EnergyListPlan.HEADING_KEY).focusable().testTag(DayTags.LIST_HEADING).semantics { heading() })
            // One status region for the list: a question's line or failure is said once here; the visible line is hidden from it
            // keyed by `Said.n`: the same words twice are a new node, so a live region says them again. Where the platform announces by itself (iOS) the region
            // carries no liveRegion: the sentence goes out as a native announcement (below) and is never said twice.
            if (seenQuestion) key(said?.n) { Box(Modifier.size(1.dp).semantics { if (!Announce.native) liveRegion = LiveRegionMode.Polite; contentDescription = saidSentence }.testTag(DayTags.STATUS)) }
            if (plan.empty) Text(words["energy.moments.none"], style = ET.text, color = c.ink2)
            else {
                var first = true
                fun rule(): Boolean { val r = !first; first = false; return r }
                plan.items.forEach { item ->
                    // a key per row: a read that adds or removes an earlier row leaves a later row's node on its own item
                    key(when (item) {
                        is ListItem.Ghost -> "ghost"
                        is ListItem.Question -> EnergyListPlan.questionKey(item.question.id)
                        is ListItem.Moment -> EnergyListPlan.momentKey(item.moment.id)
                    }) { when (item) {
                        // the line of a question that went stands in its place: the next row is not the first, so its rule is drawn
                        is ListItem.Ghost -> result?.let { questionLine(it); first = false }
                        is ListItem.Question -> {
                            val q = item.question
                            if (rule()) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
                            val rowKey = rowFocus.getOrPut(EnergyListPlan.questionKey(q.id)) { ClickFocus() }
                            QuestionRow(q, rowKey, ledger, Modifier.onGloballyPositioned { lineBox.rows[EnergyListPlan.questionKey(q.id)] = it }) { openQuestion(q, rowKey) }
                            fails[q.id]?.let { QuestionFailure(words[if (it == QuestionFail.LOG) "energy.log.failed" else "energy.saveFailed"]) }
                            val a = anchor
                            if (plan.placed && a is QuestionAnchor.OfQuestion && a.id == q.id) result?.let { questionLine(it) }
                        }
                        is ListItem.Moment -> if (item.moment.id in plan.shown) {
                            val m = item.moment
                            if (rule()) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
                            MomentRow(m, nameOf(m), glyphOf(m), rowFocus.getOrPut(EnergyListPlan.momentKey(m.id)) { ClickFocus() }, ledger, Modifier.onGloballyPositioned { lineBox.rows[EnergyListPlan.momentKey(m.id)] = it }) { sheet = DaySheet.MomentOf(m, null) }
                            val a = anchor
                            if (plan.placed && a is QuestionAnchor.OfMoment && a.id == m.id) result?.let { questionLine(it) }
                        } else Unit
                    } }
                }
                if (!showAll && plan.hidden > 0) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button) { showAll = true }.testTag(DayTags.MORE), verticalAlignment = Alignment.CenterVertically) {
                        Text(words.fill("energy.moments.more", "n" to plan.hidden.toString()), style = ET.smallStrong, color = c.ink, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }

    val logBlock: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
            GcButton(words[if (yesterday) "energy.log.askYesterday" else "energy.log.ask"], { store.loadCategories(); sheet = DaySheet.Grid }, Modifier.fillMaxWidth().heightIn(min = 56.dp).clickFocus(logFocus).testTag(DayTags.LOG), kind = ActionKind.Primary, fill = true)
            // a question's line stands in the list; one that cannot (its moment is behind "Nog {n}") falls back under "Wat deed je?"
            if (anchor != null) { if (!plan.placed) result?.let { questionLine(it) } }
            else ResultBlock(result, words, logFocus, nameOf = ::categoryName, onUndoLog = { store.undoLog(it) }, onUndoDelete = { store.undoDelete(it.moment) }, nameOfMoment = ::nameOf)
        }
    }
    val checkBlock: @Composable () -> Unit = { BatteryCard(store, day, yesterday, openMeldingen = { open("settings:notifications") }, pageSheetOpen = { pageSheetOpen }, pageHasFocus = { ledger.page }, onShow = { visibleNow }, page = pageScroll) }
    val rowsBlock: @Composable () -> Unit = { if (day.state != EnergyState.NO_GARMIN && hasRows(day)) RowsBlock(day, yesterday) }

    Box(Modifier.fillMaxSize()) {
        // VoiceOver: while a sheet or the check's flow is up, the page behind it is not in the accessibility tree (a swipe stays inside it).
        BoxWithConstraints(
            Modifier.fillMaxSize().onGloballyPositioned { lineBox.viewport = it }.onFocusChanged { ledger.page = it.hasFocus }
                .then(if (sheet != null || flow != null) Modifier.clearAndSetSemantics { } else Modifier),
        ) {
            val wide = maxWidth >= 700.dp
            if (wide) {
                Page(maxWidth = 1100.dp, scroll = scroll) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s20)) {
                        // each column is a traversal group, the left one first (as TodayScreen does): the spoken order is the visual one
                        Column(Modifier.weight(1f).semantics { isTraversalGroup = true; traversalIndex = 0f }, verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) { numberBlock(); chartBlock() }
                        Column(Modifier.weight(1f).semantics { isTraversalGroup = true; traversalIndex = 1f }, verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
                            if (checkUp) checkBlock()
                            logBlock(); if (!checkUp) checkBlock(); rowsBlock(); Doors(open, patterns = true)
                        }
                    }
                }
            } else {
                Page(maxWidth = 640.dp, scroll = scroll) {
                    numberBlock()
                    if (checkUp) checkBlock()
                    chartBlock()
                    logBlock()
                    if (!checkUp) checkBlock()
                    rowsBlock()
                    Doors(open, patterns = true)
                }
            }
        }
        when (val s = sheet) {
            DaySheet.Grid -> LogGridSheet(cats, yesterday, onPick = ::pick, onAdd = { sheet = DaySheet.Own() }, onClose = { sheet = null }, onSettings = { sheet = null; open("settings:energy") })
            is DaySheet.Outlook -> if (outlook != null) OutlookSheet(outlook, ahead = s.ahead) { sheet = null }
            is DaySheet.Own -> {
                val own = s
                val q = own.question
                OwnCategorySheet(
                    onSave = { name, icon ->
                        if (q == null) {
                            val created = store.createCategory(name, icon)
                            pick(LogTarget(null, created.id, created))
                        } else {
                            // Made in the page's own scope, which a cancelled sheet does not take with it: the category is kept; it answers the question only
                            // while THIS sheet is still the open one (a cancelled one answers nothing). A refusal goes back to the sheet's field.
                            val made = pageScope.async {
                                try {
                                    val created = store.createCategory(name, icon)
                                    if (sheet === own) { sheet = null; Haptics.selection(); store.answerQuestion(q, LogTarget(null, created.id, created)) }
                                    null
                                } catch (e: ApiException) {
                                    e
                                }
                            }
                            made.await()?.let { throw it }
                        }
                    },
                    onCancel = { sheet = if (q != null) DaySheet.Question(q) else DaySheet.Grid },
                )
            }
            is DaySheet.Question -> QuestionSheet(
                question = s.question,
                yesterday = yesterday,
                cats = cats,
                onPick = { target -> sheet = null; Haptics.selection(); store.answerQuestion(s.question, target) },
                onAdd = { sheet = DaySheet.Own(s.question) },
                onNothing = { sheet = null; store.answerNothing(s.question) },
                onClose = ::closeQuestion,
            )
            is DaySheet.MomentOf -> {
                val m = s.moment
                val target = s.target
                MomentSheet(
                    title = if (m != null) nameOf(m) else target?.let { t -> t.category?.let { words["energy.cat.${it.name}"] } ?: t.own?.name.orEmpty() }.orEmpty(),
                    moment = m,
                    date = day.date,
                    onSave = { at, minutes ->
                        if (m != null) store.saveMoment(m, at, minutes) else if (target != null) store.saveNewMoment(target, at, minutes)
                        sheet = null
                    },
                    onDelete = if (m != null) ({ sheet = null; store.deleteMoment(m) }) else null,
                    onCancel = { sheet = null },
                )
            }
            null -> Unit
        }
        val open = flow
        val batteries = day.batteries
        if (open != null && batteries != null) BatteryFlow(store, open, batteries, yesterday)
    }
}

@Composable
private fun NumberBlock(level: Int, around: String, age: String, stale: Boolean) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    // the number is not live: it changes on a poll, and a screen reader announces nothing by itself (design 3.2)
    Column(Modifier.testTag(DayTags.NUMBER).semantics(mergeDescendants = true) { contentDescription = "$level ${words["energy.unit.of100"]}, $around, $age" }, verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.clearAndSetSemantics { }) {
            // the Body Battery mark (▲ in the metric hue) before the number links it to the line below (design review E11b S1)
            androidx.compose.foundation.Canvas(Modifier.padding(end = Gc.spacing.s8, bottom = Gc.spacing.s12).size(18.dp)) {
                drawMetricShape(Metric.BB, center, size.minDimension * 0.8f, c.bb)
            }
            // under "Grote letters" the number is 96 (design review E11b M5); the default 64 scales to its own cap
            Text(level.toString(), style = if (Gc.a11y.accessibilitySize) Gc.type.score.copy(fontSize = 96.sp, lineHeight = 87.sp) else Gc.type.score, color = c.ink)
            Text(words["energy.unit.of100"], style = ET.smallStrong, color = c.ink2, modifier = Modifier.padding(start = Gc.spacing.s8, bottom = Gc.spacing.s8))
        }
        // Two facts, a dot between them as everywhere (#283); at an accessibility size each on its own line, so none starts with the dot (#312).
        Column(Modifier.clearAndSetSemantics { }) {
            val lines = if (Gc.a11y.accessibilitySize) listOf(around, age) else listOf(dotsBound("$around · $age"))
            lines.forEach { Text(it, style = ET.smallStrong, color = if (stale) c.ink else c.ink2) }
        }
    }
}

/** The outlook line in block 1 (design 9.1): READY is a 56 pt row that opens the detail; WAITING and LEARNING are the same row in ink2, not a button. */
@Composable
private fun OutlookLine(outlook: dev.opencoach.mobile.api.EnergyOutlook, onOpen: () -> Unit) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    val level = outlook.level
    if (outlook.state == OutlookState.READY && level != null && level != OutlookLevel.UNKNOWN) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button, onClick = onOpen).testTag(DayTags.OUTLOOK_LINE), verticalAlignment = Alignment.CenterVertically) {
            LeadText(words["energy.outlook.$level"], Modifier.weight(1f))
            EnergyPathIcon("M9.5 6l6 6-6 6", c.ink2, gcIconSize(20.dp))
        }
    } else if (outlook.state == OutlookState.LEARNING) {
        Text(words.fill("energy.outlook.learning", "n" to (outlook.learningDays ?: 0).toString()), style = ET.text, color = c.ink2, modifier = Modifier.heightIn(min = 56.dp).testTag(DayTags.OUTLOOK_LINE))
    } else if (outlook.state == OutlookState.WAITING) {
        Text(words["energy.outlook.waiting"], style = ET.text, color = c.ink2, modifier = Modifier.heightIn(min = 56.dp).testTag(DayTags.OUTLOOK_LINE))
    }
}

/** "Wat is dit?": the three explaining lines of the Body Battery, folded. */
@Composable
internal fun Explain(fourth: Boolean = false, ahead: Boolean = false) {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    var open by remember { mutableStateOf(EnergyStart.explain) }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button) { open = !open }.semantics { stateDescription = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"] }.testTag(DayTags.EXPLAIN),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(lang.energy["energy.explain"], style = ET.smallStrong, color = c.ink2, modifier = Modifier.weight(1f))
            EnergyPathIcon(if (open) "M6 14.5l6-6 6 6" else "M6 9.5l6 6 6-6", c.ink2, gcIconSize(20.dp))
        }
        if (open) Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            Text(words["energy.explain.1"], style = ET.small, color = c.ink2)
            Text(words["energy.explain.2"], style = ET.small, color = c.ink2)
            Text(words["energy.explain.3"], style = ET.small, color = c.ink2)
            if (ahead) Text(words["energy.explain.ahead"], style = ET.small, color = c.ink2, modifier = Modifier.testTag(DayTags.EXPLAIN_AHEAD))
            if (fourth) Text(words["energy.explain.4"], style = ET.small, color = c.ink2, modifier = Modifier.testTag(DayTags.EXPLAIN4))
        }
    }
}

@Composable
private fun MomentRow(m: EnergyMoment, name: String, glyph: EnergyGlyph, focus: ClickFocus, ledger: FocusLedger, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val duration = m.minutes?.let { EnergyChart.durationText(lang, it) }
    val time = EnergyChart.hhmm(m.at)
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).clickFocus(focus).trackLedger(ledger, EnergyListPlan.momentKey(m.id)).gcClickable(role = Role.Button, onClick = onClick)
            .spokenOnce(listOfNotNull(name, duration, time).joinToString(", ")) { testTag = DayTags.MOMENT_ROW },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
    ) {
        // at an accessibility size the sign stands beside the FIRST line, as the question's does
        Box(Modifier.size(40.dp).align(if (Gc.a11y.accessibilitySize) Alignment.Top else Alignment.CenterVertically).border(1.5.dp, c.ink2, CircleShape), contentAlignment = Alignment.Center) { EnergyGlyphIcon(glyph, c.ink, 20.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
            Text(name, style = ET.textStrong, color = c.ink)
            if (duration != null) Text(duration, style = ET.small, color = c.ink2)
            // at an accessibility size the time sits under the name, so the name is never broken inside a word ("Wandel/en")
            if (Gc.a11y.accessibilitySize) Text(time, style = ET.smallStrong, color = c.ink2)
        }
        if (!Gc.a11y.accessibilitySize) Text(time, style = ET.smallStrong, color = c.ink2)
        EnergyPathIcon("M9.5 6l6 6-6 6", c.ink2, gcIconSize(20.dp))
    }
}

/** The width of a row's sign and the gap after it: a line under the row starts where the row's words start. */
private val ROW_INDENT = 40.dp + 12.dp

/**
 * A question's row (design 3): its own sign, "Wat deed je hier?", what stood out, the time. Spoken as the dot is: "Wat deed je hier? Rond 14:15. ...".
 * Not a button in the primary colour: the page keeps its one primary.
 */
@Composable
private fun QuestionRow(q: EnergyQuestion, focus: ClickFocus, ledger: FocusLedger, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    val time = EnergyChart.hhmm(q.start)
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).clickFocus(focus).trackLedger(ledger, EnergyListPlan.questionKey(q.id)).gcClickable(role = Role.Button, onClick = onClick)
            .spokenOnce(EnergyQuestions.aloud(lang, q)) { testTag = DayTags.Q_ROW }
            // air inside the focus ring: the sentence takes up to three lines and would touch it
            .padding(vertical = Gc.spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
    ) {
        // at an accessibility size the words take several lines: the sign stands beside the FIRST one
        Box(Modifier.size(40.dp).align(if (Gc.a11y.accessibilitySize) Alignment.Top else Alignment.CenterVertically).testTag(DayTags.Q_SIGN), contentAlignment = Alignment.Center) {
            // 24 in the 40 box (the approved picture): the question is not the heaviest thing in the list; at an accessibility size at most 32, the ring kept at 2
            if (Gc.a11y.accessibilitySize) QuestionSign(32.dp, c.ink, c.surface, ring = 2.dp) else QuestionSign(24.dp, c.ink, c.surface)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
            Text(words["energy.question.ask"], style = ET.textStrong, color = c.ink)
            Text(EnergyQuestions.sentence(lang, q), style = ET.small, color = c.ink2)
            if (Gc.a11y.accessibilitySize) Text(time, style = ET.smallStrong, color = c.ink2)
        }
        if (!Gc.a11y.accessibilitySize) Text(time, style = ET.smallStrong, color = c.ink2)
        EnergyPathIcon("M9.5 6l6 6-6 6", c.ink2, gcIconSize(20.dp))
    }
}

/** A failed answer, in its question's row: a rule and the words ("Niet vastgelegd. Probeer het opnieuw." / "Niet opgeslagen."). The status region says it once. */
@Composable
private fun QuestionFailure(text: String) {
    val c = Gc.colors
    Row(Modifier.fillMaxWidth().padding(start = ROW_INDENT, bottom = Gc.spacing.s8).height(IntrinsicSize.Min).testTag(DayTags.Q_FAIL)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(c.ink))
        Text(text, style = ET.smallStrong, color = c.ink, modifier = Modifier.padding(start = Gc.spacing.s12))
    }
}

/**
 * A question's line (design 4): under the new row, or in the place of the question's row. The words are hidden from the accessibility tree (the list's status
 * region says them once), the verb is not. After 10 s the verb goes and its room stays ([verb] without [undo]), so nothing moves.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionLine(text: String, verb: Boolean, undo: Boolean, onUndo: () -> Unit, onVerbGone: () -> Unit, ledger: FocusLedger, modifier: Modifier = Modifier) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    val undoNow by rememberUpdatedState(undo)
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(undo) {
        if (!undo && held) { held = false; onVerbGone() }
    }
    FlowRow(
        modifier.fillMaxWidth().padding(start = ROW_INDENT).heightIn(min = 56.dp).testTag(DayTags.Q_LINE),
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8),
    ) {
        Text(text, style = ET.text, color = c.ink, modifier = Modifier.clearAndSetSemantics { })
        if (verb) {
            if (undo) GcButton(
                words["energy.log.undo"], onUndo,
                Modifier.trackLedger(ledger, EnergyListPlan.LINE_KEY).onFocusChanged { if (undoNow) held = it.isFocused }.testTag(DayTags.Q_LINE_UNDO),
                smallLine = true,
            ) else Box(Modifier.alpha(0f).clearAndSetSemantics { testTag = DayTags.Q_LINE_ROOM }) { GcButton(words["energy.log.undo"], {}, enabled = false, smallLine = true) }
        }
    }
}

@Composable
private fun ResultBlock(
    result: LogResult?,
    words: dev.opencoach.mobile.i18n.EnergyDict,
    logFocus: ClickFocus,
    nameOf: (LogTarget) -> String,
    nameOfMoment: (EnergyMoment) -> String,
    onUndoLog: (LogResult.Logged) -> Unit,
    onUndoDelete: (LogResult.Deleted) -> Unit,
) {
    val r = result
    val undo = (r as? LogResult.Logged)?.undo == true || (r as? LogResult.Deleted)?.undo == true
    // The web's hand-off: a focused "Ongedaan maken" that goes away (after 10 s, or once used) passes the focus to "Wat deed je?".
    val undoNow by rememberUpdatedState(undo)
    var hadFocus by remember { mutableStateOf(false) }
    LaunchedEffect(undo) {
        if (!undo && hadFocus) { hadFocus = false; runCatching { logFocus.request() } }
    }
    if (r == null) return
    val text = when (r) {
        is LogResult.Logged -> words.fill("energy.log.done", "category" to nameOf(r.target), "time" to EnergyChart.hhmm(r.at))
        is LogResult.Deleted -> words.fill("energy.moment.deleted", "category" to nameOfMoment(r.moment))
        LogResult.Undone -> words["energy.log.undone"]
        LogResult.Failed -> words["energy.log.failed"]
        LogResult.Error -> words["energy.saveFailed"]
        // A question's line stands in the list (or under "Wat deed je?" when its row cannot): the caller never sends it here. The words are the shared ones.
        is LogResult.Answered, is LogResult.Dismissed, is LogResult.UndoneQuestion, is LogResult.ErrorQuestion -> EnergyListPlan.lineText(words, r, nameOf).orEmpty()
    }
    dev.opencoach.mobile.ui.components.ResultLine(
        text, Modifier.testTag(DayTags.RESULT).onFocusChanged { if (undoNow) hadFocus = it.hasFocus },
        action = if (undo) words["energy.log.undo"] else null,
        onAction = if (undo) ({ when (r) { is LogResult.Logged -> onUndoLog(r); is LogResult.Deleted -> onUndoDelete(r) } }) else null,
    )
}

private fun hasRows(day: EnergyDay): Boolean {
    val r = day.rows
    return day.wake != null || day.lowest != null || (r != null && listOf(r.sleepMinutes, r.restingHr, r.hrv, r.stressAvg).any { it != null })
}

/** Cijfers van vandaag (design 3.6): ruled rows; a null value draws the dash alone and is spoken as `energy.row.none` (#374); medication greys the two heart rows and adds the note. */
@Composable
private fun RowsBlock(day: EnergyDay, yesterday: Boolean) {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    val rows = day.rows
    fun cmp(code: dev.opencoach.mobile.api.EnergyComparison?): String? = code?.let { "energy.cmp.$it" }?.takeIf { words.has(it) }?.let { words[it] }
    data class R(val key: String, val label: String, val value: String?, val unit: String?, val word: String?, val greyed: Boolean = false)
    val list = listOf(
        R("wake", words["energy.row.wake"], day.wake?.level?.toString(), null, cmp(day.wake?.comparison)),
        R("lowest", words["energy.row.lowest"], day.lowest?.level?.toString(), null, day.lowest?.let { EnergyChart.aroundTime(lang, it.at) }),
        R("sleep", words["energy.row.sleep"], rows?.sleepMinutes?.let { EnergyChart.durationText(lang, it) }, null, cmp(rows?.sleep)),
        R("stress", words["energy.row.stress"], rows?.stressAvg?.toString(), words["energy.unit.of100"], cmp(rows?.stress)),
        R("restingHr", words["energy.row.restingHr"], rows?.restingHr?.toString(), words["energy.unit.perMin"], cmp(rows?.restingHrCmp), "RESTING_HR" in day.greyed),
        R("hrv", words["energy.row.hrv"], rows?.hrv?.toString(), words["energy.unit.ms"], cmp(rows?.hrvCmp), "HRV" in day.greyed),
    )
    // before the first data (NO_DATA_YET) only the rows that have a value: a column of dashes says nothing
    val shown = if (day.state == EnergyState.NO_DATA_YET) list.filter { it.value != null } else list
    Column(Modifier.testTag(DayTags.ROWS), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
        Text(words[if (yesterday) "energy.rows.titleYesterday" else "energy.rows.title"], style = ET.textStrong, color = c.ink, modifier = Modifier.semantics { heading() })
        shown.forEachIndexed { i, r ->
            // a greyed row (medication): weight 400 in ink2, no word (design review E11b S2)
            val ink = if (r.greyed) c.ink2 else c.ink
            val value = if (r.value == null) DASH else r.value
            val spoken = if (r.value == null) words["energy.row.none"] else listOfNotNull(r.value, r.unit).joinToString(" ")
            val word = if (r.value != null && !r.greyed) r.word else null
            val label = EnergyWeekShown.glueKey(r.label) // drawn only: "’s" never ends a line
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
            Column(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = Gc.spacing.s8)
                    .spokenOnce(listOfNotNull(r.label, spoken, word).joinToString(", ")), // never the label alone (#374)
            ) {
                // at an accessibility size the label and its value stack: a label is never broken inside a word ("Rusthartsla/g")
                val stacked = Gc.a11y.accessibilitySize
                val valueRow: @Composable () -> Unit = {
                    Text(value, style = if (r.greyed) ET.text else ET.textStrong, color = ink)
                    if (r.value != null && r.unit != null) Text(" " + r.unit, style = ET.small, color = c.ink2)
                }
                if (stacked) {
                    Text(label, style = ET.text, color = ink)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { valueRow() }
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = ET.text, color = ink, modifier = Modifier.weight(1f))
                    valueRow()
                }
                if (word != null) Text(word, style = ET.small, color = c.ink2)
            }
        }
        if (day.greyed.isNotEmpty()) {
            Row(Modifier.padding(top = Gc.spacing.s8).height(IntrinsicSize.Min)) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(c.ink2))
                Text(words["energy.med.note"], style = ET.small, color = c.ink2, modifier = Modifier.padding(start = Gc.spacing.s12))
            }
        }
    }
}

