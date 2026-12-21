package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.state.ServerNeed
import dev.opencoach.mobile.ui.screens.login.AuthIntro
import dev.opencoach.mobile.ui.screens.login.CHECKING_SPINNER_TAG
import dev.opencoach.mobile.ui.screens.login.CheckingFrame
import dev.opencoach.mobile.ui.screens.login.CheckingScreen
import dev.opencoach.mobile.ui.screens.login.LocalAuthIntro
import dev.opencoach.mobile.ui.screens.login.SERVER_OLD_BODY_TAG
import dev.opencoach.mobile.ui.screens.login.SERVER_OLD_LINK_TAG
import dev.opencoach.mobile.ui.screens.login.SERVER_OLD_NOT_YOURS_TAG
import dev.opencoach.mobile.ui.screens.login.SERVER_OLD_TITLE_TAG
import dev.opencoach.mobile.ui.theme.GcTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The unreachable state of the checking frame: its words, buttons and field as the screen reader sees them, and what a tap does. */
@OptIn(ExperimentalTestApi::class)
class CheckingUnreachableTest {
    private fun isButton(label: String) = SemanticsMatcher("button $label") { n ->
        n.config.getOrNull(SemanticsProperties.Role) == Role.Button &&
            (n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true ||
                n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true)
    }

    private fun settings(lang: String = "nl") = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://192.168.1.18:8080", AppSettings.LANG to lang)))

    @Test
    fun `the unreachable frame names the host and offers a retry and another address as buttons`() = runDesktopComposeUiTest(393, 852) {
        var retried = 0
        setContent {
            GcTheme(darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { CheckingFrame(true, false, settings(), { retried++ }, {}) }
            }
        }
        waitForIdle()
        onNodeWithText("Kan 192.168.1.18:8080 niet bereiken.").assertExists()
        onNodeWithText("Controleer of je op hetzelfde netwerk zit als de server, of vul een ander adres in.").assertExists()
        onNode(isButton("Opnieuw proberen")).assertExists()
        onNode(isButton("Ander adres")).assertExists()
        onNode(isButton("Opnieuw proberen")).performClick()
        assertEquals(1, retried)
    }

    @Test
    fun `the address editor opens prefilled with the current address and saves what is typed`() = runDesktopComposeUiTest(393, 852) {
        val saved = mutableListOf<String>()
        setContent {
            GcTheme(darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { CheckingFrame(true, false, settings(), {}, { saved += it }) }
            }
        }
        waitForIdle()
        assertTrue(onAllNodes(hasContentDescription("Server")).fetchSemanticsNodes().isEmpty(), "the field is closed until Ander adres")
        onNode(isButton("Ander adres")).performClick()
        waitForIdle()
        val field = onNodeWithContentDescription("Server")
        field.assertExists()
        assertEquals("http://192.168.1.18:8080", field.fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
        field.performTextReplacement("http://192.168.1.30:8080")
        onNode(isButton("Opslaan")).performClick()
        assertEquals(listOf("http://192.168.1.30:8080"), saved)
        assertEquals(1, onAllNodes(isButton("Opslaan")).fetchSemanticsNodes().size)
    }

    @Test
    fun `the English words say server and other address`() = runDesktopComposeUiTest(393, 852) {
        setContent {
            GcTheme(darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.EN) { CheckingFrame(true, true, settings("en"), {}, {}, startEditing = true) }
            }
        }
        waitForIdle()
        onNodeWithText("Cannot reach 192.168.1.18:8080.").assertExists()
        onNode(isButton("Try again")).assertExists()
        onNode(isButton("Save")).assertExists()
        onNodeWithText("That is not a valid address. For example: https://opencoach.example.nl.").assertExists()
    }

