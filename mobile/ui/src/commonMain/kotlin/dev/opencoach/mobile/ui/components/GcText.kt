package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.text.TileScale
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc

// Words and readouts (redesign R19): the lede, the inline result, the flat readout and the prompt card.

/**
 * The lede (v4 §3): the [head] in 760 · wdth 86, the [tail] in 440, one ink, a heading for screen readers. [tail] is appended as given
 * (pass its leading space). [narrow] = the phone size on every device (a narrow auth column). Display size: it stops growing at AX3.
 */
@Composable
fun GcLede(head: String, tail: String, modifier: Modifier = Modifier, narrow: Boolean = false) {
    Text(
        buildAnnotatedString {
            append(head)
            // v4 §3: the tail is 440 at wdth 100 in the same ink (no grey second half).
            withStyle((if (narrow) Gc.type.ledeNarrowTail else Gc.type.ledeTail).toSpanStyle()) { append(tail) }
        },
        style = (if (narrow) Gc.type.ledeNarrow else Gc.type.lede).copy(lineBreak = LineBreak.Heading),
        color = Gc.colors.ink,
        modifier = modifier.semantics { heading() },
    )
}

/**
 * One inline result (a saved line, an error, "Opnieuw"): a 3 pt ink rule and the message, a polite live region (announced, never a
 * toast). An optional [action] verb sits under it (Opnieuw, Aanpassen, Ongedaan maken): one slot for every follow-up. [rule] = false
 * draws the message alone (a field-level line).
 */
