package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.ui.theme.Gc
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.ui.screens.energy.BatteryCard
import dev.opencoach.mobile.ui.screens.energy.BatteryTags
import dev.opencoach.mobile.ui.screens.settings.NotificationsPage
import dev.opencoach.mobile.ui.screens.settings.NotifyTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * ADR 0035 section 11.8 and 11.12 in Compose: the reminder question's block at the end of the card (its place, its verbs, the line, the failure), and the row
 * at Meldingen under "Lage energie". The answers are the ADR contract fixtures (`adr35-*`).
 */
@OptIn(ExperimentalTestApi::class)
class DayCheckUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val w = Lang.NL.batteries
    private val putLine = "PUT /api/notifications/day-check"

    private fun SemanticsNodeInteractionsProvider.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    // the window is tall enough for the whole card (no scroll container here), so the bounds are the real ones, never clipped
    private fun SemanticsNodeInteractionsProvider.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun SemanticsNodeInteractionsProvider.bottom(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom

    private class Card(val store: EnergyDayStore, val opened: MutableList<String>, val writes: MutableList<String>, val routes: MutableMap<String, String>, val button: FloatArray)

    /**
     * The card alone, over a real store and the fixtures; [visible] = the page is on show (focus moves and Meldingen open only then). [sheetOpen] and [pageFocus] are
     * what the page says to the card (a sheet of the page is open; something on the page holds focus), as the screen does with its own sheet and ledger.
     */
    private fun ComposeUiTest.card(
        day: String = "adr35-battery-ask-new",
        answer: String = "adr35-notifications-day-check-on",
        ax5: Boolean = false,
        poll: Boolean = true,
        visible: Boolean = false,
        gates: Map<String, CompletableDeferred<Unit>> = emptyMap(),
        sheetOpen: () -> Boolean = { false },
        pageFocus: () -> Boolean = { false },
    ): Card {
        val button = FloatArray(1)
        val writes = mutableListOf<String>()
        val opened = mutableListOf<String>()
        val routes = mutableMapOf("/api/energy/day" to read(day), putLine to read(answer))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes, gates = gates))
        var store: EnergyDayStore? = null
        setContent {
            val scope = rememberCoroutineScope()
            val s = remember { EnergyDayStore(scope, api, null, poll).also { store = it; it.load(); if (visible) it.setVisible(true) } }
            val d = s.day.collectAsState().value
            GcTheme(regular = false, darkOverride = false, a11yOverride = if (ax5) PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    button[0] = Gc.type.button.fontSize.value
                    Column { if (d != null) BatteryCard(s, d, !poll, openMeldingen = { opened += "meldingen" }, pageSheetOpen = sheetOpen, pageHasFocus = pageFocus) }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.CARD) }
        return Card(checkNotNull(store), opened, writes, routes, button)
    }

    private fun ComposeUiTest.disabled(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) != null
    private fun ComposeUiTest.spoken(tag: String) = onNodeWithTag(tag, useUnmergedTree = false).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
    private fun ComposeUiTest.ownText(tag: String) = onNodeWithTag(tag, useUnmergedTree = false).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
    private fun puts(c: Card) = synchronized(c.writes) { c.writes.filter { it.startsWith("PUT /api/notifications/day-check") } }

    // ---- the block's place ----

    private fun ComposeUiTest.placeOfTheBlock(ax5: Boolean) {
        val c = card(ax5 = ax5)
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND) }
        assertTrue(top(BatteryTags.REMIND) >= bottom(BatteryTags.EXPLAIN), "the block is the last of the card, under 'Wat is dit?'")
        assertTrue(top(BatteryTags.REMIND_RULE) <= top(BatteryTags.REMIND_SUB), "the rule opens it")
        assertTrue(bottom(BatteryTags.REMIND) <= bottom(BatteryTags.CARD) + 1f, "the card holds it")
        if (ax5) assertTrue(top(BatteryTags.REMIND_NO) >= bottom(BatteryTags.REMIND_YES), "at AX5 the two verbs stand in a column, each in its own line")
        else assertEquals(top(BatteryTags.REMIND_YES), top(BatteryTags.REMIND_NO), "the verbs stand side by side")
        assertTrue(ownTextOf(BatteryTags.REMIND_SUB).contains("20:00"), "the sub line has the time of the day's askReminderAt")
        assertEquals(0, c.opened.size)
    }

    private fun ComposeUiTest.ownTextOf(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    @Test
    fun `the block stands under Wat is dit at the default size`() = runDesktopComposeUiTest(393, 2400) { placeOfTheBlock(ax5 = false) }

    @Test
    fun `the block stands under Wat is dit at AX5`() = runDesktopComposeUiTest(393, 7000) { placeOfTheBlock(ax5 = true) }

    @Test
    fun `a card of a partial and of a complete day has the block under its verb`() = runDesktopComposeUiTest(393, 3000) {
        card(day = "adr35-battery-ask-partial")
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND) }
        assertTrue(top(BatteryTags.REMIND) >= bottom(BatteryTags.VERB), "Verder, then the question")
    }

    @Test
    fun `a card of a complete day has the block under its rows`() = runDesktopComposeUiTest(393, 3000) {
        card(day = "adr35-battery-ask-complete")
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND) }
        assertTrue(top(BatteryTags.REMIND) >= bottom(BatteryTags.ROWS), "the rows, then the question")
    }

    @Test
    fun `Gisteren has no block even when its day carries the field`() = runDesktopComposeUiTest(393, 2400) {
        card(poll = false)
        waitForIdle()
        assertFalse(has(BatteryTags.REMIND), "Gisteren never asks")
    }

    @Test
    fun `a day without the reminder field has no block`() = runDesktopComposeUiTest(393, 2400) {
        card(day = "adr35-battery-day-new")
        waitForIdle()
        assertFalse(has(BatteryTags.REMIND), "an older server looks as before")
        assertTrue(has(BatteryTags.VERB))
    }

    // ---- the verbs ----

    @Test
    fun `both verbs are disabled while the answer is on its way and then the line is one VoiceOver stop`() = runDesktopComposeUiTest(393, 2400) {
        val gate = CompletableDeferred<Unit>()
        val c = card(gates = mapOf(putLine to gate))
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        assertFalse(disabled(BatteryTags.REMIND_YES) || disabled(BatteryTags.REMIND_NO))
        onNodeWithTag(BatteryTags.REMIND_YES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { puts(c).isNotEmpty() }
        waitForIdle()
        assertTrue(disabled(BatteryTags.REMIND_YES) && disabled(BatteryTags.REMIND_NO), "both verbs are announced as disabled")
        assertTrue(has(BatteryTags.REMIND_YES), "and they stay in the tree")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_LINE) }
        assertEquals(listOf("""$putLine {"on":true}"""), puts(c))
        val line = w.fill("battery.remind.on", "time" to "20:00")
        assertEquals(line, spoken(BatteryTags.REMIND_LINE), "the row says the whole line")
        assertEquals("", ownText(BatteryTags.REMIND_LINE), "and its text says nothing of its own")
        assertFalse(has(BatteryTags.REMIND_YES) || has(BatteryTags.REMIND_SUB), "the question is gone")
        assertEquals(Role.Button, onNodeWithTag(BatteryTags.REMIND_LINE).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role))
    }

    @Test
    fun `the line opens Meldingen`() = runDesktopComposeUiTest(393, 2400) {
        val c = card()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        onNodeWithTag(BatteryTags.REMIND_YES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_LINE) }
        onNodeWithTag(BatteryTags.REMIND_LINE, useUnmergedTree = true).performClick()
        assertEquals(listOf("meldingen"), c.opened)
    }

    @Test
    fun `a no takes the block away and Wat is dit takes focus, not the heading`() = runDesktopComposeUiTest(393, 2400) {
        val c = card(visible = true)
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_NO) }
        onNodeWithTag(BatteryTags.REMIND_NO, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { !has(BatteryTags.REMIND) }
        waitForIdle()
        assertEquals(listOf("""$putLine {"on":false}"""), puts(c))
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).assertIsFocused()
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsNotFocused()
        c.store.setVisible(false)
    }

    // ---- point 16: where focus goes, and when it does not ----

    @Test
    fun `an answer leaves focus where it is when another control of the page holds it`() = runDesktopComposeUiTest(393, 2400) {
        val c = card(visible = true, pageFocus = { true })
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_NO) }
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).requestFocus()
        // the tap goes to the store: a click in the desktop test takes focus for the verb (a touch on a phone does not)
        c.store.answerReminder(false)
        waitUntil(timeoutMillis = 5_000) { !has(BatteryTags.REMIND) }
        waitForIdle()
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsFocused()
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).assertIsNotFocused()
        c.store.setVisible(false)
    }

    @Test
    fun `a sheet of the page stops the move of an answer`() = runDesktopComposeUiTest(393, 2400) {
        val c = card(visible = true, sheetOpen = { true })
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_NO) }
        c.store.answerReminder(false)
        waitUntil(timeoutMillis = 5_000) { !has(BatteryTags.REMIND) }
        waitForIdle()
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).assertIsNotFocused()
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsNotFocused()
        c.store.setVisible(false)
    }

    @Test
    fun `a sheet of the page stops Meldingen too and the answer is in all the same`() = runDesktopComposeUiTest(393, 2400) {
        val c = card(answer = "adr35-notifications-day-check-on-no-device", visible = true, sheetOpen = { true })
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        c.store.answerReminder(true)
        waitUntil(timeoutMillis = 5_000) { !has(BatteryTags.REMIND) }
        waitForIdle()
        assertEquals(emptyList(), c.opened, "remind took its final value and nothing opened")
        c.store.setVisible(false)
    }

    @Test
    fun `the open check stops the focus but not Meldingen`() = runDesktopComposeUiTest(393, 2400) {
        val c = card(answer = "adr35-notifications-day-check-on-no-device", visible = true)
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        c.store.openFlow(0)
        onNodeWithTag(BatteryTags.REMIND_YES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { c.opened.isNotEmpty() }
        assertEquals(listOf("meldingen"), c.opened)
        c.store.setVisible(false)
    }

    /** The question failed once and stands in `failed`; the next read of the day will not carry the field. */
    private fun ComposeUiTest.failedAndDropped(gates: MutableMap<String, CompletableDeferred<Unit>> = mutableMapOf(), pageFocus: () -> Boolean = { false }): Card {
        val c = card(visible = true, gates = gates, pageFocus = pageFocus)
        c.routes[putLine] = """500 {"code":"BOOM"}"""
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        c.store.answerReminder(true)
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_RETRY) }
        waitForIdle()
        return c
    }

    private fun Card.dropTheField() {
        routes["/api/energy/day"] = routes.getValue("/api/energy/day").replace("\"askReminderAt\" : \"20:00\"", "\"askReminderAt\" : null")
        store.load()
    }

    @Test
    fun `a read that takes the block away moves focus to Wat is dit when it stood on the block`() = runDesktopComposeUiTest(393, 2400) {
        val c = failedAndDropped()
        // Opnieuw puts focus on its verb; the answer fails again
        c.store.retryReminder()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_RETRY) && puts(c).size == 2 }
        waitForIdle()
        onNodeWithTag(BatteryTags.REMIND_YES, useUnmergedTree = true).assertIsFocused()
        c.dropTheField()
        waitUntil(timeoutMillis = 5_000) { !has(BatteryTags.REMIND) }
        waitForIdle()
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).assertIsFocused()
        c.store.setVisible(false)
    }

    @Test
    fun `a read that takes the block away leaves other focus and no focus alone`() = runDesktopComposeUiTest(393, 2400) {
        val other = failedAndDropped(pageFocus = { true })
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).requestFocus()
        other.dropTheField()
        waitUntil(timeoutMillis = 5_000) { !has(BatteryTags.REMIND) }
        waitForIdle()
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsFocused()
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).assertIsNotFocused()
        other.store.setVisible(false)
    }

    @Test
    fun `a read that takes the block away moves nothing when focus stood on nothing`() = runDesktopComposeUiTest(393, 2400) {
        val c = failedAndDropped()
        c.dropTheField()
        waitUntil(timeoutMillis = 5_000) { !has(BatteryTags.REMIND) }
        waitForIdle()
        onNodeWithTag(BatteryTags.EXPLAIN, useUnmergedTree = true).assertIsNotFocused()
        onNodeWithTag(BatteryTags.HEADING, useUnmergedTree = true).assertIsNotFocused()
        c.store.setVisible(false)
    }

    @Test
    fun `the verb that was tapped holds focus while its answer is on its way`() = runDesktopComposeUiTest(393, 2400) {
        val gates = mutableMapOf(putLine to CompletableDeferred<Unit>().also { it.complete(Unit) })
        val c = failedAndDropped(gates)
        val second = CompletableDeferred<Unit>()
        gates[putLine] = second
        c.routes[putLine] = read("adr35-notifications-day-check-on")
        c.store.retryReminder()
        waitUntil(timeoutMillis = 5_000) { disabled(BatteryTags.REMIND_YES) }
        waitForIdle()
        onNodeWithTag(BatteryTags.REMIND_YES, useUnmergedTree = true).assertIsFocused()
        assertTrue(disabled(BatteryTags.REMIND_NO), "both verbs are announced as disabled")
        second.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_LINE) }
        c.store.setVisible(false)
    }

    // ---- the design review: the verbs are not louder than "Beginnen", the line is a row with a chevron, the rule ----

    private fun ComposeUiTest.labelSize(text: String): Float {
        val node = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first()
        val out = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.first().layoutInput.style.fontSize.value
    }

    @Test
    fun `at AX5 the verbs of the block and Aanpassen are at most the button size`() = runDesktopComposeUiTest(393, 7000) {
        val c = card(ax5 = true)
        c.routes[putLine] = """500 {"code":"BOOM"}"""
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        assertEquals(c.button[0], labelSize(w["battery.remind.yes"]), "Ja, graag")
        assertEquals(c.button[0], labelSize(w["battery.remind.no"]), "Nee")
        onNodeWithTag(BatteryTags.REMIND_YES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_RETRY) }
        assertEquals(c.button[0], labelSize(Lang.NL.energy["energy.retry"]), "Opnieuw")
    }

    @Test
    fun `at AX5 Aanpassen of a complete card is at most the button size`() = runDesktopComposeUiTest(393, 7000) {
        val c = card(day = "adr35-battery-ask-complete", ax5 = true)
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.VERB) }
        assertEquals(c.button[0], labelSize(w["battery.card.change"]))
    }

    @Test
    fun `the line after Ja graag is a row with its text inside the ring and room for a chevron`() {
        for (ax5 in listOf(false, true)) runDesktopComposeUiTest(393, 7000) {
            card(ax5 = ax5)
            waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
            onNodeWithTag(BatteryTags.REMIND_YES, useUnmergedTree = true).performClick()
            waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_LINE) }
            val line = w.fill("battery.remind.on", "time" to "20:00")
            val row = onNodeWithTag(BatteryTags.REMIND_LINE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val text = onAllNodes(hasText(line) and hasAnyAncestor(hasTestTag(BatteryTags.REMIND_LINE)), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
            val dp = onNodeWithTag(BatteryTags.REMIND_LINE, useUnmergedTree = true).fetchSemanticsNode().layoutInfo.density.density
            assertTrue(text.top - row.top >= 8 * dp - 1f && row.bottom - text.bottom >= 8 * dp - 1f, "ax5=$ax5 the padding lies inside the target: row $row text $text")
            assertTrue(row.height >= 56 * dp - 1f, "ax5=$ax5 the target is 56 high")
            // a chevron after the words: at the default size a column of its own, at AX5 inline behind the last word (the text keeps the width)
            if (!ax5) assertTrue(row.right - text.right >= 20 * dp - 1f, "room for the chevron: row $row text $text")
            assertEquals(line, spoken(BatteryTags.REMIND_LINE), "still one stop that says the whole line")
        }
    }

    @Test
    fun `the question stands 16 under its rule`() = runDesktopComposeUiTest(393, 2400) {
        card()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_RULE) }
        val dp = onNodeWithTag(BatteryTags.REMIND_RULE, useUnmergedTree = true).fetchSemanticsNode().layoutInfo.density.density
        val ask = onAllNodesWithText(w["battery.remind.ask"], useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot.top
        assertEquals(16 * dp, ask - bottom(BatteryTags.REMIND_RULE), 1f, "as drawn and as the web has it")
    }

    @Test
    fun `a yes puts focus on the line`() = runDesktopComposeUiTest(393, 2400) {
        val c = card(visible = true)
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        onNodeWithTag(BatteryTags.REMIND_YES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_LINE) }
        waitForIdle()
        onNodeWithTag(BatteryTags.REMIND_LINE, useUnmergedTree = true).assertIsFocused()
        c.store.setVisible(false)
    }

    @Test
    fun `a yes without a device opens Meldingen and leaves no line`() = runDesktopComposeUiTest(393, 2400) {
        val c = card(answer = "adr35-notifications-day-check-on-no-device", visible = true)
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        onNodeWithTag(BatteryTags.REMIND_YES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { c.opened.isNotEmpty() }
        waitForIdle()
        assertEquals(listOf("meldingen"), c.opened)
        assertFalse(has(BatteryTags.REMIND), "coming back shows no line: it would not be true yet")
        c.store.setVisible(false)
    }

    @Test
    fun `a failed answer says not saved with Opnieuw and the question stays`() = runDesktopComposeUiTest(393, 2400) {
        val c = card()
        c.routes[putLine] = """500 {"code":"BOOM"}"""
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_YES) }
        onNodeWithTag(BatteryTags.REMIND_YES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_FAIL) }
        assertTrue(has(BatteryTags.REMIND_YES) && has(BatteryTags.REMIND_NO) && has(BatteryTags.REMIND_SUB), "the question stays")
        assertTrue(has(BatteryTags.REMIND_RETRY))
        assertFalse(disabled(BatteryTags.REMIND_YES), "the verbs work again")
        c.routes[putLine] = read("adr35-notifications-day-check-on")
        onNodeWithTag(BatteryTags.REMIND_RETRY, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(BatteryTags.REMIND_LINE) }
        assertEquals(2, puts(c).size)
        assertEquals(puts(c)[0], puts(c)[1], "Opnieuw sends the same answer")
        assertFalse(has(BatteryTags.REMIND_FAIL))
    }

    // ---- the row at Meldingen ----

    private val settingsRoute = "/api/notifications/settings"

    private fun ComposeUiTest.meldingen(settings: String, writes: MutableList<String> = mutableListOf()) {
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi(
                    "http://fixtures",
                    Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf(settingsRoute to settings, "/api/notifications/devices" to read("notify-devices")), writes = writes),
                )
                AppHost(s, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { NotificationsPage(host.stores.notifications, { _, _ -> }, {}) }
            }
        }
        waitUntil(timeoutMillis = 10_000) { has(NotifyTags.TYPE_PREFIX + "T1") }
    }

    private val rowTag = NotifyTags.TYPE_PREFIX + "T7"

    @Test
    fun `the row stands directly under Lage energie and is one stop with both its texts`() = runDesktopComposeUiTest(393, 3200) {
        meldingen(read("adr35-notifications-day-check-on"))
        assertTrue(has(rowTag), "dayCheckAt is there and hidden lacks dayCheck")
        assertTrue(top(rowTag) >= bottom(NotifyTags.TYPE_PREFIX + "T6"), "under Lage energie")
        assertTrue(bottom(rowTag) <= top(NotifyTags.TYPE_PREFIX + "T1") + 1f, "above Training")
        val toggle = onNode(hasAnyAncestor(hasTestTag(rowTag)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).fetchSemanticsNode().config
        val said = assertNotNull(toggle.getOrNull(SemanticsProperties.ContentDescription)).joinToString(" ")
        assertTrue(said.contains(w["notify.type.dayCheck"]), said)
        assertTrue(said.contains(w.fill("notify.type.dayCheck.sub", "time" to "20:00")), "the sub line has dayCheckAt: $said")
        assertEquals("", toggle.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty(), "the children say nothing of their own")
        assertEquals(androidx.compose.ui.state.ToggleableState.On, toggle.getOrNull(SemanticsProperties.ToggleableState))
    }

    @Test
    fun `the row is not drawn without dayCheckAt or when the server hides dayCheck`() = runDesktopComposeUiTest(393, 3200) {
        meldingen(read("notify-settings"))
        assertFalse(has(rowTag), "an older server sends no dayCheckAt")
    }

    @Test
    fun `the row is not drawn when hidden holds dayCheck`() = runDesktopComposeUiTest(393, 3200) {
        meldingen(read("adr35-notifications-day-check-on").replace("\"hidden\" : [ ]", "\"hidden\" : [ \"dayCheck\" ]"))
        assertFalse(has(rowTag))
    }

    @Test
    fun `the switch saves dayCheck as the tap says`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        meldingen(read("adr35-notifications-day-check-on"), writes)
        onNode(hasAnyAncestor(hasTestTag(rowTag)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).performClick()
        waitUntil(timeoutMillis = 5_000) { synchronized(writes) { writes.any { it.startsWith("PUT $settingsRoute") } } }
        val put = synchronized(writes) { writes.first { it.startsWith("PUT $settingsRoute") } }
        assertTrue(put.contains("\"dayCheck\":false"), put)
        assertFalse(put.contains("dayCheckAt") || put.contains("reachesDevice"), put)
    }
}
