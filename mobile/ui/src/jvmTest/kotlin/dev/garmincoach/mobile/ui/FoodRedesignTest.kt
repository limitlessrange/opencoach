package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.scan.BarcodeScanner
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.scan.ScanResult
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AddMethod
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.FoodAddRoute
import dev.garmincoach.mobile.ui.screens.food.FoodDayScreen
import dev.garmincoach.mobile.ui.screens.food.FoodNav
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Redesign step C2 (docs/redesign.md §8.3, §8.4; ADR 0024 §2 D56 row) under the native shell: the Eten root's own ink "Eten toevoegen"
 * and the add sheet's scan button at the end of the method row, on every pane. Synthetic fixtures of :shared. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class FoodRedesignTest {
    private class FakeScanner : BarcodeScanner {
        var scans = 0
        override val supported = true
        override fun access() = CameraAccess.AUTHORIZED
        override fun scan(onResult: (ScanResult) -> Unit) { scans++; onResult(ScanResult.Cancelled) }
        override fun openSettings() {}
    }

    @Composable
    private fun Native(scanner: BarcodeScanner?, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { h -> scanner?.let { h.scanner.target = it } }
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(host) }
        }
    }

    @Test
    fun `the scan button in the method row scans from another pane and lands on Zoeken`() = runDesktopComposeUiTest(393, 1400) {
        val scanner = FakeScanner()
        var host: AppHost? = null
        setContent {
            Native(scanner) { h ->
                host = h
                FoodAddRoute(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), "2026-12-01", step = false)
            }
        }
        val quick = hasText("Snel") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(quick).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(quick).onFirst().performClick()
        waitUntil(timeoutMillis = 5_000) { host?.stores?.foodAdd?.method?.value == AddMethod.QUICK }
        val scan = hasContentDescription("Scan", substring = true, ignoreCase = true) and hasClickAction()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(scan).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(scan).onFirst().performClick()
        assertEquals(1, scanner.scans, "the scanner opened")
        assertEquals(AddMethod.SEARCH, host?.stores?.foodAdd?.method?.value, "the result belongs to Zoeken")
    }

    /**
     * Design pass S7: at 393 pt the add sheet's four methods (Gepland · Zoeken · Beschrijven · Snel) and the scan button sit on ONE row,
     * read as one control (the C2 sheet wrapped them 2 × 2, with no selection in the second row). At accessibility sizes they may wrap.
     */
    @Test
    fun `the add sheet methods and the scan button fit one row at 393 pt`() = runDesktopComposeUiTest(393, 1400) {
        setContent {
            Native(FakeScanner()) { h ->
                // The day (its planned meals decide whether Gepland is offered), as Vandaag or Eten loaded it before the sheet opened.
                androidx.compose.runtime.LaunchedEffect(h) { h.stores.food.open(null) }
                FoodAddRoute(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), "2026-12-01", step = false)
            }
        }
        val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(radio and hasText("Gepland")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        val segments = onAllNodes(radio).fetchSemanticsNodes()
        assertEquals(setOf("Gepland", "Zoeken", "Beschrijven", "Snel"), segments.map { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } }.toSet())
        val scan = onAllNodes(hasContentDescription("Scan", substring = true, ignoreCase = true) and hasClickAction()).fetchSemanticsNodes().first()
        val tops = (segments + scan).map { (it.boundsInRoot.center.y / density.density).toInt() }
        assertTrue(tops.distinct().size == 1 || tops.max() - tops.min() <= 2, "one row: the centres of the segments and the scan button are at $tops")
    }

    @Test
    fun `the Eten root has its own Eten toevoegen that opens the add sheet on the shown day`() = runDesktopComposeUiTest(393, 1400) {
        val added = mutableListOf<String>()
        setContent {
            Native(null) { h ->
                FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, { added += it }, {}, AddHooks({}, {})), null)
            }
        }
        val add = hasText("Eten toevoegen") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(add).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(add).onFirst().performScrollTo().performClick()
        assertTrue(added.isNotEmpty(), "the add sheet was asked for: $added")
    }
}
