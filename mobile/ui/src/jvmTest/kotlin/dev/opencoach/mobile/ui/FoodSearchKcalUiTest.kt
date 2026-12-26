package dev.opencoach.mobile.ui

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
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.SearchState
import dev.opencoach.mobile.ui.components.placeholderTag
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.AddMode
import dev.opencoach.mobile.ui.screens.food.AddPanel
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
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
    private fun Panel(routes: Map<String, String>, query: String? = "bier", a11y: PlatformA11y? = null, onHost: (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also(onHost)
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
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
                    if (query != null) {
                        host.stores.foodAdd.setQuery(query)
                        host.stores.foodAdd.submit()
                    }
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

    private val fullHint = "Zoek een product of typ een barcode"
    private val shortHint = "Naam of barcode"

    /** The empty field at one text size draws [drawn] and not [absent], and is spoken as the full sentence. */
    private fun hintAt(a11y: PlatformA11y?, drawn: String, absent: String) = runDesktopComposeUiTest(393, 3000) {
        setContent { Panel(emptyMap(), query = null, a11y = a11y) {} }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(placeholderTag(drawn), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithTag(placeholderTag(absent), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "one hint at a time")
        assertEquals(1, onAllNodes(hasContentDescription(fullHint)).fetchSemanticsNodes().size, "the spoken name is the full sentence")
        assertTrue(onAllNodes(hasContentDescription(shortHint)).fetchSemanticsNodes().isEmpty(), "the short hint is never spoken")
    }

    @Test
    fun `the search field draws the full hint at the normal text size`() = hintAt(null, drawn = fullHint, absent = shortHint)

    @Test
    fun `the search field draws the short hint at the largest text and is still spoken in full`() = hintAt(PlatformA11y.Ax5, drawn = shortHint, absent = fullHint)
}
