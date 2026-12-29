package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import dev.opencoach.mobile.text.SegmentLayout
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
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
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
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.inShape

// The plain building blocks of design v2 (§6, §7): panels with hairlines, section headers, ink buttons, own segmented
// control, capsule chips. No Material Card/Button look; ripples replaced by a plain click (no elevation, no colour).

/** True on a part whose focus ring is drawn (keyboard focus only, #217); a test reads it, a picture cannot show a focus. */
internal val GcFocusRing = SemanticsPropertyKey<Boolean>("gc.focusRing")
private var SemanticsPropertyReceiver.gcFocusRing by GcFocusRing

/** False where a section draws the rings of its own controls (the history section of Gewicht, D98 R2): `gcClickable` then draws none. */
internal val LocalGcFocusRing = staticCompositionLocalOf { true }

/** Where a panel sits: [Panel], a grouped `GcListSection` and a clipping list fill it with `onPlaced`; a plain holder, no state, so no recomposition. */
internal class GcPanelBounds { var coords: LayoutCoordinates? = null }

/**
 * The panel a part sits in, or null (a plain section, no panel). A part without a shape of its own draws its ring by where it sits in the panel
 * ([ringBox]): a full-width row 4 pt inside, anything else 4 pt outside to the left and right, and the box never leaves the panel, so the
 * panel's own corners (20 pt) never cut it.
 */
internal val LocalGcPanel = androidx.compose.runtime.compositionLocalOf<GcPanelBounds?> { null }

/** The ring's corner radius (stroke centre, design ruling for #217). */
internal val RingRadius = 12.dp

/** The gap between a ring and the part's bounds (inside for a full-width row in a panel, outside to the left and right otherwise). */
internal val RingMargin = 4.dp

/** The gap between the edge of a filled part and its ring (the ring then covers 2 to 4 dp from the edge). */
internal val FilledRingGap = 2.dp

/** The stroke of the focus ring (2 pt). */
internal val FocusRingWidth = 2.dp

/**
 * The outer box of the ring in the part's own coordinates, in px: [left], [top], [right], [bottom] (before the stroke is taken in).
 * No panel: [margin] outside to the left and right, [edge] inside above and below. In a panel ([box] = the part's place in the panel):
 * a full-width row (edge to edge) is [margin] inside on all four sides; any other part is [margin] outside left and right, but never
 * nearer than [margin] to the panel's edge, and [edge] inside above and below (the first row of a list is cut 1 pt at its top by the
 * list's hidden hairline, the next row's hairline covers 1 pt at the bottom: the stroke stays whole, designer S1).
 */
internal fun ringBox(
    width: Float, height: Float, margin: Float, box: androidx.compose.ui.geometry.Rect?, panelWidth: Float, panelHeight: Float, edge: Float = 0f,
): FloatArray {
    if (box == null) return floatArrayOf(-margin, edge, width + margin, height - edge)
    val full = box.left <= 1f && box.right >= panelWidth - 1f
    if (full) return floatArrayOf(margin, margin, width - margin, height - margin)
    return floatArrayOf(
        maxOf(-margin, margin - box.left), maxOf(edge, margin - box.top),
        minOf(width + margin, panelWidth - margin - box.left), minOf(height - edge, panelHeight - margin - box.top),
    )
}

/**
 * A clickable without Material's ripple colour (the v2 indication is the state change itself). [role] has no default: the compiler asks at
 * every place what the part is (Button: does something, opens or goes back; RadioButton + `selected`: one choice of several; Tab; Checkbox
 * or Switch with a toggle state; #293). With a keyboard, focus draws a 2 pt ring over the content; a touch or VoiceOver focus draws nothing (#217).
 * A part with a visible edge or fill passes its [shape] (the clip it has): the ring runs inside that edge. A part without one (a row, a text
 * button, a link) gets the ring by where it sits ([ringBox]): radius 12, 4 pt outside left and right (2 pt clear of the text), a full-width
 * row in a [Panel] or a grouped section 4 pt inside. [ring] null = `accentText` at the edge; a given colour marks a
 * filled part: its label colour (`accentText` on the fill is 1.0 to 2.5, 3 is the least), and the ring stands 2 dp inside the edge.
 */
