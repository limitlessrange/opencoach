package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.ownData
import dev.opencoach.mobile.i18n.second
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_CANCEL_TAG
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_VERB_TAG
import dev.opencoach.mobile.ui.screens.settings.DevicesPage
import dev.opencoach.mobile.ui.screens.settings.DevicesTags
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0049 section 3.6 (#47) "Apparaten" on the page: the rows of the sessions fixture, the end button on every other device only, the question first
 * (Annuleren first, then the verb), the end-all set apart below the list, the line of an old server, and where things stand at the default size and at AX5.
 */
@OptIn(ExperimentalTestApi::class)
class DevicesUiTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val whole = Json.parseToJsonElement(File(fixtures, "sessions.json").readText()).jsonObject
    private val several = whole.getValue("several").toString()
    private val onlyThis = whole.getValue("onlyThis").toString()
    private val nl = Lang.NL.second

    private fun api(seen: MutableList<String>, answer: (String) -> Pair<HttpStatusCode, String>) = OpenCoachApi("http://fixtures", HttpClient(MockEngine { req ->
        synchronized(seen) { seen += "${req.method.value} ${req.url.encodedPath}" }
        val (status, body) = answer("${req.method.value} ${req.url.encodedPath}")
        respond(body, status, if (status.value >= 400) problem else json)
    }), null)

    private fun ComposeUiTest.page(api: OpenCoachApi, a11y: PlatformA11y? = null, debug: String? = null) = setContent {
        GcTheme(darkOverride = false, a11yOverride = a11y) { CompositionLocalProvider(LocalLang provides Lang.NL) { DevicesPage(api, {}, debug) } }
    }

    @Test
    fun `end-all is off while one device is ending or all are and on otherwise`() {
        for ((debug, enabled) in listOf<Pair<String?, Boolean>>(null to true, "ending" to false, "endingOthers" to false)) runDesktopComposeUiTest(393, 1200) {
            page(api(mutableListOf(), server()), debug = debug)
            loaded()
            waitUntil(timeoutMillis = 10_000) { present(DevicesTags.END_OTHERS) }
            waitForIdle()
            val button = onNode(androidx.compose.ui.test.hasText(nl["devices.endOthers"]) and androidx.compose.ui.test.hasClickAction())
            if (enabled) button.assertIsEnabled() else button.assertIsNotEnabled()
        }
    }

    @Test
    fun `the dates stay on one line each at 393 wide and the name is bold with this device light`() = runDesktopComposeUiTest(393, 1400) {
        page(api(mutableListOf(), server()))
        loaded()
        for (id in listOf(41, 38, 40, 12)) {
            val seen = bounds(DevicesTags.SEEN_PREFIX + id).height
            val since = bounds(DevicesTags.SINCE_PREFIX + id).height
            assertEquals(seen, since, 0.5f, "row $id: the since line is one line like the seen line")
        }
        val spans = onNodeWithTag(DevicesTags.NAME_PREFIX + 41, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().first().spanStyles
        assertEquals(listOf(600, 400), spans.map { it.item.fontWeight?.weight }, "name 600 then dit apparaat 400")
        val other = onNodeWithTag(DevicesTags.NAME_PREFIX + 38, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().first().spanStyles
        assertEquals(listOf(600), other.map { it.item.fontWeight?.weight })
    }

    @Test
    fun `the question stands directly under its row and end-all is off only while its own question is open`() = runDesktopComposeUiTest(393, 1800) {
        page(api(mutableListOf(), server()))
        loaded()
        onNodeWithTag(DevicesTags.END_PREFIX + 38).performClick()
        waitForIdle()
        val card = bounds(CONFIRM_CANCEL_TAG)
        assertTrue(card.top >= bounds(DevicesTags.ROW_PREFIX + 38).bottom - 1f, "card below row 38")
        assertTrue(card.bottom <= bounds(DevicesTags.ROW_PREFIX + 40).top + 1f, "card above the next row")
        val endAll = {
            onNode(androidx.compose.ui.test.hasText(nl["devices.endOthers"]) and androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasTestTag(CONFIRM_VERB_TAG).not())
        }
        endAll().assertIsEnabled()
        onNodeWithTag(CONFIRM_CANCEL_TAG).performClick()
        waitForIdle()
        endAll().performClick()
        waitForIdle()
        assertTrue(present(CONFIRM_VERB_TAG), "the end-all question is up")
        assertTrue(bounds(CONFIRM_CANCEL_TAG).top >= bounds(DevicesTags.ROW_PREFIX + 12).bottom - 1f, "its card stands under the whole list")
        endAll().assertIsNotEnabled()
        onNodeWithTag(CONFIRM_CANCEL_TAG).performClick()
        waitForIdle()
        endAll().assertIsEnabled()
    }

    private fun ComposeUiTest.present(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.bounds(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    private fun ComposeUiTest.loaded() = waitUntil(timeoutMillis = 10_000) { present(DevicesTags.INTRO) }

    private fun server(sessions: String = several): (String) -> Pair<HttpStatusCode, String> = { call ->
        when {
            call == "GET /api/auth/sessions" -> HttpStatusCode.OK to sessions
            call.startsWith("DELETE") || call == "POST /api/auth/sessions/end-others" -> HttpStatusCode.NoContent to ""
            else -> HttpStatusCode.NotFound to """{"status":404,"code":"AUTH_DISABLED"}"""
        }
    }

    @Test
    fun `every session of the fixture is a row and only the other devices have an end button`() = runDesktopComposeUiTest(393, 1200) {
        page(api(mutableListOf(), server()))
        loaded()
        listOf(41, 38, 40, 12).forEach { assertTrue(present(DevicesTags.ROW_PREFIX + it), "row $it") }
        assertFalse(present(DevicesTags.END_PREFIX + 41), "this device has no end button")
        listOf(38, 40, 12).forEach { assertTrue(present(DevicesTags.END_PREFIX + it), "end button $it") }
        assertTrue(present(DevicesTags.END_OTHERS))
        assertFalse(present(DevicesTags.ONLY_THIS))
    }

    @Test
    fun `with only this device there is no end-all and the page says so`() = runDesktopComposeUiTest(393, 900) {
        page(api(mutableListOf(), server(onlyThis)))
        loaded()
        assertFalse(present(DevicesTags.END_OTHERS))
        assertTrue(present(DevicesTags.ONLY_THIS))
        assertEquals(listOf(nl["devices.onlyThis"]), onNodeWithTag(DevicesTags.ONLY_THIS).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
    }

    @Test
    fun `ending a device asks first and sends the delete only from the verb`() = runDesktopComposeUiTest(393, 1400) {
        val seen = mutableListOf<String>()
        page(api(seen, server()))
        loaded()
        onNodeWithTag(DevicesTags.END_PREFIX + 38).performClick()
        waitForIdle()
        assertTrue(present(CONFIRM_CANCEL_TAG) && present(CONFIRM_VERB_TAG), "the question is up")
        assertTrue(bounds(CONFIRM_CANCEL_TAG).left <= bounds(CONFIRM_VERB_TAG).left, "Annuleren first")
        assertEquals(listOf("GET /api/auth/sessions"), synchronized(seen) { seen.toList() }, "nothing sent before the verb")
        onNodeWithTag(CONFIRM_CANCEL_TAG).performClick()
        waitForIdle()
        assertEquals(listOf("GET /api/auth/sessions"), synchronized(seen) { seen.toList() }, "Annuleren sends nothing")
        onNodeWithTag(DevicesTags.END_PREFIX + 38).performClick()
        waitForIdle()
        onNodeWithTag(CONFIRM_VERB_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(seen) { seen.size >= 3 } }
        assertEquals(listOf("GET /api/auth/sessions", "DELETE /api/auth/sessions/38", "GET /api/auth/sessions"), synchronized(seen) { seen.toList() })
    }

    @Test
    fun `ending all others asks first and sends one post`() = runDesktopComposeUiTest(393, 1400) {
        val seen = mutableListOf<String>()
        page(api(seen, server()))
        loaded()
        onNodeWithTag(DevicesTags.END_OTHERS).performClick()
        waitForIdle()
        assertEquals(listOf("GET /api/auth/sessions"), synchronized(seen) { seen.toList() }, "the question comes first")
        onNodeWithTag(CONFIRM_VERB_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(seen) { seen.size >= 3 } }
        assertEquals(listOf("GET /api/auth/sessions", "POST /api/auth/sessions/end-others", "GET /api/auth/sessions"), synchronized(seen) { seen.toList() })
    }

    @Test
    fun `an older server without the path says account-oldServer with a retry`() = runDesktopComposeUiTest(393, 900) {
        page(api(mutableListOf()) { HttpStatusCode.NotFound to "" })
        waitUntil(timeoutMillis = 10_000) { present(DevicesTags.READ_ERROR) }
        assertEquals(listOf(Lang.NL.ownData["account.oldServer"]), onNodeWithTag(DevicesTags.READ_ERROR).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
    }

    @Test
    fun `the intro is above the list and the end-all is below it`() = runDesktopComposeUiTest(393, 1400) {
        page(api(mutableListOf(), server()))
        loaded()
        assertTrue(bounds(DevicesTags.INTRO).top < bounds(DevicesTags.ROW_PREFIX + 41).top, "intro above the first row")
        assertTrue(bounds(DevicesTags.ROW_PREFIX + 12).top < bounds(DevicesTags.END_OTHERS).top, "end-all below the last row")
    }

    @Test
    fun `at the default size the end button stands beside the text and at AX5 under it`() {
        runDesktopComposeUiTest(393, 1400) {
            page(api(mutableListOf(), server()))
            loaded()
            val row = bounds(DevicesTags.ROW_PREFIX + 38)
            val end = bounds(DevicesTags.END_PREFIX + 38)
            assertTrue(end.left > row.left + 150f, "default: the button is at the end of the row: $row $end")
            assertTrue(end.top < row.top + 60f, "default: and on the first line: $row $end")
        }
        runDesktopComposeUiTest(393, 6000) {
            page(api(mutableListOf(), server()), PlatformA11y.Ax5)
            loaded()
            val row = bounds(DevicesTags.ROW_PREFIX + 38)
            val end = bounds(DevicesTags.END_PREFIX + 38)
            assertTrue(end.top > row.top + 200f, "AX5: the button moved under the text: $row $end")
            assertTrue(end.bottom <= row.bottom + 1f, "AX5: and stays inside its row: $row $end")
        }
    }
}
