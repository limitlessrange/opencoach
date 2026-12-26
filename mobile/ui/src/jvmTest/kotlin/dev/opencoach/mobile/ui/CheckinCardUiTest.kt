package dev.opencoach.mobile.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.CheckinHarness.energy
import dev.opencoach.mobile.ui.CheckinHarness.energyWord
import dev.opencoach.mobile.ui.CheckinHarness.noSpots
import dev.opencoach.mobile.ui.CheckinHarness.provisional
import dev.opencoach.mobile.ui.CheckinHarness.ready
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.rowHeight
import dev.opencoach.mobile.ui.CheckinHarness.selectedNode
import dev.opencoach.mobile.ui.CheckinHarness.spotWord
import dev.opencoach.mobile.ui.CheckinHarness.spots
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.tap
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.CheckinHarness.top
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5, the check-in card on Vandaag: what each state shows and what a tap does. The order of saving is
 * `CheckinSaverTest`'s (shared, no screen); here is what the card makes of it. Synthetic fixtures; the writes the app sent are asserted.
 */
@OptIn(ExperimentalTestApi::class)
class CheckinCardUiTest {
    private val put = "PUT /api/checkin/today"
    private val followUp = "PUT /api/body/today/gastrocnemius-right/follow-up"
    private val spotA = "gastrocnemius-right"

    private fun routes(vararg more: Pair<String, String>) = mutableMapOf(*more)
    private fun List<String>.count(prefix: String) = synchronized(this) { count { it.startsWith(prefix) } }

    /** The server's answer to a stored energy (the shape of the app's own check-in write test, ApiClientTest). */
    private val checkinOk = """{"date":"2026-11-22","energy":4,"updatedAt":"2026-11-22T07:00:00Z"}"""

    // The tick is drawn (tagged "<line>.tick"), so the text node holds the words alone (A-N1).
    private val oneTap = "Opgeslagen · telt mee in je advies"

    @Test
    fun `one tap on a word saves once and the line says Opgeslagen`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        setContent { CheckinHarness.Today(noSpots(read("status")), routes(put to checkinOk), writes) }
        ready()
        assertEquals("Telt mee in je advies", textOf(TodayTags.CHECK_STATUS), "first view")
        tap(energyWord("Moe"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == oneTap }
        assertEquals(1, writes.count(put), "one request: $writes")
        assertTrue(synchronized(writes) { writes.first { it.startsWith(put) } }.contains("\"energy\":2"), "Moe is step 2: $writes")
        assertEquals(1, onAllNodes(energyWord("Moe") and selectedNode).fetchSemanticsNodes().size, "the word is selected")
    }

    @Test
    fun `a provisional call says so in the first view and after the tap`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        setContent { CheckinHarness.Today(provisional(noSpots(read("status"))), routes(put to checkinOk), writes) }
        ready()
        assertEquals("Geeft een voorlopig advies", textOf(TodayTags.CHECK_STATUS))
        tap(energyWord("Fris"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == "Opgeslagen · je advies is voorlopig" }
    }

    @Test
    fun `a failed save goes back to the stored answer and Opnieuw sends the same word again`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val r = routes(put to """500 {"code":"INTERNAL"}""")
        setContent { CheckinHarness.Today(noSpots(read("status")), r, writes) }
        ready()
        tap(energyWord("Moe"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == "‘Moe’ is niet opgeslagen" }
        assertTrue(onAllNodes(energyWord("Moe") and selectedNode).fetchSemanticsNodes().isEmpty(), "back to the stored answer: none")
        assertEquals(1, tagged(TodayTags.CHECK_STATUS + ".retry").size, "Opnieuw is there")
        r[put] = checkinOk
        tap(hasTestTag(TodayTags.CHECK_STATUS + ".retry"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == oneTap }
        val puts = synchronized(writes) { writes.filter { it.startsWith(put) } }
        assertEquals(2, puts.size, "$puts")
        assertTrue(puts.all { it.contains("\"energy\":2") }, "the same word both times: $puts")
        assertTrue(tagged(TodayTags.CHECK_STATUS + ".retry").isEmpty(), "Opnieuw is gone")
    }

    /** #211: a save the server never saw names the cause; the answer that did come, an error, does not (the test above). */
    @Test
    fun `without a connection the failed line says so and Opnieuw stays`() = runDesktopComposeUiTest(393, 2400) {
        val r = routes(put to "NETWORK")
        setContent { CheckinHarness.Today(noSpots(read("status")), r, mutableListOf()) }
        ready()
        tap(energyWord("Moe"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == "‘Moe’ is niet opgeslagen: geen verbinding" }
        r[put] = checkinOk
        tap(hasTestTag(TodayTags.CHECK_STATUS + ".retry"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == oneTap }
    }

    @Test
    fun `the link Nog 2 zere plekken opens all due spots and the focus goes to the first`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        setContent { CheckinHarness.Today(read("status"), routes(), writes) }
        ready()
        assertEquals("Nog 2 zere plekken", linkText())
        assertTrue(tagged(TodayTags.CHECK_SPOT + spotA).isEmpty(), "no spot track before the link")
        onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClickAndWait(this)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + spotA).isNotEmpty() }
        assertEquals(2, onAllNodes(hasTestTagPrefix(TodayTags.CHECK_SPOT_NAME)).fetchSemanticsNodes().size, "both due spots are open")
        assertTrue(tagged(TodayTags.CHECK_SPOTS).isEmpty(), "the link goes")
        onAllNodes(hasTestTagPrefix(TodayTags.CHECK_SPOT_NAME)).onFirst().assertIsFocused()
    }

