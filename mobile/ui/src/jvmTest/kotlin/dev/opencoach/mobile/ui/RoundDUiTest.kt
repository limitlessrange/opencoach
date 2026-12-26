package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.body.BodyMap
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.dagboek
import dev.opencoach.mobile.i18n.workoutsScreen
import dev.opencoach.mobile.text.FitRow
import dev.opencoach.mobile.text.MetricLine
import dev.opencoach.mobile.text.Piece
import dev.opencoach.mobile.text.ZoneRow
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.components.FitsList
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.METRIC_MARK_TAG
import dev.opencoach.mobile.ui.components.SectionHeader
import dev.opencoach.mobile.ui.components.rememberDotParts
import dev.opencoach.mobile.ui.screens.days.VerloopTags
import dev.opencoach.mobile.ui.screens.insights.METRIC_ROW_LABEL_TAG
import dev.opencoach.mobile.ui.screens.insights.MetricTableRow
import dev.opencoach.mobile.ui.screens.journal.Zoomed
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.screens.workouts.ZONE_NAME_TAG
import dev.opencoach.mobile.ui.screens.workouts.ZONE_VALUE_TAG
import dev.opencoach.mobile.ui.screens.workouts.ZoneBars
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Round D of #327 / #323: no line starts with a dot (D1), the tests the code review asked for and the build had not (D3: "Liever niet", the spots link, the
 * Verloop key, the zones, the coach link under its question, the text of the body zoom, "Al bekend" and the answers) and the one of the evidence row's mark (D4).
 * Measured boxes and the text the layer laid out, at 320 and 393.
 */
@OptIn(ExperimentalTestApi::class)
class RoundDUiTest {
    private val ax5 = PlatformA11y.Ax5

