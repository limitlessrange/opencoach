package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.weekMessage
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.components.UPDATED_SIGN_TAG
import dev.opencoach.mobile.ui.screens.settings.PROFILE_FIXED_TAG
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * ADR 0051 section 8.3 on the real App: when a refresh brings the message in, midnight, the change proposal beside Monday's message, what an answer or a
 * read from elsewhere does to the card, and the note that comes back (the review's tests 1 to 13; 14 to 22 stand in `WeekMessageNewerTest`,
 * `FoodLogPageTest` and `EnergyOwnStoreTest`). Every week has its own route, held answers are released by the test, and the clock is pinned: Sunday
 * 2027-01-10 18:30 (next week 2027-W02) and Monday 2027-01-11 (this week 2027-W02, next week 2027-W03).
 */
@OptIn(ExperimentalTestApi::class)
class WeekMessageRound3UiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String) = File(fixtures, "$name.json").readText()
    private fun read(name: String) = fx("adr51-week-message-$name")
    private val w = Lang.NL.weekMessage
    private val p = Lang.NL.plan
    private val sunday = "2027-01-10"
    private val monday = "2027-01-11"
    private val thisWeek = "/api/week"
    private val sundayNext = "/api/week?week=2027-W02"
    private val mondayNext = "/api/week?week=2027-W03"
    private val accept = "POST /api/week/plans/412/accept"
    private val sync = "POST /api/sync"
    private val syncStatus = "/api/sync/status"
    private val started = """{"result":"STARTED"}"""
    private val running = """{"enabled":true,"running":true,"lastRun":{"id":2,"trigger":"MANUAL","status":"RUNNING","startedAt":"2027-01-10T17:30:00Z","finishedAt":null,"error":null},"streams":[]}"""
    private val failedRun = """{"enabled":true,"running":false,"lastRun":{"id":2,"trigger":"MANUAL","status":"FAILED","startedAt":"2027-01-10T17:30:00Z","finishedAt":"2027-01-10T17:31:00Z","error":null},"streams":[]}"""

    /** This week and next week on [sunday] or [monday] without a message (their own ids, or a week would take the other's place). */
    private fun week(id: String, from: String, to: String): String =
        encode(decode(read("none")).copy(week = id, from = from, to = to))
    private val before = week("2027-W01", "2027-01-04", "2027-01-10")
    private val after = week("2027-W03", "2027-01-18", "2027-01-24")
    private fun decode(json: String) = ApiJson.decodeFromString(WeekResponse.serializer(), json)
    private fun encode(week: WeekResponse) = ApiJson.encodeToString(WeekResponse.serializer(), week)

    /** [week] with the change proposal of the ADR 0021 fixture, about Monday 11 January. */
    private fun withProposal(week: String): String {
        val proposal = decode(fx("plan-week-accepted")).proposals.first()
        return encode(decode(week).copy(proposals = listOf(proposal.copy(workout = assertNotNull(proposal.workout).copy(date = monday)))))
    }

    private class Owner : LifecycleOwner {
        val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private class Rig(
        val routes: MutableMap<String, String>, val gates: MutableMap<String, CompletableDeferred<Unit>>, val writes: MutableList<String>, val seen: MutableList<String>,
        private val day: Array<String>, private val owner: Owner, private val hostBox: Array<AppHost?>,
    ) {
        fun host(): AppHost = checkNotNull(hostBox[0]) { "the host is not made yet" }
        fun day(date: String) { day[0] = date }
        fun background() { owner.registry.currentState = Lifecycle.State.STARTED }
        fun front() { owner.registry.currentState = Lifecycle.State.RESUMED }
        fun reads(path: String) = synchronized(seen) { seen.count { it == path } }
        fun sent(call: String) = synchronized(writes) { writes.count { it.startsWith("$call ") } }
        /** What the server answers from here on: this week and next week of that day. */
        fun serve(today: String, thisWeek: String, nextWeek: String) {
            routes["/api/week"] = thisWeek
            routes[if (today == "2027-01-10") "/api/week?week=2027-W02" else "/api/week?week=2027-W03"] = nextWeek
        }
    }

    private fun ComposeUiTest.rig(today: String, thisWeek: String, nextWeek: String, status: String = "adr-t4-morning-healing", more: Map<String, String> = emptyMap()): Rig {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val routes = more.toMutableMap()
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val writes = mutableListOf<String>()
        val seen = mutableListOf<String>()
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient(status, routes = routes, gates = gates, writes = writes, seen = seen))
        val day = arrayOf(today)
        val owner = Owner().also { it.registry.currentState = Lifecycle.State.RESUMED }
        val box = arrayOfNulls<AppHost>(1)
        val rig = Rig(routes, gates, writes, seen, day, owner, box).also { it.serve(today, thisWeek, nextWeek) }
        val minute = if (today == sunday) 18 * 60 + 30 else 9 * 60
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { day[0] }, minuteOfDay = { minute }).also { box[0] = it } }
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { day[0] })
            }
        }
        return rig
    }

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.bounds(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    private fun ComposeUiTest.quiet(ms: Long = 1500) { waitForIdle(); mainClock.advanceTimeBy(ms); waitForIdle() }
    private fun ComposeUiTest.shows(tag: String = TodayTags.MESSAGE) { waitUntil(timeoutMillis = 10_000) { tagged(tag) }; quiet(700) }
    private fun ComposeUiTest.goes(tag: String = TodayTags.MESSAGE) = waitUntil(timeoutMillis = 10_000) { !tagged(tag) }
    private fun ComposeUiTest.click(tag: String) { quiet(700); onNodeWithTag(tag, useUnmergedTree = true).performClick() }
    /** The page without a message has been read and drawn. */
    private fun ComposeUiTest.settledWithout(rig: Rig) {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.HERO) && rig.reads(thisWeek) >= 2 }
        quiet()
        assertFalse(tagged(TodayTags.MESSAGE), "precondition: no message yet")
    }
    /** The change proposal's own card, by its second button. */
    private fun ComposeUiTest.proposalShown() = onAllNodesWithText(p["proposal.keep"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // ---- 1 to 3: the refreshes that bring the card in ----

    @Test
    fun `t01 a pull at the top brings the message in at once`() = runDesktopComposeUiTest(393, 1200) {
        val r = rig(sunday, before, read("none"), more = mapOf(sync to "HANG"))
        settledWithout(r)
        r.serve(sunday, before, read("open"))
        onRoot().performTouchInput { swipeDown(startY = 200f, endY = 1000f, durationMillis = 400) }
        waitUntil(timeoutMillis = 10_000) { r.sent(sync) == 1 }
        shows()
        assertTrue(r.host().stores.today.syncing.value, "the fetch has not ended: the pull does not wait for it")
    }

    /** [tap] asks for a fetch: the weeks are not read while it runs; they are when it has ended with a failure, and when it did not start. */
    private fun ComposeUiTest.cardComesWithTheEndOf(r: Rig, tap: () -> Unit) {
        settledWithout(r)
        val reads = r.reads(thisWeek)
        r.routes[sync] = started
        r.routes[syncStatus] = running
        tap()
        waitUntil(timeoutMillis = 10_000) { r.sent(sync) == 1 }
        quiet(5000)
        assertEquals(reads, r.reads(thisWeek), "no week is read while the fetch runs")
        r.routes[syncStatus] = failedRun
        waitUntil(timeoutMillis = 10_000) { r.reads(thisWeek) == reads + 2 }
        waitUntil(timeoutMillis = 10_000) { !r.host().stores.today.syncing.value }
        quiet()
        assertFalse(tagged(TodayTags.MESSAGE), "the server has no message yet")
        r.serve(sunday, before, read("open"))
        r.routes[sync] = """500 {"code":"BOOM"}"""
        tap()
        waitUntil(timeoutMillis = 10_000) { r.sent(sync) == 2 }
        shows()
        assertTrue(tagged(TodayTags.MESSAGE_ACCEPT))
        assertEquals(reads + 4, r.reads(thisWeek), "both weeks once for each fetch")
    }

    @Test
    fun `t02 the refresh sign brings the message in when its fetch has ended`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(sunday, before, read("none"))
        cardComesWithTheEndOf(r) { onNodeWithTag(UPDATED_SIGN_TAG, useUnmergedTree = true).performClick() }
    }

    @Test
    fun `t03 Nu ophalen brings the message in when its fetch has ended`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(sunday, before, read("none"), status = "adr-t2-night-pending")
        cardComesWithTheEndOf(r) { onNodeWithText("Nu ophalen").performClick() }
    }

    // ---- 4 and 5: midnight ----

    @Test
    fun `t04 at midnight in front the card does not move and it takes Monday's place when the app comes back`() = runDesktopComposeUiTest(393, 3200) {
        val r = rig(sunday, before, read("open"))
        shows()
        val onSunday = bounds(TodayTags.MESSAGE)
        assertTrue(onSunday.bottom <= bounds(TodayTags.PROMPT).top + 1f, "Sunday: above the check-in")
        r.day(monday)
        r.serve(monday, read("monday"), after)
        quiet(3000)
        assertEquals(onSunday, bounds(TodayTags.MESSAGE), "the app stayed in front: nothing moves")
        r.background(); waitForIdle(); r.front()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE) && bounds(TodayTags.MESSAGE).top >= bounds(TodayTags.PROMPT).bottom - 1f }
        assertTrue(tagged(TodayTags.MESSAGE_ACCEPT))
    }

    @Test
    fun `t05 Sunday's card does not keep Monday's change proposal away`() = runDesktopComposeUiTest(393, 3200) {
        val r = rig(sunday, before, read("open"), status = "status-evening")
        shows()
        r.day(monday)
        r.serve(monday, withProposal(read("monday")), after)
        r.background(); waitForIdle(); r.front()
        waitUntil(timeoutMillis = 10_000) { proposalShown() }
        quiet()
        assertFalse(tagged(TodayTags.MESSAGE), "one or the other")
    }

    // ---- 6 and 7: the change proposal beside Monday's message (H10) ----

    @Test
    fun `t06 a proposal that comes after Monday's plan was taken waits for the next visit`() = runDesktopComposeUiTest(393, 3200) {
        val r = rig(monday, read("monday"), after, status = "status-evening", more = mapOf(accept to read("taken")))
        shows()
        click(TodayTags.MESSAGE_ACCEPT)
        shows(TodayTags.MESSAGE_UNDO)
        r.serve(monday, withProposal(read("taken")), after)
        r.host().stores.plan.reloadWeeksKeeping()
        quiet()
        assertTrue(tagged(TodayTags.MESSAGE_LINE) && tagged(TodayTags.MESSAGE_UNDO), "the line stays with its way back")
        assertFalse(proposalShown())
        r.host().stores.today.newVisit()
        waitUntil(timeoutMillis = 10_000) { proposalShown() }
        quiet()
        assertFalse(tagged(TodayTags.MESSAGE))
    }

    @Test
    fun `t07 Monday's message waits behind a proposal and after its answer for the next front read`() = runDesktopComposeUiTest(393, 3200) {
        val r = rig(monday, withProposal(read("monday")), after, status = "status-evening", more = mapOf("POST /api/coach/proposals/7/dismiss" to "204 "))
        waitUntil(timeoutMillis = 10_000) { proposalShown() }
        quiet()
        assertFalse(tagged(TodayTags.MESSAGE), "only the proposal")
        onNodeWithText(p["proposal.keep"], useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { !proposalShown() }
        r.serve(monday, read("monday"), after)
        r.host().stores.plan.reloadWeeksKeeping()
        quiet()
        assertEquals(0, onAllNodesWithText(p["proposal.kept"], useUnmergedTree = true).fetchSemanticsNodes().size, "precondition: the proposal has gone")
        assertFalse(tagged(TodayTags.MESSAGE), "nothing takes its place while the person looks")
        r.background(); waitForIdle(); r.front()
        shows()
    }

    // ---- 8 and 13: what happens elsewhere reaches the card that stands ----

    @Test
    fun `t08 a plan taken in Week is the taken line on the page the person comes back to`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(sunday, before, read("open"), more = mapOf(accept to read("taken")))
        shows()
        // Under the SwiftUI shell Vandaag stays composed below the pushed page and coming back from it is no new visit: Week's own button calls this.
        r.host().stores.plan.accept(412)
        shows(TodayTags.MESSAGE_UNDO)
        assertFalse(tagged(TodayTags.MESSAGE_ACCEPT))
    }

    @Test
    fun `t13 help switched off in the settings takes the card away when they close`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(sunday, before, read("open"))
        shows()
        r.serve(sunday, before, read("none"))
        r.host().settingsClosed(keepCoachNotice = false)
        goes()
    }

    // ---- 9 to 11: the links and the focus ----

    @Test
    fun `t09 Je week takes no tap in the first 400 ms after the answer`() = runDesktopComposeUiTest(393, 2600) {
        rig(sunday, before, read("open"), more = mapOf(accept to read("taken")))
        shows()
        mainClock.autoAdvance = false
        onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).performClick()
        var steps = 0
        while (!tagged(TodayTags.MESSAGE_LINK) && steps++ < 600) { mainClock.advanceTimeBy(16); Thread.sleep(5) }
        assertTrue(tagged(TodayTags.MESSAGE_LINK), "the link stands")
        assertEquals(w["week.msg.week"], onNodeWithTag(TodayTags.MESSAGE_LINK).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }?.trim())
        onNodeWithTag(TodayTags.MESSAGE_LINK, useUnmergedTree = true).performClick()
        repeat(5) { mainClock.advanceTimeBy(16); Thread.sleep(20) }
        assertTrue(tagged(TodayTags.HERO), "a tap in the rest opens nothing")
        mainClock.advanceTimeBy(600)
        mainClock.autoAdvance = true
        waitForIdle()
        assertTrue(tagged(TodayTags.HERO))
        onNodeWithTag(TodayTags.MESSAGE_LINK, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { !tagged(TodayTags.HERO) }
        assertTrue(onAllNodesWithText(p["week.next"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "Week is open")
    }

    @Test
    fun `t10 Kies dagen opens the profile form for editing at Vaste trainingen`() = runDesktopComposeUiTest(393, 700) {
        val r = rig(sunday, before, read("empty"), more = mapOf("/api/coach/profile" to fx("plan-profile-weigh")))
        shows()
        assertEquals(null, r.host().stores.coach.draft.value, "precondition: nothing is being edited")
        bringCompletelyIn(TodayTags.MESSAGE_LINK)
        click(TodayTags.MESSAGE_LINK)
        waitUntil(timeoutMillis = 10_000) { tagged(PROFILE_FIXED_TAG) }
        quiet()
        assertNotNull(r.host().stores.coach.draft.value, "the form is open for editing")
        val top = onNodeWithTag(PROFILE_FIXED_TAG, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        assertTrue(top in 0f..500f, "Vaste trainingen is on show: its heading at $top of 700")
    }

    private fun inCard(n: SemanticsNode): Boolean = generateSequence(n) { it.parent }.any { it.config.getOrNull(SemanticsProperties.TestTag) == TodayTags.MESSAGE }

    @Test
    fun `t11 an answer that lands while the focus is outside the card leaves it there`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(sunday, before, read("open"), more = mapOf(accept to read("taken")))
        shows()
        val answer = CompletableDeferred<Unit>().also { r.gates[accept] = it }
        click(TodayTags.MESSAGE_ACCEPT)
        waitUntil(timeoutMillis = 10_000) { r.sent(accept) == 1 }
        quiet(300)
        val other = focusOutside()
        assertEquals(listOf(other), focused(), "precondition: the focus is elsewhere")
        answer.complete(Unit)
        shows(TodayTags.MESSAGE_LINE)
        assertEquals(listOf(other), focused(), "and it stays there")
    }

    /**
     * The other half: the focus stood elsewhere BEFORE the tap, so the tap says the person is in the card now. The tap is the click action alone, as a
     * finger or VoiceOver on the phone does it: a click with the desktop's mouse gives the button the focus, a finger does not.
     */
    @Test
    fun `t11b the focus that was elsewhere before the tap goes to the line of the answer`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(sunday, before, read("open"), more = mapOf(accept to read("taken")))
        shows()
        quiet(700)
        // First in the card, then on: the card saw the focus leave.
        val button = onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true)
        button.performSemanticsAction(SemanticsActions.RequestFocus)
        waitForIdle()
        assertEquals(listOf(button.fetchSemanticsNode().id), focused(), "precondition: the focus is in the card")
        val other = focusOutside()
        assertEquals(listOf(other), focused(), "precondition: the focus is elsewhere")
        button.performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 10_000) { r.sent(accept) == 1 }
        shows(TodayTags.MESSAGE_LINE)
        assertEquals(listOf(onNodeWithTag(TodayTags.MESSAGE_LINE, useUnmergedTree = true).fetchSemanticsNode().id), focused())
    }

    /** That tap took the focus from where it stood; when it fails the button has it, and "Opnieuw" stands beside it. */
    @Test
    fun `t11c a failed tap gives the focus it took to the button that was tapped`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(sunday, before, read("open"), more = mapOf(accept to "NETWORK"))
        shows()
        quiet(700)
        val other = focusOutside()
        assertEquals(listOf(other), focused(), "precondition: the focus is elsewhere")
        val answer = CompletableDeferred<Unit>().also { r.gates[accept] = it }
        onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 10_000) { r.sent(accept) == 1 }
        quiet(300)
        assertEquals(emptyList(), focused(), "precondition: the tap took it")
        answer.complete(Unit)
        shows(TodayTags.MESSAGE_RETRY)
        assertEquals(listOf(onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).fetchSemanticsNode().id), focused())
        // The person goes elsewhere while the next call runs: a failure leaves the focus there.
        focusOutside()
        val again = CompletableDeferred<Unit>().also { r.gates[accept] = it }
        onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 10_000) { r.sent(accept) == 2 }
        quiet(300)
        val elsewhere = focusOutside()
        again.complete(Unit)
        shows(TodayTags.MESSAGE_RETRY)
        assertEquals(listOf(elsewhere), focused())
    }

    /** The button rests while its call runs and a resting button holds no focus: with a mouse or a keyboard the tapped button had it. */
    @Test
    fun `t11e a failed tap on the button that held the focus gives it back`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(sunday, before, read("open"), more = mapOf(accept to "NETWORK"))
        shows()
        val answer = CompletableDeferred<Unit>().also { r.gates[accept] = it }
        click(TodayTags.MESSAGE_ACCEPT)
        waitUntil(timeoutMillis = 10_000) { r.sent(accept) == 1 }
        quiet(300)
        answer.complete(Unit)
        shows(TodayTags.MESSAGE_RETRY)
        assertEquals(listOf(onNodeWithTag(TodayTags.MESSAGE_ACCEPT, useUnmergedTree = true).fetchSemanticsNode().id), focused())
    }

    @Test
    fun `t11d Bekijk in Week opens Week while the take is on its way and the take is finished`() = runDesktopComposeUiTest(393, 2600) {
        val r = rig(sunday, before, read("open"), more = mapOf(accept to read("taken"), "PUT /api/week/plans/412/looked" to "204 "))
        shows()
        val answer = CompletableDeferred<Unit>().also { r.gates[accept] = it }
        click(TodayTags.MESSAGE_ACCEPT)
        waitUntil(timeoutMillis = 10_000) { r.sent(accept) == 1 }
        onNodeWithTag(TodayTags.MESSAGE_LOOK, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { !tagged(TodayTags.HERO) }
        assertTrue(onAllNodesWithText(p["week.next"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "Week is open")
        fun state() = (r.host().stores.plan.nextWeek.state.value as? dev.opencoach.mobile.state.LoadState.Data)?.value?.message?.state
        assertEquals(dev.opencoach.mobile.api.MessageState.OPEN, state(), "precondition: the take has not landed")
        r.serve(sunday, before, read("taken"))
        answer.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { state() == dev.opencoach.mobile.api.MessageState.TAKEN }
        assertEquals(1, r.sent(accept))
    }

    /** Puts the focus on the first control of the page outside the card; its id. */
    private fun ComposeUiTest.focusOutside(): Int {
        val other = onAllNodes(SemanticsMatcher("focusable outside the card") { it.config.contains(SemanticsActions.RequestFocus) && !inCard(it) }, useUnmergedTree = true).fetchSemanticsNodes().first()
        runOnUiThread { other.config[SemanticsActions.RequestFocus].action?.invoke() }
        waitForIdle()
        return other.id
    }

    private fun ComposeUiTest.focused(): List<Int> =
        onAllNodes(SemanticsMatcher("focused") { it.config.getOrNull(SemanticsProperties.Focused) == true }, useUnmergedTree = true).fetchSemanticsNodes().map { it.id }

    // ---- 12: the coach's note comes back (H21) ----

    @Test
    fun `t12 the note is asked for once when Sunday's message goes and never for Monday's`() {
        val note = "/api/coach/note"
        for (day in listOf(sunday, monday)) runDesktopComposeUiTest(393, 3200) {
            val r = if (day == sunday) rig(sunday, before, read("open"), status = "status", more = mapOf(note to """{"status":"NONE"}"""))
            else rig(monday, read("monday"), after, status = "status", more = mapOf(note to """{"status":"NONE"}"""))
            shows()
            r.routes[note] = fx("adr27-coach-note-ready")
            r.routes[sync] = started
            if (day == sunday) r.serve(sunday, before, read("none")) else r.serve(monday, read("none"), after)
            val asked = r.reads(note)
            onNodeWithTag(UPDATED_SIGN_TAG, useUnmergedTree = true).performClick()
            goes()
            quiet(8000)
            assertEquals(asked + if (day == sunday) 1 else 0, r.reads(note), day)
            assertEquals(day == sunday, tagged(TodayTags.NOTE), "$day: the note is on show")
        }
    }

    @Test
    fun `t12b a pull that ends with no message reads the note once and not a second time`() = runDesktopComposeUiTest(393, 1200) {
        val note = "/api/coach/note"
        val r = rig(sunday, before, read("open"), status = "status", more = mapOf(note to """{"status":"NONE"}""", sync to "HANG"))
        shows()
        r.routes[note] = fx("adr27-coach-note-ready")
        r.serve(sunday, before, read("none"))
        val asked = r.reads(note)
        onRoot().performTouchInput { swipeDown(startY = 200f, endY = 1000f, durationMillis = 400) }
        goes()
        quiet(8000)
        assertEquals(asked + 1, r.reads(note))
        assertTrue(tagged(TodayTags.NOTE))
    }
}
