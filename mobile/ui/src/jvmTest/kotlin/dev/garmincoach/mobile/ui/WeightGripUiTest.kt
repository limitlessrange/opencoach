package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.screens.food.TargetNav
import dev.garmincoach.mobile.ui.screens.food.TargetScreen
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0022 F24: Dagdoel's "Zo leert het" shows the grip line under the weight line for SPARSE and NOISY, nothing otherwise. */
@OptIn(ExperimentalTestApi::class)
class WeightGripUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    @Composable
    private fun Host(routes: Map<String, String>, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(host) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.seen(text: String) =
        onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun androidx.compose.ui.test.ComposeUiTest.target(food: String) {
        setContent { Host(mapOf("/api/food" to read(food))) { h -> TargetScreen(h.stores.food, h.stores.coach, h.stores.plan, TargetNav({}, {})) } }
        waitUntil(timeoutMillis = 10_000) { seen(Lang.NL.food["target.paceLink"]) }
        waitForIdle()
    }

    private val noisy get() = Lang.NL.food["target.grip.NOISY"]
    private val sparse get() = Lang.NL.food["target.grip.SPARSE"]

    @Test
    fun `Dagdoel shows the NOISY line for a noisy weight`() = runDesktopComposeUiTest(393, 2400) {
        target("food-target-noisy")
        assertTrue(seen(noisy))
        assertFalse(seen(sparse))
    }

    @Test
    fun `Dagdoel shows the KEPT line and the weight line for an adaptive target without grip`() = runDesktopComposeUiTest(393, 2400) {
        target("food-target-kept")
        assertTrue(seen(Lang.NL.food["target.learn.KEPT"]))
        assertFalse(seen("Het past zich elke dag"))
        assertTrue(seen("Daarvoor is ook je gewicht nodig"))
    }

    @Test
    fun `Dagdoel shows the SPARSE line for too few weigh-ins`() = runDesktopComposeUiTest(393, 2400) {
        target("food-target-sparse")
        assertTrue(seen(sparse))
        assertFalse(seen(noisy))
    }

    @Test
    fun `Dagdoel shows no grip line for OK`() = runDesktopComposeUiTest(393, 2400) {
        target("food-target-adaptive")
        assertFalse(seen(noisy) || seen(sparse))
    }

    @Test
    fun `Dagdoel shows no grip line for an unknown state`() = runDesktopComposeUiTest(393, 2400) {
        target("food-target-grip-unknown")
        assertFalse(seen(noisy) || seen(sparse))
    }

    @Test
    fun `Dagdoel shows no grip line for an older server without the field`() = runDesktopComposeUiTest(393, 2400) {
        target("food-garmin")
        assertFalse(seen(noisy) || seen(sparse))
    }
}
