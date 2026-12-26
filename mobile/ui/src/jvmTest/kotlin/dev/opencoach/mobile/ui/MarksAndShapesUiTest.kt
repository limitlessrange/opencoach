package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.Segmented
import dev.opencoach.mobile.ui.components.TOGGLE_BOX_TAG
import dev.opencoach.mobile.ui.components.ToggleKind
import dev.opencoach.mobile.ui.components.labelColumnWidth
import dev.opencoach.mobile.ui.screens.settings.ConfirmActions
import dev.opencoach.mobile.ui.screens.settings.STATE_SQUARE_TAG
import dev.opencoach.mobile.ui.screens.settings.StateLine
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #323 / #327 design review (S13, S14, N2) and code review C7: a mark stands level with the FIRST line of its words, words in a control's shape are at
 * most `button`, and a column of labels follows its longest label once text is larger. Measured boxes and the size the text layer laid out. Synthetic words.
 */
@OptIn(ExperimentalTestApi::class)
class MarksAndShapesUiTest {
    private fun run(width: Int, a11y: PlatformA11y?, content: @Composable () -> Unit, then: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(480, 2400) {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.width(width.dp)) { content() } }
            }
        }
        waitForIdle()
        then()
    }

    private fun ComposeUiTest.layoutOf(text: String): Pair<SemanticsNode, TextLayoutResult> {
        val node = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first()
        val out = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return node to out.first()
    }

    private fun ComposeUiTest.assertMarkAtFirstLine(markTag: String, text: String, what: String) {
        val (node, layout) = layoutOf(text)
        val first = node.boundsInRoot.top + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
        val mark = onNodeWithTag(markTag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val density = node.layoutInfo.density.density
        // 2.5: a mark taller than its line cannot go above the top of its row (tickTop clamps at 0), so it may stand up to 2 pt low.
        assertTrue(abs((mark.top + mark.bottom) / 2f - first) <= 2.5f * density, "$what: mark mid ${(mark.top + mark.bottom) / 2f}, first line mid $first")
    }

    // ---- S14: the state square at the first line ----

    @Test
    fun `the state square stands level with the first line of one line and of wrapped words at AX1 and AX5`() {
        for (a in listOf(PlatformA11y.Ax1, PlatformA11y.Ax5)) {
            run(393, a, { StateLine(true, "Verbonden", Gc.type.subheadRegular, Gc.colors.ink2) }) { assertMarkAtFirstLine(STATE_SQUARE_TAG, "Verbonden", "$a one line") }
            run(240, a, { StateLine(true, "Verbonden met de server van thuis", Gc.type.subheadRegular, Gc.colors.ink2) }) {
                val (_, l) = layoutOf("Verbonden met de server van thuis")
                assertTrue(l.lineCount > 1, "wrapped: ${l.lineCount}")
                assertMarkAtFirstLine(STATE_SQUARE_TAG, "Verbonden met de server van thuis", "$a wrapped")
            }
        }
    }

    // ---- N2: the checkbox of a toggle row ----

    @Test
    fun `the checkbox box grows with the words and is centred on the first line of the headline at AX1 and AX5`() {
        for (a in listOf(PlatformA11y.Ax1, PlatformA11y.Ax5)) {
            val head = "Niet alles ingevuld voor vandaag en gisteren"
            run(300, a, { GcToggleRow(head, false, {}, kind = ToggleKind.Checkbox) }) {
                val (_, l) = layoutOf(head)
                assertTrue(l.lineCount > 1, "wrapped: ${l.lineCount}")
                assertMarkAtFirstLine(TOGGLE_BOX_TAG, head, "$a")
                val box = onNodeWithTag(TOGGLE_BOX_TAG, useUnmergedTree = true).fetchSemanticsNode()
                val density = box.layoutInfo.density.density
                assertTrue(box.boundsInRoot.width >= 20f * density * 1.2f, "$a: the box grows with the text: ${box.boundsInRoot.width}")
            }
        }
    }

    @Test
    fun `at the default size the checkbox keeps Material's own box and room`() =
        run(300, null, { GcToggleRow("Niet alles ingevuld", false, {}, kind = ToggleKind.Checkbox) }) {
            assertEquals(0, onAllNodesWithTagCount(TOGGLE_BOX_TAG), "no grown box at the default size")
        }

    private fun ComposeUiTest.onAllNodesWithTagCount(tag: String) =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    // ---- S13: words in a control's shape ----

    private fun sizeOf(text: String, then: ComposeUiTest.(Float) -> Unit): ComposeUiTest.() -> Unit = { then(layoutOf(text).second.layoutInput.style.fontSize.value) }

    @Test
    fun `the words of a segmented control are at most button at AX5 and are not changed at the default size`() {
        var limit = 0f
        var plain = 0f
        run(393, PlatformA11y.Ax5, { limit = Gc.type.button.fontSize.value; Segmented(listOf("Ontbijt", "Lunch"), 0, {}, a11yLabel = "x") }, sizeOf("Lunch") { assertTrue(it <= limit, "Lunch $it over button $limit") })
        run(393, PlatformA11y.Ax5, { Segmented(listOf("Ontbijt", "Lunch"), 0, {}, compact = true, a11yLabel = "x") }, sizeOf("Lunch") { assertTrue(it <= limit, "compact Lunch $it over button $limit") })
        run(393, null, { plain = Gc.type.subheadRegular.fontSize.value; Segmented(listOf("Ontbijt", "Lunch"), 0, {}, a11yLabel = "x") }, sizeOf("Lunch") { assertEquals(plain, it, "default size untouched") })
    }

    @Test
    fun `the verb of a confirm card is at most button at AX5`() {
        var limit = 0f
        run(393, PlatformA11y.Ax5, { limit = Gc.type.button.fontSize.value; ConfirmActions("Verwijderen", {}, {}) }, sizeOf("Verwijderen") { assertTrue(it <= limit, "verb $it over button $limit") })
    }

    // ---- C9: the track's one size comes from the text layer's fittedTogether ----

    @Test
    fun `the answers of a track are one size at AX5 on the narrowest phone, the chosen one too, and not larger than button`() {
        val options = listOf("Overgeslagen", "Ja", "Nee")
        var limit = 0f
        val sizes = options.indices.map { chosen ->
            var s = 0f
            run(288, PlatformA11y.Ax5, { limit = Gc.type.button.fontSize.value; dev.opencoach.mobile.ui.components.Track(options, chosen, {}, "x") }, sizeOf(options[0]) { s = it })
            s
        }
        assertTrue(sizes.all { it <= limit }, "not larger than button: $sizes of $limit")
        assertTrue(sizes.max() - sizes.min() < 0.1f, "the long word is one size whether it is chosen or not: $sizes")
        run(288, PlatformA11y.Ax5, { dev.opencoach.mobile.ui.components.Track(options, 1, {}, "x") }, sizeOf("Ja") { ja ->
            assertEquals(sizes[0], ja, 0.1f, "the short answers are the long one's size")
        })
    }

    // ---- C7: a column of labels follows its longest label once text is larger ----

    private fun column(a11y: PlatformA11y?, label: String): Dp {
        var w = 0.dp
        run(393, a11y, { w = labelColumnWidth(label, Gc.type.subhead) }) { }
        return w
    }

    @Test
    fun `the label column is 86 at the default size and holds its label plus 12 at xxxl`() {
        assertEquals(86.dp, column(null, "Al bekend"))
        assertEquals(86.dp, column(null, "Een veel te lang label voor deze kolom"), "the default size does not measure")
        val long = "Wat de coach weet"
        assertTrue(column(XxxLarge, long) > 86.dp, "xxxl: ${column(XxxLarge, long)}")
        assertTrue(column(XxxLarge, "Al") == 86.dp, "a short label never goes under 86")
    }
}
