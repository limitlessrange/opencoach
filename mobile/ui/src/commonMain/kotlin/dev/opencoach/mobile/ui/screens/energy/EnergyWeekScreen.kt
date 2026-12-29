package dev.opencoach.mobile.ui.screens.energy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.api.EnergyWeek
import dev.opencoach.mobile.api.WeekKey
import dev.opencoach.mobile.api.WeekSeries
import dev.opencoach.mobile.api.WeekState
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.state.EnergyStore
import dev.opencoach.mobile.state.EnergyWeekStore
import dev.opencoach.mobile.state.WeekStatus
import dev.opencoach.mobile.state.WeekStep
import dev.opencoach.mobile.text.EnergyWeekShown
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.platform.Announce
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

/** How long the polite message of the new period stays on the page. */
internal const val ANNOUNCE_MS = 3_000L

private const val CHEVRON_RIGHT = "M9 5l7 7-7 7"

/**
 * The focus moves to the period and the page stays where it was: a focus request brings its element into view with an animation of its own that
 * runs a few frames, so the place is put back on each of the frames that follow.
 */
private suspend fun focusWithoutScroll(target: FocusRequester, scroll: ScrollState) {
    val at = scroll.value
    runCatching { target.requestFocus() }
    repeat(6) {
        withFrameNanos { }
        if (scroll.value != at) scroll.scrollTo(at)
    }
}

/** What the row of "Wat is dit?" knows of its focus, so that a read that takes the row away can give its focus to the period. */
private class ExplainFocus { var focused = false }

/**
 * `energy-week`: "Terugkijken" (ADR 0034 section 23, design docs/design/ux/2026-12-28-energy-week.md): the last seven days as one chart with what was
 * filled in under it, and the last twelve weeks as small pictures. A page to read: nothing on it opens or changes anything except "Wat is dit?".
 * The app's title is the navigation bar's, so "focus the title" of the design is the period here (the first heading of the page).
 */
