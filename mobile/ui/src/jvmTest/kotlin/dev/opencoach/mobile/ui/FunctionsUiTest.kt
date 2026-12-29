package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.CoachStatus
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.notify
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.text.FunctionsText
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.FunctionKey
import dev.opencoach.mobile.ui.screens.settings.FunctionsPage
import dev.opencoach.mobile.ui.screens.settings.FunctionsTags
import dev.opencoach.mobile.ui.screens.settings.NotificationsPage
import dev.opencoach.mobile.ui.screens.settings.NotifyTags
import dev.opencoach.mobile.ui.screens.settings.OptInPage
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0033 O4 (design D93): the tab bar with 3, 4 and 5 tabs, a tab that goes, a door to a function that is off, Instellingen › Functies
 * (a switch saves, a failed save gives it back, the Garmin answer and its 409), Meldingen without its `hidden` rows, the consent card
 * composed from `coachSends`, and Vandaag with parts off. The ADR's contract fixtures, copied verbatim.
 */
@OptIn(ExperimentalTestApi::class)
class FunctionsUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL
    private val w = nl.onboarding

    private val off = read("adr33-functions-off") // week off, food off, weight on
    private val found = read("adr33-functions-found") // week on, food off (FOUND 12), weight off
    private val none = read("adr33-functions-none")
    private val pending = read("adr33-functions-pending")

    @Composable
    private fun Host(routes: Map<String, String>, writes: MutableList<String> = mutableListOf(), opened: MutableList<Pair<String, String>> = mutableListOf(), content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(s, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        val env = remember(host) { NoGarminEnv(host.stores.functions, host.stores.manual) { r, a -> opened += r to a } }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalNoGarmin provides env) { content(host) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // ---- the tab bar ----

    private fun ComposeUiTest.app(routes: Map<String, String>, initialTab: String = "today", opener: ((String) -> Unit) -> Unit = {}) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to initialTab)))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-12-01" }, doors = opener)
        }
    }

    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun ComposeUiTest.tabs(): List<String> =
        onAllNodes(tabRole, useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }

    private fun ComposeUiTest.selectedTab(): String? =
        onAllNodes(tabRole, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Selected) == true }
            ?.config?.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()

    private val vandaag = nl.dict.common.nav.today
    private val coach = nl.plan["chat.title"]
    private val eten = nl.food["food.title"]
    private val week = nl.plan["nav.week"]
    private val verloop = nl.dict.common.nav.days

    private fun ComposeUiTest.waitForTabs(expected: List<String>) {
        waitUntil(timeoutMillis = 10_000) { tabs() == expected }
        assertEquals(expected, tabs())
    }

    @Test
    fun `all on shows five tabs in the fixed order`() = runDesktopComposeUiTest(393, 852) {
        app(emptyMap())
        waitForTabs(listOf(vandaag, coach, eten, week, verloop))
    }

    @Test
    fun `Eten off shows four tabs`() = runDesktopComposeUiTest(393, 852) {
        app(mapOf("/api/functions" to found))
        waitForTabs(listOf(vandaag, coach, week, verloop))
    }

    @Test
    fun `Eten and Week off show three tabs and no placeholder`() = runDesktopComposeUiTest(393, 852) {
        app(mapOf("/api/functions" to off))
        waitForTabs(listOf(vandaag, coach, verloop))
        assertEquals(3, tabs().size, "no greyed or empty item stands in for a tab that is off")
    }

    @Test
    fun `a failed read of the switches keeps all five tabs`() = runDesktopComposeUiTest(393, 852) {
        app(mapOf("/api/functions" to "500 {\"code\":\"BOOM\"}"))
        waitUntil(timeoutMillis = 10_000) { tabs().size == 5 }
        waitForIdle()
        assertEquals(listOf(vandaag, coach, eten, week, verloop), tabs())
    }

    @Test
    fun `a tab whose function is off is never the selected one`() = runDesktopComposeUiTest(393, 852) {
        app(mapOf("/api/functions" to off), initialTab = "food")
        waitForTabs(listOf(vandaag, coach, verloop))
        waitUntil(timeoutMillis = 10_000) { selectedTab() == vandaag }
        assertEquals(vandaag, selectedTab())
    }

    @Test
    fun `a door to a function that is off opens Vandaag and no page`() = runDesktopComposeUiTest(393, 852) {
        var open: (String) -> Unit = {}
        // Eten and Gewicht are off here: `weight` is a pushed page (not a tab), so only the door's own guard keeps it from opening.
        app(mapOf("/api/functions" to found), initialTab = "days", opener = { open = it })
        waitForTabs(listOf(vandaag, coach, week, verloop))
        waitUntil(timeoutMillis = 10_000) { selectedTab() == verloop }
        runOnUiThread { open("weight") }
        waitUntil(timeoutMillis = 10_000) { selectedTab() == vandaag }
        waitForIdle()
        assertEquals(vandaag, selectedTab())
        assertFalse(has(nl.plan["weight.title"]), "no Gewicht page")
        runOnUiThread { open("food-target") }
        waitForIdle()
        assertFalse(has(nl.food["target.title"]), "no Dagdoel page")
        assertEquals(vandaag, selectedTab())
    }

    // ---- Vandaag with parts off ----

    @Test
    fun `Vandaag with Eten and Weekplan off has no Gepland row and the weight readout takes the row`() = runDesktopComposeUiTest(393, 2600) {
        app(mapOf("/api/functions" to off))
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.WEIGHT) }
        waitForIdle()
        assertFalse(tagged(TodayTags.FOOD), "no Eten readout")
        assertFalse(tagged(TodayTags.PLAN), "no Gepland row")
        assertFalse(has(nl.plan["today.planned"]))
        val weight = onNodeWithTag(TodayTags.WEIGHT, useUnmergedTree = true).fetchSemanticsNode().size.width
        // 393 wide minus the gutters is about 350: a half row (a pair with Eten) would be under 175.
        assertTrue(weight > 300, "the one readout takes the full row ($weight px)")
    }

    @Test
    fun `Vandaag with everything on has the Eten and Gewicht readouts and the Gepland row`() = runDesktopComposeUiTest(393, 2600) {
        app(emptyMap())
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.FOOD) && tagged(TodayTags.WEIGHT) }
        assertTrue(tagged(TodayTags.PLAN), "the Gepland row")
    }

    @Test
    fun `Vandaag with Eten and Gewicht off has neither readout and keeps the Gepland row`() = runDesktopComposeUiTest(393, 2600) {
        app(mapOf("/api/functions" to found))
        waitUntil(timeoutMillis = 10_000) { tabs().size == 4 && tagged(TodayTags.PLAN) }
        waitForIdle()
        assertFalse(tagged(TodayTags.WEIGHT), "Gewicht is off")
        assertFalse(tagged(TodayTags.FOOD), "Eten is off")
        assertTrue(tagged(TodayTags.PLAN), "Weekplan is on")
    }

    // ---- Instellingen › Functies ----

    private fun ComposeUiTest.page(routes: Map<String, String>, writes: MutableList<String> = mutableListOf(), opened: MutableList<Pair<String, String>> = mutableListOf()) {
        setContent { Host(routes, writes, opened) { h -> FunctionsPage(h.stores, { p, a -> opened += p to a }, {}) } }
    }

    private fun toggle(tag: String, test: ComposeUiTest): ToggleableState? =
        test.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().let { n ->
            fun find(node: androidx.compose.ui.semantics.SemanticsNode): ToggleableState? =
                node.config.getOrNull(SemanticsProperties.ToggleableState) ?: node.children.firstNotNullOfOrNull { find(it) }
            find(n)
        }

    @Test
    fun `the page lists three switches with their price lines and the coach row`() = runDesktopComposeUiTest(393, 1400) {
        page(mapOf("/api/functions" to found))
        waitUntil(timeoutMillis = 10_000) { has(w["fn.settings.lede"]) }
        assertTrue(has(w["fn.week.on"]))
        assertTrue(has(w["fn.food.off"]), "off states its price")
        assertTrue(has("We zien nu 12 dagen met eten"), "the FOUND reason of Eten")
        assertTrue(has("We zien nog geen gewicht in je Garmin."))
        assertTrue(has(w["fn.settings.notify"]))
        assertTrue(tagged(FunctionsTags.COACH))
        assertEquals(ToggleableState.On, toggle(FunctionsTags.ROW_PREFIX + "week", this))
        assertEquals(ToggleableState.Off, toggle(FunctionsTags.ROW_PREFIX + "food", this))
    }

    @Test
    fun `a tap on a switch sends its value and says what happened`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/functions" to none, "PUT /api/functions/week" to off), writes)
        waitUntil(timeoutMillis = 10_000) { has(w["fn.settings.lede"]) }
        onNodeWithTag(FunctionsTags.ROW_PREFIX + "week", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { has(w["fn.done.week.off"]) }
        assertTrue(synchronized(writes) { writes.any { it == "PUT /api/functions/week {\"on\":false}" } }, writes.toString())
        assertEquals(ToggleableState.Off, toggle(FunctionsTags.ROW_PREFIX + "week", this))
    }

    private fun failedSwitch(failure: String) = runDesktopComposeUiTest(393, 1400) {
        page(mapOf("/api/functions" to none, "PUT /api/functions/week" to failure))
        waitUntil(timeoutMillis = 10_000) { has(w["fn.settings.lede"]) }
        onNodeWithTag(FunctionsTags.ROW_PREFIX + "week", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { has(w["fn.saveFailed"]) }
        assertTrue(has(w["fn.retry"]), "Opnieuw under the row")
        assertEquals(ToggleableState.On, toggle(FunctionsTags.ROW_PREFIX + "week", this), "the switch is back")
        assertFalse(has(w["fn.done.week.off"]))
    }

    @Test
    fun `a switch that fails with a 500 comes back with Niet opgeslagen and Opnieuw`() = failedSwitch("500 {\"code\":\"BOOM\"}")

    @Test
    fun `a switch that fails on the network comes back with Niet opgeslagen and Opnieuw`() = failedSwitch("NETWORK")

    @Test
    fun `Opnieuw asks for the same switch again`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        val routes = mutableMapOf("/api/functions" to none, "PUT /api/functions/week" to "500 {\"code\":\"BOOM\"}")
        page(routes, writes)
        waitUntil(timeoutMillis = 10_000) { has(w["fn.settings.lede"]) }
        onNodeWithTag(FunctionsTags.ROW_PREFIX + "week", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { has(w["fn.retry"]) }
        routes["PUT /api/functions/week"] = off
        onNodeWithText(w["fn.retry"], useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { has(w["fn.done.week.off"]) }
        assertEquals(2, synchronized(writes) { writes.count { it.startsWith("PUT /api/functions/week") } })
    }

    @Test
    fun `the coach row opens the coach page`() = runDesktopComposeUiTest(393, 1400) {
        val opened = mutableListOf<Pair<String, String>>()
        page(mapOf("/api/functions" to none), opened = opened)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.COACH) }
        onNodeWithTag(FunctionsTags.COACH, useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(listOf("coach" to ""), opened)
    }

    @Test
    fun `the startdoel door shows with Eten on and no Garmin and not with Eten off`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to none))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.BODY_DOOR) }
        assertTrue(has(w["fn.bodyData"]))
    }

    @Test
    fun `the startdoel door is gone while Eten is off`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to none.replace("\"food\" : {\n    \"on\" : true", "\"food\" : {\n    \"on\" : false")))
        waitUntil(timeoutMillis = 10_000) { has(w["fn.settings.lede"]) }
        waitForIdle()
        assertFalse(tagged(FunctionsTags.BODY_DOOR))
    }

    @Test
    fun `a connected person has no Garmin block`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to off))
        waitUntil(timeoutMillis = 10_000) { has(w["fn.settings.lede"]) }
        assertFalse(has(w["fn.noGarmin"]))
        assertFalse(tagged(FunctionsTags.GARMIN_DOOR))
    }

    @Test
    fun `a person without a Garmin sees the line and the door and no answer button`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to none))
        waitUntil(timeoutMillis = 10_000) { has(w["fn.noGarmin"]) }
        assertTrue(tagged(FunctionsTags.GARMIN_DOOR))
        assertFalse(tagged(FunctionsTags.GARMIN_ANSWER))
    }

    @Test
    fun `a person who has not connected yet can answer Ik heb geen Garmin and the block turns into the NONE block`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/functions" to pending, "PUT /api/functions/garmin" to none), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.GARMIN_ANSWER) }
        assertTrue(has(w["fn.why.NO_KEY"]))
        onNodeWithTag(FunctionsTags.GARMIN_ANSWER, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { has(w["fn.noGarmin"]) }
        assertTrue(synchronized(writes) { writes.any { it == "PUT /api/functions/garmin {\"answer\":\"NO\"}" } }, writes.toString())
        assertFalse(tagged(FunctionsTags.GARMIN_ANSWER), "the button goes with the answer")
    }

    @Test
    fun `a 409 on the Garmin answer says a key is stored`() = runDesktopComposeUiTest(393, 1800) {
        page(mapOf("/api/functions" to pending, "PUT /api/functions/garmin" to "409 {\"code\":\"GARMIN_CONNECTED\"}"))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.GARMIN_ANSWER) }
        onNodeWithTag(FunctionsTags.GARMIN_ANSWER, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { has(w["fn.error.GARMIN_CONNECTED"]) }
    }

    @Test
    fun `a failed read says Dit kon niet geladen worden with Opnieuw`() = runDesktopComposeUiTest(393, 800) {
        page(mapOf("/api/functions" to "500 {\"code\":\"BOOM\"}"))
        waitUntil(timeoutMillis = 10_000) { has(nl.plan["settings.loadError"]) }
    }

    // ---- Meldingen ----

    private fun ComposeUiTest.notifications(settings: String) =
        setContent { Host(mapOf("/api/notifications/settings" to settings)) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }

    @Test
    fun `Meldingen hides the rows its hidden list names and keeps the others`() = runDesktopComposeUiTest(393, 3000) {
        notifications(read("adr33-notifications-hidden"))
        waitUntil(timeoutMillis = 10_000) { tagged(NotifyTags.TYPE_PREFIX + "T1") }
        waitForIdle()
        assertFalse(tagged(NotifyTags.WEIGH_ROW), "weighIn is hidden")
        assertFalse(tagged(NotifyTags.TYPE_PREFIX + "T5"), "week is hidden")
        assertTrue(tagged(NotifyTags.TYPE_PREFIX + "T3") && tagged(NotifyTags.TYPE_PREFIX + "T4"))
        // E52: one paragraph under Soorten for the function kinds; the key kinds are shown here, so no second paragraph.
        assertEquals(listOf(w["fn.notify.hidden"]), hiddenNotes())
        assertTrue(tagged(NotifyTags.HIDDEN_NOTE_PREFIX + 0) && !tagged(NotifyTags.HIDDEN_NOTE_PREFIX + 1))
    }

    private fun ComposeUiTest.hiddenNotes(): List<String> =
        (0..1).filter { tagged(NotifyTags.HIDDEN_NOTE_PREFIX + it) }.map { i ->
            fun text(n: androidx.compose.ui.semantics.SemanticsNode): String =
                n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: n.children.joinToString("") { text(it) }
            text(onNodeWithTag(NotifyTags.HIDDEN_NOTE_PREFIX + i, useUnmergedTree = true).fetchSemanticsNode())
        }

    @Test
    fun `Meldingen with nothing hidden shows all six rows and no paragraph`() = runDesktopComposeUiTest(393, 3000) {
        // the fixture hides `dayCheck` too since ADR 0035 section 11 (it carries `dayCheckAt`): nothing hidden also shows that row, directly under T6
        val none = read("adr33-notifications-hidden").replace("\"hidden\" : [ \"weighIn\", \"week\", \"energyLow\", \"dayCheck\" ]", "\"hidden\" : [ ]")
        assertTrue(none.contains("\"hidden\" : [ ]"), "the replace found the fixture's list")
        notifications(none)
        waitUntil(timeoutMillis = 10_000) { tagged(NotifyTags.WEIGH_ROW) }
        assertTrue(tagged(NotifyTags.TYPE_PREFIX + "T5"))
        assertTrue(tagged(NotifyTags.TYPE_PREFIX + "T6"), "the low-energy row is there while Energie is on")
        assertTrue(tagged(NotifyTags.TYPE_PREFIX + "T7"), "the evening reminder row is there with dayCheckAt and nothing hidden")
        assertFalse(tagged(NotifyTags.HIDDEN_NOTE_PREFIX + 0), "no hidden paragraph")
        assertFalse(has(w["fn.notify.hidden"]))
        assertTrue(has(nl.notify["notify.details.sub"]), "the Details line names both kinds")
    }

    // E52 / B8 / A14: no key hides the workout and garmin kinds: their paragraph is the Garmin one.
    @Test
    fun `Meldingen without a key says where the Garmin kinds come back`() = runDesktopComposeUiTest(393, 3000) {
        notifications(read("adr33-notifications-hidden-none"))
        waitUntil(timeoutMillis = 10_000) { tagged(NotifyTags.TYPE_PREFIX + "T3") }
        waitForIdle()
        assertFalse(tagged(NotifyTags.TYPE_PREFIX + "T1") || tagged(NotifyTags.TYPE_PREFIX + "T4"))
        assertEquals(listOf(w["fn.notify.hidden.garmin"]), hiddenNotes())
        // Only Je week is left of the two kinds the Details line names.
        assertTrue(has(FunctionsText.notifyDetails(listOf("workout", "garmin"), nl) ?: "x"))
        assertTrue(tagged(NotifyTags.DETAILS))
    }

    @Test
    fun `Meldingen with both detail kinds hidden draws no Details toggle`() = runDesktopComposeUiTest(393, 3000) {
        val both = read("adr33-notifications-hidden").replace("\"hidden\" : [ \"weighIn\", \"week\", \"energyLow\", \"dayCheck\" ]", "\"hidden\" : [ \"workout\", \"week\", \"garmin\", \"energyLow\", \"dayCheck\" ]")
        assertTrue(both.contains("\"garmin\", \"energyLow\", \"dayCheck\" ]"), "the replace found the fixture's list")
        notifications(both)
        waitUntil(timeoutMillis = 10_000) { tagged(NotifyTags.TYPE_PREFIX + "T3") }
        waitForIdle()
        assertFalse(tagged(NotifyTags.DETAILS), "the toggle would change nothing")
        assertEquals(listOf(w["fn.notify.hidden"], w["fn.notify.hidden.garmin"]), hiddenNotes())
    }

    // B8: a hidden kind keeps its stored value in the PUT, and `hidden` is never sent.
    @Test
    fun `a save on Meldingen carries the stored values of hidden kinds and no hidden list`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        // The hidden kinds are stored ON here (weighIn and week): a client that sent false for what it does not show would turn them off.
        val stored = read("adr33-notifications-hidden").replace("\"weighIn\" : false", "\"weighIn\" : true").replace("\"week\" : false", "\"week\" : true")
        assertTrue(stored.contains("\"weighIn\" : true") && stored.contains("\"week\" : true"))
        setContent { Host(mapOf("/api/notifications/settings" to stored, "PUT /api/notifications/settings" to stored), writes) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(NotifyTags.TYPE_PREFIX + "T3") }
        onNodeWithTag(NotifyTags.TYPE_PREFIX + "T3", useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith("PUT /api/notifications/settings") } } }
        val body = synchronized(writes) { writes.first { it.startsWith("PUT /api/notifications/settings") } }
        assertTrue(body.contains("\"weighIn\":true") && body.contains("\"week\":true"), body)
        assertTrue(body.contains("\"workout\":true") && body.contains("\"garmin\":true"), body)
        assertFalse(body.contains("hidden"), body)
    }

    // ---- the consent card ----

    private fun ComposeUiTest.consent(view: String?) = setContent {
        Host(if (view == null) emptyMap() else mapOf("/api/functions" to view)) { h ->
            LaunchedEffectOnce { h.stores.functions.view.reload() }
            OptInPage(CoachStatus(provider = "gemini", providerName = "Gemini", available = true), {}, {})
        }
    }

    @Composable
    private fun LaunchedEffectOnce(block: suspend () -> Unit) = androidx.compose.runtime.LaunchedEffect(Unit) { block() }

    @Test
    fun `the card with two functions off names them under Staat uit`() = runDesktopComposeUiTest(393, 1600) {
        consent(off)
        waitUntil(timeoutMillis = 10_000) { has(w["optin.offLabel"]) }
        assertTrue(has("Weekplan en Eten: die gaan niet mee zolang ze uit staan."))
        assertFalse(has("je recepten"), "Eten is off: no recipes in the list")
        assertFalse(has("je vrije tijden"), "Weekplan is off: no free times in the list")
        assertTrue(has(w["optin.offNoPlan"]), "Weekplan off: the last line no longer promises a week plan")
        assertFalse(has("maken we je week"))
    }

    @Test
    fun `the card with one function off reads in the singular`() = runDesktopComposeUiTest(393, 1600) {
        consent(found.replace("\"weight\" : {\n    \"on\" : false", "\"weight\" : {\n    \"on\" : true").replace("\"coachOff\" : [ \"FOOD\", \"WEIGHT\" ]", "\"coachOff\" : [ \"FOOD\" ]"))
        waitUntil(timeoutMillis = 10_000) { has(w["optin.offLabel"]) }
        assertTrue(has("Eten: gaat niet mee zolang het uit staat."))
        assertTrue(has("maken we je week"), "Weekplan on: the original last line")
    }

    @Test
    fun `the card with everything on has no Staat uit line and the full list`() = runDesktopComposeUiTest(393, 1600) {
        consent(null)
        waitUntil(timeoutMillis = 10_000) { has(nl.plan["optin.sendsLabel"]) }
        waitForIdle()
        assertFalse(has(w["optin.offLabel"]))
        assertTrue(has(nl.plan["optin.sends"]))
        assertTrue(has(nl.plan["optin.off"]))
    }

    // E50 / B6: with Weekplan off the card's lead no longer promises a week plan.
    @Test
    fun `the card with Weekplan off reads the NoPlan lead`() = runDesktopComposeUiTest(393, 1600) {
        consent(off)
        waitUntil(timeoutMillis = 10_000) { has(w["optin.offLabel"]) }
        assertTrue(has(w["optin.leadNoPlan"].replace("{provider}", "Gemini")))
        assertFalse(has("Om je week te plannen"), "no week plan in the lead")
    }

    // ADR 0033 section 12.5 (2026-12-24, #188): the empty chat names only parts that are on.
    private fun ComposeUiTest.emptyChat(functions: String, intakeDone: Boolean) {
        val profile = read("plan-profile").replace(Regex("\"intakeDone\"\\s*:\\s*\\w+"), "\"intakeDone\": $intakeDone")
        val routes = mapOf("/api/functions" to functions, "/api/coach/messages" to """{"messages":[],"hasMore":false}""", "/api/coach/profile" to profile)
        setContent {
            Host(routes) { h ->
                androidx.compose.runtime.LaunchedEffect(h) { h.stores.functions.onForeground() }
                dev.opencoach.mobile.ui.screens.plan.CoachChatScreen(h.stores.chat, h.stores.plan, h.stores.coach, onBack = null, onOpenSettings = {})
            }
        }
    }

    @Test
    fun `the empty chat with Weekplan and Eten off asks about your training or your weight`() = runDesktopComposeUiTest(393, 1200) {
        emptyChat(off, intakeDone = true)
        waitUntil(timeoutMillis = 10_000) { has(w["chat.empty.noWeek"]) }
        assertFalse(has("je week"), "Weekplan is off")
    }

    @Test
    fun `the empty chat before the intake with Weekplan and Eten off names the goals alone`() = runDesktopComposeUiTest(393, 1200) {
        emptyChat(off, intakeDone = false)
        waitUntil(timeoutMillis = 10_000) { has(w["chat.intro.body.goals"]) }
        assertFalse(has("wat je eet") || has("vaste trainingen"), "both are off")
    }

    @Test
    fun `the empty chat with everything on keeps its sentence`() = runDesktopComposeUiTest(393, 1200) {
        emptyChat(read("adr33-functions-all-on"), intakeDone = true)
        waitUntil(timeoutMillis = 10_000) { has(nl.plan["chat.empty"]) }
    }

    // E60 / A6: a code this app does not know never leaves the card under-disclosing: the full ADR 0021 list shows.
    @Test
    fun `an unknown coachSends code shows the full optin sends`() = runDesktopComposeUiTest(393, 1800) {
        consent(read("adr33-functions-all-on").replace("\"CHAT\" ]", "\"CHAT\", \"SOMETHING_NEW\" ]"))
        waitUntil(timeoutMillis = 10_000) { has(nl.plan["optin.sendsLabel"]) }
        waitForIdle()
        assertTrue(has(nl.plan["optin.sends"]), "the full list")
    }
}
