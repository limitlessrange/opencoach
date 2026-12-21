package dev.opencoach.mobile.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.statusWith
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import androidx.compose.ui.test.performClick
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5 / ADR 0024: "Er doet iets pijn" is a row of the check-in card in every state of its table, exactly once, and the
 * card moves under the advice at large text. One test per state that names the row; the revert of the row makes each of them fail.
 */
@OptIn(ExperimentalTestApi::class)
class PainRowUiTest {
    private val ankle = "gastrocnemius-right"
    private val knee = "knee-left"

    private class Box(val top: Float, val bottom: Float)

    private fun ComposeUiTest.box(tag: String): Box {
        // Position and size, not boundsInRoot: those are clipped to the window, so a node below the fold would read as an empty rectangle.
        val n = onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().fetchSemanticsNode()
        return Box(n.positionInRoot.y, n.positionInRoot.y + n.size.height)
    }

    /** The row stands once and inside the check-in card. */
    private fun ComposeUiTest.assertRowInCard(state: String) {
        assertEquals(1, tagged(TodayTags.SPOT_NEW).size, "$state: the pain row stands exactly once")
        val card = box(TodayTags.CHECKIN_CARD)
        val row = box(TodayTags.SPOT_NEW)
        assertTrue(row.top >= card.top - 1f && row.bottom <= card.bottom + 1f, "$state: the row ${row.top}..${row.bottom} lies in the card ${card.top}..${card.bottom}")
        assertTrue(tagged(TodayTags.SPOTS).isEmpty() || box(TodayTags.SPOTS).let { it.top >= row.bottom - 1f || it.bottom <= row.top + 1f }, "$state: the row is not inside Je lijf")
    }

    private fun run(status: String, ax5: Boolean = false, large: Boolean = false, routes: MutableMap<String, String> = mutableMapOf(), withFunctions: Boolean = false, steps: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(393, 4000) {
            setContent {
                CheckinHarness.Today(status, routes, mutableListOf(), a11y = if (ax5) PlatformA11y.Ax5 else null, largeText = large, withFunctions = withFunctions)
            }
            // The collapsed card has no five words, so the wait is the card and its pain row.
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECKIN_CARD).isNotEmpty() && tagged(TodayTags.SPOT_NEW).isNotEmpty() }
            waitForIdle()
            steps()
        }

    @Test
    fun `the pain row is in the card on the first view with two spots due`() = run(statusWith(listOf(ankle, knee))) {
        assertRowInCard("first view")
        assertTrue(tagged(TodayTags.CHECK_SPOTS).isNotEmpty(), "the spots link stands above it")
        assertTrue(box(TodayTags.CHECK_SPOTS).bottom <= box(TodayTags.SPOT_NEW).top + 1f, "the link comes before the pain row")
    }

    @Test
    fun `the pain row is in the card when the spots are opened`() = run(statusWith(listOf(ankle, knee))) {
        onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + knee).isNotEmpty() }
        assertRowInCard("spots open")
        assertTrue(box(TodayTags.CHECK_SPOT + knee).bottom <= box(TodayTags.SPOT_NEW).top + 1f, "the pain row follows the last spot")
    }

    @Test
    fun `the pain row is in the card when the energy is known and spots are due`() = run(statusWith(listOf(ankle, knee), energy = 3)) {
        assertRowInCard("energy known")
    }

    @Test
    fun `the pain row is in the card when one spot is answered and one is due`() = run(statusWith(listOf(ankle, knee), mapOf(ankle to "SAME"), energy = 3)) {
        assertRowInCard("one answered")
    }

    @Test
    fun `the pain row is in the collapsed card of the next visit`() = run(statusWith(listOf(ankle), mapOf(ankle to "SAME"), energy = 3, done = true)) {
        assertRowInCard("collapsed")
    }

    @Test
    fun `the pain row is the only row of a card with nothing to ask or show`() = run(statusWith(emptyList(), energy = null, done = true)) {
        assertRowInCard("one row")
        val card = box(TodayTags.CHECKIN_CARD)
        val row = box(TodayTags.SPOT_NEW)
        assertTrue(row.top - card.top <= 1f && card.bottom - row.bottom <= 1f, "the row fills the card: ${row.top}..${row.bottom} in ${card.top}..${card.bottom}")
    }

    @Test
    fun `the pain row is in the card at night when the night is pending`() = run(read("adr-t2-night-pending")) {
        assertRowInCard("night pending")
    }

    @Test
    fun `the pain row is in the card at the evening`() = run(read("status-evening")) {
        assertRowInCard("evening")
    }

    @Test
    fun `the pain row is in the card at the largest text size`() = run(statusWith(listOf(ankle, knee)), ax5 = true) {
        assertRowInCard("AX5 first view")
    }

    @Test
    fun `the pain row is in the card with the large text switch`() = run(statusWith(listOf(ankle, knee)), large = true) {
        assertRowInCard("switch first view")
    }

    @Test
    fun `the pain row line says a new spot also when stiff or sore`() = run(statusWith(listOf(ankle))) {
        assertEquals("Een nieuwe plek, ook stijf of met spierpijn", textOf(TodayTags.SPOT_NEW_SUB))
    }

    @Test
    fun `there is no Je lijf card without an open spot and no gap for it`() = run(statusWith(emptyList(), energy = 3, done = true)) {
        assertTrue(tagged(TodayTags.SPOTS).isEmpty(), "no Je lijf card")
        assertRowInCard("no spots")
    }

    // ---- Large text: the card directly under the advice, the next step after the plan ----

    private fun ComposeUiTest.assertLargeOrder(state: String) {
        val hero = box(TodayTags.HERO)
        val card = box(TodayTags.CHECKIN_CARD)
        assertTrue(card.top >= hero.bottom - 1f && card.top - hero.bottom <= 48f, "$state: the check-in card stands directly under the advice (${hero.bottom} -> ${card.top})")
        if (tagged(TodayTags.PLAN).isNotEmpty()) assertTrue(box(TodayTags.PLAN).top >= card.bottom - 1f, "$state: the plan comes after the card")
    }

    @Test
    fun `at AX5 the check-in card stands directly under the advice`() = run(statusWith(listOf(ankle, knee)), ax5 = true) { assertLargeOrder("AX5") }

    @Test
    fun `with the large text switch the check-in card stands directly under the advice`() = run(statusWith(listOf(ankle, knee)), large = true) { assertLargeOrder("switch") }

    @Test
    fun `at normal text the plan stands above the check-in card`() = run(statusWith(listOf(ankle, knee))) {
        assertTrue(tagged(TodayTags.PLAN).isNotEmpty(), "the fixture has a plan block, so this compares something")
        assertTrue(box(TodayTags.PLAN).top < box(TodayTags.CHECKIN_CARD).top, "plan above the card at normal text")
    }

    @Test
    fun `at normal text the next step stands under the collapsed check-in card`() = run(read("status-evening")) {
        assertTrue(tagged(TodayTags.PROMPT).isNotEmpty(), "the evening fixture has a next-step card, so this compares something")
        assertTrue(box(TodayTags.PROMPT).top >= box(TodayTags.CHECKIN_CARD).bottom - 1f, "the next step under the card")
    }

}