@Composable
fun EnergyWeekScreen(store: EnergyWeekStore, energy: EnergyStore, open: (String) -> Unit, onShow: Boolean = true) {
    val lang = LocalLang.current
    val words = lang.energy
    val data by store.data.collectAsState()
    val status by store.status.collectAsState()
    val landing by store.landing.collectAsState()
    val failures by store.failures.collectAsState()
    val scroll = rememberScrollState()
    val flow by energy.flow.collectAsState()
    // on show with nothing open over it (a sheet, the consent flow): only then a read announces or moves focus, and a read that lands meanwhile is dropped
    LaunchedEffect(store, onShow, flow) { store.setVisible(onShow && flow == null) }
    DisposableEffect(store) { onDispose { store.setVisible(false) } }
    LaunchedEffect(Unit) { store.open() }
    // a consent given again: read the newest seven days once more
    // (only where the page asked for it: the consent block; a flow closed without agreeing leaves the other states as they are)
    var wasOpen by remember { mutableStateOf(false) }
    val missing = data?.state == WeekState.CONSENT_MISSING
    LaunchedEffect(flow) { if (flow != null) wasOpen = missing else if (wasOpen) { wasOpen = false; store.open(afterConsent = true) } }
    // what a landed read asks of the screen: the new period said once, or the focus on the period when the tapped button is gone, never both
    val period = remember { FocusRequester() }
    var handled by remember { mutableStateOf(store.landing.value?.id) }
    var announced by remember { mutableStateOf<String?>(null) }
    val shown = data
    // the message is a node for a moment only: afterwards VoiceOver has no second stop that repeats the heading above it
    LaunchedEffect(announced) { if (announced != null) { delay(ANNOUNCE_MS); announced = null } }
    LaunchedEffect(landing?.id, shown != null) {
        val l = landing
        if (l != null && shown != null && l.id != handled) {
            handled = l.id
            announced = if (l.announce) EnergyWeekShown.periodOf(lang, shown) else null
            // once, when the tapped button is still there; where the platform posts it, it is queued behind what the reader is saying
            announced?.let { if (Announce.native) Announce.say(it) }
            if (l.focusPeriod) {
                yield()
                // a read on return never scrolls: the focus moves (the element it was on is gone) and the page stays where it was
                if (l.scrolls) runCatching { period.requestFocus() } else focusWithoutScroll(period, scroll)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().testTag(WeekTags.ROOT)) {
        // the width inside the panel: the gutters and the panel's own padding both stand outside it
        val inner = (minOf(maxWidth.value, 1100f) - 2 * Gc.spacing.gutter.value - 2 * Gc.spacing.panel.value).toDouble()
        val wide = EnergyWeekShown.wideForm(inner, Gc.a11y.accessibilitySize)
        val columns = EnergyWeekShown.pictureColumns(inner, Gc.a11y.accessibilitySize)
        when {
            shown != null && EnergyWeekShown.phase(shown) == EnergyWeekShown.Phase.CONSENT_MISSING -> Page(maxWidth = 640.dp) {
                Text(words["energy.consentMissing"], style = ET.text, color = Gc.colors.ink)
                GcButton(words["energy.consentMissing.read"], { readConsent(energy, open) }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(WeekTags.CONSENT), kind = ActionKind.Primary, fill = true)
                Text(words["energy.consentMissing.kept"], style = ET.small, color = Gc.colors.ink2)
            }
            shown != null && EnergyWeekShown.phase(shown) == EnergyWeekShown.Phase.PAGE -> Page(maxWidth = 1100.dp, scroll = scroll) { WeekBody(store, shown, wide, columns, announced, period, failures, scroll, showing = onShow && flow == null) }
            status == WeekStatus.OLD -> Page(maxWidth = 640.dp) {
                Text(words["energy.week.old"], style = ET.text, color = Gc.colors.ink, modifier = Modifier.testTag(WeekTags.OLD))
            }
            status == WeekStatus.ERROR || shown != null -> {
                val retrying by store.retrying.collectAsState()
                Page(maxWidth = 640.dp) {
                    // a second failure in a row is a new node, so that the same line is heard again
                    key(failures) { Text(words["energy.error"], style = ET.text, color = Gc.colors.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
                    // the button stays while it asks again: a tap meanwhile does nothing (the store sends no second read)
                    GcButton(words["energy.retry"], { store.retry() }, Modifier.heightIn(min = 56.dp).testTag(WeekTags.RETRY), kind = ActionKind.Secondary, busy = retrying)
                }
            }
            else -> Page(maxWidth = 640.dp) { SkeletonPanels(words["energy.week.title"], listOf(88, 560, 520)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekBody(store: EnergyWeekStore, week: EnergyWeek, wide: Boolean, columns: Int, announced: String?, period: FocusRequester, failures: Int, scroll: ScrollState, showing: Boolean) {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    val seven = remember(week, lang) { EnergyWeekShown.seven(lang, week) }
    val twelve = remember(week, lang) { EnergyWeekShown.twelve(lang, week) }
    val busy by store.busy.collectAsState()
    val failed by store.stepFailed.collectAsState()
    var explainOpen by rememberSaveable { mutableStateOf(false) }
    val explainFocus = remember { ExplainFocus() }
    val hasExplain = seven.explain.isNotEmpty()
    // "Wat is dit?" goes while it has the focus: the focus goes to the period and the page does not move (the key is read before the row is taken away)
    val explainGone = !hasExplain && explainFocus.focused
    LaunchedEffect(explainGone) {
        if (explainGone) {
            explainFocus.focused = false
            // a page that is not on show moves no focus, and it is not kept for when the page comes back
            if (showing) focusWithoutScroll(period, scroll)
        }
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    fun widthOf(text: String, style: TextStyle): Dp = with(density) { measurer.measure(AnnotatedString(text), style, maxLines = 1, softWrap = false).size.width.toDp() }
    val periodNode: @Composable () -> Unit = {
        // the polite message of the new period lies over the heading, in no room of its own (a node in the column took 1 dp and a gap, and gave both back: the page jumped);
        // where the platform announces by itself the message is posted instead and no node is drawn
        Box {
            Text(
                EnergyWeekShown.periodOf(lang, week), style = ET.head, color = c.ink,
                modifier = Modifier.testTag(WeekTags.PERIOD).focusRequester(period).focusable().semantics { heading() },
            )
            if (announced != null && !Announce.native) Box(Modifier.size(1.dp).testTag(WeekTags.ANNOUNCE).semantics { liveRegion = LiveRegionMode.Polite; contentDescription = announced })
        }
    }
    val steps = EnergyWeekShown.stepsShown(week)
    if (wide && steps) {
        // the steps stand beside the period, 24 dp from it, in two places of equal width: a place whose button is gone stays empty and silent
        val icon = gcIconSize(20.dp)
        val place = maxOf(widthOf(words["energy.week.earlier"], ET.textStrong), widthOf(words["energy.week.later"], ET.textStrong)) + icon + 4.dp
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            periodNode()
            Spacer(Modifier.width(24.dp))
            Box(Modifier.width(place)) { if (week.earlier != null) StepButton(words["energy.week.earlier"], WeekTags.EARLIER, busy == WeekStep.EARLIER, left = true) { store.step(WeekStep.EARLIER) } }
            Box(Modifier.width(place)) { if (week.later != null) StepButton(words["energy.week.later"], WeekTags.LATER, busy == WeekStep.LATER, left = false) { store.step(WeekStep.LATER) } }
        }
    } else {
        periodNode()
        if (steps) {
            // two fixed places: "Eerder" left, "Later" right, so "Eerder" never moves away under a finger when "Later" comes
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (week.earlier != null) StepButton(words["energy.week.earlier"], WeekTags.EARLIER, busy == WeekStep.EARLIER, left = true) { store.step(WeekStep.EARLIER) }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (week.later != null) StepButton(words["energy.week.later"], WeekTags.LATER, busy == WeekStep.LATER, left = false) { store.step(WeekStep.LATER) }
                }
            }
        }
    }
    // the line and its button stay while a retry is under way and go when a read lands
    if (failed != null) Column(Modifier.padding(top = if (ax) Gc.spacing.s8 else 0.dp), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        key(failures) { Text(words["energy.error"], style = ET.text, color = c.ink, modifier = Modifier.testTag(WeekTags.STEP_ERROR).semantics { liveRegion = LiveRegionMode.Assertive }) }
        GcButton(words["energy.retry"], { store.retryStep() }, Modifier.heightIn(min = 56.dp).testTag(WeekTags.STEP_RETRY), kind = ActionKind.Secondary, busy = busy != null)
    }
    val nothing = seven.nothing
    if (nothing != null) Text(nothing, style = ET.text, color = c.ink, modifier = Modifier.testTag(WeekTags.NOTHING))
    else if (seven.chart || seven.own) Panel(Modifier.testTag(WeekTags.SEVEN)) {
        Heading(words["energy.week.days"], WeekTags.DAYS)
        Gap(12.dp)
        if (seven.chart) {
            Subheading(words["energy.week.measured"], WeekTags.MEASURED)
            Gap(if (ax) 12.dp else 8.dp)
            if (seven.key) KeyLine(EnergyWeekShown.glueKey(words["energy.week.key"]), words["energy.week.key"], dot = true, tag = WeekTags.KEY)
            if (seven.key && seven.limit != null) Gap(if (ax) 12.dp else 8.dp)
            seven.limit?.let { KeyLine(EnergyWeekShown.glueLimit(it), it, dot = false, tag = WeekTags.LIMIT) }
            Gap(12.dp)
            WeekChart(week, seven, wide)
        }
        if (seven.chart && seven.own) Hairline(Modifier.padding(vertical = 16.dp))
        if (seven.own) Column(Modifier.fillMaxWidth().testTag(WeekTags.OWN)) {
            Subheading(words["energy.week.own"], null)
            Gap(if (ax) 16.dp else 12.dp)
            if (wide) WeekTable(seven) else OwnList(seven)
        }
        if (hasExplain) {
            Hairline(Modifier.padding(top = 16.dp))
            WeekExplain(seven.explain, explainOpen, explainFocus) { explainOpen = !explainOpen }
        }
    }
    if (twelve != null) Panel(Modifier.testTag(WeekTags.TWELVE)) {
        Heading(words["energy.week.weeks"], WeekTags.WEEKS)
        Gap(12.dp)
        Text(twelve.period, style = ET.small, color = c.ink2)
        val paragraph = if (ax) 12.dp else 8.dp
        if (twelve.how) {
            Gap(paragraph)
            // what the picture is and what the thick line is: one paragraph
            Text(if (twelve.mean) words["energy.week.how"] + " " + words["energy.week.how.mean"] else words["energy.week.how"], style = ET.text, color = c.ink, modifier = Modifier.testTag(WeekTags.HOW))
        }
        if (twelve.small) {
            Gap(paragraph)
            Text(words["energy.week.small"], style = ET.text, color = c.ink, modifier = Modifier.testTag(WeekTags.SMALL))
        }
        twelve.few?.let {
            Gap(paragraph)
            Text(it, style = ET.text, color = c.ink, modifier = Modifier.testTag(WeekTags.FEW))
        }
        if (twelve.answers.isNotEmpty() || twelve.measured != null) {
            Hairline(Modifier.padding(vertical = 16.dp))
            Pictures(twelve, columns)
        }
    }
}

@Composable
private fun Gap(h: Dp) = Spacer(Modifier.height(h))

@Composable
private fun Heading(text: String, tag: String) {
    Text(text, style = ET.head, color = Gc.colors.ink, modifier = Modifier.testTag(tag).semantics { heading() })
}

@Composable
private fun Subheading(text: String, tag: String?) {
    Text(text, style = ET.smallStrong, color = Gc.colors.ink2, modifier = (if (tag != null) Modifier.testTag(tag) else Modifier).semantics { heading() })
}

/**
 * One step: the tapped button is `ink2` while it is under way, and is not disabled, so a screen reader's focus stays on it. No box and no side padding:
 * "Eerder" with its chevron on the left, "Later" with its chevron after it. The chevron hangs out by its own air, as the one of "Gisteren" does.
 */
@Composable
private fun StepButton(text: String, tag: String, busy: Boolean, left: Boolean, onClick: () -> Unit) {
    val c = Gc.colors
    val color = if (busy) c.ink2 else c.ink
    val icon = gcIconSize(20.dp)
    val air = icon * ((8f - 0.875f) / 24f)
    Row(
        // the whole button hangs out by the chevron's air (the sign and its word together), 2 dp between them
        Modifier.offset(x = if (left) -air else air).heightIn(min = 56.dp).testTag(tag).gcClickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (left) EnergyPathIcon(EnergyPaths.CHEVRON_LEFT, color, gcIconSize(20.dp))
        Text(text, style = ET.textStrong, color = color)
        if (!left) EnergyPathIcon(CHEVRON_RIGHT, color, icon)
    }
}

/** The key of the chart: a dot or a dashed line (28 dp wide, as the limit in the chart) beside the FIRST line of its words. */
@Composable
private fun KeyLine(text: String, spoken: String, dot: Boolean, tag: String) {
    val c = Gc.colors
    val line = with(LocalDensity.current) { ET.small.lineHeight.toDp() }
    Row(Modifier.fillMaxWidth().testTag(tag), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalAlignment = Alignment.Top) {
        Canvas(Modifier.width(28.dp).height(line)) {
            // a little above the middle of the line: the glyphs of a first line stand above its centre
            val y = size.height / 2 - 1.dp.toPx()
            if (dot) drawCircle(c.bb, 5.5.dp.toPx(), Offset(size.width / 2, y))
            else drawLine(c.ink2, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
        }
        // drawn with no-break spaces, spoken with plain ones
        Text(text, Modifier.weight(1f).spokenOnce(spoken), style = ET.small, color = c.ink2)
    }
}

/** What was filled in, day by day, oldest first, divided by a line (the phone's form, design 6c). Each day is one stop. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OwnList(seven: EnergyWeekShown.Seven) {
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    val days = seven.days.filter { it.own != null }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    fun widthOf(text: String, style: TextStyle): Dp = with(density) { measurer.measure(AnnotatedString(text), style, maxLines = 1, softWrap = false).size.width.toDp() }
    // the time is never broken: the room is the measured width of "00:00" in the style it is drawn in
    val timeW = widthOf("00:00", ET.text.tabular())
    val numberStyle = ET.text.tabular().copy(fontWeight = FontWeight(640))
    Column(Modifier.fillMaxWidth()) {
        days.forEachIndexed { n, d ->
            val own = d.own ?: return@forEachIndexed
            if (n > 0) Hairline(Modifier.padding(vertical = 16.dp))
            Column(
                Modifier.fillMaxWidth().testTag(WeekTags.OWN_DAY + d.index).spokenOnce("${d.weekdayLong} ${d.dayNumber}. ${own.spoken}") { heading() },
            ) {
                Text("${d.weekdayLong} ${d.dayNumber}", style = ET.textStrong, color = c.ink)
                if (own.moments.isNotEmpty()) Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(if (ax) 16.dp else 4.dp)) {
                    own.moments.forEach { m ->
                        if (ax) Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
                            // time first, then the icon; the name and its length under it
                            Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalAlignment = Alignment.CenterVertically) {
                                Text(m.time, style = ET.text.tabular(), color = c.ink, maxLines = 1, softWrap = false)
                                EnergyGlyphIcon(m.glyph, c.ink, gcIconSize(20.dp))
                            }
                            FitName(m.name, ET.text, c.ink, modifier = Modifier.fillMaxWidth())
                            m.duration?.let { Text(it, Modifier.fillMaxWidth(), style = ET.small, color = c.ink2) }
                        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            Text(m.time, Modifier.width(timeW), style = ET.text.tabular(), color = c.ink, maxLines = 1, softWrap = false)
                            EnergyGlyphIcon(m.glyph, c.ink, gcIconSize(20.dp))
                            // the name and its length stand on one line; the length goes under the name only when it does not fit
                            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.Bottom) {
                                FitName(m.name, ET.text, c.ink)
                                m.duration?.let { Text(it, style = ET.small, color = c.ink2) }
                            }
                        }
                    }
                }
                if (own.scores.isNotEmpty()) Box(Modifier.padding(top = if (ax) 16.dp else 8.dp)) { Scores(own.scores, ax, ::widthOf, numberStyle) }
                own.overText?.let { Text(it, Modifier.padding(top = if (ax) 16.dp else 8.dp), style = ET.text, color = c.ink) }
            }
        }
    }
}

/**
 * The scores of a day: three places by position (1.15, 1, 1: "Lichaam" is the widest), the empty rest at the end; a score that was not given leaves no
 * hole. When the widest does not fit its place, or at an accessibility size, they stand under each other with their numbers in one column.
 */
@Composable
private fun Scores(scores: List<EnergyWeekShown.ScoreLine>, ax: Boolean, widthOf: (String, TextStyle) -> Dp, numberStyle: TextStyle) {
    val c = Gc.colors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val total = maxWidth
        val sum = EnergyWeekShown.placeWeight(0) + EnergyWeekShown.placeWeight(1) + EnergyWeekShown.placeWeight(2)
        val beside = !ax && scores.withIndex().all { (i, s) ->
            val place = total * (EnergyWeekShown.placeWeight(i) / sum)
            EnergyWeekShown.scoresBeside((widthOf(s.name, ET.text) + 4.dp + widthOf(s.value.toString(), numberStyle)).value.toDouble(), place.value.toDouble())
        }
        if (beside) Row(Modifier.fillMaxWidth()) {
            scores.forEachIndexed { i, s ->
                Row(Modifier.weight(EnergyWeekShown.placeWeight(i)).testTag(WeekTags.SCORE + s.part.name), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(s.name, style = ET.text, color = c.ink, maxLines = 1, softWrap = false)
                    Text(s.value.toString(), style = numberStyle, color = c.ink, maxLines = 1, softWrap = false)
                }
            }
            repeat(3 - scores.size) { i -> Spacer(Modifier.weight(EnergyWeekShown.placeWeight(scores.size + i))) }
        } else {
            val numW = widthOf("100", numberStyle)
            // the numbers stand in one column right after the widest name, not at the far edge
            val nameW = scores.maxOf { widthOf(it.name, ET.text) }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                scores.forEach { s ->
                    Row(Modifier.fillMaxWidth().testTag(WeekTags.SCORE + s.part.name), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(s.name, Modifier.width(nameW), style = ET.text, color = c.ink)
                        Text(s.value.toString(), Modifier.width(numW), style = numberStyle, color = c.ink, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/** "Wat is dit?": the lines of the page's own, in order; open or closed stays over a step. */
@Composable
private fun WeekExplain(lines: List<String>, open: Boolean, focus: ExplainFocus, toggle: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    Column(Modifier.fillMaxWidth().testTag(WeekTags.EXPLAIN)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).onFocusChanged { focus.focused = it.hasFocus }
                .gcClickable(role = Role.Button, onClick = toggle).semantics { stateDescription = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"] },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(lang.energy["energy.explain"], style = ET.smallStrong, color = c.ink2, modifier = Modifier.weight(1f))
            EnergyPathIcon(if (open) "M6 14.5l6-6 6 6" else "M6 9.5l6 6 6-6", c.ink2, gcIconSize(20.dp))
        }
        if (open) Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            lines.forEach { Text(it, style = ET.small, color = c.ink2) }
        }
    }
}

/**
 * The small pictures. On a phone (and at an accessibility size): "Zelf ingevuld" with its pictures, a line, "Van je horloge" with its one. Wide: one list of
 * cells in rows of [columns], the two headings each inside the cell of their first picture, the pictures lined up at the bottom, all of one width.
 */
@Composable
private fun Pictures(twelve: EnergyWeekShown.Twelve, columns: Int) {
    val words = LocalLang.current.energy
    val ax = Gc.a11y.accessibilitySize
    val own = twelve.answers
    val measured = twelve.measured
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // the scale's labels follow the width of the panel's inside
        val label = EnergyWeekShown.pictureLabelSize(ET.small.fontSize.value.toDouble(), maxWidth.value.toDouble())
        val head = if (ax) 16.dp else 12.dp
        if (columns >= 2) {
            val cells: List<Pair<EnergyWeekShown.Picture, Pair<String, String>?>> = own.mapIndexed { i, p -> p to (if (i == 0) words["energy.week.own"] to WeekTags.HALF_OWN else null) } +
                listOfNotNull(measured?.let { it to (words["energy.week.measured"] to WeekTags.HALF_MEASURED) })
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                cells.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom) {
                        row.forEach { (p, heading) ->
                            Column(Modifier.weight(1f).then(if (heading != null) Modifier.testTag(heading.second) else Modifier)) {
                                if (heading != null) { Subheading(heading.first, null); Gap(head) }
                                WeekPicture(twelve, p, dates = true, label = label)
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        } else Column {
            if (own.isNotEmpty()) Column(Modifier.fillMaxWidth().testTag(WeekTags.HALF_OWN)) {
                Subheading(words["energy.week.own"], null)
                Gap(head)
                own.forEachIndexed { i, p ->
                    if (i > 0) Gap(20.dp)
                    WeekPicture(twelve, p, dates = i == own.lastIndex, label = label)
                }
            }
            if (own.isNotEmpty() && measured != null) Hairline(Modifier.padding(vertical = 16.dp))
            measured?.let { m ->
                Column(Modifier.fillMaxWidth().testTag(WeekTags.HALF_MEASURED)) {
                    Subheading(words["energy.week.measured"], null)
                    Gap(head)
                    WeekPicture(twelve, m, dates = true, label = label)
                }
            }
        }
    }
}

/**
 * One small picture (design 6e): a line at 100 and at 0 with its label centred on it, a grey dot for every day, the thick line at the mean of each block
 * with at least 5 days, its number under it, and the date of the block's first day. The drawing is hidden; the picture is one stop: its name, then its sentence.
 */
@Composable
private fun WeekPicture(twelve: EnergyWeekShown.Twelve, p: EnergyWeekShown.Picture, dates: Boolean, label: Double) {
    val lang = LocalLang.current
    val c = Gc.colors
    val color = if (p.series.key == WeekKey.LOWEST) c.bb else c.ink
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    fun widthOf(text: String, style: TextStyle): Dp = with(density) { measurer.measure(AnnotatedString(text), style, maxLines = 1, softWrap = false).size.width.toDp() }
    val key = p.series.key.name
    val labelStyle = ET.small.copy(fontSize = label.sp, lineHeight = (ET.small.lineHeight.value * label / ET.small.fontSize.value).sp)
    // the labels are right-aligned in a column of the width of "100" and 8 dp
    val axis = widthOf("100", labelStyle) + 8.dp
    // the line's own height as it is drawn, so that the middle of a label stands on its line at every size
    val lineH = with(density) { measurer.measure(AnnotatedString("100"), labelStyle, maxLines = 1, softWrap = false).size.height.toDp() }
    val plotH = 84.dp
    Column(Modifier.fillMaxWidth().testTag(WeekTags.PICTURE + key).spokenOnce(p.spoken) { heading() }) {
        Text(p.name, Modifier.testTag(WeekTags.NAME + key), style = ET.textStrong, color = c.ink)
        Gap(EnergyWeekShown.pictureTop(label).dp)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val blockW = (maxWidth - axis) / twelve.blocks.size.coerceAtLeast(1)
            // one size for all the dates: the labels' own, or smaller so that the widest of them fits its block
            val dateSize = EnergyWeekShown.dateSize(label, twelve.blocks.maxOfOrNull { widthOf(EnergyWeekShown.blockDate(lang, it), labelStyle).value.toDouble() } ?: 0.0, (blockW - 4.dp).value.toDouble())
            val dateStyle = ET.small.copy(fontSize = dateSize.sp)
            Column {
                Row(Modifier.fillMaxWidth().height(plotH)) {
                    Box(Modifier.width(axis).height(plotH)) {
                        Text("100", Modifier.width(axis - 8.dp).offset(y = -lineH / 2).testTag(WeekTags.PIC_TOP + key), style = labelStyle, color = c.ink2, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
                        Text("0", Modifier.width(axis - 8.dp).offset(y = plotH - lineH / 2).testTag(WeekTags.PIC_ZERO + key), style = labelStyle, color = c.ink2, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
                    }
                    Canvas(Modifier.weight(1f).height(plotH).testTag(WeekTags.PIC_PLOT + key)) { drawPicture(p.series, twelve, c.edge, color, c.hair) }
                }
                Row(Modifier.padding(start = axis + 2.dp, top = 6.dp).fillMaxWidth()) {
                    twelve.blocks.forEachIndexed { i, b ->
                        Column(Modifier.weight(1f)) {
                            // a block without an average keeps its date and has an empty place for the number, no dash
                            Text(p.series.averages.getOrNull(i)?.toString() ?: "", Modifier.testTag(WeekTags.PIC_AVG + key + i).heightIn(min = with(density) { ET.textStrong.lineHeight.toDp() }), style = ET.textStrong.tabular(), color = c.ink, maxLines = 1)
                            if (dates) Text(EnergyWeekShown.blockDate(lang, b), Modifier.testTag(WeekTags.PIC_DATE + key + i), style = dateStyle, color = c.ink2, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPicture(series: WeekSeries, twelve: EnergyWeekShown.Twelve, dotColor: androidx.compose.ui.graphics.Color, lineColor: androidx.compose.ui.graphics.Color, hair: androidx.compose.ui.graphics.Color) {
    val w = size.width
    val h = size.height
    val day = w / EnergyWeekShown.TWELVE_DAYS
    fun y(v: Int): Float = h * (100 - v.coerceIn(0, 100)) / 100f
    val line = 1.dp.toPx()
    // the scale: a hair line at 100 (the top) and at 0 (the bottom), each stroke inside the plot
    drawLine(hair, Offset(0f, line / 2), Offset(w, line / 2), line)
    drawLine(hair, Offset(0f, h - line / 2), Offset(w, h - line / 2), line)
    val blockW = w / 3
    drawLine(hair, Offset(blockW, 0f), Offset(blockW, h), line)
    drawLine(hair, Offset(2 * blockW, 0f), Offset(2 * blockW, h), line)
    series.days.forEach { d ->
        val i = EnergyWeekShown.dayIndex(twelve.from, d.date) ?: return@forEach
        drawCircle(dotColor, 2.5.dp.toPx(), Offset((i + 0.5f) * day, y(d.value)))
    }
    series.averages.forEachIndexed { b, avg ->
        if (avg != null) drawLine(lineColor, Offset(b * blockW + 2.dp.toPx(), y(avg)), Offset((b + 1) * blockW - 2.dp.toPx(), y(avg)), 4.dp.toPx())
    }
}
