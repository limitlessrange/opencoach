package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.platform.testTag
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.SecondaryEdgeWidth
import dev.opencoach.mobile.ui.theme.secondaryEdge
import dev.opencoach.mobile.ui.theme.TextStyleKey
import dev.opencoach.mobile.ui.theme.primaryFill

// The one button (redesign R19): Material 3 Button / OutlinedButton / TextButton in the v4 skin. Capsules, 44 pt (52 pt for a
// full-width commit), the label in the theme's `labelLarge` (= the scaled `GcType.button`), no ripple, no elevation.

/**
 * The colour of a text verb on this surface (#220): null = `accent-text` (`system.md` §2.7); a `<m>-tint` surface provides `ink`, because no
 * contrast pair for `accent-text` on the tints has been measured and §2.7 gives the tint to its domain.
 */
internal val LocalVerbColor = compositionLocalOf<Color?> { null }

/** The colour of a text verb here: what the surface asks for, else `accent-text`. */
@Composable
internal fun verbColor(): Color = LocalVerbColor.current ?: Gc.colors.accentText

/** What a button is for: [Primary] is the screen's one ink commit (D6), [Secondary] an outlined action, [Plain] an `accent-text` text verb. */
enum class ActionKind { Primary, Secondary, Plain }

/** A glyph box that grows with its text role (HIG: a symbol scales with Dynamic Type), clamped to 1-2x so it never dwarfs the row. */
@Composable
fun gcIconSize(base: Dp, style: TextStyleKey = TextStyleKey.Body): Dp = base * Gc.a11y.scale(style).coerceIn(1f, 2f)

/**
 * The check at the end of a chosen row ([on]): drawn, so it stands level with its word at every size (a typed "✓" sat low at AX5, #283). A row
 * that is not chosen keeps its room, so a tap never makes the word smaller or the row lower. Says nothing: the row does.
 */
@Composable
internal fun RowTick(on: Boolean) {
    val size = gcIconSize(ROW_TICK)
    if (on) Icon(GcIcons.Check, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.size(size).testTag(ROW_TICK_TAG)) else Spacer(Modifier.size(size))
}

/** The check of a [RowTick] at the usual size. */
internal val ROW_TICK = 18.dp

/** The air between a row's word and its [RowTick], and the room the two take behind the word. */
internal val ROW_TICK_GAP = 8.dp

@Composable
internal fun rowTickRoom(): Dp = gcIconSize(ROW_TICK) + ROW_TICK_GAP

internal const val ROW_TICK_TAG = "row-tick"

/** The tag of a [DisclosureArrow] (a position test finds it by it). */
internal const val DISCLOSURE_ARROW_TAG = "disclosure-arrow"

/** The arrow of a block that opens in place: down when closed, up when [open]; drawn, so it grows with the words. Says nothing: its row does. */
@Composable
internal fun DisclosureArrow(open: Boolean, modifier: Modifier = Modifier, size: Dp = 18.dp, tint: Color = Gc.colors.ink3) =
    Icon(if (open) GcIcons.ChevronUp else GcIcons.ChevronDown, contentDescription = null, tint = tint, modifier = modifier.size(gcIconSize(size)).testTag(DISCLOSURE_ARROW_TAG))

/**
 * The one place a mark stands at the FIRST line of a text of more lines (#323; the state square, the round of Veiligheid, a spinner, a checkbox, an arrow
 * that opens a block): at an accessibility size it is centred on the line of [style] ([firstLineTop] is what lies above that line in the row), not halfway
 * down. At the usual size nothing is added: the row's own alignment decides the place. The row must align its mark at the top at those sizes
 * ([markAlignment]).
 */
@Composable
internal fun Modifier.atFirstLine(style: TextStyle, size: Dp, firstLineTop: Dp = 0.dp): Modifier =
    if (!Gc.a11y.accessibilitySize) this else this.padding(top = firstLineTop + dev.opencoach.mobile.ui.screens.today.tickTop(style, size))

/** The vertical alignment of a row whose mark stands at the first line ([atFirstLine]): the top at an accessibility size, else [usual]. */
@Composable
internal fun markAlignment(usual: Alignment.Vertical = Alignment.CenterVertically): Alignment.Vertical = if (Gc.a11y.accessibilitySize) Alignment.Top else usual

/**
 * A [DisclosureArrow] at the end of a row whose text may wrap (#323): at an accessibility size it stands at the FIRST line ([atFirstLine]). At the usual
 * size it is the plain arrow, so nothing moves. The row's own [Alignment] decides the usual place.
 */
