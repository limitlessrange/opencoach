package dev.opencoach.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.CheckinHarness.edit
import dev.opencoach.mobile.ui.CheckinHarness.energyWord
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.ready
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.tap
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The energy row keeps the room of "Telt mee ..." only in a visit that STARTS with that line (design v5 section 13.5, lead 2026-12-18), judged
 * by what the row itself shows at the start, not by the status (the queue can hold the energy before the status does). At the largest text size:
 * what stands under the row never moves with the tap, and where no tap happened no room is left under the text. The pure decision is
 * `CheckinCardTest`'s (shared); these prove the card draws it.
 */
@OptIn(ExperimentalTestApi::class)
class EnergyRoomUiTest {
    private val ankle = "gastrocnemius-right"
    private val knee = "knee-left"
    private val put = "PUT /api/checkin/today"
    private val path = "/api/checkin/today"
    private val failed = """500 {"code":"INTERNAL"}"""
    private val saved = """{"date":"2026-11-22","energy":2,"updatedAt":"2026-11-22T07:00:00Z"}"""

    private fun ComposeUiTest.node(tag: String): SemanticsNode = tagged(tag).firstOrNull() ?: error("no node tagged $tag")
    private fun ComposeUiTest.top(node: SemanticsNode) = node.positionInRoot.y

    /** What stands under the energy row: the spots link, or, where the spots are open, the first spot. */
    private fun ComposeUiTest.belowTop(): Float {
        val link = tagged(TodayTags.CHECK_SPOTS).firstOrNull()
        return top(link ?: node(TodayTags.CHECK_SPOT + ankle))
    }

    /** The room between the status text and what stands under it (the spots link, or the end of the row): the row's padding where no room is kept for a line the row never shows. */
    private fun ComposeUiTest.hole(): Float {
        val row = node(TodayTags.CHECK_STATUS + ".row")
        val text = node(TodayTags.CHECK_STATUS)
        val textBottom = text.positionInRoot.y + text.size.height
        return (tagged(TodayTags.CHECK_SPOTS).firstOrNull()?.positionInRoot?.y ?: (row.positionInRoot.y + row.size.height)) - textBottom
    }

