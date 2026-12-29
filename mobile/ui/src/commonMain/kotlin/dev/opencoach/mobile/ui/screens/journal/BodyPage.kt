package dev.opencoach.mobile.ui.screens.journal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.Home
import dev.opencoach.mobile.body.BodyMap
import dev.opencoach.mobile.body.BodyView
import dev.opencoach.mobile.body.ZoomRegion
import dev.opencoach.mobile.i18n.dagboek
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.BodyStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.SaverView
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.text.BodyParts
import dev.opencoach.mobile.text.CheckinCard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import dev.opencoach.mobile.text.MapSwatchSize
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.key
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.i18n.askTitle
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.text.BodyAsk
import dev.opencoach.mobile.ui.screens.today.CheckinStatusRow
import dev.opencoach.mobile.ui.screens.today.checkinLineText
import dev.opencoach.mobile.ui.screens.today.rememberRetryFocus
import kotlinx.coroutines.flow.MutableStateFlow
import dev.opencoach.mobile.text.DagboekText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcWeightPair
import dev.opencoach.mobile.ui.components.Chip
import dev.opencoach.mobile.ui.components.ChipFlow
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SectionHeader
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.SegmentStyle
import dev.opencoach.mobile.ui.components.Segmented
import dev.opencoach.mobile.ui.components.Severity
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.SeverityMark
import dev.opencoach.mobile.ui.components.TwoColumns
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of the body page's follow-up questions. */
object BodyTags {
    const val FOLLOW = "body.follow."
    /** The line under a question (`CheckinStatusRow`'s text node; ".row" its row, ".retry" its button), there from the start. */
    const val FOLLOW_LINE = "body.follow.line."
    const val ANSWERS = "body.follow.answers."
    const val LEGEND = "body.legend."
    /** The swatch of a key entry (`SWATCH + i`) and of a row of "Gemarkeerd" (`SWATCH + "list." + part`). */
    const val SWATCH = "body.swatch."
}

/** The swatch next to a word of [style]: 16 at the default size, 0.9 x its font size at large text (`MapSwatchSize`). */
@Composable
private fun swatchSize(style: androidx.compose.ui.text.TextStyle): androidx.compose.ui.unit.Dp =
    with(LocalDensity.current) { MapSwatchSize.dp(style.fontSize.toDp().value, Gc.a11y.accessibilitySize).dp }

internal val KINDS = listOf(BodyKind.PAIN, BodyKind.SORE, BodyKind.STIFF)
internal val SEVERITIES = listOf(BodySeverity.MILD, BodySeverity.MODERATE, BodySeverity.BAD)
private val ANSWERS = listOf(BodyAnswer.BETTER, BodyAnswer.SAME, BodyAnswer.WORSE, BodyAnswer.GONE)

/**
 * Lichaam (mock `body`): front + back figure with legend and "Plek toevoegen" (tap → zoom region → part → kind and
 * severity), today's follow-up questions, the marked spots, and what the body log shows. Data: GET /api/home `body`
 * and `painPatterns`; writes through /api/body/today (ADR 0009).
 */
@Composable
internal fun BodyPage(body: BodyStore, header: @Composable ColumnScope.() -> Unit, onOpen: (String) -> Unit, start: String? = null) {
    val state by body.home.state.collectAsState()
    LaunchedEffect(body) { body.home.reload() }
    // Redesign R7: under the SwiftUI shell a zoomed region is its own native page (`journal` arg `body:<key>[|<part>]`): the
    // whole-body page pushes it, its back is the native back. Under the Compose chrome the zoom stays a state of this page.
    val native = dev.opencoach.mobile.ui.LocalNativeNav.current
    val startZoom = start?.takeIf { it.isNotEmpty() && it != "add" }
    val isZoomPage = native != null && startZoom != null
    ScopedPage(state, header, onRetry = body.home::reload) { home ->
        val regular = LocalRegular.current
        var zoomKey by rememberSaveable { mutableStateOf(startZoom?.substringBefore('|')) }
        var selected by rememberSaveable { mutableStateOf(startZoom?.substringAfter('|', "")?.ifEmpty { null }) }
        val zoom = zoomKey?.let { BodyMap.zoomRegion(it) }
        val t = LocalLang.current.dagboek
        if (isZoomPage) dev.opencoach.mobile.ui.NativeTitle(zoom?.let { z -> t.zoomTitle(t.regions[z.region] ?: z.region, z.view == BodyView.FRONT) })
        fun select(part: String, view: BodyView?) {
            val key = BodyMap.zoomRegionFor(part, view)?.key
            if (native != null && !isZoomPage && key != null) native.navigate("journal", "body:$key|$part")
            else {
                selected = part
                zoomKey = key
            }
        }
        val onZoom: (ZoomRegion?) -> Unit = { region ->
            when {
                native != null && !isZoomPage && region != null -> native.navigate("journal", "body:${region.key}")
                native != null && isZoomPage && region == null -> native.back()
                else -> { zoomKey = region?.key; if (region == null) selected = null }
            }
        }
        BoxWithConstraints {
            val wide = regular && maxWidth >= 720.dp
            TwoColumns(
                wide,
                left = {
                    Block {
                        FigurePanel(home, zoom, selected, onZoom = onZoom, onPart = { selected = it }, startPicking = start == "add")
                    }
                    if (!wide) selected?.let { Block { Editor(body, home, it) { selected = null } } }
                },
                right = {
                    FollowUps(body, home)
                    Block { Marked(home) { part -> select(part, zoom?.view) } }
                    if (wide) selected?.let { Block { Editor(body, home, it) { selected = null } } }
                    Block { Patterns(home, onOpen) }
                },
            )
        }
    }
}

