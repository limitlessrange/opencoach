package dev.opencoach.mobile.ui.screens.food

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.Micros
import dev.opencoach.mobile.ui.LocalInitialDetail
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.components.DisclosureArrowAtFirstLine

// ADR 0041 section 8: vitamins and minerals. Every decision (which nutrients, order, wording, numbers, lower bound, states, which parts carry weight) is
// [Micros]; this file only draws what it returns. The bars are thinner than the kcal meter (4 dp, track surface2): a goal bar in the food tone, the
// salt (maximum) bar in neutral ink, and salt above its maximum is plain ink text, never red (a goal never alarms).

/** Test tags: the day section and its parts, the item block's toggle and rows (by the item's key). */
const val MICROS_DAY = "food.micros.day"
const val MICROS_DAY_NONE = "food.micros.day.none"
const val MICROS_DAY_COVERAGE = "food.micros.day.coverage"
const val MICROS_DAY_UNKNOWN = "food.micros.day.unknown"
const val MICROS_DAY_SOURCE = "food.micros.day.source"
const val MICROS_DAY_COLUMNS = "food.micros.day.columns"
fun microsDayRowTag(id: String) = "food.micros.day.row.$id"
fun microsItemToggleTag(key: String) = "food.micros.item.toggle.$key"
fun microsItemRowTag(key: String, id: String) = "food.micros.item.row.$key.$id"

/** From this width the Vitamines and Mineralen groups sit side by side (24 dp apart); narrower, or at an accessibility size, they stack. */
private val TWO_COLUMNS = 480.dp

/** The section of the Eten day: title, the states of ADR section 7, then the foot (what is unknown, where the values come from). */
@Composable
internal fun MicrosDaySection(view: Micros.DayView, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Column(modifier.fillMaxWidth().testTag(MICROS_DAY), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(view.title, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.semantics { heading() })
        view.none?.let { Foot(it, Modifier.testTag(MICROS_DAY_NONE)) }
        view.coverage?.let { Foot(it, Modifier.testTag(MICROS_DAY_COVERAGE)) }
        val vitamins = view.groups.firstOrNull { it.group == Micros.Group.VITAMINS }
        val minerals = view.groups.firstOrNull { it.group == Micros.Group.MINERALS }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= TWO_COLUMNS && !Gc.a11y.accessibilitySize && vitamins != null && minerals != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    view.groups.filter { it.group == Micros.Group.FIBRE }.forEach { MicroGroup(it) }
                    Row(Modifier.fillMaxWidth().testTag(MICROS_DAY_COLUMNS), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { MicroGroup(vitamins) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { MicroGroup(minerals) }
                    }
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { view.groups.forEach { MicroGroup(it) } }
        }
        view.unknownList?.let { Foot(it, Modifier.padding(top = 4.dp).testTag(MICROS_DAY_UNKNOWN)) }
        view.source?.let { Foot(it, Modifier.testTag(MICROS_DAY_SOURCE), soft = true) }
    }
}

@Composable
private fun MicroGroup(g: Micros.DayGroup) {
    val c = Gc.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        g.heading?.let { Text(it, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(top = 4.dp).semantics { heading() }) }
        g.rows.forEach { MicroDayRow(it) }
    }
}

/** [text] with the character ranges of [strong] (Micros.strongRanges) in the numbers' weight and ink, the rest as the style has it. */
internal fun weighted(text: String, strong: List<IntRange>, weight: SpanStyle): AnnotatedString = buildAnnotatedString {
    var at = 0
    strong.forEach { r ->
        append(text.substring(at, r.first))
        pushStyle(weight); append(text.substring(r.first, r.last + 1)); pop()
        at = r.last + 1
    }
    append(text.substring(at))
}