    /** A wait that says what the card showed when it gave up. */
    private fun ComposeUiTest.await(what: String, cond: () -> Boolean) {
        try { waitUntil(timeoutMillis = 10_000, condition = cond) } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            val tags = onAllNodes(androidx.compose.ui.test.SemanticsMatcher("tagged") { it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.TestTag) }, useUnmergedTree = true)
                .fetchSemanticsNodes().map { it.config[androidx.compose.ui.semantics.SemanticsProperties.TestTag] }
            throw AssertionError("waiting for $what: the status line says '${textOf(TodayTags.CHECK_STATUS)}'; tags $tags")
        }
    }

    private fun ax5(status: String, routes: MutableMap<String, String>, gates: Map<String, CompletableDeferred<Unit>> = emptyMap(), shown: () -> Boolean = { true }, content: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(393, 6000) {
            setContent { CheckinHarness.Today(status, routes, mutableListOf(), a11y = PlatformA11y.Ax5, gates = gates, shown = shown) }
            content()
        }

    private fun checkinWithSpots(): String {
        val spots = Json.parseToJsonElement(CheckinHarness.statusWith(listOf(ankle, knee))).jsonObject.getValue("recovery").jsonObject.getValue("spots")
        return edit(read("adr33-status-checkin-none"), listOf("recovery", "spots"), spots)
    }

    private val storedStatus get() = CheckinHarness.statusWith(listOf(ankle, knee), emptyMap(), energy = 3)

    @Test
    fun `at the largest text size a visit through Wijzig with the energy stored keeps what stands under the row in place after a tap`() {
        val done = CheckinHarness.statusWith(listOf(ankle), mapOf(ankle to "SAME"), energy = 3, done = true)
        ax5(done, mutableMapOf(put to saved)) {
            val wijzig = hasText("Wijzig") and hasClickAction()
            await("Wijzig") { onAllNodes(wijzig).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(wijzig).onFirst().performClick()
            ready()
            await("the spot open") { tagged(TodayTags.CHECK_SPOT + ankle).isNotEmpty() }
            val before = belowTop()
            val first = textOf(TodayTags.CHECK_STATUS)
            tap(energyWord("Moe"))
            await("the tap stored (another line than '$first')") { textOf(TodayTags.CHECK_STATUS) != first }
            waitForIdle()
            assertEquals(before, belowTop(), "what stands under the row did not move with the tap")
        }
    }

    @Test
    fun `at the largest text size on a CHECKIN call the first spot stays in place after a tap and no room is kept for Telt mee`() {
        ax5(checkinWithSpots(), mutableMapOf(put to saved)) {
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + ankle).isNotEmpty() }
            ready()
            val before = belowTop()
            assertEquals("", textOf(TodayTags.CHECK_STATUS) ?: "", "the first line of a CHECKIN call is empty")
            tap(energyWord("Moe"))
            await("the tap stored") { textOf(TodayTags.CHECK_STATUS)?.startsWith("Opgeslagen") == true }
            waitForIdle()
            assertEquals(before, belowTop(), "the first spot did not move with the tap")
        }
    }

    /**
     * Case B at screen level. At 393 wide "Telt mee …" is not taller than the stored line that is reserved anyway, so this test also passes
     * with the old status-based signal: the signal itself is proven by CheckinCardTest's pure `asksAtStart` test (re-check of 98c0d72e).
     */
    @Test
    fun `at the largest text size a changed tap still pending at the start keeps the room of Telt mee so the first spot stays in place`() {
        // Case B: the status holds an energy (3), a changed tap (Moe) waits on a slow line, the visit starts with the row showing "Telt mee".
        val gate = CompletableDeferred<Unit>()
        val routes = mutableMapOf(put to saved)
        var shown by mutableStateOf(true)
        // A provisional call: its line before the tap is the longest one, so its room is what keeps the spots in place.
        ax5(CheckinHarness.provisional(storedStatus), routes, mapOf(path to gate), { shown }) {
            ready()
            tap(energyWord("Moe"))
            waitForIdle()
            shown = false
            waitForIdle()
            shown = true // a new visit that starts with the tap pending
            ready()
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + ankle).isNotEmpty() }
            val before = belowTop()
            val atStart = textOf(TodayTags.CHECK_STATUS)
            assertTrue(atStart?.startsWith("Opgeslagen") != true, "the row shows the line before the tap at the start: $atStart")
            gate.complete(Unit)
            waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.startsWith("Opgeslagen") == true }
            waitForIdle()
            assertEquals(before, belowTop(), "the first spot did not move when the pending tap was stored")
        }
    }

    @Test
    fun `at the largest text size a tap not yet read back shows the stored line at the start and keeps no room for Telt mee`() {
        // Case A: tap, leave Vandaag, come back before the re-read lands: the queue holds the energy, the status does not.
        val routes = mutableMapOf(put to saved)
        var shown by mutableStateOf(true)
        ax5(CheckinHarness.statusWith(listOf(ankle, knee)), routes, shown = { shown }) {
            ready()
            tap(energyWord("Moe"))
            waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.startsWith("Opgeslagen") == true }
            shown = false
            waitForIdle()
            shown = true
            ready()
            assertTrue(textOf(TodayTags.CHECK_STATUS)?.startsWith("Opgeslagen") == true, "the stored line at the start: ${textOf(TodayTags.CHECK_STATUS)}")
            assertTrue(hole() <= 8.5f, "no hole under the stored line at the start: ${hole()}")
        }
    }

    @Test
    fun `at the largest text size a failed energy save held at the start leaves the first spot in place when another word is tapped`() {
        val routes = mutableMapOf(put to failed)
        var shown by mutableStateOf(true)
        ax5(storedStatus, routes, shown = { shown }) {
            ready()
            tap(energyWord("Moe"))
            await("the failed line") { textOf(TodayTags.CHECK_STATUS)?.contains("niet opgeslagen") == true }
            shown = false
            waitForIdle()
            shown = true
            ready()
            await("the first spot") { tagged(TodayTags.CHECK_SPOT + ankle).isNotEmpty() }
            assertTrue(textOf(TodayTags.CHECK_STATUS)?.contains("niet opgeslagen") == true, "the failed line is held at the start")
            val before = belowTop()
            routes[put] = saved
            tap(androidx.compose.ui.test.hasTestTag(TodayTags.CHECK_STATUS + ".retry"))
            await("the tap stored") { textOf(TodayTags.CHECK_STATUS)?.startsWith("Opgeslagen") == true }
            waitForIdle()
            assertEquals(before, belowTop(), "the first spot did not move with the tap after the failed line")
        }
    }
}