/** The marks on the map: every open part, plus a part rated today that is not open (yet). */
internal fun marks(home: Home): Map<String, BodySeverity> {
    val open = home.body.open.filter { it.severity != BodySeverity.UNKNOWN }.associate { it.part to it.severity }
    val today = home.body.today.mapNotNull { e -> e.severity?.takeIf { it != BodySeverity.UNKNOWN }?.let { e.part to it } }.toMap()
    return today + open
}

@Composable
private fun FigurePanel(home: Home, zoom: ZoomRegion?, selected: String?, onZoom: (ZoomRegion?) -> Unit, onPart: (String) -> Unit, startPicking: Boolean = false) {
    val lang = LocalLang.current
    val t = lang.dagboek
    val c = Gc.colors
    val marks = marks(home)
    var picking by remember { mutableStateOf(startPicking) }
    Panel {
        if (zoom == null) {
            // Side by side; stacked at accessibility sizes, where the captions would not fit next to each other.
            val stacked = Gc.a11y.accessibilitySize
            val figures: @Composable (Modifier) -> Unit = { m ->
                listOf(BodyView.FRONT, BodyView.BACK).forEach { view ->
                    Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
                        BodyFigure(
                            view, WholeBody, marks, null, t.figureA11y(view == BodyView.FRONT),
                            if (stacked) Modifier.fillMaxWidth().height(400.dp) else Modifier.fillMaxWidth().aspectRatio(BodyMap.VIEW_W / BodyMap.VIEW_H),
                        ) { x, y ->
                            BodyMap.nearest(view, x, y, slop = 10f)?.let { part -> onZoom(BodyMap.zoomRegionFor(part, view)) }
                        }
                        Text(if (view == BodyView.FRONT) t.front else t.back, style = Gc.type.footnoteStrong, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8))
                    }
                }
            }
            if (stacked) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s16)) { figures(Modifier.fillMaxWidth()) }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) { figures(Modifier.weight(1f)) }
            }
            Legend()
            GcButton(t.addSpot, { picking = !picking }, Modifier.padding(top = Gc.spacing.s12), kind = ActionKind.Secondary, fill = true)
            if (picking) {
                Text(t.pickRegion, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s12, bottom = Gc.spacing.s8))
                ChipFlow {
                    BodyMap.regions.forEach { r ->
                        val region = BodyMap.zoomRegions.firstOrNull { it.region == r && it.view == BodyView.FRONT } ?: BodyMap.zoomRegions.firstOrNull { it.region == r }
                        if (region != null) Chip(t.regions[r] ?: r) { picking = false; onZoom(region) }
                    }
                }
            }
        } else {
            Zoomed(zoom, marks, selected, onZoom, onPart)
        }
    }
}

