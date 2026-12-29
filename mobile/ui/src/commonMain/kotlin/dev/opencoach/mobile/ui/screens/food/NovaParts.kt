package dev.opencoach.mobile.ui.screens.food

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.Micros
import dev.opencoach.mobile.text.Nova
import dev.opencoach.mobile.ui.LocalInitialDetail
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcFocusRing
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.rememberAxBreaks
import dev.opencoach.mobile.ui.components.spokenAs
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.components.DisclosureArrowAtFirstLine

// ADR 0042 section 8: the NOVA group. Every decision (which words, which state, the bar's fill, which item has a chip) is [Nova]; this file draws what it
// returns. Neutral for every group (N11): the bar is neutral ink on the track, the chip is plain text in a hairline pill, whatever the group; the estimate
// differs by its "±" text, never by colour.

/** Test tags: the day section and its parts, the explain disclosure, a row's chip (by the entry's id). */
const val NOVA_DAY = "food.nova.day"
const val NOVA_DAY_BAR = "food.nova.day.bar"
const val NOVA_DAY_BAR_FILL = "food.nova.day.bar.fill"
const val NOVA_DAY_TOGGLE = "food.nova.day.toggle"
const val NOVA_DAY_EXPLAIN = "food.nova.day.explain"
const val NOVA_DAY_SOURCE = "food.nova.day.source"
fun novaDayLineTag(index: Int) = "food.nova.day.line.$index"
fun novaChipTag(entryId: Long) = "food.nova.chip.$entryId"
fun novaExplainRowTag(explainTag: String, index: Int) = "$explainTag.row.$index"
fun entryRowTag(entryId: Long) = "food.entry.row.$entryId"

/** The section of the Eten day: title, the state's sentences (the first with the share's number in weight), the bar, then the foot (explain disclosure, source). */
@Composable
internal fun NovaDaySection(view: Nova.DayView, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Column(modifier.fillMaxWidth().testTag(NOVA_DAY), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(view.title, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.semantics { heading() })
        // N19: share line, bar (it sits under the number it draws), coverage line, explain, source.
        view.lines.forEachIndexed { i, line ->
            val tag = Modifier.testTag(novaDayLineTag(i))
            if (view.state == Nova.DayState.NONE) Foot(line, tag)
            else if (i == 0) {
                val text = remember(line, view.strong) { weighted(line, Micros.strongRanges(line, view.strong), SpanStyle(fontWeight = FontWeight(640), color = c.ink)) }
                Text(text, style = Gc.type.subheadRegular, color = c.ink2, modifier = tag)
                view.fraction?.let { NovaBar(it) }
            } else Foot(line, tag)
        }
        NovaExplain(Nova.Explain(view.explainToggle, view.explainIntro, view.explain), NOVA_DAY_TOGGLE, NOVA_DAY_EXPLAIN)
        Foot(view.source, Modifier.testTag(NOVA_DAY_SOURCE), soft = true)
    }
}

/** The one bar (micros look: 4 dp, track surface2) in neutral ink; read by nobody (the line says it). */
@Composable
private fun NovaBar(fraction: Float) {
    val c = Gc.colors
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.surface2).clearAndSetSemantics { testTag = NOVA_DAY_BAR }) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(c.ink3).testTag(NOVA_DAY_BAR_FILL))
    }
}

/** `food.nova.explainToggle` with a chevron icon, spoken as a button with its expanded or collapsed state (44 dp high); opened it says the four groups. Snapshots (`...!nova`) start it open. */
@Composable
internal fun NovaExplain(view: Nova.Explain, toggleTag: String, explainTag: String, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val c = Gc.colors
    val startOpen = LocalInitialDetail.current?.contains("!nova") == true
    var open by remember { mutableStateOf(startOpen) }
    val reduced = Gc.motion.reduced
    val state = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"]
    Column(modifier.fillMaxWidth()) {
        dev.opencoach.mobile.ui.components.DisclosureRow(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).gcClickable(role = Role.Button) { open = !open }.clearAndSetSemantics {
                testTag = toggleTag
                contentDescription = FoodText.plain(view.toggle)
                stateDescription = state
                role = Role.Button
                if (open) collapse { open = false; true } else expand { open = true; true }
            },
        ) {
            Text(view.toggle, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f).padding(end = 8.dp))
            DisclosureArrowAtFirstLine(open, Gc.type.subheadRegular, size = 20.dp)
        }
        AnimatedVisibility(
            visible = open,
            enter = if (reduced) EnterTransition.None else expandVertically(tween(200, easing = LinearOutSlowInEasing)),
            exit = if (reduced) ExitTransition.None else shrinkVertically(tween(200, easing = LinearOutSlowInEasing)),
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag(explainTag), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Foot(view.intro)
                view.groups.forEachIndexed { i, row -> ExplainRow(row, Modifier.testTag(novaExplainRowTag(explainTag, i))) }
            }
        }
    }
}

