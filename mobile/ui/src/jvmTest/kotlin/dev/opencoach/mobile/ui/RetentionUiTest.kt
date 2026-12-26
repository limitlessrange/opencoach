package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.opencoach.mobile.ui.screens.settings.SettingsRootTags
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.Retention
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.retention
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.RetentionPending
import dev.opencoach.mobile.state.RetentionStore
import dev.opencoach.mobile.text.RetentionGroup
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_CANCEL_TAG
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_VERB_TAG
import dev.opencoach.mobile.ui.screens.settings.OwnDataTags
import dev.opencoach.mobile.ui.screens.settings.RetentionPage
import dev.opencoach.mobile.ui.screens.settings.RetentionTags
import dev.opencoach.mobile.ui.screens.settings.SettingsScreen
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0049 section 2.6 (#46) on the page: the mark in front and where it moves, the card under its own group and its focus, the buttons at AX5,
 * leaving the page, and the row in Instellingen (above the download row, also with login off). Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class RetentionUiTest {
    private val nl = Lang.NL.retention
    private val path = "/api/account/retention"
    private val previewHistory = """{"history":{"keepFrom":"2025-12-22","days":412,"workouts":130}}"""
    private val previewChats = """{"chats":{"keepFrom":"2026-09-22","messages":210}}"""

    private class Rig(val store: RetentionStore, val writes: MutableList<String>)

    private fun rig(routes: Map<String, String>, gates: Map<String, CompletableDeferred<Unit>> = emptyMap()): Rig {
        val writes = mutableListOf<String>()
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes, gates = gates))
        return Rig(RetentionStore(CoroutineScope(Dispatchers.Default), api), writes)
    }

    private val held = mapOf(
        path to """{"history":24,"chats":3}""",
        "PUT $path" to """{"history":12,"chats":3}""",
        "$path/preview?history=12" to previewHistory,
        "$path/preview?chats=12" to previewChats,
    )

    private fun ComposeUiTest.page(store: RetentionStore, a11y: PlatformA11y? = null, visible: MutableState<Boolean>? = null) = setContent {
        GcTheme(darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL) { if (visible?.value != false) RetentionPage(store, {}) }
        }
    }

    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun ComposeUiTest.present(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.spoken(tag: String): String? =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(",")
    private fun ComposeUiTest.texts(tag: String): List<String> =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun choice(g: RetentionGroup, v: Int?) = RetentionTags.choice(g, v)

    /** #293: a choice is one radio row whose `selected` says it is the chosen one; its spoken words are the label alone, never a typed check mark. */
    private fun ComposeUiTest.chosen(tag: String): Boolean {
        val config = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config
        assertEquals(Role.RadioButton, config.getOrNull(SemanticsProperties.Role), "$tag is a radio row")
        assertFalse(spoken(tag).orEmpty().contains("✓"), "$tag speaks no check mark: ${spoken(tag)}")
        return config.getOrNull(SemanticsProperties.Selected) == true
    }

    @Test
    fun `the stored choice carries the mark in front and no other row does`() = runDesktopComposeUiTest(393, 1400) {
        val r = rig(held)
        page(r.store)
        waitUntil(timeoutMillis = 10_000) { present(choice(RetentionGroup.HISTORY, 24)) }
        assertTrue(chosen(choice(RetentionGroup.HISTORY, 24)), "history 24 is marked")
        assertFalse(chosen(choice(RetentionGroup.HISTORY, 12)), "history 12 is not")
        assertTrue(chosen(choice(RetentionGroup.CHATS, 3)), "chats 3 is marked")
        assertFalse(chosen(choice(RetentionGroup.CHATS, null)), "chats everything is not")
    }

    @Test
    fun `a longer choice saves at once and the mark moves only after the server answered`() = runDesktopComposeUiTest(393, 1400) {
        val gate = CompletableDeferred<Unit>()
        val gated = rig(held + ("PUT $path" to """{"history":60,"chats":3}"""), mapOf(path to gate))
        gated.store.debugState(Retention(24, 3))
        page(gated.store)
        waitUntil(timeoutMillis = 10_000) { present(choice(RetentionGroup.HISTORY, 60)) }
        onNodeWithTag(choice(RetentionGroup.HISTORY, 60)).performClick()
        waitUntil(timeoutMillis = 10_000) { gated.store.saving.value }
        waitForIdle()
        assertTrue(chosen(choice(RetentionGroup.HISTORY, 24)), "the old mark stays while the save runs")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { gated.writes.isNotEmpty() }
        assertEquals(listOf("PUT $path {\"history\":60,\"confirmed\":false}"), gated.writes)
        waitUntil(timeoutMillis = 10_000) { chosen(choice(RetentionGroup.HISTORY, 60)) }
        assertFalse(chosen(choice(RetentionGroup.HISTORY, 24)), "the mark moved")
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.note(RetentionGroup.HISTORY)) }
        assertEquals(listOf(nl["keep.savedLonger"]), texts(RetentionTags.note(RetentionGroup.HISTORY)))
    }

    /** Taps history 12 and waits for the card. */
    private fun ComposeUiTest.openHistoryCard(a11y: PlatformA11y? = null): Rig {
        val r = rig(held)
        page(r.store, a11y)
        waitUntil(timeoutMillis = 10_000) { present(choice(RetentionGroup.HISTORY, 12)) }
        onNodeWithTag(choice(RetentionGroup.HISTORY, 12)).performClick()
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.card(RetentionGroup.HISTORY)) }
        return r
    }

    @Test
    fun `a shorter choice opens the card under its own group with the old mark kept`() = runDesktopComposeUiTest(393, 2000) {
        openHistoryCard()
        val last = top(choice(RetentionGroup.HISTORY, 12))
        val card = top(RetentionTags.card(RetentionGroup.HISTORY))
        assertTrue(card > last, "the card is under the history rows ($card vs $last)")
        assertTrue(card < top(RetentionTags.group(RetentionGroup.CHATS)), "and above the chats group")
        assertTrue(chosen(choice(RetentionGroup.HISTORY, 24)), "the old mark stays until the server holds the new one")
        val sentence = texts(RetentionTags.cardText(RetentionGroup.HISTORY)).single()
        assertTrue(sentence.startsWith("Alles van vóór 22 december 2025 wordt komende nacht verwijderd: nu 412 dagen en 130 trainingen."), sentence)
    }

    @Test
    fun `the chats card stands under the chats group not the history group`() = runDesktopComposeUiTest(393, 2000) {
        val r = rig(held)
        r.store.debugState(Retention(null, 12), RetentionPending.Card(RetentionGroup.CHATS, 3, dev.opencoach.mobile.api.RetentionPreview(chats = dev.opencoach.mobile.api.ChatsPreview("2026-09-22", 210)), Retention(null, 12)))
        page(r.store)
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.card(RetentionGroup.CHATS)) }
        assertFalse(present(RetentionTags.card(RetentionGroup.HISTORY)))
        assertTrue(top(RetentionTags.card(RetentionGroup.CHATS)) > top(choice(RetentionGroup.CHATS, 3)), "under the chats rows")
        assertTrue(top(RetentionTags.card(RetentionGroup.CHATS)) > top(RetentionTags.group(RetentionGroup.CHATS)), "inside the chats group")
    }

    @Test
    fun `the card takes the focus when it opens`() = runDesktopComposeUiTest(393, 2000) {
        openHistoryCard()
        waitForIdle()
        onNodeWithTag(RetentionTags.card(RetentionGroup.HISTORY)).assertIsFocused()
    }

    @Test
    fun `the verb sends only the card group with confirmed true and the note says saved`() = runDesktopComposeUiTest(393, 2000) {
        val r = openHistoryCard()
        onNodeWithTag(CONFIRM_VERB_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.note(RetentionGroup.HISTORY)) }
        assertEquals(listOf("PUT $path {\"history\":12,\"confirmed\":true}"), r.writes)
        assertEquals(listOf(nl["keep.saved"]), texts(RetentionTags.note(RetentionGroup.HISTORY)))
        assertFalse(present(RetentionTags.card(RetentionGroup.HISTORY)), "the card is gone")
    }

    @Test
    fun `Annuleren closes the card and sends nothing`() = runDesktopComposeUiTest(393, 2000) {
        val r = openHistoryCard()
        onNodeWithTag(CONFIRM_CANCEL_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { !present(RetentionTags.card(RetentionGroup.HISTORY)) }
        assertTrue(r.writes.isEmpty(), "no write: ${r.writes}")
    }

    private fun ComposeUiTest.colorOf(text: String): androidx.compose.ui.graphics.Color? {
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        onNode(androidx.compose.ui.test.hasText(text), useUnmergedTree = true).fetchSemanticsNode().config
            .getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        return layouts.firstOrNull()?.layoutInput?.style?.color
    }

    @Test
    fun `while a save runs the card's labels look off`() = runDesktopComposeUiTest(393, 2000) {
        val r = openHistoryCard()
        val card = r.store.pending.value
        val verbOn = colorOf(nl["keep.confirm.verb"])
        val cancelOn = colorOf(Lang.NL.v4.cancel)
        r.store.debugState(Retention(24, 3), card, saving = true)
        waitForIdle()
        assertTrue(colorOf(nl["keep.confirm.verb"]) != verbOn, "the verb dims while saving")
        assertTrue(colorOf(Lang.NL.v4.cancel) != cancelOn, "Annuleren dims while saving")
    }

    @Test
    fun `at AX5 the verb box has room above and below its words`() = runDesktopComposeUiTest(393, 6000) {
        openHistoryCard(PlatformA11y.Ax5)
        val box = onNodeWithTag(CONFIRM_VERB_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val words = onNode(androidx.compose.ui.test.hasText(nl["keep.confirm.verb"]), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val pad = 8f * box.layoutInfo.density.density
        assertTrue(words.top - box.boundsInRoot.top >= pad - 1f && box.boundsInRoot.bottom - words.bottom >= pad - 1f, "8 dp above and below: box ${box.boundsInRoot} words $words")
    }

    @Test
    fun `at AX5 the card buttons stand under each other`() = runDesktopComposeUiTest(393, 6000) {
        openHistoryCard(PlatformA11y.Ax5)
        val cancel = onNodeWithTag(CONFIRM_CANCEL_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val verb = onNodeWithTag(CONFIRM_VERB_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(verb.top >= cancel.bottom, "the verb is below Annuleren (${verb.top} vs ${cancel.bottom})")
        assertEquals(cancel.left, verb.left, "same left edge")
    }

    @Test
    fun `leaving the page drops the open card`() = runDesktopComposeUiTest(393, 2000) {
        val visible = mutableStateOf(true)
        val r = rig(held)
        page(r.store, visible = visible)
        waitUntil(timeoutMillis = 10_000) { present(choice(RetentionGroup.HISTORY, 12)) }
        onNodeWithTag(choice(RetentionGroup.HISTORY, 12)).performClick()
        waitUntil(timeoutMillis = 10_000) { r.store.pending.value is RetentionPending.Card }
        visible.value = false
        waitForIdle()
        assertEquals(RetentionPending.None, r.store.pending.value, "the page's dispose called leave()")
    }

    @Test
    fun `a preview that answers after the page was left opens no card`() = runDesktopComposeUiTest(393, 2000) {
        val visible = mutableStateOf(true)
        val gate = CompletableDeferred<Unit>()
        val r = rig(held, mapOf("$path/preview" to gate))
        page(r.store, visible = visible)
        waitUntil(timeoutMillis = 10_000) { present(choice(RetentionGroup.HISTORY, 12)) }
        onNodeWithTag(choice(RetentionGroup.HISTORY, 12)).performClick()
        waitUntil(timeoutMillis = 10_000) { r.store.pending.value is RetentionPending.Preview }
        visible.value = false
        waitForIdle()
        gate.complete(Unit)
        Thread.sleep(300)
        assertEquals(RetentionPending.None, r.store.pending.value)
    }

    // ---- design review (app-46b): the drawn tick, the asked row, the plain saved line ----

    private fun ComposeUiTest.label(tag: String, text: String) =
        onNode(androidx.compose.ui.test.hasText(text) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(tag)), useUnmergedTree = true)

    private fun ComposeUiTest.weightOf(tag: String, text: String): Int? {
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        label(tag, text).fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        return layouts.firstOrNull()?.layoutInput?.style?.fontWeight?.weight
    }

    private fun tick(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, if (a11y == null) 1400 else 6000) {
        page(rig(held).store, a11y)
        val tag = choice(RetentionGroup.HISTORY, 24)
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.ICON_PREFIX + tag) }
        waitForIdle()
        val density = onNodeWithTag(RetentionTags.MARK_PREFIX + tag, useUnmergedTree = true).fetchSemanticsNode().layoutInfo.density.density
        val box = onNodeWithTag(RetentionTags.MARK_PREFIX + tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val icon = onNodeWithTag(RetentionTags.ICON_PREFIX + tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertFalse(onAllNodesWithText("✓", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "no typed check: it lay over the digit at AX5")
        // The tick is drawn at `gcIconSize(18)` and stands at the END of its row (#323, ruling 3), the words at the start edge.
        val size = 18f * (if (a11y == PlatformA11y.Ax5) 1.5f else 1f)
        assertEquals(icon.width, box.width, 1f, "the box is the tick's own size")
        assertTrue(icon.width >= size * density - 1f, "the tick grows with the text: ${icon.width}")
        assertTrue(icon.right <= box.right + 0.5f, "the tick stays inside its box")
        val row = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(box.right >= row.right - 20f * density, "the tick is at the end of the row: ${box.right} in $row")
        val word = label(tag, dev.opencoach.mobile.text.RetentionText.choiceLabel(24, Lang.NL)).fetchSemanticsNode().boundsInRoot
        assertTrue(word.left < row.left + 20f * density, "the word starts at the row's edge: ${word.left} in $row")
        // Room kept: an answer that is not chosen has the same word edge and the same tick room (a tap moves nothing).
        val other = choice(RetentionGroup.HISTORY, 12)
        val otherWord = label(other, dev.opencoach.mobile.text.RetentionText.choiceLabel(12, Lang.NL)).fetchSemanticsNode().boundsInRoot
        assertEquals(word.left, otherWord.left, 1f, "chosen and not chosen start at one edge")
        val otherBox = onNodeWithTag(RetentionTags.MARK_PREFIX + other, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(box.right, otherBox.right, 1f, "the unchosen row keeps the tick's room at the same place")
        assertEquals(box.width, otherBox.width, 1f, "and the same size")
        val otherRow = onNodeWithTag(other, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(row.height, otherRow.height, 1f, "chosen and not chosen rows are as high")
    }

    @Test
    fun `the stored choice keeps its word edge, its room and its row height at xxxl, AX1 and AX3`() {
        for (a in listOf(dev.opencoach.mobile.ui.snapshot.XxxLarge, PlatformA11y.Ax1, PlatformA11y.Ax3)) tick(a)
    }

    @Test
    fun `the stored choice is a drawn tick at the end of its row at the default size`() = tick(null)

    @Test
    fun `the stored choice is a drawn tick at the end of its row at AX5`() = tick(PlatformA11y.Ax5)

    @Test
    fun `while a card is open the asked row is weight 640 and the others are not`() = runDesktopComposeUiTest(393, 2400) {
        val r = rig(held)
        page(r.store)
        waitUntil(timeoutMillis = 10_000) { present(choice(RetentionGroup.HISTORY, 12)) }
        val l12 = dev.opencoach.mobile.text.RetentionText.choiceLabel(12, Lang.NL)
        val l24 = dev.opencoach.mobile.text.RetentionText.choiceLabel(24, Lang.NL)
        assertEquals(400, weightOf(choice(RetentionGroup.HISTORY, 12), l12), "no card: normal weight")
        onNodeWithTag(choice(RetentionGroup.HISTORY, 12)).performClick()
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.card(RetentionGroup.HISTORY)) }
        waitForIdle()
        assertEquals(640, weightOf(choice(RetentionGroup.HISTORY, 12), l12), "the asked row")
        assertEquals(400, weightOf(choice(RetentionGroup.HISTORY, 24), l24), "the stored row keeps its weight")
    }

    @Test
    fun `a saved line wears no rule and starts at the page edge`() = runDesktopComposeUiTest(393, 1800) {
        val r = rig(held + ("PUT $path" to """{"history":60,"chats":3}"""))
        r.store.debugState(Retention(24, 3))
        page(r.store)
        waitUntil(timeoutMillis = 10_000) { present(choice(RetentionGroup.HISTORY, 60)) }
        onNodeWithTag(choice(RetentionGroup.HISTORY, 60)).performClick()
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.note(RetentionGroup.HISTORY)) }
        waitForIdle()
        val line = onNode(androidx.compose.ui.test.hasText(nl["keep.savedLonger"]), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        val intro = onNodeWithTag(RetentionTags.INTRO, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        assertEquals(intro, line, 1f, "no rule in front of a saved line")
    }

    // ---- the row in Instellingen ----

    private val sessionOn = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""
    private val sessionOff = """{"authEnabled":false,"authenticated":true}"""

    private fun ComposeUiTest.root(session: String, a11y: PlatformA11y? = null, opened: MutableList<String> = mutableListOf(), extra: Map<String, String> = emptyMap(), gates: Map<String, CompletableDeferred<Unit>> = emptyMap()) = setContent {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/auth/session" to session, path to """{"history":24,"chats":3}""") + extra, gates = gates))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-18" }, minuteOfDay = { 12 * 60 }).also { it.auth.start() }
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ route, _ -> opened += route }, {})) {
                val s = host.stores
                SettingsScreen(host.settings, s.sync, s.api, auth = host.auth, coach = s.coach, plan = s.plan, garmin = s.garmin, admin = s.admin, app = s)
            }
        }
    }

    private fun above(a11y: PlatformA11y?, session: String) = runDesktopComposeUiTest(393, if (a11y == null) 3200 else 9000) {
        val opened = mutableListOf<String>()
        root(session, a11y, opened)
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.ROW) }
        waitForIdle()
        if (session == sessionOn) {
            waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.ROW_EXPORT) }
            assertTrue(top(RetentionTags.ROW) < top(OwnDataTags.ROW_EXPORT), "Hoe lang bewaren sits above Je gegevens downloaden")
        }
        // Design review (app-46 item 3): card 1 = Laatst opgehaald + Nu ophalen + its note; 16 pt; card 2 = the own-data rows.
        val note = onNodeWithTag(SettingsRootTags.SYNC_NOTE).fetchSemanticsNode().boundsInRoot
        val card = onNodeWithTag(SettingsRootTags.OWN_DATA_CARD).fetchSemanticsNode().boundsInRoot
        val density = onNodeWithTag(SettingsRootTags.OWN_DATA_CARD).fetchSemanticsNode().layoutInfo.density.density
        assertTrue(note.top >= onNodeWithText(Lang.NL.v4.fetchNow, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom - 1f, "the note stands under Nu ophalen")
        // Item 1: the line between Laatst opgehaald and Nu ophalen is inset like the rows' lines (16 at the default size, flat at AX5).
        val line = onNodeWithTag(SettingsRootTags.SYNC_LINE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val inset = if (a11y == null) 16f * density else 0f
        assertEquals(card.left + inset, line.left, 1f, "the line starts at the list inset")
        assertEquals(card.right - inset, line.right, 1f, "and ends at the list inset")
        assertTrue(card.top >= note.bottom + 16f * density - 1f, "the own-data card stands 16 below the note: note $note card $card")
        // The first row of a card sits 1 pt above its top (its hairline is hidden by the shift); the list clips above and below only in the draw (left and right are open for the ring, #217), so its bounds are not cut to the card.
        val hidden = density
        assertTrue(top(RetentionTags.ROW) >= card.top - hidden && (session != sessionOn || top(OwnDataTags.ROW_EXPORT) >= card.top - hidden), "the rows are in the second card")
        if (session != sessionOn) {
            assertFalse(present(OwnDataTags.ROW_EXPORT), "no download row with login off")
        }
        onNodeWithTag(RetentionTags.ROW, useUnmergedTree = true).performClick()
        assertEquals(listOf("settings-retention"), opened)
    }

    @Test
    fun `the own data card stands under Nu ophalen with the retention row above the download row at the default size`() = above(null, sessionOn)

    @Test
    fun `the own data card stands under Nu ophalen with the retention row above the download row at AX5`() = above(PlatformA11y.Ax5, sessionOn)

    @Test
    fun `the retention row is there with login off and opens the page`() = above(null, sessionOff)

    @Test
    fun `the retention row says what is kept once the read is in and nothing before`() = runDesktopComposeUiTest(393, 3200) {
        val gate = CompletableDeferred<Unit>()
        root(sessionOn, gates = mapOf(path to gate))
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.ROW) }
        waitForIdle()
        assertEquals(nl["keep.title"], spoken(RetentionTags.ROW), "no value while loading")
        gate.complete(Unit)
        val want = nl["keep.title"] + ", " + dev.opencoach.mobile.text.RetentionText.rowValue(Retention(24, 3), Lang.NL)
        waitUntil(timeoutMillis = 10_000) { spoken(RetentionTags.ROW) == want }
    }
}
