package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.today.SWAP_REST_MS
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.screens.workouts.FeelTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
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
        answers: Map<String, String>, height: Int = 1400, lang: Lang = Lang.NL,
        body: androidx.compose.ui.test.ComposeUiTest.(pushed: MutableList<Pair<String, String>>, host: () -> AppHost) -> Unit,
    ) = runDesktopComposeUiTest(393, height) {
        val pushed = mutableListOf<Pair<String, String>>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
        var host: AppHost? = null
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.code)))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("status", routes = answers))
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
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.opencoach.mobile.state.LoadState.Data }
            waitForIdle()
            assertTrue(!noteShown(), "NONE draws no card")
        }
        run(Answers(null)) { _, host ->
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.opencoach.mobile.state.LoadState.Error }
            waitForIdle()
            assertTrue(!noteShown(), "a failed read draws no card")
        }
    }

    @Test
    fun `a note that arrives while the page is scrolled waits until the page is back at the top`() {
        val answers = Answers("""{"status":"NONE"}""")
        run(answers, height = 500) { _, host ->
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.opencoach.mobile.state.LoadState.Data }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.PLAN, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            onRoot().performTouchInput { swipeUp() }
            waitForIdle()
            val scrolledTo = onAllNodesWithTag(TodayTags.DATE, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
            assertTrue(scrolledTo < 0f, "the page is scrolled down (the date line is at $scrolledTo)")
            answers.note = ready
            host().stores.today.note.reload()
            waitUntil(timeoutMillis = 10_000) { (host().stores.today.note.state.value as? dev.opencoach.mobile.state.LoadState.Data)?.value?.text != null }
            waitForIdle()
            assertTrue(!noteShown(), "the card is not inserted above the reader")
            // Back without a gesture: a swipe down at the top is a pull to refresh, which loads the note again (retro 063: red now and then).
            val landings = host().stores.today.note.landings
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange), useUnmergedTree = true)[0]
                .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
            waitForIdle()
            assertEquals(landings, host().stores.today.note.landings, "nothing loaded the note on the way up")
            val backAt = onAllNodesWithTag(TodayTags.DATE, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
            assertTrue(backAt >= 0f, "the page is back at the top (the date line is at $backAt)")
            assertTrue(noteShown(), "back at the top the note that waited shows (#345)")
        }
    }

    @Test
    fun `a note that is gone while the page is scrolled stays until the page is back at the top`() {
        val answers = Answers(ready)
        run(answers, height = 500) { _, host ->
            waitUntil(timeoutMillis = 10_000) { noteShown() }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.PLAN, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            onRoot().performTouchInput { swipeUp() }
            waitForIdle()
            answers.note = """{"status":"NONE"}"""
            host().stores.today.note.reload()
            waitUntil(timeoutMillis = 10_000) { (host().stores.today.note.state.value as? dev.opencoach.mobile.state.LoadState.Data)?.value?.text == null }
            waitForIdle()
            assertTrue(noteShown(), "nothing moves while the page is scrolled")
            val landings = host().stores.today.note.landings
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange), useUnmergedTree = true)[0]
                .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
            waitForIdle()
            assertEquals(landings, host().stores.today.note.landings, "nothing loaded the note on the way up")
            assertTrue(!noteShown(), "back at the top the note that is gone goes (#345)")
        }
    }

    @Test
    fun `a read that fails while the page is scrolled takes no note away`() {
        val answers = Answers(ready)
        run(answers, height = 500) { _, host ->
            waitUntil(timeoutMillis = 10_000) { noteShown() }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.PLAN, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            onRoot().performTouchInput { swipeUp() }
            waitForIdle()
            answers.note = null
            host().stores.today.note.reload()
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.opencoach.mobile.state.LoadState.Error }
            waitForIdle()
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange), useUnmergedTree = true)[0]
                .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
            waitForIdle()
            val backAt = onAllNodesWithTag(TodayTags.DATE, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
            assertTrue(backAt >= 0f, "the page is back at the top (the date line is at $backAt)")
            assertTrue(noteShown(), "a failure is no answer: the note stays")
        }
    }

    @Test
    fun `a new visit to Vandaag reads a note that is not there yet`() {
        val answers = Answers(null)
        run(answers) { _, host ->
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.opencoach.mobile.state.LoadState.Error }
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
            waitUntil(timeoutMillis = 10_000) { host().stores.today.note.state.value is dev.opencoach.mobile.state.LoadState.Data }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.PLAN, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(!noteShown())
            answers.note = ready
            onRoot().performTouchInput { swipeDown(startY = top + 20f, endY = bottom - 100f, durationMillis = 600) }
            waitUntil(timeoutMillis = 10_000) { noteShown() }
        }
    }

    private val asks = File(fixtures, "adr27-coach-note-feel-ask.json").readText()
    private val feelPut = "PUT /api/workouts/99002077900/feel"

    private fun androidx.compose.ui.test.ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a note that asks has the two answers as elements of their own and one tap saves`() =
        run(mapOf("/api/coach/note" to asks, feelPut to """{"feel":"HARD","updatedAt":"2026-12-01T09:00:00Z"}""")) { pushed, _ ->
            waitUntil(timeoutMillis = 10_000) { has(FeelTags.HARD) }
            val note = onAllNodesWithTag(TodayTags.NOTE).fetchSemanticsNodes().single()
            assertTrue(note.config.getOrNull(SemanticsProperties.ContentDescription)?.single().orEmpty().endsWith("Hoe ging je duurloop van gisteren?"))
            assertEquals("Reageer", note.config.getOrNull(SemanticsActions.OnClick)?.label)
            val good = onAllNodesWithTag(FeelTags.GOOD).fetchSemanticsNodes().single()
            assertTrue(good.positionInRoot.y >= note.positionInRoot.y + note.size.height, "the answers stand under the spoken note")
            val reply = { onAllNodesWithTag(TodayTags.NOTE_REPLY, useUnmergedTree = true).fetchSemanticsNodes().single().positionInRoot.y }
            val before = reply()
            onAllNodesWithTag(FeelTags.HARD)[0].performClick()
            waitUntil(timeoutMillis = 10_000) { has(TodayTags.NOTE_SAVED) }
            waitForIdle()
            val saved = onAllNodes(androidx.compose.ui.test.hasText("Opgeslagen: Zwaar")).fetchSemanticsNodes().single()
            assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, saved.config.getOrNull(SemanticsProperties.LiveRegion), "it is said without a touch")
            assertTrue(!has(FeelTags.GOOD) && !has(FeelTags.HARD), "the answer took the buttons' place")
            assertEquals(before, reply(), "nothing under it moved")
            assertTrue(pushed.isEmpty(), "answering opens nothing")
            mainClock.advanceTimeBy(SWAP_REST_MS + 100)
            onAllNodes(androidx.compose.ui.test.hasText("Wijzig") and androidx.compose.ui.test.hasTestTag(TodayTags.NOTE_CHANGE))[0].performClick()
            waitForIdle()
            assertTrue(has(FeelTags.GOOD) && has(FeelTags.HARD) && !has(TodayTags.NOTE_SAVED), "Wijzig brings the buttons back")
            assertEquals(before, reply(), "and still nothing moved")
        }

    @Test
    fun `the second tap of a double tap does not land on what took its place`() =
        run(mapOf("/api/coach/note" to asks, feelPut to """{"feel":"HARD","updatedAt":"2026-12-01T09:00:00Z"}""")) { _, host ->
            waitUntil(timeoutMillis = 10_000) { has(FeelTags.HARD) }
            val answer = { host().stores.today.noteFeel.answers.value[99002077900L] }
            onAllNodesWithTag(FeelTags.HARD)[0].performClick()
            // The clock stands still from here, so the taps below come within the rest however slow the machine is.
            waitUntil(timeoutMillis = 10_000) { answer()?.saved != null }
            mainClock.autoAdvance = false
            while (!has(TodayTags.NOTE_CHANGE)) mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            onAllNodesWithTag(TodayTags.NOTE_CHANGE)[0].performClick()
            mainClock.advanceTimeByFrame()
            assertTrue(answer()?.saved != null, "a tap right after the save does not reopen the question")
            mainClock.advanceTimeBy(SWAP_REST_MS + 100)
            onAllNodesWithTag(TodayTags.NOTE_CHANGE)[0].performClick()
            while (!has(FeelTags.HARD)) mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            onAllNodesWithTag(FeelTags.HARD)[0].performClick()
            mainClock.advanceTimeByFrame()
            assertEquals(null, answer(), "a tap right after Wijzig answers nothing")
            mainClock.advanceTimeBy(SWAP_REST_MS + 100)
            onAllNodesWithTag(FeelTags.HARD)[0].performClick()
            assertTrue(answer() != null, "a later tap does")
        }

    @Test
    fun `a failed answer says so and keeps the buttons, a refused one takes them away`() {
        run(mapOf("/api/coach/note" to asks, feelPut to "500 {\"code\":\"BOOM\"}")) { _, _ ->
            waitUntil(timeoutMillis = 10_000) { has(FeelTags.GOOD) }
            onAllNodesWithTag(FeelTags.GOOD)[0].performClick()
            waitUntil(timeoutMillis = 10_000) { has(TodayTags.NOTE_NOT_SAVED) }
            assertTrue(has(FeelTags.GOOD), "it can be tried again")
        }
        run(mapOf("/api/coach/note" to asks, feelPut to "409 {\"code\":\"FEEL_CLOSED\"}")) { _, _ ->
            waitUntil(timeoutMillis = 10_000) { has(FeelTags.GOOD) }
            onAllNodesWithTag(FeelTags.GOOD)[0].performClick()
            waitUntil(timeoutMillis = 10_000) { !has(FeelTags.GOOD) }
            assertTrue(noteShown() && !has(TodayTags.NOTE_NOT_SAVED), "the note stays, without an error")
        }
    }

    @Test
    fun `a note that asks nothing has no answers`() = run(Answers(ready)) { _, _ ->
        waitUntil(timeoutMillis = 10_000) { noteShown() }
        assertTrue(!has(FeelTags.GOOD) && !has(FeelTags.HARD))
    }

    @Test
    fun `the English card says From your coach and Reply`() = run(Answers(ready), lang = Lang.EN) { _, _ ->
        waitUntil(timeoutMillis = 10_000) { noteShown() }
        val node = onAllNodesWithTag(TodayTags.NOTE).fetchSemanticsNodes().single()
        val spoken = node.config.getOrNull(SemanticsProperties.ContentDescription)?.single().orEmpty()
        assertTrue(Regex("""From your coach · \d{2}:\d{2}: """ + Regex.escape(text)).matches(spoken), spoken)
    }
}
