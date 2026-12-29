package dev.opencoach.mobile.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0034 section 22.5 in Compose (#340): the sentence under the number, the row "Vanochtend" and its sheet, and "Wat is dit?". The days are the contract
 * fixtures `adr34-energy-day-ahead*.json`. Test names hold no colon or comma (illegal on iOS).
 */
@OptIn(ExperimentalTestApi::class)
class EnergyLookAheadUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL
    private val allOn = read("adr33-functions-all-on")
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val withEnergy = allOn.replace(energyOff, energyOn)
    private val tags = DayTags
    private val nbsp = Char(0xA0)
    private var zone: TimeZone? = null

    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) } }

    private class Rig {
        val routes = HashMap<String, String>()
        var host: AppHost? = null
    }

    private fun ComposeUiTest.open(fixture: String, a11y: PlatformA11y? = null): Rig {
        val rig = Rig()
        rig.routes += mapOf("/api/functions" to withEnergy, "/api/energy/day" to read(fixture), "/api/energy/categories" to read("adr34-energy-categories"))
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "energy")))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = rig.routes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-07" }, minuteOfDay = { 12 * 60 }).also { rig.host = it } }
            App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { "2026-12-07" })
        }
        waitUntil(timeoutMillis = 10_000) { count(tags.NUMBER) > 0 }
        waitForIdle()
        return rig
    }

    private fun SemanticsNodeInteractionsProvider.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun SemanticsNodeInteractionsProvider.nodes(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
    private fun SemanticsNodeInteractionsProvider.spoken(tag: String) = nodes(tag).single().config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
    private fun SemanticsNodeInteractionsProvider.top(tag: String) = nodes(tag).single().boundsInRoot.top
    private fun Rig.store() = checkNotNull(host).stores.energyDay

    private val sentenceAt = "Als je dag gaat zoals gewoonlijk, kom je rond 17:00 onder jouw grens."
    private val sentenceSoon = "Als je dag gaat zoals gewoonlijk, kom je binnen een uur onder jouw grens."

    private fun ComposeUiTest.openOutlook() {
        onNodeWithTag(tags.OUTLOOK_LINE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { count(tags.OUTLOOK) > 0 }
        waitForIdle()
    }

    private fun ComposeUiTest.closeOutlook() {
        onNodeWithTag(tags.SHEET_CLOSE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { count(tags.OUTLOOK) == 0 }
        waitForIdle()
    }

    @Test
    fun `the sentence stands under the number before the outlook row and is read with plain spaces`() {
        for (a11y in listOf<PlatformA11y?>(null, PlatformA11y.Ax5)) runDesktopComposeUiTest(393, 3000) {
            open("adr34-energy-day-ahead", a11y)
            assertEquals(1, count(tags.AHEAD))
            assertEquals(sentenceAt, spoken(tags.AHEAD))
            assertFalse(spoken(tags.AHEAD).orEmpty().contains(nbsp), "VoiceOver gets plain spaces")
            assertTrue(top(tags.NUMBER) < top(tags.AHEAD))
            assertTrue(top(tags.AHEAD) < top(tags.OUTLOOK_LINE), "the sentence stands before the row Vanochtend")
            assertEquals(1, count(tags.OUTLOOK_LINE), "a READY row stays")
            assertEquals(null, nodes(tags.AHEAD).single().config.getOrNull(SemanticsProperties.LiveRegion), "not a live region")
        }
    }

    @Test
    fun `within the hour the sentence has no time`() = runDesktopComposeUiTest(393, 3000) {
        open("adr34-energy-day-ahead-soon")
        assertEquals(sentenceSoon, spoken(tags.AHEAD))
    }

    @Test
    fun `a waiting outlook has no row while the sentence is there`() = runDesktopComposeUiTest(393, 3000) {
        open("adr34-energy-day-ahead-waiting")
        assertEquals(1, count(tags.AHEAD))
        assertEquals(0, count(tags.OUTLOOK_LINE))
    }

    @Test
    fun `a day without a look-ahead draws no sentence and keeps its like-today line`() = runDesktopComposeUiTest(393, 3000) {
        open("adr34-energy-day-ok-fine")
        assertEquals(0, count(tags.AHEAD))
        assertEquals(0, count(tags.EXPLAIN_AHEAD))
    }

    @Test
    fun `the sheet behind Vanochtend has no like-today line while the sentence is there but keeps its basis`() = runDesktopComposeUiTest(393, 3000) {
        open("adr34-energy-day-ahead")
        openOutlook()
        assertEquals(0, count(tags.OUTLOOK_LIKE))
        assertEquals(1, count(tags.OUTLOOK))
        val basis = nl.energy["energy.outlook.basis"]
        assertTrue(onAllNodesWithText(basis, useUnmergedTree = true).fetchSemanticsNodes().size == 1, "the basis line is there")
        // #370: 62 is raised for this person, "hoger dan je gewoon" on the page
        assertEquals(1, onAllNodesWithContentDescription("Rusthartslag, hoger", useUnmergedTree = true).fetchSemanticsNodes().size, "the sheet says the same as the page")
    }

    @Test
    fun `the sheet behind Vanochtend keeps its like-today line on a day without the sentence`() = runDesktopComposeUiTest(393, 3000) {
        open("adr34-energy-day-ok-mixed")
        assertEquals(0, count(tags.AHEAD))
        openOutlook()
        assertEquals(1, count(tags.OUTLOOK_LIKE))
    }

    @Test
    fun `an open sheet is not changed by a read that brings the sentence and follows the page when opened again`() = runDesktopComposeUiTest(393, 3000) {
        val rig = open("adr34-energy-day-ok-mixed")
        openOutlook()
        assertEquals(1, count(tags.OUTLOOK_LIKE))
        rig.routes["/api/energy/day"] = read("adr34-energy-day-ahead")
        rig.store().read()
        waitUntil(timeoutMillis = 5_000) { count(tags.AHEAD) == 1 }
        waitForIdle()
        assertEquals(1, count(tags.OUTLOOK_LIKE), "the open sheet keeps what it had")
        closeOutlook()
        openOutlook()
        assertEquals(0, count(tags.OUTLOOK_LIKE), "opened again it follows the page")
    }

    @Test
    fun `an open sheet is not changed by a read that takes the sentence away`() = runDesktopComposeUiTest(393, 3000) {
        val rig = open("adr34-energy-day-ahead")
        openOutlook()
        assertEquals(0, count(tags.OUTLOOK_LIKE))
        rig.routes["/api/energy/day"] = read("adr34-energy-day-ok-mixed")
        rig.store().read()
        waitUntil(timeoutMillis = 5_000) { count(tags.AHEAD) == 0 }
        waitForIdle()
        assertEquals(0, count(tags.OUTLOOK_LIKE), "the open sheet keeps what it had")
        assertEquals(1, count(tags.OUTLOOK), "and stays open")
        closeOutlook()
        openOutlook()
        assertEquals(1, count(tags.OUTLOOK_LIKE), "opened again it follows the page")
    }

    @Test
    fun `wat is dit has the look-ahead line only while the sentence is there`() = runDesktopComposeUiTest(393, 3000) {
        val rig = open("adr34-energy-day-ahead")
        onNodeWithTag(tags.EXPLAIN, useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(nl.energy["energy.explain.ahead"], nodes(tags.EXPLAIN_AHEAD).single().config.getOrNull(SemanticsProperties.Text)?.first()?.text)
        rig.routes["/api/energy/day"] = read("adr34-energy-day-ok-mixed")
        rig.store().read()
        waitUntil(timeoutMillis = 5_000) { count(tags.AHEAD) == 0 }
        waitForIdle()
        assertEquals(0, count(tags.EXPLAIN_AHEAD))
    }
}
