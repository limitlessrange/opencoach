package dev.garmincoach.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.garmincoach.mobile.ui.icons.GcIcons
import dev.garmincoach.mobile.ui.theme.GcCapsule
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.SecondaryEdgeWidth
import dev.garmincoach.mobile.ui.theme.secondaryEdge
import dev.garmincoach.mobile.ui.theme.TextStyleKey
import dev.garmincoach.mobile.ui.theme.primaryFill

// The one button (redesign R19): Material 3 Button / OutlinedButton / TextButton in the v4 skin. Capsules, 44 pt (52 pt for a
// full-width commit), the label in the theme's `labelLarge` (= the scaled `GcType.button`), no ripple, no elevation.

/** What a button is for: [Primary] is the screen's one ink commit (D6), [Secondary] an outlined action, [Plain] an ink text verb. */
enum class ActionKind { Primary, Secondary, Plain }

/** A glyph box that grows with its text role (HIG: a symbol scales with Dynamic Type), clamped to 1-2x so it never dwarfs the row. */
@Composable
fun gcIconSize(base: Dp, style: TextStyleKey = TextStyleKey.Body): Dp = base * Gc.a11y.scale(style).coerceIn(1f, 2f)

/** The start padding of a Plain button's label ([GcButton]); a flush Plain button is shifted left by it (design pass S6). */
private val PlainPadding = 10.dp

/**
 * Whether a Plain [GcButton] here aligns its label with the text column (design pass S6): true in a column of text (the default),
 * false where the button sits at the end of a row or beside other content (a header's aside, a row's trailing control, the second
 * button of a pair, a full-width stacked pair).
 */
internal val LocalPlainFlush = compositionLocalOf { true }

/**
 * Tests only: told the text and layout of the labels that matter for line breaks (list rows, section headers, readouts, buttons),
 * because a tappable row clears its children's semantics. Null (nothing told) in the app.
 */
internal val LocalTextLayoutProbe = staticCompositionLocalOf<((String, TextLayoutResult) -> Unit)?> { null }

/** The probe's callback for [text], or a no-op (see [LocalTextLayoutProbe]). */
@Composable
internal fun probeLayout(text: String): (TextLayoutResult) -> Unit {
    val probe = LocalTextLayoutProbe.current ?: return {}
    return { probe(text, it) }
}

/**
 * [text] with a › (or another [glyph]) inline after its last word, for an accessibility size: the text keeps the full width of its
 * column (a separate › column would squeeze it into a narrow one that breaks inside words, design pass S1/N9) and the glyph follows
 * the last word instead of drifting to the far edge.
 */
@Composable
internal fun TextWithGlyph(text: String, glyph: ImageVector, style: TextStyle, color: Color, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    val tint = Gc.colors.ink3
    // D81 §4: the curated breaks of a word too wide for the line (the semantics below stay the label itself).
    val breaks = rememberAxBreaks(text, style, trailing = " ›")
    Text(
        // a no-break space keeps the › with the last word; the glyph is decoration, so the spoken text is the label alone
        // (C3 review: the inline content's alternate text would otherwise be read as "›")
        buildAnnotatedString { append(breaks.shown); append(Char(0xA0)); appendInlineContent(GLYPH_ID, "›") },
        style = style, color = color, textAlign = textAlign, onTextLayout = probeLayout(text),
        modifier = modifier.then(breaks.measure).clearAndSetSemantics { this.text = AnnotatedString(text) },
        inlineContent = mapOf(GLYPH_ID to InlineTextContent(Placeholder(0.6.em, 0.6.em, PlaceholderVerticalAlign.TextCenter)) { Icon(glyph, contentDescription = null, tint = tint, modifier = Modifier.fillMaxSize()) }),
    )
}

private const val GLYPH_ID = "gc-glyph"

/**
 * A capsule button.
 *
 * - [kind]: [ActionKind.Primary] = accent fill (one per screen; light: an ink fill with the theme's hue as label, no edge, V5-3 §2.5), [ActionKind.Secondary] = transparent with a 1 dp `edge` outline (disabled: `hair`, label `ink3`), [ActionKind.Plain] = ink text.
 * - [busy]: a spinner replaces the label at the same width and the button keeps its ink (D16); taps are ignored while busy.
 * - [fill]: full width; a filled Primary is then 52 pt high, every other button 44 pt.
 * - [chevron]: a trailing › (a Plain button that opens a page); at an accessibility size it follows the last word (inline).
 * - [spoken]: the screen-reader label when the visible [text] alone is not enough ("Gegeten: Linzensoep").
 * - [flush]: a Plain button's label starts at the text column's edge (shifted left by its padding, its press shape reaches into the
 *   gutter, like the old fd-deleteverb); null = [LocalPlainFlush]. Design pass S6.
 *
 * One semantics node with role Button; a disabled button is announced as dimmed. Long labels wrap and the button grows (AX sizes).
 */
