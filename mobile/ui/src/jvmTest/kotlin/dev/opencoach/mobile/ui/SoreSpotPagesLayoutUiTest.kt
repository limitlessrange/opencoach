package dev.opencoach.mobile.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.ui.CheckinHarness.edit
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.screens.journal.BodyPage
import dev.opencoach.mobile.ui.screens.journal.BodyTags
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.screens.journal.SpotTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * BL-260, BL-046 (design review of BL-233, finding F2 and F9): the two sore-spot pages read at the largest text size (AX5) and the four answers
 * stand in one row on a phone. Every check is a measured box or a measured line count, never a picture. Synthetic fixtures of :shared.
 */
@OptIn(ExperimentalTestApi::class)
class SoreSpotPagesLayoutUiTest {
    private val ankle = "gastrocnemius-right"
    private val knee = "knee-left"
    private val spotAnswers = listOf("Beter", "Zelfde", "Slechter", "Weg")
    private val bodyAnswers = listOf("Beter", "Zelfde", "Slechter", "Weg")

    // ---- helpers ----

    private fun SemanticsNode.box(): Rect = boundsInRoot

    private fun SemanticsNode.layout(): TextLayoutResult? {
        val out = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.firstOrNull()
    }

    private fun ComposeUiTest.first(tag: String): SemanticsNode = tagged(tag).firstOrNull() ?: error("no node tagged $tag")

