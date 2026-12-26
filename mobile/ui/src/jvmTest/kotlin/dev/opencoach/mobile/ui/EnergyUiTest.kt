package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.EnergyFlow
import dev.opencoach.mobile.ui.screens.settings.EnergyTags
import dev.opencoach.mobile.ui.screens.settings.FunctionsPage
import dev.opencoach.mobile.ui.screens.settings.FunctionsTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0034 E11a in Compose: the Energie tab in the bar (second, first as the start screen, Week out of a phone's bar), the switch that opens the
 * consent before anything is saved, and "Grote letters en veel contrast" (type at least AX1, contrast colours, 56 pt targets).
 */
@OptIn(ExperimentalTestApi::class)
class EnergyUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val nl = Lang.NL
    private val allOn = File(fixtures, "adr33-functions-all-on.json").readText()
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val withEnergy = allOn.replace(energyOff, energyOn)
    private val display = """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""

    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private fun ComposeUiTest.tabs(): List<String> =
        onAllNodes(tabRole, useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
    private fun ComposeUiTest.selectedTab(): String? =
        onAllNodes(tabRole, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Selected) == true }
            ?.config?.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    /** [merged]: the tree an accessibility service sees (a node cleared by `clearAndSetSemantics` is gone from it, though it is still drawn). */
    private fun SemanticsNodeInteractionsProvider.tagged(tag: String, merged: Boolean = false) = onAllNodesWithTag(tag, useUnmergedTree = !merged).fetchSemanticsNodes().isNotEmpty()

    private val vandaag = nl.dict.common.nav.today
    private val coach = nl.plan["chat.title"]
    private val eten = nl.food["food.title"]
    private val week = nl.plan["nav.week"]
    private val verloop = nl.dict.common.nav.days
    private val energie = nl.energy["fn.energy"]

    /** Beside the way to yesterday "donderdag" had half a line at the largest text. */
    @Test
    fun `the way to yesterday stands under the date at large text and beside it at the usual size`() {
        for ((a11y, under) in listOf(null to false, dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5 to true)) runDesktopComposeUiTest(393, 4000) {
            app(mapOf("/api/functions" to withEnergy) + dayRoutes, initialTab = "energy", a11y = a11y)
            waitUntil(timeoutMillis = 10_000) { tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.YESTERDAY) }
            waitForIdle()
            fun box(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
            val date = box(dev.opencoach.mobile.ui.screens.energy.DayTags.DATE)
            val back = box(dev.opencoach.mobile.ui.screens.energy.DayTags.YESTERDAY)
            assertEquals(under, back.top >= date.bottom, "$date $back")
            if (under) assertEquals(date.left, back.left, 0.5f)
        }
    }

    private fun ComposeUiTest.app(routes: Map<String, String>, initialTab: String = "today", a11y: dev.opencoach.mobile.ui.theme.PlatformA11y? = null) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to initialTab)))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { "2026-12-01" })
        }
    }

    @Test
    fun `the Energie tab shows second when the function is on and a phone drops Week`() = runDesktopComposeUiTest(393, 852) {
        app(mapOf("/api/functions" to withEnergy))
        waitUntil(timeoutMillis = 10_000) { energie in tabs() }
        waitForIdle()
        assertEquals(listOf(vandaag, energie, coach, eten, verloop), tabs(), "six tabs on a phone: Week is on Vandaag's Gepland row")
    }

    @Test
    fun `an iPad keeps all six tabs with Energie on`() = runDesktopComposeUiTest(1180, 820) {
        app(mapOf("/api/functions" to withEnergy))
        waitUntil(timeoutMillis = 10_000) { energie in tabs() }
        waitForIdle()
        assertTrue(week in tabs() && energie in tabs(), tabs().toString())
    }

    @Test
    fun `the Energie tab is absent while the function is off`() = runDesktopComposeUiTest(393, 852) {
        app(mapOf("/api/functions" to allOn))
        waitUntil(timeoutMillis = 10_000) { tabs().size == 5 }
        waitForIdle()
        assertEquals(listOf(vandaag, coach, eten, week, verloop), tabs())
    }

    @Test
    fun `the app opens on the Energie tab when it is the start screen`() = runDesktopComposeUiTest(393, 852) {
        app(mapOf("/api/functions" to withEnergy, "/api/display" to display, "/api/energy/day" to File(fixtures, "adr34-energy-day-ok-fine.json").readText(), "/api/energy/categories" to File(fixtures, "adr34-energy-categories.json").readText()))
        waitUntil(timeoutMillis = 10_000) { selectedTab() == energie }
        assertEquals(listOf(energie, vandaag, coach, eten, verloop), tabs(), "Energie is the first tab")
        waitUntil(timeoutMillis = 10_000) { tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.SETTINGS_DOOR) }
    }

    private val dayRoutes get() = mapOf(
        "/api/energy/day" to File(fixtures, "adr34-energy-day-ok-mixed.json").readText(),
        "/api/energy/categories" to File(fixtures, "adr34-energy-categories.json").readText(),
    )

    @Test
    fun `a start on the Energie tab stays on Energie once the first functions read lands`() = runDesktopComposeUiTest(393, 852) {
        app(mapOf("/api/functions" to withEnergy) + dayRoutes, initialTab = "energy")
        waitUntil(timeoutMillis = 10_000) { energie in tabs() }
        waitForIdle()
        assertEquals(energie, selectedTab(), "not reset to Vandaag before the switches were read")
        waitUntil(timeoutMillis = 10_000) { tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.NUMBER) }
    }

    @Test
    fun `with the grid open the page behind it is not in the accessibility tree`() = runDesktopComposeUiTest(393, 1800) {
        app(mapOf("/api/functions" to withEnergy) + dayRoutes, initialTab = "energy")
        waitUntil(timeoutMillis = 10_000) { tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.NUMBER) }
        assertTrue(tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.NUMBER, merged = true), "the number is there while no sheet is up")
        onNodeWithTag(dev.opencoach.mobile.ui.screens.energy.DayTags.LOG).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.GRID) }
        waitForIdle()
        assertFalse(tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.NUMBER, merged = true), "the number is hidden from VoiceOver behind the sheet")
        assertFalse(tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.LOG, merged = true), "so is the button that opened it")
        assertTrue(tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.SHEET_CLOSE, merged = true), "the sheet's own controls stay")
        assertTrue(tabs().isEmpty(), "the tab bar is gone while the sheet is up: ${tabs()}")
        onNodeWithTag(dev.opencoach.mobile.ui.screens.energy.DayTags.SHEET_CLOSE).performClick()
        waitUntil(timeoutMillis = 10_000) { !tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.GRID) }
        assertTrue(tagged(dev.opencoach.mobile.ui.screens.energy.DayTags.NUMBER, merged = true), "the page is back for VoiceOver once the sheet is closed")
        assertTrue(tabs().size == 5, "and so is the tab bar: ${tabs()}")
    }

    @Test
    fun `at five own activities the grid's way to the settings closes it and opens Instellingen Energie`() = runDesktopComposeUiTest(393, 1800) {
        val tags = dev.opencoach.mobile.ui.screens.energy.DayTags
        val own = (1..5).joinToString(", ") { """{"id": $it, "name": "Activiteit $it", "icon": "STAR"}""" }
        val five = """{"fixed": ["VISIT", "GROCERIES", "THERAPY", "NAP", "REST", "SCREEN"], "own": [$own], "ownMax": 5}"""
        app(mapOf("/api/functions" to withEnergy, "/api/energy/categories" to five, "/api/energy/day" to File(fixtures, "adr34-energy-day-ok-mixed.json").readText()), initialTab = "energy")
        waitUntil(timeoutMillis = 10_000) { tagged(tags.NUMBER) }
        onNodeWithTag(tags.LOG).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(tags.GRID_DOOR) }
        onNodeWithTag(tags.GRID_DOOR).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(dev.opencoach.mobile.ui.screens.settings.OwnActivityTags.GROUP) }
        assertFalse(tagged(tags.GRID), "the grid is closed")
    }

    /** The OK day of the contract fixture with ten moments at one time (the shape of its own moments, copied): the chart folds them into one "+9" marker and the list into eight rows. */
    private val crowdedDay: String get() {
        val text = File(fixtures, "adr34-energy-day-ok-mixed.json").readText()
        val from = text.indexOf("\"moments\" : [")
        val to = text.indexOf("\"ownCategories\"")
        val moments = (1..10).joinToString(", ", "\"moments\" : [ ", " ],\n  ") { n ->
            "{\"id\":\"8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f${n.toString().padStart(2, '0')}\",\"category\":\"NAP\",\"ownCategory\":null,\"at\":\"2026-12-07T12:00:00Z\",\"minutes\":20,\"effect\":null}"
        }
        return text.substring(0, from) + moments + text.substring(to)
    }

    @Test
    fun `the plus N marker opens the list and puts focus on its heading`() = runDesktopComposeUiTest(393, 1800) {
        val tags = dev.opencoach.mobile.ui.screens.energy.DayTags
        app(mapOf("/api/functions" to withEnergy, "/api/energy/day" to crowdedDay, "/api/energy/categories" to File(fixtures, "adr34-energy-categories.json").readText()), initialTab = "energy")
        waitUntil(timeoutMillis = 10_000) { tagged(tags.MARKER) }
        assertTrue(tagged(tags.MORE), "the list is folded after its cap of eight")
        val label = nl.energy.fill("energy.moments.more", "n" to "9")
        val marker = onAllNodesWithTag(tags.MARKER, useUnmergedTree = true).fetchSemanticsNodes().indexOfFirst { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() == label }
        assertTrue(marker >= 0, "one marker says $label")
        onAllNodesWithTag(tags.MARKER, useUnmergedTree = true)[marker].performClick()
        waitUntil(timeoutMillis = 5_000) { !tagged(tags.MORE) }
        waitForIdle()
        onNodeWithTag(tags.LIST_HEADING, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `large text sets the tab labels to 16 and the Energie type roles to their floors`() = runDesktopComposeUiTest(393, 852) {
        val plain = FloatArray(4)
        val large = FloatArray(4)
        val ipad = FloatArray(4)
        setContent {
            GcTheme(regular = true, darkOverride = false, a11yOverride = null) { ipad[1] = Gc.type.energyText.fontSize.value; ipad[2] = Gc.type.energySmall.fontSize.value; ipad[3] = Gc.type.energyHead.fontSize.value }
            GcTheme(regular = false, darkOverride = false, a11yOverride = null) { plain[0] = Gc.type.tab.fontSize.value; plain[1] = Gc.type.energyText.fontSize.value; plain[2] = Gc.type.energySmall.fontSize.value; plain[3] = Gc.type.energyHead.fontSize.value }
            GcTheme(regular = false, darkOverride = false, largeText = true) { large[0] = Gc.type.tab.fontSize.value; large[1] = Gc.type.energyText.fontSize.value; large[2] = Gc.type.energySmall.fontSize.value; large[3] = Gc.type.energyHead.fontSize.value }
        }
        waitForIdle()
        assertEquals(listOf(11f, 17f, 15f, 20f), plain.toList(), "the three Energie roles at the app's normal sizes (ADR 0035 B11): text 17, small 15, head 20; tab labels 11")
        // #82: at large text a head is never smaller than the text under it, so the Energie head has the size of the Energie text (28), told apart by its weight.
        assertEquals(listOf(16f, 28f, 23f, 28f), large.toList(), "large text: tab 16, text 28, small 23, head 28 (the text's size)")
        assertEquals(listOf(18f, 15f, 20f), ipad.drop(1), "on the iPad the Energie text follows the iPad body, 18 (ADR 0035 B11); small and head stay 15 and 20")
    }

    @Test
    fun `the smaller default of B11 leaves the Energie sizes at AX5 as they were`() = runDesktopComposeUiTest(393, 852) {
        val ax5 = FloatArray(3)
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5) {
                ax5[0] = Gc.type.energyText.fontSize.value; ax5[1] = Gc.type.energySmall.fontSize.value; ax5[2] = Gc.type.energyHead.fontSize.value
            }
        }
        waitForIdle()
        val body = dev.opencoach.mobile.ui.theme.TextStyleKey.Body
        val r = (dev.opencoach.mobile.ui.theme.PlatformA11y.Ax3.scale(body) - 1f) / (dev.opencoach.mobile.ui.theme.PlatformA11y.Ax1.scale(body) - 1f)
        // before B11: base 20/17/22 growing to the floors 28/23/25 at AX1, on at the same rate to the AX3 cap
        // #82: the head (floor 25 before) now has the size of the text under it, so it equals the text at AX5.
        val before = listOf(20f + 8f * r, 17f + 6f * r, 20f + 8f * r)
        ax5.toList().zip(before).forEach { (now, was) -> assertEquals(was, now, 0.01f, "AX5 size unchanged by B11") }
    }

    @Test
    fun `switching Energie on in Functies opens the consent and saves nothing`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/functions" to allOn), writes = writes))
                AppHost(s, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { host = it }
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { FunctionsPage(h.stores, { _, _ -> }, {}) }
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.ROW_PREFIX + "energy") }
        onNodeWithTag(FunctionsTags.ROW_PREFIX + "energy", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { host?.stores?.energy?.flow?.value is EnergyFlow.Consent }
        waitForIdle()
        assertTrue(writes.none { it.contains("/api/functions/energy") }, "nothing is switched before the consent: $writes")
    }

    @Test
    fun `large text raises the type to at least AX1 and turns on the contrast colours`() = runDesktopComposeUiTest(393, 852) {
        var bodySp = 0f
        var contrast = false
        var target = 0.dp
        var plainBodySp = 0f
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = null) { plainBodySp = Gc.type.body.fontSize.value }
            GcTheme(regular = false, darkOverride = false, largeText = true) {
                bodySp = Gc.type.body.fontSize.value
                contrast = Gc.colors.highContrast
                target = Gc.spacing.target
            }
        }
        waitForIdle()
        assertTrue(bodySp >= 28f, "body is at least the AX1 size (28): $bodySp")
        assertTrue(bodySp > plainBodySp, "and larger than the normal body ($plainBodySp)")
        assertTrue(contrast, "the contrast colours are on")
        assertEquals(56.dp, target)
    }
}
