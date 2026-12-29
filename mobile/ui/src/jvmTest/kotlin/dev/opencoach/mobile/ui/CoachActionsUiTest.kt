package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.plan.CoachActionTags
import dev.opencoach.mobile.ui.screens.plan.CoachChatScreen
import dev.opencoach.mobile.ui.screens.plan.CoachLinkRoutes
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0025 §5-§7 in the Coach tab: the action card (title, lines, the server's two labels, busy, the DONE line), the link button and
 * its route, and the keyboard that goes away on a tap or a drag on the transcript. JSON = the ADR's card shape.
 */
@OptIn(ExperimentalTestApi::class)
class CoachActionsUiTest {
    private class Shell {
        val pushed = mutableListOf<Pair<String, String>>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
    }

    private fun card(status: String, doneText: String?) = """
        {"id":7,"kind":"FOOD_LOG","status":"$status","title":"Eten loggen · ontbijt, vandaag",
         "lines":["Havermout · 60 g · 220 kcal","Samen 220 kcal, 8 g eiwit"],"confirmLabel":"Toevoegen","dismissLabel":"Niet nu",
         "doneText":${if (doneText == null) "null" else "\"$doneText\""},"refresh":["food"]}"""

    private fun messages(status: String, doneText: String?) = """
        {"messages":[
          {"id":1,"role":"USER","text":"Ik at havermout","createdAt":"2026-12-01T07:00:00Z","proposalIds":[],"actions":[],"links":[]},
          {"id":2,"role":"COACH","text":"Ik heb het klaargezet.","createdAt":"2026-12-01T07:00:05Z","proposalIds":[],
           "actions":[${card(status, doneText)}],"links":[{"route":"food:2026-12-01","label":"Open Eten"},{"route":"nonsense","label":"Onbekend"}]}
        ],"hasMore":false}"""

    @Composable
    private fun Native(shell: Shell, routes: Map<String, String>, seen: MutableList<String>? = null, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, seen = seen))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides shell.nav) { content(host) }
        }
    }

    @Composable
    private fun Chat(h: AppHost) = CoachChatScreen(h.stores.chat, h.stores.plan, h.stores.coach, onBack = null, onOpenSettings = {}, focusRequest = h.pages.chatFocus)

    @Test
    fun `an open card shows its title lines and both server labels and accepting it shows the done line without buttons`() = runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        val seen = mutableListOf<String>()
        setContent {
            Native(shell, mapOf("/api/coach/messages" to messages("OPEN", null), "POST /api/coach/actions/7/accept" to """{"action":${card("DONE", "Toegevoegd bij ontbijt.")}}"""), seen) { h -> Chat(h) }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(CoachActionTags.card(7)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Eten loggen · ontbijt, vandaag").assertIsDisplayed()
        onNodeWithText("Havermout · 60 g · 220 kcal").assertIsDisplayed()
        onNodeWithText("Samen 220 kcal, 8 g eiwit").assertIsDisplayed()
        onNodeWithText("Niet nu").assertIsDisplayed()
        onNodeWithText("Toevoegen").performClick()
        // The line draws "✓ Toegevoegd bij ontbijt." and says "Toegevoegd bij ontbijt." (#293: no mark in speech).
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText0("Toegevoegd bij ontbijt.") }
        assertTrue(!onAllNodesWithText0("✓ Toegevoegd bij ontbijt."), "the mark is not in what is spoken")
        onNodeWithText("Toevoegen").assertDoesNotExist()
        onNodeWithText("Niet nu").assertDoesNotExist()
        assertEquals(1, seen.count { it == "/api/coach/actions/7/accept" })
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithText0(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()

    /** #154: the FEEL card of the contract fixture (ADR 0025 A24) is drawn and its Opslaan accepts it. */
    @Test
    fun `the feel card shows what will be stored and Opslaan accepts it`() = runDesktopComposeUiTest(393, 852) {
        val fixtures = java.io.File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
        val done = """{"action":{"id":71,"kind":"FEEL","status":"DONE","title":"Hoe ging het? · Hardlopen, gisteren","lines":["Ging goed"],
            "confirmLabel":"Opslaan","dismissLabel":"Niet nu","doneText":"Opgeslagen bij je training.","refresh":["today"]}}"""
        val seen = mutableListOf<String>()
        setContent {
            Native(Shell(), mapOf("/api/coach/messages" to java.io.File(fixtures, "coach-feel-messages.json").readText(), "POST /api/coach/actions/71/accept" to done), seen) { h -> Chat(h) }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(CoachActionTags.card(71)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Hoe ging het? · Hardlopen, gisteren").assertIsDisplayed()
        onNodeWithText("Ging goed").assertIsDisplayed()
        onNodeWithText("Niet nu").assertIsDisplayed()
        onNodeWithText("Opslaan").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText0("Opgeslagen bij je training.") }
        onNodeWithText("Opslaan").assertDoesNotExist()
        onNodeWithText("Niet nu").assertDoesNotExist()
        assertEquals(1, seen.count { it == "/api/coach/actions/71/accept" })
    }

    @Test
    fun `a decided card shows its server text and no buttons`() {
        for ((status, text, shown) in listOf(
            // Drawn "✓ Toegevoegd bij ontbijt."; spoken without the mark (#293).
            Triple("DONE", "Toegevoegd bij ontbijt.", "Toegevoegd bij ontbijt."),
            Triple("DISMISSED", "Niet gedaan.", "Niet gedaan."),
            Triple("FAILED", "Dit lukte niet meer; er is niets veranderd.", "Dit lukte niet meer; er is niets veranderd."),
        )) runDesktopComposeUiTest(393, 852) {
            setContent { Native(Shell(), mapOf("/api/coach/messages" to messages(status, text))) { h -> Chat(h) } }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText0(shown) }
            assertTrue(!onAllNodesWithText0("✓ $shown"), "no mark is spoken")
            onNodeWithText("Toevoegen").assertDoesNotExist()
            onNodeWithText("Niet nu").assertDoesNotExist()
        }
    }

    @Test
    fun `a failed accept shows the generic error line and keeps both buttons`() = runDesktopComposeUiTest(393, 852) {
        setContent {
            Native(Shell(), mapOf("/api/coach/messages" to messages("OPEN", null), "POST /api/coach/actions/7/accept" to """500 {"code":"BOOM"}""")) { h -> Chat(h) }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText0("Toevoegen") }
        onNodeWithText("Toevoegen").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText0("Niet opgeslagen · Opnieuw") }
        onNodeWithText("Toevoegen").assertIsDisplayed()
        onNodeWithText("Niet nu").assertIsDisplayed()
    }

    @Test
    fun `a link button asks the shell for its route and an unknown route has no button`() = runDesktopComposeUiTest(393, 852) {
        val shell = Shell()
        setContent { Native(shell, mapOf("/api/coach/messages" to messages("OPEN", null))) { h -> Chat(h) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText0("Open Eten") }
        assertEquals(1, onAllNodesWithTag(CoachActionTags.LINK).fetchSemanticsNodes().size)
        onNodeWithText("Onbekend").assertDoesNotExist()
        onNodeWithText("Open Eten").performClick()
        assertEquals(listOf("food" to "2026-12-01"), shell.pushed)
    }

    @Test
    fun `the ADR 0025 routes map to the shell routes`() {
        assertEquals("today" to "", CoachLinkRoutes.shellRoute("today"))
        assertEquals("food" to "", CoachLinkRoutes.shellRoute("food"))
        assertEquals("food" to "2026-11-30", CoachLinkRoutes.shellRoute("food:2026-11-30"))
        for (k in listOf("week", "weight", "days", "workouts", "journal", "strength")) assertEquals(k to "", CoachLinkRoutes.shellRoute(k))
        assertEquals("workout" to "99002077900", CoachLinkRoutes.shellRoute("workout:99002077900"))
        assertEquals("settings-sheet" to "coach", CoachLinkRoutes.shellRoute("settings:coach"))
        assertNull(CoachLinkRoutes.shellRoute("food:tomorrow"))
        assertNull(CoachLinkRoutes.shellRoute("workout:abc"))
        assertNull(CoachLinkRoutes.shellRoute("admin"))
    }

    // ---- Keyboard (user, 2026-11-30): like Messages, a tap on the transcript and a drag on it put the keyboard away ----

    private fun androidx.compose.ui.test.ComposeUiTest.focusComposer(host: () -> AppHost?) {
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        host()?.pages?.chatFocus?.value = true
        waitUntil(timeoutMillis = 10_000) { host()?.pages?.chatFocus?.value == false }
        waitForIdle()
        onAllNodes(hasSetTextAction()).onFirst().assertIsFocused()
    }

    @Test
    fun `a tap on the transcript clears the composer focus`() = runDesktopComposeUiTest(393, 852) {
        var host: AppHost? = null
        setContent { Native(Shell(), mapOf("/api/coach/messages" to messages("DONE", "Toegevoegd bij ontbijt."))) { h -> host = h; Chat(h) } }
        focusComposer { host }
        onNodeWithText("Ik heb het klaargezet.", useUnmergedTree = true).performClick()
        waitForIdle()
        onAllNodes(hasSetTextAction()).onFirst().assertIsNotFocused()
    }

    @Test
    fun `dragging the transcript down clears the composer focus`() = runDesktopComposeUiTest(393, 852) {
        var host: AppHost? = null
        setContent { Native(Shell(), mapOf("/api/coach/messages" to messages("DONE", "Toegevoegd bij ontbijt."))) { h -> host = h; Chat(h) } }
        focusComposer { host }
        onNodeWithText("Ik heb het klaargezet.", useUnmergedTree = true).performTouchInput { swipeDown(startY = top + 5f, endY = top + 200f) }
        waitForIdle()
        onAllNodes(hasSetTextAction()).onFirst().assertIsNotFocused()
    }

    @Test
    fun `a tap in the composer keeps its focus`() = runDesktopComposeUiTest(393, 852) {
        var host: AppHost? = null
        setContent { Native(Shell(), mapOf("/api/coach/messages" to messages("DONE", "Toegevoegd bij ontbijt."))) { h -> host = h; Chat(h) } }
        focusComposer { host }
        // The field itself keeps the focus when it is tapped.
        onAllNodes(hasSetTextAction()).onFirst().performClick()
        waitForIdle()
        onAllNodes(hasSetTextAction()).onFirst().assertIsFocused()
    }
}
