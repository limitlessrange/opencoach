package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.FoodAddRoute
import dev.garmincoach.mobile.ui.screens.plan.CoachChatScreen
import dev.garmincoach.mobile.ui.screens.settings.ModelFormPage
import dev.garmincoach.mobile.ui.screens.settings.ModelPickPage
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0021 R39: the Reservemodel row of the Taalmodel form and the busy words in the chat and the describe pane. Part of `jvmTest`; never delete it. */
@OptIn(ExperimentalTestApi::class)
class ModelFallbackUiTest {
    private val modelsPost = "POST /api/coach/connection/models"
    private val modelList = """{"models":["gemini-2.5-flash","gemini-2.5-pro"]}"""
    private val busyStart = "Het taalmodel is even overbelast"

    @Composable
    private fun Native(routes: Map<String, String>, content: @Composable (AppHost, GarminCoachApi) -> Unit) {
        val scope = rememberCoroutineScope()
        val pair = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) to api
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(pair.first, pair.second) }
        }
    }

    @Test
    fun `the Reservemodel row follows Model with its hint and opens a list with Geen first`() = runDesktopComposeUiTest(393, 1400) {
        var showList by mutableStateOf(false)
        setContent {
            Native(mapOf(modelsPost to modelList)) { h, api ->
                if (showList) ModelPickPage(h.stores.coach, {}) else ModelFormPage(h.stores.coach, api, false, {}, { _, _ -> showList = true })
            }
        }
        // A picker box speaks as one node: "<label>, <value>".
        val row = hasContentDescription("Reservemodel, ", substring = true) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        val modelTop = onAllNodes(hasContentDescription("Model, ", substring = true) and hasClickAction()).onFirst().fetchSemanticsNode().boundsInRoot.top
        val backupTop = onAllNodes(row).onFirst().fetchSemanticsNode().boundsInRoot.top
        assertTrue(backupTop > modelTop, "Reservemodel sits after Model ($modelTop < $backupTop)")
        assertTrue(onAllNodes(hasText("Neemt het over", substring = true)).fetchSemanticsNodes().isNotEmpty(), "the hint is under the row")
        onAllNodes(row).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { showList }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("gemini-2.5-pro")).fetchSemanticsNodes().isNotEmpty() }
        val noneTop = onAllNodes(hasContentDescription("Geen") and hasClickAction()).onFirst().fetchSemanticsNode().boundsInRoot.top
        val firstModelTop = onAllNodes(hasContentDescription("gemini-2.5-flash") and hasClickAction()).onFirst().fetchSemanticsNode().boundsInRoot.top
        assertTrue(noneTop < firstModelTop, "Geen is the first row ($noneTop < $firstModelTop)")
        assertTrue(onAllNodes(hasText("Ander model", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "Ander model... is there")
    }

    @Test
    fun `the chat shows the busy words under your message with Opnieuw when the model was busy`() = runDesktopComposeUiTest(393, 852) {
        var host: AppHost? = null
        setContent {
            Native(mapOf("POST /api/coach/messages" to """503 {"code":"MODEL_BUSY"}""")) { h, _ ->
                host = h
                CoachChatScreen(h.stores.chat, h.stores.plan, h.stores.coach, onBack = null, onOpenSettings = {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.chat?.state?.value?.loaded == true }
        host?.stores?.chat?.send("Hallo")
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText(busyStart, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Opnieuw", substring = true) and hasClickAction()).fetchSemanticsNodes().isNotEmpty(), "the same retry affordance")
    }

    @Test
    fun `the describe pane shows the busy words and keeps the text when the model was busy`() = runDesktopComposeUiTest(393, 1400) {
        var host: AppHost? = null
        setContent {
            Native(mapOf("POST /api/food/estimate" to """503 {"code":"MODEL_BUSY"}""")) { h, _ ->
                host = h
                androidx.compose.runtime.LaunchedEffect(h) { h.stores.food.open(null) }
                FoodAddRoute(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), "2026-12-01", step = false)
            }
        }
        waitUntil(timeoutMillis = 10_000) { host != null }
        host?.stores?.foodAdd?.describeAgain()
        host?.stores?.foodAdd?.setEstimateText("een appel")
        host?.stores?.foodAdd?.submitEstimate()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText(busyStart, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("een appel", host?.stores?.foodAdd?.estimateText?.value)
    }
}
