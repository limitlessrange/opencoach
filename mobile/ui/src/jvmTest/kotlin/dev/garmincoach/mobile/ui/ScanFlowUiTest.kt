package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.scan.BarcodeScanner
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.scan.ScanResult
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AddMethod
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.state.LookupState
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.AddMode
import dev.garmincoach.mobile.ui.screens.food.AddPanel
import dev.garmincoach.mobile.ui.screens.food.LookupTags
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The product step after a scan (the redesigned flow): loading with a skeleton, found = one tap to logged, not found and the failures
 * with their ways on, and the scanned digits never on screen. Under the Compose chrome (DOCKED), where the commit is a capsule.
 */
@OptIn(ExperimentalTestApi::class)
class ScanFlowUiTest {
    private val code = "8710400000035"
    private val missing = "5000000000000"

    private class Scanner(val code: String) : BarcodeScanner {
        override val supported = true
        override fun access() = CameraAccess.AUTHORIZED
        override fun scan(onResult: (ScanResult) -> Unit) = onResult(ScanResult.Code(code))
        override fun openSettings() {}
    }

    @Composable
    private fun Flow(scanCode: String, routes: Map<String, String>, writes: MutableList<String>, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { it.scanner.target = Scanner(scanCode) }
        }
        GcTheme(regular = false, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { content(host) } }
    }

    @Composable
    private fun Panel(h: AppHost) {
        LaunchedEffect(h) {
            h.stores.food.open(null)
            h.stores.foodAdd.open("2026-12-01")
            h.stores.foodAdd.scanBarcode()
        }
        Page(maxWidth = 580.dp) { AddPanel(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), AddMode.DOCKED) }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `while the product loads the step shows a skeleton and the lookup line and never the digits`() = runDesktopComposeUiTest(393, 1000) {
        setContent { Flow(code, mapOf("/api/food/products/barcode/$code" to "HANG"), mutableListOf()) { Panel(it) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(LookupTags.LOADING).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Product opzoeken"), "the calm lookup line")
        assertFalse(has(code), "the scanned digits are nowhere on screen")
        assertTrue(onAllNodesWithTag(LookupTags.SLOW).fetchSemanticsNodes().isEmpty(), "the way out comes only after 3 s")
    }

    @Test
    fun `after 3 seconds the loading step offers Beschrijven and Snel`() = runDesktopComposeUiTest(393, 1000) {
        setContent { Flow(code, mapOf("/api/food/products/barcode/$code" to "HANG"), mutableListOf()) { Panel(it) } }
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag(LookupTags.SLOW).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Open Food Facts reageert traag. We blijven het even proberen."), "the slow line")
        assertTrue(onAllNodesWithTag(LookupTags.DESCRIBE).fetchSemanticsNodes().isNotEmpty())
        assertTrue(onAllNodesWithTag(LookupTags.QUICK).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `a found product is one tap from logged with the default serving`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        val posted = """{"id":99,"slot":"LUNCH","source":"OFF","name":"Griekse yoghurt 10%","amount":1,"unit":"serving","kcal":180}"""
        setContent { Flow(code, mapOf("POST /api/food/entries" to posted), writes) { Panel(it) } }
        val add = hasText("Toevoegen") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(add).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Griekse yoghurt 10%"), "the product card")
        assertFalse(has(code), "no barcode digits on the product step either")
        onAllNodes(add).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith("POST /api/food/entries") } } }
        val body = synchronized(writes) { writes.first { it.startsWith("POST /api/food/entries") } }
        assertTrue(body.contains("\"source\":\"OFF\"") && body.contains("\"productCode\":\"$code\"") && body.contains("\"unit\":\"serving\""), body)
    }

    @Test
    fun `an unknown product says so and offers scan again Beschrijven and Snel`() = runDesktopComposeUiTest(393, 1000) {
        setContent { Flow(missing, mapOf("/api/food/products/barcode/$missing" to """404 {"code":"PRODUCT_NOT_FOUND"}"""), mutableListOf()) { Panel(it) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(LookupTags.NOT_FOUND).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("We kennen dit product nog niet."))
        assertTrue(has("Opnieuw scannen"))
        assertFalse(has(missing), "no digits")
        listOf(LookupTags.SCAN_AGAIN, LookupTags.DESCRIBE, LookupTags.QUICK).forEach { assertEquals(1, onAllNodesWithTag(it).fetchSemanticsNodes().size, it) }
    }

    @Test
    fun `Beschrijven from the unknown product state opens that pane`() = runDesktopComposeUiTest(393, 1000) {
        var host: AppHost? = null
        setContent { Flow(missing, mapOf("/api/food/products/barcode/$missing" to """404 {"code":"PRODUCT_NOT_FOUND"}"""), mutableListOf()) { host = it; Panel(it) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(LookupTags.DESCRIBE).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(LookupTags.DESCRIBE).performClick()
        waitUntil(timeoutMillis = 5_000) { host?.stores?.foodAdd?.method?.value == AddMethod.DESCRIBE }
        assertTrue(host?.stores?.foodAdd?.step?.value is AddStep.Root)
    }

    @Test
    fun `an unavailable source says so with Opnieuw and Beschrijven`() = runDesktopComposeUiTest(393, 1000) {
        var host: AppHost? = null
        setContent { Flow(code, mapOf("/api/food/products/barcode/$code" to """502 {"code":"FOOD_SOURCE_UNAVAILABLE"}"""), mutableListOf()) { host = it; Panel(it) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(LookupTags.PROBLEM).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Open Food Facts is nu niet bereikbaar."))
        assertEquals(AddStep.Lookup(LookupState.Problem("FOOD_SOURCE_UNAVAILABLE")), host?.stores?.foodAdd?.step?.value)
        assertEquals(1, onAllNodesWithTag(LookupTags.RETRY).fetchSemanticsNodes().size)
        assertEquals(1, onAllNodesWithTag(LookupTags.DESCRIBE).fetchSemanticsNodes().size)
    }
}
