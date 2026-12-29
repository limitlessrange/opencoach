package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.api.Proposal
import dev.opencoach.mobile.api.ProposalStatus
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.settings.PlanningKept
import dev.opencoach.mobile.state.FunctionsStore
import dev.opencoach.mobile.state.MessageAsk
import dev.opencoach.mobile.state.MessageFocus
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.state.WeekMessageFlow
import dev.opencoach.mobile.text.MessageFace
import dev.opencoach.mobile.text.MessagePlace
import dev.opencoach.mobile.text.PlanText
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0051 section 8.3, the newer one wins: what a read that was already on its way, a read during a call, a failed call and "no message" do to the
 * card (the review's tests 14 to 21), and the rules around them. The flow follows the weeks by itself here, as on the screen ([WeekMessageFlow.follow]).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WeekMessageNewerTest {
    private val sunday = "2027-01-10"
    private val monday = "2027-01-11"
    private val dayMs = 86_400_000L

    private fun decode(json: String): WeekResponse = ApiJson.decodeFromString(WeekResponse.serializer(), json)
    private val open = decode(Fixtures.adr51WeekMessageOpen)
    private val taken = decode(Fixtures.adr51WeekMessageTaken)
    private val skipped = decode(Fixtures.adr51WeekMessageSkipped)
    private val pause = decode(Fixtures.adr51WeekMessagePause)
    private val none = decode(Fixtures.adr51WeekMessageNone)
    private val mondayWeek = decode(Fixtures.adr51WeekMessageMonday)
    private val before = none.copy(week = "2027-W01", from = "2027-01-04", to = "2027-01-10")
    private val after = none.copy(week = "2027-W03", from = "2027-01-18", to = "2027-01-24")

    /** The same proposal, its first session an hour later. */
    private val moved = open.copy(days = open.days.map { d -> d.copy(workouts = d.workouts.map { if (it.id == 9001L) it.copy(start = "19:00", title = "Duurloop") else it }) })

    /** A change proposal (the fixture of ADR 0021) about [date]. */
    private fun proposal(date: String): Proposal {
        val p = week().proposals.first()
        return p.copy(workout = assertNotNull(p.workout).copy(date = date))
    }

    private class Rig(val scope: TestScope, var thisWeek: WeekResponse, var nextWeek: WeekResponse, var today: String) {
        var nowMs = 1_800_000_000_000L
        var post: (String) -> Answer = { Answer(404, problem("NOT_IN_TEST")) }
        /** A week read answers with this status instead; null = with the week. */
        var thisFails: Int? = null
        var nextFails: Int? = null
        val server = PlanServer { method, path, query, _ ->
            when {
                method == "GET" && path == "/api/week" && "week=" in query -> nextFails?.let { Answer(it, problem("BOOM")) } ?: Answer(body = nextWeek.encode())
                method == "GET" && path == "/api/week" -> thisFails?.let { Answer(it, problem("BOOM")) } ?: Answer(body = thisWeek.encode())
                method == "GET" && path == "/api/functions" -> Answer(body = Fixtures.adr51FunctionsPlanningPaused)
                else -> post("$method $path")
            }
        }
        val plan = PlanStore(scope, server.api(scope), today = { today }, language = { "nl" }, nowMs = { nowMs }, dayOf = { it.floorDiv(86_400_000L) })
        val functions = FunctionsStore(scope, server.api(scope), todayDate = { today }, kept = PlanningKept(InMemoryStore()))
        var flow = visit()

        /** A new visit of Vandaag: a new flow on the same weeks, which follows them as the screen makes it do. */
        fun visit(): WeekMessageFlow = WeekMessageFlow(scope, plan) { functions }.also { f -> scope.backgroundScope.launch { f.follow() }; scope.runCurrent() }
        fun stand() = flow.stand.value
        fun reads() = server.count("GET /api/week")
        fun bothNone() { thisWeek = if (today == "2027-01-10") thisWeek else thisWeek.copy(message = null); nextWeek = nextWeek.copy(message = null) }
    }

    /** [advanceUntilIdle] does not wait for [WeekMessageFlow.follow], which runs in the background scope: its last landing is taken here. */
    private fun TestScope.settle() { advanceUntilIdle(); runCurrent() }

    private fun TestScope.rig(thisWeek: WeekResponse, nextWeek: WeekResponse, today: String): Rig {
        val rig = Rig(this, thisWeek, nextWeek, today)
        rig.plan.reload(); settle()
        rig.flow.frontRead(hard = false); settle()
        return rig
    }

    private fun TestScope.sundayRig(next: WeekResponse = open) = rig(before, next, sunday)
    private fun TestScope.mondayRig(thisWeek: WeekResponse = mondayWeek) = rig(thisWeek, after, monday)

    // ---- the review's tests ----

    @Test
    fun `t14 a read that was already on its way when the kept card was shown replaces it`() = runTest {
        val rig = sundayRig()
        rig.server.latency = { if (it == "/api/week") 500 else 0 }
        rig.nextWeek = taken
        rig.plan.reloadWeeksKeeping()   // Week's own pull, or "Gooi weg" there: under way before Vandaag comes back
        runCurrent()
        rig.flow = rig.visit()
        rig.flow.frontRead(hard = false)
        assertEquals(MessageFace.OPEN, rig.stand()?.face, "the kept data is shown at once")
        settle()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face)
    }

    @Test
    fun `t15 a failed undo after a skip whose re-read failed keeps the skipped line and Opnieuw`() = runTest {
        val rig = sundayRig()
        rig.post = { call -> if (call.endsWith("/skip")) Answer(204, "") else Answer(500, problem("BOOM")) }
        rig.thisFails = 500; rig.nextFails = 500
        rig.flow.skip(); settle()
        rig.flow.undo(); settle()
        rig.flow.changed()
        assertEquals(MessageFace.SKIPPED, rig.stand()?.face, "the kept OPEN week is older than the skip")
        assertEquals(MessageAsk.UNDO to true, rig.stand()?.call?.let { it.ask to it.failed })
    }

    @Test
    fun `t16 a read that lands while a call runs that then fails is shown without a further change`() = runTest {
        val rig = sundayRig()
        rig.server.latency = { if (it.endsWith("/accept")) 500 else 0 }
        rig.post = { Answer(500, problem("BOOM")) }
        rig.flow.accept()
        rig.nextWeek = skipped
        rig.plan.reloadWeeksKeeping(); advanceTimeBy(100)
        assertEquals(MessageFace.OPEN, rig.stand()?.face, "while the call runs the read waits")
        assertTrue(rig.stand()?.running == true)
        settle()
        assertEquals(MessageFace.SKIPPED, rig.stand()?.face)
        assertNull(rig.stand()?.call, "no error line")
    }

    @Test
    fun `t17 no message leaves a failed card while the page is scrolled and the next such read at the top takes it`() = runTest {
        val rig = sundayRig()
        rig.post = { Answer(500, problem("BOOM")) }
        rig.flow.accept(); settle()
        rig.flow.atTop = false
        rig.bothNone()
        rig.flow.frontRead(hard = true); settle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
        assertTrue(rig.stand()?.call?.failed == true, "with its Opnieuw")
        rig.flow.atTop = true
        rig.plan.reloadWeeksKeeping(); settle()
        assertNull(rig.stand())
    }

    @Test
    fun `t18 a line whose undo failed and an undone card whose take failed stay when there is no message`() = runTest {
        val line = sundayRig()
        line.post = { call -> if (call.endsWith("/accept")) Answer(body = taken.encode()) else Answer(500, problem("BOOM")) }
        line.flow.accept(); settle()
        line.flow.undo(); settle()
        line.bothNone()
        line.flow.frontRead(hard = true); settle()
        assertEquals(MessageFace.TAKEN, line.stand()?.face)
        assertEquals(MessageAsk.UNDO to true, line.stand()?.call?.let { it.ask to it.failed })
        // the card the person's own undo brought back
        var broken = false
        val card = sundayRig()
        card.post = { call -> if (broken) Answer(500, problem("BOOM")) else if (call.endsWith("/accept")) Answer(body = taken.encode()) else Answer(body = open.encode()) }
        card.flow.accept(); settle()
        card.flow.undo(); settle()
        broken = true
        card.flow.accept(); settle()
        card.bothNone()
        card.flow.frontRead(hard = true); settle()
        assertEquals(MessageFace.OPEN, card.stand()?.face)
        assertEquals(MessageAsk.ACCEPT to true, card.stand()?.call?.let { it.ask to it.failed })
    }

    @Test
    fun `t19 a line that came from the server stays when there is no message`() = runTest {
        for (line in listOf(skipped, taken)) {
            val rig = sundayRig(line)
            val face = assertNotNull(rig.stand()).face
            assertEquals(false, rig.stand()?.own, "answered on another device")
            rig.bothNone()
            rig.flow.frontRead(hard = true); settle()
            assertEquals(face, rig.stand()?.face)
        }
    }

    @Test
    fun `t20 the line after Weer sturen stays when there is no message`() = runTest {
        val rig = Rig(this, pause.copy(week = "2027-W01", from = "2027-01-04", to = "2027-01-10"), none, sunday)
        rig.post = { Answer(body = Fixtures.adr51FunctionsPlanningYes) }
        rig.functions.onForeground(); rig.plan.reload(); settle()
        rig.flow.frontRead(hard = false); settle()
        rig.thisWeek = before   // the pause ends with the answer, so the read after it holds no message
        rig.flow.resume(); settle()
        assertTrue(rig.stand()?.resumed == true)
        rig.flow.frontRead(hard = true); settle()
        assertTrue(rig.stand()?.resumed == true)
    }

    @Test
    fun `after a saved planning answer the weeks are read again so the next visit does not show what was over`() = runTest {
        // Weer sturen: the pause is over at the server
        val paused = Rig(this, before, pause, sunday)
        paused.post = { Answer(body = Fixtures.adr51FunctionsPlanningYes) }
        paused.functions.onForeground(); paused.plan.reload(); settle()
        paused.flow.frontRead(hard = false); settle()
        assertEquals(pause.message, paused.stand()?.served?.message)
        paused.nextWeek = none
        paused.flow.resume(); settle()
        assertTrue(paused.stand()?.resumed == true, "the line stays for this visit")
        paused.flow = paused.visit()   // within the 30 seconds in which a visit reads nothing itself
        paused.flow.frontRead(hard = false)
        assertNull(paused.stand(), "not even for a moment")
        settle()
        assertNull(paused.stand())
        // Nooit meer sturen: with help off the server serves no message; Zet terug brings the skipped line back
        val stopped = sundayRig(skipped)
        stopped.functions.onForeground(); settle()
        stopped.post = { Answer(body = Fixtures.adr51FunctionsPlanningNo) }
        stopped.nextWeek = none
        stopped.flow.stop(); settle()
        assertTrue(stopped.stand()?.stopped == true)
        val stoppedVisit = stopped.flow
        stopped.flow = stopped.visit()
        stopped.flow.frontRead(hard = false); settle()
        assertNull(stopped.stand())
        stopped.flow = stoppedVisit
        stopped.post = { Answer(body = Fixtures.adr51FunctionsPlanningYes) }
        stopped.nextWeek = skipped
        stopped.flow.back(); settle()
        assertEquals(MessageFace.SKIPPED to false, stopped.stand()?.let { it.face to it.stopped })
        stopped.flow = stopped.visit()
        stopped.flow.frontRead(hard = false); settle()
        assertEquals(MessageFace.SKIPPED, stopped.stand()?.face)
        // a read that fails after the saved answer leaves the line
        val failing = sundayRig(skipped)
        failing.functions.onForeground(); settle()
        failing.post = { Answer(body = Fixtures.adr51FunctionsPlanningNo) }
        failing.thisFails = 500; failing.nextFails = 500
        failing.flow.stop(); settle()
        assertTrue(failing.stand()?.stopped == true && failing.stand()?.call == null)
    }

    @Test
    fun `a call that Sunday's visit left running and lands after midnight ends in Monday's visit`() = runTest {
        val rig = sundayRig()
        rig.server.latency = { if (it.endsWith("/accept")) 500 else 0 }
        rig.post = { Answer(body = taken.encode()) }
        rig.flow.accept(); runCurrent()
        rig.today = monday
        rig.thisWeek = taken; rig.nextWeek = after
        val reads = rig.reads()
        rig.flow.comingToFront(); advanceTimeBy(100)
        assertTrue(rig.stand()?.running == true, "the call finishes first")
        assertEquals(reads, rig.reads(), "and nothing is read before it has")
        settle()
        assertEquals(reads + 2, rig.reads(), "both weeks again, once")
        assertEquals(MessagePlace.MONDAY to false, rig.stand()?.let { it.served.place to it.own }, "the new day's card, not the line of yesterday's tap")
        assertNull(rig.stand()?.call)
    }

    @Test
    fun `a take still on its way when a new visit starts is the taken line there`() = runTest {
        val rig = sundayRig()
        rig.server.latency = { if (it.endsWith("/accept")) 500 else 0 }
        rig.post = { Answer(body = taken.encode()) }
        rig.flow.accept(); runCurrent()
        rig.flow = rig.visit()
        rig.flow.frontRead(hard = false); advanceTimeBy(100)
        assertEquals(MessageFace.OPEN, rig.stand()?.face, "the kept proposal, the take has not landed")
        rig.nextWeek = taken
        settle()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face)
    }

    @Test
    fun `an answer without a message keeps the card with what it held also after a read with no message`() = runTest {
        val rig = sundayRig()
        rig.post = { call -> Answer(body = (if (call.endsWith("/accept")) taken else open).copy(message = null).encode()) }
        rig.flow.accept(); settle()
        assertEquals(MessageFace.TAKEN to 412L, rig.stand()?.let { it.face to it.served.message.planId })
        assertTrue(rig.stand()?.own == true && rig.stand()?.call == null)
        rig.bothNone()
        rig.flow.frontRead(hard = true); settle()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face, "a line stays")
        rig.flow.undo(); settle()
        assertEquals(MessageFace.OPEN to 412L, rig.stand()?.let { it.face to it.served.message.planId })
        assertTrue(rig.stand()?.own == true && rig.stand()?.call == null)
        rig.flow.frontRead(hard = true); settle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face, "the card the person's own undo brought back stays")
    }

    @Test
    fun `t21 a newer week of the same proposal gives the card its new sessions and no rest`() = runTest {
        val rig = sundayRig()
        val swaps = rig.stand()?.swaps
        rig.plan.apply(moved); settle()
        assertEquals("19:00", rig.stand()?.served?.week?.days?.flatMap { it.workouts }?.first { it.id == 9001L }?.start)
        assertEquals(swaps, rig.stand()?.swaps, "the buttons are the same ones")
    }

    // ---- the rules around them ----

    @Test
    fun `no message takes an open card away at the top after any read once both weeks are newer than the card`() = runTest {
        val rig = sundayRig()
        rig.bothNone()
        rig.plan.nextWeek.reload(keepOnError = true); settle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face, "only one week answered: the message may be in the other")
        rig.plan.thisWeek.reload(keepOnError = true); settle()
        assertNull(rig.stand())
    }

    @Test
    fun `reaching the top changes nothing and the next read does`() = runTest {
        val rig = sundayRig()
        rig.flow.atTop = false
        rig.nextWeek = taken
        rig.plan.reloadWeeksKeeping(); settle()
        rig.flow.atTop = true
        settle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
        rig.server.latency = { 500 }
        rig.plan.reloadWeeksKeeping(); runCurrent()
        assertEquals(MessageFace.OPEN, rig.stand()?.face, "a read that starts is no read that lands")
        settle()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face)
    }

    @Test
    fun `a read that landed during a call that was saved is read again`() = runTest {
        val rig = sundayRig()
        rig.post = { call -> if (call.endsWith("/accept")) Answer(body = taken.encode()) else Answer(body = open.encode()) }
        rig.flow.accept(); settle()
        val quiet = rig.reads()
        rig.flow.undo(); settle()
        assertEquals(quiet, rig.reads(), "nothing landed meanwhile: the answer is the week")
        rig.flow.accept(); settle()
        rig.server.latency = { if (it.endsWith("/reopen")) 500 else 0 }
        rig.flow.undo()
        rig.plan.reloadWeeksKeeping(); advanceTimeBy(100)
        val during = rig.reads()
        settle()
        assertEquals(during + 2, rig.reads(), "both weeks again")
        // a refused undo saved nothing; what landed meanwhile is read again too
        rig.post = { call -> if (call.endsWith("/accept")) Answer(body = taken.encode()) else Answer(409, problem("UNDO_OVER")) }
        rig.flow.accept(); settle()
        rig.flow.undo()
        rig.plan.reloadWeeksKeeping(); advanceTimeBy(100)
        val refused = rig.reads()
        settle()
        assertEquals(refused + 2, rig.reads())
    }

    @Test
    fun `a refused undo gives what stands in the link's place its rest and keeps the line`() = runTest {
        val rig = sundayRig()
        rig.post = { call -> if (call.endsWith("/accept")) Answer(body = taken.encode()) else Answer(409, problem("UNDO_OVER")) }
        rig.flow.accept(); settle()
        val before = assertNotNull(rig.stand())
        rig.flow.undo(); settle()
        val after = assertNotNull(rig.stand())
        assertEquals(MessageFace.TAKEN to true, after.face to after.undoOver)
        assertEquals(before.swaps + 1, after.swaps)
    }

    @Test
    fun `after a refusal only the read of the message's own week must land to know what is true`() = runTest {
        for ((thisFails, nextFails) in listOf(500 to null, null to 500)) {
            val rig = sundayRig()
            rig.post = { Answer(409, problem("NOT_A_DRAFT")) }
            rig.thisFails = thisFails; rig.nextFails = nextFails
            rig.nextWeek = taken
            rig.flow.accept(); settle()
            if (nextFails == null) {
                assertEquals(MessageFace.TAKEN, rig.stand()?.face)
                assertNull(rig.stand()?.call)
                assertEquals(MessageFocus.LINE, rig.stand()?.focus, "the truth the person's tap led to, not a read that happened to land")
            } else {
                assertEquals(MessageFace.OPEN, rig.stand()?.face)
                assertTrue(rig.stand()?.call?.failed == true, "nobody knows what is true: Opnieuw")
            }
        }
    }

    @Test
    fun `the first answer of a new day counts wherever the page is scrolled and yesterday's weeks are not offered`() = runTest {
        val rig = sundayRig()
        rig.flow.atTop = false
        rig.today = monday   // the weeks' clock stands still here: the data looks fresh, but it is yesterday's
        rig.thisWeek = mondayWeek; rig.nextWeek = after
        rig.flow.comingToFront()
        assertNull(rig.stand(), "what stood goes at once")
        settle()
        assertEquals(MessageFace.OPEN to MessagePlace.MONDAY, rig.stand()?.let { it.face to it.served.place })
        // the day has begun: from here on a message waits for the top again
        rig.bothNone()
        rig.flow.atTop = true
        rig.flow.frontRead(hard = true); settle()
        assertNull(rig.stand())
        rig.flow.atTop = false
        rig.thisWeek = mondayWeek
        rig.flow.frontRead(hard = true); settle()
        assertNull(rig.stand())
        // at the top yesterday's weeks are not offered either while the new day's are on their way
        val top = sundayRig()
        top.server.latency = { 500 }
        top.today = monday; top.thisWeek = none; top.nextWeek = after
        top.flow.comingToFront(); runCurrent()
        assertNull(top.stand())
        settle()
        assertNull(top.stand())
    }

    @Test
    fun `right after midnight a week that both reads hold is judged by the read it came with`() = runTest {
        val rig = sundayRig()
        // While the page is scrolled the next-week read says no message; then the person skips, and the read after the skip fails.
        rig.flow.atTop = false
        rig.nextWeek = none
        rig.plan.nextWeek.reload(keepOnError = true); settle()
        rig.flow.atTop = true
        rig.post = { Answer(204, "") }
        rig.thisFails = 500; rig.nextFails = 500
        rig.flow.skip(); settle()
        assertEquals(MessageFace.SKIPPED, rig.stand()?.face)
        rig.thisFails = null; rig.nextFails = null
        rig.today = monday   // in front over midnight: the next-week read still holds what is now the current week, older than the skip
        rig.thisWeek = taken
        rig.plan.thisWeek.reload(keepOnError = true); settle()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face, "the current-week read is newer than the skip; the other week's older copy does not count")
        rig.nextWeek = after
        rig.plan.nextWeek.reload(keepOnError = true); settle()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face)
        assertEquals(MessagePlace.SUNDAY, rig.stand()?.served?.place, "it stays where it stands until the app comes to the front")
    }

    @Test
    fun `the note is asked for once when Sunday's message goes on the open page and by nothing else`() = runTest {
        val rig = sundayRig()
        rig.bothNone()
        rig.flow.frontRead(hard = true); settle()
        assertNull(rig.stand())
        assertEquals(1, rig.flow.noteAsks.value)
        rig.flow.frontRead(hard = true); settle()
        assertEquals(1, rig.flow.noteAsks.value, "once")
        // the pull, and the app coming to the front, read the note themselves
        val pull = sundayRig()
        pull.bothNone()
        pull.flow.frontRead(hard = true, noteReadToo = true); settle()
        assertNull(pull.stand())
        assertEquals(0, pull.flow.noteAsks.value)
        val front = sundayRig()
        front.bothNone(); front.nowMs += 60_000
        front.flow.comingToFront(); settle()
        assertNull(front.stand())
        assertEquals(0, front.flow.noteAsks.value)
        // Monday's message never held the note; a new day reads it by itself; a line that stays asks nothing
        val onMonday = mondayRig()
        onMonday.bothNone()
        onMonday.flow.frontRead(hard = true); settle()
        assertNull(onMonday.stand())
        assertEquals(0, onMonday.flow.noteAsks.value)
        val overnight = sundayRig()
        overnight.today = monday; overnight.nowMs += dayMs
        overnight.thisWeek = none; overnight.nextWeek = after
        overnight.flow.comingToFront(); settle()
        assertNull(overnight.stand())
        assertEquals(0, overnight.flow.noteAsks.value)
        val line = sundayRig(skipped)
        line.bothNone()
        line.flow.frontRead(hard = true); settle()
        assertEquals(0, line.flow.noteAsks.value)
        // a refusal whose truth is "no message"
        val refused = sundayRig()
        refused.post = { Answer(404, problem("PLAN_NOT_FOUND")) }
        refused.bothNone()
        refused.flow.skip(); settle()
        assertNull(refused.stand())
        assertEquals(1, refused.flow.noteAsks.value)
    }

    // ---- H10: a change proposal ranks above Monday's message ----

    @Test
    fun `only a proposal about today or tomorrow that is open or decided in this visit is near`() {
        fun near(date: String, status: ProposalStatus = ProposalStatus.OPEN, decided: Set<Long> = emptySet()) =
            PlanText.nearProposal(mondayWeek.copy(proposals = listOf(proposal(date).copy(status = status))), monday, decided) != null
        assertTrue(near(monday))
        assertTrue(near("2027-01-12"))
        assertEquals(false, near("2027-01-13"))
        assertEquals(false, near(sunday))
        assertEquals(false, near(monday, ProposalStatus.ACCEPTED), "decided in an earlier visit")
        assertTrue(near(monday, ProposalStatus.ACCEPTED, setOf(proposal(monday).id)), "its result line stands for the visit")
        assertNull(PlanText.nearProposal(mondayWeek, monday, emptySet()))
    }

    @Test
    fun `Monday's message waits behind a near proposal until a front read after it has gone`() = runTest {
        val rig = mondayRig(mondayWeek.copy(proposals = listOf(proposal(monday))))
        assertNull(rig.stand(), "the proposal stands there")
        rig.thisWeek = mondayWeek
        rig.plan.reloadWeeksKeeping(); settle()
        assertNull(rig.stand(), "the proposal is gone, but this was no front read")
        rig.flow.frontRead(hard = true); settle()
        assertEquals(MessagePlace.MONDAY, rig.stand()?.served?.place)
        // one that comes later does not take a card away that stands, and one further on in the week never keeps it out
        rig.thisWeek = mondayWeek.copy(proposals = listOf(proposal(monday)))
        rig.flow.frontRead(hard = true); settle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
        val far = mondayRig(mondayWeek.copy(proposals = listOf(proposal("2027-01-14"))))
        assertEquals(MessageFace.OPEN, far.stand()?.face)
        // Sunday's place is another one: a proposal does not touch it
        val onSunday = rig(before.copy(proposals = listOf(proposal(sunday))), open, sunday)
        assertEquals(MessagePlace.SUNDAY, onSunday.stand()?.served?.place)
        assertEquals(PlannedKind.RUN, open.days.first().workouts.first().kind)
    }
}
