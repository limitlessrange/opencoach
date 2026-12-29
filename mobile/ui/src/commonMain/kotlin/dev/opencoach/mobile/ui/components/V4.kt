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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.inShape

// Design v4 building blocks (docs/design/v4/system.md §4–§7): the segmented track (one per question, tap = saved),
// the freshness button, the cairn pull-to-refresh, the door list and the set-apart ink verb.

/**
 * One segmented track per question (D1): 1 pt `edge` outline at rest, `hair` dividers, selected = ink fill + ✓ +
 * `surface` text. A radio group (§8); re-tapping the selected segment does nothing (D3). One answer a row at an accessibility size, and at
 * any size where the widest word does not fit its share of the width, as the web since #311: thirds cut "Overgeslagen" into syllables (#283).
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
    val chosen = Gc.type.subhead.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(640)).inShape()
    val other = Gc.type.subhead.inShape()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Every word in the chosen weight, so the form does not follow the choice.
    val (widths, line) = remember(options, chosen, density) {
        val words = options.map { o -> o.split(' ').map { measurer.measure(it, chosen, softWrap = false).size } }
        with(density) { words.map { o -> o.maxOf { it.width }.toDp() } to (words.maxOfOrNull { o -> o.maxOf { it.height } } ?: 0).toDp() }
    }
    val widest = widths.maxOrNull() ?: 0.dp
    val ax = Gc.a11y.accessibilitySize
    val tick = gcIconSize(WORD_TICK)
    BoxWithConstraints(modifier.fillMaxWidth()) {
    val share = (maxWidth - 1.dp * (options.size - 1)) / options.size.coerceAtLeast(1) - TRACK_PAD * 2
    val rows = if (ax || widest > share) options.indices.map { listOf(it) } else listOf(options.indices.toList())
    // At an accessibility size the words are at most `button`; where the widest does not fit its row with the check, all of them shrink by the same
    // share, so no answer is cut inside its word and the answers stay one size (#327: "Overgeslagen" at 40 broke into syllables on a narrow phone).
    // The one size for all answers is the text layer's own decision ([fittedTogether]: every word, the chosen style, the room beside the check).
    val chosenFit = fittedTogether(options.flatMap { it.split(' ') }, chosen, maxWidth - 2.dp - TRACK_PAD * 2 - tick - WORD_TICK_GAP)
    val otherFit = if (chosenFit === chosen) other else other.copy(fontSize = chosenFit.fontSize, lineHeight = if (other.lineHeight == androidx.compose.ui.unit.TextUnit.Unspecified) other.lineHeight else other.lineHeight * (chosenFit.fontSize.value / chosen.fontSize.value))
    // Beside each other a word may fit its share without the check ("Overgeslagen" on a phone): then its check stands above it, in room every
    // answer keeps, so choosing one never changes the track's height.
    val above = widths.map { rows.size == 1 && it + tick + WORD_TICK_GAP > share }
    val tall = if (above.any { it }) maxOf(height, tick + line + TRACK_PAD * 2) else height
    Column(
        Modifier.fillMaxWidth().clip(shape).border(1.dp, c.edge, shape).background(c.surface)
            .selectableGroup().semantics { contentDescription = a11yLabel },
    ) {
        rows.forEachIndexed { r, row ->
            if (r > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
            Row(Modifier.fillMaxWidth().heightIn(min = tall)) {
                row.forEachIndexed { k, i ->
                    if (k > 0) Box(Modifier.width(1.dp).heightIn(min = tall).fillMaxHeight().background(c.hair))
                    val on = i == selected
                    val source = remember { MutableInteractionSource() }
                    val pressed by source.collectIsPressedAsState()
                    Box(
                        Modifier.weight(1f).heightIn(min = tall).fillMaxHeight()
                            .background(if (on) c.ink else if (pressed) c.surface2 else c.surface)
                            .gcFocusRing(shape = shape, ring = if (on) c.surface else null)
                            .selectable(selected = on, interactionSource = source, indication = null, role = Role.RadioButton) {
                                if (!on) {
                                    Haptics.selection()
                                    onSelect(i)
                                }
                            }
                            .padding(horizontal = TRACK_PAD, vertical = if (above[i]) TRACK_PAD else 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TickedWord(options[i], on, if (on) chosenFit else otherFit, if (on) c.surface else c.ink, above[i], probeLayout("track:${options[i]}"))
                    }
                }
            }
        }
    }
    }
}

/** The air left and right of a [Track] answer's words. */
private val TRACK_PAD = 4.dp

/**
 * A [Spinner] beside a text that may wrap (#323, code review 2 and 5): at an accessibility size the spinner stands at the FIRST line of the text, not
 * beside the middle of it ([markAlignment] + [atFirstLine]); at the usual size the row is the centred one it always was. [style] is the text's own style.
 * [spinnerModifier] is for the spinner alone (a test tag).
 */