/** One group line of the explain text (N19): the part up to and including the colon in weight 640 ink ([Nova.explainLead]), breaking only at curated points at AX sizes; read as the dictionary string. */
@Composable
private fun ExplainRow(text: String, modifier: Modifier) {
    val c = Gc.colors
    val style = Gc.type.footnote
    val breaks = rememberAxBreaks(text, style)
    val shown = remember(breaks.shown, c.ink) {
        // The soft hyphens only sit inside words, so the first colon of the shown text is the colon of the row.
        val lead = Nova.explainLead(breaks.shown)
        weighted(breaks.shown, if (lead > 0) listOf(0 until lead) else emptyList(), SpanStyle(fontWeight = FontWeight(640), color = c.ink))
    }
    Text(shown, modifier.then(breaks.measure).spokenAs(text, breaks.shown), style = style, color = c.ink2)
}

/**
 * The note line of a day row: the note ("schatting · vet onbekend") and, at its end, the NOVA chip; they wrap as a flow (at accessibility sizes the chip
 * drops under the note). The row's accessible name is [dev.opencoach.mobile.text.EntryRow.spoken], which already holds the chip's sentence.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EntryNoteLine(
    note: String?, chip: Nova.Chip?, entryId: Long, modifier: Modifier = Modifier,
    /** The estimate confirm list tags its chip by the item's key and draws the note in ink2 (its foot lines). */
    chipTag: String = novaChipTag(entryId), noteColor: androidx.compose.ui.graphics.Color = Gc.colors.ink3,
) {
    val c = Gc.colors
    if (note == null && chip == null) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        note?.let { Text(it, style = Gc.type.footnote, color = noteColor) }
        chip?.let {
            Text(
                it.text, style = Gc.type.footnote, color = c.ink2,
                modifier = Modifier.testTag(chipTag).border(1.dp, c.hair, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}

// ---- ADR 0042 section 8: the chip on the estimate confirm list and the editors' control ----

fun novaEstimateChipTag(key: Int) = "food.nova.estimate.chip.$key"

/** Test tags of the editors' control, by scope (`entry.<id>` or `fixed.<key>`): the group, one option, the from line, the explain disclosure. */
fun novaEditTag(scope: String) = "food.nova.edit.$scope"
fun novaEditOptionTag(scope: String, group: Int?) = "food.nova.edit.$scope.option.${group ?: "unknown"}"
fun novaEditValueTag(scope: String) = "food.nova.edit.$scope.value"
fun novaEditLabelTag(scope: String, group: Int?) = "food.nova.edit.$scope.label.${group ?: "unknown"}"
fun novaEditMarkTag(scope: String, group: Int?) = "food.nova.edit.$scope.mark.${group ?: "unknown"}"
fun novaEditFromTag(scope: String) = "food.nova.edit.$scope.from"
fun novaEditToggleTag(scope: String) = "food.nova.edit.$scope.toggle"
fun novaEditExplainTag(scope: String) = "food.nova.edit.$scope.explain"

/**
 * The NOVA control of the entry editor and of each fixed meal item: the label, a single choice of five (a radio group: [selected] is announced, each option
 * 44 dp high, a pick keeps focus on its option), `food.nova.from.<source>` for the [stored] value, then the explain disclosure. Every decision (the options,
 * the from line, what a pick sends) is [Nova]. Neutral for every group (N11): the selected option differs by a filled mark in the selection accent and weight, the same for every group (no colour per group).
 */
@Composable
internal fun NovaControl(
    scope: String, selected: Int?, stored: dev.opencoach.mobile.api.NovaDto?, enabled: Boolean, onPick: (Int?) -> Unit,
    modifier: Modifier = Modifier, inset: androidx.compose.ui.unit.Dp = 16.dp,
    /** N20: a fixed meal item shows one disclosure row (label, chosen option, chevron) that opens the group; the explain text is then the page's, once. */
    disclosure: Boolean = false,
) {
    val lang = LocalLang.current
    val c = Gc.colors
    val label = Nova.fieldLabel(lang)
    val startOpen = LocalInitialDetail.current?.contains("!nova") == true
    var open by remember { mutableStateOf(startOpen) }
    Column(modifier.fillMaxWidth().testTag(novaEditTag(scope)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (disclosure) {
            val chosen = remember(lang, selected) { Nova.chosenOption(selected, lang) }
            val state = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"]
            dev.opencoach.mobile.ui.components.DisclosureRow(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).gcClickable(role = Role.Button, enabled = enabled) { open = !open }.padding(start = inset, end = 8.dp).clearAndSetSemantics {
                    testTag = novaEditToggleTag(scope)
                    contentDescription = "$label, ${chosen.spoken}"
                    stateDescription = state
                    role = Role.Button
                    if (open) collapse { open = false; true } else expand { open = true; true }
                },
            ) {
                // At an accessibility size the value goes under the label (beside it "Onbekend" got a few letters a line); else label left, value at the end.
                if (Gc.a11y.accessibilitySize) Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    Text(label, style = Gc.type.subhead, color = c.ink2)
                    BreakText(chosen.text, Modifier.testTag(novaEditValueTag(scope)), Gc.type.subheadRegular, c.ink)
                } else {
                    Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(end = 12.dp))
                    BreakText(chosen.text, Modifier.weight(1f).testTag(novaEditValueTag(scope)), Gc.type.subheadRegular, c.ink, TextAlign.End)
                }
                DisclosureArrowAtFirstLine(open, Gc.type.subhead, Modifier.padding(start = 8.dp), firstLineTop = 4.dp, size = 20.dp)
            }
        } else Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = inset).clearAndSetSemantics { })
        if (!disclosure || open) {
            NovaOptions(scope, selected, enabled, onPick, label, inset)
            Nova.fromLine(stored, lang)?.let { Foot(it, Modifier.padding(horizontal = inset).testTag(novaEditFromTag(scope)), soft = true) }
        }
        if (!disclosure) NovaExplain(Nova.explain(lang), novaEditToggleTag(scope), novaEditExplainTag(scope), Modifier.padding(horizontal = inset))
    }
}

