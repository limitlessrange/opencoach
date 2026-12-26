package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.ownData
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.ui.platform.LocalFileSharer
import dev.opencoach.mobile.ui.screens.login.LoginScreen
import dev.opencoach.mobile.ui.screens.login.LoginTags
import dev.opencoach.mobile.ui.screens.settings.AccountPage
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_CANCEL_TAG
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_VERB_TAG
import dev.opencoach.mobile.ui.screens.settings.DeleteAccountPage
import dev.opencoach.mobile.ui.screens.settings.ExportPage
import dev.opencoach.mobile.ui.screens.settings.OwnDataTags
import dev.opencoach.mobile.ui.screens.settings.SettingsScreen
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0049 section 1.4 (#45) on the pages: the rows (and none with login off), the download page (busy, the share sheet, the file that goes),
 * the delete page (the sentence for the owner and the last admin, the password, the confirmation) and the login page's `delete.done`.
 * Part of `jvmTest`; the share sheet is a fake (the real one is UIKit).
 */
@OptIn(ExperimentalTestApi::class)
class OwnDataUiTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")
    private val zipHeaders = headersOf(
        HttpHeaders.ContentType to listOf("application/zip"),
        HttpHeaders.ContentDisposition to listOf("attachment; filename=\"opencoach-2026-12-22.zip\""),
    )
    private val ticket = """{"ticket":"abc","expiresAt":"2026-12-22T19:31:00Z"}"""
    private val nl = Lang.NL.ownData
    private val password = "a-long-password"

    private fun zip(): ByteArray = ByteArray(300) { 1 } + ByteArray(22).also { it[0] = 0x50; it[1] = 0x4B; it[2] = 0x05; it[3] = 0x06 }

    /** What the pages sent: `METHOD path body`. */
    private fun api(seen: MutableList<String>, tokens: InMemoryTokenStore? = null, answer: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        OpenCoachApi("http://fixtures", HttpClient(MockEngine { req ->
            synchronized(seen) { seen += "${req.method.value} ${req.url.encodedPath} ${(req.body as? TextContent)?.text.orEmpty()}" }
            answer(req)
        }), tokens)

    private class Shared {
        val paths = mutableListOf<String>()
        val existed = mutableListOf<Boolean>()
        var autoClose = true
        var close: ((Boolean) -> Unit)? = null

        /** What the fake sheet reports when it closes by itself: a share that went through, or one that did not. */
        var completes = false
    }

    private fun isButton(label: String) = SemanticsMatcher("button $label") { n ->
        n.config.getOrNull(SemanticsProperties.Role) == Role.Button && n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
    }

    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun ComposeUiTest.present(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.texts(tag: String): List<String> =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun ComposeUiTest.typed(): String? = onNode(hasSetTextAction()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text

    private fun ComposeUiTest.exportPage(api: OpenCoachApi, shared: Shared, a11y: PlatformA11y? = null, visible: androidx.compose.runtime.MutableState<Boolean>? = null) = setContent {
        GcTheme(darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(
                LocalLang provides Lang.NL,
                LocalFileSharer provides { path, _, closed ->
                    shared.paths += path
                    shared.existed += File(path).exists()
                    if (shared.autoClose) closed(shared.completes) else shared.close = closed
                },
            ) { if (visible?.value != false) ExportPage(api, {}) }
        }
    }

    private fun ComposeUiTest.ask(text: String = password) {
        onNode(hasSetTextAction()).performTextInput(text)
        waitForIdle()
        onNodeWithTag(OwnDataTags.EXPORT_SUBMIT).performClick()
    }

    // ---- the download page

    @Test
    fun `a download shares the whole file once then the file is gone and the ready line stays`() = runDesktopComposeUiTest(393, 900) {
        val seen = mutableListOf<String>()
        val shared = Shared()
        exportPage(api(seen) { if (it.method == HttpMethod.Post) respond(ticket, HttpStatusCode.OK, json) else respond(zip(), HttpStatusCode.OK, zipHeaders) }, shared)
        ask()
        waitUntil(timeoutMillis = 10_000) { shared.paths.isNotEmpty() && present(OwnDataTags.EXPORT_READY) }
        assertEquals(1, shared.paths.size, "the share sheet opens once")
        assertEquals(listOf(true), shared.existed, "the file is whole on disk when the sheet opens")
        assertFalse(File(shared.paths.single()).exists(), "the sheet closed: the file is gone")
        assertEquals(listOf(nl["export.ready"]), texts(OwnDataTags.EXPORT_READY))
        assertEquals("", typed(), "the password field is empty after the attempt")
        assertEquals(listOf("POST /api/account/export {\"password\":\"$password\",\"lang\":\"nl\"}", "GET /api/account/export/abc "), synchronized(seen) { seen.toList() })
    }

    /** Design review (app-46 item 5): a success line wears no error rule: its text starts at the page's own left edge, as the password field does. */
    @Test
    fun `the ready line wears no rule and starts at the page edge`() = runDesktopComposeUiTest(393, 900) {
        val shared = Shared()
        exportPage(api(mutableListOf()) { if (it.method == HttpMethod.Post) respond(ticket, HttpStatusCode.OK, json) else respond(zip(), HttpStatusCode.OK, zipHeaders) }, shared)
        ask()
        waitUntil(timeoutMillis = 10_000) { shared.paths.isNotEmpty() && present(OwnDataTags.EXPORT_READY) }
        waitForIdle()
        val line = onNode(androidx.compose.ui.test.hasText(nl["export.ready"]), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        val field = onNodeWithTag(OwnDataTags.EXPORT_PASSWORD, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        assertEquals(field, line, 1f, "the ready line starts where the page's content starts")
    }

    @Test
    fun `a share that went through keeps the file until the page is left`() = runDesktopComposeUiTest(393, 900) {
        val shared = Shared().also { it.completes = true }
        val visible = mutableStateOf(true)
        exportPage(api(mutableListOf()) { if (it.method == HttpMethod.Post) respond(ticket, HttpStatusCode.OK, json) else respond(zip(), HttpStatusCode.OK, zipHeaders) }, shared, visible = visible)
        ask()
        waitUntil(timeoutMillis = 10_000) { shared.paths.isNotEmpty() && present(OwnDataTags.EXPORT_READY) }
        val file = File(shared.paths.single())
        waitForIdle()
        assertTrue(file.exists(), "AirDrop and extensions may still be reading it: the file stays after the sheet reports done")
        visible.value = false
        waitForIdle()
        assertFalse(file.exists(), "the page left: the file goes")
    }

    @Test
    fun `a sheet that never came up deletes the file and the button works again`() = runDesktopComposeUiTest(393, 900) {
        val shared = Shared() // completes = false: what the platform reports for a presentation UIKit refused
        exportPage(api(mutableListOf()) { if (it.method == HttpMethod.Post) respond(ticket, HttpStatusCode.OK, json) else respond(zip(), HttpStatusCode.OK, zipHeaders) }, shared)
        ask()
        waitUntil(timeoutMillis = 10_000) { shared.paths.size == 1 && present(OwnDataTags.EXPORT_READY) }
        waitForIdle()
        assertFalse(File(shared.paths.single()).exists(), "the file is deleted")
        ask()
        waitUntil(timeoutMillis = 10_000) { shared.paths.size == 2 }
        assertEquals(listOf(true, true), shared.existed, "a second download starts and is whole")
    }

    @Test
    fun `leaving the page while the share sheet is open deletes the file`() = runDesktopComposeUiTest(393, 900) {
        val shared = Shared().also { it.autoClose = false }
        val visible = mutableStateOf(true)
        exportPage(api(mutableListOf()) { if (it.method == HttpMethod.Post) respond(ticket, HttpStatusCode.OK, json) else respond(zip(), HttpStatusCode.OK, zipHeaders) }, shared, visible = visible)
        ask()
        waitUntil(timeoutMillis = 10_000) { shared.paths.isNotEmpty() }
        val file = File(shared.paths.single())
        assertTrue(file.exists(), "the file waits for the share sheet")
        visible.value = false
        waitForIdle()
        assertFalse(file.exists(), "the page left: the file goes")
    }

    @Test
    fun `a refused download says its sentence and the button works again after a new password`() = runDesktopComposeUiTest(393, 900) {
        val seen = mutableListOf<String>()
        val shared = Shared()
        val limited = headersOf(HttpHeaders.ContentType to listOf("application/problem+json"), HttpHeaders.RetryAfter to listOf("540"))
        exportPage(api(seen) { respond("""{"status":429,"code":"TOO_MANY_ATTEMPTS"}""", HttpStatusCode.TooManyRequests, limited) }, shared)
        ask()
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.EXPORT_ERROR) }
        assertEquals(listOf("Te veel pogingen. Probeer het over 9 minuten opnieuw."), texts(OwnDataTags.EXPORT_ERROR))
        assertEquals("", typed(), "the password is cleared after a refused attempt")
        assertTrue(shared.paths.isEmpty(), "no share sheet for a refusal")
        assertFalse(present(OwnDataTags.EXPORT_READY))
    }

    @Test
    fun `while the file comes in the page says to keep it open`() = runDesktopComposeUiTest(393, 900) {
        val channel = ByteChannel()
        exportPage(api(mutableListOf()) { if (it.method == HttpMethod.Post) respond(ticket, HttpStatusCode.OK, json) else respond(channel, HttpStatusCode.OK, zipHeaders) }, Shared())
        ask()
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.EXPORT_FETCHING) }
        assertEquals(listOf(nl["export.fetching"]), texts(OwnDataTags.EXPORT_FETCHING))
        assertFalse(present(OwnDataTags.EXPORT_READY))
        assertFalse(present(OwnDataTags.EXPORT_ERROR))
    }

    private fun placed(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, if (a11y == null) 900 else 6000) {
        exportPage(api(mutableListOf()) { respond(ticket, HttpStatusCode.OK, json) }, Shared(), a11y)
        waitForIdle()
        val label = if (a11y == null) "the default size" else "AX5"
        assertTrue(top(OwnDataTags.EXPORT_PASSWORD) > 0f, "$label: the intro is above the password")
        assertTrue(top(OwnDataTags.EXPORT_SUBMIT) > top(OwnDataTags.EXPORT_PASSWORD), "$label: the button sits under the password field")
        val b = onNodeWithTag(OwnDataTags.EXPORT_SUBMIT).fetchSemanticsNode().boundsInRoot
        val field = onNodeWithTag(OwnDataTags.EXPORT_PASSWORD, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        if (a11y != null) assertEquals(field.width, b.width, 1f, "AX5: the button is as wide as the field (full width)")
        else assertTrue(b.width < field.width - 20f, "default size: the button is its own width")
        // Design review (nit): 16 between the note and the password field.
        val note = onNodeWithTag(OwnDataTags.EXPORT_NOTE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(field.top >= note.bottom + 16f * onNodeWithTag(OwnDataTags.EXPORT_SUBMIT).fetchSemanticsNode().layoutInfo.density.density - 1f, "16 between the note and the password field")
    }

    @Test
    fun `the download button sits under the password field at the default size`() = placed(null)

    @Test
    fun `the download button sits under the password field at AX5`() = placed(PlatformA11y.Ax5)

    // ---- the delete page

    private class Rig(val auth: AuthStore, val tokens: InMemoryTokenStore, val settings: AppSettings)

    private fun rig(api: (InMemoryTokenStore) -> OpenCoachApi): Rig {
        val tokens = InMemoryTokenStore().also { it.useServer("http://fixtures"); it.set("tok") }
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")), tokens)
        val client = api(tokens)
        val auth = AuthStore(CoroutineScope(Dispatchers.Unconfined), settings, tokens, { client }, label = { "iPhone" }, initial = AuthState.Ready, sessionTimeoutMs = null)
        return Rig(auth, tokens, settings)
    }

    private fun ComposeUiTest.deletePage(r: Rig, api: OpenCoachApi, opened: MutableList<String> = mutableListOf(), a11y: PlatformA11y? = null, debug: String? = null) = setContent {
        GcTheme(darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL) { DeleteAccountPage(api, r.auth, { page, _ -> opened += page }, {}, debug) }
        }
    }

    private fun readOf(state: String, seen: MutableList<String> = mutableListOf(), more: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData? = { null }): (InMemoryTokenStore) -> OpenCoachApi = { tokens ->
        api(seen, tokens) { req -> more(req) ?: respond("""{"delete":"$state"}""", HttpStatusCode.OK, json) }
    }

    private fun ComposeUiTest.deleteWith(state: String, opened: MutableList<String> = mutableListOf(), a11y: PlatformA11y? = null): Rig {
        lateinit var made: OpenCoachApi
        val r = rig { tokens -> readOf(state)(tokens).also { made = it } }
        deletePage(r, made, opened, a11y)
        return r
    }

    @Test
    fun `the owner sees one sentence and nothing to press`() = runDesktopComposeUiTest(393, 1400) {
        deleteWith("OWNER")
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SENTENCE) }
        assertEquals(listOf(nl["delete.owner"]), texts(OwnDataTags.DELETE_SENTENCE))
        assertFalse(present(OwnDataTags.DELETE_PASSWORD))
        assertFalse(present(OwnDataTags.DELETE_SUBMIT))
        assertFalse(present(OwnDataTags.DELETE_DOWNLOAD))
        assertTrue(onAllNodesWithText(nl["delete.intro"]).fetchSemanticsNodes().isEmpty(), "the consequences are not shown to someone who cannot delete")
    }

    @Test
    fun `the last admin sees one sentence and nothing to press`() = runDesktopComposeUiTest(393, 1400) {
        deleteWith("LAST_ADMIN")
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SENTENCE) }
        assertEquals(listOf(nl["delete.lastAdmin"]), texts(OwnDataTags.DELETE_SENTENCE))
        assertFalse(present(OwnDataTags.DELETE_PASSWORD))
        assertFalse(present(OwnDataTags.DELETE_SUBMIT))
    }

    @Test
    fun `a state from a newer server shows the button and the password and the server decides`() = runDesktopComposeUiTest(393, 1600) {
        deleteWith("SOMETHING_NEWER")
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SUBMIT) }
        assertTrue(present(OwnDataTags.DELETE_PASSWORD), "the password field is there")
        assertEquals(listOf(nl["delete.intro"]), texts(OwnDataTags.DELETE_SENTENCE))
    }

    private fun allowedOrder(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, if (a11y == null) 1600 else 9000) {
        deleteWith("ALLOWED", a11y = a11y)
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SUBMIT) }
        val label = if (a11y == null) "the default size" else "AX5"
        assertEquals(listOf(nl["delete.intro"]), texts(OwnDataTags.DELETE_SENTENCE))
        assertTrue(top(OwnDataTags.DELETE_SENTENCE) < top(OwnDataTags.DELETE_DOWNLOAD), "$label: the consequences come before the door to the download")
        assertTrue(top(OwnDataTags.DELETE_DOWNLOAD) < top(OwnDataTags.DELETE_PASSWORD), "$label: the door comes before the password")
        assertTrue(top(OwnDataTags.DELETE_PASSWORD) < top(OwnDataTags.DELETE_SUBMIT), "$label: the password comes before the delete button")
        assertTrue(onAllNodesWithText(nl["delete.backups"]).fetchSemanticsNodes().isNotEmpty(), "$label: the backups line")
        assertTrue(onAllNodesWithText(nl["delete.feedback"]).fetchSemanticsNodes().isNotEmpty(), "$label: the feedback line")
    }

    @Test
    fun `an allowed account sees the consequences the download door and the password in order at the default size`() = allowedOrder(null)

    @Test
    fun `an allowed account sees the consequences the download door and the password in order at AX5`() = allowedOrder(PlatformA11y.Ax5)

    @Test
    fun `the door to the download opens the download page`() = runDesktopComposeUiTest(393, 1600) {
        val opened = mutableListOf<String>()
        deleteWith("ALLOWED", opened)
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_DOWNLOAD) }
        onNodeWithTag(OwnDataTags.DELETE_DOWNLOAD).performClick()
        assertEquals(listOf("export"), opened)
    }

    @Test
    fun `a failed read says why and Opnieuw reads again`() = runDesktopComposeUiTest(393, 1400) {
        val seen = mutableListOf<String>()
        lateinit var made: OpenCoachApi
        var fail = true
        val r = rig { tokens ->
            api(seen, tokens) { if (fail) respond("{}", HttpStatusCode.InternalServerError, problem) else respond("""{"delete":"ALLOWED"}""", HttpStatusCode.OK, json) }.also { made = it }
        }
        deletePage(r, made)
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_ERROR) }
        assertEquals(listOf(nl["account.failed"]), texts(OwnDataTags.DELETE_ERROR))
        fail = false
        onNode(isButton(Lang.NL.v4.retry)).performClick()
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SUBMIT) }
    }

    private fun cardControls(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, if (a11y == null) 1800 else 9000) {
        lateinit var made: OpenCoachApi
        val r = rig { tokens -> readOf("ALLOWED")(tokens).also { made = it } }
        deletePage(r, made, a11y = a11y)
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SUBMIT) }
        onNode(hasSetTextAction()).performTextInput(password)
        waitForIdle()
        onNode(isButton(nl["delete.submit"])).performClick()
        waitForIdle()
        val verb = onNodeWithTag(CONFIRM_VERB_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val cancel = onNodeWithTag(CONFIRM_CANCEL_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val label = if (a11y == null) "the default size" else "AX5"
        assertTrue(verb.width > 100f, "$label: the verb control is wider than a letter column (${verb.width})")
        if (a11y != null) {
            assertTrue(verb.top >= cancel.bottom, "AX5: the verb stands under Annuleren")
            assertTrue(verb.width > 300f, "AX5: the verb control has the full width (${verb.width})")
        }
    }

    @Test
    fun `the confirmation card keeps its two controls readable at the default size`() = cardControls(null)

    @Test
    fun `the confirmation card stacks its two controls at full width at AX5`() = cardControls(PlatformA11y.Ax5)

    @Test
    fun `Account verwijderen is grey while the password is empty and live once it is typed`() = runDesktopComposeUiTest(393, 1800) {
        val seen = mutableListOf<String>()
        lateinit var made: OpenCoachApi
        val r = rig { tokens -> readOf("ALLOWED", seen)(tokens).also { made = it } }
        deletePage(r, made)
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SUBMIT) }
        onNode(isButton(nl["delete.submit"])).assertIsNotEnabled()
        onNode(hasSetTextAction()).performTextInput(password)
        waitForIdle()
        onNode(isButton(nl["delete.submit"])).assertIsEnabled()
    }

    @Test
    fun `the confirmation asks first and Annuleren sends nothing`() = runDesktopComposeUiTest(393, 1800) {
        val seen = mutableListOf<String>()
        lateinit var made: OpenCoachApi
        val r = rig { tokens -> readOf("ALLOWED", seen)(tokens).also { made = it } }
        deletePage(r, made)
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SUBMIT) }
        onNode(hasSetTextAction()).performTextInput(password)
        waitForIdle()
        onNode(isButton(nl["delete.submit"])).performClick()
        waitForIdle()
        onNodeWithText(nl["delete.confirm"]).assertExists()
        assertFalse(present(OwnDataTags.DELETE_SUBMIT), "the question stands in the verb's place: no second, live copy of the verb above it")
        onNodeWithText(Lang.NL.v4.cancel).performClick()
        waitForIdle()
        assertTrue(onAllNodesWithText(nl["delete.confirm"]).fetchSemanticsNodes().isEmpty(), "Annuleren closes the question")
        assertTrue(synchronized(seen) { seen.none { it.startsWith("POST") } }, "nothing was sent: $seen")
        assertEquals("tok", r.tokens.get())
    }

    @Test
    fun `while the delete runs Account verwijderen is off as well as the other controls`() = runDesktopComposeUiTest(393, 1800) {
        lateinit var made: OpenCoachApi
        val r = rig { tokens -> readOf("ALLOWED")(tokens).also { made = it } }
        deletePage(r, made, debug = "busy")
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SUBMIT) }
        waitForIdle()
        onNode(isButton(nl["delete.submit"])).assertIsNotEnabled()
    }

    @Test
    fun `without a password the delete button asks nothing`() = runDesktopComposeUiTest(393, 1800) {
        lateinit var made: OpenCoachApi
        val r = rig { tokens -> readOf("ALLOWED")(tokens).also { made = it } }
        deletePage(r, made)
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SUBMIT) }
        onNode(isButton(nl["delete.submit"])).performClick()
        waitForIdle()
        assertTrue(onAllNodesWithText(nl["delete.confirm"]).fetchSemanticsNodes().isEmpty(), "no password: no question")
    }

    @Test
    fun `Verwijderen sends the password and a 204 signs the person out with the deleted line`() = runDesktopComposeUiTest(393, 1800) {
        val seen = mutableListOf<String>()
        lateinit var made: OpenCoachApi
        val r = rig { tokens -> readOf("ALLOWED", seen) { req -> if (req.method == HttpMethod.Post) respond("", HttpStatusCode.NoContent) else null }(tokens).also { made = it } }
        deletePage(r, made)
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SUBMIT) }
        onNode(hasSetTextAction()).performTextInput(password)
        waitForIdle()
        onNode(isButton(nl["delete.submit"])).performClick()
        waitForIdle()
        onNode(isButton(nl["delete.confirmVerb"])).performClick()
        waitUntil(timeoutMillis = 10_000) { r.auth.accountDeleted.value }
        assertEquals("POST /api/account/delete {\"password\":\"$password\"}", synchronized(seen) { seen.single { it.startsWith("POST") } })
        assertEquals(null, r.tokens.get())
        assertEquals(AuthState.LoginRequired(), r.auth.state.value)
    }

    @Test
    fun `a refused delete keeps the session and says its sentence`() = runDesktopComposeUiTest(393, 1800) {
        lateinit var made: OpenCoachApi
        val r = rig { tokens ->
            readOf("ALLOWED") { req -> if (req.method == HttpMethod.Post) respond("""{"status":401,"code":"INVALID_CREDENTIALS"}""", HttpStatusCode.Unauthorized, problem) else null }(tokens).also { made = it }
        }
        deletePage(r, made)
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_SUBMIT) }
        onNode(hasSetTextAction()).performTextInput("wrong")
        waitForIdle()
        onNode(isButton(nl["delete.submit"])).performClick()
        waitForIdle()
        onNode(isButton(nl["delete.confirmVerb"])).performClick()
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.DELETE_ERROR) }
        assertEquals(listOf(nl["account.wrongPassword"]), texts(OwnDataTags.DELETE_ERROR))
        assertEquals("tok", r.tokens.get(), "a wrong password does not touch the session")
        assertEquals(AuthState.Ready, r.auth.state.value)
        assertFalse(r.auth.accountDeleted.value)
        assertEquals("", typed(), "the password is cleared after the attempt")
    }

    // ---- the login page after a delete

    private fun ComposeUiTest.login(r: Rig) = setContent {
        GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { LoginScreen(r.auth, r.settings) } }
    }

    @Test
    fun `the login page says the account is deleted once and the first edit removes it`() = runDesktopComposeUiTest(393, 852) {
        val r = rig { tokens -> api(mutableListOf(), tokens) { respond("{}", HttpStatusCode.OK, json) } }
        r.auth.deleted()
        login(r)
        waitForIdle()
        assertEquals(listOf(nl["delete.done"]), texts(LoginTags.DELETED))
        // Design review (app-46 item 5): the success line stands above the fields under the intro and wears no rule.
        val deleted = onNode(androidx.compose.ui.test.hasText(nl["delete.done"]), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val firstField = onAllNodes(hasSetTextAction()).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue(deleted.bottom <= firstField.top, "the line is above the fields: $deleted vs $firstField")
        assertEquals(firstField.left, deleted.left, 1f, "no rule: the text starts at the fields' edge")
        onAllNodes(hasSetTextAction()).onFirst().performTextInput("x")
        waitForIdle()
        assertFalse(present(LoginTags.DELETED), "the line goes with the first edit")
    }

    @Test
    fun `a login page that was not reached by a delete has no deleted line`() = runDesktopComposeUiTest(393, 852) {
        val r = rig { tokens -> api(mutableListOf(), tokens) { respond("{}", HttpStatusCode.OK, json) } }
        login(r)
        waitForIdle()
        assertFalse(present(LoginTags.DELETED))
    }

    // ---- the rows

    private val sessionOn = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""
    private val sessionOff = """{"authEnabled":false,"authenticated":true}"""

    private fun ComposeUiTest.root(session: String, opened: MutableList<String> = mutableListOf(), a11y: PlatformA11y? = null) = setContent {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/auth/session" to session)))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-18" }, minuteOfDay = { 12 * 60 }).also { it.auth.start() }
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            // The native shell pushes `settings-<page>`: what the row asks of it is what the test reads.
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ route, _ -> opened += route }, {})) {
                val s = host.stores
                SettingsScreen(host.settings, s.sync, s.api, auth = host.auth, coach = s.coach, plan = s.plan, garmin = s.garmin, admin = s.admin, app = s)
            }
        }
    }

    @Test
    fun `with a session Gegevens has the download row below the fetch button`() = runDesktopComposeUiTest(393, 3200) {
        val opened = mutableListOf<String>()
        root(sessionOn, opened)
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.ROW_EXPORT) }
        assertTrue(top(OwnDataTags.ROW_EXPORT) > onNode(isButton(Lang.NL.v4.fetchNow)).fetchSemanticsNode().boundsInRoot.top, "the row sits under Nu ophalen")
        onNodeWithTag(OwnDataTags.ROW_EXPORT).performClick()
        assertEquals(listOf("settings-export"), opened)
    }

    @Test
    fun `with login off there is no download row`() = runDesktopComposeUiTest(393, 3200) {
        root(sessionOff)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(Lang.NL.v4.fetchNow).fetchSemanticsNodes().isNotEmpty() || onAllNodesWithText(Lang.NL.v4.fetchNow, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertFalse(present(OwnDataTags.ROW_EXPORT), "no account to download from")
    }

    @Test
    fun `Account has the delete row last below Overal uitloggen`() = runDesktopComposeUiTest(393, 1800) {
        val opened = mutableListOf<String>()
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/auth/session" to sessionOn)))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-18" }, minuteOfDay = { 12 * 60 }).also { it.auth.start() }
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    AccountPage(host.auth, host.settings, host.stores.sync, { page, _ -> opened += page }, {})
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { present(OwnDataTags.ROW_DELETE) }
        val logoutAll = onNode(isButton(Lang.NL.forms["account.logoutAll"])).fetchSemanticsNode().boundsInRoot
        assertTrue(top(OwnDataTags.ROW_DELETE) > logoutAll.bottom, "the row sits below Overal uitloggen (${top(OwnDataTags.ROW_DELETE)} vs ${logoutAll.bottom})")
        // Design review (app-46 item 7): the card stands 24 below the note of Overal uitloggen, not 16.
        val block = onNodeWithTag(OwnDataTags.LOGOUT_ALL_BLOCK, useUnmergedTree = true).fetchSemanticsNode()
        val card = onNodeWithTag(OwnDataTags.ROW_DELETE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue(card >= block.boundsInRoot.bottom + 24f * block.layoutInfo.density.density - 1f, "24 below the note: ${block.boundsInRoot.bottom} vs $card")
        onNodeWithTag(OwnDataTags.ROW_DELETE).performClick()
        assertEquals(listOf("delete-account"), opened)
    }
}
