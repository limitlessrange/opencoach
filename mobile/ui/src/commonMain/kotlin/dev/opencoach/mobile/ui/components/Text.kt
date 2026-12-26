package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.ui.icons.GcIcons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import dev.opencoach.mobile.text.TextFit
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.PlatformA11y
import dev.opencoach.mobile.ui.theme.TextStyleKey
import androidx.compose.material3.Text as MaterialText

/**
 * The app's one text layer (#77, #87, #88; docs/design/v5/p1-app-rulings.md): every screen draws its text through this [Text] (a lint
 * test fails on Material's `Text` anywhere else) and gets, with Material's parameters unchanged:
 *
 * - a " ›" or " ↗" bound to the word before it (no-break space) at every text size (#88);
 * - at large text ([dev.opencoach.mobile.ui.theme.GcA11y.accessibilitySize]) the four steps of [TextFit] for a chunk wider than its own
 *   line: it moves to a line of its own, or breaks at a curated point with a drawn "-", or the whole text gets a little smaller (no smaller
 *   than the role's AX3 size), or breaks with a drawn "-" at the floor.
 *
 * What VoiceOver reads and what the tests find is the original text ([Modifier.spokenAs] semantics). Left alone: `maxLines = 1`,
 * `softWrap = false` (and text on a Canvas, and text fields, which do not come through here).
 */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    if (maxLines == 1 || !softWrap || text.isEmpty()) {
        MaterialText(
            text, modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
            textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines,
            minLines = minLines, onTextLayout = onTextLayout, style = style,
        )
        return
    }
    val source = remember(text) { AnnotatedString(text) }
    val own = LocalTextStyle.current.merge(style).merge(TextStyle(fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, lineHeight = lineHeight))
    val fitted = rememberFitted(source, own, tickTint(color, own))
    // A typed "✓" with a no-break space after it draws the same characters but not the same tick: it takes the long way.
    if (fitted.shown.text == text && fitted.scale == 1f && !(Gc.a11y.accessibilitySize && TICK_CHAR in text)) {
        MaterialText(
            text, modifier.then(fitted.measure), color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily,
            letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow,
            softWrap = softWrap, maxLines = maxLines, minLines = minLines, onTextLayout = onTextLayout, style = style,
        )
        return
    }
    MaterialText(
        fitted.shown, modifier.then(fitted.measure).then(if (fitted.shown.text == text) Modifier else Modifier.semantics { this.text = source }),
        color = color, fontSize = fitted.fontSize(fontSize), fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
        textDecoration = textDecoration, textAlign = textAlign, lineHeight = fitted.lineHeight(lineHeight), overflow = overflow, softWrap = softWrap,
        maxLines = maxLines, minLines = minLines, inlineContent = fitted.inline, onTextLayout = onTextLayout ?: {}, style = style,
    )
}

/** [Text] for a styled string; [inlineContent] icons ride along (an icon after a no-break space is measured with the last word by the caller's own text). */
@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    if (maxLines == 1 || !softWrap || text.text.isEmpty()) {
        MaterialText(
            text, modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
            textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines,
            minLines = minLines, inlineContent = inlineContent, onTextLayout = onTextLayout, style = style,
        )
        return
    }
    val own = LocalTextStyle.current.merge(style).merge(TextStyle(fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, lineHeight = lineHeight))
    val fitted = rememberFitted(text, own, tickTint(color, own), inlineContent)
    MaterialText(
        fitted.shown, modifier.then(fitted.measure).then(if (fitted.shown.text == text.text) Modifier else Modifier.semantics { this.text = text }),
        color = color, fontSize = fitted.fontSize(fontSize), fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
        textDecoration = textDecoration, textAlign = textAlign, lineHeight = fitted.lineHeight(lineHeight), overflow = overflow, softWrap = softWrap,
        maxLines = maxLines, minLines = minLines, inlineContent = fitted.inline, onTextLayout = onTextLayout, style = style,
    )
}

private const val MAX_GROWS = 2

/** The tag of the drawn tick that stands for a typed "✓ " at an accessibility size (tests find it by it). */
const val TEXT_TICK_TAG = "text.tick"

private val TICK_CHAR: Char = Char(0x2713)
private const val TICK_ID = "gc.text.tick"
private const val TICK_RATIO = 0.9f

/** What the drawn tick is coloured with: the text's own colour. */
@Composable
private fun tickTint(color: Color, own: TextStyle): Color = color.takeOrElse { own.color.takeOrElse { LocalContentColor.current } }