@Composable
internal fun androidx.compose.foundation.layout.RowScope.DisclosureArrowAtFirstLine(open: Boolean, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier, firstLineTop: androidx.compose.ui.unit.Dp = 0.dp, size: Dp = 18.dp, tint: Color = Gc.colors.ink3) {
    if (!Gc.a11y.accessibilitySize) return DisclosureArrow(open, modifier, size, tint)
    DisclosureArrow(open, modifier.align(Alignment.Top).atFirstLine(style, gcIconSize(size), firstLineTop), size, tint)
}

/**
 * A row of a text and its [DisclosureArrowAtFirstLine] (#323): the pair stands in the middle of the row's minimum height, the arrow at the first line of
 * the text, so a one-line text and its arrow are level and a wrapped one keeps the arrow at the first line. Without this the arrow stood at the top of
 * the row while a one-line text was centred (4 to 6.5 pt apart at AX1). At the usual size it is the plain centred [Row].
 */
@Composable
internal fun DisclosureRow(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    if (!Gc.a11y.accessibilitySize) return Row(modifier, verticalAlignment = Alignment.CenterVertically, content = content)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.Top, content = content)
    }
}

/**
 * An answer in the middle of its cell, with the drawn check in front of it when it is chosen ([on]), or [above] it where the two do not fit beside
 * each other. The check says nothing: the cell says that it is chosen (#293).
 */
@Composable
internal fun TickedWord(word: String, on: Boolean, style: TextStyle, color: Color, above: Boolean = false, onTextLayout: (TextLayoutResult) -> Unit = {}) {
    val tick: @Composable () -> Unit = {
        if (on) Icon(GcIcons.Check, contentDescription = null, tint = color, modifier = Modifier.size(gcIconSize(WORD_TICK)).testTag(WORD_TICK_TAG))
    }
    if (above) Column(horizontalAlignment = Alignment.CenterHorizontally) {
        tick()
        Text(word, style = style, color = color, textAlign = TextAlign.Center, onTextLayout = onTextLayout)
    } else Row(horizontalArrangement = Arrangement.spacedBy(WORD_TICK_GAP), verticalAlignment = Alignment.CenterVertically) {
        tick()
        Text(word, style = style, color = color, textAlign = TextAlign.Center, onTextLayout = onTextLayout, modifier = Modifier.weight(1f, fill = false))
    }
}

/** The check of a [TickedWord] at the usual size and the air between the two. */
internal val WORD_TICK = 16.dp
internal val WORD_TICK_GAP = 4.dp

internal const val WORD_TICK_TAG = "word-tick"

/** The − or + of a stepper button: drawn, centred in its 44 pt box at every size (the typed signs hung low at AX5, #283). */
@Composable
internal fun StepGlyph(up: Boolean) {
    Icon(if (up) GcIcons.Plus else GcIcons.Minus, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.size(gcIconSize(22.dp)).testTag(STEP_GLYPH_TAG))
}

internal const val STEP_GLYPH_TAG = "step-glyph"

/** The edge of a [GcButton] with `heavy` (the web's `en-heavy`): 2.5 dp in `ink`. */
internal val HeavyEdgeWidth = 2.5.dp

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
internal fun TextWithGlyph(
    text: String, glyph: ImageVector, style: TextStyle, color: Color, modifier: Modifier = Modifier, textAlign: TextAlign? = null,
    /** Keep the glyph with its word at every text size, not only an accessibility size (#317: a button's wrapped label). */
    everySize: Boolean = false,
    /** The glyph's box; null = [GLYPH_EM] of the text, as every row at an accessibility size draws it. */
    glyphSize: Dp? = null,
) {
    val tint = Gc.colors.ink3
    val em = if (glyphSize == null) GLYPH_EM else with(LocalDensity.current) { glyphSize.toPx() / style.fontSize.toPx() }
    // D81 §4: the curated breaks of a word too wide for the line, and the glyph kept with the last word (the semantics below stay the label).
    val breaks = rememberAxBreaks(text, style, sign = em, everySize = everySize)
    Text(
        // the glyph is decoration, so the spoken text is the label alone
        // (C3 review: the inline content's alternate text would otherwise be read as "›")
        buildAnnotatedString { append(breaks.shown); append(Char(0xA0)); appendInlineContent(GLYPH_ID, "›") },
        style = style, color = color, textAlign = textAlign, onTextLayout = probeLayout(text),
        modifier = modifier.then(breaks.measure).clearAndSetSemantics { this.text = AnnotatedString(text) },
        inlineContent = mapOf(GLYPH_ID to InlineTextContent(Placeholder(em.em, em.em, PlaceholderVerticalAlign.TextCenter)) { Icon(glyph, contentDescription = null, tint = tint, modifier = Modifier.fillMaxSize()) }),
    )
}

private const val GLYPH_ID = "gc-glyph"