@Composable
fun Modifier.gcClickable(
    role: Role, enabled: Boolean = true, interactionSource: MutableInteractionSource? = null, shape: Shape = RectangleShape,
    ring: androidx.compose.ui.graphics.Color? = null, onClick: () -> Unit,
): Modifier {
    val own = remember { MutableInteractionSource() }
    // The pressed state of a row (v4 decisions D11: `surface2` on `surface`, `surface` on `bg`), drawn at once. A part with a shape or a ring
    // colour is a filled part, and a caller with its own [interactionSource] draws its own.
    val fill = if (interactionSource == null && shape === RectangleShape && ring == null && LocalGcPressFill.current) {
        if (LocalGcPanel.current != null) Gc.colors.surface2 else Gc.colors.surface
    } else null
    val pressed = own.collectIsPressedAsState()
    return this.gcFocusRing(enabled, shape, ring)
        .then(if (fill != null) Modifier.drawBehind { if (pressed.value) drawRect(fill) } else Modifier)
        .clickable(interactionSource ?: own, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** False where a row draws no pressed fill: the hero (V5-3 design: its controls have no pressed state). */
internal val LocalGcPressFill = androidx.compose.runtime.compositionLocalOf { true }

/** How far a capsule button goes in while the finger is down (v4 decisions: capsule buttons scale 0.97). */
internal const val PRESSED_SCALE = 0.97f

/** On a capsule button, with the [source] of its click: 0.97 while the finger is down, nothing under Reduce Motion. */
@Composable
internal fun Modifier.pressScale(source: androidx.compose.foundation.interaction.InteractionSource): Modifier {
    val pressed = source.collectIsPressedAsState()
    if (Gc.motion.reduced) return this
    return graphicsLayer { if (pressed.value) { scaleX = PRESSED_SCALE; scaleY = PRESSED_SCALE } }
}

/**
 * The keyboard focus ring of a part that has its own click (#295): a `toggleable`, a `selectable`, a Material button. It stands directly
 * before that click in the chain; [shape] and [ring] as in [gcClickable], which draws the same ring.
 *
 * [material]: the part is a Material component. Material lays its touch target (44 pt, 56 with large text) around the part, inside the
 * modifier it is given, so a ring there would run round the target and not round the button. The target is then laid here, outside the ring,
 * and the component stands in [WithoutMaterialTarget].
 */
@Composable
internal fun Modifier.gcFocusRing(
    enabled: Boolean = true, shape: Shape = RectangleShape, ring: androidx.compose.ui.graphics.Color? = null, material: Boolean = false,
): Modifier {
    val accentText = Gc.colors.accentText
    val target = if (material) LocalMinimumInteractiveComponentSize.current else Dp.Unspecified
    // Focus is read with `onFocusChanged` (as BurnedEaten does), one plain state per part, no collector or effect.
    var focused by remember { mutableStateOf(false) }
    val input = LocalInputModeManager.current
    val allowed = LocalGcFocusRing.current
    val panel = LocalGcPanel.current
    val place = remember { GcPanelBounds() }
    // Read in the draw and semantics lambdas, not here: a focus change redraws, it does not recompose the caller.
    // A disabled part has no focus of its own: with a focusable child in it, the focus event is the child's (not the part's), no ring.
    val shown = { allowed && enabled && focused && input.inputMode == InputMode.Keyboard }
    return this.semantics { if (shown()) gcFocusRing = true }
        .onFocusChanged { focused = it.isFocused }
        .then(if (target.isSpecified) Modifier.touchTarget(target) else Modifier)
        .onPlaced { place.coords = it }
        .drawWithContent {
            drawContent()
            if (shown()) {
                val width = FocusRingWidth.toPx()
                if (shape !== RectangleShape) {
                    // A filled part (a colour is given): the ring stands 2 dp clear of the edge, so the fill shows on both sides of it and it does
                    // not blend into the page behind the part (designer M1: capsule 1.00 against the dark page).
                    val gap = if (ring == null) 0f else FilledRingGap.toPx()
                    inset(gap + width / 2) { drawOutline(shape.createOutline(this.size, layoutDirection, this), ring ?: accentText, style = Stroke(width)) }
                } else {
                    val mine = place.coords?.takeIf { it.isAttached }
                    val around = panel?.coords?.takeIf { it.isAttached }
                    // The part's place in the panel (the app has no right-to-left layout).
                    val box = if (mine != null && around != null) around.localBoundingBoxOf(mine, clipBounds = false) else null
                    val r = ringBox(size.width, size.height, RingMargin.toPx(), box, around?.size?.width?.toFloat() ?: 0f, around?.size?.height?.toFloat() ?: 0f, edge = 1.dp.toPx())
                    val radius = RingRadius.toPx()
                    drawRoundRect(
                        ring ?: accentText, topLeft = Offset(r[0] + width / 2, r[1] + width / 2), size = Size(r[2] - r[0] - width, r[3] - r[1] - width),
                        cornerRadius = CornerRadius(radius, radius), style = Stroke(width),
                    )
                }
            }
        }
}

/** At least [size] of room in both directions with the part in the middle: Material's `minimumInteractiveComponentSize`. */
private fun Modifier.touchTarget(size: Dp): Modifier = layout { measurable, constraints ->
    val part = measurable.measure(constraints)
    val least = size.roundToPx()
    val width = maxOf(part.width, least)
    val height = maxOf(part.height, least)
    layout(width, height) { part.place((width - part.width) / 2, (height - part.height) / 2) }
}

/** The place of a Material component whose modifier holds `gcFocusRing(material = true)`: the target is already laid there. */
@Composable
internal fun WithoutMaterialTarget(content: @Composable () -> Unit) =
    androidx.compose.runtime.CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified, content = content)

/**
 * A text that starts with or holds a drawn check mark says its words without it (#293): the screen reader gets [shown] through
 * `withoutTick`. [extra] sets more semantics (a live region). A text without a mark is left as it is.
 */
fun Modifier.spokenWithoutTick(shown: String, extra: SemanticsPropertyReceiver.() -> Unit = {}): Modifier {
    val spoken = dev.opencoach.mobile.text.withoutTick(shown)
    return if (spoken == shown) semantics(properties = extra) else clearAndSetSemantics { text = AnnotatedString(spoken); extra() }
}

/**
 * One spoken sentence for a whole part (#83): [label] is all a screen reader says, the words drawn under it leave the spoken tree. On iOS
 * Compose reads a merged node's own description and then the text of each node under it, so `semantics(mergeDescendants = true)
 * { contentDescription = … }` over drawn words is read twice ("Gereedheid 82, Gereedheid 82"). Put it after `gcClickable` and `testTag`: it
 * clears what stands after it in the chain. [label] holds every word the part shows, and nothing under it is a stop of its own (a button, a
 * field). [extra] sets more semantics (selected, a live region).
 */
fun Modifier.spokenOnce(label: String, extra: SemanticsPropertyReceiver.() -> Unit = {}): Modifier =
    clearAndSetSemantics { contentDescription = label; extra() }

/**
 * One text that is only drawn: a number, a period or a key inside a chart whose sentence or rows say it already (#304). For the text itself,
 * never for a part with texts in it: on iOS it hides the node it stands on and nothing under it (there: `clearAndSetSemantics { }`).
 */
fun Modifier.drawnOnly(): Modifier = semantics { hideFromAccessibility() }

/** A grouped panel: surface, radius 14, padding 16, no shadow. */
@Composable
fun Panel(modifier: Modifier = Modifier, padding: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val place = remember { GcPanelBounds() }
    androidx.compose.runtime.CompositionLocalProvider(LocalGcPanel provides place) {
        Column(
            modifier.fillMaxWidth().onPlaced { place.coords = it }.clip(Gc.shapes.panel).background(Gc.colors.surface).then(if (padding) Modifier.padding(Gc.spacing.panel) else Modifier),
            content = content,
        )
    }
}

/** A 1 px hairline. */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    val hair = Gc.colors.hair
    Canvas(modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp)) { drawLine(hair, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), 1.dp.toPx()) }
}

