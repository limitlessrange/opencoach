package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.routes
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.WorkoutPager
import dev.opencoach.mobile.ui.screens.workouts.RouteTags
import dev.opencoach.mobile.ui.screens.workouts.WorkoutDetailPage
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0046 section 2.4 (#41): the first and last 200 m are cut off every stored route, so the workout page says so once, under the map, and only when a
 * map is drawn (a workout without a route has no map and no caption). Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class RouteCutUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val walk = File(fixtures, "workout-detail.json").readText()
    private val basketball = File(fixtures, "workout-detail-basketball.json").readText()
    private val id = 99002077900L

    @Composable
    private fun Host(detail: String, lang: Lang, a11y: PlatformA11y? = null) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.code)))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/workouts/$id" to detail)))
            AppHost(s, { api }, scope, todayDate = { "2026-11-24" })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides lang) { WorkoutDetailPage(host.stores.workouts, WorkoutPager(scope, host.stores.api), id) {} }
        }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun androidx.compose.ui.test.ComposeUiTest.tagged() = onAllNodesWithTag(RouteTags.CUT, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a drawn route gets the cut sentence under the map in Dutch`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(walk, Lang.NL) }
        waitUntil(timeoutMillis = 10_000) { has("● einde") }
        assertTrue(tagged())
        val text = onNodeWithTag(RouteTags.CUT, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertEquals(listOf(Lang.NL.routes["route.cut"]), text)
    }

    @Test
    fun `a drawn route gets the cut sentence in English`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(walk, Lang.EN) }
        waitUntil(timeoutMillis = 10_000) { has("● finish") }
        val text = onNodeWithTag(RouteTags.CUT, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertEquals(listOf(Lang.EN.routes["route.cut"]), text)
    }

    @Test
    fun `the sentence stands under the legend line of the map`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(walk, Lang.NL) }
        waitUntil(timeoutMillis = 10_000) { tagged() }
        val legend = onAllNodesWithText("● einde", substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
        val cut = onNodeWithTag(RouteTags.CUT, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(cut.top >= legend.bottom, "the cut sentence starts below the legend: ${cut.top} vs ${legend.bottom}")
    }

    private fun androidx.compose.ui.test.ComposeUiTest.gapUnderLegend(): Float {
        val legend = onAllNodesWithText("● einde", substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
        val cut = onNodeWithTag(RouteTags.CUT, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        return cut.top - legend.bottom
    }

    @Test
    fun `the cut sentence stands 12 under the legend and 24 at AX5`() {
        runDesktopComposeUiTest(393, 2400) {
            setContent { Host(walk, Lang.NL) }
            waitUntil(timeoutMillis = 10_000) { tagged() }
            assertEquals(12f, gapUnderLegend(), 0.5f)
        }
        runDesktopComposeUiTest(393, 9000) {
            setContent { Host(walk, Lang.NL, PlatformA11y.Ax5) }
            waitUntil(timeoutMillis = 10_000) { tagged() }
            assertEquals(24f, gapUnderLegend(), 0.5f)
        }
    }

    @Test
    fun `a workout without a route has no map and no cut sentence`()= runDesktopComposeUiTest(393, 2400) {
        setContent { Host(basketball, Lang.NL) }
        waitUntil(timeoutMillis = 10_000) { has("Geen route") }
        waitForIdle()
        assertFalse(tagged())
        assertFalse(has(Lang.NL.routes["route.cut"]))
    }
}
