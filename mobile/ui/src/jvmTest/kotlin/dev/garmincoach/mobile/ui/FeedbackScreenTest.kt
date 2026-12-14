package dev.garmincoach.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.photo.PhotoAttachment
import dev.garmincoach.mobile.photo.PhotoPicker
import dev.garmincoach.mobile.photo.PhotoResult
import dev.garmincoach.mobile.photo.PhotoSource
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.FeedbackStore
import dev.garmincoach.mobile.ui.screens.settings.FeedbackFormPage
import dev.garmincoach.mobile.ui.screens.settings.FeedbackGroup
import dev.garmincoach.mobile.ui.screens.settings.FeedbackTags
import dev.garmincoach.mobile.ui.screens.settings.SettingsScreen
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A photo library that answers at once with [result]; the sources asked for are recorded. */
internal class LibraryPicker(var result: PhotoResult = PhotoResult.Picked(PhotoAttachment("image/jpeg", "AAEC"))) : PhotoPicker {
    override val cameraAvailable = true
    val asked = mutableListOf<PhotoSource>()
    override fun access() = CameraAccess.AUTHORIZED
    override fun pick(source: PhotoSource, onResult: (PhotoResult) -> Unit) { asked += source; onResult(result) }
    override fun openSettings() {}
}

/**
 * Instellingen › Feedback geven in the app (ADR 0032 section 9, design D88): the row only when the server says it is on, Versturen disabled for an
 * empty text, the counter and its spoken form, the warning next to the picker before and after a pick, no picker when the server takes no
 * screenshot, the sent line with the focus, the error line as an assertive live region, and the question before a dirty form is discarded.
 * Synthetic fixture `feedback-info.json` (the contract's shape). Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class FeedbackScreenTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val info = File(fixtures, "feedback-info.json").readText()
    private val ok = mapOf("/api/feedback" to info, "POST /api/feedback" to "")
    private val limit = """429 {"code":"FEEDBACK_DAILY_LIMIT"}"""

    @Composable
    private fun Host(routes: Map<String, String>, writes: MutableList<String>, picker: PhotoPicker = LibraryPicker(), lang: Lang = Lang.NL, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.code)))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(s, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { it.photos.target = picker }
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides lang) { content(host) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun androidx.compose.ui.test.ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun synced(writes: List<String>, prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }

    // ---- the row on the root ----

    @Test
    fun `the row shows only when the server says feedback is on`() = runDesktopComposeUiTest(393, 852) {
        val on = mutableListOf<Pair<String, String>>()
        setContent { Host(ok, mutableListOf()) { h -> Column { FeedbackGroup(h.stores.feedback) { page, arg -> on += page to arg } } } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.ROW) }
        onNodeWithTag(FeedbackTags.ROW, useUnmergedTree = true).performClick()
        assertEquals(listOf("feedback" to ""), on)
    }

    /** Nothing is drawn for [answer]: `available` false, a failed read, or a read that never answers (loading). */
    private fun androidx.compose.ui.test.ComposeUiTest.quiet(answer: String) {
        setContent { Host(mapOf("/api/feedback" to answer), mutableListOf()) { h -> Column { FeedbackGroup(h.stores.feedback) { _, _ -> } } } }
        waitForIdle()
        Thread.sleep(500)
        waitForIdle()
        assertFalse(tagged(FeedbackTags.ROW), "no row for $answer")
        assertFalse(has("Feedback"), "no group header for $answer")
    }

    @Test
    fun `the row is not drawn when the server says it is off`() = runDesktopComposeUiTest(393, 852) { quiet("""{"available": false, "screenshots": false, "dailyLimit": 5}""") }

    @Test
    fun `the row is not drawn when the read failed`() = runDesktopComposeUiTest(393, 852) { quiet("""500 {"code":"BOOM"}""") }

    @Test
    fun `the row is not drawn while the read is loading`() = runDesktopComposeUiTest(393, 852) { quiet("HANG") }

    @Test
    fun `the Feedback group sits directly above Over on the Instellingen root`() = runDesktopComposeUiTest(393, 3200) {
        setContent {
            Host(ok, mutableListOf()) { h ->
                val s = h.stores
                CompositionLocalProvider(LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    SettingsScreen(h.settings, s.sync, s.api, auth = h.auth, coach = s.coach, plan = s.plan, garmin = s.garmin, admin = s.admin, app = s)
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.ROW) }
        val row = onNodeWithTag(FeedbackTags.ROW, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        val about = onAllNodesWithText("Over", useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot.top
        val language = onAllNodesWithText("Taal", useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot.top
        assertTrue(language < row && row < about, "Taal < Feedback geven < Over: $language $row $about")
        assertTrue(has("Feedback") && has("Feedback geven"), "the group header and its one row")
    }

    // ---- the form ----

    @Test
    fun `Versturen is disabled for an empty text and enabled after typing`() = runDesktopComposeUiTest(393, 2000) {
        val writes = mutableListOf<String>()
        setContent { Host(ok, writes) { h -> FeedbackFormPage(h.stores.feedback) {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        onNodeWithText("Versturen").assertIsNotEnabled()
        onNode(hasSetTextAction()).performTextInput("   ")
        waitForIdle()
        onNodeWithText("Versturen").assertIsNotEnabled()
        onNode(hasSetTextAction()).performTextInput("De HRV klopt niet")
        waitForIdle()
        onNodeWithText("Versturen").assertIsEnabled()
        assertTrue(synced(writes, "POST /api/feedback").isEmpty(), "nothing was sent")
    }

    @Test
    fun `the counter shows n of 2000 and its spoken form`() = runDesktopComposeUiTest(393, 2000) {
        setContent { Host(ok, mutableListOf()) { h -> FeedbackFormPage(h.stores.feedback) {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        assertTrue(has("0/2000"))
        onNode(hasSetTextAction()).performTextInput("Hallo")
        waitForIdle()
        assertTrue(has("5/2000"))
        val node = onNodeWithTag(FeedbackTags.COUNTER, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(listOf("5 van 2000 tekens"), node.config.getOrNull(SemanticsProperties.ContentDescription))
        // Quiet below 1900: no live region.
        assertEquals(null, node.config.getOrNull(SemanticsProperties.LiveRegion))
    }

    @Test
    fun `the counter becomes a polite live region from 1900`() = runDesktopComposeUiTest(393, 2000) {
        setContent { Host(ok, mutableListOf()) { h -> h.stores.feedback.setText("a".repeat(1900)); FeedbackFormPage(h.stores.feedback) {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.COUNTER) }
        val node = onNodeWithTag(FeedbackTags.COUNTER, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, node.config.getOrNull(SemanticsProperties.LiveRegion))
    }

    @Test
    fun `the warning is under the picker before and after a pick and the pick is the library`() = runDesktopComposeUiTest(393, 2400) {
        val picker = LibraryPicker()
        setContent { Host(ok, mutableListOf(), picker) { h -> FeedbackFormPage(h.stores.feedback) {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.ADD) }
        assertTrue(tagged(FeedbackTags.WARNING), "warning before a pick")
        val add = onNodeWithTag(FeedbackTags.ADD, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom
        val warning = onNodeWithTag(FeedbackTags.WARNING, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue(warning >= add, "the warning sits under the button")
        onNodeWithTag(FeedbackTags.ADD, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.REMOVE) }
        assertEquals(listOf(PhotoSource.LIBRARY), picker.asked)
        assertTrue(tagged(FeedbackTags.THUMB) && tagged(FeedbackTags.WARNING), "thumbnail and warning after a pick")
        assertFalse(tagged(FeedbackTags.ADD), "the remove button takes the add button's place")
        onNodeWithTag(FeedbackTags.REMOVE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.ADD) }
        assertTrue(tagged(FeedbackTags.WARNING))
    }

    @Test
    fun `no picker and no warning when the server takes no screenshot`() = runDesktopComposeUiTest(393, 2000) {
        setContent { Host(ok + ("/api/feedback" to """{"available": true, "screenshots": false, "dailyLimit": 5}"""), mutableListOf()) { h -> FeedbackFormPage(h.stores.feedback) {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        Thread.sleep(500)
        waitForIdle()
        assertFalse(tagged(FeedbackTags.ADD) || tagged(FeedbackTags.WARNING))
        assertTrue(tagged(FeedbackTags.SENDS), "the footnote of what goes along stays")
    }

    @Test
    fun `sending moves the focus to the sent line and Nog iets sturen shows an empty form`() = runDesktopComposeUiTest(393, 2000) {
        val writes = mutableListOf<String>()
        setContent { Host(ok, writes) { h -> FeedbackFormPage(h.stores.feedback) {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        onNode(hasSetTextAction()).performTextInput("Dank")
        waitForIdle()
        onNodeWithText("Versturen").performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.SENT) }
        waitForIdle()
        onNodeWithTag(FeedbackTags.SENT, useUnmergedTree = true).assertIsFocused()
        assertTrue(has("Bedankt, je feedback is binnen."))
        assertFalse(tagged(FeedbackTags.FIELD), "the form is replaced by the line")
        assertEquals(1, synced(writes, "POST /api/feedback").size)
        onNodeWithTag(FeedbackTags.AGAIN, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        assertTrue(has("0/2000"))
    }

    @Test
    fun `a 429 shows the limit as an assertive line and keeps the text`() = runDesktopComposeUiTest(393, 2000) {
        setContent { Host(ok + ("POST /api/feedback" to limit), mutableListOf()) { h -> FeedbackFormPage(h.stores.feedback) {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        onNode(hasSetTextAction()).performTextInput("Zesde keer")
        waitForIdle()
        onNodeWithText("Versturen").performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.ERROR) }
        val line = hasText("Je hebt vandaag al 5 keer feedback gestuurd. Morgen kan het weer.") and
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive)
        assertEquals(1, onAllNodes(line, useUnmergedTree = true).fetchSemanticsNodes().size, "one assertive line with the words")
        assertTrue(has("Zesde keer") || has("10/2000"), "the text is still in the form")
        onNodeWithText("Versturen").assertIsEnabled()
    }

    @Test
    fun `Annuleren asks before it discards typed text and leaves at once when clean`() = runDesktopComposeUiTest(393, 2000) {
        var left = 0
        setContent { Host(ok, mutableListOf()) { h -> FeedbackFormPage(h.stores.feedback) { left++ } } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        onNode(hasSetTextAction()).performTextInput("Half een bericht")
        waitForIdle()
        onNodeWithText("Annuleren").performClick()
        waitForIdle()
        assertEquals(0, left, "a dirty form does not leave without asking")
        assertTrue(has("Wijzigingen weggooien?"), "the question")
        onNodeWithText("Weggooien").performScrollTo().performClick()
        waitForIdle()
        assertEquals(1, left)
    }

    /** The form behind a door the test opens and closes, as the shell does: [open] false = the page is gone, true = it is opened again. */
    private fun androidx.compose.ui.test.ComposeUiTest.reopenable(routes: Map<String, String>, open: androidx.compose.runtime.MutableState<Boolean>, out: Array<FeedbackStore?>) {
        setContent {
            Host(routes, mutableListOf(), LibraryPicker()) { h ->
                out[0] = h.stores.feedback
                if (open.value) FeedbackFormPage(h.stores.feedback) { open.value = false }
            }
        }
    }

    @Test
    fun `the form opening by any route drops a screenshot that is on offer`() = runDesktopComposeUiTest(393, 2400) {
        val open = mutableStateOf(false)
        val out = arrayOfNulls<FeedbackStore>(1)
        reopenable(ok, open, out)
        waitUntil(timeoutMillis = 10_000) { out[0] != null }
        val store = assertNotNull(out[0])
        store.info.reload()
        waitUntil(timeoutMillis = 10_000) { store.screenshotsAllowed() }
        assertTrue(store.offerCapture(PhotoAttachment("image/jpeg", "AAEC"), "week", "", autoHide = false))
        assertTrue(store.offered.value)
        open.value = true
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        assertFalse(store.offered.value, "the bar goes when the form is on screen")
        assertNull(store.screenshot.value, "and nothing was attached")
    }

    @Test
    fun `Weggooien empties the store and reopening shows an empty form`() = runDesktopComposeUiTest(393, 2400) {
        val open = mutableStateOf(true)
        val out = arrayOfNulls<FeedbackStore>(1)
        reopenable(ok, open, out)
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.ADD) }
        onNode(hasSetTextAction()).performTextInput("Half een bericht")
        onNodeWithTag(FeedbackTags.ADD, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.REMOVE) }
        val store = assertNotNull(out[0])
        assertEquals("Half een bericht", store.text.value)
        onNodeWithText("Annuleren").performClick()
        waitForIdle()
        onNodeWithText("Weggooien").performScrollTo().performClick()
        waitForIdle()
        assertFalse(tagged(FeedbackTags.FIELD), "the page is gone")
        assertEquals("", store.text.value)
        assertNull(store.screenshot.value)
        open.value = true
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.ADD) }
        assertTrue(has("0/2000"), "an empty form")
        assertFalse(tagged(FeedbackTags.THUMB), "no screenshot")
    }

    @Test
    fun `leaving after a 204 and reopening shows an empty form and not the sent line`() = runDesktopComposeUiTest(393, 2000) {
        val open = mutableStateOf(true)
        val out = arrayOfNulls<FeedbackStore>(1)
        reopenable(ok, open, out)
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        onNode(hasSetTextAction()).performTextInput("Dank")
        waitForIdle()
        onNodeWithText("Versturen").performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.SENT) }
        onNodeWithText("Annuleren").performClick()
        waitForIdle()
        assertFalse(tagged(FeedbackTags.SENT))
        open.value = true
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        assertFalse(tagged(FeedbackTags.SENT), "not Bedankt")
        assertFalse(has("Bedankt"))
        assertTrue(has("0/2000"))
    }

    private val emoji = "😀"

    @Test
    fun `the field and the store both stop at 2000 UTF-16 units with an emoji at the limit`() = runDesktopComposeUiTest(393, 2400) {
        val out = arrayOfNulls<FeedbackStore>(1)
        setContent { Host(ok, mutableListOf()) { h -> out[0] = h.stores.feedback; FeedbackFormPage(h.stores.feedback) {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        val store = assertNotNull(out[0])
        // 1998 letters, then an emoji (2 units) ends exactly at 2000.
        onNode(hasSetTextAction()).performTextInput("a".repeat(1998) + emoji)
        waitForIdle()
        assertEquals(2000, store.text.value.length)
        assertTrue(has("2000/2000"))
        assertEquals(store.text.value, fieldText(), "the field shows what the store holds")
        // One more letter: neither grows.
        onNode(hasSetTextAction()).performTextInput("b")
        waitForIdle()
        assertEquals(2000, store.text.value.length)
        assertEquals(store.text.value, fieldText())
    }

    @Test
    fun `1999 letters and an emoji keep 1999 in both and never half an emoji`() = runDesktopComposeUiTest(393, 2400) {
        val out = arrayOfNulls<FeedbackStore>(1)
        setContent { Host(ok, mutableListOf()) { h -> out[0] = h.stores.feedback; FeedbackFormPage(h.stores.feedback) {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        val store = assertNotNull(out[0])
        onNode(hasSetTextAction()).performTextInput("a".repeat(1999) + emoji)
        waitForIdle()
        assertEquals("a".repeat(1999), store.text.value)
        assertTrue(has("1999/2000"))
        assertEquals(store.text.value, fieldText(), "the field does not show the emoji the store cut")
    }

    private fun androidx.compose.ui.test.ComposeUiTest.fieldText(): String =
        onNode(hasSetTextAction()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    @Test
    fun `Annuleren leaves at once when nothing was typed`() = runDesktopComposeUiTest(393, 2000) {
        var left = 0
        setContent { Host(ok, mutableListOf()) { h -> FeedbackFormPage(h.stores.feedback) { left++ } } }
        waitUntil(timeoutMillis = 10_000) { tagged(FeedbackTags.FIELD) }
        onNodeWithText("Annuleren").performClick()
        waitForIdle()
        assertEquals(1, left)
        assertFalse(has("Wijzigingen weggooien?"))
    }
}
