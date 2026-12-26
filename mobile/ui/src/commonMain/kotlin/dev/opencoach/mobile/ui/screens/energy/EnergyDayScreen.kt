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
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.GcButton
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
}

/** The JVM snapshots open a sheet at start ("grid", "outlook", "moment:<id>"); the app never sets it. */
object EnergyStart {
    var sheet: String? = null

    /** The JVM snapshots open the check's flow on this 0-based screen; the app never sets it. */
    var flow: Int? = null

    /** With [flow]: the screen shows the "Opgeslagen." cue, a failed answer (its index) or an answer on its way (its index). */
    var flowSaved: Boolean = false
    var flowFailed: Int? = null
    var flowBusy: Int? = null
}

private sealed interface DaySheet {
    data object Grid : DaySheet
    data object Own : DaySheet
    data object Outlook : DaySheet
    data class MomentOf(val moment: EnergyMoment?, val target: LogTarget?) : DaySheet
}

private const val DASH = "—"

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
        if (yesterday) { if (store.day.value == null) store.load() } else store.setVisible(visible)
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
            shown != null -> DayBody(store, shown, yesterday, open, energy, startSheet, startFlow)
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
private fun DayBody(store: EnergyDayStore, day: EnergyDay, yesterday: Boolean, open: (String) -> Unit, energy: EnergyStore, startSheet: String?, startFlow: Int?) {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    val cats by store.categories.collectAsState()
    val result by store.result.collectAsState()
    val up by store.checkUp.collectAsState()
    val flow by store.checkFlow.collectAsState()
    LaunchedEffect(startFlow) {
        if (startFlow != null) {
            store.openFlow(startFlow)
            if (EnergyStart.flowSaved || EnergyStart.flowFailed != null || EnergyStart.flowBusy != null) store.forSnapshotFlowState(EnergyStart.flowSaved, EnergyStart.flowFailed, EnergyStart.flowBusy)
        }
    }
    val consentMissing = day.state == EnergyState.CONSENT_MISSING
    var sheet by remember { mutableStateOf<DaySheet?>(null) }
    var showAll by remember { mutableStateOf(false) }
    val logFocus = remember { FocusRequester() }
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
            startSheet == "outlook" -> DaySheet.Outlook
            startSheet == "own" -> DaySheet.Own
            startSheet?.startsWith("moment:") == true -> day.moments.firstOrNull { it.id == startSheet.substringAfter(':') }?.let { DaySheet.MomentOf(it, null) }
            else -> null
        }
    }
    LaunchedEffect(consentMissing) { if (!consentMissing) store.loadCategories() }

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
    val comparison = when {
        usual != null && usual.valid && usual.comparison != null && words.has("energy.usual.${usual.comparison}") ->
            words.fill("energy.usual.${usual.comparison}", "low" to usual.low.toString(), "high" to usual.high.toString())
        usual != null && !usual.valid -> words.fill("energy.usual.learning", "n" to usual.days.toString())
        else -> null
    }
    val checkUp = up == true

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
                    if (outlookShown != null) OutlookLine(outlookShown) { sheet = DaySheet.Outlook }
                    Explain()
                } else {
                    Text(if (day.state == EnergyState.NO_GARMIN) EnergyText.noGarmin(lang) else words["energy.none"], style = ET.text, color = c.ink)
                    if (outlookShown != null) OutlookLine(outlookShown) { sheet = DaySheet.Outlook }
                    if (day.state == EnergyState.NO_GARMIN) InEnergyText { GcListSection { GcListItem(words["energy.noGarmin.connect"], Modifier.heightIn(min = 56.dp).testTag(DayTags.CONNECT_GARMIN), onClick = { open("settings:garmin-key") }) } }
                }
            }
        }
    }

    val plot = (day.state == EnergyState.OK || yesterday) && EnergyChart.hasPlot(day)
    val moments = day.moments
    val listTitle = words[if (yesterday) "energy.moments.titleYesterday" else "energy.moments.title"]
    val chartBlock: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(Gc.spacing.panel), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            if (plot) EnergyPlot(day, yesterday, ::nameOf, ::glyphOf, onOpen = { sheet = DaySheet.MomentOf(it, null) }, onMore = { showAll = true; jump += 1 })
            Text(listTitle, style = ET.textStrong, color = c.ink, modifier = Modifier.padding(top = if (plot) Gc.spacing.s8 else 0.dp).bringIntoViewRequester(listView).focusRequester(listFocus).focusable().testTag(DayTags.LIST_HEADING).semantics { heading() })
            if (moments.isEmpty()) Text(words["energy.moments.none"], style = ET.text, color = c.ink2)
            else {
                val list = if (showAll) moments else moments.take(EnergyDayStore.LIST_CAP)
                list.forEachIndexed { i, m ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
                    MomentRow(m, nameOf(m), glyphOf(m)) { sheet = DaySheet.MomentOf(m, null) }
                }
                if (!showAll && moments.size > EnergyDayStore.LIST_CAP) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button) { showAll = true }.testTag(DayTags.MORE), verticalAlignment = Alignment.CenterVertically) {
                        Text(words.fill("energy.moments.more", "n" to (moments.size - EnergyDayStore.LIST_CAP).toString()), style = ET.smallStrong, color = c.ink, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }

    val logBlock: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
            GcButton(words[if (yesterday) "energy.log.askYesterday" else "energy.log.ask"], { store.loadCategories(); sheet = DaySheet.Grid }, Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRequester(logFocus).testTag(DayTags.LOG), kind = ActionKind.Primary, fill = true)
            ResultBlock(result, words, logFocus,nameOf = { t -> t.category?.let { words["energy.cat.${it.name}"] } ?: t.own?.name ?: ownList.firstOrNull { it.id == t.ownCategory }?.name.orEmpty() }, onUndoLog = { store.undoLog(it) }, onUndoDelete = { store.undoDelete(it.moment) }, nameOfMoment = ::nameOf)
        }
    }
    val checkBlock: @Composable () -> Unit = { BatteryCard(store, day, yesterday) }
    val rowsBlock: @Composable () -> Unit = { if (day.state != EnergyState.NO_GARMIN && hasRows(day)) RowsBlock(day, yesterday) }

    Box(Modifier.fillMaxSize()) {
        // VoiceOver: while a sheet or the check's flow is up, the page behind it is not in the accessibility tree (a swipe stays inside it).
        BoxWithConstraints(Modifier.fillMaxSize().then(if (sheet != null || flow != null) Modifier.clearAndSetSemantics { } else Modifier)) {
            val wide = maxWidth >= 700.dp
            if (wide) {
                Page(maxWidth = 1100.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s20)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) { numberBlock(); chartBlock() }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
                            if (checkUp) checkBlock()
                            logBlock(); if (!checkUp) checkBlock(); rowsBlock(); Doors(open, patterns = true)
                        }
                    }
                }
            } else {
                Page(maxWidth = 640.dp) {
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
            DaySheet.Grid -> LogGridSheet(cats, yesterday, onPick = ::pick, onAdd = { sheet = DaySheet.Own }, onClose = { sheet = null }, onSettings = { sheet = null; open("settings:energy") })
            DaySheet.Outlook -> if (outlook != null) OutlookSheet(outlook) { sheet = null }
            DaySheet.Own -> OwnCategorySheet(
                onSave = { name, icon ->
                    val created = store.createCategory(name, icon)
                    pick(LogTarget(null, created.id, created))
                },
                onCancel = { sheet = DaySheet.Grid },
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

/** A line with a 3 pt ink rule at its start (the error-line look, not a tinted box). [strong] = weight 640, for a line that must not be missed. */
@Composable
internal fun RuledText(text: String, modifier: Modifier = Modifier, strong: Boolean = false, hidden: Boolean = false) {
    val c = Gc.colors
    Row(modifier.height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(c.ink))
        // [hidden]: laid out (it reserves the height) but not announced: the text node itself carries no semantics.
        Text(text, style = if (strong) ET.textStrong else ET.text, color = c.ink, modifier = Modifier.padding(start = Gc.spacing.s12).then(if (hidden) Modifier.clearAndSetSemantics { } else Modifier))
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
internal fun Explain() {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    var open by remember { mutableStateOf(false) }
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
        }
    }
}

@Composable
private fun MomentRow(m: EnergyMoment, name: String, glyph: EnergyGlyph, onClick: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val duration = m.minutes?.let { EnergyChart.durationText(lang, it) }
    val time = EnergyChart.hhmm(m.at)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button, onClick = onClick)
            .spokenOnce(listOfNotNull(name, duration, time).joinToString(", ")),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12),
    ) {
        Box(Modifier.size(40.dp).border(1.5.dp, c.ink2, CircleShape), contentAlignment = Alignment.Center) { EnergyGlyphIcon(glyph, c.ink, 20.dp) }
        Column(Modifier.weight(1f)) {
            Text(name, style = ET.textStrong, color = c.ink)
            if (duration != null) Text(duration, style = ET.small, color = c.ink2)
            // at an accessibility size the time sits under the name, so the name is never broken inside a word ("Wandel/en")
            if (Gc.a11y.accessibilitySize) Text(time, style = ET.smallStrong, color = c.ink2)
        }
        if (!Gc.a11y.accessibilitySize) Text(time, style = ET.smallStrong, color = c.ink2)
        EnergyPathIcon("M9.5 6l6 6-6 6", c.ink2, gcIconSize(20.dp))
    }
}