@Composable
internal fun SpinnerLine(
    style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier, gap: androidx.compose.ui.unit.Dp = 8.dp,
    spinnerModifier: Modifier = Modifier, spinnerColor: androidx.compose.ui.graphics.Color? = null, text: @Composable () -> Unit,
) {
    Row(modifier, verticalAlignment = markAlignment(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        Spinner(Modifier.atFirstLine(style, gcIconSize(15.dp)).then(spinnerModifier), spinnerColor)
        text()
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
    Canvas(modifier.size(gcIconSize(15.dp)).clearAndSetSemantics { }) {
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
    val words: @Composable RowScope.() -> Unit = {
        // The date (if any) and the readout wrap as one line of text; ↻ stays at its end (D16), at its first line at an accessibility size (14f).
        // #317: "Bijgewerkt 21:38" goes to the next line as one, but only where the pair fits a line (a no-break space in a pair that
        // is wider than the line would break inside a word).
        var line by remember { mutableIntStateOf(0) }
        val measurer = rememberTextMeasurer()
        val style = LocalTextStyle.current.merge(Gc.type.subheadRegular)
        val pairs = dev.opencoach.mobile.text.StatusText.timePairs(label)
        val whole = line > 0 && pairs.all { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width <= line }
        val probe = probeLayout(label)
        val larger = Gc.a11y.scale(dev.opencoach.mobile.ui.theme.TextStyleKey.Body) > 1f
        fun readout(rest: String) = androidx.compose.ui.text.buildAnnotatedString {
            if (lead != null) {
                pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight(600), color = c.ink))
                append(lead)
                pop()
            }
            // A line never starts with the dot: it stays with the word before it (the spoken label above keeps the plain text).
            append(dotsBound(rest, larger))
        }
        val plain = readout(label)
        val drawn = if (whole) readout(dev.opencoach.mobile.text.StatusText.keepTimes(label)) else plain
        Text(
            drawn,
            style = Gc.type.subheadRegular,
            color = c.ink2,
            // Only the drawn words are glued: the text node's own words stay as they were.
            modifier = Modifier.weight(1f, fill = false).then(if (drawn == plain) Modifier else Modifier.semantics { text = plain }).layout { measurable, constraints ->
                if (constraints.hasBoundedWidth) line = constraints.maxWidth
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
            onTextLayout = probe,
        )
        // A-S7: at least 16, so the sign grows with the text (a fixed 16 cut it in half at large text and lost it at the largest).
        // As high as one line of the readout at an accessibility size, so the sign (and the spinner) stand in the first line.
        val signHeight = if (Gc.a11y.accessibilitySize) with(LocalDensity.current) { style.lineHeight.toDp() } else 16.dp
        Box(Modifier.padding(start = 6.dp).defaultMinSize(16.dp, signHeight).testTag(UPDATED_SIGN_TAG), contentAlignment = Alignment.Center) {
            if (fetching) Spinner() else Text("↻", style = Gc.type.subheadRegular, color = c.ink3)
        }
    }
    Row(
        // The ring stands before the clip: the text starts at the edge, so the ring runs outside it.
        modifier.heightIn(min = 44.dp).gcFocusRing(enabled = !fetching).clip(Gc.shapes.control).background(if (pressed) c.surface else c.bg)
            .clickable(source, indication = null, enabled = !fetching, role = Role.Button, onClick = onFetch)
            // A failed fetch is said aloud once, when it appears (a polite live region); the label carries both the failure and the age.
            .spokenOnce(lead.orEmpty() + label) { if (failed) liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // At an accessibility size the words and the sign are a row of their own, top-aligned, in the middle of the button. Not at the usual
        // size: a second centring rounds again and moves the line by a pixel.
        if (Gc.a11y.accessibilitySize) Row(verticalAlignment = Alignment.Top, content = words) else words()
    }
}

internal const val UPDATED_SIGN_TAG = "updated.sign"

/** A press target without a ripple: pressed state comes from [source] and is drawn as a token fill by the caller; the focus ring is the shared one. */
@Composable
fun Modifier.pressable(source: MutableInteractionSource, enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier =
    this.gcClickable(role = role, enabled = enabled, interactionSource = source, onClick = onClick)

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
    Row(modifier.clip(dev.opencoach.mobile.ui.theme.lineCapsule(Gc.type.footnote, 6.dp, 32.dp)).background(c.surface).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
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
                Modifier.fillMaxWidth().heightIn(min = 56.dp).background(if (pressed) pressedFill else base)
                    // On its own surface the list is clipped to the panel: there the ring runs inside the row, not beside it.
                    .gcClickable(role = Role.Button, interactionSource = source, shape = if (onSurface) Gc.shapes.panel else RectangleShape, onClick = d.onOpen)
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

