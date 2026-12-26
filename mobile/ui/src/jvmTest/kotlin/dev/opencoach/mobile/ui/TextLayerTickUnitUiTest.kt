package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.components.TEXT_TICK_TAG
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #323 in the text layer: a number stays with its unit once the text is larger than the default, and a typed "✓ " is the drawn tick at an accessibility
 * size. What is spoken and what tests find stays the original text. Synthetic words only.
 */
@OptIn(ExperimentalTestApi::class)
class TextLayerTickUnitUiTest {
    private val nbsp = Char(0xA0)

    private fun show(width: Int, a11y: PlatformA11y?, text: String, maxLines: Int = Int.MAX_VALUE, then: androidx.compose.ui.test.ComposeUiTest.(SemanticsNode, TextLayoutResult) -> Unit) =
        runDesktopComposeUiTest(480, 1600) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.width(width.dp)) { Text(text, style = Gc.type.body, maxLines = maxLines) } }
                }
            }
            waitForIdle()
            val node = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull() ?: error("the original text is not found: $text")
            val out = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            then(node, out.single())
        }

    private fun TextLayoutResult.shown() = layoutInput.text.text

    // ---- number + unit ----

    @Test
    fun `a number and its unit are bound by a no-break space at the large sizes, and the text found is the original`() {
        for (a11y in listOf(XxxLarge, PlatformA11y.Ax5)) show(600, a11y, "Rust 90 min en 2.250 kcal vandaag") { node, l ->
            assertTrue(l.shown().contains("90${nbsp}min") && l.shown().contains("2.250${nbsp}kcal"), "bound: ${l.shown()}")
            assertEquals("Rust 90 min en 2.250 kcal vandaag", node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }, "spoken: the plain spaces")
        }
    }

    @Test
    fun `at the default size the text is untouched`() =
        show(600, null, "Rust 90 min en 2.250 kcal vandaag") { _, l -> assertEquals("Rust 90 min en 2.250 kcal vandaag", l.shown()) }

    @Test
    fun `a word that is not a unit is not bound`() =
        show(600, PlatformA11y.Ax5, "Met 3 mensen op pad") { _, l -> assertEquals("Met 3 mensen op pad", l.shown()) }

    @Test
    fun `one long food name with a unit in it keeps its number with its unit and is not made smaller than its role or cut`() {
        val text = "Ovengebakken zalmfilet met geroosterde groenten 250 g"
        show(260, PlatformA11y.Ax5, text) { _, l ->
            val lines = (0 until l.lineCount).map { l.shown().substring(l.getLineStart(it), l.getLineEnd(it)).trim() }
            assertTrue(lines.none { it.endsWith("250") }, "250 and g on one line: $lines")
            assertTrue(lines.any { it.endsWith("250${nbsp}g") }, "the unit ends a line with its number: $lines")
            assertTrue(l.layoutInput.style.fontSize.value >= 40f, "not made smaller by the binding: ${l.layoutInput.style.fontSize}")
        }
    }

    @Test
    fun `a number and unit wider than its line breaks as before and nothing is cut`() =
        show(120, PlatformA11y.Ax5, "1.234.567.890,5 kilogram 9999999 kcal") { _, l ->
            val invisible = setOf(0x200B, 0xAD, 0x2060, 0xA0, ' '.code, '-'.code)
            assertTrue(l.shown().filter { it.code !in invisible }.contains("1.234.567.890,5"), "every character is drawn: ${l.shown()}")
            assertTrue(l.shown().filter { it.code !in invisible }.endsWith("9999999kcal"), "the end is drawn: ${l.shown()}")
        }

    // ---- "·" with its word, a day with its month, a date range that is too wide, "Belasting 7 dagen" (the review of #323: one binding step) ----

    private fun TextLayoutResult.lines() = (0 until lineCount).map { shown().substring(getLineStart(it), getLineEnd(it)).trim() }

    @Test
    fun `a dot stays with the word before it once the text is larger than the default and the spoken text keeps its plain space`() {
        for (a11y in listOf(XxxLarge, PlatformA11y.Ax5)) show(600, a11y, "Vorige week · 16 – 22 nov · 3 trainingen") { node, l ->
            assertTrue(l.shown().contains("week$nbsp·") && l.shown().contains("nov$nbsp·"), "the space before each dot is a no-break one: ${l.shown().replace(nbsp, '_')}")
            assertEquals("Vorige week · 16 – 22 nov · 3 trainingen", node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }, "spoken: plain")
        }
        show(600, null, "Vorige week · 16 – 22 nov") { _, l -> assertTrue(!l.shown().contains("$nbsp·"), "the default size is untouched: ${l.shown().replace(nbsp, '_')}") }
    }

    @Test
    fun `no line starts with a dot in a narrow column at the largest size`() =
        show(250, PlatformA11y.Ax5, "Vorige week · 16 – 22 nov · 3 keer · dan · ma") { _, l ->
            assertTrue(l.lines().none { it.startsWith("·") }, "no line starts with the dot: ${l.lines()}")
        }

    @Test
    fun `a day stays with its month in Dutch and English, short and full`() {
        for (text in listOf("Sinds 1 mei is het beter", "Sinds 3 december is het beter", "Since 13 Nov it was better", "Since 3 December it was better")) {
            show(600, PlatformA11y.Ax5, text) { _, l ->
                val day = Regex("\\d{1,2}${nbsp}[A-Za-z]+").find(l.shown())
                assertTrue(day != null, "the day and its month are bound: ${l.shown().replace(nbsp, '_')}")
            }
        }
        show(600, null, "Sinds 1 mei is het beter") { _, l -> assertEquals("Sinds 1 mei is het beter", l.shown(), "the default size is untouched") }
    }

    @Test
    fun `a date range too wide for its line breaks only after its dash`() =
        show(350, PlatformA11y.Ax5, "van 16 – 22 november tot dan") { _, l ->
            val lines = l.lines()
            assertTrue(lines.size > 1, "the range is wider than the line: $lines")
            assertTrue(lines.none { it.endsWith("16") || it.endsWith("22") }, "never between a number and its dash or its month: $lines")
            assertTrue(lines.any { it.contains("22${nbsp}november") }, "the second day stays with its month: $lines")
            assertTrue(lines.any { it.contains("16${nbsp}–") }, "the dash stays with the first day: $lines")
        }

    @Test
    fun `Belasting 7 dagen breaks before the 7 and Belasting 210 stays together`() {
        show(600, PlatformA11y.Ax5, "Belasting 7 dagen en belasting 210 gisteren") { _, l ->
            assertTrue(l.shown().contains("7${nbsp}dagen"), "the number stays with its unit: ${l.shown().replace(nbsp, '_')}")
            assertTrue(l.shown().contains("Belasting 7"), "no binding between the word and the 7 when a unit follows: ${l.shown().replace(nbsp, '_')}")
            assertTrue(l.shown().contains("belasting${nbsp}210"), "a bare number still stays with the word: ${l.shown().replace(nbsp, '_')}")
        }
    }

    @Test
    fun `a long typed note with dots and dates is neither made smaller nor cut`() {
        val note = "Zeer lange notitie zonder einde · gisteren 1 mei · maar morgen weer · 90 minuten · en nog veel meer · tot 3 december"
        show(300, PlatformA11y.Ax5, note) { _, l ->
            assertEquals(note, l.shown().replace(nbsp, ' ').replace(Regex("[\\u00AD\\u200B\\u2060]|-\\u00AD"), ""), "every character is there, nothing is cut: ${l.shown().replace(nbsp, '_')}")
            assertEquals(53f, l.layoutInput.style.fontSize.value, 0.01f, "no smaller than its role: ${l.layoutInput.style.fontSize}")
        }
    }

    // ---- the drawn tick ----

    @Test
    fun `at an accessibility size a typed tick is drawn once, level with the first line, and nothing is spoken twice`() {
        val text = "✓ Gedaan vandaag en gisteren ook nog"
        runDesktopComposeUiTest(480, 1600) {
            setContent { GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) { CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.width(300.dp)) { Text(text, style = Gc.type.body) } } } }
            waitForIdle()
            val ticks = onAllNodes(hasTestTag(TEXT_TICK_TAG), useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(1, ticks.size, "one drawn tick")
            assertEquals(null, ticks.single().config.getOrNull(SemanticsProperties.ContentDescription), "the tick says nothing")
            val node = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first()
            assertEquals(text, node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }, "the text found and spoken is the typed text, once")
            val out = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            val first = out.single()
            val centre = ticks.single().boundsInRoot.center.y
            assertTrue(centre >= node.boundsInRoot.top && centre <= node.boundsInRoot.top + first.getLineBottom(0), "the tick $centre is on the first line (to ${node.boundsInRoot.top + first.getLineBottom(0)})")
            assertTrue(first.lineCount > 1, "the text wraps, so a mark off its first line would show")
        }
    }

    @Test
    fun `a typed tick followed by a no-break space is drawn as the tick too at an accessibility size`() {
        runDesktopComposeUiTest(480, 800) {
            setContent { GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) { CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.width(400.dp)) { Text("✓${nbsp}Gedaan", style = Gc.type.body) } } } }
            waitForIdle()
            assertEquals(1, onAllNodes(hasTestTag(TEXT_TICK_TAG), useUnmergedTree = true).fetchSemanticsNodes().size, "one drawn tick")
        }
    }

    @Test
    fun `at the default size a typed tick stays typed and nothing is drawn`() {
        runDesktopComposeUiTest(480, 800) {
            setContent { GcTheme(regular = false, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.width(300.dp)) { Text("✓ Gedaan vandaag", style = Gc.type.body) } } } }
            waitForIdle()
            assertEquals(0, onAllNodes(hasTestTag(TEXT_TICK_TAG), useUnmergedTree = true).fetchSemanticsNodes().size)
            assertEquals(1, onAllNodesWithText("✓ Gedaan vandaag", useUnmergedTree = true).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun `a text of one line only keeps its typed tick at an accessibility size`() {
        runDesktopComposeUiTest(480, 800) {
            setContent { GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) { CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.width(300.dp)) { Text("✓ Gedaan", style = Gc.type.body, maxLines = 1) } } } }
            waitForIdle()
            assertEquals(0, onAllNodes(hasTestTag(TEXT_TICK_TAG), useUnmergedTree = true).fetchSemanticsNodes().size)
        }
    }
}