/** One nutrient: name and value on one line (stacked at an accessibility size), then the bar (drawn to the known value only) with its percent at its end. Read as one sentence. */
@Composable
private fun MicroDayRow(row: Micros.DayRow) {
    val c = Gc.colors
    val value = remember(row) { weighted(row.value, Micros.strongRanges(row.value, row.strong), SpanStyle(fontWeight = FontWeight(640), color = c.ink)) }
    Column(
        Modifier.fillMaxWidth().testTag(microsDayRowTag(row.id)).clearAndSetSemantics { contentDescription = row.spoken },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth()) {
            Text(row.name, style = Gc.type.subheadRegular, color = c.ink)
            Text(value, style = Gc.type.subheadRegular, color = c.ink2)
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(row.name, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Text(value, style = Gc.type.subheadRegular, color = c.ink2, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 220.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Bar(row.fraction, if (row.max) c.ink3 else c.food, Modifier.weight(1f))
            row.pct?.let { Text(it, style = Gc.type.footnote.copy(fontFeatureSettings = "tnum, lnum"), color = c.ink2, textAlign = TextAlign.End, modifier = Modifier.padding(start = 8.dp).widthIn(min = 44.dp)) }
        }
        row.detail?.let { Foot(it) }
    }
}

@Composable
private fun Bar(fraction: Float, fill: Color, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.height(4.dp).clearAndSetSemantics { }) {
        drawRoundRect(c.surface2, Offset.Zero, Size(size.width, size.height), CornerRadius(size.height / 2))
        val share = Micros.barShare(fraction)
        if (share > 0f) drawRoundRect(fill, Offset.Zero, Size(size.width * share, size.height), CornerRadius(size.height / 2))
    }
}

/**
 * The collapsed block of an estimate item, a logged entry or a fixed meal item (read-only: micros are never typed): one row
 * `food.micros.itemToggle` ("Vitamines en mineralen · 6 bekend", regular weight: it supports the item, it is not a heading) with a chevron icon,
 * spoken as a button with its expanded/collapsed state; opened it lists the known nutrients with their amount and percent of the reference. No row
 * at all when the item knows none. [key] makes the tags unique per item. Snapshots (`...!micros`) start it open.
 */
@Composable
internal fun MicrosItemBlock(micros: Map<String, Double>?, key: String, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val c = Gc.colors
    val label = Micros.itemToggle(micros, lang) ?: return
    val startOpen = LocalInitialDetail.current?.contains("!micros") == true
    var open by remember(key) { mutableStateOf(startOpen) }
    val reduced = Gc.motion.reduced
    val state = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"]
    Column(modifier.fillMaxWidth()) {
        dev.opencoach.mobile.ui.components.DisclosureRow(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).gcClickable(role = Role.Button) { open = !open }.clearAndSetSemantics {
                testTag = microsItemToggleTag(key)
                contentDescription = FoodText.plain(label)
                stateDescription = state
                role = Role.Button
                if (open) collapse { open = false; true } else expand { open = true; true }
            },
        ) {
            Foot(label, Modifier.weight(1f))
            DisclosureArrowAtFirstLine(open, Gc.type.footnote, size = 20.dp)
        }
        AnimatedVisibility(
            visible = open,
            enter = if (reduced) EnterTransition.None else expandVertically(tween(200, easing = LinearOutSlowInEasing)),
            exit = if (reduced) ExitTransition.None else shrinkVertically(tween(200, easing = LinearOutSlowInEasing)),
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Micros.itemRows(micros, lang).forEach { r ->
                    // only the quantities bold, "van max." regular like the day row (design review W1 A1)
                    val amount = remember(r) { weighted(r.amount, Micros.strongRanges(r.amount, r.strong), SpanStyle(fontWeight = FontWeight(640), color = c.ink)) }
                    Column(Modifier.fillMaxWidth().testTag(microsItemRowTag(key, r.id)).clearAndSetSemantics { contentDescription = r.spoken }) {
                        if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth()) {
                            Text(r.name, style = Gc.type.subheadRegular, color = c.ink)
                            Text(amount, style = Gc.type.subheadRegular, color = c.ink2)
                        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            Text(r.name, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f).padding(end = 8.dp))
                            Text(amount, style = Gc.type.subheadRegular, color = c.ink2, textAlign = TextAlign.End)
                        }
                        r.percent?.let { Foot(it) }
                    }
                }
            }
        }
    }
}
