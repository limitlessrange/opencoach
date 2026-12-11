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
import dev.garmincoach.mobile.api.GarminMode
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.noGarmin
import dev.garmincoach.mobile.i18n.onboarding
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.screens.food.TargetNav
import dev.garmincoach.mobile.ui.screens.food.TargetScreen
import dev.garmincoach.mobile.ui.screens.today.WeightPage
import dev.garmincoach.mobile.ui.screens.workouts.ManualWorkoutGroup
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0033 O3: what each no-Garmin screen shows and what it leaves out. */
@OptIn(ExperimentalTestApi::class)
class NoGarminUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL.noGarmin

    @Composable
    private fun Host(routes: Map<String, String>, withEnv: Boolean = true, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 })
        }
        val env = remember(host) { if (withEnv) NoGarminEnv(host.stores.functions, host.stores.manual) { _, _ -> } else null }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalNoGarmin provides env) { content(host) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.seen(text: String) =
        onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private val none get() = mapOf("/api/functions" to read("adr33-functions-none"))

    private fun androidx.compose.ui.test.ComposeUiTest.target(food: String, routes: Map<String, String> = none, withEnv: Boolean = true) {
        setContent { Host(routes + ("/api/food" to read(food)), withEnv) { h -> TargetScreen(h.stores.food, h.stores.coach, h.stores.plan, TargetNav({}, {})) } }
        waitUntil(timeoutMillis = 10_000) { seen(Lang.NL.food["target.title"]) && (seen(Lang.NL.food["target.paceLink"]) || seen("Nog geen dagdoel")) }
        waitForIdle()
    }

    @Test
    fun `a target that needs body data says so and offers the door`() = runDesktopComposeUiTest(393, 2400) {
        target("adr33-food-target-needs-body")
        assertTrue(seen(nl["nog.target.none"]))
        assertTrue(seen(nl["nog.body.door"]))
        assertFalse(seen(Lang.NL.food["target.noneBody"]))
    }

    @Test
    fun `a target that needs a weight asks for one and offers the door`() = runDesktopComposeUiTest(393, 2400) {
        target("adr33-food-target-needs-weight")
        assertTrue(seen(nl["nog.body.needsWeight"]))
        assertTrue(seen(nl["nog.body.door"]))
    }

    @Test
    fun `a BODY target shows the ledger and the edit door and not the start door`() = runDesktopComposeUiTest(393, 2400) {
        target("adr33-food-body-target")
        assertTrue(seen(Lang.NL.food["target.expenditure.BODY"]))
        assertTrue(seen("Gegevens voor je startdoel"))
        assertFalse(seen(nl["nog.body.door"]))
    }

    @Test
    fun `an unknown target source reads as no target`() = runDesktopComposeUiTest(393, 2400) {
        setContent {
            Host(none + ("/api/food" to read("adr33-food-body-target").replace("\"BODY\"", "\"FUTURE\""))) { h -> TargetScreen(h.stores.food, h.stores.coach, h.stores.plan, TargetNav({}, {})) }
        }
        waitUntil(timeoutMillis = 10_000) { seen("Nog geen dagdoel") }
        assertFalse(seen(Lang.NL.food["target.expenditure.BODY"]))
    }

    @Test
    fun `a CONNECTED user with a BODY target gets the edit door and never the start door`() = runDesktopComposeUiTest(393, 2400) {
        target("adr33-food-body-target", routes = mapOf("/api/functions" to read("adr33-functions-connected-evidence")))
        assertTrue(seen(Lang.NL.onboarding["fn.bodyData"]))
        assertFalse(seen(nl["nog.body.door"]))
    }

    private fun androidx.compose.ui.test.ComposeUiTest.weight(canEnter: Boolean) {
        val weight = read("adr33-weight-manual-points").replace("\"canEnter\" : true", "\"canEnter\" : $canEnter")
        setContent { Host(none + ("/api/weight" to weight)) { h -> WeightPage(h.stores.plan, h.stores.food, h.stores.coach) { } } }
        waitUntil(timeoutMillis = 10_000) { seen(Lang.NL.food["profile.pace"]) }
        waitForIdle()
    }

    @Test
    fun `Gewicht shows the entry form only when the person can enter a weight`() = runDesktopComposeUiTest(393, 2400) {
        weight(true)
        assertTrue(seen(nl["nog.weight.add"]))
        assertTrue(seen(nl["nog.weight.save"]))
    }

    @Test
    fun `Gewicht without canEnter has no form and says where the weight comes from`() = runDesktopComposeUiTest(393, 2400) {
        weight(false)
        assertFalse(seen(nl["nog.weight.add"]))
        assertTrue(seen(nl["nog.weight.fromGarmin"].take(20)))
    }

    private fun androidx.compose.ui.test.ComposeUiTest.group(mode: GarminMode) {
        setContent { Host(none + ("/api/workouts/manual" to read("adr33-manual-workouts-list"))) { h -> h.stores.manual.workouts.reload(); ManualWorkoutGroup(NoGarminEnv(h.stores.functions, h.stores.manual) { _, _ -> }, mode) } }
        waitUntil(timeoutMillis = 10_000) { seen(nl["nog.workout.manual"]) && seen("Hardlopen") }
        waitForIdle()
    }

    @Test
    fun `the Zelf ingevoerd group offers the add button without a Garmin`() = runDesktopComposeUiTest(393, 1600) {
        group(GarminMode.NONE)
        assertTrue(seen(nl["nog.workout.add"]))
        assertFalse(seen(nl["nog.workout.delete"]))
    }

    @Test
    fun `with a Garmin connected the group has delete at the row end and no add button`() = runDesktopComposeUiTest(393, 1600) {
        group(GarminMode.CONNECTED)
        assertFalse(seen(nl["nog.workout.add"]))
        assertTrue(seen(nl["nog.workout.delete"]))
    }
}
