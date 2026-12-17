@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.AddMode
import dev.opencoach.mobile.ui.screens.food.AddPanel
import dev.opencoach.mobile.ui.screens.food.FoodDayScreen
import dev.opencoach.mobile.ui.screens.food.FoodNav
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File

/**
 * The shared stage of the saved-meals UI tests (ADR 0022 F36, D97): the Compose chrome without a native stack, so the pages and the save form
 * are drawn in place; the routes are the ADR's contract fixtures of :shared (`saved-meals-*`).
 */
@OptIn(ExperimentalTestApi::class)
internal object MealsStage {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    fun fx(name: String) = File(fixtures, "$name.json").readText()

    /** The `$status/$body` wrapper of a contract fixture as the fixture client's "201 body". */
    fun wrapped(name: String): String {
        val text = fx(name)
        val status = Regex("\"\\\$status\"\\s*:\\s*(\\d+)").find(text)?.groupValues?.get(1) ?: "200"
        val body = text.substringAfter("\"\$body\":").trim().removeSuffix("}").trim()
        return "$status $body"
    }

    fun routes(): MutableMap<String, String> = mutableMapOf(
        "/api/food" to fx("saved-meals-day"),
        "/api/food/meals" to fx("saved-meals-list"),
        "POST /api/food/days/2026-12-01/meals" to wrapped("saved-meals-log-201"),
        "POST /api/food/meals" to wrapped("saved-meals-save-201"),
        "PUT /api/food/meals/1" to "200 " + fx("saved-meals-put-200"),
        "DELETE /api/food/meals/1" to "204 ",
        "POST /api/food/entries" to """201 {"id":99,"slot":"BREAKFAST","source":"QUICK","name":"x","amount":1,"unit":"serving","kcal":1}""",
        "DELETE /api/food/entries/99" to "204 ",
        "/api/coach/profile" to fx("plan-profile").replace("\"enabled\": true", "\"enabled\": false"),
    )

    @Composable
    fun Stage(routes: Map<String, String>, writes: MutableList<String>, a11y: PlatformA11y? = null, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 7 * 60 + 40 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL) { content(host) }
        }
    }

    /** The add panel docked (every page in place of the pane), on the day of the fixtures. */
    @Composable
    fun Panel(host: AppHost, title: Boolean = false) {
        LaunchedEffect(host) { host.stores.food.open(null); host.stores.foodAdd.ensureOpen("2026-12-01") }
        Page(maxWidth = 580.dp) { AddPanel(host.stores.foodAdd, host.stores.food, AddHooks({}, {}), AddMode.DOCKED, title = title) }
    }

    /** The day page with its slot verbs (the Compose chrome: the save form opens in place). */
    @Composable
    fun Day(host: AppHost) {
        FoodDayScreen(host.stores.food, host.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null)
    }
}

internal fun androidx.compose.ui.test.ComposeUiTest.waitForTag(tag: String) =
    waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

internal fun androidx.compose.ui.test.ComposeUiTest.gone(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()

internal fun androidx.compose.ui.test.ComposeUiTest.tagged(tag: String): SemanticsNodeInteraction = onNodeWithTag(tag, useUnmergedTree = true)

internal fun SemanticsNodeInteractionSpoken(n: SemanticsNodeInteraction): List<String> =
    n.fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription).orEmpty()
        .map { it.replace(dev.opencoach.mobile.text.FoodText.NBSP.toString(), " ") }
