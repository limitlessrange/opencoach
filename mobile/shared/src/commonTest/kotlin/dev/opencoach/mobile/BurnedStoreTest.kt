package dev.opencoach.mobile

import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The reads behind Gewicht's "Gegeten en verbrand" (design D98 section 4, state table): a failed read keeps what was shown, the newest answer wins,
 * and a day-changed read asks the device's date. Answers are the ADR's contract fixtures.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BurnedStoreTest {
    private val ok = Answer(body = Fixtures.foodHistoryBurned)
    private val waiting = Answer(body = Fixtures.foodHistoryWaiting)
    private val down = Answer(500, problem("INTERNAL"))
    private val path = "GET /api/food/target/history"

    private fun TestScope.store(backend: FoodBackend, today: String = "2026-12-09") = FoodStore(foodEnv(backend.server, today = today))

    private fun FoodStore.lastDay(): String? = ((history.state.value as? LoadState.Data<*>)?.value as? TargetHistory)?.days?.lastOrNull()?.date

    @Test
    fun `the burned answer decodes through the store`() = runTest {
        val backend = FoodBackend(mutableMapOf(path to ok))
        val store = store(backend)
        store.history.reload(keepOnError = true)
        advanceUntilIdle()
        val data = assertIs<LoadState.Data<TargetHistory>>(store.history.state.value).value
        assertEquals(8, data.weeks.size)
        assertEquals("2026-12-09", store.lastDay())
        assertEquals("weeks=8", backend.server.seen.single().query)
    }

    @Test
    fun `a failed re-read after a pull keeps what was shown`() = runTest {
        val backend = FoodBackend(mutableMapOf(path to ok))
        val store = store(backend)
        store.history.reload(keepOnError = true)
        advanceUntilIdle()
        backend.overrides[path] = down
        store.history.reload(keepOnError = true)
        advanceUntilIdle()
        val now = assertIs<LoadState.Data<TargetHistory>>(store.history.state.value)
        assertEquals(8, now.value.weeks.size)
        assertFalse(now.refreshing, "the spinner is gone, nothing else changed")
        assertEquals(2, backend.server.seen.size)
    }

    @Test
    fun `a failed read keeps the very answer it had so a landing can tell a failure from an answer`() = runTest {
        val backend = FoodBackend(mutableMapOf(path to ok))
        val store = store(backend)
        store.history.reload(keepOnError = true)
        advanceUntilIdle()
        val before = assertIs<LoadState.Data<TargetHistory>>(store.history.state.value).value
        backend.overrides[path] = down
        store.history.reload(keepOnError = true)
        advanceUntilIdle()
        assertTrue(assertIs<LoadState.Data<TargetHistory>>(store.history.state.value).value === before, "a failure: the same instance")
        backend.overrides[path] = ok
        store.history.reload(keepOnError = true)
        advanceUntilIdle()
        assertTrue(assertIs<LoadState.Data<TargetHistory>>(store.history.state.value).value !== before, "an answer: a new instance")
    }

    @Test
    fun `a plain reload that fails turns the store to an error that Gewicht does not draw`() = runTest {
        // Dagdoel and the profile form call reload() without keepOnError: the store is Error while the answer of Gewicht is known.
        val backend = FoodBackend(mutableMapOf(path to ok))
        val store = store(backend)
        store.history.reload(keepOnError = true)
        advanceUntilIdle()
        val kept = assertIs<LoadState.Data<TargetHistory>>(store.history.state.value).value
        backend.overrides[path] = down
        store.history.reload()
        advanceUntilIdle()
        assertIs<LoadState.Error>(store.history.state.value)
        assertEquals(dev.opencoach.mobile.text.HistoryPhase.WEEK, dev.opencoach.mobile.text.Burned.phase(store.history.state.value, kept, false, null))
    }

    @Test
    fun `a failed first read is an error that Probeer opnieuw can read again`() = runTest {
        val backend = FoodBackend(mutableMapOf(path to down))
        val store = store(backend)
        store.history.reload(keepOnError = true)
        advanceUntilIdle()
        assertIs<LoadState.Error>(store.history.state.value)
        backend.overrides[path] = ok
        store.history.reload(keepOnError = true)
        assertIs<LoadState.Loading>(store.history.state.value, "the verb is busy while it reads")
        advanceUntilIdle()
        assertEquals("2026-12-09", store.lastDay())
    }

    @Test
    fun `two reads out of order the newer answer wins`() = runTest {
        // The first read is slow and answers the old fixture; the second is quick and answers the waiting one. The old one must never land.
        val backend = FoodBackend(mutableMapOf(path to ok))
        var n = 0
        backend.server.latency = { p -> if (p == "/api/food/target/history" && n++ == 0) 1_000L else 10L }
        val store = store(backend)
        store.history.reload(keepOnError = true)
        advanceTimeBy(50)
        backend.overrides[path] = waiting
        store.history.reload(keepOnError = true)
        advanceUntilIdle()
        val data = assertIs<LoadState.Data<TargetHistory>>(store.history.state.value).value
        assertEquals(14, data.days.size, "the waiting fixture (14 days) is on show, not the first answer (56 days)")
    }

    @Test
    fun `the device date is the one the day changed read asks`() = runTest {
        val backend = FoodBackend(mutableMapOf(path to ok))
        val store = store(backend, today = "2026-12-10")
        assertEquals("2026-12-10", store.deviceToday())
        store.history.reload(keepOnError = true)
        advanceUntilIdle()
        assertTrue(dev.opencoach.mobile.text.Burned.dayChanged(assertIs<LoadState.Data<TargetHistory>>(store.history.state.value).value, store.deviceToday()))
    }
}
