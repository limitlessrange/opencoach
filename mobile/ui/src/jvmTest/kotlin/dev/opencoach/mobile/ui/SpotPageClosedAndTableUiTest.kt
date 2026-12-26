package dev.opencoach.mobile.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.Domain
import dev.opencoach.mobile.ui.screens.today.DOMAIN_SPOT_MARK_TAG
import dev.opencoach.mobile.ui.screens.today.DomainPage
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
import dev.opencoach.mobile.ui.CheckinHarness.edit
import dev.opencoach.mobile.ui.CheckinHarness.energyWord
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.ready
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.tap
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.screens.journal.SpotTags
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The second fix round of the sore-spot pages (design v5 section 13.5, lead 2026-12-18): the room the energy row keeps at the largest text size,
 * the earlier-times table at large text, what a closed spot's page leaves out, and the mark of the eyebrow. Boxes and line counts, never pictures.
 */
@OptIn(ExperimentalTestApi::class)
class SpotPageClosedAndTableUiTest {
    private val ankle = "gastrocnemius-right"
    private val knee = "knee-left"
    private val put = "PUT /api/checkin/today"
    private val checkinOk = """{"date":"2026-11-22","energy":2,"updatedAt":"2026-11-22T07:00:00Z"}"""

    private fun SemanticsNode.box(): Rect = boundsInRoot

    private fun SemanticsNode.layout(): TextLayoutResult? {
        val out = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.firstOrNull()
    }

    private fun ComposeUiTest.first(tag: String): SemanticsNode = tagged(tag).firstOrNull() ?: error("no node tagged $tag")

    private fun ComposeUiTest.has(text: String) = onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private val earlier = JsonArray(
        listOf(
            Json.parseToJsonElement("""{"since":"2026-11-19","until":"2026-11-22","days":4,"kind":"STIFF","closedBy":"GONE"}"""),
            Json.parseToJsonElement("""{"since":"2026-09-03","until":"2026-09-07","days":5,"kind":"STIFF","closedBy":"GONE"}"""),
        ),
    )

    private fun closedRoutes(past: JsonArray?) = mutableMapOf(
        "/api/status" to CheckinHarness.statusWith(emptyList(), mapOf(ankle to "GONE"), energy = 3),
        "/api/healing/$ankle" to read("adr-healing-no-episode").replace("knee-right", ankle).let { if (past == null) it else edit(it, listOf("past"), past) },
    )