@Composable
fun ResultLine(
    text: String?,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    rule: Boolean = true,
    /** A follow-up of its own under the message (the food undo verb, D75), inside the rule. */
    extra: (@Composable () -> Unit)? = null,
) {
    val c = Gc.colors
    Row(modifier.padding(top = Gc.spacing.s8).then(if (rule) Modifier.height(IntrinsicSize.Min) else Modifier)) {
        if (rule) Box(Modifier.width(3.dp).fillMaxHeight().background(c.ink))
        Column(Modifier.padding(start = if (rule) Gc.spacing.s12 else 0.dp)) {
            if (text != null) Text(text, style = Gc.type.subhead, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (action != null && onAction != null) GcButton(action, onAction)
            extra?.invoke()
        }
    }
}

/** Test tag of a domain tile's chart slot (the meter of Eten, the mini of Gewicht). */
const val READOUT_CHART_TAG = "readout.chart"

/** Test tag of a domain tile's drawn shape (⬣ / ▼). */
const val TILE_MARK_TAG = "readout.mark"

/**
 * A flat readout that opens its page: [label] with a › on top, the [value] with its [unit] in the stat role (display size, as large as
 * `body` at most), one honest [line] under it and an optional [chart] slot. No box: two of them sit side by side (stacked at an accessibility size,
 * by the caller). The whole readout is one Button node spoken as "label, value unit, line".
 */
@Composable
fun Readout(
    label: String,
    value: String,
    unit: String?,
    line: String?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    chart: (@Composable () -> Unit)? = null,
    /** The screen-reader label when the parts alone are not enough (a "—" value is spoken as "not available"). */
    spoken: String? = null,
    /** A second footnote line under [line] (the food readout's carbs, D76); one part per line, so at AX5 each part has its own line. */
    line2: String? = null,
    /** [line2] is a sentence of its own that wraps, not a second short value: 4 above it, so it does not run on from [line]. */
    line2Apart: Boolean = false,
    /** Test tags of the two footnote lines (the fold test measures that the goal line stays). */
    lineTag: String? = null,
    line2Tag: String? = null,
    /**
     * v5 §5: a domain tile. The readout sits on the domain's `<m>-tint` (flat, radius 20, padding 14); the header row is the drawn shape, the
     * word and the chevron in the domain hue (15 pt, 700); numbers stay in `ink`, secondary text in `ink2`.
     */
    tile: TileDomain? = null,
    /** The fold's last step (v5 §7): the tile's vertical padding tightens (12 / 10 becomes 6 / 4). */
    dense: Boolean = false,
    /**
     * V5-2 §7, §15 ([TileScale]): the neighbour tile's own scale when the two sit side by side (both then draw the smaller one); null when
     * stacked (an accessibility size, or one tile alone), where the value is at 100 % and may wrap. [onScale] reports this tile's own scale.
     */
    neighbourScale: Float? = null,
    sideBySide: Boolean = false,
    onScale: (Float) -> Unit = {},
) {
    val c = Gc.colors
    // A tile's value stays on one line (v5 §7: the tile's padding narrows the column): while it wraps the numeral steps down by 8 %, never
    // below 70 %; a pair draws the smaller of the two; stacked (an accessibility size) it stays at 100 % and may wrap.
    var own by remember(value, unit) { mutableStateOf(1f) }
    // A new value starts at 100 % again and the pair is told so (else the parent keeps the old scale and both stay small).
    androidx.compose.runtime.LaunchedEffect(value, unit) { onScale(own) }
    val stepping = tile != null && sideBySide && !Gc.a11y.accessibilitySize
    val shrink = if (stepping) TileScale.displayed(own, neighbourScale) else 1f
    val stat = Gc.type.stat.let { s -> if (tile != null && shrink < 1f) s.copy(fontSize = s.fontSize * shrink, lineHeight = s.lineHeight * shrink) else s }
    val label0 = spoken ?: listOfNotNull(label, listOfNotNull(value, unit).joinToString(" "), line?.takeIf { it.isNotBlank() }, line2?.takeIf { it.isNotBlank() }).joinToString(", ")
    val hue = tile?.color(c)
    val base = if (tile != null) modifier.fillMaxWidth().fillMaxHeight().clip(Gc.shapes.panel).background(tile.tint(c)) else modifier.fillMaxWidth()
    Column(
        base.heightIn(min = 44.dp).gcClickable(role = Role.Button, shape = if (tile != null) Gc.shapes.panel else androidx.compose.ui.graphics.RectangleShape, onClick = onOpen).clearAndSetSemantics { contentDescription = label0; role = Role.Button }
            .then(if (tile != null) Modifier.padding(start = 14.dp, end = 14.dp, top = if (dense) 6.dp else 12.dp, bottom = if (dense) 4.dp else 10.dp) else Modifier),
    ) {
        if (tile == null) Hairline()
        Row(Modifier.padding(top = if (tile == null) Gc.spacing.s8 else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tile != null && hue != null) {
                // The shape follows the label's font size (0.7 x), so it grows with the label at AX5.
                val labelDp = with(androidx.compose.ui.platform.LocalDensity.current) { Gc.type.subhead.fontSize.toDp().value }
                TileMark(tile, hue, Modifier.padding(end = 6.dp).testTag(TILE_MARK_TAG), size = TileScale.markSize(labelDp).dp)
                BreakText(label, style = Gc.type.subhead.copy(fontWeight = FontWeight(700)), color = hue, modifier = Modifier.weight(1f), onTextLayout = probeLayout(label))
            } else BreakText(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.weight(1f), onTextLayout = probeLayout(label))
            Icon(GcIcons.ChevronRight, contentDescription = null, tint = hue ?: c.ink3, modifier = Modifier.size(gcIconSize(18.dp)))
        }
        Numeral(value, unit, stat, onTextLayout = if (stepping) ({ r ->
            val next = TileScale.ownAfter(own, shrink, r.lineCount > 1)
            if (next != own) { own = next; onScale(next) }
        }) else null)
        // A tile's ink2 sub-lines are capped at 0.7 of the value's size (the value, `stat`, stops at the size of `body`, the footnote at 44).
        val lineStyle = Gc.type.footnote.let { s ->
            if (tile == null) s else {
                val capped = TileScale.lineSize(s.fontSize.value, stat.fontSize.value, stacked = Gc.a11y.accessibilitySize)
                if (capped < s.fontSize.value) s.copy(fontSize = capped.sp, lineHeight = (s.lineHeight.value * capped / s.fontSize.value).sp) else s
            }
        }
        if (line != null) Text(line, style = lineStyle, color = c.ink2, modifier = if (lineTag != null) Modifier.testTag(lineTag) else Modifier, onTextLayout = probeLayout(line))
        if (line2 != null) Text(
            line2, style = lineStyle, color = c.ink2, onTextLayout = probeLayout(line2),
            modifier = Modifier.padding(top = if (line2Apart) Gc.spacing.s4 else 0.dp).then(if (line2Tag != null) Modifier.testTag(line2Tag) else Modifier),
        )
        // A tile (equal height with its neighbour): the chart sits on the tile's bottom edge, level with the other tile's last line (M1).
        if (chart != null) {
            if (tile != null) Spacer(Modifier.weight(1f))
            Box(Modifier.padding(top = Gc.spacing.s8).then(if (tile != null) Modifier.testTag(READOUT_CHART_TAG) else Modifier)) { chart() }
        }
        if (tile == null) Spacer(Modifier.height(Gc.spacing.s8))
    }
}

/**
 * A grouped box that asks for one thing: a [title] (heading) with an optional [progress] beside it ("3 van 5"; under it at an
 * accessibility size), a [body] and the one ink [action]; an optional plain [secondary] verb beside it (stacked at an accessibility
 * size). For the blocked key, the first-run steps and the week draft; the check-in is the prompt slot's other form.
 */
@Composable
fun PromptCard(
    title: String,
    body: String?,
    action: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    secondary: String? = null,
    onSecondary: (() -> Unit)? = null,
    progress: String? = null,
    /** D6 (ADR 0024 §4.1): Secondary while another ink action holds the screen (the verdict's pending "Nu ophalen"). */
    actionKind: ActionKind = ActionKind.Primary,
) {
    val c = Gc.colors
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = c.surface, tonalElevation = 0.dp, shadowElevation = 0.dp) {
        Column(Modifier.padding(Gc.spacing.panel), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Gc.spacing.s8)) {
            if (progress != null && !Gc.a11y.accessibilitySize) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink, modifier = Modifier.weight(1f).semantics { heading() })
                    Text(progress, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(start = Gc.spacing.s8, top = 2.dp))
                }
            } else {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink, modifier = Modifier.semantics { heading() })
                if (progress != null) Text(progress, style = Gc.type.footnote, color = c.ink2)
            }
            if (body != null) Text(body, style = MaterialTheme.typography.bodyLarge, color = c.ink2)
            if (secondary != null && onSecondary != null) {
                GcButtonRow(
                    primary = { m -> GcButton(action, onAction, m, kind = actionKind) },
                    secondary = { m -> GcButton(secondary, onSecondary, m) },
                    primaryTrailing = true,
                )
            } else {
                GcButton(action, onAction, kind = actionKind)
            }
        }
    }
}