    @Test
    fun `a spot answer has its own line and a failed one says so under that spot`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val r = routes(followUp to """500 {"code":"INTERNAL"}""")
        setContent { CheckinHarness.Today(spots(read("status"), 1), r, writes) }
        ready()
        assertEquals("Nog 1 zere plek", linkText())
        onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClickAndWait(this)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + spotA).isNotEmpty() }
        assertEquals("", textOf(TodayTags.CHECK_SPOT_LINE + spotA), "its line is there from the first moment")
        tap(spotWord(spotA, "Slechter"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + spotA) == "‘Slechter’ is niet opgeslagen" }
        assertTrue(textOf(TodayTags.CHECK_STATUS)?.contains("niet opgeslagen") == false, "the failure is under the spot, not in the status line")
        r.remove(followUp)
        tap(hasTestTag(TodayTags.CHECK_SPOT_LINE + spotA + ".retry"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + spotA) == oneTap }
        val puts = synchronized(writes) { writes.filter { it.startsWith(followUp) } }
        assertEquals(2, puts.size)
        assertTrue(puts.all { it.contains("WORSE") }, "$puts")
    }

    @Test
    fun `energy known from an earlier visit with spots due shows the stored word and Opgeslagen`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        setContent { CheckinHarness.Today(energy(read("status"), 3), routes(), writes) }
        ready()
        assertEquals("Opgeslagen", textOf(TodayTags.CHECK_STATUS))
        assertEquals(1, tagged(TodayTags.CHECK_STATUS + ".tick").size, "with its drawn tick")
        assertEquals(1, onAllNodes(energyWord("Oké") and selectedNode).fetchSemanticsNodes().size, "the stored word is selected")
        assertTrue(tagged(TodayTags.CHECK_SPOTS).isNotEmpty(), "the link stands beside it")
    }

    @Test
    fun `everything answered says Meegenomen after the re-read and a failure after it shows the failed word`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val r = routes(put to checkinOk)
        setContent { CheckinHarness.Today(noSpots(read("status")), r, writes) }
        ready()
        tap(energyWord("Moe"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.startsWith("Meegenomen") == true }
        r[put] = """500 {"code":"INTERNAL"}"""
        tap(energyWord("Vol"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == "‘Vol’ is niet opgeslagen" }
        assertEquals(1, tagged(TodayTags.CHECK_STATUS + ".retry").size)
    }

    @Test
    fun `on a CHECKIN call the card never says Meegenomen and has no coach link`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        setContent { CheckinHarness.Today(noSpots(read("adr33-status-checkin-none")), routes(put to checkinOk), writes) }
        ready()
        assertTrue(tagged(TodayTags.CHECK_ASK).isEmpty(), "no Vertel het de coach: the question is the first read")
        assertEquals("", textOf(TodayTags.CHECK_STATUS), "the headline asks: the line is empty but there")
        assertTrue(onAllNodes(hasText("Even checken")).fetchSemanticsNodes().isNotEmpty(), "the title")
        tap(energyWord("Oké"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == oneTap }
        Thread.sleep(2500)
        waitForIdle()
        assertEquals(oneTap, textOf(TodayTags.CHECK_STATUS), "the line stays at Opgeslagen")
    }

    @Test
    fun `the energy track stays in place across every state at the default size`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val r = routes(put to """500 {"code":"INTERNAL"}""")
        setContent { CheckinHarness.Today(read("status"), r, writes) }
        ready()
        val first = top(TodayTags.ENERGY)
        val line = rowHeight(TodayTags.CHECK_STATUS + ".row")
        tap(energyWord("Moe"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("niet opgeslagen") == true }
        assertEquals(first, top(TodayTags.ENERGY), "after a failed tap")
        assertEquals(line, rowHeight(TodayTags.CHECK_STATUS + ".row"), "the status line keeps its height")
        r[put] = checkinOk
        tap(hasTestTag(TodayTags.CHECK_STATUS + ".retry"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == "Opgeslagen" }
        assertEquals(first, top(TodayTags.ENERGY), "after a saved tap")
        assertEquals(line, rowHeight(TodayTags.CHECK_STATUS + ".row"))
        onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClickAndWait(this)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + spotA).isNotEmpty() }
        assertEquals(first, top(TodayTags.ENERGY), "with the spots open")
    }

    @Test
    fun `the energy track stays in place across the states at the largest text size`() = runDesktopComposeUiTest(393, 6000) {
        val writes = mutableListOf<String>()
        val r = routes(put to """500 {"code":"INTERNAL"}""")
        setContent { CheckinHarness.Today(noSpots(read("status")), r, writes, a11y = PlatformA11y.Ax5) }
        ready()
        val first = top(TodayTags.ENERGY)
        tap(energyWord("Moe"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("niet opgeslagen") == true }
        assertEquals(first, top(TodayTags.ENERGY), "after a failed tap at AX5")
        r[put] = checkinOk
        tap(hasTestTag(TodayTags.CHECK_STATUS + ".retry"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == oneTap }
        assertEquals(first, top(TodayTags.ENERGY), "after a saved tap at AX5")
    }

    @Test
    fun `at the largest text size the selected word and its tick stay inside the segment in NL and EN`() {
        for ((lang, spotWordText, energyWordText) in listOf(Triple(Lang.NL, "Slechter", "Leeg"), Triple(Lang.EN, "Worse", "Empty"))) {
            runDesktopComposeUiTest(393, 6000) {
                val writes = mutableListOf<String>()
                setContent { CheckinHarness.Today(read("status"), routes(put to checkinOk), writes, lang = lang, a11y = PlatformA11y.Ax5) }
                ready()
                tap(energyWord(energyWordText))
                waitUntil(timeoutMillis = 10_000) { onAllNodes(energyWord(energyWordText) and selectedNode).fetchSemanticsNodes().isNotEmpty() }
                waitForIdle()
                assertInside(energyWordText, TodayTags.ENERGY)
                onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClickAndWait(this)
                waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + spotA).isNotEmpty() }
                tap(spotWord(spotA, spotWordText))
                waitUntil(timeoutMillis = 10_000) { onAllNodes(spotWord(spotA, spotWordText) and selectedNode).fetchSemanticsNodes().isNotEmpty() }
                waitForIdle()
                assertInside(spotWordText, TodayTags.CHECK_SPOT + spotA)
            }
        }
    }

    /** The text node of [word] under [track] lies inside its segment (the clickable that holds it): nothing cut at the edge. */
    private fun androidx.compose.ui.test.ComposeUiTest.assertInside(word: String, track: String) {
        val segment = onAllNodes(hasText(word) and hasAnyAncestor(hasTestTag(track)) and hasClickAction() and selectedNode).onFirst().fetchSemanticsNode()
        val text = onAllNodes(hasText(word) and hasAnyAncestor(hasTestTag(track)), useUnmergedTree = true).fetchSemanticsNodes()
            .firstOrNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { s -> s.text } == word }
        assertNotNull(text, "the word $word has its own text node")
        val s = segment.boundsInRoot
        val t = text.boundsInRoot
        assertTrue(t.left >= s.left - 0.5f && t.right <= s.right + 0.5f, "$word: text $t inside segment $s")
    }

    private fun androidx.compose.ui.test.ComposeUiTest.linkText(): String =
        tagged(TodayTags.CHECK_SPOTS).first().let { n ->
            fun all(node: androidx.compose.ui.semantics.SemanticsNode): String =
                (node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { it.text } ?: "") + node.children.joinToString("") { all(it) }
            all(n)
        }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performClickAndWait(t: androidx.compose.ui.test.ComposeUiTest) {
        performClick()
        t.waitForIdle()
    }

    private fun hasTestTagPrefix(prefix: String) = androidx.compose.ui.test.SemanticsMatcher("tag starts with $prefix") {
        it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith(prefix) == true
    }
}
