package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.FallbackReason
import dev.garmincoach.mobile.api.ItemStatus
import dev.garmincoach.mobile.api.MealieSync
import dev.garmincoach.mobile.api.PlanSource
import dev.garmincoach.mobile.api.PlanStatus
import dev.garmincoach.mobile.api.WeekView
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.PlanStore
import dev.garmincoach.mobile.state.ProposalResult
import dev.garmincoach.mobile.state.WeekSlot
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.api.WeekResponse
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlanStoreTest {
    private val accepted = week()
    private val next = week().copy(week = "2026-W50", from = "2026-12-07", to = "2026-12-13").none()

    private fun TestScope.store(server: PlanServer, language: String = "nl") =
        PlanStore(this, server.api(this), today = { "2026-12-01" }, language = { language })

    private fun PlanServer.serving(thisWeek: () -> WeekResponse = { accepted }, nextWeek: () -> WeekResponse = { next }) {
        handler = { method, path, query, _ ->
            when {
                method == "GET" && path == "/api/week" && query.contains("2026-W50") -> Answer(body = nextWeek().encode())
                method == "GET" && path == "/api/week" -> Answer(body = thisWeek().encode())
                method == "GET" && path == "/api/weight" -> Answer(body = Fixtures.planWeight)
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
    }

    private fun PlanStore.current(slot: WeekSlot = WeekSlot.THIS): WeekResponse =
        assertIs<LoadState.Data<WeekResponse>>(loader(slot).state.value).value

    @Test
    fun `an accepted week loads with its proposal and the workouts of today`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }.also { it.serving() }
        val store = store(server)
        store.reload()
        advanceUntilIdle()
        val w = store.current()
        assertEquals(WeekView.ACCEPTED, w.view)
        assertEquals(7, w.days.size)
        assertEquals(1, w.proposals.size)
        assertEquals(1, w.acceptedToday.size)
        assertEquals(WeekView.NONE, store.current(WeekSlot.NEXT).view)
        assertEquals("GET /api/week", server.seen.first { it.query.contains("W50") }.toString())
    }

    @Test
    fun `the next week is asked for by the ISO week seven days after today`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }.also { it.serving() }
        val store = store(server)
        store.nextWeek.reload()
        advanceUntilIdle()
        assertEquals("week=2026-W50", server.seen.single().query)
        assertEquals("2026-W53", PlanText.nextWeekId("2026-12-26"))
        assertEquals("2027-W01", PlanText.nextWeekId("2027-01-01"))
    }

    @Test
    fun `making a draft sends the week id and the app language and then reads the week`() = runTest {
        var generating = false
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { if (generating) accepted.none().draft(PlanStatus.GENERATING) else accepted.none() })
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST" && p == "/api/week/draft") { generating = true; Answer(202, """{"planId":12}""") } else base(m, p, q, b) }
        val store = store(server, language = "en")
        store.thisWeek.reload()
        advanceUntilIdle()
        assertEquals(WeekView.NONE, store.current().view)
        store.makeDraft()
        advanceUntilIdle()
        val post = server.seen.single { it.method == "POST" }
        assertEquals("""{"week":"2026-W49","language":"en"}""", post.body)
        assertTrue(PlanText.generating(store.current()))
    }

    @Test
    fun `a 409 DRAFT_EXISTS reads the week again and shows the other draft`() = runTest {
        val existing = accepted.none().draft(PlanStatus.DRAFT)
        var served: WeekResponse = accepted.none()
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { served })
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST") { served = existing; Answer(409, problem("DRAFT_EXISTS")) } else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        store.makeDraft()
        advanceUntilIdle()
        assertEquals(PlanStatus.DRAFT, store.current().draft?.status)
        assertNull(store.draftError.value)
    }

    @Test
    fun `a 400 PAST_WEEK is kept as the draft error`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving()
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST") Answer(400, problem("PAST_WEEK")) else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        store.makeDraft()
        advanceUntilIdle()
        assertEquals("PAST_WEEK", store.draftError.value)
    }

    @Test
    fun `a generating draft is read every 3 s while the screen is visible and stops when it is done`() = runTest {
        var reads = 0
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { reads++; if (reads <= 3) accepted.none().draft(PlanStatus.GENERATING) else accepted.none().draft(PlanStatus.DRAFT) })
        val store = store(server)
        store.setVisible(true)
        store.thisWeek.reload()
        runCurrent()
        assertEquals(1, server.count("GET /api/week"))
        advanceTimeBy(2_900)
        assertEquals(1, server.count("GET /api/week"))
        advanceTimeBy(200)
        assertEquals(2, server.count("GET /api/week"))
        advanceTimeBy(3_000)
        assertEquals(3, server.count("GET /api/week"))
        advanceTimeBy(3_000)
        assertEquals(4, server.count("GET /api/week"))
        assertEquals(PlanStatus.DRAFT, store.current().draft?.status)
        advanceTimeBy(30_000)
        assertEquals(4, server.count("GET /api/week"), "no more reads once the draft is ready")
    }

    @Test
    fun `polling stops when the screen is hidden`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { accepted.none().draft(PlanStatus.GENERATING) })
        val store = store(server)
        store.setVisible(true)
        store.thisWeek.reload()
        runCurrent()
        advanceTimeBy(3_100)
        assertEquals(2, server.count("GET /api/week"))
        store.setVisible(false)
        advanceTimeBy(30_000)
        assertEquals(2, server.count("GET /api/week"), "hidden screen polls nothing")
        store.setVisible(true)
        advanceTimeBy(3_100)
        assertEquals(3, server.count("GET /api/week"), "polling resumes on return")
        store.setVisible(false)
        advanceUntilIdle()
    }

    @Test
    fun `a generating draft is not polled while the screen is not visible`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { accepted.none().draft(PlanStatus.GENERATING) })
        val store = store(server)
        store.thisWeek.reload()
        advanceTimeBy(20_000)
        assertEquals(1, server.count("GET /api/week"))
    }

    @Test
    fun `a failed draft does not poll and offers a new try`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { accepted.none().draft(PlanStatus.FAILED) })
        val store = store(server)
        store.setVisible(true)
        store.thisWeek.reload()
        advanceTimeBy(20_000)
        assertEquals(1, server.count("GET /api/week"))
        assertEquals(PlanStatus.FAILED, store.current().draft?.status)
        store.setVisible(false)
    }

    @Test
    fun `accepting a draft replaces the week with the answer and says the plan is set`() = runTest {
        val draft = accepted.draft(PlanStatus.DRAFT).copy(accepted = null)
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { draft })
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST" && p == "/api/week/plans/12/accept") Answer(body = accepted.encode()) else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        assertEquals(WeekView.DRAFT, store.current().view)
        store.accept(12)
        advanceUntilIdle()
        assertEquals(WeekView.ACCEPTED, store.current().view)
        assertTrue(store.justAccepted.value)
        assertEquals(1, server.count("POST /api/week/plans/12/accept"))
    }

    @Test
    fun `accepting something that is no longer a draft reads the week again`() = runTest {
        var served: WeekResponse = accepted.draft(PlanStatus.DRAFT)
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { served })
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST") { served = accepted; Answer(409, problem("NOT_A_DRAFT")) } else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        store.accept(12)
        advanceUntilIdle()
        assertEquals(WeekView.ACCEPTED, store.current().view)
        assertFalse(store.justAccepted.value)
    }

    @Test
    fun `discarding a draft posts discard and reads both weeks`() = runTest {
        var served: WeekResponse = accepted.draft(PlanStatus.DRAFT)
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { served })
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST" && p.endsWith("/discard")) { served = accepted; Answer(204) } else base(m, p, q, b) }
        val store = store(server)
        store.reload()
        advanceUntilIdle()
        val before = server.count("GET /api/week")
        store.discard(12)
        advanceUntilIdle()
        assertEquals(1, server.count("POST /api/week/plans/12/discard"))
        assertEquals(before + 2, server.count("GET /api/week"))
        assertEquals(WeekView.ACCEPTED, store.current().view)
    }

    @Test
    fun `a failed mealie sync is retried with a post and the week is read again`() = runTest {
        var sync = MealieSync.FAILED
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { accepted.accepted(sync) })
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST" && p == "/api/week/plans/11/mealie-sync") { sync = MealieSync.PENDING; Answer(202, "") } else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        assertEquals(MealieSync.FAILED, store.current().accepted?.mealieSync)
        assertEquals("Je maaltijden staan niet in Mealie.", PlanText.mealieLine(store.current(), dev.garmincoach.mobile.i18n.Lang.NL))
        store.retryMealie(11)
        advanceUntilIdle()
        assertEquals(1, server.count("POST /api/week/plans/11/mealie-sync"))
        assertEquals(MealieSync.PENDING, store.current().accepted?.mealieSync)
        assertEquals("Je maaltijden gaan naar Mealie…", PlanText.mealieLine(store.current(), dev.garmincoach.mobile.i18n.Lang.NL))
    }

    @Test
    fun `a 409 NOT_ACCEPTED on the mealie retry still reads the week`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving()
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST") Answer(409, problem("NOT_ACCEPTED")) else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        val before = server.count("GET /api/week")
        store.retryMealie(11)
        advanceUntilIdle()
        assertEquals(before + 1, server.count("GET /api/week"))
    }

    @Test
    fun `a status tap patches the workout and reads the week and a failure marks the workout`() = runTest {
        var fail = true
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving()
        val base = server.handler
        server.handler = { m, p, q, b ->
            if (m == "PATCH") {
                if (fail) Answer(500, problem("BOOM")) else Answer(body = accepted.days[1].workouts[0].copy(status = ItemStatus.DONE).let { dev.garmincoach.mobile.api.ApiJson.encodeToString(dev.garmincoach.mobile.api.PlannedWorkout.serializer(), it) })
            } else base(m, p, q, b)
        }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        store.setStatus(81, ItemStatus.DONE)
        advanceUntilIdle()
        assertEquals("""{"status":"DONE"}""", server.seen.last { it.method == "PATCH" }.body)
        assertEquals(mapOf(81L to ItemStatus.DONE), store.statusFailed.value)
        fail = false
        val before = server.count("GET /api/week")
        store.setStatus(81, ItemStatus.DONE)
        advanceUntilIdle()
        assertTrue(store.statusFailed.value.isEmpty())
        assertEquals(before + 1, server.count("GET /api/week"))
    }

    @Test
    fun `accepting a proposal shows the accepted line and the week from the answer`() = runTest {
        val changed = accepted.copy(proposals = emptyList())
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving()
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST" && p == "/api/coach/proposals/7/accept") Answer(body = changed.encode()) else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        store.acceptProposal(7)
        advanceUntilIdle()
        assertEquals(ProposalResult.ACCEPTED, store.results.value[7])
        assertTrue(store.current().proposals.isEmpty())
    }

    @Test
    fun `keeping a proposal posts dismiss and shows the kept line`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving()
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST" && p == "/api/coach/proposals/7/dismiss") Answer(204) else base(m, p, q, b) }
        val store = store(server)
        store.keepProposal(7)
        advanceUntilIdle()
        assertEquals(1, server.count("POST /api/coach/proposals/7/dismiss"))
        assertEquals(ProposalResult.KEPT, store.results.value[7])
    }

    @Test
    fun `a closed proposal says it is no longer needed and the week is read again`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving()
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST") Answer(409, problem("PROPOSAL_CLOSED")) else base(m, p, q, b) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        val before = server.count("GET /api/week")
        store.acceptProposal(7)
        advanceUntilIdle()
        assertEquals(ProposalResult.CLOSED, store.results.value[7])
        assertEquals(before + 1, server.count("GET /api/week"))
    }

    @Test
    fun `a proposal write that fails is marked and can be tried again`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving()
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "POST") Answer(500, problem("BOOM")) else base(m, p, q, b) }
        val store = store(server)
        store.keepProposal(7)
        advanceUntilIdle()
        assertEquals(setOf(7L), store.proposalFailed.value)
        assertNull(store.results.value[7])
    }

    @Test
    fun `a check-in makes the week read again at 3 s and at 15 s and then stops`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving()
        val store = store(server)
        store.readAfterCheckin()
        advanceTimeBy(2_900)
        assertEquals(0, server.count("GET /api/week"))
        advanceTimeBy(200)
        assertEquals(1, server.count("GET /api/week"))
        advanceTimeBy(11_000)
        assertEquals(1, server.count("GET /api/week"))
        advanceTimeBy(1_000)
        assertEquals(2, server.count("GET /api/week"))
        advanceTimeBy(60_000)
        assertEquals(2, server.count("GET /api/week"))
    }

    @Test
    fun `fallback draft reasons and sources are kept as the server sent them`() = runTest {
        val fallback = accepted.none().draft(PlanStatus.DRAFT, PlanSource.FALLBACK, FallbackReason.NOT_CONFIGURED)
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving(thisWeek = { fallback })
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        assertEquals(PlanSource.FALLBACK, store.current().draft?.source)
        assertEquals(FallbackReason.NOT_CONFIGURED, store.current().draft?.fallbackReason)
    }

    @Test
    fun `the weight loads from its own endpoint`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving()
        val store = store(server)
        store.weight.reload()
        advanceUntilIdle()
        assertEquals(84.2, assertIs<LoadState.Data<dev.garmincoach.mobile.api.WeightResponse>>(store.weight.state.value).value.latestKg)
    }
}
