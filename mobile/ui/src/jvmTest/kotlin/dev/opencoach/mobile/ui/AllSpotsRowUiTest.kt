package dev.opencoach.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.ui.CheckinHarness.AREA
import dev.opencoach.mobile.ui.CheckinHarness.TAB_BAR
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.CheckinHarness.ANKLE
import dev.opencoach.mobile.ui.CheckinHarness.HIP
import dev.opencoach.mobile.ui.CheckinHarness.KNEE
import dev.opencoach.mobile.ui.CheckinHarness.ready
import dev.opencoach.mobile.ui.CheckinHarness.rowHeight
import dev.opencoach.mobile.ui.CheckinHarness.selectedNode
import dev.opencoach.mobile.ui.CheckinHarness.spotWord
import dev.opencoach.mobile.ui.CheckinHarness.statusWith
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.tap
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.CheckinHarness.threeSpots
import dev.opencoach.mobile.ui.CheckinHarness.top
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5 "All sore spots in one tap" (BL-264) as the card draws it: when the row stands, that a tap is a tap on every spot's
 * track (one request per track), what the row shows of the spots, that nothing moves, and what is spoken. What is selected and said in each
 * row of the state table is `AllSpotsRowTest` (shared); this is the screen.
 */
@OptIn(ExperimentalTestApi::class)
class AllSpotsRowUiTest {
    private val parts = listOf(ANKLE, KNEE, HIP)
    private fun followUp(part: String) = "PUT /api/body/today/$part/follow-up"
    private fun ok(part: String, answer: String) = """{"date":"2026-11-22","partId":"$part","answer":"$answer","updatedAt":"2026-11-22T07:00:00Z"}"""
    private fun routes(answer: String = "SAME") = parts.associate { followUp(it) to ok(it, answer) }.toMutableMap()
    private val failing = """500 {"code":"INTERNAL"}"""
    private val once = "Eén tik voor alle 3"
    private val saved = "Alle 3 opgeslagen"

    private fun List<String>.puts() = synchronized(this) { filter { it.startsWith("PUT /api/body/today/") } }

    private fun allWord(word: String) = hasText(word) and hasAnyAncestor(hasTestTag(TodayTags.CHECK_ALL_TRACK)) and hasClickAction()