/** "Laatste training ............ Alle ›": a section label outside a panel, with an optional link. */
@Composable
fun SectionHeader(title: String, link: String? = null, onLink: (() -> Unit)? = null, sub: String? = null) {
    // #201.3: a note beside the title, after a dot, as the week list's head has it; at an accessibility size it stands under the title.
    val dots = rememberDotParts(if (sub == null) title else dotsBound("$title · $sub"))
    // At an accessibility size the link goes under the title, on its left edge: beside it the title stood in a column of one word ("Alle 8 ›", #323).
    if (link != null && onLink != null && Gc.a11y.accessibilitySize) {
        Column(Modifier.fillMaxWidth().padding(top = Gc.spacing.s4, bottom = Gc.spacing.s8)) {
            BreakText(dots.shown, style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.semantics { heading() }.then(dots.spoken))
            Box(Modifier.heightIn(min = Gc.spacing.target).gcClickable(role = Role.Button, onClick = onLink), contentAlignment = Alignment.CenterStart) {
                Text("$link ›", style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.accentText)
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(top = Gc.spacing.s4, bottom = Gc.spacing.s8), verticalAlignment = Alignment.CenterVertically) {
        BreakText(dots.shown, style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.weight(1f).semantics { heading() }.then(dots.spoken))
        if (link != null && onLink != null) {
            // The 44 pt touch target is centred on the text, so the link lines up with the label.
            Box(Modifier.heightIn(min = Gc.spacing.target).gcClickable(role = Role.Button, onClick = onLink).padding(start = Gc.spacing.s8), contentAlignment = Alignment.Center) {
                Text("$link ›", style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.accentText)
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
    if (dev.opencoach.mobile.ui.LocalNativeNav.current == null) LargeTitle(title, subtitle, trailing)
    else if (subtitle != null) Text(subtitle, style = Gc.type.subheadRegular, color = Gc.colors.ink2)
}

/** A 44 pt round icon button on `surface` (Instellingen in the corner on iPhone, §2). */
@Composable
fun RoundIconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Gc.colors.surface).gcClickable(role = Role.Button, shape = CircleShape, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.size(22.dp)) }
}


/** The room beside a segment's word in the tighter row (the knob's 1 dp inset included). */
private val TIGHT_PAD = 8.dp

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
    /** Choices that do not fit beside each other go one a row, their words on the leading edge, with a hairline between (#330 14b, as `GcSegmented`). */
    startWhenStacked: Boolean = false,
) {
    val c = Gc.colors
    val sel = switchSelection(c)
    val ax = Gc.a11y.accessibilitySize
    val density = androidx.compose.ui.platform.LocalDensity.current
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val base = (if (compact) Gc.type.footnote else Gc.type.subheadRegular).inShape()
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
        // Ruling §14b: at a usual size a row that does not fit first loses padding (8 each side of a word, 2 between knobs).
        val tight = !ax && !compact && !forceWrap && SegmentLayout.rows(needs, room, 0f).size > 1
        // The word and 8 each side, without [needs]' 2 of slack: "Presteren Herstel Slaap & stress" then fits a 320 pt phone.
        val tightNeeds = needs.map { it - 2 * (pad.value - TIGHT_PAD.value) - 2f }
        val useTight = tight && SegmentLayout.rows(tightNeeds, room, 0f).size == 1
        val widths = if (useTight) tightNeeds else needs
        val knobPad = if (useTight) 1.dp else 2.dp
        val textPad = if (useTight) TIGHT_PAD - knobPad else pad - 2.dp
        // The labels in one row while they fit it, else the next row (never a break inside a word, never an ellipsis); an explicit
        // [wrapAt] still rules at accessibility sizes and under [forceWrap] (one a row for compact labels at AX).
        val fitted = if (wrapAt != null && (forceWrap || ax)) options.indices.chunked(if (compact && ax) 1 else wrapAt) else SegmentLayout.rows(widths, room, 0f)
        val start = startWhenStacked && fitted.size > 1
        val rows = if (start) options.indices.map { listOf(it) } else fitted
        Column(
            Modifier.fillMaxWidth().clip(Gc.shapes.control).background(sel.track).border(BorderStroke(1.dp, c.hair), Gc.shapes.control).padding(horizontal = TrackInset)
                .semantics { if (a11yLabel != null) contentDescription = a11yLabel },
        ) {
            rows.forEachIndexed { r, row ->
                if (start && r > 0) Hairline()
                val weights = SegmentLayout.weights(row.map { widths[it] }, room, 0f)
                Row(Modifier.fillMaxWidth()) {
                    row.forEachIndexed { k, i ->
                        val on = i == selected
                        // V5-2 §15.2, §15.5: the HIT area is a 44 pt cell at least (the whole cell is the radio button); the visible knob
                        // keeps [minHeight] and is drawn inset in it. Knob `surface` on a `surface2` track, a 1.5 pt `accent-text` ring + 640.
                        Box(
                            Modifier.weight(weights[k]).heightIn(min = maxOf(44.dp, minHeight + TrackInset * 2))
                                .gcClickable(role = Role.RadioButton, shape = androidx.compose.foundation.shape.RoundedCornerShape(9.dp)) { onSelect(i) }.semantics { this.selected = on },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                // At an accessibility size the knob is taller than its 44 cell: the track's own inset keeps it off the edge and off the next row (#283).
                                Modifier.fillMaxWidth().padding(horizontal = knobPad, vertical = if (ax) TrackInset else 0.dp).heightIn(min = minHeight).clip(KnobShape).background(if (on) sel.fill else sel.track)
                                    .then(if (on) Modifier.border(BorderStroke(SELECTED_RING, c.accentText), KnobShape) else Modifier)
                                    .padding(horizontal = textPad, vertical = 8.dp),
                                contentAlignment = if (start) Alignment.CenterStart else Alignment.Center,
                            ) {
                                // D72: 640 chosen, 440 unchosen at both sizes (compact is the 13 pt footnote).
                                BreakText(options[i], style = base.copy(fontWeight = FontWeight(if (on) 640 else 440)), color = if (on) c.ink else c.ink2, textAlign = if (start) TextAlign.Start else TextAlign.Center, maxLines = if (compact && !ax) 1 else Int.MAX_VALUE)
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
fun Chip(text: String, modifier: Modifier = Modifier, selected: Boolean = false, dashed: Boolean = false, role: Role = Role.Button, onClick: () -> Unit) {
    val c = Gc.colors
    val radius = dev.opencoach.mobile.ui.theme.lineCapsuleRadius(Gc.type.subheadRegular.inShape(), 10.dp, 44.dp)
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(radius)
    val base = modifier.heightIn(min = 44.dp).clip(shape)
    val styled = when {
        selected -> base.background(c.ink)
        dashed -> base.drawDashedCapsule(c.hair, radius)
        else -> base.border(BorderStroke(1.dp, c.hair), shape)
    }
    Box(
        styled.gcClickable(role = role, shape = shape, ring = if (selected) c.surface else null, onClick = onClick)
            .semantics { if (role == Role.Checkbox) toggleableState = ToggleableState(selected) else this.selected = selected }.padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { BreakText(text, style = Gc.type.subheadRegular.inShape(), color = if (selected) c.surface else if (dashed) c.ink2 else c.ink) }
}

private fun Modifier.drawDashedCapsule(color: androidx.compose.ui.graphics.Color, radius: androidx.compose.ui.unit.Dp): Modifier = this.drawBehind {
    val r = minOf(size.height / 2, radius.toPx())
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
    /** The unit is a word of the value ("27 laag"): at an accessibility size it takes the number's size (14f, #330). */
    unitIsWord: Boolean = false,
) {
    val c = Gc.colors
    val unitFamily = Gc.type.body.fontFamily
    val unitSize = style.fontSize * (if (unitIsWord && Gc.a11y.accessibilitySize) 1f else 0.52f)
    Text(
        buildAnnotatedString {
            append(value)
            if (unit != null) {
                withStyle(SpanStyle(fontSize = unitSize,fontWeight = FontWeight.W500, color = c.ink2, fontFamily = unitFamily, fontFeatureSettings = null)) { append("${Char(0xA0)}$unit") }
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
