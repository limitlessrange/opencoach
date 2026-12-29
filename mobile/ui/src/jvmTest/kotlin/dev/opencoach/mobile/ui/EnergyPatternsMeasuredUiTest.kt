package dev.opencoach.mobile.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * ADR 0034 section 21.8 on the patterns page (#353): "Je horloge en wat jij invulde" stands under "Wat vaak samen voorkomt" and before "Na je momenten", in each of
 * its states; a card is one stop; the count row and the squares are silent and one sentence says the number; at the largest size and 320 wide nothing is cut off and the squares
 * stay in one row inside the page. The answers are the ADR fixtures taken apart with the serializer the app reads them with.
 */
@OptIn(ExperimentalTestApi::class)
class EnergyPatternsMeasuredUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val allOn = read("adr33-functions-all-on")
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val withEnergy = allOn.replace(energyOff, energyOn)
    private fun fixture(name: String) = ApiJson.decodeFromString<EnergyPatterns>(read(name))

    /** The page with cards and moment effects of the unclear fixture, so the part has something above and below it; only `measured` is swapped. */
    private fun withMeasured(name: String) = fixture("adr34-energy-patterns-unclear").copy(measured = fixture(name).measured)
    private fun json(p: EnergyPatterns) = ApiJson.encodeToString(EnergyPatterns.serializer(), p)

    private fun SemanticsNodeInteractionsProvider.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun SemanticsNodeInteractionsProvider.top(tag: String, index: Int = 0) = onAllNodesWithTag(tag, useUnmergedTree = true)[index].fetchSemanticsNode().boundsInRoot.top
    private fun SemanticsNodeInteractionsProvider.bottom(tag: String, index: Int = 0) = onAllNodesWithTag(tag, useUnmergedTree = true)[index].fetchSemanticsNode().boundsInRoot.bottom
    private fun SemanticsNodeInteractionsProvider.text(tag: String) =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
    /** The node on the DEFAULT merged tree: what VoiceOver reads (the brief: a row that clears its children has an empty Text and its facts in the description). */
    private fun SemanticsNodeInteractionsProvider.mergedText(tag: String, index: Int = 0) =
        onAllNodesWithTag(tag)[index].fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
    private fun SemanticsNodeInteractionsProvider.mergedDescription(tag: String, index: Int = 0) =
        onAllNodesWithTag(tag)[index].fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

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
    fun `an older server or a null measured draws nothing and the page reads as before`() = runDesktopComposeUiTest(393, 3000) {
        page(withMeasured("adr34-energy-patterns-measured").copy(measured = null))
        assertEquals(0, count(PatternsTags.MEASURED_TITLE))
        assertEquals(0, count(PatternsTags.MEASURED_CARD))
        assertTrue(count(PatternsTags.CARD) > 0 || count(PatternsTags.EMPTY) > 0 || count(PatternsTags.EFFECT) > 0, "the rest of the page is there")
    }

    @Test
    fun `the links state stands between the pattern cards and the moments, in the order of the table`() = runDesktopComposeUiTest(393, 4000) {
        page(withMeasured("adr34-energy-patterns-measured"))
        assertEquals("Je horloge en wat jij invulde", text(PatternsTags.MEASURED_TITLE))
        assertEquals(2, count(PatternsTags.MEASURED_CARD))
        val lastCard = count(PatternsTags.CARD) - 1
        assertTrue(lastCard >= 0, "a pattern card above it, or the order says nothing")
        assertTrue(bottom(PatternsTags.CARD, lastCard) <= top(PatternsTags.MEASURED_TITLE), "under Wat vaak samen voorkomt")
        assertTrue(bottom(PatternsTags.MEASURED_TITLE) <= top(PatternsTags.MEASURED_CARD, 0))
        assertTrue(bottom(PatternsTags.MEASURED_CARD, 0) <= top(PatternsTags.MEASURED_CARD, 1))
        assertTrue(bottom(PatternsTags.MEASURED_CARD, 1) <= top(PatternsTags.MEASURED_NONE))
        assertTrue(bottom(PatternsTags.MEASURED_NONE) <= top(PatternsTags.MEASURED_USUAL))
        assertEquals(0, count(PatternsTags.MEASURED_EXCLUDED), "no medicine, no line")
        assertEquals(0, count(PatternsTags.MEASURED_COUNT))
        assertEquals("Nog geen duidelijke samenhang: energie bij opstaan en laagste energie.", text(PatternsTags.MEASURED_NONE))
        assertTrue(bottom(PatternsTags.MEASURED_USUAL) <= top(PatternsTags.EFFECT), "before Na je momenten")
    }

    @Test
    fun `the title is a heading`() = runDesktopComposeUiTest(393, 4000) {
        page(withMeasured("adr34-energy-patterns-measured"))
        assertNotNull(onNodeWithTag(PatternsTags.MEASURED_TITLE).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Heading), "a heading for the rotor")
    }

    @Test
    fun `a card is one stop that says its three lines once`() = runDesktopComposeUiTest(393, 4000) {
        page(withMeasured("adr34-energy-patterns-measured"))
        assertEquals("", mergedText(PatternsTags.MEASURED_CARD), "the merged node has no Text of its own: the children are cleared")
        assertEquals("Slaap. Na een korte nacht vulde je bij Hoofd meestal lager in. Vergeleken: 29 korte en 27 lange nachten.", mergedDescription(PatternsTags.MEASURED_CARD))
        assertEquals("Stress. Op dagen dat je horloge veel stress mat, vulde je bij Gevoel meestal lager in. Vergeleken: 29 dagen met veel, 38 met weinig.", mergedDescription(PatternsTags.MEASURED_CARD, 1))
    }

    @Test
    fun `no link with medicine says the names, the stress line and that it can take months`() = runDesktopComposeUiTest(393, 4000) {
        page(withMeasured("adr34-energy-patterns-measured-none"))
        assertEquals(0, count(PatternsTags.MEASURED_CARD))
        assertEquals("Nog geen duidelijke samenhang: slaap, energie bij opstaan en laagste energie.", text(PatternsTags.MEASURED_NONE))
        assertEquals("Stress telt hier niet mee. Je gebruikt een middel dat je hartslag verandert.", text(PatternsTags.MEASURED_EXCLUDED))
        assertEquals("Dat kan maanden duren, en soms is er geen.", text(PatternsTags.MEASURED_NONE_LONG))
        assertTrue(bottom(PatternsTags.MEASURED_NONE) <= top(PatternsTags.MEASURED_NONE_LONG), "the months line right under the names")
        assertTrue(bottom(PatternsTags.MEASURED_NONE_LONG) <= top(PatternsTags.MEASURED_EXCLUDED), "the medicine line last")
        assertEquals(4f * density.density, top(PatternsTags.MEASURED_NONE_LONG) - bottom(PatternsTags.MEASURED_NONE), 1f, "close to the names it is about")
        assertEquals(12f * density.density, top(PatternsTags.MEASURED_EXCLUDED) - bottom(PatternsTags.MEASURED_NONE_LONG), 1f, "apart from the medicine line")
        assertEquals(0, count(PatternsTags.MEASURED_USUAL))
    }

    @Test
    fun `at the largest size the medicine line stands further apart so it does not read as one paragraph`() = runDesktopComposeUiTest(393, 9000) {
        page(withMeasured("adr34-energy-patterns-measured-none"), display = ax5)
        assertEquals(20f * density.density, top(PatternsTags.MEASURED_EXCLUDED) - bottom(PatternsTags.MEASURED_NONE_LONG), 1f)
    }

    @Test
    fun `the count state has the row, the squares and the wait line, and the number is spoken once`() = runDesktopComposeUiTest(393, 4000) {
        page(withMeasured("adr34-energy-patterns-measured-count"))
        assertEquals(1, count(PatternsTags.MEASURED_SQUARES))
        assertEquals(12, count(PatternsTags.MEASURED_FILLED), "a filled square for each of the 12 days")
        assertEquals("Vanaf 30 dagen kunnen we vergelijken. Een dag overslaan mag.", text(PatternsTags.MEASURED_WAIT))
        assertTrue(top(PatternsTags.MEASURED_INTRO) < top(PatternsTags.MEASURED_COUNT) && bottom(PatternsTags.MEASURED_SQUARES) <= top(PatternsTags.MEASURED_WAIT))
        assertEquals("", mergedText(PatternsTags.MEASURED_COUNT), "the row and the squares are silent")
        assertEquals("Dagen met antwoord en meting: 12 van 30.", mergedDescription(PatternsTags.MEASURED_COUNT))
        assertEquals(0, onAllNodesWithTag(PatternsTags.MEASURED_SQUARES).fetchSemanticsNodes().count { it.config.getOrNull(SemanticsProperties.Text) != null }, "the squares say nothing themselves")
    }

    @Test
    fun `the zero state says the intro and how it begins and draws no count`() = runDesktopComposeUiTest(393, 4000) {
        page(withMeasured("adr34-energy-patterns-ok"))
        assertEquals("Dit begint als je Lichaam, Gevoel of Hoofd invult en je horloge draagt.", text(PatternsTags.MEASURED_ZERO))
        assertEquals(0, count(PatternsTags.MEASURED_COUNT))
        assertEquals(0, count(PatternsTags.MEASURED_WAIT))
    }

    @Test
    fun `at the largest size and 320 wide the squares stay in one row inside the page and nothing is cut off`() = runDesktopComposeUiTest(320, 9000) {
        page(withMeasured("adr34-energy-patterns-measured-count"), display = ax5)
        val squares = onAllNodesWithTag(PatternsTags.MEASURED_SQUARES, useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot
        assertTrue(squares.left >= 0f && squares.right <= 320f * density.density + 0.5f, "the squares stay inside the width: $squares")
        assertTrue(squares.height < 40f * density.density, "one row, not wrapped: ${squares.height}")
        val count = onAllNodesWithTag(PatternsTags.MEASURED_COUNT, useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot
        assertTrue(count.left >= 0f && count.right <= 320f * density.density + 0.5f, "the count row stays inside the width: $count")
        for (tag in listOf(PatternsTags.MEASURED_TITLE, PatternsTags.MEASURED_INTRO, PatternsTags.MEASURED_WAIT)) {
            val b = onAllNodesWithTag(tag, useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot
            assertTrue(b.left >= 0f && b.right <= 320f * density.density + 0.5f && b.height > 0f, "$tag inside: $b")
        }
    }

    @Test
    fun `at the largest size a card keeps its three lines and the order holds`() = runDesktopComposeUiTest(393, 9000) {
        page(withMeasured("adr34-energy-patterns-measured"), display = ax5)
        assertEquals(2, count(PatternsTags.MEASURED_CARD))
        assertTrue(bottom(PatternsTags.MEASURED_CARD, 0) <= top(PatternsTags.MEASURED_CARD, 1))
        assertTrue(bottom(PatternsTags.MEASURED_USUAL) <= top(PatternsTags.EFFECT))
    }
}
