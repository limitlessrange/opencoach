package dev.garmincoach.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import dev.garmincoach.mobile.text.SegmentLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.ui.icons.GcIcons
import dev.garmincoach.mobile.ui.theme.Gc

// The plain building blocks of design v2 (§6, §7): panels with hairlines, section headers, ink buttons, own segmented
// control, capsule chips. No Material Card/Button look; ripples replaced by a plain click (no elevation, no colour).

/** A clickable without Material's ripple colour (the v2 indication is the state change itself). */
@Composable
fun Modifier.gcClickable(role: Role = Role.Button, enabled: Boolean = true, interactionSource: MutableInteractionSource? = null, onClick: () -> Unit): Modifier {
    val own = remember { MutableInteractionSource() }
    return this.clickable(interactionSource ?: own, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** A grouped panel: surface, radius 14, padding 16, no shadow. */
@Composable
fun Panel(modifier: Modifier = Modifier, padding: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(Gc.shapes.panel).background(Gc.colors.surface).then(if (padding) Modifier.padding(Gc.spacing.panel) else Modifier),
        content = content,
    )
}

/** A 1 px hairline. */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    val hair = Gc.colors.hair
    Canvas(modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp)) { drawLine(hair, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), 1.dp.toPx()) }
}

/** "Laatste training ............ Alle ›": a section label outside a panel, with an optional link. */
@Composable
fun SectionHeader(title: String, link: String? = null, onLink: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = Gc.spacing.s4, bottom = Gc.spacing.s8), verticalAlignment = Alignment.CenterVertically) {
        BreakText(title, style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.weight(1f).semantics { heading() })
        if (link != null && onLink != null) {
            // The 44 pt touch target is centred on the text, so the link lines up with the label.
            Box(Modifier.heightIn(min = Gc.spacing.target).gcClickable(onClick = onLink).padding(start = Gc.spacing.s8), contentAlignment = Alignment.Center) {
                Text("$link ›", style = Gc.type.subhead, color = Gc.colors.ink)
            }
        }
    }
}

/** The large title (32 pt, left aligned) with its one-line subtitle and an optional trailing round button. */
@Composable
fun LargeTitle(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Gc.type.largeTitle, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
            if (subtitle != null) Text(subtitle, style = Gc.type.subheadRegular, color = Gc.colors.ink2)
        }
        trailing?.invoke()
    }
}

/**
 * The title of a page whose title the native bar owns under the SwiftUI shell (redesign R3: tab roots, Dagboek, Wat werkt):
 * there only the subtitle stays, and the trailing control (the old settings circle) goes, because the toolbar has it. Under
 * the Compose chrome (JVM snapshots, `-composeChrome`) it is the [LargeTitle] as before.
 */
@Composable
fun RootTitle(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    if (dev.garmincoach.mobile.ui.LocalNativeNav.current == null) LargeTitle(title, subtitle, trailing)
    else if (subtitle != null) Text(subtitle, style = Gc.type.subheadRegular, color = Gc.colors.ink2)
}

/** A 44 pt round icon button on `surface` (Instellingen in the corner on iPhone, §2). */
@Composable
fun RoundIconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Gc.colors.surface).gcClickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.size(22.dp)) }
}


