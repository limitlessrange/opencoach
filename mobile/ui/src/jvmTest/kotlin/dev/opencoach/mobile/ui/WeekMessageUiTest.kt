package dev.opencoach.mobile.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeekView
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.weekMessage
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0051 step 2 on Vandaag, from the ADR's own contract fixtures (copied verbatim): Sunday's proposal under the verdict, the answers and their undo,
 * the other kinds, one message instead of three (H21), the pull. The clock is pinned: Sunday 2027-01-10 and Monday 2027-01-11, never the real date.
 */
@OptIn(ExperimentalTestApi::class)
class WeekMessageUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "adr51-week-message-$name.json").readText()
    private val w = Lang.NL.weekMessage
    private val nextWeek = "/api/week?week=2027-W02"

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun text(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: n.children.joinToString(" ") { text(it) }
    private fun ComposeUiTest.textOf(tag: String) = text(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())
    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun ComposeUiTest.bottom(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom
    private fun posts(writes: List<String>, prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }

    private class Run(val routes: MutableMap<String, String>, val writes: MutableList<String>, val seen: MutableList<String>)

    private fun ComposeUiTest.app(
        routes: MutableMap<String, String>,
        today: String = "2027-01-10",
        minute: Int = 18 * 60 + 30,
        a11y: PlatformA11y? = null,
        status: String = "adr-t4-morning-healing",
    ): Run {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val writes = mutableListOf<String>()
        val seen = mutableListOf<String>()
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient(status, routes = routes, writes = writes, seen = seen))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { today }, minuteOfDay = { minute }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { today })
        }
        return Run(routes, writes, seen)
    }

    /** The card is there and its new controls are past the 400 ms rest in which they take no tap (M9). */
    private fun ComposeUiTest.message() {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE) }
        rest()
    }

    private fun ComposeUiTest.rest() {
        mainClock.advanceTimeBy(700)
        waitForIdle()
    }

    // ---- the place (look (c), M1) ----

    @Test
    fun `Sunday's proposal stands under the verdict and above Gepland with its two buttons`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf(nextWeek to read("open")))
        message()
        waitForIdle()
        assertTrue(tagged(TodayTags.MESSAGE_ACCEPT) && tagged(TodayTags.MESSAGE_SKIP))
        assertEquals(Lang.NL.plan["draft.accept"], textOf(TodayTags.MESSAGE_ACCEPT).trim())
        assertTrue(top(TodayTags.MESSAGE) >= bottom(TodayTags.HERO), "the message stands under the verdict")
        assertTrue(bottom(TodayTags.MESSAGE) <= top(TodayTags.PLAN) + 1f, "and above Gepland: message ${bottom(TodayTags.MESSAGE)}, plan ${top(TodayTags.PLAN)}")
    }

    @Test
    fun `the message stays under the verdict at the largest text too`() = runDesktopComposeUiTest(393, 7000) {
        app(mutableMapOf(nextWeek to read("open")), a11y = PlatformA11y.Ax5)
        message()
        waitForIdle()
        assertTrue(top(TodayTags.MESSAGE) >= bottom(TodayTags.HERO), "AX5: the message stands under the verdict")
        assertTrue(bottom(TodayTags.MESSAGE) <= top(TodayTags.PLAN) + 1f, "AX5: and above Gepland: message ${bottom(TodayTags.MESSAGE)}, plan ${top(TodayTags.PLAN)}")
    }

    private fun ComposeUiTest.fontSize(tag: String): Float {
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val action = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action
        checkNotNull(action) { "$tag has a text layout" }(results)
        return results.first().layoutInput.style.fontSize.value
    }

    @Test
    fun `the title is never smaller than the sentence under it at the usual and the largest text`() {
        for (ax in listOf(false, true)) {
            runDesktopComposeUiTest(393, 7000) {
                app(mutableMapOf(nextWeek to read("open")), a11y = if (ax) PlatformA11y.Ax5 else null)
                message()
                val title = fontSize(TodayTags.MESSAGE_TITLE)
                val text = fontSize(TodayTags.MESSAGE_TEXT)
                assertTrue(title >= text, "AX=$ax: the title ($title) is not smaller than the sentence under it ($text)")
            }
        }
    }

    @Test
    fun `without a message there is no block and no gap`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf(nextWeek to read("none")))
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.HERO) }
        waitForIdle()
        assertFalse(tagged(TodayTags.MESSAGE))
    }

    @Test
    fun `an older server without a message draws none`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf())
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.HERO) }
        waitForIdle()
        assertFalse(tagged(TodayTags.MESSAGE))
    }

    // ---- Gepland beside it (H32, #348) ----

    /** The week that ends this Sunday, without a plan: nobody made one and nothing stands on today. */
    private fun endingWithoutPlan(): String {
        val none = ApiJson.decodeFromString(WeekResponse.serializer(), read("none"))
        return ApiJson.encodeToString(
            WeekResponse.serializer(),
            none.copy(week = "2027-W01", from = "2027-01-04", to = "2027-01-10", view = WeekView.NONE, draft = null, days = emptyList()),
        )
    }

    @Test
    fun `on a Sunday without a plan Gepland says no workout today, before and after Neem dit plan, and nothing moves`() = runDesktopComposeUiTest(393, 2600) {
        val r = app(mutableMapOf("/api/week" to endingWithoutPlan(), nextWeek to read("open"), "POST /api/week/plans/412/accept" to read("taken")))
        message()
        val none = Lang.NL.plan["week.none"]
        val noWorkout = Lang.NL.plan["today.plannedNone"]
        val height = bottom(TodayTags.PLAN) - top(TodayTags.PLAN)
        assertTrue(noWorkout in textOf(TodayTags.PLAN) && none !in textOf(TodayTags.PLAN), textOf(TodayTags.PLAN))
        r.routes[nextWeek] = read("taken")
        onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_LINE) }
        rest()
        assertTrue(noWorkout in textOf(TodayTags.PLAN) && none !in textOf(TodayTags.PLAN), textOf(TodayTags.PLAN))
        assertEquals(height, bottom(TodayTags.PLAN) - top(TodayTags.PLAN))
    }

    @Test
    fun `on the Saturday before it Gepland still says that this week has no plan`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf("/api/week" to endingWithoutPlan(), nextWeek to read("none")), today = "2027-01-09")
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLAN) }
        waitForIdle()
        assertTrue(Lang.NL.plan["week.none"] in textOf(TodayTags.PLAN), textOf(TodayTags.PLAN))
    }

    // ---- iPad: both columns start at one height (#346) ----

    @Test
    fun `on iPad the right column starts at the top of the hero, with a note, a message or only the tiles`() {
        val note = File(fixtures, "adr27-coach-note-ready.json").readText()
        val firsts = listOf(
            Triple("no note", mutableMapOf(nextWeek to read("none"), "/api/coach/note" to """{"status":"NONE"}"""), TodayTags.FOOD),
            Triple("a note", mutableMapOf(nextWeek to read("none"), "/api/coach/note" to note), TodayTags.NOTE),
            Triple("a message", mutableMapOf(nextWeek to read("open"), "/api/coach/note" to """{"status":"NONE"}"""), TodayTags.MESSAGE),
        )
        val gaps = firsts.map { (what, routes, first) ->
            var gap = 0f
            runDesktopComposeUiTest(1180, 1500) {
                app(routes)
                waitUntil(timeoutMillis = 10_000) { tagged(first) && tagged(TodayTags.FOOD) }
                rest()
                assertEquals(top(TodayTags.HERO), top(first), 0.5f, "$what: the right column starts with the left one")
                if (first != TodayTags.FOOD) gap = top(TodayTags.FOOD) - bottom(first)
            }
            gap
        }
        assertTrue(gaps[1] in 8f..24f, "one gap between the note and the tiles: ${gaps[1]}")
        assertEquals(gaps[1], gaps[2], 0.5f, "a held note between the message and the tiles adds no gap")
    }

    // ---- the answers and their undo (H23 to H25) ----

    @Test
    fun `Neem dit plan posts the accept and the line says it with Toch niet beside it`() = runDesktopComposeUiTest(393, 2600) {
        val r = app(mutableMapOf(nextWeek to read("open"), "POST /api/week/plans/412/accept" to read("taken")))
        message()
        r.routes[nextWeek] = read("taken")
        onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_LINE) }
        assertEquals(1, posts(r.writes, "POST /api/week/plans/412/accept").size)
        assertTrue(tagged(TodayTags.MESSAGE_UNDO))
        assertFalse(tagged(TodayTags.MESSAGE_ACCEPT), "the buttons gave way to the line")
    }

    @Test
    fun `Toch niet after a take sends the answer TAKEN and the proposal is open again`() = runDesktopComposeUiTest(393, 2600) {
        val r = app(mutableMapOf(nextWeek to read("open"), "POST /api/week/plans/412/accept" to read("taken"), "POST /api/week/plans/412/reopen" to read("open")))
        message()
        onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_UNDO) }
        rest()
        onNodeWithTag(TodayTags.MESSAGE_UNDO, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_ACCEPT) }
        assertEquals(listOf("POST /api/week/plans/412/reopen {\"answer\":\"TAKEN\"}"), posts(r.writes, "POST /api/week/plans/412/reopen"))
    }

    @Test
    fun `Niet deze week posts the skip and Toch bekijken sends the answer SKIPPED`() = runDesktopComposeUiTest(393, 2600) {
        val r = app(mutableMapOf(nextWeek to read("open"), "POST /api/week/plans/412/skip" to "204 ", "POST /api/week/plans/412/reopen" to read("open")))
        message()
        r.routes[nextWeek] = read("skipped")
        onNodeWithTag(TodayTags.MESSAGE_SKIP, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_LINE) }
        assertEquals(1, posts(r.writes, "POST /api/week/plans/412/skip").size)
        rest()
        onNodeWithTag(TodayTags.MESSAGE_UNDO, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_ACCEPT) }
        assertEquals(listOf("POST /api/week/plans/412/reopen {\"answer\":\"SKIPPED\"}"), posts(r.writes, "POST /api/week/plans/412/reopen"))
    }

    @Test
    fun `a failed take says so with Opnieuw and the proposal stays`() = runDesktopComposeUiTest(393, 2600) {
        val r = app(mutableMapOf(nextWeek to read("open"), "POST /api/week/plans/412/accept" to "NETWORK"))
        message()
        onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_FAILED) }
        assertTrue(tagged(TodayTags.MESSAGE_RETRY))
        assertTrue(tagged(TodayTags.MESSAGE_ACCEPT), "the buttons stay so nothing is lost")
        assertEquals(1, posts(r.writes, "POST /api/week/plans/412/accept").size)
    }

    // ---- the other kinds ----

    @Test
    fun `an empty week and a pause have no accept button`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf(nextWeek to read("empty")))
        message()
        waitForIdle()
        assertFalse(tagged(TodayTags.MESSAGE_ACCEPT))
        assertTrue(tagged(TodayTags.MESSAGE_TEXT))
    }

    @Test
    fun `a pause message has Weer sturen`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf(nextWeek to read("pause")))
        message()
        waitForIdle()
        assertEquals(w["planning.resume"], textOf(TodayTags.MESSAGE_LINK).trim())
    }

    // ---- Monday ----

    @Test
    fun `Monday's open proposal stands where the next step stands`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf("/api/week" to read("monday"), "/api/week?week=2027-W03" to read("none")), today = "2027-01-11", minute = 9 * 60)
        message()
        waitForIdle()
        assertTrue(tagged(TodayTags.MESSAGE_ACCEPT))
    }

    // ---- one message, not three (H21) ----

    @Test
    fun `the evening note gives way to Sunday's message`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf(nextWeek to read("open"), "/api/coach/note" to File(fixtures, "adr27-coach-note-ready.json").readText()), status = "status")
        message()
        waitForIdle()
        assertFalse(tagged(TodayTags.NOTE), "one message, not three")
    }

    @Test
    fun `without a message the same evening keeps its note`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf(nextWeek to read("none"), "/api/coach/note" to File(fixtures, "adr27-coach-note-ready.json").readText()), status = "status")
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.NOTE) }
        assertFalse(tagged(TodayTags.MESSAGE))
    }

    // ---- M6: the verdict waits for the night ----

    private fun lum(img: androidx.compose.ui.graphics.ImageBitmap): Float {
        val px = IntArray(img.width * img.height)
        img.readPixels(px)
        return px.map { p -> ((p shr 16 and 0xFF) * 0.2126f + (p shr 8 and 0xFF) * 0.7152f + (p and 0xFF) * 0.0722f) / 255f }.average().toFloat()
    }

    @Test
    fun `Neem dit plan is the dark button and gives way to the lighter one while the verdict shows Nu ophalen`() {
        var usual = 0f
        runDesktopComposeUiTest(393, 2600) {
            app(mutableMapOf(nextWeek to read("open")))
            message()
            usual = lum(onNodeWithTag(TodayTags.MESSAGE_SKIP, useUnmergedTree = true).captureToImage()) - lum(onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).captureToImage())
        }
        runDesktopComposeUiTest(393, 2600) {
            app(mutableMapOf(nextWeek to read("open")), status = "adr-t2-night-pending")
            message()
            val quiet = lum(onNodeWithTag(TodayTags.MESSAGE_SKIP, useUnmergedTree = true).captureToImage()) - lum(onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).captureToImage())
            assertTrue(usual > 0.5f, "usually Neem dit plan is the ink Primary beside the outlined skip: $usual")
            assertTrue(quiet < 0.2f, "while the verdict waits both are outlined and Nu ophalen is the one dark action: $quiet")
        }
    }

    // ---- VoiceOver: a row says everything it draws, its children say nothing ----

    @Test
    fun `a session row of the proposal has its own description and no text of its own`() = runDesktopComposeUiTest(393, 2600) {
        app(mutableMapOf(nextWeek to read("open")))
        message()
        val week = dev.opencoach.mobile.api.ApiJson.decodeFromString(dev.opencoach.mobile.api.WeekResponse.serializer(), read("open"))
        val first = dev.opencoach.mobile.text.WeekMessageRules.rows(week, "2027-01-10", 18 * 60 + 30).first()
        val want = dev.opencoach.mobile.text.WeekMessageRules.rowSpoken(first, false, Lang.NL)
        val rows = onAllNodesWithTag(TodayTags.MESSAGE_ROW).fetchSemanticsNodes()
        assertTrue(rows.isNotEmpty())
        val node = rows.first()
        assertEquals(null, node.config.getOrNull(SemanticsProperties.Text), "the merged row has no Text of its own")
        assertEquals(listOf(want), node.config.getOrNull(SemanticsProperties.ContentDescription))
    }

    // ---- M9: a new control takes no tap for 400 ms, and a double tap is one call ----

    @Test
    fun `a double tap on Neem dit plan sends one accept`() = runDesktopComposeUiTest(393, 2600) {
        val r = app(mutableMapOf(nextWeek to read("open"), "POST /api/week/plans/412/accept" to "HANG"))
        message()
        onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { posts(r.writes, "POST /api/week/plans/412/accept").size == 1 }
        onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).performClick()
        onNodeWithTag(TodayTags.MESSAGE_SKIP, useUnmergedTree = true).performClick()
        rest()
        assertTrue(posts(r.writes, "POST /api/week/plans/412/skip").isEmpty(), "the other answer waits for the first too")
        assertEquals(1, posts(r.writes, "POST /api/week/plans/412/accept").size)
    }

    @Test
    fun `the undo that took the buttons' place takes no tap in its first 400 ms`() = runDesktopComposeUiTest(393, 2600) {
        val r = app(mutableMapOf(nextWeek to read("open"), "POST /api/week/plans/412/accept" to read("taken"), "POST /api/week/plans/412/reopen" to read("open")))
        message()
        mainClock.autoAdvance = false
        onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).performClick()
        var steps = 0
        while (!tagged(TodayTags.MESSAGE_UNDO) && steps++ < 600) { mainClock.advanceTimeBy(16); Thread.sleep(5) }
        assertTrue(tagged(TodayTags.MESSAGE_UNDO), "the undo appeared")
        onNodeWithTag(TodayTags.MESSAGE_UNDO, useUnmergedTree = true).performClick()
        repeat(5) { mainClock.advanceTimeBy(16); Thread.sleep(20) }
        assertEquals(0, posts(r.writes, "POST /api/week/plans/412/reopen").size, "a tap in the rest is ignored")
        mainClock.advanceTimeBy(600)
        onNodeWithTag(TodayTags.MESSAGE_UNDO, useUnmergedTree = true).performClick()
        repeat(20) { mainClock.advanceTimeBy(16); Thread.sleep(20) }
        assertEquals(1, posts(r.writes, "POST /api/week/plans/412/reopen").size, "after the rest the same tap goes through")
        mainClock.autoAdvance = true
    }

    /** The draft card of Vandaag ("Je weekvoorstel staat klaar"). */
    private fun ComposeUiTest.doorShown(): Boolean =
        onAllNodesWithText(Lang.NL.plan["today.draftDoor"], substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a Sunday draft is the message's and has no door while any other draft keeps its door`() {
        runDesktopComposeUiTest(393, 6000) {
            app(mutableMapOf(nextWeek to read("none")), status = "status-evening")
            waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.HERO) }
            mainClock.advanceTimeBy(1500)
            waitForIdle()
            assertTrue(doorShown(), "control: ${if (tagged(TodayTags.PROMPT)) textOf(TodayTags.PROMPT) else "no prompt card"}")
            assertFalse(tagged(TodayTags.MESSAGE), "control: a draft that is not Sunday's has no message")
        }
        runDesktopComposeUiTest(393, 6000) {
            app(mutableMapOf(nextWeek to read("open")), status = "status-evening")
            message()
            assertFalse(doorShown(), "one message, not three: Sunday's draft has no door beside it")
        }
    }

    // ---- the pull (H22) ----

    @Test
    fun `the visit reads both weeks because the message is on either`() = runDesktopComposeUiTest(393, 2600) {
        val r = app(mutableMapOf(nextWeek to read("open")))
        message()
        waitForIdle()
        assertTrue(synchronized(r.seen) { r.seen.count { it == "/api/week" } } >= 2, "this week and next week")
    }
}
