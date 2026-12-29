package dev.opencoach.mobile.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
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
import kotlin.test.assertTrue

/** "Cijfers van vandaag" (ADR 0034 §6.1 and §12.7) as VoiceOver gets it: a row without a value draws the dash and says so in words (#374). */
@OptIn(ExperimentalTestApi::class)
class EnergyRowsUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private var zone: TimeZone? = null

    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) } }

    /** [json] with [field] (an object or a plain value) set to null; a field that is not there fails. */
    private fun without(json: String, field: String): String {
        val found = Regex("\"$field\" : (?:\\{[^{}]*\\}|[^,\\n{]+)")
        assertEquals(1, found.findAll(json).count(), field)
        return found.replace(json, "\"$field\" : null")
    }

    private fun ComposeUiTest.open(day: String, lang: String = "nl", a11y: PlatformA11y? = null, detail: String? = null) {
        val routes = mapOf(
            "/api/functions" to read("adr33-functions-all-on").replace(energyOff, energyOn), "/api/energy/day" to day, "/api/energy/categories" to read("adr34-energy-categories"),
        )
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang, AppSettings.INITIAL_TAB to "energy") + (detail?.let { mapOf(AppSettings.INITIAL_DETAIL to it) } ?: emptyMap())))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-07" }, minuteOfDay = { 7 * 60 }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { "2026-12-07" })
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(DayTags.ROWS, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
    }

    /** What VoiceOver says for each row of the block, its heading left out. */
    private fun ComposeUiTest.rows(): List<String> =
        IosSpoken.all(onNodeWithTag(DayTags.ROWS, useUnmergedTree = true).fetchSemanticsNode()).filter { IosSpoken.isStop(it) }.map { IosSpoken.label(it) }.drop(1)

    @Test
    fun `before 8 in the morning the lowest of an OK day says that it has no value`() {
        val morning = without(read("adr34-energy-day-ok-fine"), "lowest")
        assertTrue("\"state\" : \"OK\"" in morning && "\"points\" : [ {" in morning, "an ordinary day with a curve")
        for ((lang, expected) in listOf("nl" to "Laagste vanaf 8 uur ’s ochtends, geen waarde", "en" to "Lowest from 8 in the morning, no value")) for (a11y in listOf(null, PlatformA11y.Ax5)) runDesktopComposeUiTest(393, 4000) {
            open(morning, lang, a11y)
            assertEquals(expected, rows()[1])
        }
    }

    // #373: the chart starts at midnight and can go under the lowest, so the row says from when it counts
    @Test
    fun `the lowest says that it counts from 8 in the morning today and yesterday`() {
        val days = listOf(
            Triple("adr34-energy-day-ok-fine", null, "Laagste vanaf 8 uur ’s ochtends, 29, rond 14:50"),
            Triple("adr34-energy-day-yesterday", "yesterday:2026-12-06", "Laagste vanaf 8 uur ’s ochtends, 22, rond 22:40"),
        )
        for ((day, detail, expected) in days) runDesktopComposeUiTest(393, 4000) {
            open(read(day), detail = detail)
            assertEquals(expected, rows()[1])
        }
    }

    @Test
    fun `every row without a value says so and a row with one keeps its words`() = runDesktopComposeUiTest(393, 4000) {
        val day = listOf("lowest", "sleepMinutes", "stressAvg", "restingHr", "hrv").fold(read("adr34-energy-day-ok-fine")) { json, field -> without(json, field) }
        open(day)
        assertEquals(
            listOf(
                "Energie bij opstaan, 62, lager dan je gewoon", "Laagste vanaf 8 uur ’s ochtends, geen waarde", "Slaap, geen waarde", "Stress gemiddeld, geen waarde", "Rusthartslag, geen waarde", "HRV, geen waarde",
            ),
            rows(),
        )
    }

    @Test
    fun `a greyed row without a value says so too`() = runDesktopComposeUiTest(393, 4000) {
        open(without(read("adr34-energy-day-ok-mixed"), "hrv"))
        assertTrue("HRV, geen waarde" in rows(), "${rows()}")
    }
}