/** The radio group: selected ring and dot in the selection accent (the same for every group, N11), unselected ring ink3; at AX sizes the mark sits at the first text line. */
@Composable
private fun NovaOptions(scope: String, selected: Int?, enabled: Boolean, onPick: (Int?) -> Unit, label: String, inset: androidx.compose.ui.unit.Dp) {
    val lang = LocalLang.current
    val c = Gc.colors
    val options = remember(lang) { Nova.options(lang) }
    val ax = Gc.a11y.accessibilitySize
    val density = androidx.compose.ui.platform.LocalDensity.current
    val style = Gc.type.subheadRegular
    // The mark is centred on the first line of the label (a label that wraps keeps it there): half of the drawn first line's height less the mark's own half.
    var lineHeight by remember { mutableStateOf(0f) }
    // The round grows with the text (14e): 20 with a dot of 10 at the usual size.
    val dot = dev.opencoach.mobile.ui.components.gcIconSize(10.dp)
    val markSize = dot * 2
    val markTop = with(density) { ((lineHeight.toDp() - markSize) / 2).coerceAtLeast(0.dp) }
    Column(Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = label }) {
        options.forEach { o ->
            val on = o.group == selected
            Row(
                // N23: disabled radios (a save in flight) draw at 0.6 opacity, the web's value.
                Modifier.fillMaxWidth().heightIn(min = 44.dp).alpha(if (enabled) 1f else 0.6f).gcFocusRing(enabled)
                    .selectable(selected = on, enabled = enabled, role = Role.RadioButton, onClick = { onPick(o.group) })
                    .padding(start = inset, end = 8.dp)
                    .semantics { contentDescription = o.spoken; testTag = novaEditOptionTag(scope, o.group) },
                verticalAlignment = if (ax) Alignment.Top else Alignment.CenterVertically,
            ) {
                val ring = if (on) c.accentText else c.ink3
                Box(Modifier.padding(top = if (ax) markTop + 4.dp else 0.dp).size(markSize).testTag(novaEditMarkTag(scope, o.group)).border(1.5.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
                    if (on) Box(Modifier.size(dot).background(c.accentText, CircleShape))
                }
                // The row's own sentence is spoken (`o.spoken`); the drawn label is below a node that clears, so it is not read a second time.
                Box(Modifier.weight(1f).padding(start = 12.dp, top = if (ax) 4.dp else 0.dp, bottom = if (ax) 4.dp else 0.dp).clearAndSetSemantics { }) {
                    BreakText(o.text, Modifier.testTag(novaEditLabelTag(scope, o.group)), style.copy(fontWeight = if (on) FontWeight(640) else FontWeight.Normal), c.ink, onTextLayout = { lineHeight = it.getLineBottom(0) - it.getLineTop(0) })
                }
            }
        }
    }
}
