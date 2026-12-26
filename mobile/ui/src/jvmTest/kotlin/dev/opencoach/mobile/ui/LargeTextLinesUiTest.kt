package dev.opencoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.HealLine
import dev.opencoach.mobile.text.HealingLineModel
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.text.Piece
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.LocalTextLayoutProbe
import dev.opencoach.mobile.ui.components.RichText
import dev.opencoach.mobile.ui.components.UpdatedButton
import dev.opencoach.mobile.ui.screens.today.SpotRows
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import dev.opencoach.mobile.ui.theme.TextStyleKey
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #312 and #317: where lines break on Vandaag at a large text size or on a narrow phone. */
@OptIn(ExperimentalTestApi::class)
class LargeTextLinesUiTest {
    private fun TextLayoutResult.lines(): List<String> = (0 until lineCount).map { layoutInput.text.text.substring(getLineStart(it), getLineEnd(it)) }

    private fun TextLayoutResult.lineOf(word: String): Int = getLineForOffset(layoutInput.text.text.indexOf(word))

    private fun assertNoLineStartsWithADot(where: String, l: TextLayoutResult) =
        assertTrue(l.lines().none { it.trim().startsWith("·") }, "$where: a line starts with a dot: ${l.lines()}")

    /** The layout of the probed text [name] in [content], once per width of [widths]. */
    private fun sweep(widths: IntProgression, name: String, a11y: PlatformA11y?, content: @androidx.compose.runtime.Composable () -> Unit): Map<Int, TextLayoutResult> {
        val out = mutableMapOf<Int, TextLayoutResult>()
        var last: TextLayoutResult? = null
        runDesktopComposeUiTest(480, 1600) {
            var w by mutableStateOf(widths.first - 1)
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                    CompositionLocalProvider(LocalLang provides Lang.NL, LocalTextLayoutProbe provides { text, layout -> if (text == name) last = layout }) {
                        key(w) { Box(Modifier.width(w.dp)) { content() } }
                    }
                }
            }
            for (x in widths) {
                last = null
                w = x
                waitForIdle()
                out[x] = checkNotNull(last) { "$name was not drawn at $x" }
            }
        }
        return out
    }

    private val spot = HealLine("calf", Mark.MILD, "Rechter bovenste kuit", "PAIN", "dag 4", "Op schema", null, emptyList(), "gesproken")

    @Test
    fun `a spot row of Je lijf never starts a line with the dot`() {
        sweep(240..393, spot.part, null) { SpotRows(HealingLineModel(listOf(spot), null, null), {}, rule = false) }
            .forEach { (w, l) -> assertNoLineStartsWithADot("$w", l) }
    }

    @Test
    fun `at an accessibility size a spot row has its parts under each other without dots and breaks no word`() {
        val knee = spot.copy(name = "Linkerknie", day = "dag 2", word = "Gaat beter")
        listOf("Linkerknie", "dag 2", "Gaat beter").forEachIndexed { i, part ->
            sweep(320..393, "${knee.part}:$i", PlatformA11y.Ax5) { SpotRows(HealingLineModel(listOf(knee), null, null), {}, rule = false) }.forEach { (w, l) ->
                assertTrue("·" !in l.layoutInput.text.text, "$w: ${l.lines()}")
                // on 320 "Linkerknie" itself is wider than its line and breaks between its two words; where it fits it stays whole
                if (w == 393) assertEquals(listOf(part), l.lines(), "$w")
            }
        }
    }

    @Test
    fun `at an accessibility size the mark of a spot stands beside its name`() = runDesktopComposeUiTest(320, 1200) {
        var name: TextLayoutResult? = null
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalTextLayoutProbe provides { text, l -> if (text == "${spot.part}:0") name = l }) {
                    SpotRows(HealingLineModel(listOf(spot), null, null), {}, rule = false)
                }
            }
        }
        waitForIdle()
        val mark = onNodeWithTag(TodayTags.SPOT_MARK + spot.part, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val first = checkNotNull(name).getLineBottom(0)
        assertTrue(mark.bottom < first + 12, "$mark and a first line of $first")
    }

    @Test
    fun `at an accessibility size the parts of a row's value stand under each other without the dot`() {
        listOf("Automatisch", "Volt").forEach { part ->
            sweep(280..353 step 24, part, PlatformA11y.Ax5) { GcListItem("Weergave", value = "Automatisch · Volt", onClick = {}) }
                .forEach { (w, l) -> assertEquals(part, l.layoutInput.text.text, "$w") }
        }
    }

    @Test
    fun `a value or a second line of a row never starts a line with the dot`() {
        val value = "Automatisch${Char(0xA0)}· Volt"
        sweep(200..320, value, null) { GcListItem("Weergave", value = "Automatisch · Volt", onClick = {}) }.forEach { (w, l) -> assertNoLineStartsWithADot("$w", l) }
    }

    @Test
    fun `a spot row of the check-in never starts a line with the dot`() {
        val answered = CheckinHarness.statusWith(listOf(CheckinHarness.ANKLE), mapOf(CheckinHarness.ANKLE to "SAME"), energy = 3, done = true)
        listOf(320, 340, 360, 393).forEach { width ->
            val found = mutableMapOf<String, TextLayoutResult>()
            runDesktopComposeUiTest(width, 6000) {
                setContent {
                    CompositionLocalProvider(LocalTextLayoutProbe provides { text, layout -> found[text] = layout }) {
                        CheckinHarness.Today(answered, mutableMapOf(), mutableListOf(), a11y = PlatformA11y.Ax5)
                    }
                }
                waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_JOURNAL).isNotEmpty() }
                onAllNodes(hasText("Wijzig") and hasClickAction()).onFirst().performClick()
                waitUntil(timeoutMillis = 10_000) { "check:${CheckinHarness.ANKLE}" in found }
                waitForIdle()
            }
            assertNoLineStartsWithADot("$width", found.getValue("check:${CheckinHarness.ANKLE}"))
        }
    }

    private val ask = "Bespreek het met de coach"

    @Test
    fun `a button label that wraps takes its chevron along at an ordinary size`() {
        listOf(null, XxxLarge).forEach { a11y ->
            val all = sweep(130..360, ask, a11y) { GcButton(ask, {}, chevron = true) }
            var wrapped = 0
            var one = 0
            all.forEach { (w, l) ->
                if (l.lineCount == 1 && l.layoutInput.text.text == ask) one++ else {
                    wrapped++
                    assertTrue(l.layoutInput.text.text.endsWith("›"), "$w: the chevron is part of the text: ${l.lines()}")
                    assertTrue(l.lines().last().any(Char::isLetter), "$w: the chevron stands with a word: ${l.lines()}")
                    // #320: as large as the chevron of a one-line button and of the rows around it (18, grown with the text), not a small one
                    val box = checkNotNull(l.placeholderRects.single()) { "$w: the chevron has a place" }
                    val size = 18f * (a11y ?: PlatformA11y()).scale(TextStyleKey.Body).coerceIn(1f, 2f)
                    assertEquals(size, box.width, 1f, "$w: the chevron's width")
                    assertEquals(size, box.height, 1f, "$w: the chevron's height")
                }
            }
            assertTrue(wrapped > 0 && one > 0, "both shapes are seen: $wrapped wrapped, $one on one line")
            assertEquals(ask, all.getValue(360).layoutInput.text.text, "one line: the chevron stays its own icon")
        }
    }

    private val updated = " · Bijgewerkt 21:38"

    @Test
    fun `the time of the date line goes to the next line together with its word`() {
        listOf(null, XxxLarge).forEach { a11y ->
            sweep(200..393, updated, a11y) { UpdatedButton(updated, false, {}, lead = "Zondag 22 november") }
                .forEach { (w, l) -> assertEquals(l.lineOf("Bijgewerkt"), l.lineOf("21:38"), "$w: ${l.lines()}") }
        }
    }

    @Test
    fun `a pair wider than the line is left to break at its space`() {
        val l = sweep(300..300, updated, PlatformA11y.Ax5) { UpdatedButton(updated, false, {}, lead = "Zondag 22 november") }.getValue(300)
        assertTrue("Bijgewerkt 21:38" in l.layoutInput.text.text.replace("\n", " "), "the space stays an ordinary one: ${l.lines()}")
    }

    @Test
    fun `a mark is still drawn where the text layer had to change the text`() = runDesktopComposeUiTest(300, 1400) {
        val rich = listOf(Piece("Body Battery 31", bold = true, mark = Mark.BB), Piece(" (je energievoorraadberekening): je lijf is toe aan slaap."))
        var hue = Color.Unspecified
        var drawn = ""
        var layout: TextLayoutResult? = null
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                hue = Gc.colors.bb
                Box(Modifier.width(300.dp).background(Gc.colors.surface).testTag("box")) { RichText(rich, Gc.type.body, onTextLayout = { layout = it; drawn = it.layoutInput.text.text }) }
            }
        }
        waitForIdle()
        assertTrue("-" in drawn, "the case needs a drawn hyphen: $drawn")
        val found = pixels(hue)
        assertTrue(found.size > 20, "the triangle is drawn in its hue: ${found.size} pixels")
        val line = checkNotNull(layout)
        assertTrue(found.maxOf { it.second } <= line.getLineBottom(0), "it stands on the first line, not on the words below it")
        assertTrue(found.maxOf { it.first } < line.getBoundingBox(drawn.indexOf('B')).left + 1f, "and before the first letter")
        assertTrue(found.maxOf { it.first } - found.minOf { it.first } < line.getLineBottom(0), "in the size of a mark")
    }

    /** Every pixel (x, y) of the box in exactly [colour]. */
    private fun ComposeUiTest.pixels(colour: Color): List<Pair<Int, Int>> {
        val px = onNodeWithTag("box").captureToImage().toPixelMap()
        return (0 until px.height).flatMap { y -> (0 until px.width).filter { x -> px[x, y] == colour }.map { it to y } }
    }
}
