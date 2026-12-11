package dev.garmincoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.screens.today.TodayScreen
import dev.garmincoach.mobile.ui.screens.today.TodayTags
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0027 §6: the coach's note card at the top of Vandaag. Shown only while READY, one accessibility element "{title}: {text}" whose
 * "Reageer" opens the Coach tab with its composer focused (the Vandaag coach line's door), and never inserted while the page is scrolled.
 */
@OptIn(ExperimentalTestApi::class)
class TodayNoteUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val ready = File(fixtures, "adr27-coach-note-ready.json").readText()
    private val text = "Je herstel is goed en vanavond staat basketbal op het plan. Eet rond de middag wat extra koolhydraten, dan heb je er energie voor."

    /** [note] is read on every GET /api/coach/note, so a test can change the answer between two loads. */
    private class Answers(var note: String?) : AbstractMap<String, String>() {
        override val entries: Set<Map.Entry<String, String>>
            get() = (note?.let { mapOf("/api/coach/note" to it) } ?: mapOf("/api/coach/note" to "500 {\"code\":\"BOOM\"}")).entries
    }

    private fun run(
        answers: Answers, height: Int = 1400, lang: Lang = Lang.NL,
        body: androidx.compose.ui.test.ComposeUiTest.(pushed: MutableList<Pair<String, String>>, host: () -> AppHost) -> Unit,
    ) = runDesktopComposeUiTest(393, height) {
        val pushed = mutableListOf<Pair<String, String>>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
        var host: AppHost? = null
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.code)))
                val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("status", routes = answers))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            host = h
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides lang, LocalNativeNav provides nav) {
                    val s = h.stores
                    TodayScreen(
                        s.today, h.settings.jargon, {}, { token -> nav.navigate(token.substringBefore(':'), token.substringAfter(':', "")) },
                        regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach,
                    )
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.DATE, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        body(pushed) { requireNotNull(host) { "the host is composed" } }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.noteShown() = onAllNodesWithTag(TodayTags.NOTE).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a READY note shows as one element and Reageer opens the Coach tab with its composer focused`() = run(Answers(ready)) { pushed, _ ->
        waitUntil(timeoutMillis = 10_000) { noteShown() }
        val node = onAllNodesWithTag(TodayTags.NOTE).fetchSemanticsNodes().single()
        // V5-2 §15.6: the eyebrow is "Van je coach · HH:mm" (the local time of writtenAt), spoken as one element with the text.
        val spoken = node.config.getOrNull(SemanticsProperties.ContentDescription)?.single().orEmpty()
        assertTrue(Regex("""Van je coach · \d{2}:\d{2}: """ + Regex.escape(text)).matches(spoken), spoken)
        onAllNodes(hasContentDescription(spoken)).fetchSemanticsNodes().single()
        onAllNodesWithTag(TodayTags.NOTE_REPLY, useUnmergedTree = true).fetchSemanticsNodes().single()
        // V5-2 §13.1: the card sits BELOW the check-in card (the order's fifth place), no longer above the verdict.
        val noteTop = node.positionInRoot.y
        val promptTop = onAllNodesWithTag(TodayTags.PROMPT, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
        val stairTop = onAllNodesWithTag(TodayTags.STAIR, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
        assertTrue(noteTop > promptTop, "the note ($noteTop) is below the check-in ($promptTop)")
        assertTrue(noteTop > stairTop, "the note ($noteTop) is below the verdict ($stairTop)")
        onAllNodesWithTag(TodayTags.NOTE_REPLY, useUnmergedTree = true)[0].performClick()
        assertEquals("coach" to "focus", pushed.last())
    }

    @Test
    fun `the Reageer button shows the trailing chevron and is still spoken as Reageer`() = run(Answers(ready)) { _, _ ->
        waitUntil(timeoutMillis = 10_000) { noteShown() }
        val shown = onAllNodes(androidx.compose.ui.test.hasText("Reageer ›"), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(shown.isNotEmpty(), "the visible label reads Reageer ›")
        val node = onAllNodesWithTag(TodayTags.NOTE).fetchSemanticsNodes().single()
        val label = node.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label
        assertEquals("Reageer", label, "the spoken action stays Reageer")
    }

    @Test
    fun `no note card while the note is NONE or the read failed`() {
        run(Answers("""{"status":"NONE"}""")) { _, host ->
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.garmincoach.mobile.state.LoadState.Data }
            waitForIdle()
            assertTrue(!noteShown(), "NONE draws no card")
        }
        run(Answers(null)) { _, host ->
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.garmincoach.mobile.state.LoadState.Error }
            waitForIdle()
            assertTrue(!noteShown(), "a failed read draws no card")
        }
    }

    @Test
    fun `a note that arrives while the page is scrolled waits for the next load at the top`() {
        val answers = Answers("""{"status":"NONE"}""")
        run(answers, height = 500) { _, host ->
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.garmincoach.mobile.state.LoadState.Data }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.PLAN, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            onRoot().performTouchInput { swipeUp() }
            waitForIdle()
            val scrolledTo = onAllNodesWithTag(TodayTags.DATE, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
            assertTrue(scrolledTo < 0f, "the page is scrolled down (the date line is at $scrolledTo)")
            answers.note = ready
            host().stores.today.note.reload()
            waitUntil(timeoutMillis = 10_000) { (host().stores.today.note.state.value as? dev.garmincoach.mobile.state.LoadState.Data)?.value?.text != null }
            waitForIdle()
            assertTrue(!noteShown(), "the card is not inserted above the reader")
            repeat(4) { onRoot().performTouchInput { swipeDown() } }
            waitForIdle()
            val backAt = onAllNodesWithTag(TodayTags.DATE, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
            assertTrue(backAt >= 0f, "the page is back at the top (the date line is at $backAt)")
            assertTrue(!noteShown(), "back at the top it still waits for a load")
            // A load that answers a new text, so the state visibly changes: a same-text answer can fold into the state on show
            // when its short refreshing step is never composed (known edge, docs/next-levels.md), which made this line flaky.
            val updated = ready.replace("\"text\": \"", "\"text\": \"Bijgewerkt. ")
            check(updated != ready) { "the fixture's text was replaced" }
            answers.note = updated
            host().stores.today.note.reload()
            waitUntil(timeoutMillis = 10_000) { noteShown() }
        }
    }

    @Test
    fun `a new visit to Vandaag reads a note that is not there yet`() {
        val answers = Answers(null)
        run(answers) { _, host ->
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.garmincoach.mobile.state.LoadState.Error }
            assertTrue(!noteShown())
            answers.note = ready
            host().stores.today.newVisit()
            waitUntil(timeoutMillis = 10_000) { noteShown() }
        }
    }

    @Test
    fun `pulling Vandaag down reads the note again`() {
        val answers = Answers("""{"status":"WRITING"}""")
        run(answers) { _, host ->
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.garmincoach.mobile.state.LoadState.Data }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.PLAN, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(!noteShown())
            answers.note = ready
            onRoot().performTouchInput { swipeDown(startY = top + 20f, endY = bottom - 100f, durationMillis = 600) }
            waitUntil(timeoutMillis = 10_000) { noteShown() }
        }
    }

    @Test
    fun `the English card says From your coach and Reply`() = run(Answers(ready), lang = Lang.EN) { _, _ ->
        waitUntil(timeoutMillis = 10_000) { noteShown() }
        val node = onAllNodesWithTag(TodayTags.NOTE).fetchSemanticsNodes().single()
        val spoken = node.config.getOrNull(SemanticsProperties.ContentDescription)?.single().orEmpty()
        assertTrue(Regex("""From your coach · \d{2}:\d{2}: """ + Regex.escape(text)).matches(spoken), spoken)
    }
}