@Composable
fun GcButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ActionKind = ActionKind.Plain,
    busy: Boolean = false,
    enabled: Boolean = true,
    fill: Boolean = false,
    chevron: Boolean = false,
    spoken: String? = null,
    flush: Boolean? = null,
    /** A line icon before the label (decorative; [spoken] or the text names the button). */
    icon: ImageVector? = null,
    /** A disclosure button: a trailing ⌄ (collapsed) or ⌃ (expanded) and the expand/collapse semantics; null = not a disclosure. */
    expanded: Boolean? = null,
) {
    val c = Gc.colors
    val minHeight = if (fill && kind == ActionKind.Primary) 52.dp else 44.dp
    val flushStart = kind == ActionKind.Plain && !fill && (flush ?: LocalPlainFlush.current)
    val shift = if (flushStart) Modifier.layout { measurable, constraints ->
        val dx = PlainPadding.roundToPx()
        val p = measurable.measure(constraints)
        layout((p.width - dx).coerceAtLeast(0), p.height) { p.place(-dx, 0) }
    } else Modifier
    val size = modifier.then(shift).then(if (fill) Modifier.fillMaxWidth() else Modifier).heightIn(min = minHeight)
        .then(if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier)
        .then(if (expanded != null) Modifier.semantics { if (expanded) collapse { false } else expand { false } } else Modifier)
    val action = { if (!busy) onClick() }
    val align = if (flushStart) TextAlign.Start else TextAlign.Center
    val glyph = when (expanded) { true -> GcIcons.ChevronUp; false -> GcIcons.ChevronDown; null -> if (chevron) GcIcons.ChevronRight else null }
    val inlineGlyph = glyph != null && Gc.a11y.accessibilitySize
    val content: @Composable () -> Unit = {
        // The label stays in the layout (invisible) while busy, so the button never changes width.
        Box(contentAlignment = if (flushStart) Alignment.CenterStart else Alignment.Center) {
            Row(
                Modifier.alpha(if (busy) 0f else 1f).then(if (spoken != null) Modifier.clearAndSetSemantics { } else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (inlineGlyph) {
                    TextWithGlyph(text, glyph, MaterialTheme.typography.labelLarge, LocalContentColor.current, Modifier.weight(1f, fill = false), align)
                } else {
                    if (icon != null) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(gcIconSize(20.dp)))
                        Spacer(Modifier.width(8.dp))
                    }
                    BreakText(text, style = MaterialTheme.typography.labelLarge, textAlign = align, modifier = Modifier.weight(1f, fill = false), onTextLayout = probeLayout(text))
                    if (glyph != null) Icon(glyph, contentDescription = null, tint = c.ink3, modifier = Modifier.size(gcIconSize(18.dp)))
                }
            }
            if (busy) Spinner(color = if (kind == ActionKind.Primary) c.onAccent else c.ink)
        }
    }
    when (kind) {
        ActionKind.Primary -> {
            // V5-3 §2.5 Ink & volt: no edge in any set; pressed in light is a lighter ink (primaryFill); disabled: unchanged.
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            Button(
                onClick = action, modifier = size, enabled = enabled, shape = GcCapsule, interactionSource = source,
                colors = ButtonDefaults.buttonColors(containerColor = c.primaryFill(pressed), contentColor = c.onAccent, disabledContainerColor = c.surface2, disabledContentColor = c.ink3),
                border = null,
                elevation = null, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            ) { content() }
        }
        ActionKind.Secondary -> OutlinedButton(
            onClick = action, modifier = size, enabled = enabled, shape = GcCapsule,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = c.ink, disabledContentColor = c.ink3),
            border = BorderStroke(SecondaryEdgeWidth, c.secondaryEdge(enabled)),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        ) { content() }
        ActionKind.Plain -> TextButton(
            // A wrapped label at an accessibility size is taller than wide-ish: a capsule's corner radius then clips the first glyph (the "I" of
            // "Ik heb geen Garmin"). A Plain button has no fill, so a small radius costs nothing.
            onClick = action, modifier = size, enabled = enabled,
            shape = if (Gc.a11y.accessibilitySize) androidx.compose.foundation.shape.RoundedCornerShape(8.dp) else GcCapsule,
            colors = ButtonDefaults.textButtonColors(contentColor = c.accentText, disabledContentColor = c.ink3),
            contentPadding = PaddingValues(horizontal = PlainPadding, vertical = 8.dp),
        ) { content() }
    }
}

/**
 * Two actions side by side: [primary] and [secondary] each get a Modifier to apply. At an accessibility text size they stack full
 * width with the primary first (a row of two long labels would clip); [primaryTrailing] puts the primary at the end of the row
 * (a commit bar: "Gooi weg" ... "Neem dit plan"). In the reading order the primary action is always last when it trails.
 */
@Composable
fun GcButtonRow(
    primary: @Composable (Modifier) -> Unit,
    secondary: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    primaryTrailing: Boolean = false,
) {
    if (Gc.a11y.accessibilitySize) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            primary(Modifier.fillMaxWidth())
            // Stacked full width, the label is centred: no flush shift.
            CompositionLocalProvider(LocalPlainFlush provides false) { secondary(Modifier.fillMaxWidth()) }
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalAlignment = Alignment.CenterVertically) {
            if (primaryTrailing) {
                // At the row's start a Plain secondary lines up with the text above it (S6).
                secondary(Modifier)
                Spacer(Modifier.weight(1f))
                primary(Modifier)
            } else {
                primary(Modifier)
                CompositionLocalProvider(LocalPlainFlush provides false) { secondary(Modifier) }
            }
        }
    }
}

/**
 * A consequential action set apart (D12): at least 24 pt of air, a hairline, a Plain ink verb and its consequence in words under it.
 * The confirmation is the shell's native destructive dialog; this only draws the verb.
 */
@Composable
fun SetApartAction(verb: String, note: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = Gc.spacing.s24)) {
        Hairline()
        Spacer(Modifier.height(Gc.spacing.s16))
        GcButton(verb, onClick, kind = ActionKind.Plain)
        // The verb is flush with the column (S6), so its note starts at the same edge.
        if (note != null) Text(note, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(vertical = Gc.spacing.s4))
    }
}
