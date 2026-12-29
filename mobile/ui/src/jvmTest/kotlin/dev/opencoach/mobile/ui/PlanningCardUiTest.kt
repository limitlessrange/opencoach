package dev.opencoach.mobile.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.planning
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0051 step 1, look (b): the question once on Vandaag, from the ADR's own contract fixtures. Sunday 2026-12-06 and Saturday 2026-12-05 are the
 * weekend; Tuesday 2026-12-01 is not. Older tests pin Tuesday, so none of them meets this card.
 */
@OptIn(ExperimentalTestApi::class)
class PlanningCardUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL
    private val w = nl.planning

    private val ask = read("adr51-functions-planning-ask")
    private val never = read("adr51-functions-planning-never")
    private val yes = read("adr51-functions-planning-yes")
    private val no = read("adr51-functions-planning-no")
    private val weekOff = read("adr51-functions-planning-week-off")
    private val older = kotlinx.serialization.json.JsonObject(kotlinx.serialization.json.Json.parseToJsonElement(ask).let { (it as kotlinx.serialization.json.JsonObject) - "planning" }).toString()

    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun puts(writes: List<String>, prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }
    private fun ComposeUiTest.selectedTab(): String? =
        onAllNodes(tabRole, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Selected) == true }
            ?.config?.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()

    private fun text(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: n.children.joinToString(" ") { text(it) }
    private fun ComposeUiTest.textOf(tag: String) = text(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())

    private class Run(val settings: AppSettings, val routes: MutableMap<String, String>, val writes: MutableList<String>)

    private fun ComposeUiTest.app(
        routes: MutableMap<String, String>,
        today: String = "2026-12-05",
        kept: String? = null,
        a11y: PlatformA11y? = null,
        status: String = "adr-t4-morning-healing",
    ): Run {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val writes = mutableListOf<String>()
        val prefs = mutableMapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")
        if (kept != null) prefs["planning.asked"] = kept
        val settings = AppSettings(InMemoryStore(prefs))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient(status, routes = routes, writes = writes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { today }, minuteOfDay = { 12 * 60 }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { today })
        }
        return Run(settings, routes, writes)
    }

    private fun ComposeUiTest.question() = waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
    private fun ComposeUiTest.settleAfterTap(line: String = TodayTags.PLANNING_LINE) = waitUntil(timeoutMillis = 10_000) { tagged(line) }

    // ---- when the card is drawn ----

    @Test
    fun `Saturday with an open question draws the card with its two buttons and the footnote`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf("/api/functions" to ask))
        question()
        assertTrue(tagged(TodayTags.PLANNING_NO))
        assertTrue(tagged(TodayTags.PLANNING_FOOT))
        assertEquals(w["planning.question"].replace(Regex("\\s+"), " "), textOf(TodayTags.PLANNING_QUESTION).replace(Regex("\\s+"), " "))
    }

    @Test
    fun `an open check-in does not hide the question`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf("/api/functions" to ask), status = "status")
        question()
        assertTrue(tagged(TodayTags.PLANNING))
    }

    @Test
    fun `a weekday draws no card even when the server asks`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf("/api/functions" to ask), today = "2026-12-01")
        waitForIdle()
        mainClock.advanceTimeBy(1500)
        waitForIdle()
        assertFalse(tagged(TodayTags.PLANNING))
    }

    @Test
    fun `no card when the server says it is answered or never asks`() = runDesktopComposeUiTest(393, 2600) {
        for (body in listOf(never, yes, no, weekOff, older)) {
            val routes = mutableMapOf("/api/functions" to body)
            runDesktopComposeUiTest(393, 2600) {
                app(routes)
                waitForIdle()
                mainClock.advanceTimeBy(1500)
                waitForIdle()
                assertFalse(tagged(TodayTags.PLANNING))
            }
        }
    }

    @Test
    fun `no card while there is no answer read today`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf("/api/functions" to "HANG"))
        waitForIdle()
        mainClock.advanceTimeBy(1500)
        waitForIdle()
        assertFalse(tagged(TodayTags.PLANNING))
    }

    // ---- the tap ----

    @Test
    fun `yes sends on true and shows the result line with the plan link and the undo`() = runDesktopComposeUiTest(393, 2600) {
        val run = app(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        settleAfterTap()
        assertEquals(listOf("""{"on":true}"""), puts(run.writes, "PUT /api/functions/planning ").map { it.substringAfter("planning ").trim() }.filter { it.startsWith("{") })
        assertTrue(tagged(TodayTags.PLANNING_NOW))
        assertTrue(tagged(TodayTags.PLANNING_NO).not())
    }

    @Test
    fun `the result line takes the focus after a yes and the question button gets it back after Wijzig`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to no))
        question()
        onNodeWithTag(TodayTags.PLANNING_NO, useUnmergedTree = true).performClick()
        settleAfterTap()
        waitUntil(timeoutMillis = 10_000) { onNodeWithTag(TodayTags.PLANNING_LINE, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true }
        mainClock.advanceTimeBy(600)
        onNodeWithTag(TodayTags.PLANNING_CHANGE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { onNodeWithTag(TodayTags.PLANNING_NO, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true }
    }

    @Test
    fun `no shows its line and a Wijzig that shows the question again without saving`() = runDesktopComposeUiTest(393, 2600) {
        val run = app(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to no))
        question()
        onNodeWithTag(TodayTags.PLANNING_NO, useUnmergedTree = true).performClick()
        settleAfterTap()
        assertTrue(tagged(TodayTags.PLANNING_CHANGE))
        val before = puts(run.writes, "PUT /api/functions/planning ").size
        mainClock.advanceTimeBy(600)
        onNodeWithTag(TodayTags.PLANNING_CHANGE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
        assertEquals(before, puts(run.writes, "PUT /api/functions/planning ").size)
    }

    @Test
    fun `a failed save puts the buttons back with the failed line and a retry`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "NETWORK"))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_FAILED) }
        assertTrue(tagged(TodayTags.PLANNING_YES) && tagged(TodayTags.PLANNING_NO))
        assertTrue(tagged(TodayTags.PLANNING_RETRY))
    }

    @Test
    fun `a double tap on yes does not reach the plan link, a later tap does`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        settleAfterTap(TodayTags.PLANNING_NOW)
        mainClock.autoAdvance = false
        onNodeWithTag(TodayTags.PLANNING_NOW, useUnmergedTree = true).performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(nl.dict.common.nav.today, selectedTab())
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(500)
        waitForIdle()
        onNodeWithTag(TodayTags.PLANNING_NOW, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { selectedTab() == nl.plan["nav.week"] }
    }

    // ---- the seen second (H8) and the re-send (H9) ----

    @Test
    fun `the asked day is sent after one second in view, once, with the Friday kept first`() = runDesktopComposeUiTest(393, 2600) {
        val run = app(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning/asked" to ask))
        question()
        waitUntil(timeoutMillis = 10_000) { puts(run.writes, "PUT /api/functions/planning/asked").isNotEmpty() }
        waitForIdle()
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        val sent = puts(run.writes, "PUT /api/functions/planning/asked")
        assertEquals(1, sent.size, sent.toString())
        assertTrue(sent.single().contains("2026-12-04"), sent.single())
        // kept in the app settings before it was sent (H8)
        assertEquals("2026-12-04", run.settings.keyValues.get("planning.asked"))
    }

    @Test
    fun `at AX5 in a short window the parts are still reported once they were scrolled into view`() = runDesktopComposeUiTest(393, 852) {
        val run = app(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning/asked" to ask), a11y = PlatformA11y.Ax5)
        question()
        waitForIdle()
        assertTrue(puts(run.writes, "PUT /api/functions/planning/asked").isEmpty())
        for (tag in listOf(TodayTags.PLANNING_QUESTION, TodayTags.PLANNING_YES, TodayTags.PLANNING_NO)) {
            onNodeWithTag(tag, useUnmergedTree = true).performScrollTo()
            waitForIdle()
            bringCompletelyIn(tag)
            mainClock.advanceTimeBy(1200)
            waitForIdle()
        }
        waitUntil(timeoutMillis = 10_000) { puts(run.writes, "PUT /api/functions/planning/asked").isNotEmpty() }
        assertEquals(1, puts(run.writes, "PUT /api/functions/planning/asked").size)
    }

    @Test
    fun `a kept earlier Friday is sent again once with no card`() = runDesktopComposeUiTest(393, 2600) {
        val run = app(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning/asked" to ask), kept = "2026-11-27")
        waitUntil(timeoutMillis = 10_000) { puts(run.writes, "PUT /api/functions/planning/asked").isNotEmpty() }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        val sent = puts(run.writes, "PUT /api/functions/planning/asked")
        assertEquals(1, sent.size, sent.toString())
        assertTrue(sent.single().contains("2026-11-27"), sent.single())
    }
}