/** The drawn tick as inline content: [TICK_RATIO] of the text's size, centred on the line, in the text's colour. It says nothing (the text's own words do). */
private fun tickContent(own: TextStyle, scale: Float, tint: Color): InlineTextContent {
    val size = (if (own.fontSize == TextUnit.Unspecified) 16.sp else own.fontSize) * (TICK_RATIO * scale)
    return InlineTextContent(Placeholder(size, size, PlaceholderVerticalAlign.TextCenter)) {
        Icon(GcIcons.Check, contentDescription = null, tint = tint, modifier = Modifier.fillMaxSize().testTag(TEXT_TICK_TAG))
    }
}

/**
 * Typed "✓ " at an accessibility size (#323): each "✓" and the space after it become the drawn tick ([TICK_ID]) and a no-break space, so the tick stays
 * bound to its first word and stands level with the line, as everywhere else in the app; the typed mark sat low at the large sizes (#283). The
 * strings stay as they are (`CheckMarkLintTest`), what a screen reader says and what tests find is the original text.
 */
private fun AnnotatedString.withDrawnTicks(): AnnotatedString {
    val source = this
    return buildAnnotatedString {
        var from = 0
        var at = source.text.indexOf(TICK_CHAR)
        while (at >= 0) {
            append(source.subSequence(from, at))
            appendInlineContent(TICK_ID, TICK_CHAR.toString())
            from = at + 1
            if (from < source.length && (source.text[from] == ' ' || source.text[from] == TextFit.NBSP)) { append(TextFit.NBSP); from++ }
            at = source.text.indexOf(TICK_CHAR, from)
        }
        append(source.subSequence(from, source.length))
    }
}

/** The text as it is drawn, the one scale of its size, and the modifier that tells it the width of its line. */
private class Fitted(
    val shown: AnnotatedString, val scale: Float, val measure: Modifier, private val own: TextStyle,
    /** The inline content of the text as drawn (the caller's, and the drawn tick when there is a typed one). */
    val inline: Map<String, InlineTextContent> = emptyMap(),
) {
    fun fontSize(given: TextUnit): TextUnit = if (scale == 1f || own.fontSize == TextUnit.Unspecified) given else own.fontSize * scale
    fun lineHeight(given: TextUnit): TextUnit = if (scale == 1f || own.lineHeight == TextUnit.Unspecified) given else own.lineHeight * scale
}

/** The smallest scale step 3 may use: the role's own AX3 size over its size now (about 0.755 at AX5; never above 1). */
@Composable
private fun floorScale(): Float {
    val now = Gc.a11y.scale(TextStyleKey.Body)
    return if (now <= 0f) 1f else (PlatformA11y.Ax3.scale(TextStyleKey.Body) / now).coerceAtMost(1f)
}

/**
 * [style] at the one size at which each of [words] fits [room]: for a list of choices at an accessibility size, where the layer would make only its
 * longest word smaller ("donderdag" under a larger "maandag"). Below those sizes, and where all of them fit, [style] itself.
 */
@Composable
internal fun fittedTogether(words: List<String>, style: TextStyle, room: Dp): TextStyle {
    if (!Gc.a11y.accessibilitySize) return style
    val measurer = rememberTextMeasurer()
    // Twice the layer's floor: it counts its own from the size it is given, so with one floor here it would still make the longest word smaller
    // than the rest where the room is less than the floor needs (a card inside a card on the narrowest phone).
    val floor = floorScale().let { it * it }
    val density = LocalDensity.current
    return remember(words, style, room, floor, density) {
        val line = with(density) { room.toPx() }
        // Whole words first: a short list reads better a step smaller than with one name in two halves ("Tussen-/door"). 1 % for rounding.
        val widest = words.maxOfOrNull { measurer.widthAt(it, style, 1f) } ?: 0f
        val scale = if (widest <= line) 1f else maxOf(floor, line / widest * 0.99f)
        if (scale == 1f) style else style.copy(
            fontSize = style.fontSize * scale,
            lineHeight = if (style.lineHeight == TextUnit.Unspecified) style.lineHeight else style.lineHeight * scale,
        )
    }
}

/**
 * The width of the column of [label] beside its value (#323, code review C7): [minimum] at the default size (untouched), and once text is larger the
 * label's own width plus 12 ([TextFit.labelColumn]), so the label never stands in a column narrower than itself.
 */
@Composable
internal fun labelColumnWidth(label: String, style: TextStyle, minimum: Dp = 86.dp): Dp = labelColumnWidth(listOf(label), style, minimum)