/** The glyph's box in em of its text. */
private const val GLYPH_EM = 0.6f

/**
 * A capsule button.
 *
 * - [kind]: [ActionKind.Primary] = accent fill (one per screen; light: an ink fill with the theme's hue as label, no edge, V5-3 §2.5), [ActionKind.Secondary] = transparent with a 1 dp `edge` outline (disabled: `hair`, label `ink3`), [ActionKind.Plain] = ink text.
 * - [busy]: a spinner replaces the label at the same width and the button keeps its ink (D16); taps are ignored while busy.
 * - [fill]: full width; a filled Primary is then 52 pt high, every other button 44 pt.
 * - [chevron]: a trailing › (a Plain button that opens a page); at an accessibility size, and at any size once the label takes more
 *   than one line, it follows the last word (inline).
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
    /** A Plain verb that takes something away (Verwijderen, Ontkoppelen, Uitschakelen, Overal uitloggen): `ink`, not `accent-text` (#220). */
    destructive: Boolean = false,
    /** A Plain verb in a line of small text, not in a body row: it keeps the `button` role's size (14c, "the size of the line it stands in"). */
    smallLine: Boolean = false,
    /** A Secondary button that is the chosen one of a pair: its own 2 dp ink edge (the size does not change); the focus ring stands 2 dp inside it, so both show. */
    chosen: Boolean = false,
    /** A Secondary with the web's heavy outline (`en-secondary en-heavy`, ADR 0035 section 11.8): 2.5 dp `ink`; the size does not change. Only "Beginnen" and "Verder" of the check's card. */
    heavy: Boolean = false,
) {
    val c = Gc.colors
    // #330 14c: a Plain verb stands in body rows, so at an accessibility size its label grows on with `body` (53 at AX5) instead of stopping at
    // the `button` role's AX3 cap of 40; Primary and Secondary stand in a shape and keep it.
    val labelStyle = if (kind == ActionKind.Plain && !smallLine && Gc.a11y.accessibilitySize) Gc.type.body.copy(fontWeight = FontWeight(640)) else MaterialTheme.typography.labelLarge
    val plainInk = if (destructive) c.ink else verbColor()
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
    // A wrapped label at an accessibility size is taller than wide-ish: a capsule's corner radius then clips the first glyph (the "I" of
    // "Ik heb geen Garmin"). A Plain button has no fill, so a small radius costs nothing.
    val shape = if (kind == ActionKind.Plain && Gc.a11y.accessibilitySize) androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
    // At least 52: a one-line button stretched to the height of the filled one beside it ("Foto") stays a full capsule.
    else dev.opencoach.mobile.ui.theme.lineCapsule(labelStyle, if (kind == ActionKind.Plain) 8.dp else 10.dp, 52.dp)
    // #295: the keyboard focus ring, on the filled button in the colour of its label.
    val ringed = size.gcFocusRing(enabled, shape, ring = if (kind == ActionKind.Primary) c.onAccent else if (chosen) c.accentText else null, material = true)
    val action = { if (!busy) onClick() }
    val align = if (flushStart) TextAlign.Start else TextAlign.Center
    val glyph = when (expanded) { true -> GcIcons.ChevronUp; false -> GcIcons.ChevronDown; null -> if (chevron) GcIcons.ChevronRight else null }
    // #317: a label that wraps takes its › along. Latched, so the two layouts never take turns; a new label, size or window starts over.
    val mayFollow = chevron && expanded == null && icon == null
    var wrapped by remember(text, LocalDensity.current, LocalWindowInfo.current.containerSize.width, Gc.a11y.scale(TextStyleKey.Body)) { mutableStateOf(false) }
    val inlineGlyph = glyph != null && (Gc.a11y.accessibilitySize || (mayFollow && wrapped))
    val content: @Composable () -> Unit = {
        // The label stays in the layout (invisible) while busy, so the button never changes width.
        Box(contentAlignment = if (flushStart) Alignment.CenterStart else Alignment.Center) {
            Row(
                Modifier.alpha(if (busy) 0f else 1f).then(if (spoken != null) Modifier.clearAndSetSemantics { } else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (inlineGlyph) {
                    // #320: below the accessibility sizes the › is the one of the one-line button and of the rows around it
                    val box = if (Gc.a11y.accessibilitySize) null else gcIconSize(18.dp)
                    TextWithGlyph(text, glyph, labelStyle, LocalContentColor.current, Modifier.weight(1f, fill = false), align, everySize = true, glyphSize = box)
                } else {
                    if (icon != null) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(gcIconSize(20.dp)))
                        Spacer(Modifier.width(8.dp))
                    }
                    val probe = probeLayout(text)
                    BreakText(text, style = labelStyle, textAlign = align, modifier = Modifier.weight(1f, fill = false), onTextLayout = {
                        if (mayFollow && it.lineCount > 1) wrapped = true
                        probe(it)
                    })
                    if (glyph != null) Icon(glyph, contentDescription = null, tint = c.ink3, modifier = Modifier.size(gcIconSize(18.dp)))
                }
            }
            // In the middle of the label's place, also where the label is flush to the start (a row's "Uitloggen").
            if (busy) Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) { Spinner(color = if (kind == ActionKind.Primary) c.onAccent else c.ink) }
        }
    }
    WithoutMaterialTarget { when (kind) {
        ActionKind.Primary -> {
            // V5-3 §2.5 Ink & volt: no edge in any set; pressed in light is a lighter ink (primaryFill); disabled: unchanged.
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            Button(
                onClick = action, modifier = ringed.pressScale(source), enabled = enabled, shape = shape, interactionSource = source,
                colors = ButtonDefaults.buttonColors(containerColor = c.primaryFill(pressed), contentColor = c.onAccent, disabledContainerColor = c.surface2, disabledContentColor = c.ink3),
                border = null,
                elevation = null, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            ) { content() }
        }
        ActionKind.Secondary -> {
            val source = remember { MutableInteractionSource() }
            OutlinedButton(
                onClick = action, modifier = ringed.pressScale(source), enabled = enabled, shape = shape, interactionSource = source,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = c.ink, disabledContentColor = c.ink3),
                border = if (heavy) BorderStroke(HeavyEdgeWidth, c.ink) else if (chosen) BorderStroke(2.dp, c.ink) else BorderStroke(SecondaryEdgeWidth, c.secondaryEdge(enabled)),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            ) { content() }
        }
        ActionKind.Plain -> TextButton(
            onClick = action, modifier = ringed, enabled = enabled, shape = shape,
            colors = ButtonDefaults.textButtonColors(contentColor = plainInk, disabledContentColor = c.ink3),
            contentPadding = PaddingValues(horizontal = PlainPadding, vertical = 8.dp),
        ) { content() }
    } }
}