    private fun answering(body: String) = HttpClient(MockEngine { respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) })

    @Test
    fun `a tap on Opnieuw proberen runs the session check again and leaves the frame`() = runDesktopComposeUiTest(393, 852) {
        val settings = settings()
        val tokens = InMemoryTokenStore()
        val auth = AuthStore(CoroutineScope(Dispatchers.Unconfined), settings, tokens, { OpenCoachApi(it, answering("""{"authEnabled":false,"authenticated":true,"user":null}"""), tokens) }, initial = AuthState.Unreachable())
        setContent { GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { CheckingScreen(auth, settings) } } }
        waitForIdle()
        onNode(isButton("Opnieuw proberen")).performClick()
        waitUntil(timeoutMillis = 5_000) { auth.state.value == AuthState.Ready }
    }

    @Test
    fun `a tap on Opslaan in the address editor saves the address and checks it at once`() = runDesktopComposeUiTest(393, 852) {
        val settings = settings()
        val tokens = InMemoryTokenStore()
        val auth = AuthStore(CoroutineScope(Dispatchers.Unconfined), settings, tokens, { OpenCoachApi(it, answering("""{"authEnabled":false,"authenticated":true,"user":null}"""), tokens) }, initial = AuthState.Unreachable())
        setContent { GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { CheckingScreen(auth, settings) } } }
        waitForIdle()
        onNode(isButton("Ander adres")).performClick()
        waitForIdle()
        onNodeWithContentDescription("Server").performTextReplacement("http://192.168.1.30:8080")
        onNode(isButton("Opslaan")).performClick()
        waitUntil(timeoutMillis = 5_000) { auth.state.value == AuthState.Ready }
        assertEquals("http://192.168.1.30:8080", settings.serverUrl.value)
    }

    @Test
    fun `the waiting line shows the standard spinner beside Verbinden and no cairn`() = runDesktopComposeUiTest(393, 852) {
        mainClock.autoAdvance = false
        setContent {
            GcTheme(darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalAuthIntro provides AuthIntro.alreadyPlayed()) {
                    CheckingFrame(false, false, settings(), {}, {})
                }
            }
        }
        // The line and its spinner come after 250 ms (D17): not before.
        mainClock.advanceTimeBy(100)
        assertTrue(onAllNodesWithTag(CHECKING_SPINNER_TAG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "nothing but the brand block in the first 250 ms")
        mainClock.advanceTimeBy(400)
        val spinner = onNodeWithTag(CHECKING_SPINNER_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val line = onNodeWithText("Verbinden met 192.168.1.18:8080…", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(spinner.boundsInRoot.right <= line.boundsInRoot.left, "the spinner sits before the line")
        assertTrue(kotlin.math.abs(spinner.boundsInRoot.center.y - line.boundsInRoot.center.y) < 12f, "on the line's height")
        assertEquals(0, onAllNodes(hasContentDescription("Cairn")).fetchSemanticsNodes().size, "no cairn mark")
    }

    // ---- the third form: the server is below the app's minimum (ADR 0044 section 4, BL-005)

    private class Opened : UriHandler {
        val uris = mutableListOf<String>()
        override fun openUri(uri: String) { uris += uri }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.textOf(tag: String): String? =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    private fun androidx.compose.ui.test.ComposeUiTest.tooOldFrame(
        tooOld: AuthState.ServerTooOld, opened: Opened = Opened(), lang: Lang = Lang.NL,
        onRetry: () -> Unit = {}, onSave: (String) -> Unit = {}, startEditing: Boolean = false, native: NativeNav? = null,
    ) = setContent {
        GcTheme(darkOverride = false) {
            CompositionLocalProvider(LocalLang provides lang, LocalUriHandler provides opened, LocalNativeNav provides native) {
                CheckingFrame(false, tooOld.invalidUrl, settings(if (lang == Lang.EN) "en" else "nl"), onRetry, onSave, startEditing, tooOld)
            }
        }
    }

    @Test
    fun `the update screen names the server version and the minimum`() = runDesktopComposeUiTest(393, 852) {
        tooOldFrame(AuthState.ServerTooOld("0.2.0", "0.3.0"))
        waitForIdle()
        assertEquals("Werk je server bij", textOf(SERVER_OLD_TITLE_TAG))
        assertEquals("Je server draait OpenCoach 0.2.0. Deze app heeft 0.3.0 of nieuwer nodig.", textOf(SERVER_OLD_BODY_TAG))
        assertTrue(onAllNodes(hasContentDescription("Kan 192.168.1.18:8080 niet bereiken.")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `the update screen without a version says an older version`() = runDesktopComposeUiTest(393, 852) {
        tooOldFrame(AuthState.ServerTooOld(null, "0.3.0"), lang = Lang.EN)
        waitForIdle()
        assertEquals("Update your server", textOf(SERVER_OLD_TITLE_TAG))
        assertEquals("Your server runs an older version of OpenCoach. This app needs 0.3.0 or newer.", textOf(SERVER_OLD_BODY_TAG))
    }

    @Test
    fun `the link of the update screen opens the update docs through the system handler when the shell has no native nav`() = runDesktopComposeUiTest(393, 852) {
        val opened = Opened()
        tooOldFrame(AuthState.ServerTooOld("0.2.0", "0.3.0"), opened)
        waitForIdle()
        assertTrue(opened.uris.isEmpty())
        onNodeWithTag(SERVER_OLD_LINK_TAG, useUnmergedTree = true).performTouchInput { click(Offset(10f, centerY)) }
        assertEquals(listOf("https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#day-to-day"), opened.uris)
    }

    @Test
    fun `the link of the update screen uses the system handler even when a native nav is provided because the pre-login shell drops safari routes`() = runDesktopComposeUiTest(393, 852) {
        val opened = Opened()
        val routes = mutableListOf<Pair<String, String>>()
        tooOldFrame(AuthState.ServerTooOld("0.2.0", "0.3.0"), opened, native = NativeNav({ k, a -> routes += k to a }, {}))
        waitForIdle()
        onNodeWithTag(SERVER_OLD_LINK_TAG, useUnmergedTree = true).performTouchInput { click(Offset(10f, centerY)) }
        assertEquals(listOf("https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#day-to-day"), opened.uris)
        assertTrue(routes.isEmpty(), "no safari route: the shell's checking screen would drop it")
    }

    @Test
    fun `the link and the line for someone else sit under the body in the bar column and above the buttons`() = runDesktopComposeUiTest(393, 852) {
        tooOldFrame(AuthState.ServerTooOld("0.2.0", "0.3.0"))
        waitForIdle()
        fun bounds(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val body = bounds(SERVER_OLD_BODY_TAG)
        val link = bounds(SERVER_OLD_LINK_TAG)
        val note = bounds(SERVER_OLD_NOT_YOURS_TAG)
        val retry = onNode(isButton("Opnieuw proberen")).fetchSemanticsNode().boundsInRoot
        assertTrue(link.top >= body.bottom, "link under the body")
        assertTrue(note.top >= link.bottom, "the line for someone else under the link")
        assertTrue(retry.top >= note.bottom, "the buttons come after")
        assertEquals(body.left, link.left, "start-aligned with the body")
        assertEquals("Beheert iemand anders de server? Vraag het dan aan die persoon.", textOf(SERVER_OLD_NOT_YOURS_TAG))
    }

    @Test
    fun `an invalid address on the update screen flags the field and does not say cannot reach`() = runDesktopComposeUiTest(393, 852) {
        tooOldFrame(AuthState.ServerTooOld("0.2.0", "0.3.0", invalidUrl = true), startEditing = true)
        waitForIdle()
        onNodeWithText("Dat is geen geldig adres. Bijvoorbeeld: https://opencoach.example.nl.").assertExists()
        assertEquals("Werk je server bij", textOf(SERVER_OLD_TITLE_TAG))
        assertTrue(onAllNodesWithText("Kan 192.168.1.18:8080 niet bereiken.").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `an invalid address saved on the update screen keeps the update screen`() = runDesktopComposeUiTest(393, 852) {
        val settings = settings()
        val tokens = InMemoryTokenStore()
        val client = HttpClient(MockEngine { respond("""{"authEnabled":false,"authenticated":true,"server":{"version":"0.2.0","api":1}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) })
        val auth = AuthStore(CoroutineScope(Dispatchers.Unconfined), settings, tokens, { OpenCoachApi(it, client, tokens) }, initial = AuthState.ServerTooOld("0.2.0", "0.3.0"), minServer = ServerNeed(2, "0.3.0"))
        setContent { GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { CheckingScreen(auth, settings) } } }
        waitForIdle()
        onNode(isButton("Ander adres")).performClick()
        waitForIdle()
        onNodeWithContentDescription("Server").performTextReplacement("not a url")
        onNode(isButton("Opslaan")).performClick()
        waitUntil(timeoutMillis = 5_000) { auth.state.value == AuthState.ServerTooOld("0.2.0", "0.3.0", invalidUrl = true) }
        waitForIdle()
        onNodeWithText("Dat is geen geldig adres. Bijvoorbeeld: https://opencoach.example.nl.").assertExists()
        assertEquals("Werk je server bij", textOf(SERVER_OLD_TITLE_TAG))
    }

    @Test
    fun `the unreachable frame has no update link`() = runDesktopComposeUiTest(393, 852) {
        setContent { GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { CheckingFrame(true, false, settings(), {}, {}) } } }
        waitForIdle()
        assertTrue(onAllNodesWithTag(SERVER_OLD_LINK_TAG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodesWithTag(SERVER_OLD_NOT_YOURS_TAG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `the update screen retry button and address field work as on the unreachable frame`() = runDesktopComposeUiTest(393, 852) {
        var retried = 0
        val saved = mutableListOf<String>()
        tooOldFrame(AuthState.ServerTooOld("0.2.0", "0.3.0"), onRetry = { retried++ }, onSave = { saved += it })
        waitForIdle()
        onNode(isButton("Opnieuw proberen")).performClick()
        assertEquals(1, retried)
        onNode(isButton("Ander adres")).performClick()
        waitForIdle()
        val field = onNodeWithContentDescription("Server")
        assertEquals("http://192.168.1.18:8080", field.fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
        field.performTextReplacement("http://192.168.1.30:8080")
        onNode(isButton("Opslaan")).performClick()
        assertEquals(listOf("http://192.168.1.30:8080"), saved)
    }

    @Test
    fun `the app shows only the update screen and sends no request when the state is ServerTooOld`() = runDesktopComposeUiTest(393, 852) {
        val settings = settings()
        var requests = 0
        val api = OpenCoachApi("http://192.168.1.18:8080", HttpClient(MockEngine { requests++; respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) }))
        setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val host = androidx.compose.runtime.remember { AppHost(settings, { api }, scope, initialAuth = AuthState.ServerTooOld("0.2.0", "0.3.0")) }
            App(settings, apiFor = { api }, host = host, darkOverride = false)
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SERVER_OLD_TITLE_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertEquals(0, onAllNodesWithText(Lang.NL.dict.common.nav.today).fetchSemanticsNodes().size, "no tab bar")
        assertEquals(0, requests, "no other request")
    }

    @Test
    fun `a tap on Opnieuw proberen on the update screen asks the session again and leaves it when the server was updated`() = runDesktopComposeUiTest(393, 852) {
        val settings = settings()
        val tokens = InMemoryTokenStore()
        var api = 1
        val client = HttpClient(MockEngine { respond("""{"authEnabled":false,"authenticated":true,"server":{"version":"0.3.0","api":$api}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) })
        val auth = AuthStore(CoroutineScope(Dispatchers.Unconfined), settings, tokens, { OpenCoachApi(it, client, tokens) }, initial = AuthState.ServerTooOld("0.2.0", "0.3.0"), minServer = ServerNeed(2, "0.3.0"))
        setContent { GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { CheckingScreen(auth, settings) } } }
        waitForIdle()
        onNode(isButton("Opnieuw proberen")).performClick()
        waitUntil(timeoutMillis = 5_000) { auth.state.value == AuthState.ServerTooOld("0.3.0", "0.3.0") }
        waitForIdle()
        assertEquals("Je server draait OpenCoach 0.3.0. Deze app heeft 0.3.0 of nieuwer nodig.", textOf(SERVER_OLD_BODY_TAG))
        api = 2
        onNode(isButton("Opnieuw proberen")).performClick()
        waitUntil(timeoutMillis = 5_000) { auth.state.value == AuthState.Ready }
    }
}
