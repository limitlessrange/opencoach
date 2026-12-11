package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.WorkoutPager
import dev.garmincoach.mobile.ui.screens.workouts.FeelTags
import dev.garmincoach.mobile.ui.screens.workouts.WorkoutDetailPage
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0031 / design D79 section 3 on the workout detail: A asks, B shows the stored answer, C changes it; day 7 still asks and day 8 shows
 * nothing; a stored feel is read-only after the window. The walk of 2026-11-22 is the workout. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class FeelBlockUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val withNote = File(fixtures, "workout-detail-feel.json").readText()
    private val noNote = withNote.replace("\"note\":\"Zware benen na de rust.\"", "\"note\":null")
    private val none = File(fixtures, "workout-detail.json").readText()
    private val id = 99002077900L
    private val put = "PUT /api/workouts/$id/feel"

    @Composable
    private fun Host(today: String, detail: String, routes: Map<String, String>, writes: MutableList<String>, lang: Lang = Lang.NL) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.code)))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes + ("/api/workouts/$id" to detail), writes = writes))
            AppHost(s, { api }, scope, todayDate = { today })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides lang) { WorkoutDetailPage(host.stores.workouts, WorkoutPager(scope, host.stores.api), id) {} }
        }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun synced(writes: List<String>, prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }
    private fun androidx.compose.ui.test.ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `inside the window an unanswered workout asks and one tap saves and shows the answer`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val answer = """{"feel":"GOOD","note":null,"updatedAt":"2026-11-24T09:00:00Z"}"""
        setContent { Host("2026-11-24", none, mapOf(put to answer), writes) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
        assertTrue(has("Hoe ging het?") && tagged(FeelTags.HARD))
        onNodeWithTag(FeelTags.GOOD, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, put).isNotEmpty() }
        assertTrue(synced(writes, put).single().endsWith("{\"feel\":\"GOOD\",\"note\":null}"))
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVED + "-row") }
        assertTrue(has("Opgeslagen: Ging goed"), "the save is announced")
        assertFalse(tagged(FeelTags.GOOD), "the question has gone")
        assertTrue(tagged(FeelTags.ADD_NOTE), "a note can be added")
    }

    @Test
    fun `day 7 still asks`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host("2026-11-29", none, emptyMap(), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
    }

    @Test
    fun `after day 7 an unanswered workout shows no block`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host("2026-11-30", none, emptyMap(), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { has("Wandelen") }
        waitForIdle()
        assertFalse(has("Hoe ging het?"))
    }

    @Test
    fun `a stored answer shows its word and the note in full`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host("2026-11-24", withNote, emptyMap(), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVED + "-row") }
        assertTrue(has("Zwaar") && has("Zware benen na de rust."))
        assertFalse(tagged(FeelTags.ADD_NOTE), "no add-note row when there is a note")
    }

    @Test
    fun `a stored answer without a note offers to add one and a tap opens the change form`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host("2026-11-24", noNote, emptyMap(), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.ADD_NOTE) }
        onNodeWithTag(FeelTags.ADD_NOTE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVE) }
        assertTrue(has("0 van 200"))
    }

    @Test
    fun `the change form shows the counter saves a new answer and note and Annuleren goes back`() = runDesktopComposeUiTest(393, 2800) {
        val writes = mutableListOf<String>()
        val answer = """{"feel":"GOOD","note":"Zware benen na de rust.","updatedAt":"2026-11-24T09:00:00Z"}"""
        setContent { Host("2026-11-24", withNote, mapOf(put to answer), writes) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVED + "-row") }
        onNodeWithTag(FeelTags.SAVED + "-row", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVE) }
        assertTrue(has("23 van 200"), "the counter is always there")
        onNodeWithTag(FeelTags.CANCEL, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVED + "-row") && !tagged(FeelTags.SAVE) }
        assertTrue(synced(writes, put).isEmpty(), "Annuleren sends nothing")
        onNodeWithTag(FeelTags.SAVED + "-row", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVE) }
        onAllNodesWithText("Ging goed", useUnmergedTree = true).let { it[it.fetchSemanticsNodes().lastIndex].performClick() }
        onNodeWithTag(FeelTags.SAVE, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, put).isNotEmpty() }
        assertTrue(synced(writes, put).single().endsWith("{\"feel\":\"GOOD\",\"note\":\"Zware benen na de rust.\"}"))
    }

    @Test
    fun `a FEEL_CLOSED answer takes the buttons away although the device day says inside the window`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host("2026-11-24", none, mapOf(put to """409 {"code":"FEEL_CLOSED"}"""), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
        onNodeWithTag(FeelTags.GOOD, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { !tagged(FeelTags.GOOD) }
        assertFalse(tagged(FeelTags.HARD), "no buttons and no retryable error")
        assertFalse(has("Hoe ging het?"), "nothing stored: no block at all")
    }

    @Test
    fun `a FEEL_CLOSED answer turns a stored answer read only`() = runDesktopComposeUiTest(393, 2800) {
        setContent { Host("2026-11-24", noNote, mapOf(put to """409 {"code":"FEEL_CLOSED"}"""), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.ADD_NOTE) }
        onNodeWithTag(FeelTags.ADD_NOTE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVE) }
        onNodeWithTag(FeelTags.SAVE, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { !tagged(FeelTags.SAVE) }
        assertTrue(tagged(FeelTags.SAVED + "-row"), "the stored answer stays")
        assertFalse(tagged(FeelTags.ADD_NOTE), "read only: nothing to add")
        waitForIdle()
        assertFalse(has("Niet opgeslagen."), "a closed window is no retryable error (ADR 0031 A4.5)")
    }

    @Test
    fun `after the window the stored answer is read only`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host("2026-11-30", noNote, emptyMap(), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVED + "-row") }
        assertFalse(tagged(FeelTags.ADD_NOTE), "no add-note row after day 7")
        onNodeWithTag(FeelTags.SAVED + "-row", useUnmergedTree = true).performClick()
        waitForIdle()
        assertFalse(tagged(FeelTags.SAVE), "a tap opens nothing")
    }

    @Test
    fun `deleting an answer without a note goes at once and brings the question back`() = runDesktopComposeUiTest(393, 2800) {
        val writes = mutableListOf<String>()
        setContent { Host("2026-11-24", noNote, mapOf("DELETE /api/workouts/$id/feel" to "204 "), writes) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVED + "-row") }
        onNodeWithTag(FeelTags.SAVED + "-row", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.DELETE) }
        onNodeWithTag(FeelTags.DELETE, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
        assertEquals(1, synced(writes, "DELETE /api/workouts/$id/feel").size)
    }

    @Test
    fun `deleting an answer with a note asks first`() = runDesktopComposeUiTest(393, 2800) {
        val writes = mutableListOf<String>()
        setContent { Host("2026-11-24", withNote, mapOf("DELETE /api/workouts/$id/feel" to "204 "), writes) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVED + "-row") }
        onNodeWithTag(FeelTags.SAVED + "-row", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.DELETE) }
        onNodeWithTag(FeelTags.DELETE, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { has("Je antwoord en je notitie verwijderen?") }
        assertTrue(synced(writes, "DELETE").isEmpty(), "nothing is deleted before the confirm")
        val verbs = onAllNodesWithText("Verwijderen", useUnmergedTree = true)
        verbs[verbs.fetchSemanticsNodes().lastIndex].performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, "DELETE").isNotEmpty() }
    }

    @Test
    fun `a failed save says Niet opgeslagen and keeps the question`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host("2026-11-24", none, mapOf(put to """500 {"code":"BOOM"}"""), mutableListOf()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
        onNodeWithTag(FeelTags.HARD, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { has("Niet opgeslagen.") }
        assertTrue(tagged(FeelTags.GOOD) && tagged(FeelTags.HARD))
    }

    @Test
    fun `the words are English in English`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host("2026-11-24", none, emptyMap(), mutableListOf(), Lang.EN) }
        waitUntil(timeoutMillis = 10_000) { has("How did it go?") }
        assertTrue(has("Went well") && has("Tough"))
        onNodeWithText("Tough", useUnmergedTree = true)
    }
}