/**
 * Two actions side by side: [primary] and [secondary] each get a Modifier to apply. At an accessibility text size they stack full
 * width with the primary first (a row of two long labels would clip); below it the second goes to its own line, whole, when the two
 * do not fit beside each other; [primaryTrailing] puts the primary at the end of the row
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
    } else if (primaryTrailing) {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalAlignment = Alignment.CenterVertically) {
            // At the row's start a Plain secondary lines up with the text above it (S6).
            secondary(Modifier)
            Spacer(Modifier.weight(1f))
            primary(Modifier)
        }
    } else {
        // "Pas het plan aan" | "Hou het plan" on a narrow phone: the second goes to its own line whole, its label is never squeezed (#223). It is
        // flush (S6), so on its own line it starts at the text's edge; the gap gives that padding back. 20 pt or more between the words (week-coach.md §6).
        FlowRow(
            modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12 + PlainPadding), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8),
        ) {
            primary(Modifier)
            secondary(Modifier)
        }
    }
}

/**
 * Two actions that share a row by weight ("Annuleren" | "Opslaan", B6): [gap] between them at the usual sizes (each takes half, as before); at an
 * accessibility size a word does not fit its half (it shrinks or breaks), so they stand one under the other at full width, like [GcButtonRow]'s
 * stack. [endLeadsStack]: the [end] one (the primary) goes on top; in the row both stay where the caller put them.
 */
@Composable
fun GcWeightPair(
    start: @Composable (Modifier) -> Unit,
    end: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    endLeadsStack: Boolean = false,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
) {
    if (Gc.a11y.accessibilitySize) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            if (endLeadsStack) { end(Modifier.fillMaxWidth()); start(Modifier.fillMaxWidth()) } else { start(Modifier.fillMaxWidth()); end(Modifier.fillMaxWidth()) }
        }
    } else Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = verticalAlignment) {
        start(Modifier.weight(1f))
        end(Modifier.weight(1f))
    }
}

/**
 * A consequential action set apart (D12): at least 24 pt of air, a hairline, a Plain `ink` verb (#220: destructive) and its consequence in words under it.
 * The confirmation is the shell's native destructive dialog; this only draws the verb.
 */
@Composable
fun SetApartAction(verb: String, note: String?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Column(modifier.fillMaxWidth().padding(top = Gc.spacing.s24)) {
        Hairline()
        Spacer(Modifier.height(Gc.spacing.s16))
        GcButton(verb, onClick, kind = ActionKind.Plain, enabled = enabled, destructive = true)
        // The verb is flush with the column (S6), so its note starts at the same edge.
        if (note != null) Text(note, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(vertical = Gc.spacing.s4))
    }
}
