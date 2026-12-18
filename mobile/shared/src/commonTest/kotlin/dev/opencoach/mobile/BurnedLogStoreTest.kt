package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.LogStatus
import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.LogPhase
import dev.opencoach.mobile.text.LogSend
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Ik heb alles ingevuld" in the store (design D98 section 8, ADR 0022 F38): the one saving of the section, its PUT bodies, the read after the 204,
 * every failure and every outside event (a pull, the other page's read, a new visit, a log-out). Answers are the ADR fixture `food-history-said.json`
 * (today is 2026-12-09; 12-07 LOW, 12-08 CONFIRMED, 12-03 MARKED); the answer after a save is that fixture with the day as the server then gives it.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BurnedLogStoreTest {
    private val history = "/api/food/target/history"
    private val get = "GET $history"
    private val said = Answer(body = Fixtures.foodHistorySaid)
    private val day07 = "/api/food/days/2026-12-07"
    private val day08 = "/api/food/days/2026-12-08"
    private val down = Answer(500, problem("INTERNAL"))

    /** The answer the server gives after 12-07 was confirmed: the same fixture, that day CONFIRMED and complete. */
    private fun confirmed07(): Answer = Answer(body = change { it.copy(complete = true, logStatus = LogStatus.CONFIRMED, balanceKcal = -2785.0) })

    private fun change(f: (dev.opencoach.mobile.api.TargetHistoryDay) -> dev.opencoach.mobile.api.TargetHistoryDay): String {
        val h = ApiJson.decodeFromString(TargetHistory.serializer(), Fixtures.foodHistorySaid)
        return ApiJson.encodeToString(TargetHistory.serializer(), h.copy(days = h.days.map { if (it.date == "2026-12-07") f(it) else it }))
    }

    private fun TestScope.store(backend: FoodBackend) = FoodStore(foodEnv(backend.server, today = "2026-12-09"))

    private fun FoodBackend.puts() = server.seen.filter { it.method == "PUT" && it.path.startsWith("/api/food/days/") }
    private fun FoodBackend.historyReads() = server.seen.count { it.method == "GET" && it.path == history }
    private fun FoodBackend.dayReads() = server.seen.count { it.method == "GET" && it.path == "/api/food" }
    private fun FoodStore.phase(): LogPhase? = logSaving.value?.phase
    private fun FoodStore.status07(): LogStatus? = ((history.state.value as? LoadState.Data<*>)?.value as? TargetHistory)?.days?.first { it.date == "2026-12-07" }?.logStatus

    /** A store whose history is already on screen (the answer of the Gewicht page's own read). */
    private fun TestScope.opened(backend: FoodBackend): FoodStore {
        val s = store(backend)
        s.history.reload(keepOnError = true)
        advanceUntilIdle()
        assertEquals(LogStatus.LOW, s.status07())
        return s
    }

    // ---- what is sent ----

    @Test
    fun `a confirmation sends complete and nothing else and then reads the history again`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        backend.overrides[get] = confirmed07()
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        assertEquals(LogPhase.SAVING, s.phase(), "at once, before anything is answered")
        advanceUntilIdle()
        val put = backend.puts().single()
        assertEquals(day07, put.path)
        assertEquals(setOf("complete"), put.obj().keys, "exactly one key, never both and never a null")
        assertEquals("true", put.obj().str("complete"))
        assertEquals(2, backend.historyReads(), "the opening read and the read after the 204")
        assertEquals(LogStatus.CONFIRMED, s.status07(), "the answer of the server is on screen")
        assertNull(s.logSaving.value, "IDLE after the answer landed")
    }

    @Test
    fun `taking a day back sends incomplete and nothing else`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        s.tapLog("2026-12-08", LogSend.INCOMPLETE)
        advanceUntilIdle()
        val put = backend.puts().single()
        assertEquals(day08, put.path)
        assertEquals(setOf("incomplete"), put.obj().keys)
        assertEquals("true", put.obj().str("incomplete"))
    }

    @Test
    fun `after the 204 the kept Eten day of that date is read again and no other day is`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said), day = ApiJson.encodeToString(FoodDay.serializer(), foodDay().copy(date = "2026-12-07")))
        val s = opened(backend)
        s.day.reload()
        advanceUntilIdle()
        assertEquals("2026-12-07", s.loaded()?.date)
        val before = backend.dayReads()
        s.tapLog("2026-12-08", LogSend.INCOMPLETE)
        advanceUntilIdle()
        assertEquals(before, backend.dayReads(), "the kept day is another date: not read")
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceUntilIdle()
        assertEquals(before + 1, backend.dayReads(), "the kept day of 12-07 is read again")
    }

    // ---- one save at a time ----

    @Test
    fun `a double tap and the button of a second open day while saving send nothing`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        backend.server.latency = { if (it.startsWith("/api/food/days/")) 1_000L else if (it == history) 500L else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        s.tapLog("2026-12-08", LogSend.INCOMPLETE)
        advanceTimeBy(500)
        s.tapLog("2026-12-08", LogSend.INCOMPLETE)
        advanceTimeBy(600)
        assertEquals(LogPhase.READING, s.phase(), "the 204 came; the read runs")
        s.tapLog("2026-12-08", LogSend.INCOMPLETE)
        advanceUntilIdle()
        assertEquals(1, backend.puts().size, "one PUT for all of it")
        assertEquals(day07, backend.puts().single().path)
    }

    // ---- failures ----

    @Test
    fun `a failed save keeps everything but the line and sends the same PUT again`() = runTest {
        for (failure in listOf<(String, String, String, String?) -> Answer>(
            { _, _, _, _ -> throw IllegalStateException("no connection") },
            { _, _, _, _ -> Answer(400, problem("INVALID_PARAMETER")) },
            { _, _, _, _ -> Answer(502, problem("BAD_GATEWAY")) },
        )) {
            val backend = FoodBackend(mutableMapOf(get to said))
            val s = opened(backend)
            val inner = backend.server.handler
            var failing = true
            backend.server.handler = { m, p, q, b -> if (m == "PUT" && failing) failure(m, p, q, b) else inner(m, p, q, b) }
            s.tapLog("2026-12-07", LogSend.COMPLETE)
            advanceUntilIdle()
            assertEquals(LogPhase.SAVE_FAILED, s.phase())
            assertEquals(1, backend.historyReads(), "nothing was read again: only the line and the button changed")
            assertEquals(LogStatus.LOW, s.status07())
            failing = false
            backend.overrides[get] = confirmed07()
            s.tapLog("2026-12-07", LogSend.COMPLETE)
            advanceUntilIdle()
            assertEquals(2, backend.puts().size)
            assertEquals(backend.puts()[0].body, backend.puts()[1].body, "the same PUT")
            assertNull(s.logSaving.value)
            assertEquals(LogStatus.CONFIRMED, s.status07())
        }
    }

    @Test
    fun `a 204 and then a failed read is a failed read and never a failed save`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        backend.overrides[get] = down
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceUntilIdle()
        assertEquals(LogPhase.READ_FAILED, s.phase())
        assertEquals(1, backend.puts().size)
        assertEquals(LogStatus.LOW, s.status07(), "the old answer is still on screen")
        // The button reads again and sends no PUT.
        backend.overrides[get] = confirmed07()
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        assertEquals(LogPhase.READING, s.phase())
        advanceUntilIdle()
        assertEquals(1, backend.puts().size, "no second PUT")
        assertNull(s.logSaving.value)
        assertEquals(LogStatus.CONFIRMED, s.status07())
    }

    // ---- outside events ----

    @Test
    fun `a read sent before the 204 never lands after it`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        var n = 0
        // The pull (the second history read) is slow and answers the state before the save; the PUT answers at 1000.
        backend.server.latency = { p -> if (p == history) (if (n++ == 0) 5_000L else 10L) else if (p == day07) 1_000L else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(100)
        s.history.reload(keepOnError = true)
        advanceTimeBy(100)
        // Only now the server has the save: every read that starts from here on gives the new state.
        backend.overrides[get] = confirmed07()
        advanceUntilIdle()
        assertEquals(LogStatus.CONFIRMED, s.status07(), "the old read did not land over the answer after the 204")
        assertNull(s.logSaving.value)
        assertEquals(3, backend.historyReads(), "the opening read, the pull, and the read after the 204 that started while the pull ran")
    }

    @Test
    fun `a Dagdoel read that fails and was sent before the 204 does not turn the day to an error`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        var n = 0
        backend.server.latency = { p -> if (p == history) (if (n++ == 0) 5_000L else 10L) else if (p == day07) 1_000L else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(100)
        backend.overrides[get] = down
        s.history.reload()
        advanceTimeBy(100)
        backend.overrides[get] = confirmed07()
        advanceUntilIdle()
        assertIs<LoadState.Data<TargetHistory>>(s.history.state.value, "the read after the 204 replaced the failing one")
        assertEquals(LogStatus.CONFIRMED, s.status07())
        assertNull(s.logSaving.value)
    }

    @Test
    fun `a read that lands while the PUT is on its way does not move the phase`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        backend.server.latency = { p -> if (p == day07) 1_000L else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(100)
        backend.overrides[get] = Answer(body = change { it.copy(intakeKcal = 1305.0) })
        s.history.reload(keepOnError = true)
        advanceTimeBy(100)
        assertEquals(2, backend.historyReads())
        assertEquals(LogPhase.SAVING, s.phase(), "the pull landed; the save is still SAVING")
        val shown = ((s.history.state.value as LoadState.Data<*>).value as TargetHistory).days.first { it.date == "2026-12-07" }
        assertEquals(1305.0, shown.intakeKcal, "an older read that lands before the 204 applies as any read")
        advanceUntilIdle()
        assertNull(s.logSaving.value)
    }

    @Test
    fun `a failed read ends when any read lands and a Dagdoel read during reading ends it either way`() = runTest {
        // READ_FAILED, then a pull (or the return on a later day, or Dagdoel) lands: IDLE.
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        backend.overrides[get] = down
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceUntilIdle()
        assertEquals(LogPhase.READ_FAILED, s.phase())
        backend.overrides[get] = confirmed07()
        s.history.reload()
        advanceUntilIdle()
        assertNull(s.logSaving.value, "fresh numbers: no more 'not updated yet'")
        // Dagdoel's plain reload during READING (it cancels the read after the 204): lands = IDLE, fails = READ_FAILED, never busy for ever.
        for (lands in listOf(true, false)) {
            val b = FoodBackend(mutableMapOf(get to said))
            val t = opened(b)
            b.server.latency = { p -> if (p == day07) 100L else if (p == history) 2_000L else 10L }
            t.tapLog("2026-12-07", LogSend.COMPLETE)
            advanceTimeBy(150)
            assertEquals(LogPhase.READING, t.phase())
            b.overrides[get] = if (lands) confirmed07() else down
            t.history.reload()
            advanceUntilIdle()
            assertEquals(if (lands) null else LogPhase.READ_FAILED, t.phase(), "lands=$lands")
            assertTrue(t.logSaving.value?.busy != true)
        }
    }

    @Test
    fun `no Garmin ends the state for good and the button works when the mode comes back`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        backend.server.latency = { p -> if (p == day07) 1_000L else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(100)
        s.dropLog()
        advanceUntilIdle()
        assertNull(s.logSaving.value, "nothing of the old save comes back when its answer lands")
        backend.overrides[get] = said
        s.tapLog("2026-12-08", LogSend.INCOMPLETE)
        assertEquals(LogPhase.SAVING, s.phase(), "the button works")
        advanceUntilIdle()
        assertEquals(2, backend.puts().size)
        assertNull(s.logSaving.value)
    }

    @Test
    fun `the answer of a dropped save does not move the same save sent again`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        var calls = 0
        backend.server.latency = { p -> if (p == day07) (if (++calls == 1) 100L else 1_000L) else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(20)
        s.dropLog()
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        assertEquals(LogPhase.SAVING, s.phase())
        advanceTimeBy(200)
        assertEquals(2, backend.puts().size)
        assertEquals(LogPhase.SAVING, s.phase(), "the first answer belongs to a dropped visit; the second save has not been answered")
        advanceUntilIdle()
        assertNull(s.logSaving.value)
    }

    @Test
    fun `a pull that lands while the read after the 204 runs ends reading and one that fails is a failed read`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        backend.server.latency = { p -> if (p == day07) 100L else if (p == history) 2_000L else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(150)
        assertEquals(LogPhase.READING, s.phase())
        backend.overrides[get] = confirmed07()
        s.history.reload(keepOnError = true)
        advanceUntilIdle()
        assertNull(s.logSaving.value, "the pull's answer ended READING")
        // The same, with the pull failing: the day says its numbers are not updated.
        val backend2 = FoodBackend(mutableMapOf(get to said))
        val s2 = opened(backend2)
        backend2.server.latency = { p -> if (p == day07) 100L else if (p == history) 2_000L else 10L }
        s2.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(150)
        backend2.overrides[get] = down
        s2.history.reload(keepOnError = true)
        advanceUntilIdle()
        assertEquals(LogPhase.READ_FAILED, s2.phase())
    }

    @Test
    fun `closing the day or changing the week ends a failure and not a save that runs`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        backend.server.latency = { p -> if (p == day07) 1_000L else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(100)
        s.logDayClosed("2026-12-07")
        s.logWeekMoved()
        assertEquals(LogPhase.SAVING, s.phase(), "the save goes on")
        advanceUntilIdle()
        val failing = FoodBackend(mutableMapOf(get to said))
        val s2 = opened(failing)
        failing.overrides["PUT $day07"] = down
        s2.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceUntilIdle()
        assertEquals(LogPhase.SAVE_FAILED, s2.phase())
        s2.logWeekMoved()
        assertNull(s2.logSaving.value)
        s2.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceUntilIdle()
        assertEquals(LogPhase.SAVE_FAILED, s2.phase())
        s2.logDayClosed("2026-12-07")
        assertNull(s2.logSaving.value)
    }

    @Test
    fun `a new visit drops what is shown and the save under way still reads when its 204 comes`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        backend.server.latency = { p -> if (p == day07) 1_000L else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(100)
        s.dropLog()
        assertNull(s.logSaving.value)
        backend.overrides[get] = confirmed07()
        advanceUntilIdle()
        assertNull(s.logSaving.value, "nothing is shown any more: no READING, no failure")
        assertEquals(2, backend.historyReads(), "the 204 still reads the history: the new visit's own read may have come before it")
        assertEquals(LogStatus.CONFIRMED, s.status07())
    }

    @Test
    fun `a failed save of a dropped visit shows nothing`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said, "PUT $day07" to down))
        val s = opened(backend)
        backend.server.latency = { p -> if (p == day07) 1_000L else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(100)
        s.dropLog()
        advanceUntilIdle()
        assertNull(s.logSaving.value)
    }

    @Test
    fun `after a log-out nothing of the old account lands and the next account starts empty`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val old = opened(backend)
        backend.server.latency = { p -> if (p == day07) 1_000L else 10L }
        old.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(100)
        old.endLog()
        val next = store(FoodBackend(mutableMapOf(get to said)))
        assertNull(next.logSaving.value, "a new login has no saving")
        advanceUntilIdle()
        assertNull(old.logSaving.value)
        assertEquals(1, backend.historyReads(), "no read of the old account after its 204")
        assertEquals(1, backend.puts().size, "the PUT that was already sent goes on")
        old.tapLog("2026-12-08", LogSend.INCOMPLETE)
        advanceUntilIdle()
        assertEquals(1, backend.puts().size, "an ended session sends nothing")
    }

    @Test
    fun `the Eten tab reading its own day does not touch the saving under way`() = runTest {
        val backend = FoodBackend(mutableMapOf(get to said))
        val s = opened(backend)
        backend.server.latency = { p -> if (p == day07) 1_000L else 10L }
        s.tapLog("2026-12-07", LogSend.COMPLETE)
        advanceTimeBy(200)
        // Another tab appears: Eten reads its day and the row; nothing of that touches the saving.
        s.tabSelected()
        advanceTimeBy(200)
        assertEquals(LogPhase.SAVING, s.phase())
        runCurrent()
        advanceUntilIdle()
        assertTrue(s.logSaving.value == null && s.status07() != null)
    }
}
