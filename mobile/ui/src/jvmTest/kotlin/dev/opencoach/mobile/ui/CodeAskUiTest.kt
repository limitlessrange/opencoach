package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.ownData
import dev.opencoach.mobile.i18n.second
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.ui.components.CodeAskTags
import dev.opencoach.mobile.ui.platform.LocalFileSharer
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_VERB_TAG
import dev.opencoach.mobile.ui.screens.settings.DeleteAccountPage
import dev.opencoach.mobile.ui.screens.settings.ExportPage
import dev.opencoach.mobile.ui.screens.settings.OwnDataTags
import dev.opencoach.mobile.ui.screens.settings.PasswordPage
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0049 section 3.6 (#47): the code field under the password of Wachtwoord wijzigen, Je gegevens downloaden and Account verwijderen, only once the server asks. */
@OptIn(ExperimentalTestApi::class)
class CodeAskUiTest {
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val nl = Lang.NL.second
    private val required = """{"status":401,"code":"SECOND_FACTOR_REQUIRED"}"""

    /** Every request body the pages sent, in order, with its method and path. */
    private class Seen { val lines = mutableListOf<String>(); val all get() = synchronized(lines) { lines.toList() } }

    private fun api(seen: Seen, tokens: InMemoryTokenStore, second: Boolean = true) =
        OpenCoachApi("http://fixtures", HttpClient(MockEngine { req ->
            val body = req.body.toByteArray().decodeToString()
            synchronized(seen.lines) { seen.lines += "${req.method.value} ${req.url.encodedPath} $body" }
            when {
                req.method == HttpMethod.Get -> respond("""{"delete":"ALLOWED"}""", HttpStatusCode.OK, json)
                second && !body.contains("\"code\"") -> respond(required, HttpStatusCode.Unauthorized, problem)
                else -> respond("""{"ticket":"abc"}""", HttpStatusCode.OK, json)
            }
        }), tokens)

    private class Rig(val auth: AuthStore, val api: OpenCoachApi, val seen: Seen)

    private fun rig(second: Boolean = true): Rig {
        val tokens = InMemoryTokenStore().also { it.useServer("http://fixtures"); it.set("tok") }
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")), tokens)
        val seen = Seen()
        val api = api(seen, tokens, second)
        return Rig(AuthStore(CoroutineScope(Dispatchers.Unconfined), settings, tokens, { api }, label = { "iPhone" }, initial = AuthState.Ready, sessionTimeoutMs = null), api, seen)
    }

    private val ownData = Lang.NL.ownData
    private fun isButton(label: String) = SemanticsMatcher("button $label") { n ->
        n.config.getOrNull(SemanticsProperties.Role) == Role.Button && n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
    }

    private fun ComposeUiTest.present(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.fields() = onAllNodes(hasSetTextAction())
    private fun ComposeUiTest.typed(i: Int) = fields().fetchSemanticsNodes()[i].config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun ComposeUiTest.bottom(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom

    private fun ComposeUiTest.wait(what: String, test: () -> Boolean) {
        waitUntil(timeoutMillis = 10_000, condition = test)
        waitForIdle()
    }

    private fun ComposeUiTest.exportPage(r: Rig, a11y: PlatformA11y? = null) = setContent {
        GcTheme(darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalFileSharer provides { _, _, closed -> closed(false) }) { ExportPage(r.api, {}) }
        }
    }

    private fun ComposeUiTest.deletePage(r: Rig, a11y: PlatformA11y? = null) = setContent {
        GcTheme(darkOverride = false, a11yOverride = a11y) { CompositionLocalProvider(LocalLang provides Lang.NL) { DeleteAccountPage(r.api, r.auth, { _, _ -> }, {}) } }
    }

    private fun ComposeUiTest.passwordPage(r: Rig, a11y: PlatformA11y? = null) = setContent {
        GcTheme(darkOverride = false, a11yOverride = a11y) { CompositionLocalProvider(LocalLang provides Lang.NL) { PasswordPage(r.auth, r.api, {}) } }
    }

    // ---- Je gegevens downloaden

    @Test
    fun `the download page has no code field until the server asks then shows it under the password with the password kept`() = runDesktopComposeUiTest(393, 1400) {
        val r = rig()
        exportPage(r)
        waitForIdle()
        assertFalse(present(CodeAskTags.FIELD), "nobody has to know beforehand: no field at first")
        fields()[0].performTextInput("a-long-password")
        onNodeWithTag(OwnDataTags.EXPORT_SUBMIT).performClick()
        wait("the field") { present(CodeAskTags.FIELD) }
        assertTrue(top(CodeAskTags.FIELD) > top(OwnDataTags.EXPORT_PASSWORD), "the code stands under the password")
        assertTrue(top(CodeAskTags.FIELD) < top(OwnDataTags.EXPORT_SUBMIT), "and above the button")
        assertTrue(present(CodeAskTags.TOGGLE))
        assertEquals(2, fields().fetchSemanticsNodes().size, "the password and the code")
        assertTrue(typed(0).isNotEmpty(), "the password stays: the attempt was given back")
        fields()[1].performTextInput("123 456")
        onNodeWithTag(OwnDataTags.EXPORT_SUBMIT).performClick()
        wait("the second request") { r.seen.all.size >= 2 }
        assertTrue(r.seen.all[0].endsWith("""{"password":"a-long-password","lang":"nl"}"""), "the first body has no code")
        assertTrue(r.seen.all[1].contains("\"code\":\"123456\""), r.seen.all[1].replace("a-long-password", "***"))
    }

    // ---- Account verwijderen

    @Test
    fun `the delete page shows the code field after the confirmed delete was refused for it`() = runDesktopComposeUiTest(393, 1800) {
        val r = rig()
        deletePage(r)
        wait("the page") { present(OwnDataTags.DELETE_PASSWORD) }
        assertFalse(present(CodeAskTags.FIELD))
        fields()[0].performTextInput("a-long-password")
        onNode(isButton(ownData["delete.submit"])).performClick()
        wait("the question") { present(CONFIRM_VERB_TAG) }
        onNodeWithTag(CONFIRM_VERB_TAG).performClick()
        wait("the field") { present(CodeAskTags.FIELD) }
        assertTrue(top(CodeAskTags.FIELD) > top(OwnDataTags.DELETE_PASSWORD))
        assertTrue(top(CodeAskTags.FIELD) < top(OwnDataTags.DELETE_SUBMIT), "the code is typed before the verb")
        // Nothing typed: the verb does not even ask its question again.
        onNode(isButton(ownData["delete.submit"])).performClick()
        waitForIdle()
        assertFalse(present(CONFIRM_VERB_TAG), "no question while the asked code is empty")
        assertEquals(nl["second.empty"], fields().fetchSemanticsNodes()[1].config.getOrNull(SemanticsProperties.Error))
    }

    // ---- Wachtwoord wijzigen

    @Test
    fun `the password page shows the code under the three passwords and keeps them`() = runDesktopComposeUiTest(393, 1800) {
        val r = rig()
        passwordPage(r)
        waitForIdle()
        assertFalse(present(CodeAskTags.FIELD))
        fields()[0].performTextInput("old-password-1")
        fields()[1].performTextInput("a-long-new-password")
        fields()[2].performTextInput("a-long-new-password")
        onNodeWithText("Opslaan").performClick()
        wait("the field") { present(CodeAskTags.FIELD) }
        assertEquals(4, fields().fetchSemanticsNodes().size)
        assertTrue(typed(0).isNotEmpty() && typed(1).isNotEmpty() && typed(2).isNotEmpty(), "the three passwords stay")
    }

    @Test
    fun `the code field and its toggle keep a gap at the largest text size`() = runDesktopComposeUiTest(393, 4000) {
        val r = rig()
        exportPage(r, PlatformA11y.Ax5)
        waitForIdle()
        fields()[0].performTextInput("a-long-password")
        onNodeWithTag(OwnDataTags.EXPORT_SUBMIT).performClick()
        wait("the field") { present(CodeAskTags.FIELD) }
        assertTrue(top(CodeAskTags.TOGGLE) - bottom(CodeAskTags.FIELD) >= 8f, "a gap between the field and its text button")
        assertTrue(top(OwnDataTags.EXPORT_SUBMIT) >= bottom(CodeAskTags.TOGGLE), "the button below does not overlap the toggle")
    }
}
