package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.text.LearningRow
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.ui.components.BandRow
import dev.opencoach.mobile.ui.components.Chip
import dev.opencoach.mobile.ui.components.GcDayPager
import dev.opencoach.mobile.ui.components.LearningRows
import dev.opencoach.mobile.ui.components.Metric
import dev.opencoach.mobile.ui.screens.energy.OwnActivityFields
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #327: at the largest text size a bold name or value is as large as the plain text beside it, so a value no longer stands in a column
 * beside its name: it stands under it; a word inside a control's shape stays at most the `button` size; a pager's day breaks after its dot only.
 * Measured boxes and sizes, never a picture. Synthetic values only.
 */
@OptIn(ExperimentalTestApi::class)
class LargeTextBoldUiTest {
    private fun ComposeUiTest.show(a11y: PlatformA11y?, content: @Composable () -> Unit) {
        setContent { GcTheme(darkOverride = false, a11yOverride = a11y) { CompositionLocalProvider(LocalLang provides Lang.NL) { content() } } }
        waitForIdle()
    }

    private fun ComposeUiTest.node(text: String): SemanticsNode = onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull() ?: error("no text $text")

    private fun SemanticsNode.box(): Rect = boundsInRoot

    private fun SemanticsNode.size(): Float {
        val out = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return (out.firstOrNull() ?: error("no layout")).layoutInput.style.fontSize.value
    }

    private val learning = listOf(LearningRow(Mark.SLEEP, "Slaap", 0.4f, "3 van 7 nachten"))

    @Test
    fun `at the largest size a learning row has its count under its name and the name has the line`() = runDesktopComposeUiTest(320, 900) {
        show(PlatformA11y.Ax5) { LearningRows(learning) }
        val name = node("Slaap").box()
        val count = node("3 van 7 nachten").box()
        assertTrue(count.top >= name.bottom - 1f, "the count ${count.top} is under the name ${name.bottom}")
        assertTrue(name.width >= 100f * density.density, "the name has the line, not a column: ${name.width}")
    }

    @Test
    fun `at the usual size a learning row keeps name bar and count in one row`() = runDesktopComposeUiTest(393, 400) {
        show(null) { LearningRows(learning) }
        val name = node(" Slaap").box()
        val count = node("  3 van 7 nachten").box()
        assertTrue(count.top < name.bottom && name.top < count.bottom, "one row: $name $count")
    }

    @Composable
    private fun band() = BandRow(Metric.SLEEP, "Slaap", "7,2", null, strip = {}, word = "boven je normaal", arrow = 1, points = "19 van 30 punten")

    @Test
    fun `at the largest size a band row has its value under its name and its points under its word`() = runDesktopComposeUiTest(320, 1400) {
        show(PlatformA11y.Ax5) { band() }
        // No typed space before the name here: a gap, so its lines share one edge (#323).
        val name = node("Slaap").box()
        val value = node("7,2").box()
        assertTrue(value.top >= name.bottom - 1f, "the value ${value.top} is under the name ${name.bottom}")
        val word = node("▲ boven je normaal").box()
        val points = node("19 van 30 punten").box()
        assertTrue(word.width >= 100f * density.density, "the word has the line, not a column: ${word.width}")
        assertTrue(points.top >= word.bottom - 1f, "the points ${points.top} are under the word ${word.bottom}")
        assertEquals(word.left, points.left, 1f, "the points start where the word starts, not at the far end of a row")
        assertTrue(name.width >= 100f * density.density, "the name has the line, not a column: ${name.width}")
    }

    @Test
    fun `at the usual size a band row keeps the value beside its name`() = runDesktopComposeUiTest(393, 600) {
        show(null) { band() }
        val name = node(" Slaap").box()
        val value = node("7,2").box()
        assertTrue(value.top < name.bottom && name.top < value.bottom, "beside each other: $name $value")
    }

    @Test
    fun `the word of a chip is at most the button size at the largest size and the subhead size at the usual one`() {
        runDesktopComposeUiTest(393, 600) {
            show(PlatformA11y.Ax5) { Chip("Een dutje") {} }
            assertTrue(node("Een dutje").size() <= 40f + 0.01f, "inside the shape: at most button (40), was ${node("Een dutje").size()}")
        }
        runDesktopComposeUiTest(393, 600) {
            show(null) { Chip("Een dutje") {} }
            assertEquals(15f, node("Een dutje").size(), 0.01f, "the usual size is untouched")
        }
    }

    @Composable
    private fun ownFields() = androidx.compose.foundation.layout.Column { OwnActivityFields("", {}, null, {}, null, null) }

    @Test
    fun `on an Energie sheet at the largest size no label is smaller than the line under its field and at the usual size nothing moves`() {
        val words = Lang.NL.energy
        runDesktopComposeUiTest(393, 1400) {
            show(PlatformA11y.Ax5) { ownFields() }
            // The name field's own label is drawn inside the field and has no node of its own; the picture label is the same role.
            val label = node(words["energy.own.icon"]).size()
            val help = node(words["energy.own.nameHint"]).size()
            assertTrue(label >= help, "the label ($label) is at least the line under the field ($help)")
        }
        runDesktopComposeUiTest(393, 1400) {
            show(null) { ownFields() }
            assertEquals(15f, node(words["energy.own.icon"]).size(), 0.01f, "the usual size: the subhead")
            assertEquals(13f, node(words["energy.own.nameHint"]).size(), 0.01f, "the usual size: the footnote")
        }
    }

    @Test
    fun `the day of a pager has no ordinary space inside a part at the largest size and keeps its label at the usual one`() {
        val label = "di 1 dec · vandaag"
        // What is drawn (the text layout) and what a screen reader and a test find (the semantics text).
        fun texts(ax: Boolean): Pair<String, String> {
            var drawn = ""
            var spoken = ""
            runDesktopComposeUiTest(393, 600) {
                show(if (ax) PlatformA11y.Ax5 else null) { GcDayPager(label, {}, {}, "Vorige dag", "Volgende dag") }
                val node = onAllNodes(hasText("di", substring = true), useUnmergedTree = true).fetchSemanticsNodes().first()
                spoken = node.config[SemanticsProperties.Text].joinToString("") { it.text }
                val out = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
                drawn = (out.firstOrNull() ?: error("no layout")).layoutInput.text.text
            }
            return drawn to spoken
        }
        val (big, bigSpoken) = texts(true)
        assertEquals(2, big.split(' ').size, "one ordinary space, after the dot: ${big.replace(Char(0xA0), '_')}")
        assertEquals(label, big.replace(Char(0xA0), ' '), "the words are the same")
        assertEquals(label, bigSpoken, "a screen reader and a test find the plain label, no no-break space")
        assertEquals(label to label, texts(false), "the usual size draws the label as it is")
    }
}
