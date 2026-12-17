package dev.opencoach.mobile.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.theme.Gc

// Design v4 building blocks (docs/design/v4/system.md §4–§7): the segmented track (one per question, tap = saved),
// the freshness button, the cairn pull-to-refresh, the door list and the set-apart ink verb.

/**
 * One segmented track per question (D1): 1 pt `edge` outline at rest, `hair` dividers, selected = ink fill + ✓ +
 * `surface` text. A radio group (§8); re-tapping the selected segment does nothing (D3). Labels wrap at AX sizes.
 */
@Composable
fun Track(
    options: List<String>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    a11yLabel: String,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
) {
    val c = Gc.colors
    val shape = Gc.shapes.control
    val wrap = Gc.a11y.accessibilitySize && options.size > 3
    val rows = if (wrap) options.indices.chunked((options.size + 1) / 2) else listOf(options.indices.toList())
    Column(
        modifier.fillMaxWidth().clip(shape).border(1.dp, c.edge, shape).background(c.surface)
            .selectableGroup().semantics { contentDescription = a11yLabel },
    ) {
        rows.forEachIndexed { r, row ->
            if (r > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
            Row(Modifier.fillMaxWidth().heightIn(min = height)) {
                row.forEachIndexed { k, i ->
                    if (k > 0) Box(Modifier.width(1.dp).heightIn(min = height).fillMaxHeight().background(c.hair))
                    val on = i == selected
                    val source = remember { MutableInteractionSource() }
                    val pressed by source.collectIsPressedAsState()
                    Box(
                        Modifier.weight(1f).heightIn(min = height).fillMaxHeight()
                            .background(if (on) c.ink else if (pressed) c.surface2 else c.surface)
                            .selectable(selected = on, interactionSource = source, indication = null, role = Role.RadioButton) {
                                if (!on) {
                                    Haptics.selection()
                                    onSelect(i)
                                }
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (on) "✓ ${options[i]}" else options[i],
                            style = if (on) Gc.type.subhead.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(640)) else Gc.type.subhead,
                            color = if (on) c.surface else c.ink,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/** The 15 pt 8-spoke ink spinner (D16) that replaces ↻ while a fetch runs; static under Reduce Motion. */
@Composable
fun Spinner(modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color? = null) {
    val ink = color ?: Gc.colors.ink
    val reduced = Gc.motion.reduced
    val angle = if (reduced) 0f else {
        val t = rememberInfiniteTransition()
        t.animateFloat(0f, 8f, infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Restart)).value
    }
    Canvas(modifier.size(15.dp).clearAndSetSemantics { }) {
        val step = angle.toInt()
        for (i in 0 until 8) {
            val alpha = 0.25f + 0.75f * (((i - step + 16) % 8) / 7f)
            rotate(i * 45f) {
                drawLine(ink.copy(alpha = alpha), Offset(size.width / 2, size.height * 0.12f), Offset(size.width / 2, size.height * 0.34f), 1.6.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

/** "Bijgewerkt 07:12 ↻" (D16): the one freshness readout, and a 44 pt button; while fetching ↻ becomes the spinner. */
@Composable
fun UpdatedButton(label: String, fetching: Boolean, onFetch: () -> Unit, modifier: Modifier = Modifier, lead: String? = null, failed: Boolean = false) {
    val c = Gc.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier.heightIn(min = 44.dp).clip(Gc.shapes.control).background(if (pressed) c.surface else c.bg)
            .pressable(source, enabled = !fetching, onClick = onFetch)
            // A failed fetch is said aloud once, when it appears (a polite live region); the label carries both the failure and the age.
            .semantics(mergeDescendants = true) { contentDescription = label; if (failed) liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The date (if any) and the readout wrap as one line of text; ↻ stays at its end (D16).
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                if (lead != null) {
                    pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight(600), color = c.ink))
                    append(lead)
                    pop()
                }
                // A line never starts with the dot: it stays with the word before it (the spoken label above keeps the plain text).
                append(dev.opencoach.mobile.text.StatusText.dotWithPrevious(label))
            },
            style = Gc.type.subheadRegular,
            color = c.ink2,
            modifier = Modifier.weight(1f, fill = false),
        )
        // A-S7: at least 16, so the sign grows with the text (a fixed 16 cut it in half at large text and lost it at the largest).
        Box(Modifier.padding(start = 6.dp).defaultMinSize(16.dp, 16.dp), contentAlignment = Alignment.Center) {
            if (fetching) Spinner() else Text("↻", style = Gc.type.subheadRegular, color = c.ink3)
        }
    }
}

/** A press target without a ripple: pressed state comes from [source] and is drawn as a token fill by the caller. */
fun Modifier.pressable(source: MutableInteractionSource, enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier =
    this.clickable(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick)

/**
 * Pull to refresh with the cairn that follows the finger (D16): stone 1 at 33 % of the threshold, 2 at 66 %, 3 at the
 * threshold with a light impact. While fetching the stacked cairn stays still beside "Ophalen…". Never loops. Under
 * Reduce Motion the full cairn appears at the threshold only.
 */
@Composable
fun CairnPullBox(
    refreshing: Boolean, onRefresh: () -> Unit, fetchingLabel: String, modifier: Modifier = Modifier,
    /** ADR 0033 D92: false = no pull and no cairn (without a Garmin there is nothing to fetch). */
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val state = rememberPullToRefreshState()
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        snapshotFlow { state.distanceFraction >= 1f }.collect { over ->
            if (over && !armed) Haptics.light()
            armed = over
        }
    }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = state,
        indicator = {
            val f = if (refreshing) 1f else state.distanceFraction
            if (f > 0.05f || refreshing) {
                CairnIndicator(f, refreshing, fetchingLabel, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
            }
        },
        content = content,
    )
}

/** The cairn stones in proportion to the pull (never animated by themselves). */
@Composable
fun CairnIndicator(fraction: Float, fetching: Boolean, label: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val reduced = Gc.motion.reduced
    val stones = when {
        fetching -> 3
        reduced -> if (fraction >= 1f) 3 else 0
        fraction >= 1f -> 3
        fraction >= 0.66f -> 2
        fraction >= 0.33f -> 1
        else -> 0
    }
    Row(modifier.clip(Gc.shapes.capsule).background(c.surface).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(22.dp, 20.dp).clearAndSetSemantics { }) {
            val w = size.width
            val h = size.height
            // Bottom stone widest; stones stack upwards, each a rounded slab.
            val slabs = listOf(Triple(0.92f, 0.30f, h * 0.70f), Triple(0.66f, 0.26f, h * 0.40f), Triple(0.40f, 0.24f, h * 0.12f))
            slabs.take(stones).forEach { (sw, sh, top) ->
                val ww = w * sw
                drawRoundRect(c.ink, Offset((w - ww) / 2, top), Size(ww, h * sh), androidx.compose.ui.geometry.CornerRadius(h * sh / 2))
            }
        }
        if (fetching) Text(label, style = Gc.type.footnote, color = c.ink3, modifier = Modifier.padding(start = 8.dp))
    }
}

/** One door of a door list (D9/D23): title 17/680 ink, preview 13 ink2, › ink3 in a fixed right column. Flat on `bg`. */
data class DoorItem(val title: String, val preview: String?, val action: String? = null, val onOpen: () -> Unit)

@Composable
fun DoorList(items: List<DoorItem>, modifier: Modifier = Modifier, onSurface: Boolean = false) {
    val c = Gc.colors
    val base = if (onSurface) c.surface else c.bg
    val pressedFill = if (onSurface) c.surface2 else c.surface
    Column(modifier.fillMaxWidth().then(if (onSurface) Modifier.clip(Gc.shapes.panel).background(c.surface) else Modifier)) {
        items.forEachIndexed { i, d ->
            if (i > 0 || !onSurface) Hairline(if (onSurface) Modifier.padding(horizontal = 16.dp) else Modifier)
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).background(if (pressed) pressedFill else base).pressable(source, onClick = d.onOpen)
                    .semantics(mergeDescendants = true) { }.padding(horizontal = if (onSurface) 16.dp else 0.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(d.title, style = Gc.type.takeaway, color = c.ink)
                    d.preview?.let { Text(it, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 2.dp)) }
                }
                Text("›", style = Gc.type.takeaway, color = c.ink3, modifier = Modifier.padding(start = 12.dp))
            }
        }
        if (!onSurface) Hairline()
    }
}

