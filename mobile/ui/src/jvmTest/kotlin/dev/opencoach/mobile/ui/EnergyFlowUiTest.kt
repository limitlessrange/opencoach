package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.NotificationSettings
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.text.EnergyText
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingStepScreen
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingTags
import dev.opencoach.mobile.ui.screens.settings.EnergyConsentPage
import dev.opencoach.mobile.ui.screens.settings.EnergySettingsPage
import dev.opencoach.mobile.ui.screens.settings.EnergyTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0034 E11a behind the pages (fix round): the consent leads to the medication step and "Weet ik niet" sends null, the wipe has its second step,
 * the step titles and consent labels are headings, a refused switch (409) leaves the consent on screen, the first-login flow offers Energie and
 * "Begin de app met Energie", and a wide window never computes the compact tab list.
 */
@OptIn(ExperimentalTestApi::class)
class EnergyFlowUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL
    private val words = nl.energy
    private val allOn = read("adr33-functions-all-on")
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val withEnergy = allOn.replace(energyOff, energyOn)
    private val consentNone = read("adr35-energy-consent-none")
    private val consentDone = read("adr35-energy-consent-current")
    private val settings = """{"heartRateMedication":null,"threshold":25}"""
    private val refused = """409 {"code":"ENERGY_CONSENT_REQUIRED","message":"x"}"""

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.isHeading(text: String) =
        onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().any { it.config.getOrNull(SemanticsProperties.Heading) != null }
    private fun tagTop(c: ComposeUiTest, tag: String) = c.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top

    private fun api(routes: Map<String, String>, writes: MutableList<String>) =
        OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))

    private fun puts(writes: List<String>, prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }

    /** `EnergyConsentPage` over the real stores; the sheet is opened as a tap on "Energie aan" would. */
    private fun ComposeUiTest.consentPage(routes: Map<String, String>, writes: MutableList<String>, onBack: () -> Unit = {}): () -> AppHost? {
        var host: AppHost? = null
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val a = api(routes, writes)
                AppHost(s, { a }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { host = it }
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides null) { EnergyConsentPage(h.stores, read = false, onBack = onBack) }
            }
        }
        waitUntil(timeoutMillis = 5_000) { host != null }
        host?.stores?.energy?.openConsent()
        waitUntil(timeoutMillis = 5_000) { tagged(EnergyTags.AGREE) }
        return { host }
    }

    private val base = mapOf("/api/functions" to allOn, "/api/energy/consent" to consentNone, "POST /api/energy/consent" to consentDone, "PUT /api/energy/settings" to settings)

    @Test
    fun `Ik ga akkoord leads to the medication step and Weet ik niet sends null`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        consentPage(base + ("PUT /api/functions/energy" to withEnergy), writes)
        onNodeWithTag(EnergyTags.AGREE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(EnergyTags.MED_UNSURE) }
        assertTrue(has(words["energy.med.question"]), "the question is on screen")
        assertTrue(puts(writes, "PUT /api/functions/energy").isEmpty(), "nothing is switched before the answer: $writes")
        onNodeWithTag(EnergyTags.MED_UNSURE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(EnergyTags.NEXT) }
        assertEquals(listOf("""PUT /api/energy/settings {"heartRateMedication":null}"""), puts(writes, "PUT /api/energy/settings"))
        assertTrue(has(words["energy.med.unsure.note"]), "the note shows")
    }

    @Test
    fun `the step title and the consent labels are headings`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        consentPage(base + ("PUT /api/functions/energy" to withEnergy), writes)
        assertTrue(isHeading(words["energy.consent.title"]), "the consent title is a heading")
        for ((label, _) in EnergyText.consentParts) assertTrue(isHeading(words[label]), "$label is a heading")
        onNodeWithTag(EnergyTags.AGREE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(EnergyTags.MED_UNSURE) }
        assertTrue(isHeading(words["energy.med.question"]), "the medication question is a heading")
    }

    @Test
    fun `a refused switch after the medication answer keeps the page and shows the consent again`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        var backs = 0
        consentPage(base + ("PUT /api/functions/energy" to refused), writes) { backs++ }
        onNodeWithTag(EnergyTags.AGREE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(EnergyTags.MED_NO) }
        onNodeWithTag(EnergyTags.MED_NO, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { puts(writes, "PUT /api/functions/energy").isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { tagged(EnergyTags.AGREE) }
        waitForIdle()
        assertEquals(0, backs, "the page did not pop")
        assertTrue(tagged(EnergyTags.AGREE) && !tagged(EnergyTags.MED_NO), "the consent step is back")
    }

    @Test
    fun `Wis mijn energiegegevens shows Annuleren first and deletes nothing until the second step`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val a = api(mapOf("/api/functions" to withEnergy, "/api/energy/consent" to consentDone, "/api/energy/settings" to settings, "DELETE /api/energy" to "204 "), writes)
                AppHost(s, { a }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { host = it }
            }
            LaunchedEffect(h) { h.stores.functions.onForeground() }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(
                    LocalLang provides nl, LocalNativeNav provides null,
                    LocalNoGarmin provides remember(h) { NoGarminEnv(h.stores.functions, h.stores.manual) { _, _ -> } },
                ) { EnergySettingsPage(h.stores, { _, _ -> }, {}) }
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(EnergyTags.WIPE) }
        onNodeWithTag(EnergyTags.WIPE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(EnergyTags.WIPE_CANCEL) }
        assertTrue(tagTop(this, EnergyTags.WIPE_CANCEL) < tagTop(this, EnergyTags.WIPE_CONFIRM), "Annuleren comes first")
        assertTrue(puts(writes, "DELETE").isEmpty(), "the first step deletes nothing: $writes")
        onNodeWithTag(EnergyTags.WIPE_CANCEL, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(EnergyTags.WIPE) }
        assertTrue(puts(writes, "DELETE").isEmpty(), "Annuleren deletes nothing")
        onNodeWithTag(EnergyTags.WIPE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(EnergyTags.WIPE_CONFIRM) }
        onNodeWithTag(EnergyTags.WIPE_CONFIRM, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { puts(writes, "DELETE /api/energy").isNotEmpty() }
        assertEquals(1, puts(writes, "DELETE /api/energy").size)
    }

    @Test
    fun `the low energy push row in Instellingen Energie is a switch that saves the same stored value as Meldingen`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        val notify = read("notify-settings")
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val a = api(mapOf("/api/functions" to withEnergy, "/api/energy/consent" to consentDone, "/api/energy/settings" to settings, "/api/notifications/settings" to notify, "PUT /api/notifications/settings" to notify), writes)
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
        waitUntil(timeoutMillis = 10_000) { tagged(EnergyTags.PUSH) }
        // The switch is enabled once the stored settings are read.
        waitUntil(timeoutMillis = 10_000) { onNodeWithTag(EnergyTags.PUSH, useUnmergedTree = true).performClick(); puts(writes, "PUT /api/notifications/settings").isNotEmpty() }
        val before = ApiJson.decodeFromString(NotificationSettings.serializer(), notify).types.energyLow
        assertTrue(puts(writes, "PUT /api/notifications/settings").first().contains("\"energyLow\":${!before}"), "the stored value is switched: $writes")
    }

    @Test
    fun `Jouw grens is one adjustable node and a swipe up saves five more while the buttons have no node of their own`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val a = api(mapOf("/api/functions" to withEnergy, "/api/energy/consent" to consentDone, "/api/energy/settings" to settings, "PUT /api/energy/settings" to settings), writes)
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
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("Jouw grens")).fetchSemanticsNodes().isNotEmpty() }
        val node = onNode(hasContentDescription("Jouw grens")).fetchSemanticsNode().config
        assertEquals(25f, node.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.current)
        assertEquals(5f..60f, node.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.range)
        assertEquals(11, node.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.steps)
        // VoiceOver says the name and then the value: the value does not repeat the name (#83).
        assertEquals("25", node.getOrNull(SemanticsProperties.StateDescription))
        onNode(hasContentDescription("Lager")).assertDoesNotExist()
        onNode(hasContentDescription("Hoger")).assertDoesNotExist()
        onNode(hasContentDescription("Jouw grens")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(26f) }
        waitUntil(timeoutMillis = 10_000) { puts(writes, "PUT /api/energy/settings").isNotEmpty() }
        assertTrue(puts(writes, "PUT /api/energy/settings").last().contains("\"threshold\":30"), "one step is 5: $writes")
    }

    // ---- the first-login flow ----

    private fun ComposeUiTest.flow(routes: Map<String, String>, writes: MutableList<String>) {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val a = api(routes, writes)
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { a }, scope, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }) }
            val stores = host.stores
            LaunchedEffect(stores) { stores.onboarding.read() }
            val step by stores.onboarding.step.collectAsState()
            val show by stores.onboarding.show.collectAsState()
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    if (show) OnboardingStepScreen(stores, step)
                }
            }
        }
    }

    @Test
    fun `step 2 of the first login offers Energie and its switch opens the consent and saves nothing`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        flow(mapOf("/api/onboarding" to read("adr33-onboarding-functions"), "/api/functions" to allOn, "/api/energy/consent" to consentNone), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.SWITCH_PREFIX + "energy") }
        assertTrue(!tagged(OnboardingTags.ENERGY_START), "no start row while Energie is off")
        onNodeWithTag(OnboardingTags.SWITCH_PREFIX + "energy", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(EnergyTags.AGREE) }
        assertTrue(isHeading(words["energy.consent.title"]), "the consent step has its heading")
        assertTrue(puts(writes, "PUT /api/functions/energy").isEmpty(), "nothing is switched before the consent: $writes")
        onNodeWithTag(EnergyTags.LATER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(OnboardingTags.SWITCH_PREFIX + "energy") }
    }

    @Test
    fun `step 2 of the first login shows Begin de app met Energie once Energie is on`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        flow(mapOf("/api/onboarding" to read("adr33-onboarding-functions"), "/api/functions" to withEnergy), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.ENERGY_START) }
        assertTrue(has(words["fn.energy.start"]))
        onNodeWithTag(OnboardingTags.ENERGY_START, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { puts(writes, "PUT /api/display").isNotEmpty() }
        assertTrue(puts(writes, "PUT /api/display").single().contains("\"startScreen\":\"ENERGY\""), "$writes")
    }

    // ---- the width is known before the tabs ----

    @Test
    fun `a Week tab on a wide window with Energie on is not reset to Vandaag by the first composition`() = runDesktopComposeUiTest(1180, 820) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "week")))
            val a = api(mapOf("/api/functions" to withEnergy), mutableListOf())
            val host = AppHost(settings, { a }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            // Energie is already known when the tabs are first composed (a restored session): the compact list would have no Week.
            host.stores.functions.onForeground()
            val until = System.currentTimeMillis() + 10_000
            while (!host.stores.functions.active.value.energy && System.currentTimeMillis() < until) Thread.sleep(20)
            assertTrue(host.stores.functions.active.value.energy, "the functions answer arrived")
            setContent { App(settings, apiFor = { a }, host = host, darkOverride = false, todayDate = { "2026-12-01" }) }
            waitForIdle()
            val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
            val selected = onAllNodes(tabRole, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Selected) == true }
                ?.config?.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            assertEquals(nl.plan["nav.week"], selected, "Week stays selected")
        } finally {
            scope.cancel()
        }
    }
}
