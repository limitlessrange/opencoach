package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.ui.screens.food.MACRO_PROBLEM
import dev.garmincoach.mobile.ui.screens.food.fixedMealMakeTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.EntryEditorScreen
import dev.garmincoach.mobile.ui.screens.food.FoodDayScreen
import dev.garmincoach.mobile.ui.screens.food.FoodNav
import dev.garmincoach.mobile.ui.screens.food.MACRO_ESTIMATE
import dev.garmincoach.mobile.ui.screens.food.MACRO_ESTIMATED
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0022 F31.3 and F32 in the app: an unlogged fixed meal is the first row of its slot, and the entry editor's "Laat de coach schatten"
 * fills what was missing and stores nothing. Synthetic fixtures (`food-usage-eten.json`, the `usage-eten` shape; `adr22-macro-estimate.json`).
 */
@OptIn(ExperimentalTestApi::class)
class FoodEtenUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String) = File(fixtures, "$name.json").readText()
    private val estimateRoute = "POST /api/food/entries/41/estimate-macros"

    private fun routes() = mutableMapOf("/api/food" to fx("food-usage-eten"), estimateRoute to fx("adr22-macro-estimate"))

    @Composable
    private fun Host(routes: Map<String, String>, writes: MutableList<String>, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(host) }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.editor(routes: Map<String, String>, writes: MutableList<String>, hostOut: (AppHost) -> Unit = {}) = setContent {
        Host(routes, writes) { h ->
            hostOut(h)
            LaunchedEffect(h) { h.stores.food.open(null) }
            EntryEditorScreen(h.stores.food, 41, onClose = {})
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.shows(text: String) = onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun androidx.compose.ui.test.ComposeUiTest.waitForTag(tag: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `an unlogged fixed meal row is the first row of its slot above the logged entries`() = runDesktopComposeUiTest(393, 1800) {
        setContent { Host(routes(), mutableListOf()) { h -> FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null) } }
        waitUntil(timeoutMillis = 10_000) { shows("Koffie met melk") }
        val fixed = onAllNodes(hasContentDescription("Havermout met melk", substring = true), useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        val coffee = onAllNodes(hasText("Koffie met melk", substring = true), useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        assertTrue(fixed < coffee, "the fixed meal (top $fixed) stands above the coffee (top $coffee)")
    }

    @Test
    fun `the editor of an item with unknown macros offers the link and a tap fills the fields and stores nothing`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        editor(routes(), writes)
        waitForTag(MACRO_ESTIMATE)
        assertTrue(shows("Laat de coach schatten"), "the link uses F18's words")
        onNodeWithTag(MACRO_ESTIMATE, useUnmergedTree = true).performClick()
        waitForTag(MACRO_ESTIMATED)
        assertTrue(shows("De coach vulde aan wat ontbrak. Kijk het na en sla op."), "the estimated line")
        assertTrue(onAllNodesWithTag(MACRO_ESTIMATE, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "the link is gone for this editor session")
        assertTrue(shows("1,6"), "the protein the coach supplied stands in its field")
        assertTrue(writes.single().startsWith("POST /api/food/entries/41/estimate-macros "), "one POST and no PATCH: $writes")
        assertTrue(writes.single().contains("\"language\":\"nl\""), "$writes")
    }

    @Test
    fun `a failed estimate says the editor words and keeps the link`() = runDesktopComposeUiTest(393, 1800) {
        val routes = routes().also { it[estimateRoute] = """502 {"code":"ESTIMATE_FAILED"}""" }
        editor(routes, mutableListOf())
        waitForTag(MACRO_ESTIMATE)
        onNodeWithTag(MACRO_ESTIMATE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { shows("De coach kon dit nu niet schatten. Probeer het opnieuw.") }
        assertFalse(shows("beschrijf"), "never the words of error.ESTIMATE_FAILED")
        assertEquals(1, onAllNodesWithTag(MACRO_ESTIMATE, useUnmergedTree = true).fetchSemanticsNodes().size, "ESTIMATE_FAILED keeps the link for a retry")
        assertTrue(onAllNodesWithTag(MACRO_ESTIMATED, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a fill with alcohol shows the alcohol field that the entry did not have`() = runDesktopComposeUiTest(393, 1800) {
        editor(routes(), mutableListOf())
        waitForTag(MACRO_ESTIMATE)
        fun fields() = onAllNodes(hasSetTextAction(), useUnmergedTree = true).fetchSemanticsNodes().size
        val before = fields()
        assertFalse(shows("19,8"), "a Koffie entry has no alcohol before the fill")
        onNodeWithTag(MACRO_ESTIMATE, useUnmergedTree = true).performClick()
        waitForTag(MACRO_ESTIMATED)
        waitForIdle()
        assertEquals(before + 1, fields(), "the coach supplied alcohol: its field node appears")
        assertTrue(shows("19,8"), "with the supplied value")
    }

    @Test
    fun `the busy link keeps its node as a polite live region and a second tap sends nothing`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        editor(routes().also { it[estimateRoute] = "HANG" }, writes)
        waitForTag(MACRO_ESTIMATE)
        assertTrue(onNodeWithTag(MACRO_ESTIMATE, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion) == null, "idle: no live region")
        onNodeWithTag(MACRO_ESTIMATE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { shows("De coach schat in…") }
        val busy = onNodeWithTag(MACRO_ESTIMATE, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, busy.config.getOrNull(SemanticsProperties.LiveRegion), "the busy label is announced politely")
        assertFalse(busy.config.contains(SemanticsProperties.Disabled), "the Verb keeps its node and stays enabled")
        onNodeWithTag(MACRO_ESTIMATE, useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(1, writes.count { it.startsWith("POST /api/food/entries/41/estimate-macros") }, "a second tap sends no second POST: $writes")
    }

    @Test
    fun `focus goes to the first filled field after a fill`() = runDesktopComposeUiTest(393, 1800) {
        editor(routes(), mutableListOf())
        waitForTag(MACRO_ESTIMATE)
        onNodeWithTag(MACRO_ESTIMATE, useUnmergedTree = true).performClick()
        waitForTag(MACRO_ESTIMATED)
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().any { n -> n.config.getOrNull(SemanticsProperties.EditableText)?.text == "1,6" }
        }
    }

    @Test
    fun `an error that keeps the link leaves focus off the error line`() = runDesktopComposeUiTest(393, 1800) {
        editor(routes().also { it[estimateRoute] = """502 {"code":"ESTIMATE_FAILED"}""" }, mutableListOf())
        waitForTag(MACRO_ESTIMATE)
        onNodeWithTag(MACRO_ESTIMATE, useUnmergedTree = true).performClick()
        waitForTag(MACRO_PROBLEM)
        assertTrue(onAllNodes(isFocused().and(hasTestTag(MACRO_PROBLEM)), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "focus stays where it was")
        assertEquals(1, onAllNodesWithTag(MACRO_ESTIMATE, useUnmergedTree = true).fetchSemanticsNodes().size, "the link stays")
    }

    @Test
    fun `an error that removes the link moves focus to the error line`() = runDesktopComposeUiTest(393, 1800) {
        editor(routes().also { it[estimateRoute] = """409 {"code":"COACH_DISABLED"}""" }, mutableListOf())
        waitForTag(MACRO_ESTIMATE)
        onNodeWithTag(MACRO_ESTIMATE, useUnmergedTree = true).performClick()
        waitForTag(MACRO_PROBLEM)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(isFocused().and(hasTestTag(MACRO_PROBLEM)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithTag(MACRO_ESTIMATE, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "COACH_DISABLED removes the link")
    }

    @Test
    fun `Maak dit je vaste is hidden under a slot with an unlogged fixed meal and shows under one without`() = runDesktopComposeUiTest(393, 1800) {
        val routes = routes().also { it["/api/coach/profile"] = fx("plan-profile") }
        setContent { Host(routes, mutableListOf()) { h -> FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null, coach = h.stores.coach) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(fixedMealMakeTag(MealSlot.LUNCH)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithTag(fixedMealMakeTag(MealSlot.BREAKFAST)).fetchSemanticsNodes().isEmpty(), "the breakfast shows its unlogged fixed meal: nothing to make from it")
    }

    @Test
    fun `without a coach the editor has no link`() = runDesktopComposeUiTest(393, 1800) {
        var host: AppHost? = null
        val routes = routes().also { it["/api/coach/profile"] = fx("plan-profile").replace("\"enabled\": true", "\"enabled\": false") }
        editor(routes, mutableListOf()) { host = it }
        waitUntil(timeoutMillis = 10_000) { shows("Koffie met melk") }
        waitUntil(timeoutMillis = 10_000) { (host?.stores?.coach?.profile?.state?.value as? LoadState.Data)?.value?.enabled == false }
        waitForIdle()
        assertTrue(onAllNodesWithTag(MACRO_ESTIMATE, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "the coach is off: no link")
    }
}
