package dev.garmincoach.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.garmincoach.mobile.text.Mark
import dev.garmincoach.mobile.text.Piece
import dev.garmincoach.mobile.text.Rich
import dev.garmincoach.mobile.text.plain
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * D89: a mark never ends a line whose word starts the next. Skia's wrapper treats an inline placeholder as a word of its own, so the old
 * build splits at some widths; the slot build (one no-break space, widened by letterSpacing, the mark drawn afterwards) never does.
 */
@OptIn(ExperimentalTestApi::class)
class RichTextMarkJoinTest {
    private val because: Rich = listOf(Piece("Vooral door "), Piece("HRV onder je normaal", bold = true, mark = Mark.HRV), Piece("."))
    private val twoMovers: Rich = listOf(
        Piece("Vooral door "), Piece("HRV", bold = true, mark = Mark.HRV), Piece(" en "), Piece("slaapscore", bold = true, mark = Mark.SLEEP), Piece("."),
    )

    private fun layouts(a11y: PlatformA11y, rich: Rich, widths: IntRange): Map<Int, TextLayoutResult> {
        val out = mutableMapOf<Int, TextLayoutResult>()
        runDesktopComposeUiTest(480, 800) {
            var w by mutableStateOf(widths.first)
            setContent {
                GcTheme(darkOverride = false, a11yOverride = a11y) {
                    Box(Modifier.width(w.dp).testTag("box")) { RichText(rich, Gc.type.body, modifier = Modifier.testTag("rt")) }
                }
            }
            for (x in widths) {
                w = x
                waitForIdle()
                val got = mutableListOf<TextLayoutResult>()
                onNodeWithTag("rt", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(got)
                out[x] = got.single()
            }
        }
        return out
    }

    private fun assertJoined(label: String, rich: Rich, all: Map<Int, TextLayoutResult>) {
        val offsets = buildMarkedText(rich, Color.Black, null, Color.Black) { TextUnit.Unspecified }.second.map { it.offset }
        assertTrue(offsets.isNotEmpty(), "the line has marks")
        all.forEach { (w, l) ->
            offsets.forEach { i ->
                assertEquals(l.getLineForOffset(i), l.getLineForOffset(i + 1), "$label at $w dp the slot at $i and its word share a line: ${l.layoutInput.text.text}")
            }
        }
    }

    @Test
    fun `the because line keeps its mark with its word at default size`() = assertJoined("default", because, layouts(PlatformA11y(), because, 120..402))

    @Test
    fun `the because line keeps its mark with its word at AX5`() = assertJoined("ax5", because, layouts(PlatformA11y.Ax5, because, 120..402))

    @Test
    fun `a two mover line keeps both marks with their words at AX5`() = assertJoined("two", twoMovers, layouts(PlatformA11y.Ax5, twoMovers, 120..402))

    @Test
    fun `the slot is in the laid out text but not in the plain text`() {
        val l = layouts(PlatformA11y(), because, 300..300).getValue(300)
        assertEquals(1, l.layoutInput.text.text.count { it == MarkSlotChar })
        assertTrue(MarkSlotChar !in because.plain())
    }

    @Test
    fun `the old placeholder build does split a mark from its word at some AX5 width`() {
        var split: Int? = null
        runDesktopComposeUiTest(480, 800) {
            setContent {
                GcTheme(darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                    val measurer = rememberTextMeasurer()
                    val style: TextStyle = Gc.type.body
                    val text = buildAnnotatedString {
                        append("Vooral door ")
                        appendInlineContent("m", " ")
                        append("HRV onder je normaal.")
                    }
                    val at = "Vooral door ".length
                    val ph = listOf(AnnotatedString.Range(Placeholder(0.9.em, 0.9.em, PlaceholderVerticalAlign.TextCenter), at, at + 1))
                    val px = androidx.compose.ui.platform.LocalDensity.current.density
                    for (w in 120..402) {
                        val r = measurer.measure(text, style, constraints = Constraints(maxWidth = (w * px).toInt()), placeholders = ph)
                        if (r.getLineForOffset(at) != r.getLineForOffset(at + 1)) { split = w; break }
                    }
                }
            }
        }
        println("old placeholder build splits the mark from its word at ${split} dp (AX5, body)")
        assertTrue(split != null, "the old placeholder build splits at some width: that is D89's reason")
    }
}
