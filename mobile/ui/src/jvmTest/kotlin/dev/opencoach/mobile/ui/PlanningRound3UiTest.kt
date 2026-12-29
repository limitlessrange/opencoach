package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0051 step 1, the second independent read of the app: (1) a tap never moves the two answers (no tick, the edge takes no room), (2) an answer given
 * in Functies ends the card for the visit, (3) a tap made after midnight keeps its result when the app comes back the same day, (4) a late answer does not
 * take the focus from a text field. Dates: 2026-12-04 Friday, 12-05 Saturday, 12-06 Sunday, 12-07 Monday, 12-08 Tuesday.
 */
@OptIn(ExperimentalTestApi::class)
class PlanningRound3UiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val ask = read("adr51-functions-planning-ask")
    private val yes = read("adr51-functions-planning-yes")
    private val no = read("adr51-functions-planning-no")
    private val boom = "500 {\"code\":\"BOOM\"}"

    private class Day(var date: String)
    private class Owner : LifecycleOwner {
        val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private class Rig(
        val routes: MutableMap<String, String>, val writes: MutableList<String>, val day: Day, val owner: Owner,
        val gates: MutableMap<String, CompletableDeferred<Unit>>, private val hostBox: Array<AppHost?>,
    ) {
        fun host(): AppHost = checkNotNull(hostBox[0]) { "the host is not made yet" }
        fun pause() { owner.registry.currentState = Lifecycle.State.STARTED }
        fun resume() { owner.registry.currentState = Lifecycle.State.RESUMED }
    }

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun ComposeUiTest.click(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).performClick()
    private fun ComposeUiTest.quiet(ms: Long = 1500) { waitForIdle(); mainClock.advanceTimeBy(ms); waitForIdle() }
    private fun ComposeUiTest.question() = waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
    private fun puts(rig: Rig) = synchronized(rig.writes) { rig.writes.filter { it.startsWith("PUT /api/functions/planning ") } }

    private fun ComposeUiTest.rig(
        routes: MutableMap<String, String>, today: String = "2026-12-05", lang: String = "nl",
        gates: MutableMap<String, CompletableDeferred<Unit>> = mutableMapOf(), text: TextFocus? = null,
    ): Rig {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val writes = mutableListOf<String>()
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang)))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes, gates = gates))
        val day = Day(today)
        val owner = Owner()
        owner.registry.currentState = Lifecycle.State.RESUMED
        val box = arrayOfNulls<AppHost>(1)
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { day.date }, minuteOfDay = { 12 * 60 }).also { box[0] = it } }
            CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalTextFocus provides text) {
                App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { day.date })
            }
        }
        return Rig(routes, writes, day, owner, gates, box)
    }

    // ---- 1: a tap never moves the two answers ----

    private data class Spot(val x: Float, val y: Float, val w: Int, val h: Int)
    private fun ComposeUiTest.spots(): Pair<Spot, Spot> {
        fun s(n: SemanticsNode) = Spot(n.positionInRoot.x, n.positionInRoot.y, n.size.width, n.size.height)
        return s(node(TodayTags.PLANNING_YES)) to s(node(TodayTags.PLANNING_NO))
    }
    private fun ComposeUiTest.rowNow() = node(TodayTags.PLANNING_NO).positionInRoot.y < node(TodayTags.PLANNING_YES).positionInRoot.y + node(TodayTags.PLANNING_YES).size.height - 1f
    private fun same(a: Pair<Spot, Spot>, b: Pair<Spot, Spot>, what: String) {
        assertEquals(a.first.y, b.first.y, 0.5f, "$what: top of the yes"); assertEquals(a.second.y, b.second.y, 0.5f, "$what: top of the no")
        assertEquals(a.first.x, b.first.x, 0.5f, "$what: left of the yes"); assertEquals(a.second.x, b.second.x, 0.5f, "$what: left of the no")
        assertEquals(a.first.w, b.first.w, "$what: width of the yes"); assertEquals(a.second.w, b.second.w, "$what: width of the no")
        assertEquals(a.first.h, b.first.h, "$what: height of the yes"); assertEquals(a.second.h, b.second.h, "$what: height of the no")
    }

    private fun stayRule(width: Int, lang: String) = runDesktopComposeUiTest(width, 2600) {
        val gate = CompletableDeferred<Unit>()
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to boom), lang = lang, gates = mutableMapOf("/api/functions/planning" to gate))
        question(); waitForIdle()
        val start = spots()
        assertTrue(rowNow(), "precondition: at $width in $lang the two answers stand side by side, so a jump under each other would show")
        click(TodayTags.PLANNING_YES)
        waitUntil(timeoutMillis = 10_000) { node(TodayTags.PLANNING_YES).config.getOrNull(SemanticsProperties.Selected) == true }
        waitForIdle()
        same(start, spots(), "while the yes is saved")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_FAILED) }
        quiet(300)
        same(start, spots(), "after a save that failed")
        // after "Wijzig": a stored no is the question again with its mark
        rig.routes["PUT /api/functions/planning"] = no
        click(TodayTags.PLANNING_NO)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_LINE) }
        quiet(800)
        click(TodayTags.PLANNING_CHANGE)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
        quiet(800)
        assertEquals(true, node(TodayTags.PLANNING_NO).config.getOrNull(SemanticsProperties.Selected), "after Wijzig the stored no is marked")
        same(start, spots(), "after Wijzig")
    }

    @Test
    fun `at 375 in Dutch a tap does not move the two answers`() = stayRule(375, "nl")

    @Test
    fun `at 393 in English a tap does not move the two answers`() = stayRule(393, "en")

    // ---- 2: an answer given in Functies ends the card for the visit ----

    @Test
    fun `a yes in Functies takes away an untouched question even with the page scrolled`() = runDesktopComposeUiTest(393, 500) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        wheel(8f)
        quiet(300)
        assertTrue(tagged(TodayTags.PLANNING), "precondition: scrolled, the question stands")
        rig.host().stores.functions.savePlanning(true, viaSwitch = true)
        waitUntil(timeoutMillis = 10_000) { puts(rig).isNotEmpty() }
        quiet(1500)
        assertFalse(tagged(TodayTags.PLANNING), "the question was answered elsewhere")
    }

    @Test
    fun `turning it off in Functies takes away the line of a yes given on the card`() = runDesktopComposeUiTest(393, 500) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        dragTopTo(TodayTags.PLANNING_YES, 200f) // scrolled: the page is not at its top, the button is in sight
        click(TodayTags.PLANNING_YES)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_LINE) }
        quiet(800)
        assertTrue(tagged(TodayTags.PLANNING_LINE), "precondition: the card's line stands")
        rig.routes["PUT /api/functions/planning"] = no
        rig.host().stores.functions.savePlanning(false, viaSwitch = true)
        waitUntil(timeoutMillis = 10_000) { puts(rig).size == 2 }
        quiet(1500)
        assertFalse(tagged(TodayTags.PLANNING), "the line said the first proposal comes, help is off now")
    }

    @Test
    fun `a switch in Functies that failed leaves the question as it was`() = runDesktopComposeUiTest(393, 500) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to boom))
        question()
        wheel(8f)
        rig.host().stores.functions.savePlanning(true, viaSwitch = true)
        waitUntil(timeoutMillis = 10_000) { puts(rig).isNotEmpty() }
        quiet(1500)
        assertTrue(tagged(TodayTags.PLANNING_YES), "nothing was saved: the question stands")
    }

    // ---- 3: a tap made after midnight keeps its result when the app comes back the same day ----

    private fun midnightRule(failing: Boolean) = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to if (failing) boom else yes), today = "2026-12-06")
        question()
        rig.day.date = "2026-12-07" // midnight passes with the app in front
        click(TodayTags.PLANNING_YES)
        val shown = if (failing) TodayTags.PLANNING_FAILED else TodayTags.PLANNING_LINE
        waitUntil(timeoutMillis = 10_000) { tagged(shown) }
        quiet(800)
        rig.pause(); waitForIdle(); rig.resume(); quiet(800)
        assertTrue(tagged(shown), "the same day again: the ${if (failing) "failed line" else "result line"} stands")
        rig.day.date = "2026-12-08"
        rig.pause(); waitForIdle(); rig.resume(); quiet(800)
        assertFalse(tagged(TodayTags.PLANNING), "the day after: the card of Sunday is gone")
    }

    @Test
    fun `a yes tapped after midnight keeps its line when the app comes back the same day`() = midnightRule(false)

    @Test
    fun `a save that failed after midnight keeps its failed line when the app comes back the same day`() = midnightRule(true)

    // ---- 4: a late answer does not take the focus from a text field ----

    private fun ComposeUiTest.lateAnswer(typing: Boolean): Boolean {
        val gate = CompletableDeferred<Unit>()
        val text = TextFocus()
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes), gates = mutableMapOf("/api/functions/planning" to gate), text = text)
        question()
        // The store answers the card's own tap without a click: the card never had the focus (a tap by finger gives a button none).
        rig.host().stores.functions.savePlanning(true)
        quiet(300) // the answer is held at the gate: the tap is on its way
        if (typing) text.set(Any(), true)
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_LINE) }
        quiet(800)
        return node(TodayTags.PLANNING_LINE).config.getOrNull(SemanticsProperties.Focused) == true
    }

    @Test
    fun `a late answer takes the focus when nobody is typing`() = runDesktopComposeUiTest(393, 2600) {
        assertTrue(lateAnswer(typing = false), "control: the line takes the focus")
    }

    @Test
    fun `a late answer does not take the focus while a text field has it and the card never had it`() = runDesktopComposeUiTest(393, 2600) {
        assertFalse(lateAnswer(typing = true), "the line left the focus alone")
    }
}
