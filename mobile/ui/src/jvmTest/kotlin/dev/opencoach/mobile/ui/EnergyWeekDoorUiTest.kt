package dev.opencoach.mobile.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.screens.energy.WeekTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The door to "Terugkijken" (#241, design 5): the first row at the bottom of Energie, only where the door to "Wat je ziet in je gegevens" is, and it opens the page. */
@OptIn(ExperimentalTestApi::class)
class EnergyWeekDoorUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val allOn = read("adr33-functions-all-on")
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"

    private fun SemanticsNodeInteractionsProvider.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun SemanticsNodeInteractionsProvider.top(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot.top

    private fun ComposeUiTest.energy(day: String) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "energy")))
        val routes = mapOf(
            "/api/functions" to allOn.replace(energyOff, energyOn), "/api/energy/day" to read(day), "/api/energy/categories" to read("adr34-energy-categories"),
            "/api/energy/week" to read("adr34-energy-week-ok"),
        )
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = mutableListOf()))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-16" }, minuteOfDay = { 12 * 60 }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-12-16" })
        }
    }

    @Test
    fun `the door is the first row above the door to the patterns and opens the page`() = runDesktopComposeUiTest(393, 2400) {
        energy("adr34-energy-day-ok-mixed")
        waitUntil(timeoutMillis = 10_000) { count(DayTags.WEEK_DOOR) > 0 && count(DayTags.PATTERNS_DOOR) > 0 }
        assertTrue(top(DayTags.WEEK_DOOR) < top(DayTags.PATTERNS_DOOR), "Terugkijken stands before Wat je ziet in je gegevens")
        assertTrue(top(DayTags.PATTERNS_DOOR) < top(DayTags.SETTINGS_DOOR))
        onNodeWithTag(DayTags.WEEK_DOOR, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { count(WeekTags.PERIOD) > 0 }
        assertEquals("9 t/m 15 december", onNodeWithTag(WeekTags.PERIOD, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { it.text })
    }
}