/**
 * The severity legend: the three entries side by side (wrapping to the next row only between entries), at an accessibility size one entry a
 * row; a word never breaks inside itself ("er/ns/tig" at AX5, where the entries were measured one after the other and the last got the rest).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() {
    val lang = LocalLang.current
    val sev = lang.dict.home.severity
    val entries = listOf(BodySeverity.MILD, BodySeverity.MODERATE, BodySeverity.BAD)
    // Design v5 #79: the key shows what the map paints (a swatch, not the circle of the spot signs elsewhere).
    val size = swatchSize(Gc.type.footnote)
    val entry: @Composable (Int, BodySeverity) -> Unit = { i, s ->
        Row(Modifier.testTag(BodyTags.LEGEND + i), verticalAlignment = Alignment.CenterVertically) {
            MapSwatch(s, size, Modifier.testTag(BodyTags.SWATCH + i))
            Text(sev[s].orEmpty(), style = Gc.type.footnote, color = Gc.colors.ink, modifier = Modifier.padding(start = Gc.spacing.s8))
        }
    }
    if (Gc.a11y.accessibilitySize) {
        Column(Modifier.fillMaxWidth().padding(top = Gc.spacing.s12), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            entries.forEachIndexed { i, s -> entry(i, s) }
        }
    } else {
        FlowRow(
            Modifier.fillMaxWidth().padding(top = Gc.spacing.s12),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4),
        ) { entries.forEachIndexed { i, s -> entry(i, s) } }
    }
}

/**
 * A zoomed region: front/back switch, the figure and the part chips. [drawBack]: the drawn "‹ Hele lichaam" row; under the SwiftUI shell
 * the zoom is a pushed page whose bar has the title and the back (R7), but in the "Er doet iets pijn" sheet the zoom is a state of
 * the sheet's one page, so it draws its own way back to the region picker.
 */
@Composable
internal fun Zoomed(
    zoom: ZoomRegion,
    marks: Map<String, BodySeverity>,
    selected: String?,
    onZoom: (ZoomRegion?) -> Unit,
    onPart: (String) -> Unit,
    drawBack: Boolean = dev.opencoach.mobile.ui.LocalNativeNav.current == null,
) {
    val lang = LocalLang.current
    val t = lang.dagboek
    val c = Gc.colors
    val regionName = t.regions[zoom.region] ?: zoom.region
    if (drawBack) {
        val back: @Composable () -> Unit = {
            Box(Modifier.heightIn(min = Gc.spacing.target).gcClickable(role = Role.Button) { onZoom(null) }, contentAlignment = Alignment.CenterStart) {
                dev.opencoach.mobile.ui.components.BackText("‹ ${t.wholeBody}", style = Gc.type.subhead, color = c.ink)
            }
        }
        // At an accessibility size the way back and the title stand under each other on the left (#327): side by side both were a column of one word.
        if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth()) {
            back()
            Text(t.zoomTitle(regionName, zoom.view == BodyView.FRONT), style = Gc.type.footnoteStrong, color = c.ink2)
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            back()
            Text(t.zoomTitle(regionName, zoom.view == BodyView.FRONT), style = Gc.type.footnoteStrong, color = c.ink2, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
    }
    val other = BodyMap.zoomRegions.firstOrNull { it.region == zoom.region && it.view != zoom.view }
    if (other != null) {
        val views = listOf(BodyView.FRONT, BodyView.BACK)
        Segmented(
            listOf(t.front, t.back),
            views.indexOf(zoom.view),
            { i -> if (views[i] != zoom.view) onZoom(other) },
            modifier = Modifier.padding(vertical = Gc.spacing.s8),
        )
    }
    BodyFigure(
        zoom.view, zoom.box, marks, selected, t.zoomTitle(regionName, zoom.view == BodyView.FRONT),
        Modifier.fillMaxWidth().height(340.dp),
    ) { x, y -> BodyMap.nearest(zoom.view, x, y, slop = 3f, within = zoom.parts)?.let(onPart) }
    Text(t.zoomHint, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8, bottom = Gc.spacing.s8))
    ChipFlow {
        zoom.parts.forEach { id -> Chip(BodyParts.label(id, lang), selected = id == selected, role = Role.RadioButton) { onPart(id) } }
    }
}

