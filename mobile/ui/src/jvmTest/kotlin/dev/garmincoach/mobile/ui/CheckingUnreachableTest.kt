package dev.garmincoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.auth.InMemoryTokenStore
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.state.AuthStore
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import dev.garmincoach.mobile.ui.screens.login.AuthIntro
import dev.garmincoach.mobile.ui.screens.login.CHECKING_SPINNER_TAG
import dev.garmincoach.mobile.ui.screens.login.CheckingFrame
import dev.garmincoach.mobile.ui.screens.login.CheckingScreen
import dev.garmincoach.mobile.ui.screens.login.LocalAuthIntro
import dev.garmincoach.mobile.ui.theme.GcTheme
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
        val auth = AuthStore(CoroutineScope(Dispatchers.Unconfined), settings, tokens, { GarminCoachApi(it, answering("""{"authEnabled":false,"authenticated":true,"user":null}"""), tokens) }, initial = AuthState.Unreachable())
        setContent { GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { CheckingScreen(auth, settings) } } }
        waitForIdle()
        onNode(isButton("Opnieuw proberen")).performClick()
        waitUntil(timeoutMillis = 5_000) { auth.state.value == AuthState.Ready }
    }

    @Test
    fun `a tap on Opslaan in the address editor saves the address and checks it at once`() = runDesktopComposeUiTest(393, 852) {
        val settings = settings()
        val tokens = InMemoryTokenStore()
        val auth = AuthStore(CoroutineScope(Dispatchers.Unconfined), settings, tokens, { GarminCoachApi(it, answering("""{"authEnabled":false,"authenticated":true,"user":null}"""), tokens) }, initial = AuthState.Unreachable())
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
}
