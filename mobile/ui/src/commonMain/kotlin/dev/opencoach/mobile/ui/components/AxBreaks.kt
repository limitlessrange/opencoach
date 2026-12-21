package dev.opencoach.mobile.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.opencoach.mobile.text.Rich
import dev.opencoach.mobile.text.SoftHyphens
import dev.opencoach.mobile.text.plain
import dev.opencoach.mobile.ui.theme.Gc

/** The text as shown and the modifier that tells it the width of its line (see [rememberAxBreaks]). */
class AxBreaks(val shown: String, val measure: Modifier)

/**
 * D81 §4 (N4, N18): [text] as shown at an accessibility size, with soft hyphens at the curated break points ([SoftHyphens]) of the
 * words that are wider than the line on their own; at every other size the text itself (default-size layouts and snapshots are
 * unchanged). Skia breaks at a soft hyphen without drawing a "-" (the accepted fallback, polish-b1.md §8 ruling 1), and it breaks
 * greedily, so a word that fits on a line of its own keeps whole and moves there. The line width comes from [AxBreaks.measure], which
 * goes on the text (after its own size modifiers); the first frame shows the text unbroken.
 */
@Composable
fun rememberAxBreaks(text: String, style: TextStyle, /** What stays glued to the last word (a row's " ›"), measured with it. */ trailing: String = ""): AxBreaks {
    if (!Gc.a11y.accessibilitySize || !SoftHyphens.hasPoints(text)) return AxBreaks(text, Modifier)
    val measurer = rememberTextMeasurer()
    val merged = LocalTextStyle.current.merge(style)
    var line by remember { mutableIntStateOf(-1) }
    val shown = remember(text, merged, line, trailing) {
        if (line < 0) text else SoftHyphens.insert(text) { word -> measurer.measure(word + trailing, merged, softWrap = false, maxLines = 1).size.width > line }
    }
    val measure = Modifier.layout { measurable, constraints ->
        if (constraints.hasBoundedWidth && constraints.maxWidth != line) line = constraints.maxWidth
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    return AxBreaks(shown, measure)
}

/** [rememberAxBreaksRich]'s answer: the pieces as shown, the modifier that measures the line, and the plain string they spoke before. */
class AxBreaksRich(val shown: Rich, val measure: Modifier, val spoken: String)

/**
 * [rememberAxBreaks] for a [Rich] text (a sentence with bold runs, drawn by [RichText]): the same rule per piece, at an accessibility size
 * only. The text node must carry [Modifier.spokenAs] of [AxBreaksRich.spoken] so VoiceOver and the tests read the words without U+00AD.
 */
@Composable
fun rememberAxBreaksRich(pieces: Rich, style: TextStyle): AxBreaksRich {
    val plain = pieces.plain()
    if (!Gc.a11y.accessibilitySize || pieces.none { SoftHyphens.hasPoints(it.text) }) return AxBreaksRich(pieces, Modifier, plain)
    val measurer = rememberTextMeasurer()
    val merged = LocalTextStyle.current.merge(style)
    var line by remember { mutableIntStateOf(-1) }
    val shown = remember(pieces, merged, line) {
        if (line < 0) pieces else pieces.map { p -> p.copy(text = SoftHyphens.insert(p.text) { word -> measurer.measure(word, merged, softWrap = false, maxLines = 1).size.width > line }) }
    }
    val measure = Modifier.layout { measurable, constraints ->
        if (constraints.hasBoundedWidth && constraints.maxWidth != line) line = constraints.maxWidth
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    return AxBreaksRich(shown, measure, plain)
}

/** What VoiceOver and the tests read stays the dictionary string, also when the shown text carries soft hyphens. */
fun Modifier.spokenAs(original: String, shown: String): Modifier =
    if (original == shown) this else semantics { text = AnnotatedString(original) }

/**
 * The text layer's one helper for row titles, labels, segments and section heads (D81 §4): a Material [Text] of [text] that may break
 * at the curated points at an accessibility size, read as the dictionary string.
 */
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
    val breaks = rememberAxBreaks(text, style)
    Text(
        breaks.shown, modifier.then(breaks.measure).spokenAs(text, breaks.shown),
        style = style, color = color, textAlign = textAlign, maxLines = maxLines, overflow = overflow, onTextLayout = onTextLayout,
    )
}