/** Kind + severity for one part (mock "Rechterkuit aanpassen"); "Niet meer" removes today's rating. */
@Composable
private fun Editor(body: BodyStore, home: Home, part: String, onClose: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.dagboek
    val h = lang.dict.home
    val c = Gc.colors
    val open = home.body.open.firstOrNull { it.part == part }
    val rated = home.body.today.firstOrNull { it.part == part && it.kind != null }
    var kind by remember(part, home) { mutableStateOf(rated?.kind ?: open?.kind) }
    var severity by remember(part, home) { mutableStateOf(rated?.severity ?: open?.severity) }
    val error by body.action.error.collectAsState()
    val label = BodyParts.label(part, lang)
    SectionHeader(t.editTitle(label, open != null || rated != null))
    Panel {
        Text(t.kindLabel, style = Gc.type.footnoteStrong, color = c.ink2, modifier = Modifier.padding(bottom = 6.dp))
        Segmented(KINDS.map { cap(h.kind[it] ?: "") }, KINDS.indexOf(kind).takeIf { it >= 0 }, { kind = KINDS[it] }, a11yLabel = t.kindLabel)
        Text(t.severityLabel, style = Gc.type.footnoteStrong, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s16, bottom = 6.dp))
        Segmented(SEVERITIES.map { cap(h.severity[it] ?: "") }, SEVERITIES.indexOf(severity).takeIf { it >= 0 }, { severity = SEVERITIES[it] }, a11yLabel = t.severityLabel)
        val k = kind
        val s = severity
        GcButton(
            t.save, { if (k != null && s != null) body.rate(part, k, s, onClose) }, Modifier.padding(top = Gc.spacing.s16),
            kind = ActionKind.Primary, fill = true, enabled = k != null && s != null && k != BodyKind.UNKNOWN && s != BodySeverity.UNKNOWN,
        )
        // B6: two buttons by weight ("Verwijderen" | "Annuleren") stand one under the other at an accessibility size; one button keeps the full row.
        if (rated != null) GcWeightPair(
            start = { m -> GcButton(t.remove, { body.remove(part, onClose) }, m, kind = ActionKind.Secondary) },
            end = { m -> GcButton(t.cancel, onClose, m, kind = ActionKind.Secondary) },
            modifier = Modifier.padding(top = Gc.spacing.s8), gap = Gc.spacing.s8, verticalAlignment = Alignment.Top,
        ) else Row(Modifier.fillMaxWidth().padding(top = Gc.spacing.s8), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            GcButton(t.cancel, onClose, Modifier.weight(1f), kind = ActionKind.Secondary)
        }
        error?.let { Text(it.message(lang), style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8)) }
    }
}

private fun cap(s: String) = s.replaceFirstChar { it.uppercaseChar() }

/**
 * "Vergeleken met gisteren" (v5 section 13.5, "The body page"): one question per due spot and per held one ([BodyAsk]); one tap saves the
 * answer. A spot answered in this visit stays, with its word and the card's line, until the person leaves the page: [latched] lives as long
 * as this composition, so a new visit starts without it.
 */
@Composable
private fun ColumnScope.FollowUps(body: BodyStore, home: Home) {
    val lang = LocalLang.current
    // v5 section 13.5: the day's queue draws the question (a tap shows at once, a failed save shows its line with "Opnieuw"); without a
    // queue the page draws the served answer only. The newest status is served to the queue as the card does.
    val queue = body.queue
    var provisional = false
    if (queue != null) {
        val status by queue.status.collectAsState()
        (status as? LoadState.Data)?.value?.let { s ->
            remember(s) { queue.serve(s) }
            provisional = CheckinCard.provisional(s)
        }
    }
    // A visit of this page starts here: the refusal of the last visit is gone (v5 section 13.5, "Refused for good"). Before the view is
    // collected, so the first frame does not draw the old refusal.
    remember(queue) { queue?.endRefusals?.invoke() }
    val view by (queue?.view ?: remember { MutableStateFlow(SaverView.EMPTY) }).collectAsState()
    // The latch is state, written after composition (a plain list written during it is a side effect of a recomposition that may be dropped).
    val latched = remember { mutableStateListOf<String>() }
    val rows = BodyAsk.rows(latched.toList(), BodyAsk.due(home.body.followUps, home.date), view.heldKeys)
    SideEffect { if (latched.toList() != rows) { latched.clear(); latched.addAll(rows) } }
    if (rows.isEmpty()) return
    Block {
        SectionHeader(lang.v3.askTitle)
        Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            rows.forEach { part ->
                key(part) {
                    val answered = home.body.today.firstOrNull { it.part == part }?.answer
                    val selected = ANSWERS.indexOf(CheckinCard.pickedSpot(view, part, answered)).takeIf { it >= 0 }
                    val line = CheckinCard.pageSpotLine(view, part, provisional, hasAnswer = selected != null)
                    val failed = CheckinCard.failedSpot(view, part)
                    val track = remember { ClickFocus() }
                    val onRetryFocus = rememberRetryFocus(view, part, track)
                    Panel(Modifier.testTag(BodyTags.FOLLOW + part)) {
                        val q = DagboekText.followQuestion(part, lang)
                        Text(q, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink, modifier = Modifier.padding(bottom = Gc.spacing.s12))
                        // The call of the spot page's question (and the card's): the Answer control, one row at the default size and one whole answer a
                        // row with lines between them at an accessibility size.
                        GcSegmented(
                            ANSWERS.map { lang.dict.home.answer[it] ?: "" },
                            selected,
                            { body.answer(part, ANSWERS[it]) },
                            modifier = Modifier.testTag(BodyTags.ANSWERS + part).focusGroup(),
                            a11yLabel = q,
                            style = SegmentStyle.Answer,
                            compact = !Gc.a11y.accessibilitySize,
                            selectedFocus = track,
                        )
                        CheckinStatusRow(
                            checkinLineText(line, lang, ""), retrying = failed?.retrying == true,
                            onRetry = { queue?.retry?.invoke(part) }, onRetryFocus = onRetryFocus, more = null, tag = BodyTags.FOLLOW_LINE + part, done = false, reserve = CheckinCard.spotReserve(provisional),
                        )
                    }
                }
            }
        }
    }
}

