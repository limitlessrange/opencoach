package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.requestFocus
import dev.opencoach.mobile.ui.screens.energy.PageScroll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.text.SmallAct
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.screens.energy.BatteryCard
import dev.opencoach.mobile.ui.screens.energy.BatteryTags
import dev.opencoach.mobile.ui.screens.energy.SmallTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Something small at a very low score in Compose (ADR 0035 section 12.12; sign-off `something-small-signoff.md`): its place in the card, what the row says,
 * nothing drawn where nothing is offered, and the scroll after the person's own tap (a phone-sized window, the page scrolls, the tab bar covers its end).
 * The answers are the ADR contract fixtures (`adr35-battery-exercise-*`).
 */
@OptIn(ExperimentalTestApi::class)
class SmallBlockUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val w = Lang.NL.batteries
    private val putLine = "PUT /api/energy/exercise/2026-12-07"

    private fun SemanticsNodeInteractionsProvider.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun SemanticsNodeInteractionsProvider.bottom(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom
    private fun ComposeUiTest.spoken(tag: String) = onNodeWithTag(tag, useUnmergedTree = false).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
    private fun ComposeUiTest.ownText(tag: String) = onNodeWithTag(tag, useUnmergedTree = false).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
    private fun ComposeUiTest.disabled(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) != null
    private fun ComposeUiTest.state(tag: String) = onNodeWithTag(tag, useUnmergedTree = false).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription).orEmpty()

    private class Rig(
        val store: EnergyDayStore, val writes: MutableList<String>, val scroll: androidx.compose.foundation.ScrollState, val density: FloatArray,
        val routes: MutableMap<String, String>,
        /** What the page tells the card: a sheet of the page is open; the page is on show; something else on the page holds focus. */
        val sheet: MutableState<Boolean>, val show: MutableState<Boolean>, val pageFocus: MutableState<Boolean>,
    )

    /** The `batteries` object of a day fixture: the answer of a write that leaves the server in that day's state. */
    private fun batteriesOf(day: String) = Json.parseToJsonElement(read(day)).jsonObject.getValue("batteries").toString()

    /**
     * The card over a real store; [above] dp of page stand above it in a scrolling column, and the tab bar's clearance ([bar] dp) is what the page tells the card (the page's scroll
     * and box are the ones of the screen: [PageScroll]). [visible]: the store's page is on show.
     */
    private fun ComposeUiTest.card(
        day: String = "adr35-battery-exercise-offered",
        answer: String = "adr35-battery-exercise-put-200",
        status: Int = 200,
        poll: Boolean = true,
        ax5: Boolean = false,
        above: Int = 0,
        bar: Int = 0,
        visible: Boolean = true,
        gates: Map<String, CompletableDeferred<Unit>> = emptyMap(),
    ): Rig {
        val writes = mutableListOf<String>()
        val put = if (status == 200) read(answer) else "$status {}"
        val routes = mutableMapOf("/api/energy/day" to read(day), putLine to put)
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes, gates = gates))
        var store: EnergyDayStore? = null
        var scroll: androidx.compose.foundation.ScrollState? = null
        val density = FloatArray(1)
        val sheet = mutableStateOf(false)
        val show = mutableStateOf(true)
        val pageFocus = mutableStateOf(false)
        setContent {
            val scope = rememberCoroutineScope()
            val s = remember { EnergyDayStore(scope, api, null, poll).also { store = it; it.load(); if (visible) it.setVisible(true) } }
            val d = s.day.collectAsState().value
            val sc = rememberScrollState().also { scroll = it }
            var viewport by remember { mutableStateOf<LayoutCoordinates?>(null) }
            val barPx = with(LocalDensity.current) { bar.dp.toPx() }
            val page = remember(sc) { PageScroll(sc, { viewport }, { barPx }) }
            density[0] = LocalDensity.current.density
            GcTheme(regular = false, darkOverride = false, a11yOverride = if (ax5) PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalBottomClearance provides bar.dp) {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { viewport = it }) {
                        Column(Modifier.verticalScroll(sc)) {
                            if (above > 0) Spacer(Modifier.height(above.dp))
                            if (d != null) BatteryCard(s, d, !poll, openMeldingen = { }, pageSheetOpen = { sheet.value }, pageHasFocus = { pageFocus.value }, onShow = { show.value }, page = page)
                            // the rest of the page, so that the card can scroll up to wherever the test wants it
                            if (above > 0) Spacer(Modifier.height(1200.dp))
                        }
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.CARD) }
        return Rig(checkNotNull(store), writes, checkNotNull(scroll), density, routes, sheet, show, pageFocus)
    }

    private fun Rig.puts() = synchronized(writes) { writes.filter { it.startsWith("PUT /api/energy/exercise") } }

    // ---- its place and what is drawn ----

    private fun ComposeUiTest.place(ax5: Boolean) {
        card(ax5 = ax5)
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.BLOCK) }
        assertTrue(top(SmallTags.BLOCK) >= bottom(BatteryTags.ROWS) - 1f, "under the rows")
        assertTrue(bottom(SmallTags.BLOCK) <= top(BatteryTags.VERB) + 1f, "above the card's verb")
        assertTrue(top(SmallTags.RULE) <= top(SmallTags.LEAD), "a hairline opens it")
        assertTrue(top(SmallTags.RULE_END) >= bottom(SmallTags.ROW), "a hairline closes it")
    }

    @Test
    fun `the block stands between the rows and the verb at the default size`() = runDesktopComposeUiTest(393, 2400) { place(false) }

    @Test
    fun `the block stands between the rows and the verb at AX5`() = runDesktopComposeUiTest(393, 7000) { place(true) }

    @Test
    fun `Gisteren has no block even when its day carries the field`() = runDesktopComposeUiTest(393, 2400) {
        card(poll = false)
        waitForIdle()
        assertFalse(has(SmallTags.BLOCK))
        assertTrue(has(BatteryTags.CARD))
    }

    @Test
    fun `a day without the field has no block`() = runDesktopComposeUiTest(393, 2400) {
        card(day = "adr35-battery-day-complete")
        waitForIdle()
        assertFalse(has(SmallTags.BLOCK), "an older server looks as before")
    }

    @Test
    fun `a partial card has no block`() = runDesktopComposeUiTest(393, 2400) {
        card(day = "adr35-battery-ask-partial")
        waitForIdle()
        assertFalse(has(SmallTags.BLOCK))
    }

    // ---- the row ----

    @Test
    fun `the row is one button that says its title and time and whether it is open and its text says nothing`() = runDesktopComposeUiTest(393, 2400) {
        val r = card()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.ROW) }
        val title = w["battery.small.BODY.1.title"]
        val time = w["battery.small.BODY.1.time"]
        assertEquals("$title, $time", spoken(SmallTags.ROW))
        assertEquals("", ownText(SmallTags.ROW))
        assertEquals(Lang.NL.redesign["disclosure.collapsed"], state(SmallTags.ROW))
        assertFalse(has(SmallTags.BODY))
        onNodeWithTag(SmallTags.ROW, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.BODY) }
        assertEquals(Lang.NL.redesign["disclosure.expanded"], state(SmallTags.ROW))
        waitUntil(timeoutMillis = 5_000) { r.puts().isNotEmpty() }
        assertEquals(1, r.puts().size, "one silent write")
        assertTrue(r.puts().single().contains("\"state\":\"OPENED\""), r.puts().single())
    }

    @Test
    fun `a failed opening says nothing and the row stays open`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(status = 500)
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.ROW) }
        onNodeWithTag(SmallTags.ROW, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { r.puts().isNotEmpty() }
        waitForIdle()
        assertTrue(has(SmallTags.BODY), "stays open")
        assertFalse(has(SmallTags.FAIL), "and says nothing")
    }

    @Test
    fun `a failed Niet nu says Niet opgeslagen and keeps the row`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(status = 500)
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.NOT_NOW) }
        assertEquals("${w["battery.small.notNow"]}, ${w["battery.small.BODY.1.title"]}, ${w["battery.small.BODY.1.time"]}", spoken(SmallTags.NOT_NOW))
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.FAIL) }
        assertTrue(has(SmallTags.ROW), "the row stays")
        assertTrue(r.puts().single().contains("NOT_NOW"))
    }

    // ---- scrolling (ADR 0035 12.12) ----

    /** Brings the row to [rowTop] px under the window's top by scrolling the page, so the block's end is near the bottom edge. */
    private fun ComposeUiTest.rowAt(r: Rig, rowTop: Float, window: Float = 852f) {
        // a node off screen reports clipped bounds (retro 079): scroll in steps until the row is in the window, then place it
        waitUntil(timeoutMillis = 5_000) { r.scroll.maxValue > 0 }
        var to = 0
        while (!(has(SmallTags.ROW) && top(SmallTags.ROW) in 10f..(window - 100f)) && to < r.scroll.maxValue) {
            to += 100
            runOnIdle { kotlinx.coroutines.runBlocking { r.scroll.scrollTo(to) } }
            waitForIdle()
        }
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.ROW) && top(SmallTags.ROW) > 10f }
        val delta = top(SmallTags.ROW) - rowTop
        runOnIdle { kotlinx.coroutines.runBlocking { r.scroll.scrollTo((r.scroll.value + delta).toInt()) } }
        waitForIdle()
    }

    private fun ComposeUiTest.barTop(r: Rig, window: Int, bar: Int) = window - bar * r.density[0]

    @Test
    fun `the person's own tap that opens the row brings the end of the block above the tab bar and not the row's top off the screen`() = runDesktopComposeUiTest(393, 852) {
        val r = card(above = 600, bar = 90)
        rowAt(r, 640f)
        val before = r.scroll.value
        assertTrue(bottom(SmallTags.BLOCK) <= barTop(r, 852, 90) + 10f, "before: the closed block ends about at the bar")
        onNodeWithTag(SmallTags.ROW, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.BODY) }
        waitUntil(timeoutMillis = 5_000) { bottom(SmallTags.BLOCK) <= barTop(r, 852, 90) + 1f }
        assertTrue(r.scroll.value > before, "the page scrolled")
        assertTrue(top(SmallTags.ROW) >= 0f, "the row's own top is on the screen")
        assertTrue(top(SmallTags.ROW) < 852f, "and above the window's end")
    }

    @Test
    fun `the failure line of the person's own tap is brought above the tab bar`() = runDesktopComposeUiTest(393, 852) {
        val r = card(above = 700, bar = 90, status = 500)
        rowAt(r, 600f)
        val before = r.scroll.value
        assertTrue(bottom(SmallTags.BLOCK) <= barTop(r, 852, 90), "before: the block ends above the bar")
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.FAIL) }
        waitUntil(timeoutMillis = 5_000) { bottom(SmallTags.BLOCK) <= barTop(r, 852, 90) + 1f }
        assertTrue(r.scroll.value > before, "the page scrolled")
    }

    @Test
    fun `a block that appears by a read and not by a tap scrolls nothing`() = runDesktopComposeUiTest(393, 852) {
        val r = card(day = "adr35-battery-day-complete", above = 600, bar = 90)
        waitUntil(timeoutMillis = 5_000) { r.scroll.maxValue > 0 }
        runOnIdle { kotlinx.coroutines.runBlocking { r.scroll.scrollTo(300) } }
        waitForIdle()
        val before = r.scroll.value
        assertFalse(has(SmallTags.BLOCK))
        r.routes["/api/energy/day"] = read("adr35-battery-exercise-offered")
        r.store.load()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.BLOCK) }
        waitForIdle()
        assertEquals(before, r.scroll.value)
    }

    @Test
    fun `an open row stays open and the page stays through a read that brings OPENED`() = runDesktopComposeUiTest(393, 852) {
        val r = card(above = 600, bar = 90)
        rowAt(r, 560f)
        onNodeWithTag(SmallTags.ROW, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.BODY) }
        waitUntil(timeoutMillis = 5_000) { r.puts().isNotEmpty() }
        waitForIdle()
        val before = r.scroll.value
        r.routes["/api/energy/day"] = read("adr35-battery-exercise-opened")
        r.store.load()
        waitForIdle()
        assertTrue(has(SmallTags.BODY), "the row stays open")
        assertEquals(before, r.scroll.value, "and the page does not move")
    }

    @Test
    fun `at AX5 the opened block is taller than the window and lines up by its top`() = runDesktopComposeUiTest(393, 560) {
        val r = card(above = 600, bar = 90, ax5 = true)
        rowAt(r, 300f, window = 560f)
        val before = r.scroll.value
        onNodeWithTag(SmallTags.ROW, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.BODY) }
        waitForIdle()
        assertTrue(r.scroll.value > before, "the page scrolled")
        assertTrue(bottom(SmallTags.BLOCK) - top(SmallTags.ROW) > 560f - 90f * r.density[0],"the block is taller than the part above the bar")
        assertTrue(top(SmallTags.ROW) in 0f..2f, "the row's own top stands at the window's top: ${top(SmallTags.ROW)}")
    }

    // ---- no scroll while quiet, and no motion (ADR 0035 12.12 Scrolling) ----

    /** The tap that opens the row while [quiet] holds, then [after]; the page must not have moved, not even once the quiet is over. */
    private fun ComposeUiTest.noScrollWhile(quiet: (Rig) -> Unit, after: (Rig) -> Unit = {}, ended: (Rig) -> Unit) {
        val r = card(above = 600, bar = 90)
        rowAt(r, 640f)
        val before = r.scroll.value
        quiet(r)
        mainClock.autoAdvance = false
        onNodeWithTag(SmallTags.ROW, useUnmergedTree = true).performClick()
        after(r)
        mainClock.autoAdvance = true
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.BODY) || r.store.checkFlow.value != null }
        waitForIdle()
        assertEquals(before, r.scroll.value, "nothing scrolled while it was quiet")
        ended(r)
        waitForIdle()
        assertEquals(before, r.scroll.value, "and nothing after it ended: the wish is dropped")
    }

    @Test
    fun `an opening tap under an open page sheet scrolls nothing then or later`() = runDesktopComposeUiTest(393, 852) {
        noScrollWhile({ it.sheet.value = true }) { it.sheet.value = false }
    }

    @Test
    fun `an opening tap while the page is not on show scrolls nothing then or later`() = runDesktopComposeUiTest(393, 852) {
        noScrollWhile({ it.show.value = false }) { it.show.value = true }
    }

    @Test
    fun `an opening tap under the open check scrolls nothing then or later`() = runDesktopComposeUiTest(393, 852) {
        noScrollWhile({ }, after = { runOnUiThread { it.store.openFlow(0) } }) { runOnUiThread { it.store.closeFlow() } }
    }

    @Test
    fun `a failure under an open page sheet scrolls nothing then or later`() = runDesktopComposeUiTest(393, 852) {
        val gate = CompletableDeferred<Unit>()
        val r = card(above = 700, bar = 90, status = 500, gates = mapOf(putLine to gate))
        rowAt(r, 600f)
        val before = r.scroll.value
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).performClick()
        r.sheet.value = true
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.FAIL) }
        waitForIdle()
        assertEquals(before, r.scroll.value)
        r.sheet.value = false
        waitForIdle()
        assertEquals(before, r.scroll.value, "the wish is dropped, not kept")
    }

    /** A hidden page is not composed: what landed meanwhile is drawn on return, when the card itself sees a page on show. Only the store knows it landed while hidden. */
    @Test
    fun `a failure that landed while the page was hidden scrolls nothing when it is drawn on return`() = runDesktopComposeUiTest(393, 852) {
        val gate = CompletableDeferred<Unit>()
        val r = card(above = 700, bar = 90, status = 500, gates = mapOf(putLine to gate))
        rowAt(r, 600f)
        val before = r.scroll.value
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).performClick()
        runOnUiThread { r.store.setVisible(false) }
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.FAIL) }
        runOnUiThread { r.store.setVisible(true) }
        waitForIdle()
        assertEquals(before, r.scroll.value)
    }

    @Test
    fun `the page jumps in one frame and shows no position in between`() = runDesktopComposeUiTest(393, 852) {
        val r = card(above = 600, bar = 90)
        rowAt(r, 640f)
        val before = r.scroll.value
        mainClock.autoAdvance = false
        onNodeWithTag(SmallTags.ROW, useUnmergedTree = true).performClick()
        val seen = mutableListOf<Int>()
        repeat(30) { mainClock.advanceTimeByFrame(); seen += r.scroll.value }
        mainClock.autoAdvance = true
        waitForIdle()
        seen += r.scroll.value
        val last = seen.last()
        assertTrue(last > before, "it scrolled")
        val steps = (listOf(before) + seen).zipWithNext().count { (a, b) -> a != b }
        assertEquals(1, steps, "one change and no position in between: $seen")
        assertTrue(bottom(SmallTags.BLOCK) <= barTop(r, 852, 90) + 1f, "the end of the block stands above the bar")
    }

    // ---- the verbs: busy, focus after each, no move when it is not the block's turn ----

    private fun ComposeUiTest.isFocused(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().any { it.config.getOrNull(SemanticsProperties.Focused) == true }

    private fun ComposeUiTest.waitFocus(tag: String) {
        waitUntil(timeoutMillis = 5_000) { has(tag) }
        waitForIdle()
        onNodeWithTag(tag, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `while a verb is on its way the row and the verbs are disabled but focusable and a tap is ignored`() = runDesktopComposeUiTest(393, 2400) {
        val gate = CompletableDeferred<Unit>()
        val r = card(visible = true, gates = mapOf(putLine to gate))
        r.routes[putLine] = batteriesOf("adr35-battery-exercise-not-now")
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.NOT_NOW) }
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).requestFocus()
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).performClick()
        waitForIdle()
        assertTrue(disabled(SmallTags.NOT_NOW) && disabled(SmallTags.ROW), "announced as disabled")
        assertTrue(has(SmallTags.NOT_NOW) && has(SmallTags.ROW), "and they stay in the tree")
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).assertIsFocused()
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).performClick()
        onNodeWithTag(SmallTags.ROW, useUnmergedTree = true).performClick()
        waitForIdle()
        assertFalse(has(SmallTags.BODY), "a tap on the busy row opens nothing")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.LINE) }
        waitForIdle()
        assertEquals(1, r.puts().size, "one write, the taps while busy sent nothing")
        r.store.setVisible(false)
    }

    @Test
    fun `focus goes to the line after Niet nu`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(visible = true)
        r.routes[putLine] = batteriesOf("adr35-battery-exercise-not-now")
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.NOT_NOW) }
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).performClick()
        waitFocus(SmallTags.LINE)
        r.store.setVisible(false)
    }

    @Test
    fun `focus goes to the line after Nooit meer tonen`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(day = "adr35-battery-exercise-not-now", visible = true)
        r.routes[putLine] = batteriesOf("adr35-battery-exercise-never")
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.NEVER) }
        onNodeWithTag(SmallTags.NEVER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.UNDO) }
        waitFocus(SmallTags.LINE)
        r.store.setVisible(false)
    }

    @Test
    fun `focus goes to the row after Ongedaan maken`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(day = "adr35-battery-exercise-never", visible = true)
        r.routes[putLine] = batteriesOf("adr35-battery-exercise-offered")
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.UNDO) }
        onNodeWithTag(SmallTags.UNDO, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.ROW) }
        waitFocus(SmallTags.ROW)
        r.store.setVisible(false)
    }

    @Test
    fun `Opnieuw puts focus on the verb that is sent again`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(status = 500, visible = true)
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.NOT_NOW) }
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.RETRY) }
        waitForIdle()
        onNodeWithTag(SmallTags.RETRY, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { r.puts().size == 2 }
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.RETRY) }
        waitFocus(SmallTags.NOT_NOW)
        r.store.setVisible(false)
    }

    @Test
    fun `Liever iets anders keeps focus on the row`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(visible = true)
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.ROW) }
        onNodeWithTag(SmallTags.ROW, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.OTHER) }
        onNodeWithTag(SmallTags.OTHER, useUnmergedTree = true).requestFocus()
        onNodeWithTag(SmallTags.OTHER, useUnmergedTree = true).performClick()
        waitFocus(SmallTags.ROW)
        r.store.setVisible(false)
    }

    /** An answer of Niet nu that lands while [quiet] holds: the line is drawn and no focus moves to it. */
    private fun ComposeUiTest.noFocusMove(visible: Boolean = true, quiet: (Rig) -> Unit) {
        val r = card(visible = visible)
        r.routes[putLine] = batteriesOf("adr35-battery-exercise-not-now")
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.NOT_NOW) }
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).requestFocus()
        quiet(r)
        r.store.smallVerb(SmallAct.NOT_NOW)
        waitUntil(timeoutMillis = 5_000) { r.puts().isNotEmpty() }
        waitForIdle()
        assertFalse(isFocused(SmallTags.LINE), "focus did not move to the line")
        r.store.setVisible(false)
    }

    @Test
    fun `an answer under the open check moves no focus`() = runDesktopComposeUiTest(393, 2400) { noFocusMove { runOnUiThread { it.store.openFlow(0) } } }

    @Test
    fun `an answer under a page sheet moves no focus`() = runDesktopComposeUiTest(393, 2400) { noFocusMove { it.sheet.value = true } }

    @Test
    fun `an answer while the page is not on show moves no focus`() = runDesktopComposeUiTest(393, 2400) { noFocusMove { it.show.value = false } }

    @Test
    fun `an answer leaves focus where it is when another control of the page holds it`() = runDesktopComposeUiTest(393, 2400) {
        noFocusMove { it.pageFocus.value = true }
    }

    // ---- the block goes (ADR 0035 12.12 table: exercise left out) ----

    @Test
    fun `a read that takes the block away moves focus to Wat is dit when it stood on the block`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(visible = true)
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.NOT_NOW) }
        onNodeWithTag(SmallTags.NOT_NOW, useUnmergedTree = true).requestFocus()
        r.routes["/api/energy/day"] = read("adr35-battery-day-complete")
        r.store.load()
        waitUntil(timeoutMillis = 5_000) { !has(SmallTags.BLOCK) }
        waitForIdle()
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).assertIsFocused()
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsNotFocused()
        r.store.setVisible(false)
    }

    @Test
    fun `a read that takes the block away leaves focus that stood elsewhere`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(visible = true)
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.NOT_NOW) }
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).requestFocus()
        r.routes["/api/energy/day"] = read("adr35-battery-day-complete")
        r.store.load()
        waitUntil(timeoutMillis = 5_000) { !has(SmallTags.BLOCK) }
        waitForIdle()
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsFocused()
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).assertIsNotFocused()
        r.store.setVisible(false)
    }

    // ---- the reminder question beside the block; the last sentence of Wat is dit ----

    private fun withAsk(day: String) = read(day).replace("\"consentVersion\" : \"energie-2\",", "\"consentVersion\" : \"energie-2\",\n  \"askReminderAt\" : \"20:00\",")

    @Test
    fun `the failure of the reminder question stays drawn when the block comes`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(visible = true)
        // the same day without the exercise, and with the question
        r.routes["/api/energy/day"] = withAsk("adr35-battery-exercise-offered").replace(Regex(""",\s*"exercise" : \{[^}]*}"""), "")
        r.store.load()
        r.routes["PUT /api/notifications/day-check"] = "500 {}"
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        r.store.answerReminder(true)
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_FAIL) }
        r.routes["/api/energy/day"] = withAsk("adr35-battery-exercise-offered")
        r.store.load()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.BLOCK) }
        waitForIdle()
        assertTrue(has(BatteryTags.REMIND_FAIL), "an answer that was not stored stays on the page, with its failure")
        r.store.setVisible(false)
    }

    @Test
    fun `the reminder question waits while the block is there and comes when it goes`() = runDesktopComposeUiTest(393, 2400) {
        val r = card(day = "adr35-battery-exercise-offered")
        r.routes["/api/energy/day"] = withAsk("adr35-battery-exercise-offered")
        r.store.load()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.BLOCK) }
        waitForIdle()
        assertFalse(has(BatteryTags.REMIND_YES), "not beside the block")
        r.routes["/api/energy/day"] = read("adr35-battery-ask-new")
        r.store.load()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        assertFalse(has(SmallTags.BLOCK))
    }

    @Test
    fun `the last sentence of Wat is dit is there with the block and not beside Nooit meer tonen`() = runDesktopComposeUiTest(393, 2400) {
        val r = card()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.EXPLAIN) }
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.EXPLAIN_SMALL) }
        assertEquals(w["battery.small.explain"], onNodeWithTag(BatteryTags.EXPLAIN_SMALL, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty())
        r.routes["/api/energy/day"] = read("adr35-battery-exercise-never")
        r.store.load()
        waitUntil(timeoutMillis = 5_000) { has(SmallTags.UNDO) }
        waitForIdle()
        assertFalse(has(BatteryTags.EXPLAIN_SMALL), "beside the never line it would contradict")
    }
}
