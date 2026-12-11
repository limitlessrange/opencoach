package dev.garmincoach.mobile.ui.snapshot

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.settings.TodayPrefs
import dev.garmincoach.mobile.ui.App
import kotlin.test.Test
import kotlin.test.assertTrue

/** ADR 0020: the page opens from Today's week row and from the Presteren page door (part of `jvmTest`). */
@OptIn(ExperimentalTestApi::class)
class WeekRouteTest {
    /** [moreOpen]: ADR 0024 section 4.5, the answers (and their week row) sit behind Vandaag's disclosure, which this device has opened. */
    private fun settingsFor(detail: String?, moreOpen: Boolean = false) = AppSettings(
        InMemoryStore(
            mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "today") +
                (if (moreOpen) mapOf(TodayPrefs.MORE_OPEN to "true") else emptyMap()) +
                (detail?.let { mapOf(AppSettings.INITIAL_DETAIL to it) } ?: emptyMap()),
        ),
    )

    @Test
    fun `the Today row opens the page`() = runDesktopComposeUiTest(393, 2000) {
        dev.garmincoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr20-status-early-watch"))
        setContent { App(settingsFor(null, moreOpen = true), apiFor = { api }, darkOverride = false) }
        val row = "Fitter of voorzichtig: Je laatste 7 dagen: pas op jezelf."
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription(row).fetchSemanticsNodes().isNotEmpty() }
        // One button node with one label: the sentence is not a second node and the › is not spoken.
        assertTrue(onAllNodesWithContentDescription(row).fetchSemanticsNodes().size == 1)
        assertTrue(onAllNodesWithText("Je laatste 7 dagen: pas op jezelf.").fetchSemanticsNodes().isEmpty())
        // Redesign R12: the answers ledger (and its week row) sits below the fold now; a tall window keeps the row clear of the
        // Compose chrome's floating tab bar, which would take a tap at the window's foot (v5: the hero and the tiles are taller, 2000).
        onAllNodesWithContentDescription(row).onFirst().assertHasClickAction().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Wat meetelt", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `the Presteren page door opens the page`() = runDesktopComposeUiTest(393, 852) {
        dev.garmincoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr20-status-fitter"))
        setContent { App(settingsFor("presteren"), apiFor = { api }, darkOverride = false) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Fitter of voorzichtig", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithText("Fitter of voorzichtig", useUnmergedTree = true).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Wat meetelt", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `the iPad ledger week row opens the page`() = runDesktopComposeUiTest(1180, 820) {
        dev.garmincoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr20-status-early-watch"))
        setContent { App(settingsFor(null, moreOpen = true), apiFor = { api }, darkOverride = false) }
        val row = "Fitter of voorzichtig: Je laatste 7 dagen: pas op jezelf."
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription(row).fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithContentDescription(row).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Wat meetelt", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `the Presteren door opens the week page and not Alle cijfers at iPad width`() = runDesktopComposeUiTest(1180, 820) {
        dev.garmincoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr20-status-fitter"))
        setContent { App(settingsFor("presteren"), apiFor = { api }, darkOverride = false) }
        // 30 s like the other heavy screens: a cold full run timed out once at 10 s (final redesign review), never a real failure.
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Fitter of voorzichtig", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithText("Fitter of voorzichtig", useUnmergedTree = true).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Wat meetelt", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("Alle cijfers en de methode", useUnmergedTree = true).fetchSemanticsNodes().size <= 1)
    }

    private fun settingsTab(tab: String, detail: String? = null) = AppSettings(
        InMemoryStore(
            mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to tab) +
                (detail?.let { mapOf(AppSettings.INITIAL_DETAIL to it) } ?: emptyMap()),
        ),
    )

    private fun verloopLabel(width: Int) = runDesktopComposeUiTest(width, 900) {
        dev.garmincoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr20-status-watch"))
        setContent { App(settingsTab("days"), apiFor = { api }, darkOverride = false) }
        // The sub is part of the label, joined with " · " (never "Per weekdezelfde ...").
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithText("Per week · dezelfde drie antwoorden en je weekoordeel", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun `the Verloop week label reads with a dot at 393`() = verloopLabel(393)

    @Test fun `the Verloop week label reads with a dot at 402`() = verloopLabel(402)

    /** Top of the "VO2 max" name and of its row text on the page; equal when the row is one line. */
    private fun rowTops(width: Int): Pair<Float, Float> {
        var tops = 0f to 0f
        runDesktopComposeUiTest(width, 1000) {
            dev.garmincoach.mobile.ui.screens.today.EntranceMemory.enabled = false
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr20-status-fitter"))
            setContent { App(settingsTab("today", "week"), apiFor = { api }, darkOverride = false) }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("VO2 max", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            val name = onAllNodesWithText("VO2 max", useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot.top
            val text = onAllNodesWithText("in 12 weken", substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot.top
            tops = name to text
        }
        return tops
    }

    @Test
    fun `evidence rows are one line when the evidence column is wide and stacked when it is narrow`() {
        val (nameWide, textWide) = rowTops(1180)
        assertTrue(kotlin.math.abs(textWide - nameWide) < 8f, "one line at 1180: name $nameWide text $textWide")
        val (nameNarrow, textNarrow) = rowTops(393)
        assertTrue(textNarrow - nameNarrow > 12f, "stacked at 393: name $nameNarrow text $textNarrow")
    }
}
