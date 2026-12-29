package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.settings.EnergySettingsPage
import dev.opencoach.mobile.ui.screens.settings.EnergyTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Instellingen > Energie, the exercises switch (ADR 0035 section 12.7): its row under the questions switch, one tap sends only its own field, a failure says so under it. */
@OptIn(ExperimentalTestApi::class)
class EnergyExercisesSwitchUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL
    private val words = nl.energy
    private val small = nl.batteries
    private val allOn = read("adr33-functions-all-on")
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val withEnergy = allOn.replace(energyOff, energyOn)
    private fun stored(exercises: Boolean?) = """{"heartRateMedication":false,"threshold":25,"questions":true${if (exercises == null) "" else ",\"exercises\":$exercises"}}"""

    private fun ComposeUiTest.page(routes: Map<String, String>, writes: MutableList<String>) {
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val a = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/functions" to withEnergy, "/api/energy/consent" to read("adr35-energy-consent-current")) + routes, writes = writes))
                AppHost(s, { a }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            LaunchedEffect(h) { h.stores.functions.onForeground() }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(
                    LocalLang provides nl, LocalNativeNav provides null,
                    LocalNoGarmin provides remember(h) { NoGarminEnv(h.stores.functions, h.stores.manual) { _, _ -> } },
                ) { EnergySettingsPage(h.stores, { _, _ -> }, {}) }
            }
        }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun List<String>.puts() = synchronized(this) { filter { it.startsWith("PUT /api/energy/settings") } }

    @Test
    fun `the row stands under the questions switch and a tap sends only its own field`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/energy/settings" to stored(true), "PUT /api/energy/settings" to stored(false)), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(EnergyTags.EXERCISES) && tagged(EnergyTags.QUESTIONS) }
        waitForIdle()
        assertTrue(top(EnergyTags.EXERCISES) > top(EnergyTags.QUESTIONS), "under the questions switch")
        assertTrue(has(small["battery.small.switch"]), "its own words")
        onNodeWithTag(EnergyTags.EXERCISES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { writes.puts().isNotEmpty() }
        assertEquals(listOf("PUT /api/energy/settings {\"exercises\":false}"), writes.puts().map { it.trimEnd() })
    }

    @Test
    fun `a failed save says so under the row and not under the questions switch`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/energy/settings" to stored(true), "PUT /api/energy/settings" to "500 {}"), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(EnergyTags.EXERCISES) }
        onNodeWithTag(EnergyTags.EXERCISES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(words["energy.saveFailed"]) }
        waitForIdle()
        val notes = onAllNodesWithText(words["energy.saveFailed"], useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(1, notes.size, "one line")
        assertTrue(notes.single().boundsInRoot.top >= top(EnergyTags.EXERCISES), "under the exercises row")
    }

    @Test
    fun `settings without exercises have no row`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/energy/settings" to stored(null)), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(EnergyTags.QUESTIONS) }
        waitForIdle()
        assertFalse(tagged(EnergyTags.EXERCISES))
    }
}
