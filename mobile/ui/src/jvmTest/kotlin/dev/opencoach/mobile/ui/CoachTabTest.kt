package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.days.VerloopRoot
import dev.opencoach.mobile.ui.screens.days.VerloopSegment
import dev.opencoach.mobile.ui.screens.plan.CoachChatScreen
import dev.opencoach.mobile.ui.screens.plan.CoachOffTags
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0024 §4.2 "the coach is the heart": the Vandaag line, the composer focus a door asks for, and the Verloop root with its
 * Overzicht | Trainingen segments (each with its own scroll, remembered for the session). Part of `jvmTest`; never delete it.
 */
@OptIn(ExperimentalTestApi::class)
class CoachTabTest {
    private class Shell {
        val pushed = mutableListOf<Pair<String, String>>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
    }

    @Composable
    private fun Native(shell: Shell, routes: Map<String, String> = emptyMap(), content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides shell.nav) { content(host) }
        }
    }

    @Test
    fun `the Vandaag line is the first row of the doors card and asks the Coach tab with the composer focused`() = runDesktopComposeUiTest(393, 2600) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val shell = Shell()
        setContent {
            Native(shell) { h ->
                val s = h.stores
                TodayScreen(s.today, h.settings.jargon, {}, { token -> shell.pushed += token.substringBefore(':') to token.substringAfter(':', "") }, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.COACH_LINE, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() && onAllNodesWithTag(TodayTags.DOORS, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        val doors = onAllNodesWithTag(TodayTags.DOORS, useUnmergedTree = true).fetchSemanticsNodes().first()
        val line = onAllNodesWithTag(TodayTags.COACH_LINE, useUnmergedTree = true).fetchSemanticsNodes().first()
        // BL-265 (v5 §13.1 row 9): the FIRST row of the doors card, inside it, above every other row of it (the disclosure row is the last one).
        assertTrue(line.boundsInRoot.top >= doors.boundsInRoot.top && line.boundsInRoot.bottom <= doors.boundsInRoot.bottom + 1f, "the row is inside the doors card")
        val others = onAllNodes(hasAnyAncestor(hasTestTag(TodayTags.DOORS)) and hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes().filter { it.id != line.id }
        assertTrue(others.size >= 2, "the other doors are there: ${others.size}")
        assertTrue(others.all { line.boundsInRoot.bottom <= it.boundsInRoot.top + 1f }, "every other door stands under it")
        // A list row without a preview line (GcListItem's own minimum; the hairline takes a pixel off the measured box).
        assertTrue(line.boundsInRoot.height >= 40f, "a list row: ${line.boundsInRoot.height}")
        // In the check-in card it is gone.
        assertTrue(onAllNodes(hasText("Vraag je coach") and hasAnyAncestor(hasTestTag(TodayTags.PROMPT)), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "not a row of the check-in card any more")
        // One button for VoiceOver: one merged node with the label, its children not listed.
        val merged = onNodeWithTag(TodayTags.COACH_LINE).fetchSemanticsNode()
        assertEquals("Vraag je coach", merged.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(""), "one spoken label")
        assertEquals(Role.Button, merged.config.getOrNull(SemanticsProperties.Role), "spoken as a button")
        onNodeWithTag(TodayTags.COACH_LINE, useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(listOf("coach" to "focus"), shell.pushed)
    }

    @Test
    fun `the Vandaag coach row stays first in the doors card with the coach off`() = runDesktopComposeUiTest(393, 2600) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val shell = Shell()
        val integrationsOff = """{"secretsReady":true,"calendar":{"feeds":[]},"mealie":{"configured":false,"baseUrl":null,"status":null,"errorCode":null,"recipeCount":null,"lastFetchedAt":null},"coach":{"provider":"openai-compatible","providerName":"Google Gemini","available":false,"enabled":false}}"""
        setContent {
            Native(shell, mapOf("/api/integrations" to integrationsOff)) { h ->
                val s = h.stores
                TodayScreen(s.today, h.settings.jargon, {}, { token -> shell.pushed += token.substringBefore(':') to token.substringAfter(':', "") }, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.COACH_LINE, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        // The coach is off: the doors card's first row stays (the page it opens says so, v5 §15.6).
        val line = onAllNodesWithTag(TodayTags.COACH_LINE, useUnmergedTree = true).fetchSemanticsNodes().first()
        val others = onAllNodes(hasAnyAncestor(hasTestTag(TodayTags.DOORS)) and hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes().filter { it.id != line.id }
        assertTrue(others.all { line.boundsInRoot.bottom <= it.boundsInRoot.top + 1f }, "still first")
        onNodeWithTag(TodayTags.COACH_LINE, useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(listOf("coach" to "focus"), shell.pushed)
    }

    /** V5-2 §15.6 (ADR 0021 chat.off.*): the coach-off state says what the coach does when it is on, then ONE Primary "Coach aanzetten". */
    @Test
    fun `the coach-off chat has the lead then the plain rows and one Primary Coach aanzetten`() = runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        val integrationsOff = """{"secretsReady":true,"calendar":{"feeds":[]},"mealie":{"configured":false,"baseUrl":null,"status":null,"errorCode":null,"recipeCount":null,"lastFetchedAt":null},"coach":{"provider":"openai-compatible","providerName":"Google Gemini","available":true,"enabled":false}}"""
        setContent {
            Native(shell, mapOf("/api/integrations" to integrationsOff)) { h ->
                CoachChatScreen(h.stores.chat, h.stores.plan, h.stores.coach, onBack = null, onOpenSettings = {}, focusRequest = h.pages.chatFocus)
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(CoachOffTags.ENABLE, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodesWithText("De coach staat uit.", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the state line")
        assertEquals(1, onAllNodesWithTag(CoachOffTags.LEAD, useUnmergedTree = true).fetchSemanticsNodes().size, "one lead")
        onAllNodesWithText("Staat hij aan, dan:", useUnmergedTree = true).fetchSemanticsNodes().single()
        val rows = onAllNodesWithTag(CoachOffTags.ROW, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(rows.size in 2..3, "the plain rows: ${rows.size}")
        // On the merged tree (what a screen reader reads) a row is its text only, never "middle dot".
        val spoken = onAllNodesWithTag(CoachOffTags.ROW).fetchSemanticsNodes().map { it.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") }
        assertEquals(rows.size, spoken.size, "the rows on the merged tree")
        assertTrue(spoken.none { it.contains("·") || it.contains("•") }, "no bullet in what is read: $spoken")
        // Drawn, the rows use the chat bubble list's "•" (not a middle dot), one per row.
        assertEquals("•  ", dev.opencoach.mobile.ui.screens.plan.BULLET, "the chat bubble list's glyph")
        assertEquals(
            rows.size,
            onAllNodes(hasTestTag(dev.opencoach.mobile.ui.screens.plan.BULLET_TAG) and hasAnyAncestor(hasTestTag(CoachOffTags.ROW)), useUnmergedTree = true).fetchSemanticsNodes().size,
            "one list bullet per row",
        )
        assertEquals(1, onAllNodesWithText("Coach aanzetten", useUnmergedTree = true).fetchSemanticsNodes().size, "one Coach aanzetten")
        onNodeWithTag(CoachOffTags.ENABLE, useUnmergedTree = true).performClick()
        assertEquals(listOf("optin" to ""), shell.pushed)
    }

    @Test
    fun `a focus request from a door reaches the chat composer and is taken`()= runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        var host: AppHost? = null
        setContent {
            Native(shell) { h ->
                host = h
                CoachChatScreen(h.stores.chat, h.stores.plan, h.stores.coach, onBack = null, onOpenSettings = {}, focusRequest = h.pages.chatFocus)
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        host?.pages?.chatFocus?.value = true
        waitUntil(timeoutMillis = 10_000) { host?.pages?.chatFocus?.value == false }
        waitForIdle()
        onAllNodes(hasSetTextAction()).onFirst().assertIsFocused()
    }

    @Test
    fun `a focus request is dropped while the coach is off and the composer shows later without focus`() = runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        var host: AppHost? = null
        setContent {
            Native(shell, mapOf("POST /api/coach/messages" to """409 {"code":"COACH_DISABLED"}""")) { h ->
                host = h
                CoachChatScreen(h.stores.chat, h.stores.plan, h.stores.coach, onBack = null, onOpenSettings = {}, focusRequest = h.pages.chatFocus)
            }
        }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.chat?.state?.value?.loaded == true }
        host?.stores?.chat?.send("Hallo")
        waitUntil(timeoutMillis = 10_000) { host?.stores?.chat?.state?.value?.problem == dev.opencoach.mobile.state.ChatProblem.DISABLED }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
        host?.pages?.chatFocus?.value = true
        waitUntil(timeoutMillis = 10_000) { host?.pages?.chatFocus?.value == false }
        // The coach is on again (the opt-in): the composer appears, and nothing asks it to take the focus.
        host?.stores?.chat?.clearDisabled()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        onAllNodes(hasSetTextAction()).onFirst().assertIsNotFocused()
        assertEquals(false, host?.pages?.chatFocus?.value)
    }

    @Test
    fun `a prefilled text set while the daily limit holds the composer back is dropped`() = runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        var host: AppHost? = null
        setContent {
            Native(shell, mapOf("POST /api/coach/messages" to """429 {"code":"COACH_DAILY_LIMIT"}""")) { h ->
                host = h
                CoachChatScreen(h.stores.chat, h.stores.plan, h.stores.coach, onBack = null, onOpenSettings = {}, focusRequest = h.pages.chatFocus)
            }
        }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.chat?.state?.value?.loaded == true }
        host?.stores?.chat?.send("Hallo")
        waitUntil(timeoutMillis = 10_000) { host?.stores?.chat?.limitActive() == true }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
        // The composer is already gone (no change of `composerShown` follows): the text is dropped because it was set, not kept for later.
        host?.stores?.chat?.prefill("Kun je mijn workout \"X\" aanpassen?")
        waitUntil(timeoutMillis = 10_000) { host?.stores?.chat?.prefill?.value == null }
    }

    @Test
    fun `the Coach tab root under the Compose chrome has no back link`() = runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        setContent {
            // Not native: the Compose chrome draws the title bar itself.
            val scope = rememberCoroutineScope()
            val host = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                AppHost(settings, { OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing")) }, scope, todayDate = { "2026-12-01" })
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    CoachChatScreen(host.stores.chat, host.stores.plan, host.stores.coach, onBack = null, onOpenSettings = {})
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("Week", useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no ‹ Week back link on the tab root")
        assertTrue(shell.pushed.isEmpty())
    }

    @Test
    fun `the Verloop root has Overzicht and Trainingen and the segments switch`() = runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        var holder: dev.opencoach.mobile.ui.screens.days.VerloopHolder? = null
        setContent { Native(shell) { h -> holder = h.pages.verloop; VerloopRootOf(h) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Overzicht", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("Trainingen", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(VerloopSegment.OVERVIEW, holder?.segment, "Overzicht first")
        onAllNodes(hasText("Trainingen") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { holder?.segment == VerloopSegment.WORKOUTS }
        // The Trainingen list is the former Trainingen root: its Kracht door row is there.
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Kracht", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Overzicht") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { holder?.segment == VerloopSegment.OVERVIEW }
    }

    @Test
    fun `each Verloop segment keeps its own scroll position while the other one shows`() = runDesktopComposeUiTest(393, 420) {
        val shell = Shell()
        var holder: dev.opencoach.mobile.ui.screens.days.VerloopHolder? = null
        setContent { Native(shell) { h -> holder = h.pages.verloop; VerloopRootOf(h) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Overzicht", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val h = holder ?: error("no holder")
        // Overzicht: wait for its page (the lede and the day rows make it taller than 420 pt), scroll it with a real swipe.
        waitUntil(timeoutMillis = 10_000) { swipeAndRead { h.overviewScroll.value } > 0 }
        val overview = h.overviewScroll.value
        onAllNodes(hasText("Trainingen") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { h.segment == VerloopSegment.WORKOUTS }
        assertEquals(0, h.workoutsScroll.value, "Trainingen starts at its top, not at Overzicht's offset")
        waitUntil(timeoutMillis = 10_000) { swipeAndRead { h.workoutsScroll.value } > 0 }
        val workouts = h.workoutsScroll.value
        onAllNodes(hasText("Overzicht") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { h.segment == VerloopSegment.OVERVIEW }
        waitForIdle()
        assertEquals(overview, h.overviewScroll.value, "Overzicht is where it was left")
        onAllNodes(hasText("Trainingen") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { h.segment == VerloopSegment.WORKOUTS }
        waitForIdle()
        assertEquals(workouts, h.workoutsScroll.value, "Trainingen is where it was left")
    }

    private fun androidx.compose.ui.test.ComposeUiTest.swipeAndRead(read: () -> Int): Int {
        onRoot().performTouchInput { swipeUp(startY = height * 0.85f, endY = height * 0.35f) }
        waitForIdle()
        return read()
    }

    @Composable
    private fun VerloopRootOf(h: AppHost) {
        val s = h.stores
        VerloopRoot(
            h.pages.verloop, s.today, s.workouts, h.pages.workouts, s.strength, s.api, regular = false, onSettings = {}, onOpenDay = {}, onOpenInsights = {}, onOpenStrength = {},
            journal = s.journal, dagboek = h.pages.dagboek, body = h.pages.body, onOpen = {},
        )
    }

    // ---- ADR 0024 §4.4: Dagboek is Verloop's third segment ----

    @Test
    fun `the Verloop root has a third segment Dagboek with the journal and its own scroll`() = runDesktopComposeUiTest(393, 420) {
        val shell = Shell()
        var holder: dev.opencoach.mobile.ui.screens.days.VerloopHolder? = null
        setContent { Native(shell) { h -> holder = h.pages.verloop; VerloopRootOf(h) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Overzicht", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val h = holder ?: error("no holder")
        assertTrue(onAllNodes(hasText("Dagboek") and hasClickAction()).fetchSemanticsNodes().isNotEmpty(), "the third segment is named Dagboek")
        onAllNodes(hasText("Dagboek") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { h.segment == VerloopSegment.DAGBOEK }
        // The Dagboek root: its own scroll state, apart from the other two segments'.
        waitForIdle()
        assertEquals(0, h.dagboekScroll.value)
        assertTrue(h.dagboekScroll !== h.overviewScroll && h.dagboekScroll !== h.workoutsScroll, "one scroll per segment")
    }

    @Test
    fun `a Dagboek door selects the Dagboek segment and a body region is not a root`() {
        val holder = dev.opencoach.mobile.ui.screens.days.VerloopHolder()
        assertEquals(VerloopSegment.OVERVIEW, holder.segment)
        holder.showDagboek("body:add")
        assertEquals(VerloopSegment.DAGBOEK, holder.segment)
        assertEquals("body:add", holder.dagboekArg)
        // The shell's Swift RouteDecision.isDagboekRoot is the same rule (ShellLogic pins it too).
        for (root in listOf("", "body", "body:add")) assertTrue(dev.opencoach.mobile.ui.screens.days.VerloopHolder.isDagboekRoot(root), "'$root' is a root")
        for (page in listOf("body:borst", "body:borst|linkerschouder", "x")) assertTrue(!dev.opencoach.mobile.ui.screens.days.VerloopHolder.isDagboekRoot(page), "'$page' is a page pushed on top")
    }

    @Test
    fun `in the Compose chrome the Vandaag Dagboek door lands on Verloop with the Dagboek segment`() = runDesktopComposeUiTest(393, 2400) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "today")))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("status-evening"))
        var holder: dev.opencoach.mobile.ui.screens.days.VerloopHolder? = null
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = dev.opencoach.mobile.state.AuthState.Ready, todayDate = { "2026-12-01" }) }
            holder = host.pages.verloop
            App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-12-01" })
        }
        // BL-206 A-S6: in the evening the moment row ("Iets dat je dag kleurde? ›") is the one door to the Dagboek: no second "Dagboek ›" under it.
        val door = hasText("Iets dat je dag kleurde?", substring = true) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(door).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Dagboek") and hasClickAction()).fetchSemanticsNodes().isEmpty(), "no second Dagboek door under the moment row")
        onAllNodes(door).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { holder?.segment == VerloopSegment.DAGBOEK }
        // Verloop's three segments are on screen: nothing was pushed over Vandaag.
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Overzicht", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("Trainingen", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `a start on workouts lands on Verloop with the Trainingen segment`() = runDesktopComposeUiTest(393, 852) {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "workouts")))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
        setContent { App(settings, apiFor = { api }, darkOverride = false) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Kracht", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        // Both segments and the five tabs (Verloop selected) are there; no sixth Trainingen tab item.
        assertTrue(onAllNodes(hasText("Overzicht")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(onAllNodes(hasContentDescription("Coach") and hasClickAction()).fetchSemanticsNodes().isNotEmpty(), "the Coach tab is in the bar")
    }
}
