package dev.opencoach.mobile.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import dev.opencoach.mobile.text.Rich
import dev.opencoach.mobile.text.SoftHyphens
import dev.opencoach.mobile.text.TextFit
import dev.opencoach.mobile.text.plain
import dev.opencoach.mobile.ui.theme.Gc

/** The text as shown and the modifier that tells it the width of its line (see [rememberAxBreaks]). */
class AxBreaks(val shown: String, val measure: Modifier)

/**
 * D81 §4 (N4, N18), #77: [text] as shown at an accessibility size, with a drawn "-" at the curated break point ([SoftHyphens]) of a
 * word that is wider than its line (step 2 of [TextFit] only: a word without points, and the smaller size, are the text layer's [Text]);
 * at every other size the text itself. The first frame shows the text unbroken. The line width comes from [AxBreaks.measure], which
 * goes on the text (after its own size modifiers).
 */
@Composable
fun rememberAxBreaks(
    text: String, style: TextStyle,
    /** The width of an icon that belongs to the last word (a row's " ›"), in em of [style]; 0 = none. */
    sign: Float = 0f,
    /** Also below the accessibility sizes (a wrapped button label keeps its sign, #317). */
    everySize: Boolean = false,
): AxBreaks {
    if (!(everySize || Gc.a11y.accessibilitySize) || (sign == 0f && !SoftHyphens.hasPoints(text))) return AxBreaks(text, Modifier)
    val measurer = rememberTextMeasurer()
    val merged = LocalTextStyle.current.merge(style)
    val density = LocalDensity.current
    var line by remember { mutableIntStateOf(-1) }
    val shown = remember(text, merged, line, sign, density) {
        if (line < 0) return@remember text
        val signPx = if (sign == 0f) 0f else with(density) { (merged.fontSize * sign).toPx() } + measurer.widthAt("${TextFit.NBSP}", merged, 1f)
        val fitted = TextFit.fitAt(text, line.toFloat(), 1f, pointsOnly = true) { at, chunk, scale ->
            measurer.widthAt(chunk, merged, scale) + if (at + chunk.length >= text.length) signPx else 0f
        }.shown
        if (sign == 0f) fitted else withSign(fitted, measurer, merged, line, signPx)
    }
    val measure = Modifier.layout { measurable, constraints ->
        if (constraints.hasBoundedWidth && constraints.maxWidth != line) line = constraints.maxWidth
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    return AxBreaks(shown, measure)
}

/**
 * #215: Skia may always break a line before an inline icon, also after a no-break space, so a sign that does not fit behind the last word
 * stood on a line of its own. Then the line breaks one place earlier: at the last space, or after the last drawn hyphen, and the sign keeps
 * its word. One word without such a place stays as it is (the text layer makes it smaller, #77).
 */
private fun withSign(fitted: String, measurer: TextMeasurer, style: TextStyle, line: Int, signPx: Float): String {
    val drawn = measurer.measure(fitted, style, constraints = Constraints(maxWidth = line))
    val last = drawn.lineCount - 1
    val start = drawn.getLineStart(last)
    if (drawn.getLineRight(last) - drawn.getLineLeft(last) + signPx <= line) return fitted
    val space = fitted.lastIndexOf(' ')
    val hyphen = fitted.lastIndexOf('-')
    return when {
        maxOf(space, hyphen) < start -> fitted
        space > hyphen -> fitted.substring(0, space + 1) + "\n" + fitted.substring(space + 1)
        else -> fitted.substring(0, hyphen + 1) + "\n" + fitted.substring(hyphen + 1).trimStart(SoftHyphens.SHY)
    }
}

/** [rememberAxBreaksRich]'s answer: the pieces as shown, the modifier that measures the line, and the plain string they spoke before. */
class AxBreaksRich(val shown: Rich, val measure: Modifier, val spoken: String)

/**
 * [rememberAxBreaks] for a [Rich] text (a sentence with bold runs, drawn by [RichText]): the same rule per piece, at an accessibility size
 * only. The text node must carry [Modifier.spokenAs] of [AxBreaksRich.spoken] so VoiceOver and the tests read the words without the hyphens.
 */
@Composable
fun rememberAxBreaksRich(pieces: Rich, style: TextStyle): AxBreaksRich {
    val plain = pieces.plain()
    if (!Gc.a11y.accessibilitySize || pieces.none { SoftHyphens.hasPoints(it.text) }) return AxBreaksRich(pieces, Modifier, plain)
    val measurer = rememberTextMeasurer()
    val merged = LocalTextStyle.current.merge(style)
    var line by remember { mutableIntStateOf(-1) }
    val shown = remember(pieces, merged, line) {
        if (line < 0) pieces
        else pieces.map { p -> p.copy(text = TextFit.fit(p.text, line.toFloat(), 1f, pointsOnly = true) { chunk, scale -> measurer.widthAt(chunk, merged, scale) }.shown) }
    }
    val measure = Modifier.layout { measurable, constraints ->
        if (constraints.hasBoundedWidth && constraints.maxWidth != line) line = constraints.maxWidth
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    return AxBreaksRich(shown, measure, plain)
}

/** What VoiceOver and the tests read stays the dictionary string, also when the shown text carries drawn hyphens. */
fun Modifier.spokenAs(original: String, shown: String): Modifier =
    if (original == shown) this else semantics { text = AnnotatedString(original) }

/**
 * #323 D1: a heading or line made of parts with " · " between them. At an accessibility size the parts stand under each other and the dot is
 * gone ([shown] has a line break for it; a dot cannot start a line when there is none), the plain line stays what is spoken ([spoken] sets
 * it). Below that size [shown] is [line] itself and [spoken] changes nothing: the text layer binds the dot to its word there.
 */
class DotParts(val shown: String, val spoken: Modifier)

private val DOT_BETWEEN = Regex("[ ${Char(0xA0)}]· ")

@Composable
fun rememberDotParts(line: String): DotParts {
    // Not StatusText.parts: it turns every no-break space into a plain one, and a header's words are glued on purpose ("daarom 'meestal'", "3 keer").
    val parts = line.split(DOT_BETWEEN)
    if (!Gc.a11y.accessibilitySize || parts.size < 2) return DotParts(line, Modifier)
    val shown = parts.joinToString("\n")
    return DotParts(shown, Modifier.spokenAs(line, shown))
}

/** A row title, label, segment or section head: now simply [Text] (the layer does the breaking); kept for its callers. */
@Composable
fun BreakText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Gc.type.body,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    Text(text, modifier, style = style, color = color, textAlign = textAlign, maxLines = maxLines, overflow = overflow, onTextLayout = onTextLayout)
}
