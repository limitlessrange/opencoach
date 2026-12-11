package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.ItemStatus
import dev.garmincoach.mobile.api.PlanIntensity
import dev.garmincoach.mobile.api.PlanSource
import dev.garmincoach.mobile.api.PlannedWorkout
import dev.garmincoach.mobile.api.Proposal
import dev.garmincoach.mobile.api.ProposalChange
import dev.garmincoach.mobile.api.ProposalStatus
import dev.garmincoach.mobile.api.ProposalTrigger
import dev.garmincoach.mobile.api.ProposalWorkout
import dev.garmincoach.mobile.api.WeekResponse
import dev.garmincoach.mobile.api.WeekView
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.MoveOutcome
import dev.garmincoach.mobile.state.PlanStore
import dev.garmincoach.mobile.text.PlanText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * B11 (ADR 0021 R44, D85): "Verplaats naar…" on a planned session. The fixture week 2026-W49 has its Tuesday (2026-12-01) as today;
 * item 82 is Wednesday 07:00 (NORMAL), item 81 is today 19:30 with an OPEN coach proposal, item 80 is done.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MoveItemTest {
    private val accepted = week()
    private val today = "2026-12-01"
    private val NB = Char(0xA0)
    private fun day(date: String) = accepted.days.first { it.date == date }
    private fun item(id: Long): PlannedWorkout = accepted.days.flatMap { it.workouts }.first { it.id == id }
    private fun movable(w: WeekResponse, id: Long, now: Int = 12 * 60, lang: Lang = Lang.NL): Boolean {
        val d = w.days.first { day -> day.workouts.any { it.id == id } }
        return PlanText.movable(w, d, d.workouts.first { it.id == id }, today, now, lang)
    }

    @Test
    fun `the action shows only for a movable row`() {
        assertTrue(movable(accepted, 82))
        assertTrue(movable(accepted, 84))
        assertFalse(movable(accepted, 80), "a done session")
        assertFalse(movable(accepted, 81), "a session with an open proposal")
        assertFalse(movable(accepted, 81, now = 8 * 60), "an open proposal even before the start")
        // MOVED may move again; SKIPPED, DONE and REST may not.
        fun with(id: Long, f: (PlannedWorkout) -> PlannedWorkout) = accepted.copy(days = accepted.days.map { d -> d.copy(workouts = d.workouts.map { if (it.id == id) f(it) else it }) })
        assertTrue(movable(with(82) { it.copy(status = ItemStatus.MOVED) }, 82))
        assertFalse(movable(with(82) { it.copy(status = ItemStatus.SKIPPED) }, 82))
        assertFalse(movable(with(82) { it.copy(intensity = PlanIntensity.REST) }, 82))
        assertFalse(movable(with(82) { it.copy(occurrenceId = "fx:2026-12-02:07:00") }, 82))
        assertFalse(movable(with(82) { it.copy(id = -5) }, -5), "an occurrence item has a negative id")
        assertFalse(movable(accepted.copy(view = WeekView.DRAFT), 82), "only the accepted plan")
        // A session of today that has started cannot move; before its start it can.
        val tonight = with(81) { it.copy(fixed = false) }.copy(proposals = emptyList())
        assertTrue(movable(tonight, 81, now = 18 * 60))
        assertFalse(movable(tonight, 81, now = 19 * 60 + 30), "the start is not ahead")
        assertFalse(movable(tonight, 81, now = 20 * 60))
    }

    @Test
    fun `a fixed session has no Verplaats naar`() {
        val fixed = accepted.copy(days = accepted.days.map { d -> d.copy(workouts = d.workouts.map { if (it.id == 82L) it.copy(fixed = true) else it }) })
        assertFalse(movable(fixed, 82), "a fixed session does not move (R44.10.1)")
        assertTrue(movable(fixed, 84), "another session of the week still does")
    }

    @Test
    fun `the day list has no own day today only before the start and nothing past the plan week`() {
        val wed = item(82)
        val labels = { now: Int -> PlanText.moveTargets(accepted.days, "2026-12-02", wed.start, today, now, Lang.NL).map { it.label } }
        // Noon: today's 07:00 is over, so Wednesday's session can go to Thursday to Sunday; its own day is absent.
        // R3: a row is a label and starts with a capital; the day and month never split.
        assertEquals(listOf("Do 3${NB}dec", "Vr 4${NB}dec", "Za 5${NB}dec", "Zo 6${NB}dec"), labels(12 * 60))
        // Before 07:00 today is on the list, worded "Vandaag", and Wednesday (the next day is "Morgen" only for the item's own day) stays out.
        assertEquals(listOf("Vandaag", "Do 3${NB}dec", "Vr 4${NB}dec", "Za 5${NB}dec", "Zo 6${NB}dec"), labels(6 * 60))
        // Tomorrow is "Morgen"; days before today are never offered.
        val fromThursday = PlanText.moveTargets(accepted.days, "2026-12-03", "18:00", "2026-12-02", 12 * 60, Lang.NL)
        assertEquals(listOf("Vandaag", "Vr 4${NB}dec", "Za 5${NB}dec", "Zo 6${NB}dec"), fromThursday.map { it.label })
        // A relative row also shows its date after it, lower case ("Vandaag · wo 2 dec", the web's moveRow); a dated row has no sub.
        assertEquals(listOf("wo 2${NB}dec", null, null, null), fromThursday.map { it.sub })
        assertEquals("Vandaag · wo 2${NB}dec", fromThursday.first().spoken)
        val morgen = PlanText.moveTargets(accepted.days, "2026-12-03", "18:00", "2026-12-01", 12 * 60, Lang.NL).first { it.label == "Morgen" }
        assertEquals("Morgen · wo 2${NB}dec", morgen.spoken)
        assertEquals(listOf("2026-12-02", "2026-12-04", "2026-12-05", "2026-12-06"), fromThursday.map { it.date })
        val fromSaturday = PlanText.moveTargets(accepted.days, "2026-12-05", "08:00", "2026-12-04", 12 * 60, Lang.NL).map { it.label }
        assertEquals(listOf("Zo 6${NB}dec"), fromSaturday)
        val tomorrow = PlanText.moveTargets(accepted.days, "2026-12-06", "10:00", "2026-12-05", 9 * 60, Lang.NL)
        assertEquals("Vandaag", tomorrow.first().label)
        assertEquals(listOf("Do 3 dec", "Vr 4 dec", "Za 5 dec", "Zo 6 dec").size, PlanText.moveTargets(accepted.days, "2026-12-02", wed.start, today, 12 * 60, Lang.EN).size)
        assertEquals("Thu 3${NB}Dec", PlanText.moveTargets(accepted.days, "2026-12-02", wed.start, today, 12 * 60, Lang.EN).first().label)
        // The last day of the week has nowhere to go but back: a row on Sunday with today = Sunday has no target.
        assertTrue(PlanText.moveTargets(accepted.days, "2026-12-06", "17:00", "2026-12-06", 12 * 60, Lang.NL).isEmpty())
    }

    private fun userCard(): Proposal {
        val w = item(82)
        return Proposal(
            id = 9, workoutId = 82, trigger = ProposalTrigger.USER, status = ProposalStatus.OPEN, source = PlanSource.FALLBACK,
            change = ProposalChange(date = "2026-12-03"), why = "",
            workout = ProposalWorkout("2026-12-02", w.start, w.kind, w.title, w.intensity, w.minutes),
        )
    }

    @Test
    fun `a USER proposal reads as Verplaatsen with the new day and the old day and no reason`() {
        val p = userCard()
        val v = PlanText.proposal(p, p.workout, showDay = false, today = today, lang = Lang.NL)
        assertEquals("Verplaatsen?", v.title)
        // R3: a data line, lower case ("do 3 dec 07:00 …"); the web's moveDay.
        assertTrue(v.newLine.startsWith("do 3${NB}dec 07:00"), v.newLine)
        assertEquals("in plaats van morgen", v.instead)
        assertNull(v.why)
        assertNull(PlanText.proposalWhy(p, Lang.NL))
        val en = PlanText.proposal(p, p.workout, showDay = false, today = today, lang = Lang.EN)
        assertEquals("Move it?", en.title)
        assertEquals("instead of tomorrow", en.instead)
        // A day further out reads as its short date.
        val later = p.copy(change = ProposalChange(date = "2026-12-05"), workout = p.workout?.copy(date = "2026-12-03"))
        assertEquals("in plaats van do 3${NB}dec", PlanText.proposal(later, later.workout, showDay = false, today = today, lang = Lang.NL).instead)
        // Mid-sentence every day is lower case in Dutch; an English weekday keeps its capital.
        val en2 = PlanText.proposal(later, later.workout, showDay = false, today = today, lang = Lang.EN).instead.orEmpty()
        assertTrue(en2.startsWith("instead of Thu "), en2)
        // Tomorrow and today use the relative words.
        val toTomorrow = p.copy(change = ProposalChange(date = "2026-12-02"), workout = p.workout?.copy(date = "2026-12-01"))
        val t = PlanText.proposal(toTomorrow, toTomorrow.workout, showDay = false, today = today, lang = Lang.NL)
        assertTrue(t.newLine.startsWith("Morgen 07:00"), t.newLine)
        assertEquals("in plaats van vandaag", t.instead)
    }

    @Test
    fun `an unknown trigger and a change without a date decode and the coach card keeps its title`() {
        val raw = """{"id":3,"workoutId":82,"trigger":"SOMETHING","status":"OPEN","source":"MODEL","change":{"minutes":45},"why":"Rustiger."}"""
        val p = ApiJson.decodeFromString(Proposal.serializer(), raw)
        assertEquals(ProposalTrigger.UNKNOWN, p.trigger)
        assertNull(p.change.date)
        val coach = ApiJson.decodeFromString(Proposal.serializer(), raw.replace("SOMETHING", "T3"))
        assertEquals("De coach stelt voor", PlanText.proposal(coach, coach.workout, false, today, Lang.NL).title)
        assertEquals("USER", ApiJson.decodeFromString(Proposal.serializer(), raw.replace("SOMETHING", "USER")).trigger.name)
    }

    private fun TestScope.store(server: PlanServer) = PlanStore(this, server.api(this), today = { today }, language = { "nl" }, minuteOfDay = { 12 * 60 })

    private fun PlanServer.serving(thisWeek: () -> WeekResponse = { accepted }) {
        handler = { method, path, _, _ ->
            when {
                method == "GET" && path == "/api/week" -> Answer(body = thisWeek().encode())
                method == "GET" && path == "/api/weight" -> Answer(body = Fixtures.planWeight)
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
    }

    private fun PlanStore.current(): WeekResponse = assertIs<LoadState.Data<WeekResponse>>(thisWeek.state.value).value

    @Test
    fun `a 200 posts the date replaces the week with the card and closes the list`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }.also { it.serving() }
        val moved = accepted.copy(proposals = accepted.proposals + userCard())
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST" && p == "/api/week/workouts/82/move") Answer(body = moved.encode()) else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        var closed = 0
        store.move(82, "2026-12-03") { closed++ }
        advanceUntilIdle()
        assertEquals("""{"date":"2026-12-03"}""", server.seen.single { it.method == "POST" }.body)
        assertEquals(1, closed)
        assertNull(store.moveError.value)
        assertEquals(ProposalTrigger.USER, store.current().proposals.last().trigger)
    }

    @Test
    fun `a 422 keeps the list open and says the day does not fit`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }.also { it.serving() }
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST") Answer(422, problem("MOVE_NOT_VALID")) else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        var closed = 0
        store.move(82, "2026-12-03") { closed++ }
        advanceUntilIdle()
        assertEquals(0, closed)
        assertEquals(82L to MoveOutcome.REFUSED, store.moveError.value)
        assertNull(store.action.error.value, "the page's Niet opgeslagen line stays silent")
        assertEquals("Dat past niet in je week. Kies een andere dag.", Lang.NL.plan["error.MOVE_NOT_VALID"])
        // The next pick starts clean.
        store.clearMoveError()
        assertNull(store.moveError.value)
    }

    @Test
    fun `a 409 PROPOSAL_OPEN closes the list and reads the week again`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }.also { it.serving() }
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST") Answer(409, problem("PROPOSAL_OPEN")) else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        val before = server.count("GET /api/week")
        var closed = 0
        store.move(82, "2026-12-03") { closed++ }
        advanceUntilIdle()
        assertEquals(1, closed)
        assertEquals(before + 1, server.count("GET /api/week"))
        assertNull(store.moveError.value)
        assertNull(store.action.error.value, "the page's Niet opgeslagen line stays silent")
    }

    @Test
    fun `a write that does not arrive keeps the list and says not saved`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }.also { it.serving() }
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST") Answer(500, problem("BOOM")) else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        var closed = 0
        store.move(82, "2026-12-03") { closed++ }
        advanceUntilIdle()
        assertEquals(0, closed)
        assertEquals(82L to MoveOutcome.FAILED, store.moveError.value)
        assertNull(store.action.error.value, "the page's Niet opgeslagen line stays silent")
    }
}
