package dev.opencoach.mobile

import dev.opencoach.mobile.api.MessageKind
import dev.opencoach.mobile.api.MessageState
import dev.opencoach.mobile.api.PlanSource
import dev.opencoach.mobile.api.PlanStatus
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeekView
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.MessageAsk
import dev.opencoach.mobile.state.MessageFocus
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.state.WeekMessageFlow
import dev.opencoach.mobile.text.MessageFace
import dev.opencoach.mobile.text.MessagePlace
import dev.opencoach.mobile.text.WeekMessageRules
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0051 step 2 (H16 to H29, sections 6.3 and 8.3): the contract (the ADR's own fixtures decode strictly), the pure rules of what the message says and
 * when it is drawn, and the flow's table of section 8.3, cell by cell. The clock is pinned: Sunday 2027-01-10 and Monday 2027-01-11.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WeekMessageTest {
    private val strict = Json { ignoreUnknownKeys = false; coerceInputValues = true }
    private val sunday = "2027-01-10"
    private val monday = "2027-01-11"
    private val nl = Lang.NL

    /** Strict: an unknown key fails. A `null` for a plain enum (the `source` of a running plan, kept null by the database) is coerced as the app's own `ApiJson` does. */
    private fun decode(json: String): WeekResponse = strict.decodeFromString(WeekResponse.serializer(), json)

    private val open get() = decode(Fixtures.adr51WeekMessageOpen)
    private val openRules get() = decode(Fixtures.adr51WeekMessageOpenRules)
    private val taken get() = decode(Fixtures.adr51WeekMessageTaken)
    private val skipped get() = decode(Fixtures.adr51WeekMessageSkipped)
    private val empty get() = decode(Fixtures.adr51WeekMessageEmpty)
    private val fixed get() = decode(Fixtures.adr51WeekMessageFixed)
    private val fixedOne get() = decode(Fixtures.adr51WeekMessageFixedOne)
    private val pause get() = decode(Fixtures.adr51WeekMessagePause)
    private val none get() = decode(Fixtures.adr51WeekMessageNone)
    private val running get() = decode(Fixtures.adr51WeekMessageRunning)
    private val meals get() = decode(Fixtures.adr51WeekMessageMeals)
    private val mondayWeek get() = decode(Fixtures.adr51WeekMessageMonday)

    // ---- the contract ----

    @Test
    fun `every message fixture of the ADR decodes strictly with the kind and state it names`() {
        assertEquals(MessageKind.PROPOSAL to MessageState.OPEN, open.message?.let { it.kind to it.state })
        assertEquals(412L, open.message?.planId)
        assertEquals(true, open.draft?.sunday)
        assertEquals(MessageKind.PROPOSAL to MessageState.TAKEN, taken.message?.let { it.kind to it.state })
        assertEquals(MessageKind.PROPOSAL to MessageState.SKIPPED, skipped.message?.let { it.kind to it.state })
        assertEquals(MessageKind.EMPTY to MessageState.OPEN, empty.message?.let { it.kind to it.state })
        assertEquals(2, fixed.message?.fixedCount)
        assertEquals(1, fixedOne.message?.fixedCount)
        assertEquals(MessageKind.PAUSE, pause.message?.kind)
        assertNull(running.message)
        assertEquals(PlanStatus.GENERATING, running.draft?.status)
        assertEquals(false, none.draft?.sunday)
        assertNull(none.message)
        assertEquals(WeekView.DRAFT, mondayWeek.view)
        assertEquals(2, meals.days.sumOf { d -> d.meals.size })
        assertEquals(PlanSource.FALLBACK, openRules.draft?.source)
    }

    @Test
    fun `an older server sends no message or sunday and an unknown kind or state decodes to UNKNOWN`() {
        val plain = dev.opencoach.mobile.api.ApiJson.decodeFromString(WeekResponse.serializer(), Fixtures.planWeekAccepted)
        assertNull(plain.message)
        assertEquals(false, plain.accepted?.sunday)
        val odd = Fixtures.adr51WeekMessageOpen.replace("\"kind\" : \"PROPOSAL\"", "\"kind\" : \"POSTER\"").replace("\"state\" : \"OPEN\"", "\"state\" : \"MAYBE\"")
        assertTrue(odd.contains("POSTER") && odd.contains("MAYBE"), "the fixture's own spelling")
        val w = decode(odd)
        assertEquals(MessageKind.UNKNOWN to MessageState.UNKNOWN, w.message?.let { it.kind to it.state })
        assertNull(WeekMessageRules.faceOf(w))
    }

    // ---- which message stands (H16, H27, section 6.3) ----

    @Test
    fun `each state of the table has its face and the ones that draw nothing have none`() {
        assertEquals(MessageFace.OPEN, WeekMessageRules.faceOf(open))
        assertEquals(MessageFace.OPEN, WeekMessageRules.faceOf(openRules))
        assertEquals(MessageFace.TAKEN, WeekMessageRules.faceOf(taken))
        assertEquals(MessageFace.SKIPPED, WeekMessageRules.faceOf(skipped))
        assertEquals(MessageFace.OPEN, WeekMessageRules.faceOf(empty))
        assertEquals(MessageFace.OPEN, WeekMessageRules.faceOf(fixed))
        assertEquals(MessageFace.OPEN, WeekMessageRules.faceOf(pause))
        assertNull(WeekMessageRules.faceOf(running))
        assertNull(WeekMessageRules.faceOf(none))
    }

    @Test
    fun `a proposal whose plan is no longer the open draft draws nothing and FIXED needs a count`() {
        val replaced = open.copy(draft = open.draft?.copy(id = 500))
        assertNull(WeekMessageRules.faceOf(replaced))
        assertNull(WeekMessageRules.faceOf(open.copy(message = open.message?.copy(planId = null))))
        assertNull(WeekMessageRules.faceOf(fixed.copy(message = fixed.message?.copy(fixedCount = 0))))
        assertNull(WeekMessageRules.faceOf(taken.copy(accepted = taken.accepted?.copy(id = 9))))
    }

    @Test
    fun `next week's message stands under the verdict on Sunday and this week's in the next-step place on Monday`() {
        val thisWeek = none.copy(week = "2027-W01", from = "2027-01-04", to = "2027-01-10")
        val sundayAt = WeekMessageRules.served(thisWeek, open, sunday)
        assertEquals(MessagePlace.SUNDAY, sundayAt?.place)
        val mondayAt = WeekMessageRules.served(mondayWeek, none, monday)
        assertEquals(MessagePlace.MONDAY, mondayAt?.place)
        // this week's pause on a Sunday: the document is of the week that is current on Sunday (2027-W01)
        assertEquals(MessagePlace.SUNDAY, WeekMessageRules.served(pause.copy(week = "2027-W01", from = "2027-01-04", to = "2027-01-10"), none, sunday)?.place)
        assertEquals(MessagePlace.MONDAY, WeekMessageRules.served(pause, none, monday)?.place)
        assertNull(WeekMessageRules.served(thisWeek, none, sunday))
    }

    @Test
    fun `the place follows the week the message is in against today and never the slot that loaded it`() {
        // Monday: the same document of the current week in BOTH slots (a fixture that answers every week request alike) is Monday's, not Sunday's
        assertEquals(MessagePlace.MONDAY, WeekMessageRules.served(mondayWeek, mondayWeek, monday)?.place)
        assertEquals(MessagePlace.MONDAY, WeekMessageRules.served(none, mondayWeek, monday)?.place, "current week's document in the next-week slot")
        // Sunday: a document of next week in the this-week slot is still Sunday's place, a document of neither week stands nowhere
        assertEquals(MessagePlace.SUNDAY, WeekMessageRules.served(open, none, sunday)?.place)
        assertNull(WeekMessageRules.served(open.copy(week = "2027-W07"), none, sunday), "a week that is neither this nor next is no message")
    }

    @Test
    fun `the Sunday draft is the one the draft card skips`() {
        assertTrue(WeekMessageRules.draftIsSundays(open))
        assertFalse(WeekMessageRules.draftIsSundays(none))
    }

    // ---- the rows, the lines (H22, H23, H28, H29) ----

    @Test
    fun `a session of today that is over is not a row and a day before today is not either`() {
        val rows = WeekMessageRules.rows(mondayWeek, monday, nowMinute = 19 * 60)
        assertEquals(listOf("2027-01-12", "2027-01-14", "2027-01-16"), rows.map { it.date })
        val early = WeekMessageRules.rows(mondayWeek, monday, nowMinute = 7 * 60)
        assertEquals("2027-01-11", early.first().date)
        val tuesday = WeekMessageRules.rows(mondayWeek, "2027-01-12", nowMinute = 7 * 60)
        assertEquals("2027-01-12", tuesday.first().date)
    }

    @Test
    fun `the taken line names the first session not over and says plain when none is left`() {
        assertEquals("Je plan staat. Je eerste training is morgen om 18:00: Hardlopen.", WeekMessageRules.takenLine(taken, sunday, 18 * 60, nl))
        assertEquals("Je plan staat. Je eerste training is vandaag om 18:00: Hardlopen.", WeekMessageRules.takenLine(taken, monday, 7 * 60, nl))
        assertEquals("Je plan staat. Je eerste training is morgen om 19:30: Basketbal.", WeekMessageRules.takenLine(taken, monday, 19 * 60, nl))
        assertEquals("Je plan staat. Je eerste training is donderdag om 18:00: Krachttraining.", WeekMessageRules.takenLine(taken, "2027-01-12", 21 * 60 + 30, nl))
        assertEquals("Je plan staat.", WeekMessageRules.takenLine(taken.copy(days = emptyList()), monday, 7 * 60, nl))
        val done = taken.copy(days = taken.days.map { d -> d.copy(workouts = d.workouts.map { it.copy(status = ItemStatus.DONE) }) })
        assertEquals("Je plan staat.", WeekMessageRules.takenLine(done, monday, 7 * 60, nl))
        assertEquals("Your plan is set. Your first session is tomorrow at 18:00: Hardlopen.", WeekMessageRules.takenLine(taken, sunday, 18 * 60, Lang.EN))
    }

    @Test
    fun `meals and the sore-spot line come from the served days`() {
        assertEquals(2, WeekMessageRules.mealCount(meals))
        assertEquals(0, WeekMessageRules.mealCount(open))
        assertEquals("Met 2 maaltijden. Die zie je in Week.", WeekMessageRules.mealsLine(2, nl))
        assertEquals("Met 1 maaltijd. Die zie je in Week.", WeekMessageRules.mealsLine(1, nl))
        assertNull(WeekMessageRules.mealsLine(0, nl))
        assertTrue(WeekMessageRules.eased(openRules))
        assertFalse(WeekMessageRules.eased(open))
    }

    @Test
    fun `the coach speaks only for a plan of the model and the rules' plan carries the fallback line`() {
        assertEquals(open.draft?.focus, WeekMessageRules.coachText(open))
        assertNull(WeekMessageRules.coachText(openRules))
        assertTrue(WeekMessageRules.fromRules(openRules))
        assertNotNull(WeekMessageRules.eyebrow(open, open.message!!, sunday, nl).takeIf { it.startsWith("Van je coach · ") })
        val rules = WeekMessageRules.eyebrow(openRules, openRules.message!!, sunday, nl)
        assertEquals(false, rules.contains("coach"))
        assertTrue(rules.startsWith("Zondag "))
        assertTrue(WeekMessageRules.eyebrow(open, open.message!!, monday, nl).startsWith("Van je coach · zondag "))
        assertEquals("Weekvoorstel, 11 – 17${Char(0xA0)}januari", WeekMessageRules.title(open, nl))
    }

    @Test
    fun `EMPTY and FIXED and PAUSE say ik with the coach on and we without it for this week and next week`() {
        val coach = dev.opencoach.mobile.api.WeekCoach(available = true, enabled = true)
        val server = WeekMessageRules.served(none, fixed.copy(coach = coach), sunday)!!
        assertEquals("Komende week staan je 2 vaste trainingen. Ik zet er niets bij.", WeekMessageRules.plainText(server, sunday, nl))
        val one = WeekMessageRules.served(none, fixedOne.copy(coach = coach), sunday)!!
        assertEquals("Komende week staat je vaste training. Ik zet er niets bij.", WeekMessageRules.plainText(one, sunday, nl))
        val thisWeek = WeekMessageRules.served(fixed.copy(coach = coach), none, monday)!!
        assertEquals("Deze week staan je 2 vaste trainingen. Ik zet er niets bij.", WeekMessageRules.plainText(thisWeek, monday, nl))
        assertEquals("Komende week staan je 2 vaste trainingen. We zetten er niets bij.", WeekMessageRules.plainText(WeekMessageRules.served(none, fixed, sunday)!!, sunday, nl))
        assertEquals("Next week has your 2 fixed sessions. We are not adding anything.", WeekMessageRules.plainText(WeekMessageRules.served(none, fixed, sunday)!!, sunday, Lang.EN))
        assertEquals("We weten nog niet wanneer je traint. Kies je vaste dagen, dan staan ze in je week.", WeekMessageRules.plainText(WeekMessageRules.served(none, empty.copy(coach = empty.coach.copy(enabled = false)), sunday)!!, sunday, nl))
        assertEquals("Ik stuur even geen weekvoorstel.", WeekMessageRules.plainText(WeekMessageRules.served(pause, none, monday)!!, monday, nl))
    }

    @Test
    fun `the fold ladder stays at its first step while a message stands and the take button is the lighter one while the verdict is pending`() {
        assertEquals(0, WeekMessageRules.foldStep(2, messageStands = true))
        assertEquals(2, WeekMessageRules.foldStep(2, messageStands = false))
        assertTrue(WeekMessageRules.takeIsSecondary(verdictPending = true))
        assertFalse(WeekMessageRules.takeIsSecondary(verdictPending = false))
    }

    // ---- the flow, section 8.3 ----

    /**
     * One server with a route per week (this week's request and the request of week [nextId]); the weeks' clock is [nowMs], one day being 86 400 000 ms.
     * [nextId] follows [today]: on Sunday 2027-01-10 next week is 2027-W02, on Monday 2027-01-11 it is 2027-W03.
     */
    private class Rig(val scope: TestScope, var thisWeek: WeekResponse, var nextWeek: WeekResponse, var today: String) {
        var nowMs = 1_800_000_000_000L
        val server = PlanServer { _, _, _, _ -> Answer() }
        val plan = PlanStore(scope, server.api(scope), today = { today }, language = { "nl" }, nowMs = { nowMs }, dayOf = { it.floorDiv(86_400_000L) })
        val flow = WeekMessageFlow(scope, plan, { null })
        var post: (String) -> Answer = { Answer(404, problem("NOT_IN_TEST")) }
        /** When set, a week read answers with this status instead (`this` / `next` by the week asked for). */
        var thisFails: Int? = null
        var nextFails: Int? = null
        val posts get() = server.seen.filter { it.method != "GET" }.map { it.toString() + (it.body?.let { b -> " $b" } ?: "") }

        init {
            server.handler = { method, path, query, body ->
                val asksNext = query.contains("week=")
                when {
                    method == "GET" && path == "/api/week" && asksNext -> nextFails?.let { Answer(it, problem("BOOM")) } ?: Answer(body = nextWeek.encode())
                    method == "GET" && path == "/api/week" -> thisFails?.let { Answer(it, problem("BOOM")) } ?: Answer(body = thisWeek.encode())
                    else -> post("$method $path${body?.let { " $it" } ?: ""}")
                }
            }
        }

        fun served() = WeekMessageRules.served((plan.thisWeek.state.value as? LoadState.Data)?.value, (plan.nextWeek.state.value as? LoadState.Data)?.value, today)
        fun gets() = server.seen.count { it.method == "GET" }
        /** The device went on by [ms] (the weeks' data ages; a day is 86 400 000). */
        fun age(ms: Long) { nowMs += ms }
    }

    private fun TestScope.sundayRig(next: WeekResponse = open): Rig {
        val thisWeek = none.copy(week = "2027-W01", from = "2027-01-04", to = "2027-01-10")
        val rig = Rig(this, thisWeek, next, sunday)
        rig.plan.reload()
        advanceUntilIdle()
        rig.flow.frontRead(hard = false)
        advanceUntilIdle()
        return rig
    }

    private fun Rig.stand() = flow.stand.value

    @Test
    fun `a message is put in at the opening read at the top of the page`() = runTest {
        val rig = sundayRig()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
        assertEquals(MessagePlace.SUNDAY, rig.stand()?.served?.place)
    }

    @Test
    fun `a message that arrives while the page is scrolled waits for the next front read`() = runTest {
        val rig = Rig(this, none.copy(week = "2027-W01"), open, sunday)
        rig.plan.reload(); advanceUntilIdle()
        rig.flow.atTop = false
        rig.flow.frontRead(hard = false); advanceUntilIdle()
        assertNull(rig.stand())
        // the person scrolls up: nothing came in by itself, the read that could put it in was the opening one
        rig.flow.atTop = true
        rig.flow.changed()
        assertNull(rig.stand())
        rig.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
    }

    @Test
    fun `Neem dit plan stores the answer as the week it names and shows the taken line with its undo`() = runTest {
        val rig = sundayRig()
        rig.post = { call -> if (call.startsWith("POST /api/week/plans/412/accept")) Answer(body = taken.encode()) else Answer(404, problem("X")) }
        rig.flow.accept(); advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face)
        assertEquals(MessageFocus.LINE, rig.stand()?.focus)
        // on Sunday the answer is next week's: it fills next week, not this one
        assertEquals("2027-W02", (rig.plan.nextWeek.state.value as LoadState.Data).value.week)
        assertEquals("2027-W01", (rig.plan.thisWeek.state.value as LoadState.Data).value.week)
        assertEquals(WeekView.ACCEPTED, (rig.plan.nextWeek.state.value as LoadState.Data).value.view)
    }

    @Test
    fun `a double tap on Neem dit plan is one call`() = runTest {
        val rig = sundayRig()
        rig.server.latency = { if (it.endsWith("/accept")) 500 else 0 }
        rig.post = { Answer(body = taken.encode()) }
        rig.flow.accept(); rig.flow.accept(); rig.flow.skip(); advanceUntilIdle()
        assertEquals(1, rig.posts.count { it.startsWith("POST /api/week/plans/412/accept") })
        assertEquals(0, rig.posts.count { it.contains("/skip") })
    }

    @Test
    fun `Niet deze week shows the skipped line at once and then reads both weeks and a failed read leaves the line`() = runTest {
        val rig = sundayRig()
        rig.post = { Answer(204, "") }
        rig.flow.skip(); advanceUntilIdle()
        assertEquals(MessageFace.SKIPPED, rig.stand()?.face)
        assertTrue(rig.server.seen.count { it.method == "GET" } >= 4, "both weeks were read again")
        // a read that fails afterwards leaves the line
        rig.server.handler = { _, _, _, _ -> Answer(500, problem("BOOM")) }
        rig.plan.readWeeks(); advanceUntilIdle()
        assertEquals(MessageFace.SKIPPED, rig.stand()?.face)
        assertTrue(rig.plan.nextWeek.state.value is LoadState.Data)
    }

    @Test
    fun `a network error keeps the card and Opnieuw repeats the same call`() = runTest {
        val rig = sundayRig()
        rig.post = { Answer(500, problem("BOOM")) }
        rig.flow.skip(); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
        assertEquals(MessageAsk.SKIP to true, rig.stand()?.call?.let { it.ask to it.failed })
        rig.post = { Answer(204, "") }
        rig.flow.retry(); advanceUntilIdle()
        assertEquals(MessageFace.SKIPPED, rig.stand()?.face)
        assertEquals(2, rig.posts.count { it.contains("/skip") })
    }

    @Test
    fun `409 NOT_A_DRAFT and 404 read both weeks and show what is true without an error line`() = runTest {
        val rig = sundayRig()
        rig.post = { Answer(409, problem("NOT_A_DRAFT")) }
        rig.nextWeek = taken
        rig.flow.accept(); advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face)
        assertNull(rig.stand()?.call)
        val rig2 = sundayRig()
        rig2.post = { Answer(404, problem("PLAN_NOT_FOUND")) }
        rig2.nextWeek = none
        rig2.flow.skip(); advanceUntilIdle()
        assertNull(rig2.stand())
    }

    @Test
    fun `Toch niet sends the answer the tapped line shows and the card that comes back stays though the next read has no message`() = runTest {
        val rig = sundayRig()
        rig.post = { call -> if (call.contains("/accept")) Answer(body = taken.encode()) else Answer(body = open.encode()) }
        rig.flow.accept(); advanceUntilIdle()
        rig.flow.undo(); advanceUntilIdle()
        assertEquals("POST /api/week/plans/412/reopen {\"answer\":\"TAKEN\"}", rig.posts.last())
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
        assertEquals(MessageFocus.ACCEPT, rig.stand()?.focus)
        // the next read has no message: the card stays (the person's own undo)
        rig.nextWeek = none
        rig.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
    }

    @Test
    fun `Toch bekijken sends SKIPPED and the focus goes back to the button tapped first`() = runTest {
        val rig = sundayRig()
        rig.post = { call -> if (call.contains("/skip")) Answer(204, "") else Answer(body = open.encode()) }
        rig.flow.skip(); advanceUntilIdle()
        rig.flow.undo(); advanceUntilIdle()
        assertEquals("POST /api/week/plans/412/reopen {\"answer\":\"SKIPPED\"}", rig.posts.last())
        assertEquals(MessageFocus.SKIP, rig.stand()?.focus)
    }

    @Test
    fun `409 UNDO_OVER and PLAN_IN_USE and DRAFT_EXISTS keep the line say it cannot be undone and take the undo away`() = runTest {
        for (code in listOf("UNDO_OVER", "PLAN_IN_USE", "DRAFT_EXISTS")) {
            val rig = sundayRig()
            rig.post = { call -> if (call.contains("/accept")) Answer(body = taken.encode()) else Answer(409, problem(code)) }
            rig.flow.accept(); advanceUntilIdle()
            rig.flow.undo(); advanceUntilIdle()
            assertEquals(MessageFace.TAKEN, rig.stand()?.face, code)
            assertTrue(rig.stand()?.undoOver == true, code)
            assertNull(rig.stand()?.call, code)
        }
    }

    @Test
    fun `an undo whose plan was answered elsewhere with 409 NOT_A_DRAFT reads both weeks`() = runTest {
        val rig = sundayRig()
        rig.post = { call -> if (call.contains("/accept")) Answer(body = taken.encode()) else Answer(409, problem("NOT_A_DRAFT")) }
        rig.flow.accept(); advanceUntilIdle()
        rig.nextWeek = skipped
        rig.flow.undo(); advanceUntilIdle()
        assertEquals(MessageFace.SKIPPED, rig.stand()?.face)
    }

    @Test
    fun `a failed call gives way to a re-read that shows another state`() = runTest {
        val rig = sundayRig()
        rig.post = { Answer(500, problem("BOOM")) }
        rig.flow.accept(); advanceUntilIdle()
        assertTrue(rig.stand()?.call?.failed == true)
        rig.nextWeek = taken
        rig.flow.atTop = false
        rig.plan.reloadWeeksKeeping(); advanceUntilIdle()
        rig.flow.changed()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face)
        assertNull(rig.stand()?.call)
    }

    @Test
    fun `a re-read of another state changes an open card only at the top of the page and a taken line never`() = runTest {
        val rig = sundayRig()
        rig.nextWeek = skipped
        rig.flow.atTop = false
        rig.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
        // that front read is over: the next one at the top takes it
        rig.flow.atTop = true
        rig.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.SKIPPED, rig.stand()?.face)
        // an own answer stays against a read with no message
        val rig2 = sundayRig()
        rig2.post = { Answer(body = taken.encode()) }
        rig2.flow.accept(); advanceUntilIdle()
        rig2.nextWeek = none
        rig2.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, rig2.stand()?.face)
    }

    @Test
    fun `a re-read with no message takes an open card away at the top of the page and a failed re-read leaves it`() = runTest {
        val rig = sundayRig()
        rig.server.handler = { _, _, _, _ -> Answer(500, problem("BOOM")) }
        rig.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
        assertTrue(rig.plan.nextWeek.state.value is LoadState.Data)
        val rig2 = sundayRig()
        rig2.nextWeek = none
        rig2.flow.frontRead(hard = true); advanceUntilIdle()
        assertNull(rig2.stand())
    }

    @Test
    fun `a new local day starts over and a tap made on the new day keeps its result and a running call finishes first`() = runTest {
        val rig = sundayRig()
        rig.post = { Answer(body = taken.encode()) }
        rig.flow.accept(); advanceUntilIdle()
        rig.today = monday
        rig.age(86_400_000L)
        rig.nextWeek = none
        rig.flow.comingToFront()
        assertNull(rig.stand())
        val rig2 = sundayRig()
        rig2.today = monday
        rig2.post = { Answer(body = taken.encode()) }
        rig2.flow.accept(); advanceUntilIdle()   // the tap is made on Monday, on the page that was open over midnight
        rig2.flow.comingToFront(); advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, rig2.stand()?.face)
        val rig3 = sundayRig()
        rig3.server.latency = { if (it.endsWith("/accept")) 500 else 0 }
        rig3.post = { Answer(body = taken.encode()) }
        rig3.flow.accept()
        rig3.today = monday
        rig3.flow.comingToFront()
        assertTrue(rig3.stand()?.running == true)
    }

    @Test
    fun `a read that lands after Neem dit plan does not take the taken line away`() = runTest {
        val rig = sundayRig()
        rig.server.latency = { if (it.endsWith("/accept")) 300 else if (it == "/api/week") 600 else 0 }
        rig.post = { Answer(body = taken.encode()) }
        rig.flow.accept()
        // a read of the open proposal is on its way (it started first and lands last) while the answer comes in
        rig.flow.frontRead(hard = true)
        advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face)
        rig.flow.changed()
        assertEquals(MessageFace.TAKEN, rig.stand()?.face)
        assertEquals(MessageFace.TAKEN, rig.served()?.face, "the weeks hold the taken week, the older read was replaced")
    }

    // ---- fix round 1: the one front read (findings 1 to 4 and 7), the weeks answering in turns, the focus ----

    private fun TestScope.mondayRig(thisWeek: WeekResponse = mondayWeek, nextWeek: WeekResponse = none.copy(week = "2027-W03", from = "2027-01-18", to = "2027-01-24")): Rig {
        val rig = Rig(this, thisWeek, nextWeek, monday)
        rig.plan.reload()
        advanceUntilIdle()
        rig.flow.frontRead(hard = false)
        advanceUntilIdle()
        return rig
    }

    @Test
    fun `the pull and the refresh bring a message in that the opening read did not have`() = runTest {
        val rig = sundayRig(none)
        assertNull(rig.stand(), "the opening read had no message")
        rig.nextWeek = open
        rig.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
    }

    @Test
    fun `kept data that shows a card does not use up the read that lands a newer state`() = runTest {
        // the plan was taken on the web; the page that stands (tab return, pull) shows the kept card at once and the read replaces it
        val hard = sundayRig()
        hard.nextWeek = taken
        val b = WeekMessageFlow(this, hard.plan, { null })
        b.frontRead(hard = true)
        assertEquals(MessageFace.OPEN, b.stand.value?.face, "kept data at once, the front read is still open")
        advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, b.stand.value?.face)
        // data older than 30 s is not shown at once, the read decides
        val soft = sundayRig()
        soft.nextWeek = taken
        soft.age(60_000)
        val c = WeekMessageFlow(this, soft.plan, { null })
        c.frontRead(hard = false)
        assertNull(c.stand.value, "stale data is not offered")
        advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, c.stand.value?.face)
        // the same with no message: the card goes at the end of the read
        val gone = sundayRig()
        gone.nextWeek = none
        val d = WeekMessageFlow(this, gone.plan, { null })
        d.frontRead(hard = true)
        assertEquals(MessageFace.OPEN, d.stand.value?.face)
        advanceUntilIdle()
        assertNull(d.stand.value)
    }

    @Test
    fun `an answer given in Week reaches the card at the top of the page`() = runTest {
        // (a) Bekijk in Week, take it there, back: the card shows the taken line, not both buttons
        val a = sundayRig()
        a.plan.apply(taken); a.flow.changed()
        assertEquals(MessageFace.TAKEN, a.stand()?.face)
        assertEquals(false, a.stand()?.own, "the server's state, not the person's tap here")
        // (b) taken here, then "Gooi weg" there brings another state: it wins over the line
        val b = sundayRig()
        b.post = { Answer(body = taken.encode()) }
        b.flow.accept(); advanceUntilIdle()
        b.plan.apply(skipped); b.flow.changed()
        assertEquals(MessageFace.SKIPPED, b.stand()?.face)
        // (c) undone here (the card is the person's own), taken there
        val c = sundayRig()
        c.post = { call -> if (call.contains("/accept")) Answer(body = taken.encode()) else Answer(body = open.encode()) }
        c.flow.accept(); advanceUntilIdle()
        c.flow.undo(); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, c.stand()?.face)
        c.plan.apply(taken); c.flow.changed()
        assertEquals(MessageFace.TAKEN, c.stand()?.face)
        // not at the top: it waits for the top
        val d = sundayRig()
        d.flow.atTop = false
        d.plan.apply(taken); d.flow.changed()
        assertEquals(MessageFace.OPEN, d.stand()?.face)
        d.flow.atTop = true; d.flow.changed()
        assertEquals(MessageFace.TAKEN, d.stand()?.face)
    }

    @Test
    fun `no message and an older state leave the person's own line while a call runs nothing changes`() = runTest {
        // null leaves the line and the undone card
        val a = sundayRig()
        a.post = { Answer(body = taken.encode()) }
        a.flow.accept(); advanceUntilIdle()
        a.plan.apply(none); a.flow.changed()
        assertEquals(MessageFace.TAKEN, a.stand()?.face)
        // after a skip whose re-read fails, the old OPEN that is kept does not come back
        val b = sundayRig()
        b.post = { Answer(204, "") }
        b.thisFails = 500; b.nextFails = 500
        b.flow.skip(); advanceUntilIdle()
        b.flow.changed()
        assertEquals(MessageFace.SKIPPED, b.stand()?.face)
        // while a call runs a newer state waits: the answer of the call is what stands
        val c = sundayRig()
        c.server.latency = { if (it.endsWith("/accept")) 500 else 0 }
        c.post = { Answer(body = taken.encode()) }
        c.flow.accept()
        c.plan.apply(skipped); c.flow.changed()
        assertEquals(MessageFace.OPEN, c.stand()?.face)
        assertTrue(c.stand()?.running == true)
        advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, c.stand()?.face, "the answer of the call, newer than the state that came in while it ran")
    }

    @Test
    fun `a front within 30 seconds reads nothing and the reads of a check-in never put a card in`() = runTest {
        val rig = mondayRig(thisWeek = none, nextWeek = none.copy(week = "2027-W03"))
        assertNull(rig.stand())
        val before = rig.gets()
        rig.flow.comingToFront(); advanceUntilIdle()
        assertEquals(before, rig.gets(), "fresh data: no read")
        // the check-in's own reads (+3 s and +15 s) bring a message in this week: it is not put in
        rig.thisWeek = mondayWeek
        rig.plan.readAfterCheckin(); advanceUntilIdle()
        assertNull(rig.stand())
        assertEquals(MessageFace.OPEN, rig.served()?.face, "the message is there, only the front read may put it in")
        // the next front read does
        rig.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
    }

    @Test
    fun `one week that does not answer says nothing and the other week's message counts in both directions`() = runTest {
        val sundayNextFine = Rig(this, none.copy(week = "2027-W01", from = "2027-01-04", to = "2027-01-10"), open, sunday)
        sundayNextFine.thisFails = 500
        sundayNextFine.flow.frontRead(hard = false); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, sundayNextFine.stand()?.face, "this week failed, next week's message puts the card in")
        val mondayThisFine = Rig(this, mondayWeek, none.copy(week = "2027-W03"), monday)
        mondayThisFine.nextFails = 500
        mondayThisFine.flow.frontRead(hard = false); advanceUntilIdle()
        assertEquals(MessagePlace.MONDAY, mondayThisFine.stand()?.served?.place, "next week failed, this week's message puts the card in")
        // a card that stands: the week that answered says no message, the other failed: nothing goes
        val standing = sundayRig()
        standing.nextWeek = none
        standing.thisFails = 500
        standing.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, standing.stand()?.face)
        // a card that stands, both answered with no message: it goes
        standing.thisFails = null
        standing.flow.frontRead(hard = true); advanceUntilIdle()
        assertNull(standing.stand())
    }

    @Test
    fun `a set that cancels one of the two reads still ends the front read`() = runTest {
        val rig = Rig(this, none.copy(week = "2027-W01", from = "2027-01-04", to = "2027-01-10"), open, sunday)
        rig.server.latency = { if (it == "/api/week") 500 else 0 }
        rig.flow.frontRead(hard = false)
        rig.plan.apply(open)   // Week (or a write) sets next week while its read is on the way
        advanceUntilIdle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
    }

    @Test
    fun `a card that stands does not move at midnight in front and a new visit starts only when the app comes to the front`() = runTest {
        val a = sundayRig()
        a.server.latency = { if (it.endsWith("/accept")) 500 else 0 }
        a.post = { Answer(body = taken.encode()) }
        a.flow.accept()
        a.today = monday; a.age(86_400_000L)   // the tap was made at 23:59, the answer lands after midnight
        advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, a.stand()?.face, "a tap made before midnight keeps its line")
        a.plan.thisWeek.reload(); advanceUntilIdle()
        a.flow.changed()
        assertEquals(MessageFace.TAKEN, a.stand()?.face, "reads and the page's changes never move it")
        // a visit that stood before midnight: coming to the front on the next day starts a new visit (what stood goes)
        val n = sundayRig()
        n.post = { Answer(body = taken.encode()) }
        n.flow.accept(); advanceUntilIdle()
        n.today = monday; n.age(86_400_000L)
        n.flow.comingToFront()
        assertNull(n.stand(), "coming to the front on the next day starts a new visit")
        // scrolled: the new visit starts wherever the page is
        val b = sundayRig()
        b.flow.atTop = false
        b.today = monday; b.age(86_400_000L)
        b.flow.changed()
        assertEquals(MessageFace.OPEN, b.stand()?.face)
        b.flow.comingToFront()
        assertNull(b.stand())
    }

    @Test
    fun `a failed read that is no answer never takes a card away and an answer of no message from both weeks takes a failed one`() = runTest {
        val rig = sundayRig()
        rig.post = { Answer(500, problem("BOOM")) }
        rig.flow.accept(); advanceUntilIdle()
        assertTrue(rig.stand()?.call?.failed == true)
        rig.thisFails = 500; rig.nextFails = 500
        rig.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, rig.stand()?.face)
        assertTrue(rig.stand()?.call?.failed == true, "Niet opgeslagen stays with its Opnieuw")
        rig.thisFails = null; rig.nextFails = null; rig.nextWeek = none
        rig.flow.frontRead(hard = true); advanceUntilIdle()
        assertNull(rig.stand())
        // the taken line without a failed call stays for the visit when the week lands with no message (ADR 8.3, column TAKEN)
        val b = sundayRig()
        b.post = { Answer(body = taken.encode()) }
        b.flow.accept(); advanceUntilIdle()
        b.nextWeek = none
        b.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, b.stand()?.face)
        // with a failed undo under it a failed read is no answer either (what "no message" from both weeks does there: WeekMessageNewerTest t18)
        val c = sundayRig()
        c.post = { call -> if (call.contains("/accept")) Answer(body = taken.encode()) else Answer(500, problem("BOOM")) }
        c.flow.accept(); advanceUntilIdle()
        c.flow.undo(); advanceUntilIdle()
        c.nextWeek = taken   // the server holds the taken plan, as the accept made it
        c.thisFails = 500
        c.flow.frontRead(hard = true); advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, c.stand()?.face, "one week failed: no answer of no message")
    }

    @Test
    fun `Opnieuw gives the focus to the control it repeats and a truth that is a line focuses the line`() = runTest {
        val rig = sundayRig()
        rig.post = { Answer(500, problem("BOOM")) }
        rig.flow.skip(); advanceUntilIdle()
        val n = rig.stand()?.focusN ?: -1
        rig.post = { Answer(204, "") }
        rig.flow.retry()
        assertEquals(MessageFocus.SKIP, rig.stand()?.focus)
        assertEquals(n + 1, rig.stand()?.focusN, "a new number, so the screen asks for the focus again")
        advanceUntilIdle()
        assertEquals(MessageFocus.LINE, rig.stand()?.focus)
        // 409 whose truth is a line: the line takes the focus
        val t = sundayRig()
        t.post = { Answer(409, problem("NOT_A_DRAFT")) }
        t.nextWeek = taken
        t.flow.accept(); advanceUntilIdle()
        assertEquals(MessageFace.TAKEN, t.stand()?.face)
        assertEquals(MessageFocus.LINE, t.stand()?.focus)
        assertTrue((t.stand()?.focusN ?: 0) > 0)
        // 409 whose truth is an open proposal again: the button tapped first
        val o = sundayRig()
        o.post = { Answer(404, problem("PLAN_NOT_FOUND")) }
        o.flow.skip(); advanceUntilIdle()
        assertEquals(MessageFace.OPEN, o.stand()?.face)
        assertEquals(MessageFocus.SKIP, o.stand()?.focus)
    }

    @Test
    fun `Bekijk in Week sends looked only for an open proposal`() = runTest {
        val rig = sundayRig()
        rig.post = { Answer(204, "") }
        rig.flow.looked(); advanceUntilIdle()
        assertEquals(listOf("PUT /api/week/plans/412/looked"), rig.posts)
        val rig2 = sundayRig(empty)
        rig2.flow.looked(); advanceUntilIdle()
        assertEquals(emptyList(), rig2.posts)
    }

    @Test
    fun `Nooit meer sturen and Weer sturen without a functions answer fail with Opnieuw instead of saving`() = runTest {
        val rig = sundayRig(skipped)
        rig.flow.stop(); advanceUntilIdle()
        assertEquals(MessageAsk.STOP to true, rig.stand()?.call?.let { it.ask to it.failed })
        assertEquals(emptyList(), rig.posts)
    }
}
