package dev.opencoach.mobile.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EnergyPatterns
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.screens.energy.PatternsTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0034 19.6 on the patterns page (#336): the "Nog geen duidelijke samenhang" section stands after "Na je momenten" and before the progress
 * rows, is one text of the labels, and "how a link appears" stands once, under the last of the two sections drawn. The answers are the ADR
 * fixture, taken apart with the same serializer the app reads it with.
 */
@OptIn(ExperimentalTestApi::class)
class EnergyPatternsUnclearUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val allOn = read("adr33-functions-all-on")
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val withEnergy = allOn.replace(energyOff, energyOn)
    private val fixture = ApiJson.decodeFromString<EnergyPatterns>(read("adr34-energy-patterns-unclear"))
    private fun json(p: EnergyPatterns) = ApiJson.encodeToString(EnergyPatterns.serializer(), p)

    private fun SemanticsNodeInteractionsProvider.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun SemanticsNodeInteractionsProvider.top(tag: String, index: Int = 0) = onAllNodesWithTag(tag, useUnmergedTree = true)[index].fetchSemanticsNode().boundsInRoot.top
    private fun SemanticsNodeInteractionsProvider.bottom(tag: String, index: Int) = onAllNodesWithTag(tag, useUnmergedTree = true)[index].fetchSemanticsNode().boundsInRoot.bottom
    private fun SemanticsNodeInteractionsProvider.text(tag: String) =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
    private fun SemanticsNodeInteractionsProvider.headingTop(text: String) = onAllNodes(hasText(text), useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot.top

    private fun ComposeUiTest.page(patterns: EnergyPatterns, display: String? = null) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "energy")))
        val routes = mutableMapOf(
            "/api/functions" to withEnergy, "/api/energy/day" to read("adr34-energy-day-ok-mixed"), "/api/energy/categories" to read("adr34-energy-categories"),
            "/api/energy/patterns" to json(patterns),
        )
        if (display != null) routes["/api/display"] = display
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = mutableListOf()))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-07" }, minuteOfDay = { 12 * 60 }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-12-07" })
        }
        waitUntil(timeoutMillis = 10_000) { count(DayTags.PATTERNS_DOOR) > 0 }
        onNodeWithTag(DayTags.PATTERNS_DOOR, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { count(PatternsTags.NOTE) > 0 }
    }

    private val ax5 = """{"largeText":true,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""

    @Test
    fun `the sentence says the weeks and the days of the lookback`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture)
        assertEquals("Je legde op 59 dagen iets vast. Deze pagina kijkt 26 weken terug.", text(PatternsTags.SINCE))
    }

    @Test
    fun `nothing logged in the last 8 weeks but something in the 26 keeps the sentence`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture.copy(loggingDays = 0))
        assertEquals("Je legde op 59 dagen iets vast. Deze pagina kijkt 26 weken terug.", text(PatternsTags.SINCE))
    }

    @Test
    fun `no logging day at all has no sentence`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture.copy(loggingDays = 0, lookback = fixture.lookback?.copy(loggingDays = 0)))
        assertEquals(0, count(PatternsTags.SINCE))
    }

    @Test
    fun `an old server without lookback says 8 weeks and the old days`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture.copy(lookback = null, unclear = emptyList()))
        assertEquals("Je legde op 30 dagen iets vast. Deze pagina kijkt 8 weken terug.", text(PatternsTags.SINCE))
        assertEquals(0, count(PatternsTags.UNCLEAR), "an old server has no unclear section")
    }

    @Test
    fun `the unclear section stands between the moments and the progress rows as one text of the labels, and how stands once under the progress`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture)
        assertEquals("Boodschappen, Hardlopen, Dutje (Garmin)", text(PatternsTags.UNCLEAR))
        val unclearHeading = headingTop("Nog geen duidelijke samenhang")
        val lastEffect = count(PatternsTags.EFFECT) - 1
        assertTrue(lastEffect >= 0)
        assertTrue(bottom(PatternsTags.EFFECT, lastEffect) <= unclearHeading, "after Na je momenten")
        assertTrue(unclearHeading < top(PatternsTags.UNCLEAR), "the heading comes first")
        val lastProgress = count(PatternsTags.PROGRESS) - 1
        assertTrue(lastProgress >= 0)
        assertTrue(top(PatternsTags.UNCLEAR) < top(PatternsTags.PROGRESS), "before Nog niet genoeg dagen")
        assertEquals(1, count(PatternsTags.HOW))
        assertTrue(top(PatternsTags.HOW) >= bottom(PatternsTags.PROGRESS, lastProgress), "how stands under the progress rows")
    }

    @Test
    fun `without progress how stands once under the unclear text`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture.copy(progress = emptyList()))
        assertEquals(1, count(PatternsTags.HOW))
        assertEquals(0, count(PatternsTags.PROGRESS))
        assertTrue(top(PatternsTags.HOW) >= bottom(PatternsTags.UNCLEAR, 0), "how stands under the unclear text")
    }

    @Test
    fun `without unclear items there is no section and how stands once under the progress rows`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture.copy(unclear = emptyList()))
        assertEquals(0, count(PatternsTags.UNCLEAR))
        assertEquals(1, count(PatternsTags.HOW))
        assertTrue(top(PatternsTags.HOW) >= bottom(PatternsTags.PROGRESS, count(PatternsTags.PROGRESS) - 1))
    }

    @Test
    fun `no cards beside unclear items never asks to log more`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture.copy(cards = emptyList(), progress = emptyList()))
        assertEquals("Nog geen samenhang te zien.", text(PatternsTags.EMPTY))
    }

    @Test
    fun `no cards and no unclear items keeps the invitation to log`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture.copy(cards = emptyList(), unclear = emptyList()))
        assertTrue(text(PatternsTags.EMPTY).contains("Leg vast wat je doet"))
    }

    // #337 point 4: Na je momenten is not changed by the clearness words; an empty list draws no section and nothing breaks.
    @Test
    fun `no moment effects beside cards draws the cards and no Na je momenten`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture.copy(momentEffects = emptyList()))
        assertEquals(0, count(PatternsTags.EFFECT))
        assertEquals(0, onAllNodes(hasText("Na je momenten"), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue(count(PatternsTags.CARD) > 0, "the cards stand")
    }

    @Test
    fun `nothing at all keeps the invitation and no moment section`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture.copy(cards = emptyList(), progress = emptyList(), unclear = emptyList(), momentEffects = emptyList()))
        assertEquals(0, count(PatternsTags.EFFECT))
        assertTrue(text(PatternsTags.EMPTY).contains("Leg vast wat je doet"))
    }

    @Test
    fun `with neither section how is not drawn`() = runDesktopComposeUiTest(393, 2400) {
        page(fixture.copy(unclear = emptyList(), progress = emptyList()))
        assertEquals(0, count(PatternsTags.HOW))
        assertEquals(0, count(PatternsTags.UNCLEAR))
    }

    @Test
    fun `under Grote letters the order holds and the names stay one text`() = runDesktopComposeUiTest(393, 6000) {
        page(fixture, display = ax5)
        assertEquals("Boodschappen, Hardlopen, Dutje (Garmin)", text(PatternsTags.UNCLEAR))
        assertTrue(top(PatternsTags.UNCLEAR) < top(PatternsTags.PROGRESS))
        assertEquals(1, count(PatternsTags.HOW))
    }
}
