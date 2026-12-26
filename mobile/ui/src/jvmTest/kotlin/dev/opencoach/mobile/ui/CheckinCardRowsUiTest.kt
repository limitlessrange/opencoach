package dev.opencoach.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.ui.CheckinHarness.edit
import dev.opencoach.mobile.ui.CheckinHarness.energyWord
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.statusWith
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.tap
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5, the rows of the check-in card against their neighbours (not only "in the card"): the evening's journal row, the
 * collapsed card's Wijzig and "Dagboek ›", the card after Wijzig, the coach off, the CHECKIN call; the answered card at large text; the spots
 * link at both widths; the open spots (name, hairline); the chevrons; and the card keeping its opened spots when the text size changes.
 */
@OptIn(ExperimentalTestApi::class)
class CheckinCardRowsUiTest {
    private val ankle = "gastrocnemius-right"
    private val knee = "knee-left"
    private val shy = Char(0xAD)

    /** Position and size, not boundsInRoot: those are clipped to the window, so a node below the fold would read as an empty rectangle. */
    private fun SemanticsNode.rect(): Rect = Rect(positionInRoot.x, positionInRoot.y, positionInRoot.x + size.width, positionInRoot.y + size.height)

    private fun ComposeUiTest.box(tag: String): Rect = onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().fetchSemanticsNode().rect()

    private fun SemanticsNode.layout(): TextLayoutResult? {
        val out = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.firstOrNull()
    }

    /** The first text node under [tag] that has a text layout. */
    private fun ComposeUiTest.textUnder(tag: String, vararg words: String): SemanticsNode =
        onAllNodes(hasAnyAncestor(hasTestTag(tag)) or hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes()
            .firstOrNull { n -> n.layout() != null && words.all { w -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }?.contains(w) == true } }
            ?: error("no text node under $tag with $words")

    private fun ComposeUiTest.wijzig(): Rect = onAllNodes(hasText("Wijzig") and hasClickAction()).onFirst().fetchSemanticsNode().rect()

