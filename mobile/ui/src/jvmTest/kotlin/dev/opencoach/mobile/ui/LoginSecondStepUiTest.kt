package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.second
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.ui.screens.login.LoginScreen
import dev.opencoach.mobile.ui.screens.login.LoginTags
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0049 section 3.6 (#47): the login's code step on the screen, cell by cell of the step table. */
@OptIn(ExperimentalTestApi::class)
class LoginSecondStepUiTest {
    private val url = "https://garmin.example.com"
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")
    private val ok = headersOf(HttpHeaders.ContentType, "application/json")
    private val nl = Lang.NL.second
    private fun refusal(status: Int, code: String) = """{"status":$status,"code":"$code"}"""

    private class Rig(val auth: AuthStore, val settings: AppSettings, val bodies: MutableList<String>)

    /** The login answers by the number of the attempt (1-based) from [answers]; the last one repeats. */
    private fun rig(answers: List<Pair<HttpStatusCode, String>>, gate: CompletableDeferred<Unit>? = null, initial: AuthState = AuthState.LoginRequired()): Rig {
        val bodies = mutableListOf<String>()
        val tokens = InMemoryTokenStore().also { it.useServer(url) }
        val settings = AppSettings(InMemoryStore(mutableMapOf(AppSettings.SERVER_URL to url, AppSettings.LANG to "nl")), tokens)
        val client = HttpClient(MockEngine { req ->
            if (req.url.encodedPath == "/api/auth/login") {
                val body = req.body.toByteArray().decodeToString()
                val n = synchronized(bodies) { bodies += body; bodies.size }
                // From the second attempt on the answer waits for the gate: the request is running (the screen is busy).
                if (n >= 2) gate?.await()
                val (status, text) = answers[minOf(n, answers.size) - 1]
                respond(text, status, if (status.value >= 400) problem else ok)
            } else respond("""{"authEnabled":true,"authenticated":true,"user":{"username":"alex","role":"USER"}}""", HttpStatusCode.OK, ok)
        })
        val api = OpenCoachApi(url, client, tokens)
        return Rig(AuthStore(CoroutineScope(Dispatchers.Default), settings, tokens, { api }, label = { "iPhone" }, initial = initial, sessionTimeoutMs = null), settings, bodies)
    }

    private val required = HttpStatusCode.Unauthorized to refusal(401, "SECOND_FACTOR_REQUIRED")
    private val invalid = HttpStatusCode.Unauthorized to refusal(401, "SECOND_FACTOR_INVALID")

    private fun ComposeUiTest.screen(r: Rig, a11y: PlatformA11y? = null) = setContent {
        GcTheme(darkOverride = false, a11yOverride = a11y) { CompositionLocalProvider(LocalLang provides Lang.NL) { LoginScreen(r.auth, r.settings) } }
    }

    private fun ComposeUiTest.fields() = onAllNodes(hasSetTextAction())
    private fun ComposeUiTest.count() = fields().fetchSemanticsNodes().size
    private fun ComposeUiTest.present(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.typed(i: Int) = fields().fetchSemanticsNodes()[i].config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    private fun ComposeUiTest.errorOf(i: Int) = fields().fetchSemanticsNodes()[i].config.getOrNull(SemanticsProperties.Error)
    private fun ComposeUiTest.title() = onNodeWithTag(LoginTags.TITLE, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }

    /** Name and password typed, Inloggen tapped, and the code step is up. */
    private fun ComposeUiTest.toStep(r: Rig, a11y: PlatformA11y? = null) {
        screen(r, a11y)
        waitForIdle()
        fields()[1].performTextInput("alex")
        fields()[2].performTextInput("a-long-password")
        onNodeWithTag(LoginTags.SUBMIT).performClick()
        waitUntil(timeoutMillis = 10_000) { present(LoginTags.CODE) }
        waitForIdle()
    }

    @Test
    fun `the server asking for the code opens the step with one field and the new title`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required))
        toStep(r)
        assertEquals(1, count(), "only the code field")
        assertEquals(nl["second.loginTitle"], title())
        assertFalse(present(LoginTags.DEMO), "no demo at the step")
        assertTrue(present(LoginTags.BACK))
        assertEquals("", typed(0))
    }

    @Test
    fun `the code field of the login has the look of the login field with its label at the edge`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required))
        toStep(r)
        val label = onNodeWithTag(LoginTags.CODE_LABEL, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val field = fields()[0].fetchSemanticsNode().boundsInRoot
        assertEquals(0f, label.left - field.left, 0.5f, "label at the field's left edge")
        assertEquals(6f, field.top - label.bottom, 0.5f, "6 between label and field")
    }

    @Test
    fun `an empty code says second-empty and sends nothing`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required))
        toStep(r)
        onNodeWithTag(LoginTags.SUBMIT).performClick()
        waitForIdle()
        assertEquals(nl["second.empty"], errorOf(0))
        assertEquals(1, synchronized(r.bodies) { r.bodies.size }, "nothing was sent for the empty code")
    }

    @Test
    fun `a typed code is sent with the password and a wrong one empties the field with the wrong sentence`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required, invalid))
        toStep(r)
        fields()[0].performTextInput("123 456")
        onNodeWithTag(LoginTags.SUBMIT).performClick()
        waitUntil(timeoutMillis = 10_000) { errorOf(0) == nl["second.wrong"] }
        assertTrue(synchronized(r.bodies) { r.bodies[1] }.contains("\"code\":\"123456\""), "the normalized code was sent")
        assertEquals("", typed(0), "the field is empty again")
        assertEquals(1, count(), "the step stays: name and password stay behind it")
    }

    @Test
    fun `typing after a wrong code takes the sentence away`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required, invalid))
        toStep(r)
        fields()[0].performTextInput("123456")
        onNodeWithTag(LoginTags.SUBMIT).performClick()
        waitUntil(timeoutMillis = 10_000) { errorOf(0) == nl["second.wrong"] }
        fields()[0].performTextInput("1")
        waitForIdle()
        assertEquals(null, errorOf(0))
    }

    @Test
    fun `the recovery link swaps the field and back again`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required))
        toStep(r)
        fields()[0].performTextInput("123456")
        onNodeWithTag(LoginTags.TOGGLE).performClick()
        waitForIdle()
        assertEquals("", typed(0), "the other kind of code starts empty")
        assertEquals(nl["second.recoveryCode"], fields().fetchSemanticsNodes()[0].config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull())
        onNodeWithTag(LoginTags.TOGGLE).performClick()
        waitForIdle()
        assertEquals(nl["second.code"], fields().fetchSemanticsNodes()[0].config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull())
    }

    @Test
    fun `a missing server key opens the recovery field with its sentence`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required, HttpStatusCode.ServiceUnavailable to refusal(503, "SECRETS_KEY_MISSING")))
        toStep(r)
        fields()[0].performTextInput("123456")
        onNodeWithTag(LoginTags.SUBMIT).performClick()
        waitUntil(timeoutMillis = 10_000) { errorOf(0) == nl["second.serverKey"] }
        assertEquals(nl["second.recoveryCode"], fields().fetchSemanticsNodes()[0].config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull())
    }

    @Test
    fun `second-back goes to name and password with the password empty`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required))
        toStep(r)
        onNodeWithTag(LoginTags.BACK).performClick()
        waitForIdle()
        assertEquals(3, count(), "server name and password again")
        assertEquals("alex", typed(1), "the name stays")
        assertEquals("", typed(2), "the password is gone")
        assertFalse(present(LoginTags.CODE))
    }

    @Test
    fun `five minutes without a tap empty the password and go back`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required))
        toStep(r)
        mainClock.advanceTimeBy(290_000)
        waitForIdle()
        assertTrue(present(LoginTags.CODE), "after 4 minutes 50 seconds the step is still there")
        mainClock.advanceTimeBy(20_000)
        waitForIdle()
        assertEquals(3, count(), "after 5 minutes: back at name and password")
        assertEquals("", typed(2))
    }

    @Test
    fun `the recovery link keeps a gap to the field and to the button at the default size and at the largest text`() {
        for (a11y in listOf<PlatformA11y?>(null, PlatformA11y.Ax5)) runDesktopComposeUiTest(393, 3000) {
            val r = rig(listOf(required))
            toStep(r, a11y)
            fun top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
            fun bottom(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom
            assertTrue(top(LoginTags.TOGGLE) - bottom(LoginTags.CODE) >= 8f, "$a11y: a gap between the code field and its link")
            assertTrue(top(LoginTags.SUBMIT) - bottom(LoginTags.TOGGLE) >= 8f, "$a11y: a gap between the link and Inloggen")
        }
    }

    @Test
    fun `a request still running after five minutes does not take the person back`() = runDesktopComposeUiTest(393, 900) {
        val gate = CompletableDeferred<Unit>()
        val r = rig(listOf(required, invalid), gate)
        toStep(r)
        fields()[0].performTextInput("123456")
        onNodeWithTag(LoginTags.SUBMIT).performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(r.bodies) { r.bodies.size } == 2 }
        onNodeWithTag(LoginTags.TOGGLE).assertIsNotEnabled()
        mainClock.advanceTimeBy(400_000)
        waitForIdle()
        assertTrue(present(LoginTags.CODE), "the answer is still on its way: the step stays")
        gate.complete(Unit)
        // While the request runs the field is disabled (no text action), so wait for it to be back.
        waitUntil(timeoutMillis = 10_000) { count() == 1 && errorOf(0) == nl["second.wrong"] }
    }

    private fun textOf(n: androidx.compose.ui.semantics.SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text } + n.children.joinToString("") { textOf(it) }

    private fun ComposeUiTest.lineText() = textOf(onNodeWithTag(LoginTags.FIRST_STEP_LINE, useUnmergedTree = true).fetchSemanticsNode())

    @Test
    fun `a wrong code typed behind the password stays on the first step with the password empty and the second step sentence`() = runDesktopComposeUiTest(393, 900) {
        for ((status, kind, key) in listOf(Triple(HttpStatusCode.Unauthorized, "SECOND_FACTOR_INVALID", "second.wrong"), Triple(HttpStatusCode.ServiceUnavailable, "SECRETS_KEY_MISSING", "second.serverKey"))) {
            val r = rig(listOf(status to refusal(status.value, kind)))
            screen(r)
            waitForIdle()
            fields()[1].performTextInput("alex")
            fields()[2].performTextInput("a-long-password123456")
            onNodeWithTag(LoginTags.SUBMIT).performClick()
            waitUntil(timeoutMillis = 10_000) { present(LoginTags.FIRST_STEP_LINE) }
            waitForIdle()
            assertFalse(present(LoginTags.CODE), "$kind: no code step was asked for")
            assertEquals(3, count(), "$kind: still name and password")
            assertEquals("", typed(2), "$kind: the password with the digits is gone")
            assertEquals("alex", typed(1))
            assertTrue(lineText().contains(nl[key]), "$kind: the second step's sentence on the first step: ${lineText()}")
            fields()[2].performTextInput("x")
            waitForIdle()
            assertFalse(present(LoginTags.FIRST_STEP_LINE), "$kind: the first edit removes the sentence")
        }
    }

    @Test
    fun `a screen rebuilt while the store still holds the code request starts at the first step`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required), initial = AuthState.LoginRequired(dev.opencoach.mobile.state.LoginError(dev.opencoach.mobile.state.LoginError.Kind.SECOND_REQUIRED)))
        screen(r)
        waitForIdle()
        assertFalse(present(LoginTags.CODE), "no code step opens from an answer this screen never asked for")
        assertEquals(3, count())
    }

    @Test
    fun `typing in the code field starts the five minutes again`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required))
        toStep(r)
        mainClock.advanceTimeBy(200_000)
        waitForIdle()
        fields()[0].performTextInput("1")
        waitForIdle()
        mainClock.advanceTimeBy(200_000)
        waitForIdle()
        assertTrue(present(LoginTags.CODE), "400 seconds after the step opened but 200 after the last tap")
        mainClock.advanceTimeBy(110_000)
        waitForIdle()
        assertEquals(3, count(), "five minutes after the last tap: back at name and password")
    }

    @Test
    fun `changed credentials meanwhile go back to the first step`() = runDesktopComposeUiTest(393, 900) {
        val r = rig(listOf(required, HttpStatusCode.Unauthorized to refusal(401, "INVALID_CREDENTIALS")))
        toStep(r)
        fields()[0].performTextInput("123456")
        onNodeWithTag(LoginTags.SUBMIT).performClick()
        waitUntil(timeoutMillis = 10_000) { count() == 3 }
        assertEquals("", typed(2))
    }
}