@Composable
private fun ResultBlock(
    result: LogResult?,
    words: dev.opencoach.mobile.i18n.EnergyDict,
    logFocus: FocusRequester,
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
        if (!undo && hadFocus) { hadFocus = false; runCatching { logFocus.requestFocus() } }
    }
    if (r == null) return
    val text = when (r) {
        is LogResult.Logged -> words.fill("energy.log.done", "category" to nameOf(r.target), "time" to EnergyChart.hhmm(r.at))
        is LogResult.Deleted -> words.fill("energy.moment.deleted", "category" to nameOfMoment(r.moment))
        LogResult.Undone -> words["energy.log.undone"]
        LogResult.Failed -> words["energy.log.failed"]
        LogResult.Error -> words["energy.saveFailed"]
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

/** Cijfers van vandaag (design 3.6): ruled rows; a null value is the dash and no word; medication greys the two heart rows and adds the note. */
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
        R("lowest", words[if (yesterday) "energy.row.lowestYesterday" else "energy.row.lowest"], day.lowest?.level?.toString(), null, day.lowest?.let { EnergyChart.aroundTime(lang, it.at) }),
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
            val spoken = if (r.value == null) null else listOfNotNull(r.value, r.unit).joinToString(" ")
            val word = if (r.value != null && !r.greyed) r.word else null
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
            Column(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = Gc.spacing.s8)
                    .spokenOnce(listOfNotNull(r.label, spoken, word).joinToString(", ")),
            ) {
                // at an accessibility size the label and its value stack: a label is never broken inside a word ("Rusthartsla/g")
                val stacked = Gc.a11y.accessibilitySize
                val valueRow: @Composable () -> Unit = {
                    Text(value, style = if (r.greyed) ET.text else ET.textStrong, color = ink)
                    if (r.value != null && r.unit != null) Text(" " + r.unit, style = ET.small, color = c.ink2)
                }
                if (stacked) {
                    Text(r.label, style = ET.text, color = ink)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { valueRow() }
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(r.label, style = ET.text, color = ink, modifier = Modifier.weight(1f))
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

