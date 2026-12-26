package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.routes
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.RetentionStore
import dev.opencoach.mobile.state.RoutesStore
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_CANCEL_TAG
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_VERB_TAG
import dev.opencoach.mobile.ui.screens.settings.RetentionPage
import dev.opencoach.mobile.ui.screens.settings.RetentionTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0046 section 2.3 (#41) on the page "Hoe lang bewaren": the switch "Routes bewaren" as ONE element for VoiceOver (title and note, state), the
 * question before turning off (Annuleren first, the card takes the focus), busy, a failed write, the demo, an older server (no row), a failed read
 * (one line with "Opnieuw", no switch) and leaving the page. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class RoutesSwitchUiTest {
    private val w = Lang.NL.routes
    private val path = "/api/account/routes"
    private val retentionPath = "/api/account/retention"

    private class Rig(val routes: RoutesStore, val retention: RetentionStore, val writes: MutableList<String>, val answers: MutableMap<String, String>)

    private fun rig(
        on: Boolean? = true,
        put: String? = null,
        read: String? = null,
        gates: Map<String, CompletableDeferred<Unit>> = emptyMap(),
        hold: Boolean = true,
    ): Rig {
        val writes = mutableListOf<String>()
        val answers = mutableMapOf(
            retentionPath to """{"history":24,"chats":3}""",
            path to (read ?: """{"on":${on ?: true}}"""),
        )
        if (put != null) answers["PUT $path"] = put
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = answers, writes = writes, gates = gates))
        val scope = CoroutineScope(Dispatchers.Default)
        val routes = RoutesStore(scope, api)
        if (hold && on != null) routes.debugState(on)
        return Rig(routes, RetentionStore(scope, api), writes, answers)
    }

    private fun ComposeUiTest.page(r: Rig, visible: MutableState<Boolean>? = null) = setContent {
        GcTheme(darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL) { if (visible?.value != false) RetentionPage(r.retention, {}, routes = r.routes) }
        }
    }

    private fun ComposeUiTest.present(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun ComposeUiTest.switchPresent() = onAllNodes(isToggleable()).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.loaded() = waitUntil(timeoutMillis = 10_000) { present(RetentionTags.NEVER) }
    private fun ComposeUiTest.lineText(tag: String): String =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(",") { it.text }

    // ---- the switch: on, off, one element ----

    @Test
    fun `the switch is drawn on as one element that says title and note`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = true)
        page(r)
        loaded()
        assertEquals(1, onAllNodes(isToggleable()).fetchSemanticsNodes().size)
        onNode(isToggleable()).assertIsOn()
        val node = onNode(isToggleable()).fetchSemanticsNode()
        assertEquals(listOf("${w["routes.title"]}. ${w["routes.note"]}"), node.config.getOrNull(SemanticsProperties.ContentDescription))
        assertEquals(androidx.compose.ui.semantics.Role.Switch, node.config.getOrNull(SemanticsProperties.Role))
        assertEquals(0, onAllNodesWithText(w["routes.title"]).fetchSemanticsNodes().size, "title and note are not separate elements")
        assertEquals(0, onAllNodesWithText(w["routes.note"]).fetchSemanticsNodes().size)
    }

    @Test
    fun `the switch is drawn off when the server holds off`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = false)
        page(r)
        loaded()
        onNode(isToggleable()).assertIsOff()
    }

    @Test
    fun `the switch is read from the server when the page opens`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = false, hold = false)
        page(r)
        waitUntil(timeoutMillis = 10_000) { switchPresent() }
        onNode(isToggleable()).assertIsOff()
    }

    @Test
    fun `the switch stands above the sentence that nothing is ever deleted`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = true)
        page(r)
        loaded()
        assertTrue(top(RetentionTags.ROUTES) < top(RetentionTags.NEVER), "the switch is above keep.never")
        assertTrue(top(RetentionTags.group(dev.opencoach.mobile.text.RetentionGroup.CHATS)) < top(RetentionTags.ROUTES), "the switch is below the two groups")
    }

    // ---- older server, failed read ----

    @Test
    fun `an older server draws no row and no line`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = null, read = """404 {"status":404}""", hold = false)
        page(r)
        loaded()
        Thread.sleep(400) // the read answers on another thread; an older server must stay silent after it

        waitForIdle()
        assertFalse(switchPresent())
        assertFalse(present(RetentionTags.ROUTES))
        assertFalse(present(RetentionTags.ROUTES_READ_ERROR))
    }

    @Test
    fun `a failed read draws one line with Opnieuw and no switch and Opnieuw brings the switch`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = null, read = "500 {}", hold = false)
        page(r)
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.ROUTES_READ_ERROR) }
        assertFalse(switchPresent())
        assertTrue(onAllNodesWithText(Lang.NL.v4.retry).fetchSemanticsNodes().isNotEmpty(), "Opnieuw is there")
        r.answers[path] = """{"on":true}"""
        onAllNodesWithText(Lang.NL.v4.retry)[0].performClick()
        waitUntil(timeoutMillis = 10_000) { switchPresent() }
        onNode(isToggleable()).assertIsOn()
        assertFalse(present(RetentionTags.ROUTES_READ_ERROR))
    }

    @Test
    fun `a failed read of the periods still draws the switch under that error`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = true)
        r.answers[retentionPath] = "500 {}"
        page(r)
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.READ_ERROR) }
        waitUntil(timeoutMillis = 10_000) { switchPresent() }
        onNode(isToggleable()).assertIsOn()
        assertTrue(top(RetentionTags.READ_ERROR) < top(RetentionTags.ROUTES), "the switch stands under the error of the periods")
    }

    @Test
    fun `the failed read of the routes has the title of the switch above its line`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = null, read = "500 {}", hold = false)
        page(r)
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.ROUTES_READ_ERROR) }
        assertTrue(top(RetentionTags.ROUTES_HEADER) < top(RetentionTags.ROUTES_READ_ERROR), "the title is above the line")
        assertEquals(1, onAllNodesWithText(w["routes.title"], useUnmergedTree = true).fetchSemanticsNodes().size, "the title is said once")
    }

    @Test
    fun `the switch stands at least 12 under the last group`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = true)
        page(r)
        loaded()
        val chats = onNodeWithTag(RetentionTags.group(dev.opencoach.mobile.text.RetentionGroup.CHATS), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val gap = top(RetentionTags.ROUTES) - chats.bottom
        assertTrue(gap >= 12f + 8f, "gap $gap: the page's own 8 plus the 12 of the switch")
    }

    // ---- turning on ----

    @Test
    fun `turning on sends at once with no question and the switch moves on the answer`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = false, put = """{"on":true}""")
        page(r)
        loaded()
        onNode(isToggleable()).performClick()
        waitUntil(timeoutMillis = 10_000) { r.writes.isNotEmpty() }
        assertEquals(listOf("PUT $path {\"on\":true}"), r.writes)
        waitUntil(timeoutMillis = 10_000) { r.routes.on.value == true && !r.routes.busy.value }
        waitForIdle()
        onNode(isToggleable()).assertIsOn()
        assertFalse(present(RetentionTags.ROUTES_CARD))
    }

    // ---- turning off ----

    @Test
    fun `turning off opens the question and sends nothing and the card takes the focus`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = true)
        page(r)
        loaded()
        onNode(isToggleable()).performClick()
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.ROUTES_CARD) }
        waitForIdle()
        assertTrue(r.writes.isEmpty())
        onNode(isToggleable()).assertIsOn()
        onNodeWithTag(RetentionTags.ROUTES_CARD).assertIsFocused()
        assertTrue(onAllNodesWithText(w["routes.confirm"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the question is said")
        assertTrue(onAllNodesWithText(w["routes.confirmVerb"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the verb is said")
    }

    @Test
    fun `Annuleren comes before the verb and closes the question without sending`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = true)
        page(r)
        loaded()
        onNode(isToggleable()).performClick()
        waitUntil(timeoutMillis = 10_000) { present(CONFIRM_CANCEL_TAG) }
        val cancel = onNodeWithTag(CONFIRM_CANCEL_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val verb = onNodeWithTag(CONFIRM_VERB_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(cancel.left < verb.left || cancel.bottom <= verb.top, "Annuleren comes first: $cancel vs $verb")
        onNodeWithTag(CONFIRM_CANCEL_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { !present(RetentionTags.ROUTES_CARD) }
        assertTrue(r.writes.isEmpty())
        onNode(isToggleable()).assertIsOn()
    }

    @Test
    fun `the verb sends on false with confirmed true and the switch moves after the answer`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = true, put = """{"on":false}""")
        page(r)
        loaded()
        onNode(isToggleable()).performClick()
        waitUntil(timeoutMillis = 10_000) { present(CONFIRM_VERB_TAG) }
        onNodeWithTag(CONFIRM_VERB_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { r.writes.isNotEmpty() }
        assertEquals(listOf("PUT $path {\"on\":false,\"confirmed\":true}"), r.writes)
        waitUntil(timeoutMillis = 10_000) { !present(RetentionTags.ROUTES_CARD) }
        onNode(isToggleable()).assertIsOff()
    }

    @Test
    fun `while a write runs the switch and the verb are disabled and a second tap sends nothing`() = runDesktopComposeUiTest(393, 2600) {
        val gate = CompletableDeferred<Unit>()
        val r = rig(on = true, put = """{"on":false}""", gates = mapOf(path to gate))
        page(r)
        loaded()
        onNode(isToggleable()).performClick()
        waitUntil(timeoutMillis = 10_000) { present(CONFIRM_VERB_TAG) }
        onNodeWithTag(CONFIRM_VERB_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { r.routes.busy.value }
        waitForIdle()
        onNode(isToggleable()).assertIsNotEnabled()
        onNodeWithTag(CONFIRM_VERB_TAG).assertIsNotEnabled()
        onNodeWithTag(CONFIRM_CANCEL_TAG).assertIsNotEnabled()
        onNodeWithTag(CONFIRM_VERB_TAG).performClick()
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { !r.routes.busy.value }
        assertEquals(1, r.writes.size)
    }

    // ---- a failed write, the demo ----

    @Test
    fun `a failed write keeps the switch on and says one line and closes the question`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = true, put = "500 {}")
        page(r)
        loaded()
        onNode(isToggleable()).performClick()
        waitUntil(timeoutMillis = 10_000) { present(CONFIRM_VERB_TAG) }
        onNodeWithTag(CONFIRM_VERB_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.ROUTES_LINE) }
        assertFalse(present(RetentionTags.ROUTES_CARD))
        onNode(isToggleable()).assertIsOn()
    }

    @Test
    fun `the demo refuses turning off with its own line and the switch stays`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = true, put = """403 {"status":403,"code":"DEMO_READ_ONLY"}""")
        page(r)
        loaded()
        onNode(isToggleable()).performClick()
        waitUntil(timeoutMillis = 10_000) { present(CONFIRM_VERB_TAG) }
        onNodeWithTag(CONFIRM_VERB_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.ROUTES_LINE) }
        assertTrue(lineText(RetentionTags.ROUTES_LINE).contains(Lang.NL.forms["err.DEMO_READ_ONLY"]), lineText(RetentionTags.ROUTES_LINE))
        onNode(isToggleable()).assertIsOn()
    }

    // ---- leaving the page ----

    @Test
    fun `leaving the page closes the question and forgets the value`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(on = true)
        val visible = mutableStateOf(true)
        page(r, visible)
        loaded()
        onNode(isToggleable()).performClick()
        waitUntil(timeoutMillis = 10_000) { present(RetentionTags.ROUTES_CARD) }
        visible.value = false
        waitForIdle()
        assertFalse(r.routes.asking.value)
        assertNull(r.routes.on.value)
    }
}
