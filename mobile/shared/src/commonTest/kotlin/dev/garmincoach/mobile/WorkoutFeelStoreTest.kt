package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.Feel
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.WorkoutsStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The feel on the workout detail (ADR 0031 section 6, design D79 section 3): a save shows its answer, a refusal reads the workout again. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WorkoutFeelStoreTest {
    private val id = 99002077900L
    private val withoutFeel = Fixtures.workoutDetail

    private fun TestScope.open(server: FakeNotifyServer): WorkoutsStore {
        val store = WorkoutsStore(this, server.api(this)) { "2026-11-24" }
        store.open(id)
        advanceUntilIdle()
        return store
    }

    private fun WorkoutsStore.shown() = (detail.state.value as LoadState.Data).value

    @Test
    fun `an answer is saved and shown without another read`() = runTest {
        val server = FakeNotifyServer().apply { workout = withoutFeel }
        val store = open(server)
        assertNull(store.shown().feel)
        store.saveFeel(id, Feel.GOOD, null)
        assertEquals(Feel.GOOD, store.feelSaving.value, "the tapped button is busy")
        advanceUntilIdle()
        assertEquals(Feel.GOOD, store.shown().feel?.feel)
        assertNull(store.feelSaving.value)
        assertEquals(id, store.feelSaved.value, "the block announces the save")
        assertEquals(1, server.writes("GET", "/api/workouts/$id").size, "no second read")
        assertEquals("PUT /api/workouts/$id/feel {\"feel\":\"GOOD\",\"note\":null}", server.writes("PUT", "/api/workouts/$id/feel").single())
    }

    @Test
    fun `a note goes with the change and is trimmed`() = runTest {
        val server = FakeNotifyServer()
        val store = open(server)
        store.saveFeel(id, Feel.HARD, "  Zware benen na de rust.  ")
        advanceUntilIdle()
        assertTrue(server.writes("PUT", "/api/workouts/$id/feel").single().endsWith("{\"feel\":\"HARD\",\"note\":\"Zware benen na de rust.\"}"))
        assertEquals("Zware benen na de rust.", store.shown().feel?.note)
    }

    @Test
    fun `a failed save keeps what was shown and says so`() = runTest {
        val server = FakeNotifyServer().apply { workout = withoutFeel; feelStatus = 500 }
        val store = open(server)
        store.saveFeel(id, Feel.GOOD, null)
        advanceUntilIdle()
        assertNull(store.shown().feel)
        assertNotNull(store.feelAction.error.value)
        assertNull(store.feelSaving.value)
        assertNull(store.feelSaved.value)
    }

    @Test
    fun `a refusal outside the window reads the workout again`() = runTest {
        val server = FakeNotifyServer().apply { workout = withoutFeel; feelStatus = 409 }
        val store = open(server)
        store.saveFeel(id, Feel.GOOD, null)
        advanceUntilIdle()
        assertEquals(2, server.writes("GET", "/api/workouts/$id").size, "the 409 reads the detail again")
        assertEquals(409, store.feelAction.error.value?.status)
    }

    @Test
    fun `a FEEL_CLOSED answer marks the workout closed whatever the device day says`() = runTest {
        val server = FakeNotifyServer().apply { workout = withoutFeel; feelStatus = 409; feelCode = "FEEL_CLOSED" }
        val store = open(server)
        assertEquals(emptySet(), store.feelClosed.value)
        store.saveFeel(id, Feel.GOOD, null)
        advanceUntilIdle()
        assertEquals(setOf(id), store.feelClosed.value)
        assertEquals(2, server.writes("GET", "/api/workouts/$id").size, "the workout is read again")
        assertNull(store.feelAction.error.value, "a closed window leaves no error line behind (A4.5)")
    }

    @Test
    fun `a delete refused with FEEL_CLOSED marks the workout closed too`() = runTest {
        val server = FakeNotifyServer().apply { feelDeleteStatus = 409; feelCode = "FEEL_CLOSED" }
        val store = open(server)
        store.deleteFeel(id)
        advanceUntilIdle()
        assertEquals(setOf(id), store.feelClosed.value)
    }

    @Test
    fun `another 409 does not close the workout`() = runTest {
        val server = FakeNotifyServer().apply { workout = withoutFeel; feelStatus = 409 }
        val store = open(server)
        store.saveFeel(id, Feel.GOOD, null)
        advanceUntilIdle()
        assertEquals(emptySet(), store.feelClosed.value)
    }

    @Test
    fun `the answer always carries a note key so that a missing one never keeps an old note`() = runTest {
        val server = FakeNotifyServer().apply { workout = withoutFeel }
        val store = open(server)
        store.saveFeel(id, Feel.HARD, "   ")
        advanceUntilIdle()
        assertEquals("PUT /api/workouts/$id/feel {\"feel\":\"HARD\",\"note\":null}", server.writes("PUT", "/api/workouts/$id/feel").single())
    }

    @Test
    fun `deleting the feel brings the question back`() = runTest {
        val server = FakeNotifyServer()
        val store = open(server)
        assertNotNull(store.shown().feel)
        var done = false
        store.deleteFeel(id) { done = true }
        advanceUntilIdle()
        assertNull(store.shown().feel)
        assertTrue(done)
        assertEquals(1, server.writes("DELETE", "/api/workouts/$id/feel").size)
    }

    @Test
    fun `a failed delete keeps the answer`() = runTest {
        val server = FakeNotifyServer().apply { feelDeleteStatus = 500 }
        val store = open(server)
        var done = false
        store.deleteFeel(id) { done = true }
        advanceUntilIdle()
        assertNotNull(store.shown().feel)
        assertEquals(false, done)
        assertNotNull(store.feelAction.error.value)
    }

    @Test
    fun `the store knows today for the window`() = runTest {
        assertEquals("2026-11-24", open(FakeNotifyServer()).today())
    }
}