/** "Gemarkeerd": severity mark, part, kind · severity · since, the trend word; tap = edit it on the map. */
@Composable
private fun Marked(home: Home, onSelect: (String) -> Unit) {
    val lang = LocalLang.current
    val t = lang.dagboek
    val c = Gc.colors
    val open = home.body.open.filter { it.kind != BodyKind.UNKNOWN && it.severity != BodySeverity.UNKNOWN }
    SectionHeader(t.markedTitle)
    Panel(padding = open.isEmpty()) {
        if (open.isEmpty()) {
            Text(t.markedNone, style = Gc.type.subheadRegular, color = c.ink2)
            return@Panel
        }
        open.forEachIndexed { i, p ->
            if (i > 0) Hairline()
            Row(
                Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).gcClickable(role = Role.Button) { onSelect(p.part) }.padding(Gc.spacing.panel),
                verticalAlignment = Alignment.Top,
            ) {
                // The swatch stands on the first line of the part's name, centred on it (the name wraps at large text).
                val swatch = swatchSize(Gc.type.takeaway)
                val firstLine = with(LocalDensity.current) { Gc.type.takeaway.lineHeight.toDp() }
                MapSwatch(p.severity, swatch, Modifier.padding(top = maxOf(0.dp, (firstLine - swatch) / 2)).testTag(BodyTags.SWATCH + "list." + p.part))
                Column(Modifier.weight(1f).padding(start = Gc.spacing.s12)) {
                    Text(BodyParts.label(p.part, lang), style = Gc.type.takeaway, color = c.ink)
                    Text(DagboekText.openMeta(p, home.date, lang), style = Gc.type.footnote, color = c.ink2)
                    p.trend?.let { tr -> lang.dict.home.answer[tr]?.let { Text(it.lowercase(), style = Gc.type.footnoteStrong.copy(fontWeight = FontWeight.W500), color = c.ink, modifier = Modifier.padding(top = 2.dp)) } }
                }
                Icon(GcIcons.ChevronRight, contentDescription = null, tint = c.ink2, modifier = Modifier.size(gcIconSize(18.dp)))
            }
        }
    }
}

/** "Wat je lichaamslog laat zien": flag notes, findings, the one progress line, and the footer (ADR 0009 §4). */
@Composable
private fun Patterns(home: Home, onOpen: (String) -> Unit) {
    val lang = LocalLang.current
    val t = lang.dagboek
    val c = Gc.colors
    val summary = DagboekText.patterns(home.painPatterns, home.body.open, lang)
    SectionHeader(t.patternsTitle)
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            summary.flags.forEach { Text(it, style = Gc.type.subhead, color = c.ink) }
            summary.rows.forEach { Text(it, style = Gc.type.subheadRegular, color = c.ink) }
            summary.progress?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink) }
            if (summary.empty && summary.flags.isEmpty()) Text(t.patternsEmpty, style = Gc.type.subheadRegular, color = c.ink)
            Text(t.footer, style = Gc.type.footnote, color = c.ink2)
        }
        Hairline(Modifier.padding(top = Gc.spacing.s12))
        dev.opencoach.mobile.ui.components.GcListItem(t.allPatterns, onClick = { onOpen("insights") })
    }
}
