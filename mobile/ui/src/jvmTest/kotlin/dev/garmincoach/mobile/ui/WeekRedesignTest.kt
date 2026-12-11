package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import dev.garmincoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.garmincoach.mobile.ui.screens.plan.PlanNav
import dev.garmincoach.mobile.ui.screens.plan.PlanScreen
import dev.garmincoach.mobile.ui.screens.workouts.WorkoutDetailPage
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Redesign step C2 (docs/redesign.md §8.6, ADR 0024 §2 D49 + WK10 rows, step-B review) under the native shell: where Week's doors
 * lead, that the weight row left its foot, and where "alle van dit type" of a pushed workout goes. Synthetic fixtures of :shared.
 * Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class WeekRedesignTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val noMealie = read("plan-integrations").replace("\"configured\": true", "\"configured\": false")
    private val mealieFailed = read("plan-week-accepted").replace("\"mealieSync\": \"DONE\"", "\"mealieSync\": \"FAILED\"")

    private class Shell {
        val pushed = mutableListOf<Pair<String, String>>()
        val settings = mutableListOf<String>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
    }

    @Composable
    private fun Native(shell: Shell, routes: Map<String, String> = emptyMap(), content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides shell.nav) { content(host) }
        }
    }

    @Composable
    private fun Week(shell: Shell, routes: Map<String, String> = emptyMap()) = Native(shell, routes) { h ->
        PlanScreen(h.stores.plan, h.stores.coach, PlanNav({}, { shell.settings += it }, {}, {}), onSettings = null)
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `the Koppelingen door opens Mealie while its preview is about Mealie`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Week(shell, mapOf("/api/integrations" to noMealie)) }
        val door = hasContentDescription("Koppelingen", substring = true) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(door).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(door).onFirst().performScrollTo().performClick()
        assertEquals(listOf("mealie"), shell.settings)
    }

    @Test
    fun `the Koppelingen door opens Agendas when Mealie is linked`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Week(shell) }
        val door = hasContentDescription("Koppelingen", substring = true) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(door).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(door).onFirst().performScrollTo().performClick()
        assertEquals(listOf("calendars"), shell.settings)
    }

    @Test
    fun `the failed Mealie line opens the Mealie page`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Week(shell, mapOf("/api/week" to mealieFailed)) }
        // The line's verb is a Text node ("Koppelingen ›"); the door below it is a cleared list row, so hasText finds only the verb.
        val verb = hasText("Koppelingen") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(verb).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(verb).onFirst().performScrollTo().performClick()
        assertEquals(listOf("mealie"), shell.settings)
    }

    @Test
    fun `the weight row left the Week foot`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Week(shell) }
        waitUntil(timeoutMillis = 10_000) { has("Wat de coach van je weet") }
        // WK10: "Gewicht" (`weight.title`) and the weight row's latest value are on Vandaag and the Gewicht page only.
        assertTrue(!has("Gewicht"), "no weight row on Week")
        assertTrue(!has("84,2"), "no weight value on Week")
    }

    @Test
    fun `alle van dit type asks the shell for the workout list`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        // Five walks in the type counts, one in the comparison: the section offers "Alle 5" once the pager has its types (the page
        // loads them itself when it was pushed from another stack).
        val walks = mapOf("/api/workouts" to read("workouts").replace("\"typeKey\":\"walking\",\"count\":1", "\"typeKey\":\"walking\",\"count\":5"))
        setContent { Native(shell, walks) { h -> WorkoutDetailPage(h.stores.workouts, h.pages.workouts, 99002077900L) { shell.pushed += "back" to "" } } }
        val all = hasText("Alle", substring = true) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(all).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(all).onFirst().performScrollTo().performClick()
        assertEquals(listOf("workouts" to ""), shell.pushed, "the shell decides: pop to the Trainingen root, or push the list in this stack")
    }

    /**
     * Design pass S8 (redesign.md §8.11): the coach page's on/off is one labelled switch row "Coach" (role Switch, state On/Off), not a
     * label-less "Uit │ Aan" segmented control. Turning it on asks first: the opt-in opens and the switch stays off until the coach is on.
     */
    @Test
    fun `the coach page has a Coach switch that asks before it turns on`() = runDesktopComposeUiTest(393, 1400) {
        val shell = Shell()
        val off = read("plan-integrations").replace("\"available\": true, \"enabled\": true", "\"available\": true, \"enabled\": false")
        setContent { Native(shell, mapOf("/api/integrations" to off)) { h -> CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {}) } }
        val switch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and hasContentDescription("Coach")
        waitUntil(timeoutMillis = 10_000) { onAllNodes(switch).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(switch and SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off)).fetchSemanticsNodes().isNotEmpty(), "the switch shows the coach off")
        assertTrue(onAllNodes(hasText("Uit") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).fetchSemanticsNodes().isEmpty(), "no Uit │ Aan segmented control")
        onAllNodes(switch).onFirst().performClick()
        assertEquals("optin" to "", shell.pushed.last(), "turning it on opens the opt-in first")
        waitForIdle()
        assertTrue(onAllNodes(switch and SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off)).fetchSemanticsNodes().isNotEmpty(), "the switch stays off until the coach is on")
    }
}