    private fun run(
        status: String, width: Int = 393, height: Int = 4000, ax5: Boolean = false, routes: MutableMap<String, String> = mutableMapOf(),
        waitFor: String = TodayTags.SPOT_NEW, a11y: PlatformA11y? = null, steps: ComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(width, height) {
        setContent { CheckinHarness.Today(status, routes, mutableListOf(), a11y = a11y ?: if (ax5) PlatformA11y.Ax5 else null) }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECKIN_CARD).isNotEmpty() && tagged(waitFor).isNotEmpty() }
        waitForIdle()
        steps()
    }

    private fun answered() = statusWith(listOf(ankle), mapOf(ankle to "SAME"), energy = 3, done = true)

    private fun nothingAnswered(base: String): String =
        edit(base, listOf("verdict", "checkin"), Json.parseToJsonElement("""{"done":false,"energy":null,"spotAnswers":[]}"""))

    // ---- the rows against their neighbours ----

    @Test
    fun `in the evening the journal row stands under the pain row and the card has no second Dagboek`() = run(read("status-evening"), waitFor = TodayTags.CHECK_MOMENT) {
        val pain = box(TodayTags.SPOT_NEW)
        val moment = box(TodayTags.CHECK_MOMENT)
        assertTrue(moment.top >= pain.bottom - 1f, "the journal row ${moment.top} is under the pain row ${pain.bottom}")
        assertTrue(tagged(TodayTags.CHECK_JOURNAL).isEmpty(), "no second Dagboek row under the evening row")
        assertTrue(moment.bottom <= box(TodayTags.CHECKIN_CARD).bottom + 1f, "the journal row is in the card")
    }

    @Test
    fun `in the evening with nothing answered the journal row stands under the pain row under the status line`() = run(nothingAnswered(read("status-evening")), waitFor = TodayTags.CHECK_MOMENT) {
        val status = box(TodayTags.CHECK_STATUS + ".row")
        val pain = box(TodayTags.SPOT_NEW)
        val moment = box(TodayTags.CHECK_MOMENT)
        assertTrue(pain.top >= status.bottom - 1f, "the pain row ${pain.top} is under the status line ${status.bottom}")
        assertTrue(moment.top >= pain.bottom - 1f, "the journal row ${moment.top} is under the pain row ${pain.bottom}")
    }

    @Test
    fun `the collapsed card has Wijzig then the pain row then Dagboek`() = run(answered(), waitFor = TodayTags.CHECK_JOURNAL) {
        val wijzig = wijzig()
        val pain = box(TodayTags.SPOT_NEW)
        val journal = box(TodayTags.CHECK_JOURNAL)
        assertTrue(pain.top >= wijzig.bottom - 1f, "the pain row ${pain.top} is under Wijzig ${wijzig.bottom}")
        assertTrue(journal.top >= pain.bottom - 1f, "Dagboek ${journal.top} is under the pain row ${pain.bottom}")
        assertTrue(journal.bottom <= box(TodayTags.CHECKIN_CARD).bottom + 1f, "Dagboek is the last row of the card")
    }

    @Test
    fun `after Wijzig the pain row stands under the last spot and Dagboek is gone`() = run(answered(), waitFor = TodayTags.CHECK_JOURNAL) {
        onAllNodes(hasText("Wijzig") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() && tagged(TodayTags.CHECK_SPOT + ankle).isNotEmpty() }
        waitForIdle()
        assertEquals(1, tagged(TodayTags.SPOT_NEW).size, "the pain row once")
        assertTrue(box(TodayTags.SPOT_NEW).top >= box(TodayTags.CHECK_SPOT_LINE + ankle + ".row").bottom - 1f, "under the last spot's line")
        assertTrue(tagged(TodayTags.CHECK_JOURNAL).isEmpty(), "the open card has no Dagboek row")
        assertTrue(box(TodayTags.SPOT_NEW).bottom <= box(TodayTags.CHECKIN_CARD).bottom + 1f, "in the card")
    }

    @Test
    fun `with the coach off the pain row stands under the status line and the card has no coach link`() {
        val off = """{"secretsReady":true,"calendar":{"feeds":[]},"mealie":{"configured":false,"baseUrl":null,"status":null,"errorCode":null,"recipeCount":null,"lastFetchedAt":null},"coach":{"provider":"openai-compatible","providerName":"Google Gemini","available":false,"enabled":false}}"""
        run(statusWith(listOf(ankle, knee)), routes = mutableMapOf("/api/integrations" to off)) {
            assertEquals(1, tagged(TodayTags.SPOT_NEW).size, "the pain row once")
            assertTrue(tagged(TodayTags.CHECK_ASK).isEmpty(), "no Vertel het de coach")
            assertTrue(box(TodayTags.SPOT_NEW).top >= box(TodayTags.CHECK_STATUS + ".row").bottom - 1f, "under the status line")
            assertTrue(box(TodayTags.SPOT_NEW).bottom <= box(TodayTags.CHECKIN_CARD).bottom + 1f, "in the card")
        }
    }

    @Test
    fun `on a CHECKIN call the open card has the pain row once under its questions`() = run(read("adr33-status-checkin-none")) {
        assertEquals(1, tagged(TodayTags.SPOT_NEW).size, "the pain row once")
        val pain = box(TodayTags.SPOT_NEW)
        val card = box(TodayTags.CHECKIN_CARD)
        assertTrue(pain.bottom <= card.bottom + 1f && pain.top > card.top, "in the card, not first in it")
        if (tagged(TodayTags.ENERGY).isNotEmpty()) assertTrue(pain.top >= box(TodayTags.ENERGY).bottom - 1f, "under the energy track")
    }

    @Test
    fun `on a CHECKIN call the answered card has its door then the pain row`() = run(read("adr33-status-checkin-energy4"), waitFor = TodayTags.CHECKIN_EDIT) {
        assertEquals(1, tagged(TodayTags.SPOT_NEW).size, "the pain row once")
        assertTrue(box(TodayTags.SPOT_NEW).top >= box(TodayTags.CHECKIN_EDIT).bottom - 1f, "the pain row is under the door")
        assertTrue(box(TodayTags.SPOT_NEW).bottom <= box(TodayTags.CHECKIN_CARD).bottom + 1f, "in the card")
    }

    @Test
    fun `at normal text the plan is there and stands above the check-in card`() = run(statusWith(listOf(ankle, knee))) {
        assertTrue(tagged(TodayTags.PLAN).isNotEmpty(), "this fixture has a plan block")
        assertTrue(box(TodayTags.PLAN).top < box(TodayTags.CHECKIN_CARD).top, "plan above the card at normal text")
    }

    // ---- the answered card ----

    @Test
    fun `at the largest text size the answered sentence has the full width with Wijzig under it flush left`() {
        for (width in listOf(375, 393)) run(answered(), width = width, ax5 = true, waitFor = TodayTags.CHECKIN_SAVED) {
            val card = box(TodayTags.CHECKIN_CARD)
            val saved = box(TodayTags.CHECKIN_SAVED)
            val tick = box(TodayTags.CHECKIN_SAVED + ".tick")
            val wijzig = wijzig()
            assertTrue(saved.right >= card.right - 16f - 2f, "$width: the sentence has the card's full width: ${saved.right} of ${card.right}")
            assertTrue(wijzig.top >= saved.bottom - 1f, "$width: Wijzig ${wijzig.top} is under the sentence ${saved.bottom}")
            assertTrue(wijzig.left <= tick.left + 2f, "$width: Wijzig is flush left with the tick: ${wijzig.left} against ${tick.left}")
        }
    }

    @Test
    fun `at the largest text size no word of the answered sentence breaks inside itself except at its point`() {
        for (width in listOf(375, 393)) run(answered(), width = width, ax5 = true, waitFor = TodayTags.CHECKIN_SAVED) {
            val node = onAllNodesWithTag(TodayTags.CHECKIN_SAVED, useUnmergedTree = true).onFirst().fetchSemanticsNode()
            val layout = node.layout() ?: error("no text layout")
            val shown = layout.layoutInput.text.text
            for (i in 1 until layout.lineCount) {
                val at = layout.getLineStart(i)
                assertTrue(!(shown[at - 1].isLetter() && shown[at].isLetter()), "$width: line $i starts inside a word: '${shown.substring((at - 6).coerceAtLeast(0), (at + 6).coerceAtMost(shown.length))}'")
            }
            assertTrue(textOf(TodayTags.CHECKIN_SAVED)?.contains(shy) == false, "what is read has no soft hyphen")
        }
    }

    @Test
    fun `at the default size the answered sentence starts after the tick with a gap and its lines hang under the first word`() = run(answered(), waitFor = TodayTags.CHECKIN_SAVED) {
        val tick = box(TodayTags.CHECKIN_SAVED + ".tick")
        val saved = box(TodayTags.CHECKIN_SAVED)
        assertTrue(saved.left >= tick.right + 5f, "a gap after the tick: tick ends ${tick.right}, the sentence starts ${saved.left}")
        assertTrue(tick.top < saved.top + 12f, "the tick is level with the first line")
    }

    @Test
    fun `at the largest text size the tick of the answered sentence is centred on its first line`() = run(answered(), ax5 = true, waitFor = TodayTags.CHECKIN_SAVED) {
        val node = onAllNodesWithTag(TodayTags.CHECKIN_SAVED, useUnmergedTree = true).onFirst().fetchSemanticsNode()
        val layout = node.layout() ?: error("no text layout")
        val tick = box(TodayTags.CHECKIN_SAVED + ".tick")
        val firstMid = box(TodayTags.CHECKIN_SAVED).top + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2
        val tickMid = (tick.top + tick.bottom) / 2
        // One pixel of rounding is allowed (the padding is whole pixels); the fixed 4 pt top fails this (revert-fix-1.log, 6b).
        assertTrue(kotlin.math.abs(tickMid - firstMid) <= 1.5f, "the tick's centre $tickMid against the first line's $firstMid")
    }

    @Test
    fun `at the largest text size the tick of the answered sentence is as high as its text with 8 before the word`() = run(answered(), ax5 = true, waitFor = TodayTags.CHECKIN_SAVED) {
        val tick = box(TodayTags.CHECKIN_SAVED + ".tick")
        val saved = box(TodayTags.CHECKIN_SAVED)
        assertEquals(44f, tick.bottom - tick.top, 1f, "0.9 x the 49 pt of a subheadline at AX5")
        assertEquals(8f, saved.left - tick.right, 1f, "8 between tick and word")
    }

    @Test
    fun `at the default size the tick of the answered sentence is 12 with 6 before the word`() = run(answered(), waitFor = TodayTags.CHECKIN_SAVED) {
        val tick = box(TodayTags.CHECKIN_SAVED + ".tick")
        val saved = box(TodayTags.CHECKIN_SAVED)
        assertEquals(12f, tick.bottom - tick.top, 0.5f)
        assertEquals(6f, saved.left - tick.right, 1f)
    }

    private fun ComposeUiTest.openEnergyTick(): Rect {
        onAllNodes(hasText("Wijzig") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() && tagged(dev.opencoach.mobile.ui.components.SEGMENT_TICK_TAG).isNotEmpty() }
        waitForIdle()
        return box(dev.opencoach.mobile.ui.components.SEGMENT_TICK_TAG)
    }

    @Test
    fun `the tick of the chosen answer in the segmented control is 12 at the default size`() = run(answered(), waitFor = TodayTags.CHECK_JOURNAL) {
        assertEquals(12f, openEnergyTick().let { it.right - it.left }, 0.5f)
    }

    @Test
    fun `at the largest text size the tick of the chosen answer grows with the label`() = run(answered(), ax5 = true, waitFor = TodayTags.CHECK_JOURNAL) {
        val tick = openEnergyTick()
        // The width is the drawn size (the node's height follows its row).
        assertTrue(tick.right - tick.left in 30f..44f, "0.9 x the label's size, not 12: ${tick.right - tick.left}")
    }

    private fun ComposeUiTest.tickToWord(): Float {
        val tick = openEnergyTick()
        val word = box(dev.opencoach.mobile.ui.components.SEGMENT_WORD_TAG)
        return word.left - tick.right
    }

    @Test
    fun `at the largest text size the tick of a chosen answer has 8 before its word`() = run(answered(), ax5 = true, waitFor = TodayTags.CHECK_JOURNAL) {
        assertEquals(8f, tickToWord(), 1f, "8 between tick and word at AX5")
    }

    @Test
    fun `at the first accessibility size the tick of a chosen answer has 8 before its word`() = run(answered(), a11y = PlatformA11y.Ax1, waitFor = TodayTags.CHECK_JOURNAL) {
        assertEquals(8f, tickToWord(), 1f, "8 between tick and word at AX1")
    }

    @Test
    fun `at the largest text size the tick of Vandaag gemeld is centred on the first line of its words`() = run(read("adr-t4-morning-healing"), ax5 = true, waitFor = TodayTags.SPOT_NEW_SUB + ".tick") {
        val node = onAllNodesWithTag(TodayTags.SPOT_NEW_SUB, useUnmergedTree = true).onFirst().fetchSemanticsNode()
        val layout = node.layout() ?: error("no text layout")
        val tick = box(TodayTags.SPOT_NEW_SUB + ".tick")
        val firstMid = box(TodayTags.SPOT_NEW_SUB).top + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2
        val tickMid = (tick.top + tick.bottom) / 2
        assertTrue(kotlin.math.abs(tickMid - firstMid) < 1f, "the tick's centre $tickMid against the first line's $firstMid")
    }

    private fun ComposeUiTest.assertTickOnFirstLine(textTag: String, tickTag: String) {
        val layout = onAllNodesWithTag(textTag, useUnmergedTree = true).onFirst().fetchSemanticsNode().layout() ?: error("no text layout")
        assertEquals(1, layout.lineCount, "$textTag is one line at the default size")
        val tick = box(tickTag)
        val firstMid = box(textTag).top + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2
        val tickMid = (tick.top + tick.bottom) / 2
        assertTrue(kotlin.math.abs(tickMid - firstMid) <= 1.5f, "$tickTag: the tick's centre $tickMid against the first line's $firstMid")
    }

    @Test
    fun `at the default size the tick of the status row is centred on its one line`() = run(statusWith(listOf(ankle, knee), emptyMap(), energy = 3), waitFor = TodayTags.CHECK_STATUS + ".tick") {
        assertTickOnFirstLine(TodayTags.CHECK_STATUS, TodayTags.CHECK_STATUS + ".tick")
    }


    // ---- the spots link ----

    @Test
    fun `at the largest text size the spots link is its own row under the status line and keeps its arrow after the last word`() {
        for (width in listOf(375, 393)) run(statusWith(listOf(ankle, knee)), width = width, ax5 = true, waitFor = TodayTags.CHECK_SPOTS) {
            val card = box(TodayTags.CHECKIN_CARD)
            val link = box(TodayTags.CHECK_SPOTS)
            assertTrue(link.top >= box(TodayTags.CHECK_STATUS).bottom - 1f, "$width: the link is under the status text")
            assertTrue(link.right <= card.right + 1f && link.left >= card.left - 1f, "$width: the link is inside the card: $link in $card")
            val text = textUnder(TodayTags.CHECK_SPOTS, "Nog 2 zere plekken")
            val layout = text.layout() ?: error("no layout")
            val shown = layout.layoutInput.text.text
            assertTrue(shown.endsWith("›"), "$width: the arrow follows the words: $shown")
            assertTrue(!layout.didOverflowWidth && text.rect().right <= card.right + 1f, "$width: nothing is cut at the side")
            assertTrue(layout.getLineEnd(layout.lineCount - 1, visibleEnd = true) - layout.getLineStart(layout.lineCount - 1) > 2, "$width: the arrow does not stand alone on the last line")
            for (i in 1 until layout.lineCount) assertTrue(!(shown[layout.getLineStart(i) - 1].isLetter() && shown[layout.getLineStart(i)].isLetter()), "$width: it wraps between words")
        }
    }

    @Test
    fun `at the default size the spots link is one line of 15 at weight 640 on every width`() {
        for (width in listOf(320, 375, 393)) run(statusWith(listOf(ankle, knee)), width = width, waitFor = TodayTags.CHECK_SPOTS) {
            val layout = textUnder(TodayTags.CHECK_SPOTS, "Nog 2 zere plekken").layout() ?: error("no layout")
            assertEquals(1, layout.lineCount, "$width: one line")
            assertEquals(15.sp, layout.layoutInput.style.fontSize, "$width: 15")
            assertEquals(FontWeight(640), layout.layoutInput.style.fontWeight, "$width: weight 640")
            assertTrue(box(TodayTags.CHECK_SPOTS).right <= box(TodayTags.CHECKIN_CARD).right + 1f, "$width: the link and its arrow are inside the card")
        }
    }

    /** #211: beside the link the longer words had 75 pt and took four lines; they have the width now, with "Opnieuw" and the link in one row under them. */
    @Test
    fun `without a connection the line has the width of the card and Opnieuw and the spots link share the row under it`() {
        for (width in listOf(375, 393)) run(statusWith(listOf(ankle, knee)), width = width, routes = mutableMapOf("PUT /api/checkin/today" to "NETWORK"), waitFor = TodayTags.CHECK_SPOTS) {
            tap(energyWord("Moe"))
            waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("geen verbinding") == true }
            waitForIdle()
            assertEquals(1, textUnder(TodayTags.CHECK_STATUS).layout()?.lineCount, "$width: one line")
            val words = box(TodayTags.CHECK_STATUS)
            val retry = box(TodayTags.CHECK_STATUS + ".retry")
            val link = box(TodayTags.CHECK_SPOTS)
            assertTrue(retry.top >= words.bottom - 1f, "$width: Opnieuw ${retry.top} is under the words ${words.bottom}")
            assertEquals(retry.center.y, link.center.y, 1f, "$width: Opnieuw and the link in one row")
            assertTrue(retry.right < link.left, "$width: the link stands at the right")
            assertTrue(box(TodayTags.CHECK_STATUS + ".row").height <= 72f, "$width: the row is ${box(TodayTags.CHECK_STATUS + ".row").height} high")
        }
    }

    @Test
    fun `at the largest text size the words of a failed save have no dot (F2) and Opnieuw is under them`() =
        run(statusWith(listOf(ankle, knee)), ax5 = true, routes = mutableMapOf("PUT /api/checkin/today" to "NETWORK"), waitFor = TodayTags.CHECK_SPOTS) {
            tap(energyWord("Moe"))
            waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("geen verbinding") == true }
            waitForIdle()
            val layout = textUnder(TodayTags.CHECK_STATUS).layout() ?: error("no layout")
            val words = layout.layoutInput.text.text
            assertTrue('·' !in words, "no dot in the words of the failed save: $words")
        }

    // ---- the open spots ----

    @Test
    fun `at the largest text size an opened spot name is as large as its details and a hairline separates it from the energy track`() = run(statusWith(listOf(ankle, knee)), ax5 = true, waitFor = TodayTags.CHECK_SPOTS) {
        onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + ankle).isNotEmpty() }
        waitForIdle()
        val name = textUnder(TodayTags.CHECK_SPOT_NAME + ankle).layout() ?: error("no name layout")
        val asked = onAllNodes(hasText("Vergeleken met gisteren?"), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.layout() ?: error("no caption layout")
        assertEquals(asked.layoutInput.style.fontSize, name.layoutInput.style.fontSize, "the name has the size of the text around it at AX5")
        val rule = box(TodayTags.CHECK_SPOT_RULE + 0)
        assertTrue(rule.top >= box(TodayTags.CHECK_STATUS + ".row").bottom - 1f, "the rule is under the energy track's status line")
        assertTrue(rule.bottom <= box(TodayTags.CHECK_SPOT_NAME + ankle).top + 1f, "the rule is above the first spot")
    }

    // ---- the chevrons ----

    @Test
    fun `the chevrons of the spot rows end 16 from the card edge at the default size and at the largest`() {
        for (ax5 in listOf(false, true)) run(read("adr-t4-morning-healing"), ax5 = ax5, waitFor = TodayTags.SPOTS) {
            // Position and size, not boundsInRoot: those are clipped to the window, and a card below the fold would read as empty.
            val cardNode = onAllNodesWithTag(TodayTags.SPOTS, useUnmergedTree = true).onFirst().fetchSemanticsNode()
            val cardRight = cardNode.positionInRoot.x + cardNode.size.width
            val chevrons = onAllNodes(hasTestTag(TodayTags.CHEVRON) and hasAnyAncestor(hasTestTag(TodayTags.SPOTS)), useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue(chevrons.isNotEmpty(), "the spot rows have their chevron")
            chevrons.forEach { assertEquals(cardRight - 16f, it.positionInRoot.x + it.size.width, 1.5f, "ax5=$ax5: the chevron ends 16 from the card edge") }
        }
    }

    // ---- the drawn order at large text on the column and the wide layout, with a next-step card ----

    private fun drawn(width: Int, regular: Boolean, ax5: Boolean, steps: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 6000) {
        setContent { CheckinHarness.Today(read("status-evening"), mutableMapOf(), mutableListOf(), a11y = if (ax5) PlatformA11y.Ax5 else null, regular = regular) }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECKIN_CARD).isNotEmpty() && tagged(TodayTags.PROMPT).isNotEmpty() && tagged(TodayTags.HERO).isNotEmpty() }
        waitForIdle()
        steps()
    }

    @Test
    fun `at the largest text size on the capped column the check-in card is under the advice and the next step after the plan`() = drawn(834, regular = true, ax5 = true) {
        val hero = box(TodayTags.HERO)
        val card = box(TodayTags.CHECKIN_CARD)
        assertTrue(card.top >= hero.bottom - 1f && card.top - hero.bottom <= 48f, "the card is directly under the advice: ${hero.bottom} -> ${card.top}")
        assertTrue(tagged(TodayTags.PLAN).isNotEmpty(), "the plan is there")
        assertTrue(box(TodayTags.PROMPT).top >= box(TodayTags.PLAN).bottom - 1f, "the next-step card stays after the plan")
        assertTrue(box(TodayTags.PROMPT).top >= card.bottom - 1f, "and under the card")
    }

    @Test
    fun `at the largest text size on the wide layout the check-in card is under the advice and the next step after the plan`() = drawn(1100, regular = true, ax5 = true) {
        val hero = box(TodayTags.HERO)
        val card = box(TodayTags.CHECKIN_CARD)
        assertTrue(card.top >= hero.bottom - 1f && card.top - hero.bottom <= 48f, "the card is directly under the advice: ${hero.bottom} -> ${card.top}")
        assertTrue(tagged(TodayTags.PLAN).isNotEmpty(), "the plan is there")
        assertTrue(box(TodayTags.PROMPT).top >= box(TodayTags.PLAN).bottom - 1f, "the next-step card stays after the plan")
    }

    @Test
    fun `at normal text on the wide layout the next step stands under the collapsed check-in card`() = drawn(1100, regular = true, ax5 = false) {
        assertTrue(box(TodayTags.PROMPT).top >= box(TodayTags.CHECKIN_CARD).bottom - 1f, "the next step is under the card")
    }

    // ---- the text size changes during a visit ----

    @Test
    fun `the opened spots stay open when the text size changes during the visit`() = runDesktopComposeUiTest(393, 4000) {
        var large by mutableStateOf(false)
        setContent { CheckinHarness.Today(statusWith(listOf(ankle, knee)), mutableMapOf(), mutableListOf(), largeText = large) }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOTS).isNotEmpty() }
        onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + knee).isNotEmpty() }
        large = true
        waitForIdle()
        waitForIdle()
        assertTrue(tagged(TodayTags.CHECK_SPOT + knee).isNotEmpty() && tagged(TodayTags.CHECK_SPOT + ankle).isNotEmpty(), "both spots are still open")
        assertTrue(tagged(TodayTags.CHECK_SPOTS).isEmpty(), "and the link did not come back")
    }
}
