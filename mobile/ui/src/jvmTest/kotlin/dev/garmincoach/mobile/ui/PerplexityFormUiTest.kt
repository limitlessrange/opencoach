package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.screens.settings.ModelFormPage
import dev.garmincoach.mobile.ui.screens.settings.PERPLEXITY_CONSOLE_URL
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0021 R48: the Perplexity kind of the Taalmodel form. Part of `jvmTest`; never delete it. */
@OptIn(ExperimentalTestApi::class)
class PerplexityFormUiTest {
    private val modelNone = """{"provider":"none","baseUrl":null,"model":null,"providerName":null,"apiKeySet":false,"structuredOutput":false,"managedBy":null,"lastCheck":null}"""
    private val opened = mutableListOf<Pair<String, String>>()

    @Composable
    private fun Page(debug: String?) {
        val scope = rememberCoroutineScope()
        val pair = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/coach/connection" to modelNone)))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) to api
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ k, a -> opened += k to a }, {})) {
                ModelFormPage(pair.first.stores.coach, pair.second, false, {}, { _, _ -> }, debug)
            }
        }
    }

    @Test
    fun `with Perplexity the Adres and Naam rows are gone and the key row has its words and a link that opens the console`() = runDesktopComposeUiTest(393, 1400) {
        setContent { Page("perplexity") }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        // The text inputs left are the key and the two price fields (ADR 0043; Model and Reservemodel are picker boxes): no Adres field, no Naam field.
        assertEquals(3, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size, "the key field and the two price fields")
        assertTrue(onAllNodes(hasText("Maak een sleutel aan bij Perplexity", substring = true)).fetchSemanticsNodes().isNotEmpty(), "the help words")
        val keyTop = onNodeWithTag("perplexity-key-link").fetchSemanticsNode().boundsInRoot.top
        val fieldTop = onAllNodes(hasSetTextAction()).onFirst().fetchSemanticsNode().boundsInRoot.top
        assertTrue(keyTop > fieldTop, "the link sits under the key field ($fieldTop < $keyTop)")
        onNodeWithTag("perplexity-key-link").performClick()
        assertEquals(listOf("safari" to PERPLEXITY_CONSOLE_URL), opened)
    }

    @Test
    fun `with Perplexity the link is a whole clickable row of 44 dp and Model says it is chosen for you without the key first hint`() = runDesktopComposeUiTest(393, 1400) {
        setContent { Page("perplexity") }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Al voor je gekozen", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Vul eerst je API-sleutel", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no key first hint")
        assertTrue(onAllNodes(hasText("Vul dan eerst je API-sleutel in", substring = true)).fetchSemanticsNodes().isNotEmpty(), "R49.2: the line says why the Model row does not open yet")
        val row = onNodeWithTag("perplexity-key-link")
        row.assertHasClickAction()
        val node = row.fetchSemanticsNode()
        assertTrue(node.size.height >= 44 * density.density, "the row is at least 44 dp high (${node.size.height} px at ${density.density})")
        val role = node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Role)
        assertTrue(role == androidx.compose.ui.semantics.Role.Button, "button semantics, was $role")
    }

    @Test
    fun `with a key typed the Perplexity line no longer asks for one`() = runDesktopComposeUiTest(393, 1400) {
        setContent { Page("perplexity") }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Vul dan eerst je API-sleutel in", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasSetTextAction()).onFirst().performTextInput("k")
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Vul dan eerst je API-sleutel in", substring = true)).fetchSemanticsNodes().isEmpty() }
        assertTrue(onAllNodes(hasText("Al voor je gekozen; je hoeft hier niets te doen.")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `with Gemini the key first hint shows and there is no chosen for you line`() = runDesktopComposeUiTest(393, 1400) {
        setContent { Page(null) }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Vul eerst je API-sleutel", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Al voor je gekozen", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `with Gemini the Adres row shows and there is no key link`() = runDesktopComposeUiTest(393, 1400) {
        setContent { Page(null) }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(4, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size, "Adres, the key and the two price fields (ADR 0043)")
        assertTrue(onAllNodes(androidx.compose.ui.test.hasTestTag("perplexity-key-link")).fetchSemanticsNodes().isEmpty())
    }
}
