package dev.garmincoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.auth.InMemoryTokenStore
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.auth
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.state.LoginError
import dev.garmincoach.mobile.state.AuthStore
import dev.garmincoach.mobile.ui.screens.login.LoginScreen
import dev.garmincoach.mobile.ui.screens.login.LoginTags
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0044 D10 and D11 on the login screen: the empty server field shows its placeholder (never as a value), "Probeer de demo" sits directly below
 * "Inloggen" with its one subline, and a demo that is not there puts the fields back. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class LoginDemoUiTest {
    private val anonymous = """{"authEnabled":true,"authenticated":false,"user":null}"""
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun isButton(label: String) = SemanticsMatcher("button $label") { n ->
        n.config.getOrNull(SemanticsProperties.Role) == Role.Button && n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
    }

    private class Rig(val auth: AuthStore, val settings: AppSettings, val hosts: MutableList<String>)

    /** A fresh install (no stored server) or one with [stored]; the server answers an anonymous session and, for the demo host, holds it until [gate] is done. */
    private fun rig(
        stored: String? = null,
        gate: CompletableDeferred<Unit>? = null,
        initial: AuthState = AuthState.LoginRequired(),
        /** The session carries a demo block and every login answers 401 (a demo whose login fails). */
        demoBlock: Boolean = false,
    ): Rig {
        val settings = AppSettings(InMemoryStore(buildMap { if (stored != null) put(AppSettings.SERVER_URL, stored); put(AppSettings.LANG, "nl") }))
        val tokens = InMemoryTokenStore()
        val hosts = mutableListOf<String>()
        val client = HttpClient(MockEngine { req ->
            hosts += req.url.host
            gate?.await()
            when {
                req.url.encodedPath == "/api/auth/login" -> respond("""{"type":"about:blank","title":"Unauthorized","status":401,"code":"INVALID_CREDENTIALS"}""", HttpStatusCode.Unauthorized, json)
                demoBlock -> respond("""{"authEnabled":true,"authenticated":false,"user":null,"demo":{"username":"demo","password":"Vr1jdag-Demo-2026"}}""", HttpStatusCode.OK, json)
                else -> respond(anonymous, HttpStatusCode.OK, json)
            }
        })
        val auth = AuthStore(CoroutineScope(Dispatchers.Unconfined), settings, tokens, { GarminCoachApi(it, client, tokens) }, initial = initial)
        return Rig(auth, settings, hosts)
    }

    private fun ComposeUiTest.show(r: Rig, lang: Lang = Lang.NL, a11y: PlatformA11y? = null) = setContent {
        GcTheme(darkOverride = false, a11yOverride = a11y) { CompositionLocalProvider(LocalLang provides lang) { LoginScreen(r.auth, r.settings) } }
    }

    private fun ComposeUiTest.serverText() = onNodeWithContentDescription("Server").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text

    private fun placeOnPage(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, 852) {
        show(rig(), a11y = a11y)
        waitForIdle()
        val primary = onNode(isButton("Inloggen")).fetchSemanticsNode().boundsInRoot
        val demo = onNode(isButton("Probeer de demo")).fetchSemanticsNode().boundsInRoot
        val sub = onNodeWithTag(LoginTags.DEMO_SUB).fetchSemanticsNode().boundsInRoot
        val label = "at ${if (a11y == null) "the default size" else "AX5"}"
        assertTrue(demo.top >= primary.bottom, "$label: the demo button is below the Primary (primary bottom ${primary.bottom}, demo top ${demo.top})")
        assertTrue(demo.top - primary.bottom < 48f, "$label: directly below, with only the gap (${demo.top - primary.bottom})")
        assertTrue(sub.top >= demo.bottom, "$label: the subline is below the demo button")
        assertEquals("Gedeeld account, verzonnen gegevens, elke nacht gewist.", onNodeWithTag(LoginTags.DEMO_SUB).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.single()?.text)
    }

    @Test
    fun `the demo button sits directly below Inloggen with its subline at the default size`() = placeOnPage(null)

    @Test
    fun `the demo button sits directly below Inloggen with its subline at AX5`() = placeOnPage(PlatformA11y.Ax5)

    @Test
    fun `an empty server field shows the placeholder as a hint and not as a value`() = runDesktopComposeUiTest(393, 852) {
        show(rig())
        waitForIdle()
        // The hint is silent for screen readers (clearAndSetSemantics, as FoodParts): only its tag is in the tree; its words are pinned by DemoWordsParityTest.
        assertEquals(1, onAllNodesWithTag(LoginTags.SERVER_PLACEHOLDER, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(null, onNodeWithTag(LoginTags.SERVER_PLACEHOLDER, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text), "no text for a reader")
        assertEquals("", serverText(), "the field's value is empty")
        onNodeWithContentDescription("Server").performTextReplacement("typed.example.nl")
        waitForIdle()
        assertEquals(0, onAllNodesWithTag(LoginTags.SERVER_PLACEHOLDER, useUnmergedTree = true).fetchSemanticsNodes().size, "typing removes the hint")
    }

    @Test
    fun `a stored server shows no placeholder`() = runDesktopComposeUiTest(393, 852) {
        show(rig(stored = "https://mine.example.nl"))
        waitForIdle()
        assertEquals("https://mine.example.nl", serverText())
        assertEquals(0, onAllNodesWithTag(LoginTags.SERVER_PLACEHOLDER, useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `the English placeholder is the same address`() = runDesktopComposeUiTest(393, 852) {
        show(rig(), Lang.EN)
        waitForIdle()
        onNode(isButton("Try the demo")).assertExists()
        assertTrue(onAllNodesWithTag(LoginTags.SERVER_PLACEHOLDER, useUnmergedTree = true).fetchSemanticsNodes().size == 1)
    }

    @Test
    fun `a demo without a block shows its line and puts the typed server back`() = runDesktopComposeUiTest(393, 852) {
        val r = rig()
        show(r)
        waitForIdle()
        onNodeWithContentDescription("Server").performTextReplacement("typed.example.nl")
        onNode(isButton("Probeer de demo")).performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("Server")).fetchSemanticsNodes().isNotEmpty() && r.hosts.isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { r.auth.demoFailed.value }
        waitForIdle()
        onNodeWithText("De demo is nu niet bereikbaar. Probeer het later opnieuw.").assertExists()
        assertEquals("typed.example.nl", serverText(), "the fields keep what the person typed")
        assertEquals(listOf("demo.opencoach.nl"), r.hosts, "the one session read went to the demo address")
        assertEquals("", r.settings.serverUrl.value, "nothing was stored as the server")
    }

    @Test
    fun `while the demo logs in the field shows the demo address and a second tap sends nothing`() = runDesktopComposeUiTest(393, 852) {
        val gate = CompletableDeferred<Unit>()
        val r = rig(gate = gate)
        show(r)
        waitForIdle()
        onNode(isButton("Probeer de demo")).performClick()
        waitUntil(timeoutMillis = 5_000) { r.hosts.size == 1 }
        waitForIdle()
        assertEquals("https://demo.opencoach.nl", serverText())
        assertEquals(true, (r.auth.state.value as AuthState.LoginRequired).busy)
        onNode(isButton("Probeer de demo")).performClick()
        waitForIdle()
        assertEquals(1, r.hosts.size, "a tap while busy sends no second request")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { (r.auth.state.value as? AuthState.LoginRequired)?.busy == false }
    }

    private fun stateOf(n: androidx.compose.ui.semantics.SemanticsNode) = n.config.getOrNull(SemanticsProperties.StateDescription)

    @Test
    fun `while the demo runs only the demo button shows busy and neither button is dimmed`() = runDesktopComposeUiTest(393, 852) {
        val gate = CompletableDeferred<Unit>()
        val r = rig(gate = gate)
        show(r)
        waitForIdle()
        assertEquals(null, stateOf(onNode(isButton("Inloggen")).fetchSemanticsNode()))
        onNode(isButton("Probeer de demo")).performClick()
        waitUntil(timeoutMillis = 5_000) { r.hosts.size == 1 }
        waitForIdle()
        assertEquals("Inloggen…", stateOf(onNode(isButton("Probeer de demo")).fetchSemanticsNode()), "the tapped button carries the busy state")
        assertEquals(null, stateOf(onNode(isButton("Inloggen")).fetchSemanticsNode()), "the Primary was not tapped")
        assertEquals(false, onNode(isButton("Probeer de demo")).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled), "the tapped button is not dimmed")
        assertEquals(false, onNode(isButton("Inloggen")).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled), "the Primary is not dimmed")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { (r.auth.state.value as? AuthState.LoginRequired)?.busy == false }
    }

    @Test
    fun `while Inloggen runs only the Primary shows busy`() = runDesktopComposeUiTest(393, 852) {
        val gate = CompletableDeferred<Unit>()
        val r = rig(stored = "https://mine.example.nl", gate = gate)
        show(r)
        waitForIdle()
        onNodeWithContentDescription("Gebruikersnaam").performTextReplacement("sanne")
        onNodeWithContentDescription("Wachtwoord").performTextReplacement("pw")
        onNode(isButton("Inloggen")).performClick()
        waitUntil(timeoutMillis = 5_000) { r.hosts.isNotEmpty() }
        waitForIdle()
        assertEquals("Inloggen…", stateOf(onNode(isButton("Inloggen")).fetchSemanticsNode()))
        assertEquals(null, stateOf(onNode(isButton("Probeer de demo")).fetchSemanticsNode()), "the demo button was not tapped")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { (r.auth.state.value as? AuthState.LoginRequired)?.busy == false }
    }

    // Tall at AX5 so the demo button is in view and tappable (the page scrolls there, as in the tall snapshots).
    private fun failureStaysUnderTheButton(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, if (a11y == null) 852 else 2400) {
        val r = rig()
        show(r, a11y = a11y)
        waitForIdle()
        val label = if (a11y == null) "the default size" else "AX5"
        val primaryBefore = onNode(isButton("Inloggen")).fetchSemanticsNode().boundsInRoot.top
        val demoBefore = onNode(isButton("Probeer de demo")).fetchSemanticsNode().boundsInRoot.top
        onNode(isButton("Probeer de demo")).performClick()
        waitUntil(timeoutMillis = 5_000) { r.auth.demoFailed.value }
        waitForIdle()
        val demo = onNode(isButton("Probeer de demo")).fetchSemanticsNode().boundsInRoot
        assertEquals(primaryBefore, onNode(isButton("Inloggen")).fetchSemanticsNode().boundsInRoot.top, "$label: the Primary stays in place")
        assertEquals(demoBefore, demo.top, "$label: the demo button stays in place")
        val result = onNodeWithTag(LoginTags.DEMO_RESULT).fetchSemanticsNode().boundsInRoot
        assertTrue(result.top >= demo.bottom, "$label: the failure sits under the demo button")
        assertEquals(0, onAllNodesWithTag(LoginTags.DEMO_SUB).fetchSemanticsNodes().size, "$label: it replaces the subline")
        assertEquals(1, onAllNodesWithText("De demo is nu niet bereikbaar. Probeer het later opnieuw.").fetchSemanticsNodes().size, "$label: said once, not also above the Primary")
        assertEquals(0, onAllNodesWithText("Opnieuw proberen").fetchSemanticsNodes().size, "$label: no retry verb")
    }

    @Test
    fun `a demo whose login fails with 401 puts back the typed server and the typed username`() = runDesktopComposeUiTest(393, 852) {
        val r = rig(demoBlock = true)
        show(r)
        waitForIdle()
        onNodeWithContentDescription("Server").performTextReplacement("typed.example.nl")
        onNodeWithContentDescription("Gebruikersnaam").performTextReplacement("sanne")
        onNode(isButton("Probeer de demo")).performClick()
        waitUntil(timeoutMillis = 5_000) { r.auth.demoFailed.value }
        waitForIdle()
        assertEquals("typed.example.nl", serverText(), "the typed server is back")
        assertEquals("sanne", onNodeWithContentDescription("Gebruikersnaam").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text, "the typed username is back, not demo")
        assertEquals("", r.settings.serverUrl.value, "the demo address is not stored")
    }

    @Test
    fun `the first edit after a failed demo brings the subline back`() = runDesktopComposeUiTest(393, 852) {
        val r = rig()
        show(r)
        waitForIdle()
        onNode(isButton("Probeer de demo")).performClick()
        waitUntil(timeoutMillis = 5_000) { r.auth.demoFailed.value }
        waitForIdle()
        assertEquals(1, onAllNodesWithTag(LoginTags.DEMO_RESULT).fetchSemanticsNodes().size, "the failure shows")
        assertEquals(0, onAllNodesWithTag(LoginTags.DEMO_SUB).fetchSemanticsNodes().size, "the subline is replaced")
        onNodeWithContentDescription("Gebruikersnaam").performTextReplacement("sanne")
        waitForIdle()
        assertEquals(1, onAllNodesWithTag(LoginTags.DEMO_SUB).fetchSemanticsNodes().size, "the subline is back after the edit")
        assertEquals(0, onAllNodesWithText("De demo is nu niet bereikbaar. Probeer het later opnieuw.").fetchSemanticsNodes().size, "the failure line is gone")
    }

    /** D17d: the line above the Primary and the demo button stay exactly where they were at the tap, during the run and after the failure. */
    private fun lineAbovePrimaryStays(prior: LoginError, canRetry: Boolean, a11y: PlatformA11y?) = runDesktopComposeUiTest(393, if (a11y == null) 852 else 2400) {
        val gate = CompletableDeferred<Unit>()
        val r = rig(gate = gate, initial = AuthState.LoginRequired(prior, canRetry = canRetry))
        show(r, a11y = a11y)
        waitForIdle()
        val label = "${prior.kind} retry=$canRetry at ${if (a11y == null) "the default size" else "AX5"}"
        val words = Lang.NL.auth
        val demoTop = { onNode(isButton("Probeer de demo")).fetchSemanticsNode().boundsInRoot.top }
        val errorShown = { onAllNodesWithText(words.error(prior)).fetchSemanticsNodes().size }
        val verbShown = { onAllNodesWithText(words.retry).fetchSemanticsNodes().size }
        val before = demoTop()
        val errorBefore = errorShown()
        val verbBefore = verbShown()
        assertEquals(1, errorBefore, "$label: the error shows before the tap")
        assertEquals(if (canRetry) 1 else 0, verbBefore, "$label: the verb is there only with canRetry")
        onNode(isButton("Probeer de demo")).performClick()
        waitUntil(timeoutMillis = 5_000) { r.hosts.size == 1 }
        waitForIdle()
        assertEquals(before, demoTop(), "$label: the demo button stays in place during the run")
        assertEquals(errorBefore, errorShown(), "$label: the error stays during the run")
        assertEquals(verbBefore, verbShown(), "$label: the verb stays during the run")
        if (canRetry) {
            onNodeWithText(words.retry).performClick()
            waitForIdle()
            assertEquals(1, r.hosts.size, "$label: the verb ignores a tap while the demo runs")
        }
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { r.auth.demoFailed.value }
        waitForIdle()
        assertEquals(before, demoTop(), "$label: the demo button stays in place after the failure")
        assertEquals(errorBefore, errorShown(), "$label: the same error after the failure")
        assertEquals(verbBefore, verbShown(), "$label: the same verb after the failure")
        assertEquals(1, onAllNodesWithText(words.demoUnreachable).fetchSemanticsNodes().size, "$label: the demo's own line under the demo button")
    }

    private val invalid = LoginError(LoginError.Kind.INVALID_CREDENTIALS)
    private val network = LoginError(LoginError.Kind.NETWORK)

    @Test
    fun `a failed demo leaves an invalid credentials line above the Primary and moves nothing at the default size`() = lineAbovePrimaryStays(invalid, false, null)

    @Test
    fun `a failed demo leaves an invalid credentials line above the Primary and moves nothing at AX5`() = lineAbovePrimaryStays(invalid, false, PlatformA11y.Ax5)

    @Test
    fun `a failed demo leaves a network line and its retry verb above the Primary and moves nothing at the default size`() = lineAbovePrimaryStays(network, true, null)

    @Test
    fun `a failed demo leaves a network line and its retry verb above the Primary and moves nothing at AX5`() = lineAbovePrimaryStays(network, true, PlatformA11y.Ax5)

    @Test
    fun `a failed demo stays under the demo button and nothing above it moves at the default size`() = failureStaysUnderTheButton(null)

    @Test
    fun `a failed demo stays under the demo button and nothing above it moves at AX5`() = failureStaysUnderTheButton(PlatformA11y.Ax5)
}