    /** The nodes of the answer words under [tag], in [words] order. */
    private fun ComposeUiTest.words(tag: String, words: List<String>): List<SemanticsNode> = words.map { w ->
        onAllNodes(hasText(w) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull() ?: error("no word $w under $tag")
    }

    /** Each word is one whole line: one line, nothing cut at the side, and inside the screen of [width] dp. */
    private fun assertWhole(nodes: List<SemanticsNode>, width: Int, what: String) = nodes.forEach { n ->
        val l = n.layout()
        assertEquals(1, l?.lineCount, "$what: one line (a word never breaks inside itself)")
        val ink = (l?.getLineRight(0) ?: Float.MAX_VALUE) - (l?.getLineLeft(0) ?: 0f)
        assertTrue(ink <= n.box().width + 1f, "$what: the word ($ink wide) is not cut at the side by its box (${n.box()})")
        assertTrue(n.box().left >= 0f && n.box().right <= width.toFloat(), "$what: inside the screen (${n.box()})")
    }

    private fun ComposeUiTest.spotPage(width: Int, height: Int, ax5: Boolean, lang: dev.opencoach.mobile.i18n.Lang = dev.opencoach.mobile.i18n.Lang.NL, dark: Boolean = false, then: ComposeUiTest.() -> Unit) {
        setContent {
            PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, lang = lang, dark = dark, a11y = if (ax5) PlatformA11y.Ax5 else null) { h -> SpotPage(h.stores.today, ankle, {}) }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.QUESTION).isNotEmpty() && tagged(SpotTags.ANSWERS).isNotEmpty() }
        waitForIdle()
        then()
    }

    private fun ComposeUiTest.bodyPage(ax5: Boolean, then: ComposeUiTest.() -> Unit) {
        val followUps = JsonArray(listOf(Json.parseToJsonElement("""{"part":"$knee","last":{"date":"2026-11-21","kind":"SORE","severity":"MILD"},"since":"2026-11-21"}""")))
        val routes = mutableMapOf("/api/home" to edit(read("home"), listOf("body", "followUps"), followUps))
        setContent {
            PageHost(routes, mutableListOf(), emptyMap(), {}, a11y = if (ax5) PlatformA11y.Ax5 else null) { h -> BodyPage(h.stores.bodyLog, {}, {}) }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(BodyTags.FOLLOW + knee).isNotEmpty() && tagged(BodyTags.ANSWERS + knee).isNotEmpty() }
        waitForIdle()
        then()
    }

    // ---- the spot page: the question, its caption and the answers ----

    @Test
    fun `at the largest text size the spot page question has the full width with its caption under it and the first answer on one screen`() = runDesktopComposeUiTest(393, 6000) {
        spotPage(393, 6000, ax5 = true) {
            val q = first(SpotTags.QUESTION_TEXT).box()
            val cap = first(SpotTags.CAPTION).box()
            val panel = first(SpotTags.QUESTION).box()
            val firstAnswer = words(SpotTags.ANSWERS, spotAnswers).first().box()
            assertTrue(q.width >= panel.width - 40f, "the question has the panel's full width: ${q.width} of ${panel.width}")
            assertTrue(q.height < 500f, "the question is not a column of letters: ${q.height} high")
            assertTrue(cap.top >= q.bottom, "the caption stands under the question, they do not overlap: caption ${cap.top}, question bottom ${q.bottom}")
            assertTrue(firstAnswer.top >= cap.bottom, "the answers come directly below the caption")
            assertTrue(firstAnswer.bottom - q.top <= 650f, "question, caption and the first answer are one screen: ${firstAnswer.bottom - q.top} dp")
        }
    }

    @Test
    fun `at the default size the spot page caption stands under the question as a line of its own`() = runDesktopComposeUiTest(393, 2400) {
        spotPage(393, 2400, ax5 = false) {
            val q = first(SpotTags.QUESTION_TEXT).box()
            val cap = first(SpotTags.CAPTION).box()
            assertTrue(cap.top >= q.bottom, "caption under the question: ${cap.top} against ${q.bottom}")
            assertEquals(q.left, cap.left, "the same left edge")
            assertTrue(q.width >= first(SpotTags.QUESTION).box().width - 40f, "the question has the full width")
        }
    }

    @Test
    fun `at the largest text size the four spot answers are whole words one to a row`() = runDesktopComposeUiTest(393, 6000) {
        spotPage(393, 6000, ax5 = true) {
            val nodes = words(SpotTags.ANSWERS, spotAnswers)
            assertWhole(nodes, 393, "AX5 spot answer")
            val tops = nodes.map { it.box().top }
            assertEquals(tops.sorted(), tops, "in order")
            tops.zipWithNext().forEach { (a, b) -> assertTrue(b - a >= 40f, "one answer to a row: $tops") }
        }
    }

    @Test
    fun `at the default size on a 393 pt phone the four spot answers stand in one row`() = runDesktopComposeUiTest(393, 2400) {
        spotPage(393, 2400, ax5 = false) {
            val nodes = words(SpotTags.ANSWERS, spotAnswers)
            assertWhole(nodes, 393, "393 spot answer")
            val tops = nodes.map { it.box().top }
            assertTrue(tops.max() - tops.min() < 8f, "one row: $tops")
        }
    }

    @Test
    fun `on a 320 pt phone no spot answer breaks or is cut`() = runDesktopComposeUiTest(320, 2400) {
        spotPage(320, 2400, ax5 = false) { assertWhole(words(SpotTags.ANSWERS, spotAnswers), 320, "320 spot answer") }
    }

    @Test
    fun `in English on a 393 pt phone no spot answer breaks or is cut`() = runDesktopComposeUiTest(393, 2400) {
        spotPage(393, 2400, ax5 = false, lang = dev.opencoach.mobile.i18n.Lang.EN) {
            val node = onAllNodes(hasAnyAncestor(hasTestTag(SpotTags.ANSWERS)) and hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(4, node.size, "four answers")
            val texts = onAllNodes(hasAnyAncestor(hasTestTag(SpotTags.ANSWERS)), useUnmergedTree = true).fetchSemanticsNodes().filter { it.layout() != null }
            assertWhole(texts, 393, "English spot answer")
        }
    }

    // ---- the spot page: the chart, the eyebrow and the log at AX5 ----

    @Test
    fun `at the largest text size every word of the chart axis is whole`() = runDesktopComposeUiTest(393, 6000) {
        spotPage(393, 6000, ax5 = true) {
            val axis = (0..3).map { first(SpotTags.AXIS + it) }
            assertWhole(axis, 393, "AX5 chart axis")
            val chart = first(SpotTags.CHART).box()
            val widest = axis.maxOf { it.box().width }
            assertTrue(widest < chart.width / 2f, "the axis leaves the plot the larger half: $widest of ${chart.width}")
        }
    }

    @Test
    fun `at the largest text size the number of today in the chart is as large as its neighbours`() = runDesktopComposeUiTest(393, 6000) {
        spotPage(393, 6000, ax5 = true) {
            val sizes = (1..7).mapNotNull { d -> tagged(SpotTags.DAY + d).firstOrNull()?.layout()?.layoutInput?.style?.fontSize }
            assertTrue(sizes.size >= 5, "the day numbers are there: ${sizes.size}")
            assertEquals(1, sizes.distinct().size, "one size for every number: $sizes")
        }
    }

    @Test
    fun `at the largest text size the mark of the eyebrow stands beside its first line`() = runDesktopComposeUiTest(393, 6000) {
        spotPage(393, 6000, ax5 = true) {
            val eyebrow = first(SpotTags.EYEBROW)
            val mark = first(SpotTags.EYEBROW_MARK).box()
            val l = eyebrow.layout()
            assertTrue((l?.lineCount ?: 0) >= 3, "the eyebrow takes several lines at AX5: ${l?.lineCount}")
            val firstLineBottom = eyebrow.box().top + (l?.getLineBottom(0) ?: 0f)
            val centre = (mark.top + mark.bottom) / 2f
            assertTrue(centre >= eyebrow.box().top && centre <= firstLineBottom, "the mark's centre $centre is in the first line (${eyebrow.box().top}..$firstLineBottom)")
            assertTrue(mark.right <= eyebrow.box().left, "the mark is left of the text")
        }
    }

    @Test
    fun `at the largest text size the date of a log row does not run into its mark`() = runDesktopComposeUiTest(393, 6000) {
        spotPage(393, 6000, ax5 = true) {
            val date = first(SpotTags.LOG_DATE + 0)
            val mark = first(SpotTags.LOG_MARK + 0).box()
            val box = date.box()
            val apart = box.bottom <= mark.top + 1f || box.right <= mark.left + 1f
            assertTrue(apart, "the date $box and the mark $mark do not overlap")
            assertEquals(1, date.layout()?.lineCount, "the date is one line")
        }
    }

    @Test
    fun `at the default size one hairline stands between the chart and Wat zie je`() = runDesktopComposeUiTest(393, 2400) {
        spotPage(393, 2400, ax5 = false) {
            val chart = first(SpotTags.CHART).box()
            val title = onAllNodes(hasText("Wat zie je?"), useUnmergedTree = true).fetchSemanticsNodes().first().box()
            val pixels = onRoot().captureToImage().toPixelMap()
            val x = (chart.left + 6f).toInt()
            val band = (chart.bottom.toInt() + 1) until title.top.toInt()
            val ground = pixels[x, band.first]
            var runs = 0
            var inLine = false
            for (y in band) {
                val on = pixels[x, y] != ground
                if (on && !inLine) runs++
                inLine = on
            }
            assertEquals(1, runs, "one hairline between ${chart.bottom} and ${title.top}")
        }
    }

    // ---- the body page ----

    @Test
    fun `at the largest text size the four body answers are whole words one to a row`() = runDesktopComposeUiTest(393, 6000) {
        bodyPage(ax5 = true) {
            val nodes = words(BodyTags.ANSWERS + knee, bodyAnswers)
            assertWhole(nodes, 393, "AX5 body answer")
            val tops = nodes.map { it.box().top }
            assertEquals(tops.sorted(), tops, "in order")
            tops.zipWithNext().forEach { (a, b) -> assertTrue(b - a >= 40f, "one answer to a row: $tops") }
        }
    }

    /** The body page's four answers are the same control as the spot page's question (`GcSegmented` Answer, one whole answer a row with lines between them). */
    private fun pitch(nodes: List<SemanticsNode>): List<Float> = nodes.map { it.box().top }.zipWithNext { a, b -> b - a }

    @Test
    fun `at the largest text size the body answers have the row pitch of the spot page answers`() {
        var spot = emptyList<Float>()
        var body = emptyList<Float>()
        runDesktopComposeUiTest(393, 6000) { spotPage(393, 6000, ax5 = true) { spot = pitch(words(SpotTags.ANSWERS, spotAnswers)) } }
        runDesktopComposeUiTest(393, 6000) { bodyPage(ax5 = true) { body = pitch(words(BodyTags.ANSWERS + knee, bodyAnswers)) } }
        assertEquals(3, spot.size)
        assertEquals(spot.map { it.toInt() }, body.map { it.toInt() }, "the same call: the same rows ($spot against $body)")
    }

    @Test
    fun `at the largest text size the physio word of the spot page breaks at its point and is read whole`() = runDesktopComposeUiTest(393, 6000) {
        spotPage(393, 6000, ax5 = true) {
            val node = onAllNodes(hasText("fysiotherapeut", substring = true), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull() ?: error("no physio line")
            val shown = node.layout()?.layoutInput?.text?.text ?: error("no layout")
            assertTrue(shown.contains("fysio" + dev.opencoach.mobile.text.TextFit.DRAWN + "therapeut"), "the word breaks with a drawn hyphen at AX5 (a line is narrower than the word): $shown")
            assertEquals(false, node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { it.text }?.contains(Char(0xAD)), "what is read stays the dictionary string")
        }
    }

    @Test
    fun `at the default size the body answers keep their rows by width and no word breaks`() = runDesktopComposeUiTest(393, 2400) {
        bodyPage(ax5 = false) {
            val nodes = words(BodyTags.ANSWERS + knee, bodyAnswers)
            assertWhole(nodes, 393, "default body answer")
            val tops = nodes.map { it.box().top }
            assertTrue(tops.max() - tops.min() < 8f, "the four answers in one row, as before: $tops")
        }
    }

    @Test
    fun `at the largest text size each word of the severity legend is whole and the entries stand one to a row`() = runDesktopComposeUiTest(393, 6000) {
        bodyPage(ax5 = true) {
            val nodes = listOf("licht", "matig", "ernstig").mapIndexed { i, w ->
                onAllNodes(hasText(w, substring = true) and hasAnyAncestor(hasTestTag(BodyTags.LEGEND + i)), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull() ?: error("no legend word $w")
            }
            assertWhole(nodes, 393, "AX5 legend")
            val tops = nodes.map { it.box().top }
            tops.zipWithNext().forEach { (a, b) -> assertTrue(b - a >= 20f, "one entry to a row: $tops") }
        }
    }

    @Test
    fun `at the default size the legend stands in one row`() = runDesktopComposeUiTest(393, 2400) {
        bodyPage(ax5 = false) {
            val tops = (0..2).map { first(BodyTags.LEGEND + it).box().top }
            assertTrue(tops.max() - tops.min() < 4f, "the three entries in one row: $tops")
        }
    }
}
