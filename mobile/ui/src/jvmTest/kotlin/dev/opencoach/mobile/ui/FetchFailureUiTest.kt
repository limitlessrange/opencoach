package dev.opencoach.mobile.ui

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.ui.theme.PlatformA11y
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.CheckinHarness.read
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5 / D16 (amended 2026-12-16): a failed fetch is said in the age readout ("Ophalen lukte niet · Bijgewerkt 07:12"), on
 * Vandaag and on Verloop, from one flag in the store; the next start clears it. The pull and "Nu ophalen" call the same store function
 * (`FetchReadoutTest` and `StatusStoreTest` pin the flag itself); here is what the screens print.
 */
@OptIn(ExperimentalTestApi::class)
class FetchFailureUiTest {
    private val sync = "POST /api/sync"
    private val failed = """500 {"code":"INTERNAL"}"""
    private val started = """{"result":"STARTED"}"""
    private val disabled = """{"result":"DISABLED"}"""
    // As drawn: a no-break space stands before the dot, so no line starts with it (`StatusText.dotWithPrevious`).
    private val failureText = "Ophalen lukte niet${Char(0xA0)}· Bijgewerkt 07:12"

    private fun ComposeUiTest.shows(text: String) = onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    // The button by its spoken name: its drawn words are not in the spoken tree (#83).
    private val readout = hasContentDescription("Bijgewerkt", substring = true) and hasClickAction()
    private fun ComposeUiTest.readoutNode() = onNode(readout).fetchSemanticsNode()
    private fun ComposeUiTest.refresh() { onNode(readout).performClick() }

    @Test
    fun `Vandaag says Ophalen lukte niet in front of the age and the next start clears it`() = runDesktopComposeUiTest(393, 2400) {
        val r = mutableMapOf(sync to failed)
        setContent { CheckinHarness.Today(read("status"), r, mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { shows("Bijgewerkt 07:12") }
        assertTrue(!shows("Ophalen lukte niet"), "no failure before a fetch")
        refresh()
        waitUntil(timeoutMillis = 10_000) { shows(failureText) }
        assertEquals(LiveRegionMode.Polite, readoutNode().config.getOrNull(SemanticsProperties.LiveRegion), "the failure is said aloud once")
        r[sync] = started
        refresh()
        waitUntil(timeoutMillis = 10_000) { !shows("Ophalen lukte niet") }
        assertTrue(shows("Bijgewerkt 07:12"), "the age stays")
        assertNull(readoutNode().config.getOrNull(SemanticsProperties.LiveRegion), "no live region without a failure")
    }

    /** The lines the readout text was laid out in (the node whose text holds the failure). */
    private fun ComposeUiTest.readoutLines(): List<String> {
        val node = onAllNodes(hasText("Ophalen lukte niet", substring = true), useUnmergedTree = true).onFirst().fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        val r = results.first()
        return (0 until r.lineCount).map { r.layoutInput.text.text.substring(r.getLineStart(it), r.getLineEnd(it)) }
    }

    @Test
    fun `a wrapped failure readout never starts a line with the dot at the default size and at AX5`() {
        for (a11y in listOf<PlatformA11y?>(null, PlatformA11y.Ax5)) runDesktopComposeUiTest(393, 2400) {
            setContent { CheckinHarness.Today(read("status"), mutableMapOf(sync to failed), mutableListOf(), a11y = a11y) }
            waitUntil(timeoutMillis = 10_000) { shows("Bijgewerkt 07:12") }
            refresh()
            // Once text is larger the dot is a plain one and the layer decides (fix round E, E9); at the default size the no-break space binds it.
            val shown = if (a11y == null) failureText else failureText.replace(Char(0xA0), ' ')
            waitUntil(timeoutMillis = 10_000) { shows(shown) }
            val lines = readoutLines()
            assertTrue(lines.size >= 2, "the readout wraps here, or the test proves nothing: $lines")
            assertTrue(lines.none { it.trimStart().startsWith("·") }, "${a11y ?: "default"}: a line starts with the dot: $lines")
        }
    }

    @Test
    fun `a sync that is switched off counts as failed on Vandaag`()= runDesktopComposeUiTest(393, 2400) {
        val r = mutableMapOf(sync to disabled)
        setContent { CheckinHarness.Today(read("status"), r, mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { shows("Bijgewerkt 07:12") }
        refresh()
        waitUntil(timeoutMillis = 10_000) { shows(failureText) }
    }

    @Test
    fun `Verloop says Ophalen lukte niet in front of the age and the next start clears it`() = runDesktopComposeUiTest(393, 2400) {
        val r = mutableMapOf(sync to failed)
        setContent { CheckinHarness.Today(read("status"), r, mutableListOf(), verloop = true) }
        waitUntil(timeoutMillis = 10_000) { shows("Bijgewerkt 07:12") }
        refresh()
        waitUntil(timeoutMillis = 10_000) { shows(failureText) }
        r[sync] = started
        refresh()
        waitUntil(timeoutMillis = 10_000) { !shows("Ophalen lukte niet") }
    }

    @Test
    fun `Nu ophalen in the hero fails the same way`() = runDesktopComposeUiTest(393, 2400) {
        val r = mutableMapOf(sync to failed)
        setContent { CheckinHarness.Today(read("adr-t2-night-pending"), r, mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Nu ophalen") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Nu ophalen") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { shows("Ophalen lukte niet") }
    }
}
