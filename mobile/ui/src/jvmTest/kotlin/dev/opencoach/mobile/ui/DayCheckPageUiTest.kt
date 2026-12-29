package dev.opencoach.mobile.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.energy.BatteryTags
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0035 point 16 on the whole Energie page (the card inside its own screen, its sheets and its ledger of focus): an answer to the reminder question that lands
 * while a sheet of the page is open leaves a typed field its focus, and after "Nee" the page does not scroll. The day is the contract fixture `adr35-battery-ask-new`.
 */
@OptIn(ExperimentalTestApi::class)
class DayCheckPageUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val functions = read("adr33-functions-all-on").replace(energyOff, energyOn)
    private val putLine = "PUT /api/notifications/day-check"
    private var zone: TimeZone? = null

    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) } }

    private fun SemanticsNodeInteractionsProvider.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** The Energie tab on the contract day; 17:00 on the clock, so the unanswered card sits under the number. */
    private fun ComposeUiTest.page(a11y: PlatformA11y? = null, gates: Map<String, CompletableDeferred<Unit>> = emptyMap(), writes: MutableList<String> = mutableListOf()): AppHost {
        var made: AppHost? = null
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "energy")))
        val routes = mapOf(
            "/api/functions" to functions, "/api/energy/day" to read("adr35-battery-ask-new"), "/api/energy/categories" to read("adr34-energy-categories"),
            putLine to read("adr35-notifications-day-check-on"),
        )
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes, gates = gates))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-28" }, minuteOfDay = { 17 * 60 }).also { made = it } }
            App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { "2026-12-28" })
        }
        waitUntil(timeoutMillis = 10_000) { has(BatteryTags.REMIND_NO) }
        waitForIdle()
        return checkNotNull(made)
    }

    @Test
    fun `an own activity name that is being typed keeps focus when the answer lands behind its sheet`() = runDesktopComposeUiTest(393, 852) {
        val gate = CompletableDeferred<Unit>()
        val writes = mutableListOf<String>()
        val host = page(gates = mapOf(putLine to gate), writes = writes)
        // the tap goes to the store: a click in the desktop test takes focus for the verb (a touch on a phone does not), and the tab bar may stand over a verb scrolled to the edge
        host.stores.energyDay.answerReminder(false)
        waitUntil(timeoutMillis = 5_000) { synchronized(writes) { writes.any { it.startsWith(putLine) } } }
        // the answer is on its way: the person opens "Eigen activiteit" and types
        onNodeWithTag(DayTags.LOG, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { has(DayTags.ADD_OWN) }
        onNodeWithTag(DayTags.ADD_OWN, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(DayTags.OWN) }
        onAllNodes(hasSetTextAction()).onFirst().requestFocus()
        onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Tuin")
        waitForIdle()
        onAllNodes(hasSetTextAction()).onFirst().assertIsFocused()
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { !has(BatteryTags.REMIND) }
        waitForIdle()
        assertTrue(has(DayTags.OWN), "the sheet stays")
        onAllNodes(hasSetTextAction()).onFirst().assertIsFocused()
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).assertIsNotFocused()
    }

    @Test
    fun `after Nee at AX5 in a phone-high window the page does not scroll`() = runDesktopComposeUiTest(393, 852) {
        val host = page(a11y = PlatformA11y.Ax5)
        onNodeWithTag(BatteryTags.REMIND_NO, useUnmergedTree = true).performScrollTo()
        waitForIdle()
        val before = scrolled()
        assertTrue(before > 0f, "the page was scrolled to bring Nee into view: $before")
        host.stores.energyDay.answerReminder(false)
        waitUntil(timeoutMillis = 5_000) { !has(BatteryTags.REMIND) }
        waitForIdle()
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).assertIsFocused()
        assertEquals(before, scrolled(), "focus went to the line directly above the block: nothing scrolled")
    }

    /** How far the page has scrolled (its scroll container's own value). */
    private fun ComposeUiTest.scrolled(): Float =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNodes()
            .maxOf { it.config[SemanticsProperties.VerticalScrollAxisRange].value() }
}