    private fun ComposeUiTest.openSpot(routes: MutableMap<String, String>, a11y: PlatformA11y?) {
        setContent { PageHost(routes, mutableListOf(), emptyMap(), {}, a11y = a11y) { h -> SpotPage(h.stores.today, ankle, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.QUESTION).isNotEmpty() && tagged(SpotTags.ANSWERS).isNotEmpty() }
        waitForIdle()
    }

    // ---- the hole on Vandaag's check-in card at the largest text size ----

    private fun ComposeUiTest.gapToLink(): Float = first(TodayTags.CHECK_SPOTS).box().top - first(TodayTags.CHECK_STATUS).box().bottom

    @Test
    fun `at the largest text size no hole stands between the status text and the spots link in the first view`() = runDesktopComposeUiTest(393, 6000) {
        setContent { CheckinHarness.Today(CheckinHarness.statusWith(listOf(ankle, knee)), mutableMapOf(), mutableListOf(), a11y = PlatformA11y.Ax5) }
        ready()
        assertTrue(first(TodayTags.CHECK_SPOTS).box().height > 0f, "the spots link stands there")
        assertTrue(gapToLink() <= 8.5f, "the gap between the status text and the link is the row's padding at most: ${gapToLink()}")
    }

    @Test
    fun `at the largest text size no hole stands between the status text and the spots link after the tap`() = runDesktopComposeUiTest(393, 6000) {
        setContent { CheckinHarness.Today(CheckinHarness.statusWith(listOf(ankle, knee)), mutableMapOf(put to checkinOk), mutableListOf(), a11y = PlatformA11y.Ax5) }
        ready()
        val firstView = first(TodayTags.CHECK_STATUS).box().height
        val linkTop = first(TodayTags.CHECK_SPOTS).box().top
        tap(energyWord("Moe"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == "Opgeslagen" }
        waitForIdle()
        assertEquals(linkTop, first(TodayTags.CHECK_SPOTS).box().top, "the link did not move with the tap")
        // The room is the taller of the line before the tap and the short stored line (v5 section 13.5), so what is left under the short line is
        // less than the line before the tap took: never the room of the long "Opgeslagen · telt mee in je advies", which the row does not show here.
        assertTrue(gapToLink() < firstView, "under the stored line at most the room the first view's line took ($firstView): ${gapToLink()}")
    }

    @Test
    fun `at the largest text size a visit that starts with the energy stored has no hole above the spots link`() = runDesktopComposeUiTest(393, 6000) {
        setContent { CheckinHarness.Today(CheckinHarness.statusWith(listOf(ankle, knee), emptyMap(), energy = 3), mutableMapOf(), mutableListOf(), a11y = PlatformA11y.Ax5) }
        ready()
        assertEquals("Opgeslagen", textOf(TodayTags.CHECK_STATUS), "the row shows the short stored line from the start")
        assertTrue(gapToLink() <= 8.5f, "no room for a line this visit never shows: ${gapToLink()}")
    }

    // ---- the earlier-times table at the largest text size ----

    private fun ComposeUiTest.assertDatesAboveDays(rows: Int) {
        for (i in 0 until rows) {
            val date = first(SpotTags.PAST_DATE + i)
            val days = first(SpotTags.PAST_DAYS + i)
            assertEquals(1, date.layout()?.lineCount, "row $i: the date is one line (a month never breaks inside its name): ${date.layout()?.layoutInput?.text?.text}")
            assertTrue(days.box().top >= date.box().bottom - 1f, "row $i: the days stand under the date: date ${date.box()}, days ${days.box()}")
            assertEquals(date.box().left, days.box().left, "row $i: the same left edge")
            assertTrue(date.box().right <= 393f && days.box().right <= 393f, "row $i: inside the screen")
        }
    }

    @Test
    fun `at the largest text size the earlier times of a closed spot stand date over days and no month breaks`() = runDesktopComposeUiTest(393, 6000) {
        openSpot(closedRoutes(earlier), PlatformA11y.Ax5)
        assertDatesAboveDays(2)
    }

    @Test
    fun `at the largest text size the earlier times of an open spot stand date over days and no month breaks`() = runDesktopComposeUiTest(393, 6000) {
        setContent { PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, a11y = PlatformA11y.Ax5) { h -> SpotPage(h.stores.today, ankle, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.PAST_DATE + 0).isNotEmpty() }
        waitForIdle()
        assertDatesAboveDays(3)
    }

    @Test
    fun `at the largest text size an earlier time is dated with the short months as the reports are`() = runDesktopComposeUiTest(393, 6000) {
        openSpot(closedRoutes(earlier), PlatformA11y.Ax5)
        val shown = (0..1).map { first(SpotTags.PAST_DATE + it).config.getOrNull(SemanticsProperties.Text)?.joinToString("") { t -> t.text } }
        assertEquals(listOf("19 – 22 nov", "3 – 7 sep"), shown)
    }

    @Test
    fun `at the largest text size the days of an earlier time are not larger than its date`() = runDesktopComposeUiTest(393, 6000) {
        openSpot(closedRoutes(earlier), PlatformA11y.Ax5)
        val date = first(SpotTags.PAST_DATE + 0).layout()?.layoutInput?.style?.fontSize
        val days = first(SpotTags.PAST_DAYS + 0).layout()?.layoutInput?.style?.fontSize
        assertTrue(date != null && days != null && days.value <= date.value, "the days are not larger than the date: $days against $date")
    }

    @Test
    fun `at the largest text size the days of an earlier time are in regular weight and the date keeps its weight`() = runDesktopComposeUiTest(393, 6000) {
        openSpot(closedRoutes(earlier), PlatformA11y.Ax5)
        val days = first(SpotTags.PAST_DAYS + 0).layout()?.layoutInput?.style?.fontWeight
        val date = first(SpotTags.PAST_DATE + 0).layout()?.layoutInput?.style?.fontWeight
        assertEquals(androidx.compose.ui.text.font.FontWeight.Normal, days, "the days are regular")
        assertTrue(date != null && date != androidx.compose.ui.text.font.FontWeight.Normal, "the date stays heavier: $date")
    }

    @Test
    fun `at the default size an earlier time keeps the date and the days in one row with the month written out`() = runDesktopComposeUiTest(393, 2400) {
        openSpot(closedRoutes(earlier), null)
        val date = first(SpotTags.PAST_DATE + 0)
        val days = first(SpotTags.PAST_DAYS + 0)
        assertTrue(days.box().top < date.box().bottom, "one row: date ${date.box()}, days ${days.box()}")
        assertEquals("19 – 22 november", date.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text })
    }

    /** #323: between the default size and the accessibility sizes the text layer does not measure, so a range it kept whole was cut inside its month. */
    @Test
    fun `at xxxl no line of an earlier time across two months ends inside a word`() {
        fun past(since: String, until: String) = Json.parseToJsonElement("""{"since":"$since","until":"$until","days":7,"kind":"STIFF","closedBy":"GONE"}""")
        val times = JsonArray(listOf(past("2026-10-28", "2026-11-03"), past("2025-11-30", "2025-12-06"), past("2025-09-16", "2025-09-22")))
        for (w in listOf(320, 393)) runDesktopComposeUiTest(w, 6000) {
            openSpot(closedRoutes(times), dev.opencoach.mobile.ui.snapshot.XxxLarge)
            var wraps = false
            for (i in 0..2) {
                val l = first(SpotTags.PAST_DATE + i).layout() ?: error("no layout $i")
                val lines = (0 until l.lineCount).map { l.layoutInput.text.text.substring(l.getLineStart(it), l.getLineEnd(it)) }
                wraps = wraps || lines.size > 1
                assertTrue(lines.dropLast(1).all { it.last() == ' ' || it.last() == '–' }, "$w, row $i: every line ends at a space or the dash: $lines")
            }
            assertTrue(wraps, "$w: some date takes more than one line, or this proves nothing")
        }
    }

    @Test
    fun `at the largest text size a sore spot on the page Herstel has its mark at the first line and one left edge`() {
        for (w in listOf(320, 393)) runDesktopComposeUiTest(w, 20000) {
            setContent {
                PageHost(mutableMapOf("/api/status" to CheckinHarness.statusWith(listOf(ankle))), mutableListOf(), emptyMap(), {}, a11y = PlatformA11y.Ax5) { h ->
                    val state by h.stores.today.status.state.collectAsState()
                    (state as? LoadState.Data)?.let { DomainPage(h.stores.today, it.value, Domain.RECOVERY, {}) {} }
                }
            }
            waitUntil(timeoutMillis = 10_000) { tagged(DOMAIN_SPOT_MARK_TAG + ankle).isNotEmpty() }
            waitForIdle()
            val mark = first(DOMAIN_SPOT_MARK_TAG + ankle).box()
            val text = onAllNodes(hasText("›", substring = true), useUnmergedTree = true).fetchSemanticsNodes().first { it.layout() != null && it.box().top < mark.bottom && it.box().bottom > mark.top }
            val l = text.layout() ?: error("no layout")
            assertTrue(l.lineCount > 1, "$w: the text wraps, or this proves nothing")
            val firstLine = text.box().top + (l.getLineTop(0) + l.getLineBottom(0)) / 2f
            assertTrue(kotlin.math.abs(mark.center.y - firstLine) <= 3f, "$w: the mark (${mark.center.y}) stands at the first line ($firstLine)")
            assertTrue(!l.layoutInput.text.text.startsWith(" "), "$w: no typed space moves the first line to the right")
        }
    }

    // ---- what a closed spot's page leaves out ----

    @Test
    fun `a closed spot page without patterns has no together section and no advice to see a physiotherapist`() = runDesktopComposeUiTest(393, 3000) {
        openSpot(closedRoutes(earlier), null)
        assertTrue(!has("Wat bij jou samenvalt"), "no section without patterns")
        assertTrue(!has("Wordt het erger"), "no advice about a spot that is not open")
        assertTrue(has("Eerdere keren"), "the earlier times stay")
    }

    @Test
    fun `an open spot page keeps its together section and its advice`() = runDesktopComposeUiTest(393, 3000) {
        setContent { PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, a11y = null) { h -> SpotPage(h.stores.today, ankle, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.QUESTION).isNotEmpty() }
        waitForIdle()
        assertTrue(has("Wat bij jou samenvalt"), "the section")
        assertTrue(has("Wordt het erger"), "the advice")
    }

    @Test
    fun `an open spot page with the body coach shows Wat helpt`() = runDesktopComposeUiTest(393, 4000) {
        setContent { PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}) { h -> SpotPage(h.stores.today, ankle, {}, body = h.stores.body) } }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.QUESTION).isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { has("Wat helpt") }
    }

    @Test
    fun `a closed spot page with the body coach shows no Wat helpt although the coach answers for the part`() = runDesktopComposeUiTest(393, 4000) {
        val seen = mutableListOf<String>()
        setContent { PageHost(closedRoutes(earlier), seen, emptyMap(), {}) { h -> SpotPage(h.stores.today, ankle, {}, body = h.stores.body) } }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.QUESTION).isNotEmpty() && tagged(SpotTags.ANSWERS).isNotEmpty() }
        waitForIdle()
        assertTrue(tagged(SpotTags.PAST_DATE + 0).isNotEmpty(), "the closed page is loaded")
        assertTrue(!has("Wat helpt"), "a closed spot has no Wat helpt")
    }

    @Test
    fun `a closed spot page names the count of earlier times without daarom meestal`() = runDesktopComposeUiTest(393, 3000) {
        openSpot(closedRoutes(earlier), null)
        assertTrue(has("Eerdere keren${Char(0xA0)}· 2${Char(0xA0)}keer"), "the aside is the count")
        assertTrue(!has("daarom"), "no word about 'meestal' on a closed spot")
    }

    /** The line (0-based) on which [word] starts in the text node that holds [text], in the layout as drawn. */
    private fun ComposeUiTest.lineOf(text: String, word: String): Int {
        val node = onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull { it.layout() != null }
            ?: error("no text node holding $text")
        val layout = node.layout() ?: error("no layout")
        val at = layout.layoutInput.text.text.lastIndexOf(word)
        assertTrue(at >= 0, "$word is in ${layout.layoutInput.text.text}")
        return layout.getLineForOffset(at)
    }

    @Test
    fun `at the largest text size the count of earlier times and its word stand on one line`() = runDesktopComposeUiTest(393, 6000) {
        openSpot(closedRoutes(earlier), PlatformA11y.Ax5)
        val count = "2${Char(0xA0)}keer"
        assertEquals(lineOf(count, "2"), lineOf(count, "keer"), "2 and keer on one line")
    }

    @Test
    fun `at the largest text size on an open spot the count and daarom meestal stay glued`() = runDesktopComposeUiTest(393, 6000) {
        setContent { PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, a11y = PlatformA11y.Ax5) { h -> SpotPage(h.stores.today, ankle, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.PAST_DATE + 0).isNotEmpty() }
        waitForIdle()
        assertEquals(lineOf("daarom", "3"), lineOf("daarom", "keer"), "3 and keer on one line")
        val held = onAllNodes(hasText("daarom", substring = true), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull { it.layout() != null }?.layout()?.layoutInput?.text?.text
        assertEquals(lineOf("daarom", "daarom"), lineOf("daarom", "'meestal'"), "daarom and 'meestal' on one line in ${held?.replace("\n", "|")?.replace(Char(0xA0), '_')}")
    }

    // ---- the mark of the eyebrow ----

    @Test
    fun `at the default size the mark of the eyebrow is centred on its first line`() = runDesktopComposeUiTest(393, 3000) {
        setContent { PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, a11y = null) { h -> SpotPage(h.stores.today, ankle, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.EYEBROW_MARK).isNotEmpty() }
        waitForIdle()
        val eyebrow = first(SpotTags.EYEBROW)
        val mark = first(SpotTags.EYEBROW_MARK).box()
        val l = eyebrow.layout() ?: error("no layout")
        val lineCentre = eyebrow.box().top + (l.getLineTop(0) + l.getLineBottom(0)) / 2f
        val markCentre = (mark.top + mark.bottom) / 2f
        assertTrue(kotlin.math.abs(markCentre - lineCentre) <= 1.5f, "the mark's centre $markCentre against the line's $lineCentre")
    }

    @Test
    fun `at the largest text size the mark of the eyebrow is centred on its first line`()= runDesktopComposeUiTest(393, 6000) {
        setContent { PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, a11y = PlatformA11y.Ax5) { h -> SpotPage(h.stores.today, ankle, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.EYEBROW_MARK).isNotEmpty() }
        waitForIdle()
        val eyebrow = first(SpotTags.EYEBROW)
        val mark = first(SpotTags.EYEBROW_MARK).box()
        val l = eyebrow.layout() ?: error("no layout")
        val lineCentre = eyebrow.box().top + (l.getLineTop(0) + l.getLineBottom(0)) / 2f
        val markCentre = (mark.top + mark.bottom) / 2f
        assertTrue(kotlin.math.abs(markCentre - lineCentre) < 1f, "the mark's centre $markCentre against the first line's $lineCentre")
    }
}