/**
 * The own segmented control (§11, D72; V5-2 §15.2, §15.5): a `surface2` track (both modes), radius 10; the chosen segment is a `surface`
 * knob with a 1.5 pt `accent-text` ring and an ink 640 label (inner radius 7), never an ink fill. Each segment is as wide as its label,
 * a 44 pt hit cell at least (the knob keeps [minHeight]); labels that do not fit one row wrap to the next row ([SegmentLayout]), at AX
 * sizes to [wrapAt] per row (energy 3 + 2), never truncate.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Segmented(
    options: List<String>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    minHeight: androidx.compose.ui.unit.Dp = 44.dp,
    wrapAt: Int? = null,
    a11yLabel: String? = null,
    /** A 13 pt label with less padding: four long words in a narrow docked panel (food.md 4.2). */
    compact: Boolean = false,
    /** Wrap to [wrapAt] per row now (a narrow window), not only at accessibility sizes: a label never breaks inside a word. */
    forceWrap: Boolean = false,
    /** Hug the labels (the web's domain switcher): the control is as wide as its labels, never stretched across a wide column. */
    hug: Boolean = false,
) {
    val c = Gc.colors
    val sel = switchSelection(c)
    val ax = Gc.a11y.accessibilitySize
    val density = androidx.compose.ui.platform.LocalDensity.current
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val base = if (compact) Gc.type.footnote else Gc.type.subheadRegular
    // V5-2 §15.2: each segment is as wide as its one-line label (measured at the chosen weight 640, the wider) + 2 x 12 padding.
    // The compact control (food.md 4.2: four long words in a narrow panel) keeps its small padding so they stay on one row where they fit.
    val pad = if (compact) 4.dp else SEGMENT_PAD
    val needs = remember(options, base, density, pad) {
        val bold = base.copy(fontWeight = FontWeight(640))
        options.map { o -> with(density) { measurer.measure(o, bold, softWrap = false).size.width.toDp().value } + 2 * pad.value + 2f }
    }
    val hugMax = if (hug) SegmentLayout.hugWidth(needs, TrackInset.value, Float.MAX_VALUE).dp else androidx.compose.ui.unit.Dp.Infinity
    BoxWithConstraints(modifier.widthIn(max = hugMax).fillMaxWidth()) {
        val room = maxWidth.value - 2 * TrackInset.value
        // The labels in one row while they fit it, else the next row (never a break inside a word, never an ellipsis); an explicit
        // [wrapAt] still rules at accessibility sizes and under [forceWrap] (one a row for compact labels at AX).
        val rows = if (wrapAt != null && (forceWrap || ax)) options.indices.chunked(if (compact && ax) 1 else wrapAt) else SegmentLayout.rows(needs, room, 0f)
        Column(
            Modifier.fillMaxWidth().clip(Gc.shapes.control).background(sel.track).border(BorderStroke(1.dp, c.hair), Gc.shapes.control).padding(horizontal = TrackInset)
                .semantics { if (a11yLabel != null) contentDescription = a11yLabel },
        ) {
            rows.forEach { row ->
                val weights = SegmentLayout.weights(row.map { needs[it] }, room, 0f)
                Row(Modifier.fillMaxWidth()) {
                    row.forEachIndexed { k, i ->
                        val on = i == selected
                        // V5-2 §15.2, §15.5: the HIT area is a 44 pt cell at least (the whole cell is the radio button); the visible knob
                        // keeps [minHeight] and is drawn inset in it. Knob `surface` on a `surface2` track, a 1.5 pt `accent-text` ring + 640.
                        Box(
                            Modifier.weight(weights[k]).heightIn(min = maxOf(44.dp, minHeight + TrackInset * 2))
                                .gcClickable(role = Role.RadioButton) { onSelect(i) }.semantics { this.selected = on },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.fillMaxWidth().padding(horizontal = 2.dp).heightIn(min = minHeight).clip(KnobShape).background(if (on) sel.fill else sel.track)
                                    .then(if (on) Modifier.border(BorderStroke(SELECTED_RING, c.accentText), KnobShape) else Modifier)
                                    .padding(horizontal = pad - 2.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                // D72: 640 chosen, 440 unchosen at both sizes (compact is the 13 pt footnote).
                                BreakText(options[i], style = base.copy(fontWeight = FontWeight(if (on) 640 else 440)), color = if (on) c.ink else c.ink2, textAlign = TextAlign.Center, maxLines = if (compact && !ax) 1 else Int.MAX_VALUE)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A capsule chip; `dashed` for the dismissal chips ("Een dutje", "Iets anders"), `selected` = ink fill. */
@Composable
fun Chip(text: String, modifier: Modifier = Modifier, selected: Boolean = false, dashed: Boolean = false, onClick: () -> Unit) {
    val c = Gc.colors
    val shape = Gc.shapes.capsule
    val base = modifier.heightIn(min = 44.dp).clip(shape)
    val styled = when {
        selected -> base.background(c.ink)
        dashed -> base.drawDashedCapsule(c.hair)
        else -> base.border(BorderStroke(1.dp, c.hair), shape)
    }
    Box(
        styled.gcClickable(role = Role.Button, onClick = onClick).semantics { this.selected = selected }.padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { BreakText(text, style = Gc.type.subheadRegular, color = if (selected) c.surface else if (dashed) c.ink2 else c.ink) }
}

private fun Modifier.drawDashedCapsule(color: androidx.compose.ui.graphics.Color): Modifier = this.drawBehind {
    val r = size.height / 2
    val px = 1.dp.toPx()
    drawRoundRect(color, cornerRadius = CornerRadius(r, r), style = Stroke(width = px, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * px, 3 * px))))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) { content() }
}

/** A numeral with its unit: numerals in Archivo width 84 (tabular), the unit 0.52 em, weight 500, ink2 (§5). */
@Composable
fun Numeral(
    value: String, unit: String?, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier,
    onTextLayout: ((androidx.compose.ui.text.TextLayoutResult) -> Unit)? = null,
) {
    val c = Gc.colors
    val unitFamily = Gc.type.body.fontFamily
    Text(
        buildAnnotatedString {
            append(value)
            if (unit != null) {
                withStyle(SpanStyle(fontSize = style.fontSize * 0.52f, fontWeight = FontWeight.W500, color = c.ink2, fontFamily = unitFamily, fontFeatureSettings = null)) { append("${Char(0xA0)}$unit") }
            }
        },
        style = style,
        color = c.ink,
        modifier = modifier,
        onTextLayout = onTextLayout ?: {},
    )
}

/** Puts [content] in two columns on a regular window (weights left:right), one column otherwise. */
@Composable
fun TwoColumns(regular: Boolean, leftWeight: Float = 1f, rightWeight: Float = 1f, left: @Composable ColumnScope.() -> Unit, right: @Composable ColumnScope.() -> Unit) {
    if (regular) {
        Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s20)) {
            Column(Modifier.weight(leftWeight), content = left)
            Column(Modifier.weight(rightWeight), content = right)
        }
    } else {
        Column { left(); right() }
    }
}