/**
 * The same for a GROUP of rows (system.md 15.2, B5): the column is as wide as the LONGEST label of the group plus 12, so every text of the group
 * starts on one edge ("Al bekend" with the "Past / Liever niet" list under it).
 */
@Composable
internal fun labelColumnWidth(labels: List<String>, style: TextStyle, minimum: Dp = 86.dp): Dp {
    if (Gc.a11y.scale(dev.opencoach.mobile.ui.theme.TextStyleKey.Body) <= 1f) return minimum
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, style, density, minimum) {
        val px = labels.maxOfOrNull { measurer.measure(it, style, softWrap = false).size.width } ?: 0
        with(density) { TextFit.labelColumn(px.toDp().value, minimum.value).dp }
    }
}

/**
 * The ONE decision about a "·" and its word (#323, code review 9). At the default size the readout is as it always was: a no-break space before each dot
 * ([dev.opencoach.mobile.text.StatusText.dotWithPrevious]), no line starts with it. As soon as text is larger the plain [label] is returned and the text
 * layer binds each dot to its word ([TextFit.numberUnits] through [TextFit.bind]). At an accessibility size it checks that the pair fits its line: where it
 * does not, the dot is not drawn and the line breaks there (`withoutLeadingDots`), instead of making the layer hyphenate or shrink the word before it.
 */
@Composable
internal fun dotsBound(label: String): String = dotsBound(label, Gc.a11y.scale(TextStyleKey.Body) > 1f)

/** [dotsBound] for a place that cannot call a composable (a local function): [larger] is `Gc.a11y.scale(TextStyleKey.Body) > 1f`, read by the caller. */
internal fun dotsBound(label: String, larger: Boolean): String =
    if (larger) label else dev.opencoach.mobile.text.StatusText.dotWithPrevious(label)

@Composable
private fun rememberFitted(typed: AnnotatedString, own: TextStyle, tint: Color, given: Map<String, InlineTextContent> = emptyMap()): Fitted {
    // A typed "✓ " is the drawn tick at an accessibility size (#323), before anything else: the offsets below are those of the text as drawn.
    val ticked = Gc.a11y.accessibilitySize && TICK_CHAR in typed.text
    val source = remember(typed, ticked) { if (ticked) typed.withDrawnTicks() else typed }
    val inlineContent = remember(given, ticked, own, tint) { if (ticked) given + (TICK_ID to tickContent(own, 1f, tint)) else given }
    val glue = remember(source) { TextFit.glueOffsets(source.text) }
    val glued = remember(source, glue) { if (glue.isEmpty()) source else source.replaceWithNoBreakSpace(glue) }
    // A number range stays whole at every text size (#283); at an accessibility size only where it fits its line (below). As soon as the text is
    // larger than the default a number also stays with its unit ("90 min", "belasting 210"), the same way (#323).
    val larger = Gc.a11y.scale(TextStyleKey.Body) > 1f
    // A range with full month names is only kept whole where the line is measured, at the accessibility sizes.
    val measured = Gc.a11y.accessibilitySize
    val ranges = remember(glued, larger, measured) {
        when {
            measured -> TextFit.ranges(glued.text, fullMonths = true) + TextFit.numberUnits(glued.text)
            larger -> TextFit.unmeasured(glued.text)
            else -> TextFit.ranges(glued.text)
        }
    }
    // The line's width only ever shrinks while the window keeps its width: a text beside a sibling whose width follows this text's own
    // fit would otherwise hand the two a different room in turn for ever (a page that redraws without end). A new window width starts over.
    val window = LocalWindowInfo.current.containerSize.width
    // Larger than the default, below the accessibility sizes (xxxl): the layer does not measure here. Each dot is bound to its word with a no-break space,
    // whatever the line, so none starts a line (`FixRoundFUiTest`: the product row and the effect meta from 150 to 393 wide at xxxl).
    if (!Gc.a11y.accessibilitySize) return Fitted(remember(glued, ranges) { glued.withWholeRanges(ranges) }, 1f, Modifier, own, inlineContent)
    if (ranges.isEmpty() && !TextFit.mayNeedFit(glued.text)) return Fitted(glued, 1f, Modifier, own, inlineContent)
    val measurer = rememberTextMeasurer()
    val floor = floorScale()
    // A new text, style or floor (the user picked another text size, a value refreshed) starts over too: the remembered width belongs to
    // the text that made it, not to the next one (#77 review: AX5 to AX3 on show must equal a fresh AX3 render).
    val probe = remember(window, glued.text, own, floor) { LineProbe() }
    val line = probe.line
    val fit = remember(glued, own, line, floor, inlineContent) {
        if (line < 0) return@remember null
        fun fits(r: TextFit.NumberRange) = measurer.widthAt(glued, r.start, glued.text.substring(r.start, r.end), own, 1f, inlineContent) <= line
        // A range too wide for its line breaks only after its dash: the two parts, each whole where it fits (a part is tried the same way).
        // Ranges that overlap ("06:30 – 21:30" and "21:30 ·") are one chunk, fitted together ([TextFit.bind]).
        val whole = TextFit.bind(glued.text, ranges, ::fits)
        val bound = glued.withWholeRanges(whole)
        val result = TextFit.fitAt(bound.text, line.toFloat(), floor) { at, chunk, scale -> measurer.widthAt(bound, at, chunk, own, scale, inlineContent) }
        val hyphenated = if (result.cuts.isEmpty()) bound else bound.withCuts(result.cuts)
        val drawn = if (result.scale == 1f) hyphenated else hyphenated.withSpanSizesScaled(result.scale)
        // No line starts with a "·": where a word fits its line and "word ·" does not, the dot is not drawn and the line breaks there (system.md 15.2 d).
        // Measured with the tick as it is drawn: smaller where the whole text got smaller.
        val inline = if (ticked && result.scale != 1f) given + (TICK_ID to tickContent(own, result.scale, tint)) else inlineContent
        val noDots = if ('·' in drawn.text) measurer.withoutLeadingDots(drawn, own, result.scale, line, inline) else drawn
        noDots to result.scale
    }
    val measure = probe.measure
    if (fit == null) return Fitted(glued, 1f, measure, own, inlineContent)
    val (shown, scale) = fit
    // The drawn tick follows the text when the whole text got a little smaller.
    val drawn = if (ticked && scale != 1f) given + (TICK_ID to tickContent(own, scale, tint)) else inlineContent
    return Fitted(shown, scale, measure, own, drawn)
}

