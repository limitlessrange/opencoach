package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsNotFocused
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.ui.screens.energy.BatteryCard
import dev.opencoach.mobile.ui.theme.GcTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.energy.BatteryTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0035 (BT5) in Compose: the check's flow over the real stores. One tap sends one key; the stored answer moves on without a request; a failed
 * save stays; a refused date closes the flow and the card says so; the page behind is hidden from VoiceOver; focus goes to the progress line on each
 * screen and to the card heading after the flow closes. The mock answers are the ADR 0035 contract fixtures (the date error is the 400 fixture with
 * its `field` set to `date`, as the ADR describes it).
 */
@OptIn(ExperimentalTestApi::class)
class EnergyBatteryUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val w = Lang.NL.batteries
    private val allOn = read("adr33-functions-all-on")
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val withEnergy = allOn.replace(energyOff, energyOn)
    private val putLine = "PUT /api/energy/batteries/2026-12-07"
    private val dateRefused = "400 " + read("adr35-battery-put-invalid").replace("\"item\"", "\"date\"")

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String, merged: Boolean = false) = onAllNodesWithTag(tag, useUnmergedTree = !merged).fetchSemanticsNodes().isNotEmpty()
    private fun puts(writes: List<String>) = synchronized(writes) { writes.filter { it.startsWith("PUT /api/energy/batteries") } }
    private fun ComposeUiTest.spoken(): String =
        onNodeWithTag(BatteryTags.PROGRESS, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

    private var appHost: AppHost? = null

    private fun ComposeUiTest.app(extra: Map<String, String>, writes: MutableList<String>, day: String = "adr35-battery-day-partial", ready: String = BatteryTags.VERB) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "energy")))
        val routes = mapOf("/api/functions" to withEnergy, "/api/energy/day" to read(day), "/api/energy/categories" to read("adr34-energy-categories")) + extra
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-07" }, minuteOfDay = { 12 * 60 }).also { appHost = it } }
            App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-12-07" })
        }
        waitUntil(timeoutMillis = 10_000) { tagged(ready) }
    }

    private fun ComposeUiTest.topOfFirstAnswer() = onNodeWithTag(BatteryTags.answer(0), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top

    /** Screens 3, 2 and 1 of the partial day (3, 2 and 3 lines at large text): the first answer sits at the same place on each (design review M1). */
    private fun ComposeUiTest.answersStayPut() {
        open()
        val at = topOfFirstAnswer()
        repeat(2) {
            val before = spoken()
            onNodeWithTag(BatteryTags.BACK, useUnmergedTree = true).performClick()
            waitUntil(timeoutMillis = 5_000) { spoken() != before }
            waitForIdle()
            assertEquals(at, topOfFirstAnswer(), "the answers did not move: ${spoken()}")
        }
    }

    @Test
    fun `the answers stay in place from screen to screen at the default size`() = runDesktopComposeUiTest(393, 1800) {
        app(emptyMap(), mutableListOf())
        answersStayPut()
    }

    @Test
    fun `the answers stay in place from screen to screen under Grote letters`() = runDesktopComposeUiTest(393, 2400) {
        app(mapOf("/api/display" to """{"largeText":true,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""), mutableListOf())
        answersStayPut()
    }

    /** The failure block, the saved cue and an answer on its way never move the answers (design re-review M1, N9). */
    private fun ComposeUiTest.answersStayPutAcrossStates() {
        open()
        val store = checkNotNull(appHost).stores.energyDay
        val fresh = topOfFirstAnswer()
        store.forSnapshotFlowState(failed = 3)
        waitUntil(timeoutMillis = 5_000) { tagged(BatteryTags.FAIL) }
        waitForIdle()
        assertTrue(tagged(BatteryTags.RETRY), "the failure block has Opnieuw")
        assertEquals(fresh, topOfFirstAnswer(), "failed: the answers did not move")
        store.forSnapshotFlowState(saved = true)
        waitUntil(timeoutMillis = 5_000) { !tagged(BatteryTags.FAIL) }
        waitForIdle()
        assertEquals(fresh, topOfFirstAnswer(), "saved: the answers did not move")
        store.forSnapshotFlowState(busy = 3)
        waitForIdle()
        assertEquals(fresh, topOfFirstAnswer(), "on its way: the answers did not move")
        store.forSnapshotFlowState()
        waitForIdle()
        assertFalse(tagged(BatteryTags.FAIL) || tagged(BatteryTags.RETRY), "the hidden failure block is not in the tree")
        assertEquals(fresh, topOfFirstAnswer(), "fresh again: the answers did not move")
    }

    /** Retro 032 addendum (M4): what is invisible has no semantics. Fresh: the hint is announced, the failure words are not; failed: the other way round. */
    @Test
    fun `the hint and the failure block are never both in the semantics tree`() = runDesktopComposeUiTest(393, 1800) {
        app(emptyMap(), mutableListOf())
        open()
        fun words(t: String) = onAllNodes(hasText(t), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        val hint = w["battery.step.hint"]
        val store = checkNotNull(appHost).stores.energyDay
        assertTrue(words(hint), "fresh: the hint is announced")
        assertFalse(words("Niet opgeslagen.") || words("Opnieuw"), "fresh: the hidden failure words are not announced")
        store.forSnapshotFlowState(failed = 3)
        waitUntil(timeoutMillis = 5_000) { tagged(BatteryTags.FAIL) }
        waitForIdle()
        assertTrue(words("Niet opgeslagen.") && words("Opnieuw"), "failed: the failure words are announced")
        assertFalse(words(hint), "failed: the hidden hint is not announced")
    }

    // B11 design review S1: the hint sits at the bottom of its slot, next to the answers it explains (not 66 pt above them)
    @Test
    fun `the hint sits right above the answers`() = runDesktopComposeUiTest(393, 1800) {
        app(emptyMap(), mutableListOf())
        open()
        val hint = onNodeWithTag(BatteryTags.HINT, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val gap = topOfFirstAnswer() - hint.bottom
        assertTrue(gap in 0f..16f, "the hint ends $gap px above the first answer")
    }

    @Test
    fun `the answers stay in place on a failed saved and pending screen at the default size`() = runDesktopComposeUiTest(393, 1800) {
        app(emptyMap(), mutableListOf())
        answersStayPutAcrossStates()
    }

    @Test
    fun `the answers stay in place on a failed saved and pending screen under Grote letters`() = runDesktopComposeUiTest(393, 2400) {
        app(mapOf("/api/display" to """{"largeText":true,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""), mutableListOf())
        answersStayPutAcrossStates()
    }

    @Test
    fun `while a request runs the answers and the verbs say disabled and the tapped one is not drawn as stored`() = runDesktopComposeUiTest(393, 1800) {
        app(emptyMap(), mutableListOf())
        open()
        // back to a screen with a stored answer (screen 2: answer 2), then an answer on its way
        onNodeWithTag(BatteryTags.BACK, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { spoken().contains(w.fill("battery.step.progress", "n" to "2", "total" to "10")) }
        checkNotNull(appHost).stores.energyDay.forSnapshotFlowState(busy = 3)
        waitForIdle()
        fun disabled(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) != null
        assertTrue((0..4).all { disabled(BatteryTags.answer(it)) }, "every answer is disabled while the request runs")
        assertTrue(disabled(BatteryTags.BACK) && disabled(BatteryTags.NEXT), "so are Vorige and Volgende")
        assertFalse(disabled(BatteryTags.CLOSE), "Sluiten stays active")
        fun selected(i: Int) = onNodeWithTag(BatteryTags.answer(i), useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected)
        assertEquals(true, selected(2), "the stored answer is the selected one")
        assertEquals(false, selected(3), "the one on its way is not")
    }

    /** The card on its own, to compose it again as the shell does when the Energie tab or the page behind it comes back. */
    private fun ComposeUiTest.cardOnly(day: String, show: MutableState<Boolean>): EnergyDayStore {
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/energy/day" to read(day))))
        var store: EnergyDayStore? = null
        setContent {
            val scope = rememberCoroutineScope()
            val s = remember { EnergyDayStore(scope, api, null, false).also { store = it; it.load() } }
            val d = s.day.collectAsState().value
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { if (show.value && d != null) BatteryCard(s, d, false) }
            }
        }
        waitUntil(timeoutMillis = 5_000) { store != null }
        return checkNotNull(store)
    }

    @Test
    fun `a card made after the flow closed does not take focus on its heading`() = runDesktopComposeUiTest(393, 1800) {
        val show = mutableStateOf(true)
        val store = cardOnly("adr35-battery-day-partial", show)
        waitUntil(timeoutMillis = 5_000) { tagged(BatteryTags.HEADING) }
        store.openFlow(2)
        store.closeFlow()
        waitForIdle()
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsFocused()
        // the shell makes a new card (the Energie tab again, back from the patterns page, a rotation): it must not grab focus
        show.value = false
        waitForIdle()
        show.value = true
        waitUntil(timeoutMillis = 5_000) { tagged(BatteryTags.HEADING) }
        waitForIdle()
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsNotFocused()
    }

    // B8: a refused date whose re-read has no `batteries` (an old day): the card keeps its heading and says why, with the old answer and no verb
    @Test
    fun `after a refused date a day without batteries keeps the heading and the line`() = runDesktopComposeUiTest(393, 1800) {
        val show = mutableStateOf(true)
        val store = cardOnly("adr35-battery-day-old-check", show)
        waitUntil(timeoutMillis = 5_000) { tagged(BatteryTags.OLD) }
        assertFalse(tagged(BatteryTags.OLD_LINE), "alone in the card the old block has no hairline")
        assertFalse(tagged(BatteryTags.HEADING), "an old day alone has no heading")
        store.forSnapshotDateError()
        waitUntil(timeoutMillis = 5_000) { tagged(BatteryTags.ALERT) }
        assertTrue(tagged(BatteryTags.OLD_LINE), "#185.2: a hairline above the old block, under the heading and the line")
        assertTrue(tagged(BatteryTags.HEADING), "the heading stays")
        assertTrue(tagged(BatteryTags.OLD), "so does the old answer")
        assertFalse(tagged(BatteryTags.VERB), "no verb")
    }

    private fun ComposeUiTest.open() {
        onNodeWithTag(BatteryTags.VERB, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(BatteryTags.FLOW) }
        waitForIdle()
    }

    @Test
    fun `Verder opens on the first open screen and hides the page behind it`() = runDesktopComposeUiTest(393, 1800) {
        app(emptyMap(), mutableListOf())
        assertTrue(tagged(BatteryTags.CARD, merged = true), "the card is there before the flow")
        open()
        assertTrue(spoken().contains(w.fill("battery.step.progress", "n" to "3", "total" to "10")), "the partial day opens on screen 3: ${spoken()}")
        assertFalse(tagged(BatteryTags.CARD, merged = true), "the card is hidden from VoiceOver behind the flow")
        assertFalse(tagged(BatteryTags.VERB, merged = true), "so is the button that opened it")
        assertTrue(tagged(BatteryTags.CLOSE, merged = true), "the flow's own controls stay")
        onNodeWithTag(BatteryTags.PROGRESS, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `a tap sends only that key and moves on with the saved cue`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        app(mapOf(putLine to read("adr35-battery-put-200")), writes)
        open()
        onNodeWithTag(BatteryTags.answer(2), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { spoken().contains(w["battery.step.saved"]) }
        assertEquals(listOf("""$putLine {"answers":{"BODY_PAIN":2}}"""), puts(writes))
        assertTrue(spoken().contains(w.fill("battery.step.progress", "n" to "4", "total" to "10")), "moved to screen 4: ${spoken()}")
        onNodeWithTag(BatteryTags.PROGRESS, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `tapping the stored answer moves on without a request`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        app(emptyMap(), writes)
        open()
        // screen 3 has no answer: go back to screen 2 (answer 2 stored)
        onNodeWithTag(BatteryTags.BACK, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { spoken().contains(w.fill("battery.step.progress", "n" to "2", "total" to "10")) }
        onNodeWithTag(BatteryTags.answer(2), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { spoken().contains(w.fill("battery.step.progress", "n" to "3", "total" to "10")) }
        assertTrue(spoken().contains(w["battery.step.saved"]), "it still says it is saved")
        assertEquals(emptyList(), puts(writes), "the stored answer sends nothing")
    }

    @Test
    fun `a failed save keeps the screen and Opnieuw sends it again`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        app(mapOf(putLine to """500 {"title":"x"}"""), writes)
        open()
        onNodeWithTag(BatteryTags.answer(1), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(BatteryTags.FAIL) }
        assertTrue(spoken().contains(w.fill("battery.step.progress", "n" to "3", "total" to "10")), "still on screen 3")
        onNodeWithTag(BatteryTags.RETRY, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { puts(writes).size == 2 }
        assertEquals(puts(writes).first(), puts(writes).last(), "the same answer is sent again")
    }

    @Test
    fun `a refused date closes the flow and the card says so`() = runDesktopComposeUiTest(393, 1800) {
        app(mapOf(putLine to dateRefused), mutableListOf())
        open()
        onNodeWithTag(BatteryTags.answer(1), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { !tagged(BatteryTags.FLOW) }
        waitUntil(timeoutMillis = 5_000) { tagged(BatteryTags.ALERT) }
        assertFalse(tagged(BatteryTags.VERB), "no verb on a day that can no longer be changed")
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `Sluiten puts focus on the card heading and shows the page again`() = runDesktopComposeUiTest(393, 1800) {
        app(emptyMap(), mutableListOf())
        open()
        onNodeWithTag(BatteryTags.CLOSE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { !tagged(BatteryTags.FLOW) }
        waitForIdle()
        assertTrue(tagged(BatteryTags.CARD, merged = true), "the card is back for VoiceOver")
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsFocused()
    }

    /** Owner 2026-12-07: "Afspraken lezen" did nothing; the consent steps live on a settings page, which the button must open. */
    @Test
    fun `Afspraken lezen on a day without consent opens the consent page with Ik ga akkoord`() = runDesktopComposeUiTest(393, 1800) {
        app(mapOf("/api/energy/consent" to read("adr35-energy-consent-none")), mutableListOf(), day = "adr34-energy-day-consent-missing", ready = dev.opencoach.mobile.ui.screens.energy.DayTags.CONSENT_READ)
        onNodeWithTag(dev.opencoach.mobile.ui.screens.energy.DayTags.CONSENT_READ, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(dev.opencoach.mobile.ui.screens.settings.EnergyTags.AGREE) }
    }

    @Test
    fun `Afspraken lezen on the patterns page without consent opens the consent page with Ik ga akkoord`() = runDesktopComposeUiTest(393, 1800) {
        val patterns = dev.opencoach.mobile.ui.screens.energy.PatternsTags.CONSENT
        app(
            mapOf("/api/energy/consent" to read("adr35-energy-consent-none"), "/api/energy/patterns" to read("adr34-energy-patterns-consent-missing")),
            mutableListOf(), ready = dev.opencoach.mobile.ui.screens.energy.DayTags.PATTERNS_DOOR,
        )
        onNodeWithTag(dev.opencoach.mobile.ui.screens.energy.DayTags.PATTERNS_DOOR, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(patterns) }
        onNodeWithTag(patterns, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(dev.opencoach.mobile.ui.screens.settings.EnergyTags.AGREE) }
    }
}