    private fun run(width: Int, a11y: PlatformA11y?, content: @Composable () -> Unit, then: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 3000) {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { Box(Modifier.width(width.dp).padding(horizontal = 16.dp)) { content() } }
            }
        }
        waitForIdle()
        then()
    }

    private fun SemanticsNode.layout(): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.first()
    }

    private fun SemanticsNode.text() = config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
    private fun SemanticsNode.bottom() = positionInRoot.y + size.height
    private fun ComposeUiTest.nodes(text: String, substring: Boolean = false) =
        onAllNodes(hasText(text, substring = substring), useUnmergedTree = true).fetchSemanticsNodes()

    // ---- D1: no line starts with a dot ----

    private val readiness = "Gereedheid · onze score, niet die van Garmin"

    /** The lines of the drawn text: none starts with the dot, and the dot is only there where the text is one line at the usual size. */
    private fun SemanticsNode.assertNoDotAtLineStart(who: String) {
        val l = layout()
        val drawn = l.layoutInput.text.text
        for (i in 0 until l.lineCount) assertFalse(drawn.substring(l.getLineStart(i), l.getLineEnd(i)).trimStart().startsWith("·"), "$who: line $i starts with the dot: '$drawn'")
    }

    @Test
    fun `at AX5 the parts of a section header stand under each other with no dot and the header says the one line it is`() {
        for (w in listOf(320, 393)) {
            run(w, ax5, { SectionHeader(readiness) }) {
                val n = nodes(readiness).single()
                assertFalse("·" in n.layout().layoutInput.text.text, "$w: no dot is drawn: ${n.layout().layoutInput.text.text}")
                assertEquals(readiness, n.text(), "$w: spoken as the line")
                n.assertNoDotAtLineStart("$w SectionHeader")
                assertTrue(n.layout().lineCount >= 2, "$w: the parts are on lines of their own")
            }
            run(w, ax5, { GcSectionHeader(readiness) }) {
                val n = nodes(readiness).single()
                assertFalse("·" in n.layout().layoutInput.text.text, "$w: no dot is drawn in the other header either")
                n.assertNoDotAtLineStart("$w GcSectionHeader")
            }
            run(w, ax5, { GcSectionHeader("Gereedheid", aside = "onze score, niet die van Garmin") }) {
                val n = nodes(readiness).single()
                assertFalse("·" in n.layout().layoutInput.text.text, "$w: a quiet aside is under its title, with no dot")
            }
        }
    }

    @Test
    fun `at the default size a section header keeps its dot and its text`() {
        run(393, null, { SectionHeader(readiness) }) { assertEquals(readiness, nodes(readiness).single().layout().layoutInput.text.text) }
        run(393, null, { GcSectionHeader(readiness) }) { assertEquals(readiness.replace(" · ", "${Char(0xA0)}· "), nodes(readiness.replace(" · ", "${Char(0xA0)}· ")).single().layout().layoutInput.text.text) }
    }

    @Test
    fun `a line of parts is stacked only at an accessibility size and a line without a dot never`() {
        var seen = ""
        run(393, ax5, { seen = rememberDotParts("een · twee · drie").shown }) { assertEquals("een\ntwee\ndrie", seen) }
        run(393, ax5, { seen = rememberDotParts("een zin zonder punt").shown }) { assertEquals("een zin zonder punt", seen) }
        run(393, null, { seen = rememberDotParts("een · twee").shown }) { assertEquals("een · twee", seen) }
    }

    // ---- D3: "Liever niet" on one line ----

    @Test
    fun `Liever niet stands on one line in the column of its list at xxxl on 320 and 393`() {
        val rows = listOf(FitRow("Past", listOf(Piece("hardlopen"))), FitRow("Liever niet", listOf(Piece("squats"))))
        for (w in listOf(320, 393)) run(w, XxxLarge, { FitsList(rows) }) {
            assertEquals(1, nodes("Liever niet").first().layout().lineCount, "$w: the label is whole")
        }
    }

    // ---- D3: the link of the sore spots stands on the left edge of the status text ----

    private fun checkin(width: Int, a11y: PlatformA11y, failed: Boolean, then: ComposeUiTest.() -> Unit) {
        val routes = if (failed) mutableMapOf("PUT /api/checkin/today" to "NETWORK") else mutableMapOf()
        runDesktopComposeUiTest(width, 4000) {
            setContent { CheckinHarness.Today(CheckinHarness.statusWith(listOf("gastrocnemius-right", "knee-left")), routes, mutableListOf(), a11y = a11y) }
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECKIN_CARD).isNotEmpty() && tagged(TodayTags.CHECK_SPOTS).isNotEmpty() }
            if (failed) {
                onAllNodes(CheckinHarness.energyWord("Moe")).onFirst().performClick()
                waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("geen verbinding") == true }
            }
            waitForIdle()
            then()
        }
    }

    @Test
    fun `at xxxl the spots link starts where the status text starts, with and without Opnieuw`() {
        for (w in listOf(320, 393)) for (failed in listOf(false, true)) checkin(w, XxxLarge, failed) {
            val text = tagged(TodayTags.CHECK_STATUS).first().positionInRoot.x
            val link = tagged(TodayTags.CHECK_SPOTS).first().positionInRoot.x
            assertEquals(text, link, 0.5f, "$w failed=$failed: the link at $link, the status text at $text")
        }
    }

    // ---- D3: the question and its coach link ----

    @Test
    fun `where the coach link stands under the question it starts at the question's left edge, at xxxl and AX5`() {
        for (a11y in listOf(XxxLarge, ax5)) for (w in listOf(320, 393)) runDesktopComposeUiTest(w, 9000) {
            setContent { CheckinHarness.Today(read("status"), mutableMapOf(), mutableListOf(), a11y = a11y) }
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ASK).isNotEmpty() }
            waitForIdle()
            val title = nodes("Hoe voel je je?").first()
            val link = tagged(TodayTags.CHECK_ASK).first()
            // The words of the link, not its box: the button's box starts 10 before its words (a flush button is shifted by them).
            val words = nodes("Vertel het de coach").first { it.positionInRoot.y >= title.bottom() - 1f }
            assertTrue(link.positionInRoot.y >= title.bottom() - 1f, "$w: the link is under the question")
            assertEquals(title.positionInRoot.x, words.positionInRoot.x, 0.5f, "$w: the link's words start where the question starts")
        }
    }

    // ---- D3: the key of Verloop ----

    @Test
    fun `at AX5 on 320 no item of the key under Jij nu is split over two lines`() {
        runDesktopComposeUiTest(320, 9000) {
            setContent { CheckinHarness.Today(read("status"), mutableMapOf(), mutableListOf(), a11y = ax5, verloop = true) }
            waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.KEY_THEN).isNotEmpty() && tagged(TodayTags.NORMAL_KEY).isNotEmpty() }
            waitForIdle()
            for (tag in listOf(VerloopTags.KEY_THEN, VerloopTags.KEY_NOW)) assertEquals(1, tagged(tag).single().layout().lineCount, "$tag stands on one line")
            val normal = onAllNodes(hasAnyAncestor(hasTestTag(TodayTags.NORMAL_KEY)) and hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes().first { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }
            assertEquals(1, normal.layout().lineCount, "the band's word stands on one line")
        }
    }

    // ---- D3: the zones ----

    @Test
    fun `at AX5 the value of a zone stands under its name on the same left`() {
        val rows = listOf(ZoneRow(1, "100–120", 600.0), ZoneRow(2, "120–140", 1800.0), ZoneRow(4, "160–175", 300.0))
        for (w in listOf(320, 393)) run(w, ax5, { Column { ZoneBars(rows, Lang.NL.workoutsScreen) } }) {
            val names = tagged(ZONE_NAME_TAG).sortedBy { it.positionInRoot.y }
            val values = tagged(ZONE_VALUE_TAG).sortedBy { it.positionInRoot.y }
            assertEquals(3, names.size)
            names.zip(values).forEach { (n, v) ->
                assertTrue(v.positionInRoot.y >= n.bottom() - 1f, "$w: the value is under its name")
                assertEquals(n.positionInRoot.x, v.positionInRoot.x, 0.5f, "$w: on the name's left")
            }
        }
    }

    // ---- D3: body zoom, "Al bekend", the answers: the text has the width of its line ----

    @Test
    fun `at AX5 the hint of the body zoom has the width of its line`() {
        val zoom = checkNotNull(BodyMap.zoomRegion("front-knees")) { "the zoom window front-knees" }
        val hint = Lang.NL.dagboek.zoomHint
        for (w in listOf(320, 393)) run(w, ax5, { Column { Zoomed(zoom, emptyMap(), null, {}, {}, drawBack = true) } }) {
            val n = nodes(hint).first()
            assertTrue(n.size.width >= (w - 32) * 0.85f, "$w: the hint is ${n.size.width} wide in a line of ${w - 32}")
        }
    }

    @Test
    fun `at AX5 the known words and the answers of Vandaag have the width of the card's line`() {
        for (w in listOf(320, 393)) runDesktopComposeUiTest(w, 14000) {
            setContent { CheckinHarness.Today(read("adr-t2-night-pending"), mutableMapOf(), mutableListOf(), a11y = ax5) }
            waitUntil(timeoutMillis = 10_000) { nodes("Al bekend").isNotEmpty() }
            waitForIdle()
            val label = nodes("Al bekend").first()
            // The text under the label: the next text node below it, on its left, as wide as the card's line (page 20 + card 16 on each side at 320: 248).
            val under = onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
                .filter { it.positionInRoot.y >= label.bottom() - 1f && it.text().isNotBlank() }.minByOrNull { it.positionInRoot.y } ?: error("no text under Al bekend")
            assertEquals(label.positionInRoot.x, under.positionInRoot.x, 0.5f, "$w: the known text starts on the label's left")
            assertTrue(under.size.width >= (w - 72) * 0.95f, "$w: the known text is ${under.size.width} wide, the line is ${w - 72}")
            // The sentence of the verdict under the answers' ledger: the card's page line, 20 on both sides.
            val sentence = nodes("Je slaap is nog niet binnen.", substring = true).first()
            assertTrue(sentence.size.width >= (w - 52) * 0.95f, "$w: the sentence is ${sentence.size.width} wide, the line is ${w - 52}")
        }
    }

    // ---- D4: the mark of a row of the evidence table stands at the first line of its name ----

    @Test
    fun `at AX5 the mark of an evidence row stands at the first line of its name`() {
        val line = MetricLine(EffectMetric.RESTING_HR, "Rusthartslag in de nacht, omhoog is meer belasting", "3,4 slagen hoger", "5 van 6")
        for (w in listOf(320, 393)) run(w, ax5, { Column { MetricTableRow(line, highlight = true) } }) {
            val label = tagged(METRIC_ROW_LABEL_TAG).single()
            val mark = tagged(METRIC_MARK_TAG).single()
            assertTrue(label.size.height > mark.size.height * 1.5f, "$w: the name wraps (${label.size.height})")
            assertTrue(mark.positionInRoot.y + mark.size.height / 2f <= label.positionInRoot.y + label.size.height / 3f + 4f, "$w: the mark is at the first line")
            assertTrue(mark.positionInRoot.y - label.positionInRoot.y >= 3f, "$w: level with the middle of that line, not the top of the box")
        }
    }

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    // ---- D6: the back verb of the food steps ("‹ Beschrijven" broke inside its word on 320) ----

    @Test
    fun `at AX5 on 320 the back verb keeps its word whole and the arrow stands at its first line`() {
        run(320, ax5, { Box(Modifier.width(280.dp)) { dev.opencoach.mobile.ui.screens.food.Verb("\u2039 Beschrijven", spoken = "Beschrijven") {} } }) {
            // Fix round E (E7): arrow, no-break space and word are ONE text, so the arrow cannot stand alone above its word.
            val joined = "\u2039${Char(0xA0)}Beschrijven"
            // On 320 at AX5 the word does not fit beside its arrow: the layer breaks it, with a drawn "-" before the soft hyphen (D6 stays: a break ends in a hyphen).
            fun String.plain() = replace("-" + Char(0xAD), "").replace(Char(0xAD).toString(), "")
            val all = nodes("Beschrijven", substring = true).filter { it.config.getOrNull(SemanticsProperties.Text) != null }
            val word = all.firstOrNull { it.layout().layoutInput.text.text.plain() == joined }
                ?: error("no text ${joined.map { it.code }}: ${all.map { n -> n.layout().layoutInput.text.text.map { it.code } }}")
            val layout = word.layout()
            assertEquals("\u2039", layout.layoutInput.text.text.substring(layout.getLineStart(0), layout.getLineStart(0) + 1), "the arrow is on the first line")
            assertTrue(layout.getLineEnd(0) > 2, "the first line holds the arrow and the start of the word: ${layout.getLineEnd(0)}")
        }
    }
}
