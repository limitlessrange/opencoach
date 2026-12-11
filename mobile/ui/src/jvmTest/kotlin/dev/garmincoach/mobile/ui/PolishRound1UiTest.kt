package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.ENTRY_AMOUNT
import dev.garmincoach.mobile.ui.screens.food.ENTRY_KCAL
import dev.garmincoach.mobile.ui.screens.food.FoodDayScreen
import dev.garmincoach.mobile.ui.screens.food.FoodNav
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Polish round 1: the AX5 food entry value is not clipped; the Coach settings rows that failed to load have a retry. */
@OptIn(ExperimentalTestApi::class)
class PolishRound1UiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String) = File(fixtures, "$name.json").readText()

    @Composable
    private fun Day() {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                FoodDayScreen(host.stores.food, host.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null)
            }
        }
    }

    private fun ComposeUiTest.layouts(tag: String): List<Pair<TextLayoutResult, Float>> =
        onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().map { n ->
            val out = mutableListOf<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            out.single() to n.boundsInRoot.right
        }

    @Test
    fun `at AX5 the entry amount and kcal text is not clipped and keeps its unit on one line`() = runDesktopComposeUiTest(393, 7000) {
        setContent { Day() }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(ENTRY_KCAL, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val kcal = layouts(ENTRY_KCAL)
        val amount = layouts(ENTRY_AMOUNT)
        assertTrue(kcal.isNotEmpty() && amount.isNotEmpty(), "entries on the day")
        for ((layout, right) in kcal + amount) {
            // (hasVisualOverflow is true for every text under the desktop test font metrics, so the line itself is measured:
            // the glyphs end inside the text's own box, which is inside the column's max width.)
            val lineRight = (0 until layout.lineCount).maxOf { layout.getLineRight(it) }
            assertTrue(lineRight <= layout.size.width + 0.5f, "not clipped: ${layout.layoutInput.text.text} line=$lineRight box=${layout.size}")
            assertTrue(layout.size.width <= layout.layoutInput.constraints.maxWidth, "inside the column: ${layout.layoutInput.text.text}")
            assertEquals(1, layout.lineCount, "the number stays with its unit: ${layout.layoutInput.text.text}")
            assertTrue(right <= 393f * density.density + 0.5f, "inside the screen: $right")
        }
        assertTrue(kcal.any { it.first.layoutInput.text.text.contains("205") }, "the 205 kcal entry is among them")
    }

    // ---- B18: Coach settings, a failed load has a retry ----

    private fun ComposeUiTest.settingsPage(detail: String, routes: Map<String, String>) {
        dev.garmincoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(
            InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "settings", AppSettings.INITIAL_DETAIL to detail)),
        )
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = dev.garmincoach.mobile.state.AuthState.Ready, todayDate = { "2026-12-01" }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-12-01" })
        }
    }

    private fun ComposeUiTest.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a Coach settings page that failed to load shows Opnieuw and the tap reloads it`() = runDesktopComposeUiTest(393, 1800) {
        val routes = mutableMapOf("/api/integrations" to "500 {}")
        settingsPage("coach", routes)
        waitUntil(timeoutMillis = 10_000) { has("Dit kon niet geladen worden.") }
        assertTrue(has("Opnieuw"), "the retry is on the row")
        routes["/api/integrations"] = fx("plan-integrations")
        onAllNodes(hasText("Opnieuw") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { !has("Dit kon niet geladen worden.") }
        assertTrue(!has("Opnieuw"), "no retry once the data is there")
    }

    @Test
    fun `Aan de slag that failed to load shows Opnieuw and the tap shows the steps`() = runDesktopComposeUiTest(393, 1800) {
        val routes = mutableMapOf("/api/setup" to "500 {}")
        settingsPage("setup", routes)
        waitUntil(timeoutMillis = 10_000) { has("Dit kon niet geladen worden.") }
        assertTrue(has("Opnieuw"), "the retry is on the page")
        routes["/api/setup"] = fx("plan-setup")
        onAllNodes(hasText("Opnieuw") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { has("Garmin-sleutel") }
        assertTrue(!has("Dit kon niet geladen worden."))
    }
}
