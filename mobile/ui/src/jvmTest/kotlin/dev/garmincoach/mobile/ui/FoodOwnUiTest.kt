package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AddMethod
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.SearchState
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.AddMode
import dev.garmincoach.mobile.ui.screens.food.AddPanel
import dev.garmincoach.mobile.ui.screens.food.OwnTags
import dev.garmincoach.mobile.ui.screens.settings.FixedMealPage
import dev.garmincoach.mobile.ui.screens.settings.FixedMealTags
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0022 F28 under Compose: own rows above the results, the verb on every not-found state, the form, and the fixed-meal items. Synthetic data. */
@OptIn(ExperimentalTestApi::class)
class FoodOwnUiTest {
    private val spelt = """{"code":"own:3","name":"Speltbrood van de bakker","brand":null,"per100":{"kcal":240,"proteinG":9,"carbsG":42,"fatG":2},"unit":"g","source":"OWN","ownProductId":3}"""
    private val own = """{"products":[$spelt]}"""
    private val off = """{"products":[{"code":"1","name":"Speltmeel","per100":{"kcal":340},"unit":"g"}]}"""

    @Composable
    private fun Panel(routes: Map<String, String>, query: String, onHost: (AppHost) -> Unit) {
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
                    kotlinx.coroutines.delay(300)
                    host.stores.foodAdd.selectMethod(AddMethod.QUICK)
                    kotlinx.coroutines.delay(300)
                    host.stores.foodAdd.selectMethod(AddMethod.SEARCH)
                    kotlinx.coroutines.delay(300)
                    host.stores.foodAdd.setQuery(query)
                    host.stores.foodAdd.submit()
                }
                Page(maxWidth = 580.dp) { AddPanel(host.stores.foodAdd, host.stores.food, AddHooks({}, {}), AddMode.DOCKED) }
            }
        }
    }

    @Test
    fun `an own product shows above the Open Food Facts results under its own title`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/own-products" to own, "/api/food/products" to off), "spelt") { host = it } }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.foodAdd?.search?.value is SearchState.Results && onAllNodes(hasTestTag(OwnTags.ROWS)).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodes(hasText("Eigen producten")).fetchSemanticsNodes().isNotEmpty(), "food.own.title")
        val ownTop = onAllNodes(hasContentDescription("Speltbrood van de bakker", substring = true)).onFirst().fetchSemanticsNode().boundsInRoot.top
        val offTop = onAllNodes(hasContentDescription("Speltmeel", substring = true)).onFirst().fetchSemanticsNode().boundsInRoot.top
        assertTrue(ownTop < offTop, "own rows are listed above the search results")
        assertTrue(onAllNodes(hasTestTag(OwnTags.NEW)).fetchSemanticsNodes().isNotEmpty(), "Eigen product toevoegen under the results")
    }

    @Test
    fun `a hairline sets the own rows apart from the results only when own rows show`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/own-products" to own, "/api/food/products" to off), "spelt") { host = it } }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.foodAdd?.search?.value is SearchState.Results && onAllNodes(hasTestTag(OwnTags.ROWS)).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodes(hasTestTag(OwnTags.RULE)).fetchSemanticsNodes().isNotEmpty(), "the rule between own rows and results")
    }

    @Test
    fun `no hairline shows without own rows`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/own-products" to """{"products":[]}""", "/api/food/products" to off), "spelt") { host = it } }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.foodAdd?.search?.value is SearchState.Results }
        waitForIdle()
        assertTrue(onAllNodes(hasTestTag(OwnTags.RULE)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `the own product verb comes first when a typed barcode is not found`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/products/barcode/8712345678906" to """404 {"code":"PRODUCT_NOT_FOUND"}"""), "8712345678906") { host = it } }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.foodAdd?.search?.value is SearchState.Problem && onAllNodes(hasTestTag(OwnTags.NEW)).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        val own = onAllNodes(hasTestTag(OwnTags.NEW)).onFirst().fetchSemanticsNode().boundsInRoot
        val byName = onAllNodes(hasText("Zoek op naam")).onFirst().fetchSemanticsNode().boundsInRoot
        val quick = onAllNodes(hasText("Snel invoeren")).onFirst().fetchSemanticsNode().boundsInRoot
        fun before(a: androidx.compose.ui.geometry.Rect, b: androidx.compose.ui.geometry.Rect) = a.top < b.top || (a.top == b.top && a.left < b.left)
        assertTrue(before(own, byName) && before(byName, quick), "Eigen product toevoegen leads the group")
    }

    @Test
    fun `the none line offers Eigen product toevoegen and opens the form with the search words`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/products" to """{"products":[]}""", "/api/food/recipes" to """{"recipes":[]}"""), "granola van mijn zus") { host = it } }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.foodAdd?.search?.value is SearchState.None && onAllNodes(hasTestTag(OwnTags.NEW)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasTestTag(OwnTags.NEW)).onFirst().performClick()
        waitForIdle()
        val step = host?.stores?.foodAdd?.step?.value
        assertTrue(step is AddStep.Own && step.form.name.value == "granola van mijn zus", "the form opens with the search words as the name")
        assertTrue(onAllNodes(hasTestTag(OwnTags.FORM)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `a typed barcode that is not found offers the verb and opens the form with that barcode`() = runDesktopComposeUiTest(393, 1600) {
        var host: AppHost? = null
        setContent { Panel(mapOf("/api/food/products/barcode/8712345678906" to """404 {"code":"PRODUCT_NOT_FOUND"}"""), "8712345678906") { host = it } }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.foodAdd?.search?.value is SearchState.Problem && onAllNodes(hasTestTag(OwnTags.NEW)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasTestTag(OwnTags.NEW)).onFirst().performClick()
        waitForIdle()
        val step = host?.stores?.foodAdd?.step?.value
        assertTrue(step is AddStep.Own && step.form.barcode.value == "8712345678906", "the barcode is filled in")
    }

    // ---- the fixed-meal items ----

    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val profile = File(fixtures, "fixed-meals-profile.json").readText()
    private val breakfastId = "6f1c2d3e-0000-4000-8000-000000000001"

    @Composable
    private fun Editor(onHost: (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/coach/profile" to profile)))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also(onHost)
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL) {
                LaunchedEffect(host) { host.stores.coach.profile.reload() }
                FixedMealPage(host.stores.coach, breakfastId, onBack = {})
            }
        }
    }

    @Test
    fun `the fixed meal editor shows each item with its amount and a total that follows a changed amount`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Editor { } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasTestTag(FixedMealTags.ITEMS_TOTAL)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Onderdelen")).fetchSemanticsNodes().isNotEmpty(), "food.fixedItems.title")
        assertTrue(onAllNodes(hasText("Samen: 317", substring = true)).fetchSemanticsNodes().isNotEmpty(), "the total of both items")
        assertTrue(onAllNodes(hasTestTag(FixedMealTags.ITEM_AMOUNT_PREFIX + "0")).fetchSemanticsNodes().isNotEmpty(), "the first item's amount field")
        // The label "Hoeveelheid" is not drawn per item; the field is named "{name}, Hoeveelheid" for a screen reader.
        assertTrue(onAllNodes(hasText("Hoeveelheid")).fetchSemanticsNodes().isEmpty(), "no repeated visible label")
        assertTrue(onAllNodes(hasContentDescription("Havermout, Hoeveelheid")).fetchSemanticsNodes().isNotEmpty(), "the field's spoken name")
        // The text fields in order: the name, then each item's amount.
        onAllNodes(androidx.compose.ui.test.hasSetTextAction())[1].performTextReplacement("120")
        waitForIdle()
        assertTrue(onAllNodes(hasText("Samen: 542", substring = true)).fetchSemanticsNodes().isNotEmpty(), "450 + 92 kcal after doubling the oats")
        assertEquals(2, listOf(0, 1).count { onAllNodes(hasTestTag(FixedMealTags.ITEM_REMOVE_PREFIX + it)).fetchSemanticsNodes().isNotEmpty() }, "remove shows while there are two items")
        onAllNodes(hasTestTag(FixedMealTags.ITEM_REMOVE_PREFIX + "1")).onFirst().performClick()
        waitForIdle()
        assertTrue(onAllNodes(hasTestTag(FixedMealTags.ITEM_REMOVE_PREFIX + "0")).fetchSemanticsNodes().isEmpty(), "remove is hidden at one item")
    }
}
