package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.settings.EnergySettingsPage
import dev.opencoach.mobile.ui.screens.settings.EnergyTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Instellingen › Energie, the questions switch of brief 339-E point 7: it saves by itself, a failure goes back, and no `questions` key means no switch. */
@OptIn(ExperimentalTestApi::class)
class EnergyQuestionsSwitchUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL
    private val words = nl.energy
    private val allOn = read("adr33-functions-all-on")
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val withEnergy = allOn.replace(energyOff, energyOn)
    private fun stored(on: Boolean?) = """{"heartRateMedication":false,"threshold":25${if (on == null) "" else ",\"questions\":$on"}}"""

    private fun androidx.compose.ui.test.ComposeUiTest.page(routes: Map<String, String>, writes: MutableList<String>, gates: Map<String, CompletableDeferred<Unit>> = emptyMap()) {
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val a = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/functions" to withEnergy, "/api/energy/consent" to read("adr35-energy-consent-current")) + routes, writes = writes, gates = gates))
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

    private fun androidx.compose.ui.test.SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun androidx.compose.ui.test.SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun List<String>.puts() = synchronized(this) { filter { it.startsWith("PUT /api/energy/settings") } }

    @Test
    fun `the switch shows its on line and a tap shows the off line at once and saves`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        page(mapOf("/api/energy/settings" to stored(true), "PUT /api/energy/settings" to stored(false)), writes, mapOf("PUT /api/energy/settings" to gate))
        waitUntil(timeoutMillis = 10_000) { tagged(EnergyTags.QUESTIONS) }
        assertTrue(has(words["energy.questions.on"]) && !has(words["energy.questions.off"]))
        onNodeWithTag(EnergyTags.QUESTIONS, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(words["energy.questions.off"]) }
        assertTrue(!has(words["energy.questions.on"]), "shown before the server answered")
        waitUntil(timeoutMillis = 5_000) { writes.puts().isNotEmpty() }
        assertTrue(writes.puts().single().contains("\"questions\":false"), writes.toString())
        gate.complete(Unit)
        waitForIdle()
        assertTrue(has(words["energy.questions.off"]))
        assertEquals(0, onAllNodesWithText(words["energy.saveFailed"], useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `a failed save puts the switch back and says it under the switch`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/energy/settings" to stored(true), "PUT /api/energy/settings" to "500 {}"), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(EnergyTags.QUESTIONS) }
        onNodeWithTag(EnergyTags.QUESTIONS, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(words["energy.saveFailed"]) }
        waitForIdle()
        assertTrue(has(words["energy.questions.on"]) && !has(words["energy.questions.off"]), "back to what is stored")
        assertEquals(1, onAllNodesWithText(words["energy.saveFailed"], useUnmergedTree = true).fetchSemanticsNodes().size, "one line, under the switch")
        val note = onAllNodesWithText(words["energy.saveFailed"], useUnmergedTree = true).fetchSemanticsNodes().single().boundsInRoot.top
        val switch = onNodeWithTag(EnergyTags.QUESTIONS, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(note >= switch - 1f, "under it: $note against $switch")
    }

    @Test
    fun `settings without questions have no switch`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/energy/settings" to stored(null)), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(EnergyTags.PUSH) && tagged(EnergyTags.LIMIT_VALUE) }
        waitUntil(timeoutMillis = 10_000) { has("25") }
        waitForIdle()
        assertTrue(!tagged(EnergyTags.QUESTIONS))
        assertTrue(!has(words["energy.questions.on"]) && !has(words["energy.questions.off"]))
    }
}
