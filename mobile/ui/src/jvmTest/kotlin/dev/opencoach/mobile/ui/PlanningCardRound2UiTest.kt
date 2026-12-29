package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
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
 * ADR 0051 step 1 after the independent read: the card across visits, days and lifecycle, the re-send on any weekday, the seen rule on a part the page cuts,
 * the order against a change proposal (H10), and the tap that is still being saved. Weekend dates: 2026-12-04 Friday, 12-05 Saturday, 12-06 Sunday,
 * 12-07 Monday, 12-01 Tuesday. The fixtures are the ADR's contract fixtures.
 */
@OptIn(ExperimentalTestApi::class)
class PlanningCardRound2UiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val ask = read("adr51-functions-planning-ask")
    private val never = read("adr51-functions-planning-never")
    private val yes = read("adr51-functions-planning-yes")
    private val no = read("adr51-functions-planning-no")
    private val older = kotlinx.serialization.json.JsonObject(kotlinx.serialization.json.Json.parseToJsonElement(ask).let { (it as kotlinx.serialization.json.JsonObject) - "planning" }).toString()

    /** The week with the open proposal (the contract fixture) moved to Saturday 2026-12-05 so that it is "today". */
    private val weekWithProposal = read("plan-week-accepted").replace("\"workout\": { \"date\": \"2026-12-01\"", "\"workout\": { \"date\": \"2026-12-05\"")

    private class Day(var date: String)

    private class Owner : LifecycleOwner {
        val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private class Rig(
        val settings: AppSettings, val routes: MutableMap<String, String>, val writes: MutableList<String>, val day: Day, val owner: Owner,
        val gates: MutableMap<String, CompletableDeferred<Unit>>, private val hostBox: Array<AppHost?>,
    ) {
        fun host(): AppHost = checkNotNull(hostBox[0]) { "the host is not made yet" }
        fun pause() { owner.registry.currentState = Lifecycle.State.STARTED }
        fun resume() { owner.registry.currentState = Lifecycle.State.RESUMED }
    }

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun puts(rig: Rig, prefix: String) = synchronized(rig.writes) { rig.writes.filter { it.startsWith(prefix) } }
    private fun asked(rig: Rig) = puts(rig, "PUT /api/functions/planning/asked")
    private fun ComposeUiTest.question() = waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
    private fun ComposeUiTest.settleAfterTap(line: String = TodayTags.PLANNING_LINE) = waitUntil(timeoutMillis = 10_000) { tagged(line) }
    private fun ComposeUiTest.quiet(ms: Long = 1500) { waitForIdle(); mainClock.advanceTimeBy(ms); waitForIdle() }

    private fun ComposeUiTest.rig(
        routes: MutableMap<String, String>,
        today: String = "2026-12-05",
        kept: String? = null,
        gates: MutableMap<String, CompletableDeferred<Unit>> = mutableMapOf(),
        status: String = "adr-t4-morning-healing",
    ): Rig {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val writes = mutableListOf<String>()
        val prefs = mutableMapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")
        if (kept != null) prefs["planning.asked"] = kept
        val settings = AppSettings(InMemoryStore(prefs))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient(status, routes = routes, writes = writes, gates = gates))
        val day = Day(today)
        val owner = Owner()
        owner.registry.currentState = Lifecycle.State.RESUMED
        val box = arrayOfNulls<AppHost>(1)
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { day.date }, minuteOfDay = { 12 * 60 }).also { box[0] = it } }
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { day.date })
            }
        }
        return Rig(settings, routes, writes, day, owner, gates, box)
    }

    // ---- must 1 and 2: the latch follows what is drawn ----

    @Test
    fun `a tap in a later visit keeps the result line on show`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        rig.host().stores.today.newVisit()
        waitForIdle()
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        settleAfterTap()
        quiet(800)
        assertTrue(tagged(TodayTags.PLANNING_LINE), "the line of the answer stands")
    }

    @Test
    fun `a card that went with a re-read saying no does not come back with a scroll`() = runDesktopComposeUiTest(393, 500) {
        val rig = rig(mutableMapOf("/api/functions" to ask))
        question()
        rig.routes["/api/functions"] = no
        rig.host().stores.functions.onForeground()
        waitUntil(timeoutMillis = 10_000) { !tagged(TodayTags.PLANNING) }
        wheel(8f)
        quiet(300)
        assertFalse(tagged(TodayTags.PLANNING), "scrolled down: still no card")
        wheel(-30f)
        quiet(300)
        assertFalse(tagged(TodayTags.PLANNING), "back at the top: still no card")
    }

    @Test
    fun `an answer that lands while the page is scrolled takes the card away only at the top and for good`() = runDesktopComposeUiTest(393, 500) {
        val rig = rig(mutableMapOf("/api/functions" to ask))
        question()
        wheel(8f)
        rig.routes["/api/functions"] = no
        rig.host().stores.functions.onForeground()
        quiet(800)
        assertTrue(tagged(TodayTags.PLANNING), "scrolled: the card stays for this visit")
        wheel(-30f)
        waitUntil(timeoutMillis = 10_000) { !tagged(TodayTags.PLANNING) }
        wheel(8f)
        quiet(300)
        assertFalse(tagged(TodayTags.PLANNING), "gone for good")
    }

    // ---- must 3: coming back to the app on a later day ----

    @Test
    fun `a card scrolled out of sight is gone when the app comes back on a weekday`() = runDesktopComposeUiTest(393, 500) {
        val rig = rig(mutableMapOf("/api/functions" to ask))
        question()
        wheel(8f)
        rig.day.date = "2026-12-01"
        rig.pause(); waitForIdle(); rig.resume(); waitForIdle()
        rig.host().stores.functions.view.reload()
        quiet(800)
        assertFalse(tagged(TodayTags.PLANNING), "Tuesday: no card from Saturday's state")
    }

    @Test
    fun `a result line scrolled out of sight is gone when the app comes back on a later day`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        settleAfterTap()
        quiet(800)
        wheel(1f)
        rig.day.date = "2026-12-01"
        rig.pause(); waitForIdle(); rig.resume(); waitForIdle()
        quiet(500)
        assertFalse(tagged(TodayTags.PLANNING_LINE), "the line of Saturday's answer does not outlive the weekend")
    }

    @Test
    fun `the card stays when midnight passes while the app is in front and the page is scrolled`() = runDesktopComposeUiTest(393, 500) {
        val rig = rig(mutableMapOf("/api/functions" to ask), today = "2026-12-06")
        question()
        wheel(8f)
        rig.day.date = "2026-12-07"
        quiet(2000)
        assertTrue(tagged(TodayTags.PLANNING), "no reset at midnight while in front")
    }

    // ---- must 4: the lost report is sent again on any weekday ----

    @Test
    fun `a kept earlier Friday is sent again on a Tuesday once per visit`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to never, "PUT /api/functions/planning/asked" to never), today = "2026-12-01", kept = "2026-11-27")
        waitUntil(timeoutMillis = 10_000) { asked(rig).isNotEmpty() }
        quiet(1500)
        assertEquals(1, asked(rig).size, asked(rig).toString())
        assertTrue(asked(rig).single().contains("2026-11-27"), asked(rig).single())
        assertFalse(tagged(TodayTags.PLANNING))
        rig.host().stores.today.newVisit()
        waitUntil(timeoutMillis = 10_000) { asked(rig).size == 2 }
        quiet(1000)
        assertEquals(2, asked(rig).size, "one more after a new visit, no more")
    }

    @Test
    fun `no re-send when the server says answered or is older`() = runDesktopComposeUiTest(393, 2600) {
        for (body in listOf(yes, no, older)) {
            runDesktopComposeUiTest(393, 2600) {
                val rig = rig(mutableMapOf("/api/functions" to body), today = "2026-12-01", kept = "2026-11-27")
                quiet(2000)
                assertEquals(emptyList(), asked(rig))
            }
        }
    }

    // ---- must 6: a part the page cuts is not seen ----

    @Test
    fun `a question line cut at the top of the page is not seen though the buttons are`() = runDesktopComposeUiTest(393, 470) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning/asked" to ask))
        question()
        quiet(300)
        // the question line at the top edge, then the page nudged up until the line is cut by it while the buttons stay completely inside
        onNodeWithTag(TodayTags.PLANNING_QUESTION, useUnmergedTree = true).performScrollTo()
        waitForIdle()
        dragTopTo(TodayTags.PLANNING_QUESTION, -12f)
        val q = onNodeWithTag(TodayTags.PLANNING_QUESTION, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(q.positionInRoot.y < 0f && q.positionInRoot.y + q.size.height > 0f, "precondition: the line is cut by the top: ${q.positionInRoot.y} high ${q.size.height}")
        for (tag in listOf(TodayTags.PLANNING_YES, TodayTags.PLANNING_NO)) {
            val b = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(b.top > 0f && b.bottom < 470f * 0.8f, "precondition: $tag is inside: $b")
        }
        quiet(2500)
        assertEquals(emptyList(), asked(rig), "a cut line is not seen")
        bringCompletelyIn(TodayTags.PLANNING_QUESTION)
        quiet(1500)
        waitUntil(timeoutMillis = 10_000) { asked(rig).isNotEmpty() }
        assertEquals(1, asked(rig).size)
    }

    // ---- must 5 and H10: the question waits for the first read of the week ----

    @Test
    fun `no question and no report while the week is being read and a proposal then stands alone`() = runDesktopComposeUiTest(393, 2600) {
        val gate = CompletableDeferred<Unit>()
        val rig = rig(mutableMapOf("/api/functions" to ask, "/api/week" to weekWithProposal, "PUT /api/functions/planning/asked" to ask), gates = mutableMapOf("/api/week" to gate))
        quiet(2500)
        assertFalse(tagged(TodayTags.PLANNING), "the week is not read yet")
        assertEquals(emptyList(), asked(rig))
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PROMPT) }
        quiet(2500)
        assertFalse(tagged(TodayTags.PLANNING), "the proposal ranks above: no question this visit")
        assertEquals(emptyList(), asked(rig), "and nothing reported")
    }

    @Test
    fun `the week read without a proposal lets the question come`() = runDesktopComposeUiTest(393, 2600) {
        val gate = CompletableDeferred<Unit>()
        rig(mutableMapOf("/api/functions" to ask), gates = mutableMapOf("/api/week" to gate))
        quiet(1500)
        assertFalse(tagged(TodayTags.PLANNING))
        gate.complete(Unit)
        question()
    }

    @Test
    fun `a failed read of the week counts as read and the question comes`() = runDesktopComposeUiTest(393, 2600) {
        val gate = CompletableDeferred<Unit>()
        rig(mutableMapOf("/api/functions" to ask, "/api/week" to "500 {\"code\":\"INTERNAL\"}"), gates = mutableMapOf("/api/week" to gate))
        quiet(1500)
        assertFalse(tagged(TodayTags.PLANNING))
        gate.complete(Unit)
        question()
    }

    @Test
    fun `a proposal that comes after the question waits for the next visit`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to ask))
        question()
        rig.routes["/api/week"] = weekWithProposal
        rig.host().stores.plan.thisWeek.reload()
        quiet(1500)
        assertTrue(tagged(TodayTags.PLANNING_YES), "the question stays for this visit")
        rig.host().stores.today.newVisit()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PROMPT) }
        quiet(500)
        assertFalse(tagged(TodayTags.PLANNING), "the proposal stands, the question does not")
    }

    // ---- should 8: a tap of an earlier visit that is still being saved ----

    @Test
    fun `leaving while a tap is being saved shows no question and an answered one never comes`() = runDesktopComposeUiTest(393, 2600) {
        val gate = CompletableDeferred<Unit>()
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes), gates = mutableMapOf("/api/functions/planning" to gate))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        quiet(300)
        rig.host().stores.today.newVisit()
        quiet(1500)
        assertFalse(tagged(TodayTags.PLANNING), "the tap is still on its way: no question beside it")
        gate.complete(Unit)
        quiet(1500)
        assertFalse(tagged(TodayTags.PLANNING), "the 200 says answered: no question")
    }

    @Test
    fun `leaving while a tap is being saved shows the question again when the save fails`() = runDesktopComposeUiTest(393, 2600) {
        val gate = CompletableDeferred<Unit>()
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "500 {\"code\":\"INTERNAL\"}"), gates = mutableMapOf("/api/functions/planning" to gate))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        quiet(300)
        rig.host().stores.today.newVisit()
        quiet(1500)
        assertFalse(tagged(TodayTags.PLANNING), "while saving")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
    }

    // ---- should 9: Opnieuw keeps the focus ----

    @Test
    fun `Opnieuw on the question leaves the focus on the tapped answer`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "NETWORK"))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_RETRY) }
        rig.routes["PUT /api/functions/planning"] = "HANG"
        onNodeWithTag(TodayTags.PLANNING_RETRY, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true }
    }

    @Test
    fun `Opnieuw on the failed Toch niet leaves the focus on that button`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        settleAfterTap(TodayTags.PLANNING_CHANGE)
        quiet(800)
        rig.routes["PUT /api/functions/planning"] = "NETWORK"
        onNodeWithTag(TodayTags.PLANNING_CHANGE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_RETRY) }
        assertTrue(tagged(TodayTags.PLANNING_LINE), "the yes line stands")
        assertTrue(tagged(TodayTags.PLANNING_FAILED), "and Niet opgeslagen stands with it")
        rig.routes["PUT /api/functions/planning"] = "HANG"
        onNodeWithTag(TodayTags.PLANNING_RETRY, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { onNodeWithTag(TodayTags.PLANNING_CHANGE, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true }
    }

    @Test
    fun `a failed Toch niet retried with a no ends in the no line and a last write of false`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        settleAfterTap(TodayTags.PLANNING_CHANGE)
        quiet(800)
        rig.routes["PUT /api/functions/planning"] = "NETWORK"
        onNodeWithTag(TodayTags.PLANNING_CHANGE, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_RETRY) }
        rig.routes["PUT /api/functions/planning"] = no
        onNodeWithTag(TodayTags.PLANNING_RETRY, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { !tagged(TodayTags.PLANNING_RETRY) }
        quiet(600)
        assertFalse(tagged(TodayTags.PLANNING_FAILED))
        assertEquals("""{"on":false}""", puts(rig, "PUT /api/functions/planning ").last().substringAfter("planning ").trim())
        assertTrue(tagged(TodayTags.PLANNING_LINE))
        assertFalse(tagged(TodayTags.PLANNING_NOW), "the no line has no plan link")
    }

    // ---- should 11: what the tapped button shows while it is saved ----

    @Test
    fun `the tapped answer says selected while it is saved and neither answer can be tapped again`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "HANG"))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { selected(TodayTags.PLANNING_YES) == true }
        assertEquals(false, selected(TodayTags.PLANNING_NO), "the other one is not selected")
        onNodeWithTag(TodayTags.PLANNING_NO, useUnmergedTree = true).performClick()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        quiet(500)
        assertEquals(1, puts(rig, "PUT /api/functions/planning ").size, "one write only")
    }

    private fun ComposeUiTest.selected(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected)

    // ---- a late answer takes the focus only while it is still in the card or nowhere ----

    private fun insidePlanning(n: androidx.compose.ui.semantics.SemanticsNode): Boolean =
        generateSequence(n) { it.parent }.any { it.config.getOrNull(SemanticsProperties.TestTag) == TodayTags.PLANNING }

    private fun ComposeUiTest.focusSomethingElse(): androidx.compose.ui.semantics.SemanticsNode {
        val other = onAllNodes(androidx.compose.ui.test.SemanticsMatcher("focusable outside the card") {
            it.config.contains(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) && !insidePlanning(it)
        }, useUnmergedTree = true).fetchSemanticsNodes().first()
        runOnUiThread { other.config[androidx.compose.ui.semantics.SemanticsActions.RequestFocus].action?.invoke() }
        waitForIdle()
        return other
    }

    @Test
    fun `an answer that lands while the focus is elsewhere does not take it`() = runDesktopComposeUiTest(393, 2600) {
        val gate = CompletableDeferred<Unit>()
        rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes), gates = mutableMapOf("/api/functions/planning" to gate))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        quiet(300)
        val other = focusSomethingElse()
        assertTrue(onAllNodes(androidx.compose.ui.test.SemanticsMatcher("focused outside the card") {
            it.config.getOrNull(SemanticsProperties.Focused) == true && !insidePlanning(it)
        }, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "precondition: the focus is outside the card (${other.id})")
        gate.complete(Unit)
        settleAfterTap()
        quiet(800)
        assertEquals(false, onNodeWithTag(TodayTags.PLANNING_LINE, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused), "the line did not take the focus")
    }

    /** The click action alone, as a finger or VoiceOver gives it: the desktop's mouse gives the button the focus, a finger does not. */
    private fun ComposeUiTest.finger(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    private fun ComposeUiTest.idOf(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().id
    private fun ComposeUiTest.focused(): List<Int> =
        onAllNodes(androidx.compose.ui.test.SemanticsMatcher("focused") { it.config.getOrNull(SemanticsProperties.Focused) == true }, useUnmergedTree = true).fetchSemanticsNodes().map { it.id }

    @Test
    fun `after a tap by finger an answer that lands while the focus is elsewhere leaves it there`() = runDesktopComposeUiTest(393, 2600) {
        val gate = CompletableDeferred<Unit>()
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes), gates = mutableMapOf("PUT /api/functions/planning" to gate))
        question()
        finger(TodayTags.PLANNING_YES)
        waitUntil(timeoutMillis = 10_000) { puts(rig, "PUT /api/functions/planning ").size == 1 }
        quiet(300)
        val other = focusSomethingElse().id
        assertEquals(listOf(other), focused(), "precondition: the focus is elsewhere")
        gate.complete(Unit)
        settleAfterTap()
        quiet(800)
        assertEquals(listOf(other), focused())
    }

    @Test
    fun `the focus that stood elsewhere before a tap by finger goes to the line and after a failure to the tapped answer`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "NETWORK"))
        question()
        // First in the card, then on: the card saw the focus leave.
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        waitForIdle()
        assertEquals(listOf(focusSomethingElse().id), focused(), "precondition: the focus is elsewhere")
        finger(TodayTags.PLANNING_NO)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_RETRY) }
        quiet(300)
        assertEquals(listOf(idOf(TodayTags.PLANNING_NO)), focused())
        focusSomethingElse()
        rig.routes["PUT /api/functions/planning"] = yes
        finger(TodayTags.PLANNING_YES)
        settleAfterTap()
        quiet(800)
        assertEquals(listOf(idOf(TodayTags.PLANNING_LINE)), focused())
        // "Toch niet" that fails: its own button.
        focusSomethingElse()
        rig.routes["PUT /api/functions/planning"] = "NETWORK"
        finger(TodayTags.PLANNING_CHANGE)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_RETRY) }
        quiet(300)
        assertEquals(listOf(idOf(TodayTags.PLANNING_CHANGE)), focused())
    }

    // ---- a tap from Functies is not the card's ----

    @Test
    fun `an answer given in Functies neither swaps the card nor takes the focus`() = runDesktopComposeUiTest(393, 2600) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        rig.host().stores.functions.savePlanning(true, viaSwitch = true)
        waitUntil(timeoutMillis = 10_000) { puts(rig, "PUT /api/functions/planning ").isNotEmpty() }
        quiet(1500)
        assertFalse(tagged(TodayTags.PLANNING_LINE), "no result line of the card's own")
    }

    // ---- the plan link carries no chevron in its words ----

    @Test
    fun `the plan link says its words and draws its own chevron`() = runDesktopComposeUiTest(393, 2600) {
        rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        onNodeWithTag(TodayTags.PLANNING_YES, useUnmergedTree = true).performClick()
        settleAfterTap(TodayTags.PLANNING_NOW)
        fun words(n: androidx.compose.ui.semantics.SemanticsNode): String =
            (n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()) +
                (n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("").orEmpty()) + n.children.joinToString("") { words(it) }
        val said = words(onNodeWithTag(TodayTags.PLANNING_NOW, useUnmergedTree = true).fetchSemanticsNode())
        assertTrue(said.contains("plan"), "the button's own words are found: $said")
        assertFalse(said.contains("›"), "the chevron is not in the words: $said")
    }

    // ---- must 7: drawn on Sunday, first seen after midnight ----

    @Test
    fun `a card drawn on Sunday below the page and seen after midnight reports Sundays Friday`() = runDesktopComposeUiTest(393, 500) {
        val rig = rig(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning/asked" to ask), today = "2026-12-06")
        question()
        quiet(2000)
        assertEquals(emptyList(), asked(rig), "below the page: not seen yet")
        rig.day.date = "2026-12-07"
        onNodeWithTag(TodayTags.PLANNING_QUESTION, useUnmergedTree = true).performScrollTo()
        for (tag in listOf(TodayTags.PLANNING_QUESTION, TodayTags.PLANNING_YES, TodayTags.PLANNING_NO)) {
            bringCompletelyIn(tag)
            mainClock.advanceTimeBy(1200)
            waitForIdle()
        }
        waitUntil(timeoutMillis = 10_000) { asked(rig).isNotEmpty() }
        assertEquals(1, asked(rig).size)
        assertTrue(asked(rig).single().contains("2026-12-04"), asked(rig).single())
    }
}
