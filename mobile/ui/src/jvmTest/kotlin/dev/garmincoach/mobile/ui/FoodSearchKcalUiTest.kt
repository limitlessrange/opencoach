package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AddMethod
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.SearchState
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.AddMode
import dev.garmincoach.mobile.ui.screens.food.AddPanel
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0022 F18 under Compose: the collapsed group without kcal and the coach estimate link. Synthetic products. */
@OptIn(ExperimentalTestApi::class)
class FoodSearchKcalUiTest {
    private fun product(code: String, name: String, kcal: Double?) =
        """{"code":"$code","name":"$name","per100":{${if (kcal != null) "\"kcal\":$kcal" else ""}},"unit":"g"}"""

    private val mixed = """{"products":[${product("2", "Bier Blond", 43.0)},${product("1", "Bier Zonder", null)},${product("3", "Bier Tripel", null)}]}"""
    private val allUnknown = """{"products":[${product("1", "Bier Zonder", null)},${product("3", "Bier Tripel", null)}]}"""

    private fun coachOff() = java.io.File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "plan-profile.json").readText().replace("\"enabled\": true", "\"enabled\": false")

    @Composable
    private fun Panel(routes: Map<String, String>, onHost: (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also(onHost)
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                LaunchedEffect(host) {
                    host.stores.food.open(null)
                    while (host.stores.food.day.state.value !is LoadState.Data) kotlinx.coroutines.delay(20)
                    host.stores.foodAdd.open("2026-12-01")
                    // The default method is SEARCH under the Gepland default: leave and come back so the pane redraws on the choice.
                    kotlinx.coroutines.delay(300)
                    host.stores.foodAdd.selectMethod(AddMethod.QUICK)
                    kotlinx.coroutines.delay(300)
                    host.stores.foodAdd.selectMethod(AddMethod.SEARCH)
                    kotlinx.coroutines.delay(300)
                    host.stores.foodAdd.setQuery("bier")
                    host.stores.foodAdd.submit()
                }
                Page(maxWidth = 580.dp) { AddPanel(host.stores.foodAdd, host.stores.food, AddHooks({}, {}), AddMode.DOCKED) }
            }
        }
    }

    private val group = hasTestTag("food.search.noKcalGroup")
    private val estimate = hasText("Laat de coach schatten")

    @Test
    fun `mixed results show the group collapsed and open on tap`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/products" to mixed)) { host = it } }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.foodAdd?.search?.value is SearchState.Results && onAllNodes(group).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodes(hasContentDescription("Bier Blond", substring = true)).fetchSemanticsNodes().size)
        assertTrue(onAllNodes(hasContentDescription("Bier Zonder", substring = true)).fetchSemanticsNodes().isEmpty(), "closed by default")
        onNode(group).assertContentDescriptionEquals("Zonder calorieën (2)")
        assertTrue(onNode(group).fetchSemanticsNode().config.contains(SemanticsActions.Expand))
        onNode(group).performClick()
        waitForIdle()
        assertEquals(1, onAllNodes(hasContentDescription("Bier Zonder", substring = true)).fetchSemanticsNodes().size)
        assertTrue(onNode(group).fetchSemanticsNode().config.contains(SemanticsActions.Collapse))
    }

    @Test
    fun `all unknown results show open under the all unknown line`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/products" to allUnknown)) { host = it } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasTestTag("food.search.allUnknown")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodes(hasContentDescription("Bier Zonder", substring = true)).fetchSemanticsNodes().size)
        assertTrue(onAllNodes(group).fetchSemanticsNodes().isEmpty(), "no group when every result is unknown")
    }

    @Test
    fun `results that all have kcal show neither group nor estimate link`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/products" to """{"products":[${product("2", "Bier Blond", 43.0)}]}""")) { host = it } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("Bier Blond", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodes(group).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodes(estimate).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `the estimate link opens Beschrijven with the search words`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/products" to mixed)) { host = it } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(estimate).fetchSemanticsNodes().isNotEmpty() }
        onNode(estimate).performClick()
        waitForIdle()
        assertEquals(AddMethod.DESCRIBE, host?.stores?.foodAdd?.effectiveMethod())
        assertEquals("bier", host?.stores?.foodAdd?.estimateText?.value)
    }

    @Test
    fun `the estimate link is hidden while describing is unavailable`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/products" to mixed, "/api/coach/profile" to coachOff())) { host = it } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(group).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodes(estimate).fetchSemanticsNodes().isEmpty(), "no estimate link with the coach off")
    }
}
