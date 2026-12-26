package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.text.SoftHyphens
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * #77, #87, #88: the app's text layer on real Archivo, at AX5 on the narrowest text column of a phone (303 pt): a word is never cut
 * without a sign, a sign at the end stays with its word, at the normal size nothing changes, what is read stays the original string.
 */
@OptIn(ExperimentalTestApi::class)
class TextLayerUiTest {
    private val nbsp = Char(0xA0)

    private class Drawn(val shown: String, val lines: List<String>, val fontSize: Float)

    private fun androidx.compose.ui.test.ComposeUiTest.draw(text: String, a11y: PlatformA11y?, widthDp: Int = 303): Drawn {
        var layout: TextLayoutResult? = null
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                Box(Modifier.width(widthDp.dp)) { Text(text, style = Gc.type.body, onTextLayout = { layout = it }) }
            }
        }
        waitForIdle()
        waitForIdle()
        val l = checkNotNull(layout) { "the text was laid out" }
        val shown = l.layoutInput.text.text
        val lines = (0 until l.lineCount).map { shown.substring(l.getLineStart(it), l.getLineEnd(it)) }
        return Drawn(shown, lines, l.layoutInput.style.fontSize.value)
    }

    private fun Drawn.words() = lines.map { it.replace(SoftHyphens.SHY.toString(), "") }

    @Test
    fun `at AX5 a word with points breaks with a drawn hyphen at the end of the line`() = runDesktopComposeUiTest(393, 1600) {
        val d = draw("Ovengebakken zalm", PlatformA11y.Ax5)
        assertTrue(d.lines.size >= 2, "the text wraps: ${d.lines}")
        assertTrue(d.words().first().trimEnd().endsWith("-"), "the first line ends with a drawn hyphen: ${d.words()}")
        assertEquals("Ovengebakken zalm", SoftHyphens.strip(d.shown))
        assertEquals(53f, d.fontSize, 0.5f, "a word with points keeps the size")
    }

    @Test
    fun `at AX5 a word without points that nearly fits gets the whole text a little smaller`() = runDesktopComposeUiTest(393, 1600) {
        val d = draw("Sperziebonen met een saus", PlatformA11y.Ax5)
        assertTrue(d.fontSize < 53f && d.fontSize >= 40f, "the one text is smaller but not under its floor: ${d.fontSize}")
        assertFalse(d.shown.contains("-"), "and the word stays whole: ${d.lines}")
        assertTrue(d.words().any { it.contains("Sperziebonen") }, "the word is on one line: ${d.words()}")
    }

    @Test
    fun `at AX5 a word that is too wide even at the floor is cut with a drawn hyphen`() = runDesktopComposeUiTest(393, 1600) {
        val d = draw("Zoeteaardappelstamppot", PlatformA11y.Ax5)
        assertEquals(40f, d.fontSize, 1f, "the floor is the AX3 size of body")
        assertTrue(d.shown.contains("-" + SoftHyphens.SHY), "cut with the drawn pair: ${d.lines}")
        assertTrue(d.words().dropLast(1).all { it.trimEnd().endsWith("-") }, "every line but the last ends with the hyphen: ${d.words()}")
        assertEquals("Zoeteaardappelstamppot", SoftHyphens.strip(d.shown))
    }

    /** #283: "(52–/75)" broke after the dash, at the usual size too. */
    @Test
    fun `a number range stays on one line at every width it fits`() = runDesktopComposeUiTest(393, 1600) {
        for ((a11y, widths) in listOf(null to (90..200 step 7), PlatformA11y.Ax5 to (250..353 step 11))) for (w in widths) {
            val d = draw("Lager dan normaal (52–75) en 8–12 dagen", a11y, widthDp = w)
            val lines = d.lines.map { it.replace(Char(0x2060).toString(), "") }
            assertTrue(lines.any { "(52–75)" in it } && lines.any { "8–12" in it }, "${a11y != null} $w: $lines")
        }
        onNode(hasText("Lager dan normaal (52–75) en 8–12 dagen"), useUnmergedTree = true).assertExists()
    }

    /** p1-app-rulings: an address breaks after "/" "." ":" "_" "@" and nowhere else, and it is read as it was. */
    @Test
    fun `an address wider than its line breaks after its own signs`() = runDesktopComposeUiTest(393, 1600) {
        val address = "https://coach.voorbeeld.nl/pad"
        val d = draw(address, PlatformA11y.Ax5)
        val lines = d.lines.map { it.replace(Char(0x200B).toString(), "") }
        assertTrue(lines.size > 1, "$lines")
        assertTrue(lines.dropLast(1).all { it.last() in "/.:_@" }, "$lines")
        assertEquals(address, lines.joinToString(""))
        onNode(hasText(address), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `at the normal size the text is untouched and so is its size`() = runDesktopComposeUiTest(393, 1600) {
        // A column of 90 pt: "Ovengebakken" and the long word are wider than their line at 17 pt, and are still left alone.
        val d = draw("Ovengebakken zalm en Zoeteaardappelstamppot", null, widthDp = 90)
        assertEquals("Ovengebakken zalm en Zoeteaardappelstamppot", d.shown)
        assertEquals(17f, d.fontSize, 0.1f)
    }

    @Test
    fun `a text read by a test or VoiceOver is the original string though the shown text has hyphens`() = runDesktopComposeUiTest(393, 1600) {
        draw("Ovengebakken zalm", PlatformA11y.Ax5)
        onNode(hasText("Ovengebakken zalm"), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a sign at the end stays with its word at every text size and no line starts with it`() = runDesktopComposeUiTest(393, 1600) {
        listOf(null, PlatformA11y.Ax5).forEach { a11y ->
            listOf("Instellingen › Energie ›", "Meer lezen ↗", "Je week ›", "Waar vind je de gegevens van je herstel en slaap ›").forEach { s ->
                val d = draw(s, a11y)
                assertTrue(d.lines.none { it.trimStart().startsWith("›") || it.trimStart().startsWith("↗") }, "${a11y != null}: no line starts with a sign: ${d.lines}")
                assertTrue(d.shown.contains("$nbsp›") || d.shown.contains("$nbsp↗"), "bound by a no-break space: ${d.shown}")
            }
        }
    }

    @Test
    fun `no line starts with a sign at 200 303 and 353 pt at any text size`() = runDesktopComposeUiTest(393, 1600) {
        val strings = listOf(
            "Instellingen › Energie", "Instellingen › Garmin › Sleutel", "Zet het aan onder Instellingen › Functies › Energie ›",
            "Bekijk je week in Vandaag ›", "Meer over de koppeling ↗", "Hoe werk je de server bij ↗", "Kies een sjabloon  ›", "Doorgaan zonder Garmin ›",
        )
        val bad = mutableListOf<String>()
        listOf(null, PlatformA11y.Ax5).forEach { a11y ->
            listOf(200, 303, 353).forEach { w ->
                strings.forEach { s ->
                    val d = draw(s, a11y, widthDp = w)
                    if (d.lines.any { it.trimStart().let { l -> l.startsWith("›") || l.startsWith("↗") } }) bad += "${a11y != null} $w: ${d.lines.map { it.replace(nbsp, '_') }} size ${d.fontSize}"
                }
            }
        }
        assertTrue(bad.isEmpty(), "a line starts with a sign: $bad")
    }

    @Test
    fun `a sign in the next span binds to the word before it as one plain text`() = runDesktopComposeUiTest(393, 1600) {
        var layout: TextLayoutResult? = null
        val styled = androidx.compose.ui.text.buildAnnotatedString {
            append("Bekijk de hele week van je herstel en slaap")
            withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight(700))) { append(" ›") }
        }
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                Box(Modifier.width(303.dp)) { Text(styled, style = Gc.type.body, onTextLayout = { layout = it }) }
            }
        }
        waitForIdle()
        waitForIdle()
        val l = checkNotNull(layout)
        val shown = l.layoutInput.text.text
        assertTrue(shown.endsWith("${nbsp}›"), "the space of the second span is a no-break space: $shown")
        assertTrue((0 until l.lineCount).none { shown.substring(l.getLineStart(it), l.getLineEnd(it)).trimStart().startsWith("›") })
    }

    /** The lines (hyphen pairs stripped of their soft hyphen) whose break falls inside a word without a "-" before it. */
    private fun cutWithoutSign(shown: String, l: TextLayoutResult): List<String> =
        (0 until l.lineCount - 1).map { shown.substring(l.getLineStart(it), l.getLineEnd(it)).replace(SoftHyphens.SHY.toString(), "") }
            .filter { it.isNotEmpty() && !it.last().isWhitespace() && !it.endsWith("-") && !it.endsWith(nbsp.toString()) }

    @Test
    fun `at AX5 the words the designer saw cut without a sign are cut with one or left whole`() = runDesktopComposeUiTest(393, 1600) {
        listOf("Linkerknie", "trainingsbestanden", "energiegegevens", "Zoekwoorden", "fysiotherapeut", "Je Linkerknie en je trainingsbestanden", "Zoekwoorden voor fysiotherapeut en energiegegevens").forEach { s ->
            listOf(200, 253, 303, 353).forEach { w ->
                var layout: TextLayoutResult? = null
                setContent {
                    GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                        Box(Modifier.width(w.dp)) { Text(s, style = Gc.type.body, onTextLayout = { layout = it }) }
                    }
                }
                waitForIdle()
                waitForIdle()
                val l = checkNotNull(layout)
                val bad = cutWithoutSign(l.layoutInput.text.text, l)
                assertTrue(bad.isEmpty(), "'$s' at $w pt has a line cut without a sign: $bad")
            }
        }
    }

    @Test
    fun `a bold word that fits at the regular weight only is measured bold`() = runDesktopComposeUiTest(393, 1600) {
        var layout: TextLayoutResult? = null
        var regular = 0f
        var heavy = 0f
        var scaleSeen = 1f
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                val density = androidx.compose.ui.platform.LocalDensity.current
                val body = Gc.type.body
                if (regular == 0f) {
                    regular = measurer.measure("Gebakken", body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(400)), softWrap = false).size.width / density.density
                    heavy = measurer.measure("Gebakken", body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(800)), softWrap = false).size.width / density.density
                }
                val line = ((regular + heavy) / 2f).coerceAtLeast(1f)
                val styled = androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight(800))) { append("Gebakken") }
                    append(" zalm")
                }
                Box(Modifier.width(line.dp)) { Text(styled, style = body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(400)), onTextLayout = { layout = it; scaleSeen = it.layoutInput.style.fontSize.value / body.fontSize.value }) }
            }
        }
        waitForIdle()
        waitForIdle()
        assertTrue(heavy > regular + 2f, "the heavy word is wider: $regular against $heavy")
        val l = checkNotNull(layout)
        val shown = l.layoutInput.text.text
        assertTrue(shown.contains("-" + SoftHyphens.SHY) || scaleSeen < 0.999f,
            "measured bold, the word gets a sign or a smaller size: ${(0 until l.lineCount).map { shown.substring(l.getLineStart(it), l.getLineEnd(it)) }} size $scaleSeen")
    }

    @Test
    fun `KvRow at AX5 puts the value under the label and no word is cut without a sign`() = runDesktopComposeUiTest(393, 1600) {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                Box(Modifier.width(361.dp)) { KvRow("Je normaal (28 dagen)", "52–75 ms") }
            }
        }
        waitForIdle()
        waitForIdle()
        val layouts = onAllNodes(androidx.compose.ui.test.SemanticsMatcher("has a text layout") { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) }, useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { n -> val out = mutableListOf<TextLayoutResult>(); n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(out); out.firstOrNull() }
        assertTrue(layouts.size >= 2, "label and value are two texts: ${layouts.size}")
        layouts.forEach { l ->
            val bad = cutWithoutSign(l.layoutInput.text.text, l)
            assertTrue(bad.isEmpty(), "a line is cut without a sign: $bad")
        }
        val labelBox = onAllNodes(androidx.compose.ui.test.hasText("Je normaal (28 dagen)"), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
        val valueBox = onAllNodes(androidx.compose.ui.test.hasText("52–75 ms"), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
        assertTrue(valueBox.top >= labelBox.bottom - 1f, "the value is under the label: $labelBox $valueBox")
    }

    /** A text in a box whose text and width are states: what a page does when a value refreshes or the room changes. */
    private fun androidx.compose.ui.test.ComposeUiTest.inBox(text: androidx.compose.runtime.MutableState<String>, width: androidx.compose.runtime.MutableState<Int>): () -> Pair<String, Float> {
        var layout: TextLayoutResult? = null
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                Box(Modifier.width(width.value.dp)) { Text(text.value, style = Gc.type.body, onTextLayout = { layout = it }) }
            }
        }
        waitForIdle()
        waitForIdle()
        return { val l = checkNotNull(layout); l.layoutInput.text.text to l.layoutInput.style.fontSize.value }
    }

    @Test
    fun `a text that changes while its room grows gets the layout of a fresh render`() {
        var fresh: Pair<String, Float>? = null
        runDesktopComposeUiTest(393, 1600) { fresh = inBox(androidx.compose.runtime.mutableStateOf("Zoeteaardappelstampsoep"), androidx.compose.runtime.mutableStateOf(353))() }
        runDesktopComposeUiTest(393, 1600) {
            val text = androidx.compose.runtime.mutableStateOf("Zoeteaardappelstamppot")
            val width = androidx.compose.runtime.mutableStateOf(200)
            val read = inBox(text, width)
            text.value = "Zoeteaardappelstampsoep"
            width.value = 353
            waitForIdle()
            waitForIdle()
            assertEquals(fresh, read(), "the next text in more room equals a fresh render, not the narrow line of the one before")
        }
    }

    @Test
    fun `a weighted text beside one whose drawn width follows its fit settles within a timeout`() {
        val layouts = java.util.concurrent.atomic.AtomicInteger()
        val widths = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val worker = Thread {
            runDesktopComposeUiTest(393, 1600) {
                setContent {
                    GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                        androidx.compose.foundation.layout.Row(Modifier.width(303.dp)) {
                            // The unweighted text is as wide as its fitted words: its fit changes with the room the weighted one leaves it.
                            Text("Zoeteaardappelstamp", style = Gc.type.body, modifier = Modifier.layout { m, c ->
                                val p = m.measure(c); widths.add(p.width); layout(p.width, p.height) { p.place(0, 0) }
                            })
                            Text(
                                "Ovengebakken zalm met sperziebonen", style = Gc.type.body,
                                modifier = Modifier.weight(1f).layout { m, c -> layouts.incrementAndGet(); val p = m.measure(c); layout(p.width, p.height) { p.place(0, 0) } },
                            )
                        }
                    }
                }
                waitForIdle()
                waitForIdle()
            }
        }
        worker.isDaemon = true
        worker.start()
        worker.join(30_000)
        assertFalse(worker.isAlive, "the composition settled within 30 s (laid out ${layouts.get()} times)")
        assertTrue(layouts.get() < 40, "a settled text is laid out a few times: ${layouts.get()} (widths ${widths.toList().takeLast(6)})")
    }

    @Test
    fun `a styled string takes the same layer and keeps its read text`() = runDesktopComposeUiTest(393, 1600) {
        var layout: TextLayoutResult? = null
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                Box(Modifier.width(303.dp)) { Text(AnnotatedString("Ovengebakken zalm"), style = Gc.type.body, onTextLayout = { layout = it }) }
            }
        }
        waitForIdle()
        waitForIdle()
        val l = checkNotNull(layout)
        assertNotEquals("Ovengebakken zalm", l.layoutInput.text.text, "shown with the drawn hyphen pair")
        onNode(hasText("Ovengebakken zalm"), useUnmergedTree = true).assertExists()
    }

    private val linkWord = "Sperziebonen"
    private fun link(weight: Int) = androidx.compose.ui.text.LinkAnnotation.Clickable(
        "x", androidx.compose.ui.text.TextLinkStyles(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight(weight))),
    ) { }
    private fun linked(weight: Int) = androidx.compose.ui.text.buildAnnotatedString { withLink(link(weight)) { append(linkWord) } }
    private fun withIcon() = androidx.compose.ui.text.buildAnnotatedString {
        append(linkWord); append(nbsp); appendInlineContent("icon", "\u2197")
    }
    private val icon = mapOf(
        "icon" to androidx.compose.foundation.text.InlineTextContent(
            androidx.compose.ui.text.Placeholder(90.sp, 90.sp, androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter),
        ) { },
    )

    /** Widths from the layer's own measure at AX5, taken in a composition of their own. */
    private fun widths(block: (androidx.compose.ui.text.TextMeasurer, androidx.compose.ui.text.TextStyle) -> List<Float>): List<Float> {
        var out = emptyList<Float>()
        runDesktopComposeUiTest(393, 1600) {
            setContent { GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) { out = block(androidx.compose.ui.text.rememberTextMeasurer(), Gc.type.body) } }
            waitForIdle()
        }
        return out
    }

    private fun androidx.compose.ui.test.ComposeUiTest.drawAnnotated(
        text: AnnotatedString, widthPx: Int, inline: Map<String, androidx.compose.foundation.text.InlineTextContent> = emptyMap(),
    ): Drawn {
        var layout: TextLayoutResult? = null
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                Box(Modifier.width(with(androidx.compose.ui.platform.LocalDensity.current) { widthPx.toDp() })) {
                    Text(text, style = Gc.type.body, inlineContent = inline, onTextLayout = { layout = it })
                }
            }
        }
        waitForIdle()
        waitForIdle()
        val l = checkNotNull(layout) { "the text was laid out" }
        val shown = l.layoutInput.text.text
        return Drawn(shown, (0 until l.lineCount).map { shown.substring(l.getLineStart(it), l.getLineEnd(it)) }, l.layoutInput.style.fontSize.value)
    }

    @Test
    fun `a link word is measured with its own weight`() {
        val (plain, bold) = widths { m, st -> listOf(m.widthAt(AnnotatedString(linkWord), 0, linkWord, st, 1f), m.widthAt(linked(600), 0, linkWord, st, 1f)) }
        assertTrue(bold > plain + 4f, "a 600 link is wider than the same word at the text weight: $plain vs $bold")
        val between = ((plain + bold) / 2f).toInt()
        var fitsPlain: Drawn? = null
        var fitsLink: Drawn? = null
        runDesktopComposeUiTest(393, 1600) { fitsPlain = drawAnnotated(AnnotatedString(linkWord), between) }
        runDesktopComposeUiTest(393, 1600) { fitsLink = drawAnnotated(linked(600), between) }
        assertEquals(53f, checkNotNull(fitsPlain).fontSize, 0.5f, "the plain word fits at full size on that line")
        assertTrue(checkNotNull(fitsLink).fontSize < 52.9f || fitsLink.shown.contains("-"), "the 600 word does not: ${fitsLink.fontSize} ${fitsLink.lines}")
    }

    @Test
    fun `a word with its icon is measured with the icon`() {
        val (without, with) = widths { m, st ->
            listOf(m.widthAt(withIcon(), 0, withIcon().text, st, 1f), m.widthAt(withIcon(), 0, withIcon().text, st, 1f, icon))
        }
        assertTrue(with > without + 10f, "the icon takes room in the line: $without vs $with")
        val between = ((without + with) / 2f).toInt()
        var bare: Drawn? = null
        var iconed: Drawn? = null
        runDesktopComposeUiTest(393, 1600) { bare = drawAnnotated(withIcon(), between) }
        runDesktopComposeUiTest(393, 1600) { iconed = drawAnnotated(withIcon(), between, icon) }
        assertEquals(53f, checkNotNull(bare).fontSize, 0.5f, "without the icon the word fits at full size")
        assertTrue(checkNotNull(iconed).fontSize < 52.9f || iconed.shown.contains("-") || iconed.lines.size > 1, "with the icon the line is too narrow: ${iconed.fontSize} ${iconed.lines}")
    }
}
