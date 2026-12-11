package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.onboarding
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.garmincoach.mobile.ui.screens.settings.FunctionsPage
import dev.garmincoach.mobile.ui.screens.settings.FunctionsTags
import dev.garmincoach.mobile.ui.screens.settings.ProfileFormRoute
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0033 O4 fix round (client batch O4, fixes B1-B16 and A1-A14, rulings E50-E60): the drawn screens of the fixes that have a screen.
 * The store's own cases are in `FunctionsStoreTest`. The ADR's contract fixtures, copied verbatim; `adr33-functions-off` is Weekplan off, Eten
 * off, Gewicht on; `adr33-functions-found` is Weekplan on, Eten off, Gewicht off.
 */
@OptIn(ExperimentalTestApi::class)
class FunctionsFixRoundUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL
    private val w = nl.onboarding

    private val off = read("adr33-functions-off")
    private val found = read("adr33-functions-found")
    private val none = read("adr33-functions-none")
    private val pending = read("adr33-functions-pending")

    @Composable
    private fun Host(routes: Map<String, String>, writes: MutableList<String>? = null, hostOut: ((AppHost) -> Unit)? = null, a11y: PlatformA11y? = null, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(s, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        hostOut?.invoke(host)
        val env = remember(host) { NoGarminEnv(host.stores.functions, host.stores.manual) { _, _ -> } }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalNoGarmin provides env) { content(host) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun anyIn(n: SemanticsNode, p: (SemanticsNode) -> Boolean): Boolean = p(n) || n.children.any { anyIn(it, p) }
    private fun SemanticsNodeInteractionsProvider.focused(tag: String) =
        anyIn(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()) { it.config.getOrNull(SemanticsProperties.Focused) == true }
    private fun SemanticsNodeInteractionsProvider.disabled(tag: String) =
        anyIn(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()) { SemanticsProperties.Disabled in it.config }

    // ---- Functies ----

    private fun ComposeUiTest.page(routes: Map<String, String>, hostOut: ((AppHost) -> Unit)? = null) {
        setContent { Host(routes, hostOut = hostOut) { h -> FunctionsPage(h.stores, { _, _ -> }, {}) } }
    }

    // E53 / B9: a PENDING person has no lead line; the rows say `fn.why.NO_KEY` themselves.
    @Test
    fun `a pending person has no fn noGarmin lead and keeps the door and the answer`() = runDesktopComposeUiTest(393, 1800) {
        page(mapOf("/api/functions" to pending))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.GARMIN_ANSWER) }
        assertFalse(has(w["fn.noGarmin"]))
        assertFalse(tagged(FunctionsTags.GARMIN_TEXT))
        assertTrue(tagged(FunctionsTags.GARMIN_DOOR))
    }

    // B2 / A2: the 409 line is the page's: it stays after the re-read turns the mode to CONNECTED and the Garmin block goes.
    @Test
    fun `the 409 line stays when the re-read answers CONNECTED`() = runDesktopComposeUiTest(393, 1800) {
        val routes = mutableMapOf("/api/functions" to pending, "PUT /api/functions/garmin" to "409 {\"code\":\"GARMIN_CONNECTED\"}")
        page(routes)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.GARMIN_ANSWER) }
        routes["/api/functions"] = read("adr33-functions-connected-evidence")
        onNodeWithTag(FunctionsTags.GARMIN_ANSWER, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { !tagged(FunctionsTags.GARMIN_ANSWER) && has(w["fn.error.GARMIN_CONNECTED"]) }
        waitForIdle()
        assertTrue(has(w["fn.error.GARMIN_CONNECTED"]), "the line survives the re-read")
        assertFalse(tagged(FunctionsTags.GARMIN_DOOR), "a connected person has no Garmin block")
    }

    // B3 / A4: a failed background read does not replace a page that has a view by the load error.
    @Test
    fun `a failed re-read keeps the page and its rows`() = runDesktopComposeUiTest(393, 1400) {
        val routes = mutableMapOf("/api/functions" to none)
        var host: AppHost? = null
        page(routes) { host = it }
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.ROW_PREFIX + "week") }
        routes["/api/functions"] = "500 {\"code\":\"BOOM\"}"
        runOnUiThread { host?.stores?.functions?.view?.reload() }
        waitForIdle()
        Thread.sleep(300)
        waitForIdle()
        assertTrue(tagged(FunctionsTags.ROW_PREFIX + "week"), "the rows stay")
        assertFalse(has(nl.plan["settings.loadError"]), "no load error over a page that has a view")
    }

    // B5 / A4: after the load error's Opnieuw the page loads and focus lands on the first switch.
    @Test
    fun `focus lands on the first switch after the load retry`() = runDesktopComposeUiTest(393, 1400) {
        val routes = mutableMapOf("/api/functions" to "500 {\"code\":\"BOOM\"}")
        page(routes)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RETRY) }
        routes["/api/functions"] = none
        onNodeWithTag(FunctionsTags.RETRY, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.ROW_PREFIX + "week") }
        waitUntil(timeoutMillis = 10_000) { focused(FunctionsTags.ROW_PREFIX + "week") }
        assertTrue(focused(FunctionsTags.ROW_PREFIX + "week"))
    }

    // B5: after a failed save the Opnieuw puts focus back on the retried row.
    @Test
    fun `focus returns to the row after the save retry`() = runDesktopComposeUiTest(393, 1400) {
        val routes = mutableMapOf("/api/functions" to none, "PUT /api/functions/food" to "500 {\"code\":\"BOOM\"}")
        page(routes)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.ROW_PREFIX + "food") }
        onNodeWithTag(FunctionsTags.ROW_PREFIX + "food", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { has(w["fn.retry"]) }
        routes["PUT /api/functions/food"] = off
        onAllNodesWithText(w["fn.retry"], useUnmergedTree = true).fetchSemanticsNodes().size.let { assertEquals(1, it) }
        onNodeWithText(w["fn.retry"], useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { focused(FunctionsTags.ROW_PREFIX + "food") }
        assertTrue(focused(FunctionsTags.ROW_PREFIX + "food"))
    }

    // A8 / B15: a row being saved is not disabled and its old reason line is gone until the answer.
    @Test
    fun `a row being saved is not disabled and its reason is hidden`() = runDesktopComposeUiTest(393, 1400) {
        val routes = mapOf("/api/functions" to found, "PUT /api/functions/food" to "HANG")
        page(routes)
        waitUntil(timeoutMillis = 10_000) { has("We zien nu 12 dagen met eten") }
        onNodeWithTag(FunctionsTags.ROW_PREFIX + "food", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { !has("We zien nu 12 dagen met eten") }
        assertFalse(disabled(FunctionsTags.ROW_PREFIX + "food"), "no greyed row while it saves")
        assertTrue(has("We zien nog geen gewicht in je Garmin."), "the other rows keep their reasons")
    }

    // A7: a switch row that names its price draws its name as the row's title (bodyStrong), not in the small price-line style.
    @Test
    fun `a Functies row draws its name in the strong body style`() = runDesktopComposeUiTest(393, 1400) {
        page(mapOf("/api/functions" to found))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.ROW_PREFIX + "food") }
        waitForIdle()
        fun nameNode(n: SemanticsNode): SemanticsNode? =
            if (n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Eten" } == true) n else n.children.firstNotNullOfOrNull { nameNode(it) }
        val node = nameNode(onNodeWithTag(FunctionsTags.ROW_PREFIX + "food", useUnmergedTree = true).fetchSemanticsNode())
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        node?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        assertEquals(640, layouts.firstOrNull()?.layoutInput?.style?.fontWeight?.weight, "bodyStrong")
    }

    // A9: at an accessibility size the sections draw flat, so the lead text goes to the same left edge as the rows (no 16 pt step).
    @Test
    fun `at an accessibility size the lead text starts at the row edge`() = runDesktopComposeUiTest(393, 3200) {
        setContent { Host(mapOf("/api/functions" to found), a11y = PlatformA11y.Ax5) { h -> FunctionsPage(h.stores, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { has(w["fn.settings.lede"]) }
        waitForIdle()
        val lede = onAllNodesWithText(w["fn.settings.lede"], substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot.left
        val row = onNodeWithTag(FunctionsTags.ROW_PREFIX + "week", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        assertEquals(row, lede, 1f, "lede $lede, row $row")
    }

    // ---- Weekplan off: the coach texts (E50 / B6) ----

    private val coachOff = read("plan-integrations").replace("\"available\": true, \"enabled\": true", "\"available\": true, \"enabled\": false")

    private fun ComposeUiTest.coachPage(functions: String?, integrations: String = coachOff) {
        val routes = buildMap {
            put("/api/integrations", integrations)
            if (functions != null) put("/api/functions", functions)
        }
        setContent {
            Host(routes) { h ->
                LaunchedEffect(h) { h.stores.functions.view.reload() }
                CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {})
            }
        }
    }

    @Test
    fun `with Weekplan off the coach page note promises no week plan`() = runDesktopComposeUiTest(393, 2600) {
        coachPage(off)
        waitUntil(timeoutMillis = 10_000) { has(w["settings.coachNote.offNoPlan"]) }
        assertFalse(has("Je weekplan komt dan uit je vaste trainingen"), "the original off note is not shown")
    }

    @Test
    fun `with Weekplan on the coach page note keeps the original`() = runDesktopComposeUiTest(393, 2600) {
        coachPage(found)
        waitUntil(timeoutMillis = 10_000) { has(nl.plan["settings.coachNote.off"]) }
        assertTrue(has("Je weekplan komt dan uit je vaste trainingen"), "the original off note")
    }

    @Test
    fun `with Weekplan off the remove note says the coach stops working`() = runDesktopComposeUiTest(393, 3000) {
        coachPage(off, read("plan-integrations"))
        waitUntil(timeoutMillis = 10_000) { has(w["model.removeNoteNoPlan"]) }
        assertFalse(has("Daarna plant de coach niet meer"))
    }

    // ---- Weekplan, Eten, Gewicht off: the profile (E51 / B7) ----

    private fun ComposeUiTest.profileRead(functions: String?) {
        val routes = buildMap {
            put("/api/integrations", read("plan-integrations"))
            if (functions != null) put("/api/functions", functions)
        }
        setContent {
            Host(routes) { h ->
                LaunchedEffect(h) { h.stores.functions.view.reload() }
                CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {})
            }
        }
    }

    @Test
    fun `the profile read hides the rows of the functions that are off`() = runDesktopComposeUiTest(393, 3600) {
        profileRead(off)
        waitUntil(timeoutMillis = 10_000) { has(nl.plan["profile.weightGoal"]) }
        waitUntil(timeoutMillis = 10_000) { !has(nl.plan["profile.sessionsPerWeek"]) }
        assertFalse(has(nl.plan["profile.dislikes"]), "Eten is off")
        assertFalse(has(nl.plan["profile.mealSlots"]), "Eten is off")
        assertFalse(has(nl.food["profile.carbGuide"]), "Eten is off")
        assertFalse(has(nl.plan["profile.fixedSessions"]), "Weekplan is off")
        assertTrue(has(nl.plan["profile.weightGoal"]), "Gewicht is on")
    }

    @Test
    fun `the profile read with everything on shows every row`() = runDesktopComposeUiTest(393, 3600) {
        profileRead(null)
        waitUntil(timeoutMillis = 10_000) { has(nl.plan["profile.dislikes"]) }
        assertTrue(has(nl.plan["profile.sessionsPerWeek"]) && has(nl.plan["profile.mealSlots"]) && has(nl.food["profile.carbGuide"]))
    }

    @Test
    fun `the profile form of a person with Eten and Gewicht off hides their fields and saves their stored values`() = runDesktopComposeUiTest(393, 3600) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        val routes = mapOf(
            "/api/functions" to found, "/api/coach/profile" to read("plan-profile"), "PUT /api/coach/profile" to read("plan-profile"),
        )
        setContent {
            Host(routes, writes, hostOut = { host = it }) { h ->
                LaunchedEffect(h) { h.stores.functions.view.reload(); h.stores.coach.profile.reload(); h.stores.plan.weight.reload() }
                ProfileFormRoute(h.stores.coach, h.stores.plan, onClose = {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { has(nl.plan["profile.sessionsPerWeek"]) }
        waitForIdle()
        assertFalse(has(nl.plan["profile.weightGoal"]), "Gewicht is off: no goal weight field")
        assertFalse(has(nl.plan["profile.dislikes"]), "Eten is off: no dislikes field")
        assertFalse(has(nl.food["profile.carbGuide"]), "Eten is off: no carb switch")
        assertTrue(has(nl.plan["profile.sessionsPerWeek"]), "Weekplan is on")
        var saved = false
        runOnUiThread { host?.stores?.coach?.saveDraft { saved = true } }
        waitUntil(timeoutMillis = 10_000) { saved }
        val put = synchronized(writes) { writes.single { it.startsWith("PUT /api/coach/profile") } }
        assertTrue(put.contains("\"weightGoalKg\":80.0"), put)
        assertTrue(put.contains("\"dislikes\":\"Champignons\""), put)
        assertTrue(put.contains("\"mealSlots\":[\"DINNER\"]"), put)
    }

    // ---- A5: a pushed page of a function that goes off closes (the Compose chrome) ----

    @Test
    fun `a pushed Gewicht page closes when Gewicht goes off`() = runDesktopComposeUiTest(393, 852) {
        dev.garmincoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val routes = mutableMapOf<String, String>()
        // `initialTab = weight` starts with the Gewicht page pushed on Vandaag.
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "weight")))
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
        var host: AppHost? = null
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) }
            host = h
            App(settings, apiFor = { api }, host = h, darkOverride = false, todayDate = { "2026-12-01" })
        }
        waitUntil(timeoutMillis = 10_000) { has(nl.plan["weight.title"]) }
        routes["/api/functions"] = found
        runOnUiThread { host?.stores?.functions?.view?.reload() }
        waitUntil(timeoutMillis = 10_000) { !has(nl.plan["weight.title"]) }
        assertFalse(has(nl.plan["weight.title"]), "the Gewicht page is gone, not left on screen")
    }
}