/**
 * The width of a text's own line, as the layer learns it from the layout (the width its parent gives it): it only ever shrinks, and grows at most
 * [MAX_GROWS] times, so a text whose own width follows its fit settles. One per text, style and window width.
 */
private class LineProbe {
    var line by mutableIntStateOf(-1)
    private var grows = 0
    val measure: Modifier = Modifier.layout { measurable, constraints ->
        if (constraints.hasBoundedWidth) {
            if (line < 0 || constraints.maxWidth < line) line = constraints.maxWidth
            else if (constraints.maxWidth > line && grows < MAX_GROWS) { grows++; line = constraints.maxWidth }
        }
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

private const val MAX_DOT_PASSES = 8

/**
 * [text] laid out as drawn at [scale] on a line of [line] px; each line that starts with a "·" gets [TextFit.leadingDotFix] (the line breaks before the dot
 * and the dot is not drawn), until none does. One character for one, so offsets, spans and cuts hold. Text without such a line is returned as it is.
 */
internal fun TextMeasurer.withoutLeadingDots(
    text: AnnotatedString, style: TextStyle, scale: Float, line: Int, inlineContent: Map<String, InlineTextContent> = emptyMap(),
): AnnotatedString {
    val sized = if (scale == 1f || style.fontSize == TextUnit.Unspecified) style
    else style.copy(fontSize = style.fontSize * scale, lineHeight = if (style.lineHeight == TextUnit.Unspecified) style.lineHeight else style.lineHeight * scale)
    var current = text
    repeat(MAX_DOT_PASSES) {
        val laid = measure(current, sized, placeholders = placeholdersOf(current, inlineContent), constraints = Constraints(maxWidth = line))
        val fix = TextFit.leadingDotFix(current.text, (1 until laid.lineCount).map { laid.getLineStart(it) })
        if (fix.isEmpty()) return current
        current = current.withChars(fix)
    }
    return current
}

/** [this] with the characters at the keys of [chars] replaced, one for one; the spans around them stay. */
private fun AnnotatedString.withChars(chars: Map<Int, Char>): AnnotatedString {
    val source = this
    return buildAnnotatedString {
        var from = 0
        chars.entries.sortedBy { it.key }.forEach { (i, c) -> append(source.subSequence(from, i)); append(c); from = i + 1 }
        append(source.subSequence(from, source.length))
    }
}

/** The placeholders of the inline icons that [text] carries. */
private fun placeholdersOf(text: AnnotatedString, inlineContent: Map<String, InlineTextContent>): List<AnnotatedString.Range<Placeholder>> =
    text.getStringAnnotations(INLINE_CONTENT_TAG, 0, text.length).mapNotNull { a ->
        inlineContent[a.item]?.let { AnnotatedString.Range(it.placeholder, a.start, a.end) }
    }

/** The spans' own font sizes follow the text's scale (the base size is scaled by [Fitted.fontSize]). */
private fun AnnotatedString.withSpanSizesScaled(scale: Float): AnnotatedString {
    if (spanStyles.none { it.item.fontSize != TextUnit.Unspecified }) return this
    return AnnotatedString(
        text,
        spanStyles.map { r -> if (r.item.fontSize == TextUnit.Unspecified) r else r.copy(item = r.item.copy(fontSize = r.item.fontSize * scale)) },
        paragraphStyles,
    )
}

/**
 * The width of the chunk of [source] that starts at [at] (the chunk may end in a "-" the fit adds), on one line at [scale] times the
 * sizes: measured with the chunk's own spans, so a bold word is measured bold (#77 review).
 */
internal fun TextMeasurer.widthAt(
    source: AnnotatedString, at: Int, chunk: String, style: TextStyle, scale: Float, inlineContent: Map<String, InlineTextContent> = emptyMap(),
): Float {
    val whole = at + chunk.length <= source.length && source.text.regionMatches(at, chunk, 0, chunk.length)
    // Not in the source: the chunk is a part of it with the "-" the fit would draw after it.
    val styled = if (whole) source.subSequence(at, at + chunk.length)
    else buildAnnotatedString { append(source.subSequence(at, minOf(source.length, at + chunk.length - 1))); append(chunk.last()) }
    // A link's own style (its weight) is applied by the Text when it draws, not by the measurer: apply it here too (#77 review).
    val links = styled.getLinkAnnotations(0, styled.length)
    val withLinks = if (links.none { it.item.styles?.style != null }) styled
    else buildAnnotatedString { append(styled); links.forEach { r -> r.item.styles?.style?.let { addStyle(it, r.start, r.end) } } }
    // An inline icon is a placeholder of its own size in the line: the word that carries it is measured with it.
    val placeholders = placeholdersOf(withLinks, inlineContent)
    val scaled = if (scale == 1f) withLinks else withLinks.withSpanSizesScaled(scale)
    val sized = if (scale == 1f || style.fontSize == TextUnit.Unspecified) style
    else style.copy(fontSize = style.fontSize * scale, lineHeight = if (style.lineHeight == TextUnit.Unspecified) style.lineHeight else style.lineHeight * scale)
    return measure(scaled, sized, placeholders = placeholders, softWrap = false, maxLines = 1).size.width.toFloat()
}

/** The tag `appendInlineContent` puts on the alternate text of an inline icon (foundation's own constant is internal). */
private const val INLINE_CONTENT_TAG = "androidx.compose.foundation.text.inlineContent"

/** The width of [chunk] on one line at [scale] times the style's size. */
internal fun TextMeasurer.widthAt(chunk: String, style: TextStyle, scale: Float): Float {
    val sized = if (scale == 1f || style.fontSize == TextUnit.Unspecified) style
    else style.copy(fontSize = style.fontSize * scale, lineHeight = if (style.lineHeight == TextUnit.Unspecified) style.lineHeight else style.lineHeight * scale)
    return measure(chunk, sized, softWrap = false, maxLines = 1).size.width.toFloat()
}

private fun AnnotatedString.replaceWithNoBreakSpace(at: List<Int>): AnnotatedString {
    val source = this
    return buildAnnotatedString {
        var from = 0
        at.forEach { i -> append(source.subSequence(from, i)); append(TextFit.NBSP); from = i + 1 }
        append(source.subSequence(from, source.length))
    }
}

private fun AnnotatedString.withCuts(cuts: List<TextFit.Cut>): AnnotatedString {
    val source = this
    return buildAnnotatedString {
        var from = 0
        cuts.forEach { c -> append(source.subSequence(from, c.at)); append(c.sign); from = c.at }
        append(source.subSequence(from, source.length))
    }
}

/** The text with [ranges] kept whole: no-break spaces beside the dash and a word joiner behind it ([TextFit.ranges]). */
private fun AnnotatedString.withWholeRanges(ranges: List<TextFit.NumberRange>): AnnotatedString {
    if (ranges.isEmpty()) return this
    // A number with its unit can lie against a range ("90–120 min"): the spaces are listed once, in order.
    return replaceWithNoBreakSpace(ranges.flatMap { TextFit.rangeSpaces(text, it) }.distinct().sorted())
        .withCuts(ranges.flatMap { r -> r.dashes.map { TextFit.Cut(it + 1, TextFit.JOINER) } }.sortedBy { it.at })
}