    private fun ComposeUiTest.open() {
        onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + parts.last()).isNotEmpty() }
        waitForIdle()
    }

    private fun ComposeUiTest.shows(word: String) = onAllNodes(allWord(word) and selectedNode).fetchSemanticsNodes().size == 1
    private fun ComposeUiTest.spotShows(part: String, word: String) = onAllNodes(spotWord(part, word) and selectedNode).fetchSemanticsNodes().size == 1
    private val nbsp = Char(0xA0)
    private fun ComposeUiTest.line() = textOf(TodayTags.CHECK_ALL_LINE)?.replace(nbsp, ' ')

    private fun run(status: String, routes: MutableMap<String, String>, writes: MutableList<String> = mutableListOf(), height: Int = 3600, a11y: PlatformA11y? = null,
                    gates: Map<String, CompletableDeferred<Unit>> = emptyMap(), width: Int = 393, lang: Lang = Lang.NL, steps: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, height) {
        setContent { CheckinHarness.Today(status, routes, writes, lang = lang, a11y = a11y, gates = gates) }
        ready()
        steps()
    }

    /** One line of text of the node tagged [tag] must not end inside a word: at every wrap the break stands at a space. */
    private fun ComposeUiTest.assertNoWordBreaks(tag: String, where: String) {
        val node = tagged(tag).first()
        val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        val layout = results.firstOrNull() ?: error("no text layout for $tag")
        assertTrue(layout.lineCount >= 1)
        for (i in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(i)
            // A wrap after a space (kept at the end of the line) or before one: never between two letters.
            val atSpace = text.getOrNull(end - 1) == ' ' || text.getOrNull(end) == ' '
            assertTrue(atSpace, "$where: line $i of '${text.replace(nbsp, '~')}' ends inside a word at $end")
        }
    }

    // ---- when the row stands ----

    @Test
    fun `the row is not there before the spots are open and stands between the status line and the first spot after the link`() = run(threeSpots(), routes()) {
        assertTrue(tagged(TodayTags.CHECK_ALL).isEmpty(), "closed: no row")
        assertTrue(onAllNodes(hasText("Nog 3 zere plekken") and hasAnyAncestor(hasTestTag(TodayTags.CHECK_SPOTS)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the link names all three")
        open()
        assertEquals(1, tagged(TodayTags.CHECK_ALL).size)
        val rule = top(TodayTags.CHECK_ALL_RULE)
        val row = top(TodayTags.CHECK_ALL)
        val below = top(TodayTags.CHECK_SPOT_RULE + "0")
        val first = top(TodayTags.CHECK_SPOT_NAME + ANKLE)
        assertTrue(top(TodayTags.CHECK_STATUS + ".row") < rule && rule < row && row < below && below < first, "status line, hairline, row, hairline, first spot: $rule $row $below $first")
        assertEquals(once, line())
        assertEquals(1, tagged(TodayTags.CHECK_ALL_TRACK).size)
    }

    @Test
    fun `the row is still there after the row's saves are held and the card is left and come back to`() = runDesktopComposeUiTest(393, 3600) {
        val gate = CompletableDeferred<Unit>()
        var shown by mutableStateOf(true)
        setContent { CheckinHarness.Today(threeSpots(), routes(), mutableListOf(), gates = parts.associate { "/api/body/today/$it/follow-up" to gate }, shown = { shown }) }
        ready()
        open()
        tap(allWord("Zelfde"))
        waitUntil(timeoutMillis = 10_000) { shows("Zelfde") }
        shown = false // a spot page, another tab: the card's composition is gone, the queue stays held at the gate
        waitForIdle()
        shown = true
        ready()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + parts.last()).isNotEmpty() }
        assertEquals(1, tagged(TodayTags.CHECK_ALL).size, "the row is still there with the saves held")
        assertTrue(shows("Zelfde"), "and it shows the held answer")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { line() == saved }
    }

    @Test
    fun `the row is not there with two spots`() = run(statusWith(listOf(ANKLE, KNEE)), routes()) {
        open2()
        assertTrue(tagged(TodayTags.CHECK_ALL).isEmpty() && tagged(TodayTags.CHECK_ALL_RULE).isEmpty())
    }

    private fun ComposeUiTest.open2() {
        onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + KNEE).isNotEmpty() }
        waitForIdle()
    }

    @Test
    fun `the row is not there under Wijzig on an answered day`() = runDesktopComposeUiTest(393, 3600) {
        val status = threeSpots(mapOf(ANKLE to "SAME", KNEE to "SAME", HIP to "SAME"), energy = 3, done = true)
        setContent { CheckinHarness.Today(status, routes(), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECKIN_CARD).isNotEmpty() && tagged(TodayTags.SPOT_NEW).isNotEmpty() }
        waitForIdle()
        onAllNodes(hasText("Wijzig") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + HIP).isNotEmpty() }
        waitForIdle()
        assertTrue(tagged(TodayTags.CHECK_ALL).isEmpty(), "Wijzig opens the answered spots without the row")
    }

    // ---- a tap is a tap on every track ----

    @Test
    fun `a tap on Zelfde answers every spot and the row and the spots show it`() {
        val writes = mutableListOf<String>()
        run(threeSpots(), routes(), writes) {
            open()
            tap(allWord("Zelfde"))
            waitUntil(timeoutMillis = 10_000) { line() == saved }
            assertEquals(3, writes.puts().size, "one request per track: ${writes.puts()}")
            assertEquals(parts.toSet(), parts.filter { p -> writes.puts().any { it.startsWith(followUp(p)) && it.contains("SAME") } }.toSet())
            assertTrue(shows("Zelfde"))
            parts.forEach { assertTrue(spotShows(it, "Zelfde"), "$it") }
            assertEquals("Opgeslagen · telt mee in je advies", textOf(TodayTags.CHECK_SPOT_LINE + KNEE))
            assertEquals(1, tagged(TodayTags.CHECK_ALL_LINE + ".tick").size, "with its drawn tick")
        }
    }

    @Test
    fun `a tap in the row answers a spot that had another answer too`() = run(threeSpots(), routes()) {
        open()
        tap(spotWord(KNEE, "Slechter"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + KNEE) == "Opgeslagen · telt mee in je advies" }
        assertNull(onAllNodes(allWord("Slechter") and selectedNode).fetchSemanticsNodes().firstOrNull(), "one spot alone: nothing selected in the row")
        assertEquals(once, line())
        tap(allWord("Zelfde"))
        waitUntil(timeoutMillis = 10_000) { line() == saved }
        assertTrue(spotShows(KNEE, "Zelfde"), "the spot that was on Slechter is on Zelfde")
        // A second tap with another word does something too.
        tap(allWord("Beter"))
        waitUntil(timeoutMillis = 10_000) { shows("Beter") }
        parts.forEach { assertTrue(spotShows(it, "Beter"), it) }
    }

    @Test
    fun `the line stays at one tap for all until the last answer is in`() {
        val gate = CompletableDeferred<Unit>()
        val gates = mapOf("/api/body/today/$HIP/follow-up" to gate)
        run(threeSpots(), routes(), gates = gates) {
            open()
            tap(allWord("Zelfde"))
            waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + ANKLE) == "Opgeslagen · telt mee in je advies" }
            assertTrue(shows("Zelfde"), "selected at once")
            assertEquals(once, line(), "one of three is not in")
            gate.complete(Unit)
            waitUntil(timeoutMillis = 10_000) { line() == saved }
        }
    }

    @Test
    fun `one spot not stored selects nothing and says it and Zelfde again sends only that spot`() {
        val writes = mutableListOf<String>()
        val r = routes()
        r[followUp(HIP)] = failing
        run(threeSpots(), r, writes) {
            open()
            tap(allWord("Zelfde"))
            waitUntil(timeoutMillis = 10_000) { line() == "Bij 1 plek niet opgeslagen" }
            assertTrue(onAllNodes(selectedNode and hasAnyAncestor(hasTestTag(TodayTags.CHECK_ALL_TRACK))).fetchSemanticsNodes().isEmpty(), "nothing selected in the row")
            assertEquals("‘Zelfde’ is niet opgeslagen", textOf(TodayTags.CHECK_SPOT_LINE + HIP))
            assertTrue(tagged(TodayTags.CHECK_ALL_LINE + ".retry").isEmpty(), "no Opnieuw in the row")
            r[followUp(HIP)] = ok(HIP, "SAME")
            writes.clear()
            tap(allWord("Zelfde"))
            waitUntil(timeoutMillis = 10_000) { line() == saved }
            assertEquals(listOf(followUp(HIP)), writes.puts().map { it.substringBefore(" {") }, "the two that were stored are not sent again")
            assertEquals("", textOf(TodayTags.CHECK_SPOT_LINE + HIP).let { if (it == "Opgeslagen · telt mee in je advies") "" else it }, "its failed line is gone")
        }
    }

    @Test
    fun `none stored says Bij 3 plekken niet opgeslagen`() {
        val r = routes().also { m -> parts.forEach { m[followUp(it)] = failing } }
        run(threeSpots(), r) {
            open()
            tap(allWord("Zelfde"))
            waitUntil(timeoutMillis = 10_000) { line() == "Bij 3 plekken niet opgeslagen" }
        }
    }

    @Test
    fun `one spot refused for good leaves all from the next tap and the number goes down`() {
        val r = routes()
        r[followUp(HIP)] = """409 {"code":"NO_FOLLOW_UP"}"""
        run(threeSpots(), r) {
            open()
            tap(allWord("Zelfde"))
            waitUntil(timeoutMillis = 10_000) { line() == "Bij 1 plek niet opgeslagen" }
            tap(allWord("Beter"))
            waitUntil(timeoutMillis = 10_000) { line() == "Alle 2 opgeslagen" }
            assertTrue(shows("Beter"))
        }
    }

    @Test
    fun `a spot changed by itself takes the word from the row`() = run(threeSpots(), routes()) {
        open()
        tap(allWord("Zelfde"))
        waitUntil(timeoutMillis = 10_000) { line() == saved }
        tap(spotWord(KNEE, "Beter"))
        waitUntil(timeoutMillis = 10_000) { line() == once }
        assertTrue(onAllNodes(selectedNode and hasAnyAncestor(hasTestTag(TodayTags.CHECK_ALL_TRACK))).fetchSemanticsNodes().isEmpty())
    }

    // ---- nothing moves ----

    private fun ComposeUiTest.assertStays(first: Float, height: Int, where: String) {
        assertEquals(first, top(TodayTags.CHECK_ALL_TRACK), "the row's answers: $where")
        assertEquals(height, rowHeight(TodayTags.CHECK_ALL), "the row's height: $where")
    }

    @Test
    fun `the row stands in place across every state at the default size`() {
        val gate = CompletableDeferred<Unit>()
        val r = routes()
        r[followUp(HIP)] = failing
        run(threeSpots(), r, gates = mapOf("/api/body/today/$KNEE/follow-up" to gate)) {
            open()
            val first = top(TodayTags.CHECK_ALL_TRACK)
            val height = rowHeight(TodayTags.CHECK_ALL)
            tap(allWord("Zelfde"))
            waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + ANKLE) == "Opgeslagen · telt mee in je advies" }
            assertStays(first, height, "while the answers go in")
            gate.complete(Unit)
            waitUntil(timeoutMillis = 10_000) { line() == "Bij 1 plek niet opgeslagen" }
            assertStays(first, height, "with one failed")
            r[followUp(HIP)] = ok(HIP, "SAME")
            tap(allWord("Zelfde"))
            waitUntil(timeoutMillis = 10_000) { line() == saved }
            assertStays(first, height, "all stored")
        }
    }

    @Test
    fun `the row stands in place across the states at the largest text size`() {
        val gate = CompletableDeferred<Unit>()
        val r = routes()
        r[followUp(HIP)] = failing
        run(threeSpots(), r, height = 9000, a11y = PlatformA11y.Ax5, gates = mapOf("/api/body/today/$KNEE/follow-up" to gate)) {
            open()
            val first = top(TodayTags.CHECK_ALL_TRACK)
            val tapped = allWord("Zelfde")
            tap(tapped)
            waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + ANKLE) == "Opgeslagen · telt mee in je advies" }
            assertEquals(first, top(TodayTags.CHECK_ALL_TRACK), "while the answers go in")
            gate.complete(Unit)
            waitUntil(timeoutMillis = 10_000) { line() == "Bij 1 plek niet opgeslagen" }
            assertEquals(first, top(TodayTags.CHECK_ALL_TRACK), "with one failed (the line may grow below its room, the control above does not move)")
            r[followUp(HIP)] = ok(HIP, "SAME")
            tap(tapped)
            waitUntil(timeoutMillis = 10_000) { line() == saved }
            assertEquals(first, top(TodayTags.CHECK_ALL_TRACK), "all stored")
        }
    }

    @Test
    fun `at the largest text size the answers stand one under the other`() = run(threeSpots(), routes(), height = 9000, a11y = PlatformA11y.Ax5) {
        open()
        val tops = listOf("Beter", "Zelfde", "Slechter", "Weg").map { w -> onAllNodes(allWord(w)).onFirst().fetchSemanticsNode().positionInRoot.y }
        assertTrue(tops.zipWithNext().all { (a, b) -> a < b }, "$tops")
        val track = top(TodayTags.CHECK_ALL_TRACK)
        assertTrue(tops.all { it >= track }, "all in one outline")
    }

    // ---- when it opens ----

    @Test
    fun `the page moves so the row with its answers stands 8 above the bottom`() = runDesktopComposeUiTest(393, 640) {
        setContent { CheckinHarness.Today(threeSpots(), routes(), mutableListOf()) }
        ready()
        onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ALL).isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { top(TodayTags.CHECK_ALL) + rowHeight(TodayTags.CHECK_ALL) <= 640f }
        waitForIdle()
        val bottom = top(TodayTags.CHECK_ALL) + rowHeight(TodayTags.CHECK_ALL)
        assertTrue(bottom <= 640f - 8f + 1f, "the row ends at $bottom, 8 above the bottom of a 640 window")
        assertTrue(top(TodayTags.CHECK_ALL) >= 0f)
    }

    @Test
    fun `with two spots the first spot with its answers is brought up too`() = runDesktopComposeUiTest(393, 640) {
        setContent { CheckinHarness.Today(statusWith(listOf(ANKLE, KNEE)), routes(), mutableListOf()) }
        ready()
        onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + ANKLE).isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { top(TodayTags.CHECK_SPOT + ANKLE) + rowHeight(TodayTags.CHECK_SPOT + ANKLE) <= 640f }
        waitForIdle()
        assertTrue(top(TodayTags.CHECK_SPOT + ANKLE) + rowHeight(TodayTags.CHECK_SPOT + ANKLE) <= 640f - 8f + 1f)
    }

    // ---- when it opens: measured in the scrolling page, not in the window ----

    private val topInset = 59.dp
    private val bottomInset = 34.dp

    /** Opens the spots and waits until the page has stopped moving or [done] holds (a revert that never gets there ends in the asserts, not in a timeout). */
    private fun ComposeUiTest.openInShell(done: () -> Boolean) {
        onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ALL).isNotEmpty() }
        runCatching { waitUntil(timeoutMillis = 4_000) { done() } }
        waitForIdle()
    }

    private fun ComposeUiTest.answersEnd() = top(TodayTags.CHECK_ALL_TRACK) + rowHeight(TodayTags.CHECK_ALL_TRACK)

    @Test
    fun `the answers of the row end at least 8 above the floating tab bar of a window with a status bar and a home indicator`() = runDesktopComposeUiTest(393, 640) {
        setContent { CheckinHarness.Today(threeSpots(), routes(), mutableListOf(), topInset = topInset, bottomInset = bottomInset, tabBar = true) }
        ready()
        val areaTop = top(AREA)
        assertEquals(59f, areaTop, "the page starts under the status bar")
        openInShell { answersEnd() <= top(TAB_BAR) - 8f + 1f }
        val barTop = top(TAB_BAR)
        assertEquals(640f - 34f - 72f, barTop, "the bar stands above the home indicator")
        assertTrue(answersEnd() <= barTop - 8f + 1f, "the answers end at ${answersEnd()}, the tab bar starts at $barTop")
        assertTrue(top(TodayTags.CHECK_ALL) >= areaTop, "the row's top is not pushed out of the page")
    }

    // #84: the clearance the native shell gives (`ScreenViewController`: the safe area's bottom + 16). The page is drawn edge to edge, the
    // floating bar (49 + the 34 of the home indicator) lies over its foot and the clearance is 83 + 16.

    @Test
    fun `with the native shell's clearance of the safe bottom plus 16 the answers end above the floating bar`() = runDesktopComposeUiTest(393, 640) {
        setContent { CheckinHarness.Today(threeSpots(), routes(), mutableListOf(), topInset = topInset, tabBar = true, barHeight = 83.dp, clearance = 99.dp) }
        ready()
        openInShell { answersEnd() <= 640f - 99f - 8f + 1f }
        val barTop = top(TAB_BAR)
        assertEquals(640f - 83f, barTop, "the bar floats over the foot of the page")
        assertTrue(answersEnd() <= 640f - 99f - 8f + 1f, "the answers end at ${answersEnd()}: 8 above the clearance (${640f - 99f})")
        assertTrue(answersEnd() <= barTop - 8f, "and so above the bar at $barTop")
        assertTrue(top(TodayTags.CHECK_ALL) >= top(AREA), "the row's top stays in the page")
    }

    @Test
    fun `on the wide layout with its clearance of 36 and no bar at the foot the answers end 8 above the clearance`() = runDesktopComposeUiTest(834, 640) {
        setContent { CheckinHarness.Today(threeSpots(), routes(), mutableListOf(), regular = true, topInset = 24.dp, clearance = 36.dp) }
        ready()
        openInShell { answersEnd() <= 640f - 36f - 8f + 1f }
        assertTrue(answersEnd() <= 640f - 36f - 8f + 1f, "the answers end at ${answersEnd()}, the clearance starts at ${640f - 36f}")
        assertTrue(top(TodayTags.CHECK_ALL) >= top(AREA), "the row's top stays in the page")
    }

    @Test
    fun `at large text the title of the row comes to the top of the page 8 under it and not under the status bar`() = runDesktopComposeUiTest(393, 852) {
        setContent { CheckinHarness.Today(threeSpots(), routes(), mutableListOf(), a11y = PlatformA11y.Ax5, topInset = topInset, bottomInset = bottomInset, tabBar = true) }
        ready()
        val areaTop = top(AREA)
        openInShell { top(TodayTags.CHECK_ALL) <= areaTop + 9f }
        val title = top(TodayTags.CHECK_ALL)
        assertTrue(title >= areaTop, "the title at $title is under the status bar (the page starts at $areaTop)")
        assertTrue(title <= areaTop + 8f + 2f, "the title at $title, the page starts at $areaTop: 8 under it")
    }

    @Test
    fun `with Reduce Motion the page jumps in a few frames and without it the page still moves after them`() {
        fun settled(reduce: Boolean): Pair<Float, Float> {
            var early = 0f
            var final = 0f
            runDesktopComposeUiTest(393, 852) {
                setContent { CheckinHarness.Today(threeSpots(), routes(), mutableListOf(), a11y = PlatformA11y.Ax5.copy(reduceMotion = reduce), topInset = topInset, bottomInset = bottomInset, tabBar = true) }
                ready()
                onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performScrollTo()
                waitForIdle()
                mainClock.autoAdvance = false
                onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClick()
                repeat(14) { mainClock.advanceTimeByFrame() }
                early = if (tagged(TodayTags.CHECK_ALL).isEmpty()) -1f else top(TodayTags.CHECK_ALL)
                mainClock.autoAdvance = true
                waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ALL).isNotEmpty() }
                waitForIdle()
                final = top(TodayTags.CHECK_ALL)
            }
            return early to final
        }
        val (reducedEarly, reducedFinal) = settled(reduce = true)
        assertEquals(reducedFinal, reducedEarly, "Reduce Motion: already there after a few frames")
        val (animatedEarly, animatedFinal) = settled(reduce = false)
        assertTrue(animatedEarly != animatedFinal, "animated: still on its way after the same frames ($animatedEarly, $animatedFinal)")
    }

    // ---- who is one of all ----

    private val calf = "calf-left"

    /** Three spots asked at the start plus a fourth the status lists but has answered today (not asked, so held only when its own page answers). */
    private fun threeAskedOneAnswered(): String {
        val base = threeSpots(mapOf(calf to "SAME"))
        val spots = Json.parseToJsonElement(base).jsonObject.getValue("recovery").jsonObject.getValue("spots") as JsonArray
        val knee = spots.map { it.jsonObject }.first { it.getValue("part").jsonPrimitive.content == KNEE }
        val fourth = JsonObject(knee + ("part" to JsonPrimitive(calf)) + ("answeredToday" to JsonPrimitive(true)))
        return CheckinHarness.edit(base, listOf("recovery", "spots"), JsonArray(spots + fourth))
    }

    @Test
    fun `a spot held in the visit makes it Alle 4 and the next tap in the row answers it too`() = runDesktopComposeUiTest(393, 3600) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var host: AppHost? = null
        val r = routes().also { it[followUp(calf)] = ok(calf, "SAME") }
        setContent { CheckinHarness.Today(threeAskedOneAnswered(), r, writes, gates = mapOf("/api/body/today/$calf/follow-up" to gate), onHost = { host = it }) }
        ready()
        open()
        assertEquals(once, line(), "three at the start")
        host?.stores?.today?.answerSpot(calf, BodyAnswer.BETTER) // the fourth spot's own page answers; Vandaag stays composed under it
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + calf).isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { line() == "Eén tik voor alle 4" }
        tap(allWord("Zelfde"))
        waitUntil(timeoutMillis = 10_000) { spotShows(calf, "Zelfde") }
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { line() == "Alle 4 opgeslagen" }
        assertTrue(writes.puts().any { it.startsWith(followUp(calf)) && it.contains("SAME") }, "the fourth was answered by the row: ${writes.puts()}")
    }

    // ---- nothing moves: the failed line has the room of the tallest line ----

    @Test
    fun `the answers do not move when the failed line appears at the largest text size in English on 375`() {
        for (failedParts in listOf(parts, listOf(HIP))) {
            val r = routes()
            failedParts.forEach { r[followUp(it)] = failing }
            val expected = if (failedParts.size == 3) "3 spots were not saved" else "1 spot was not saved"
            run(threeSpots(), r, height = 9000, a11y = PlatformA11y.Ax5, width = 375, lang = Lang.EN) {
                open()
                val first = top(TodayTags.CHECK_ALL_TRACK)
                val height = rowHeight(TodayTags.CHECK_ALL)
                tap(allWord("Same"))
                waitUntil(timeoutMillis = 10_000) { line() == expected }
                assertEquals(first, top(TodayTags.CHECK_ALL_TRACK), "the answers stay when '$expected' appears")
                assertEquals(height, rowHeight(TodayTags.CHECK_ALL), "the row keeps its height")
            }
        }
    }

    // ---- spoken ----

    @Test
    fun `one group named Alle plekken sinds gisteren described by its line`() = run(threeSpots(), routes()) {
        open()
        val group = SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription) and hasContentDescription("Alle plekken sinds gisteren")
        assertEquals(1, onAllNodes(group).fetchSemanticsNodes().size)
        assertEquals(once, onAllNodes(group).onFirst().fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)?.replace(nbsp, ' '))
        // The title is the group's picture: it is not a second stop.
        assertEquals(0, onAllNodes(hasText("Alle plekken sinds gisteren")).fetchSemanticsNodes().size)
        tap(allWord("Zelfde"))
        waitUntil(timeoutMillis = 10_000) { line() == saved }
        assertEquals(saved, onAllNodes(group).onFirst().fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)?.replace(nbsp, ' '))
    }

    @Test
    fun `the number of the line never stands alone on a line`() = run(threeSpots(), routes()) {
        open()
        assertEquals("Eén tik voor alle${nbsp}3", textOf(TodayTags.CHECK_ALL_LINE), "the 3 is bound to alle")
        tap(allWord("Zelfde"))
        waitUntil(timeoutMillis = 10_000) { line() == saved }
        assertEquals("Alle${nbsp}3 opgeslagen", textOf(TodayTags.CHECK_ALL_LINE), "bound to ONE neighbour, the word before it")
    }

    @Test
    fun `no line of the row ends inside a word at the largest text size on 393 and 375`() {
        for (width in listOf(393, 375)) {
            run(threeSpots(), routes(), height = 9000, a11y = PlatformA11y.Ax5, width = width) {
                open()
                assertNoWordBreaks(TodayTags.CHECK_ALL_LINE, "$width once")
                tap(allWord("Zelfde"))
                waitUntil(timeoutMillis = 10_000) { line() == saved }
                assertNoWordBreaks(TodayTags.CHECK_ALL_LINE, "$width saved")
            }
            val failedAll = routes().also { m -> parts.forEach { m[followUp(it)] = failing } }
            run(threeSpots(), failedAll, height = 9000, a11y = PlatformA11y.Ax5, width = width) {
                open()
                tap(allWord("Zelfde"))
                waitUntil(timeoutMillis = 10_000) { line() == "Bij 3 plekken niet opgeslagen" }
                assertNoWordBreaks(TodayTags.CHECK_ALL_LINE, "$width failed")
            }
            run(threeSpots(), failedAll, height = 9000, a11y = PlatformA11y.Ax5, width = width, lang = Lang.EN) {
                open()
                tap(allWord("Same"))
                waitUntil(timeoutMillis = 10_000) { line() == "3 spots were not saved" }
                assertNoWordBreaks(TodayTags.CHECK_ALL_LINE, "$width failed in English")
            }
        }
    }

    @Test
    fun `the number is bound to the word before it and to the word after it when it starts the line`() {
        assertEquals("alle${nbsp}3 spots", dev.opencoach.mobile.ui.screens.today.bindNumber("alle 3 spots", 3))
        assertEquals("3${nbsp}spots were not saved", dev.opencoach.mobile.ui.screens.today.bindNumber("3 spots were not saved", 3))
        assertEquals("Bij${nbsp}3 plekken niet opgeslagen", dev.opencoach.mobile.ui.screens.today.bindNumber("Bij 3 plekken niet opgeslagen", 3))
    }

    @Test
    fun `the link focus goes to the first answer of the row`() = run(threeSpots(), routes()) {
        open()
        onAllNodes(allWord("Beter")).onFirst().assertIsFocused()
        assertTrue(onAllNodes(selectedNode and hasAnyAncestor(hasTestTag(TodayTags.CHECK_ALL_TRACK))).fetchSemanticsNodes().isEmpty(), "nothing is chosen by that")
    }

    @Test
    fun `after a tap in the row only the row line speaks and a tap on a spot makes its own line speak`() = run(threeSpots(), routes()) {
        open()
        fun live(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().first().config.getOrNull(SemanticsProperties.LiveRegion)
        assertEquals(LiveRegionMode.Polite, live(TodayTags.CHECK_ALL_LINE))
        assertEquals(LiveRegionMode.Polite, live(TodayTags.CHECK_SPOT_LINE + ANKLE), "before any tap in the row")
        tap(allWord("Zelfde"))
        waitUntil(timeoutMillis = 10_000) { line() == saved }
        assertEquals(LiveRegionMode.Polite, live(TodayTags.CHECK_ALL_LINE))
        parts.forEach { assertNull(live(TodayTags.CHECK_SPOT_LINE + it), "$it stays silent for the row") }
        tap(spotWord(KNEE, "Beter"))
        waitUntil(timeoutMillis = 10_000) { live(TodayTags.CHECK_SPOT_LINE + KNEE) == LiveRegionMode.Polite }
        assertNull(live(TodayTags.CHECK_SPOT_LINE + ANKLE), "the other spots stay as they were")
    }
}
