package dev.opencoach.mobile

import dev.opencoach.mobile.api.Feel
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.NoteAnswer
import dev.opencoach.mobile.state.TodayStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** ADR 0027 N8: the one-tap answer under the coach's note, and the same answer on the workout page. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class NoteFeelStoreTest {
    private val id = 99002077900L
    private val put = "PUT /api/workouts/$id/feel"
    private val asks = """{"status":"READY","text":"Hoe ging je training?","feelAsk":{"activityId":$id}}"""

    private fun TestScope.today(server: FakeNotifyServer) = TodayStore(this, server.api(this)) {}

    @Test
    fun `a note carries the workout it asks about and none without the field`() = runTest {
        val server = FakeNotifyServer().apply { coachNote = asks }
        val store = today(server)
        store.note.reload()
        advanceUntilIdle()
        assertEquals(id, (store.note.state.value as LoadState.Data).value.feelAsk?.activityId)
        server.coachNote = """{"status":"READY","text":"Rustig aan."}"""
        store.note.reload()
        advanceUntilIdle()
        assertNull((store.note.state.value as LoadState.Data).value.feelAsk)
    }

    @Test
    fun `one tap shows the answer and sends the label only so that a stored note stays`() = runTest {
        val server = FakeNotifyServer()
        val store = today(server).noteFeel
        store.save(id, Feel.HARD)
        assertEquals(NoteAnswer(saving = Feel.HARD), store.answers.value[id], "the tapped button is busy")
        store.save(id, Feel.GOOD)
        advanceUntilIdle()
        assertEquals("$put {\"feel\":\"HARD\"}", server.writes("PUT", "/api/workouts/$id/feel").single(), "a second tap while saving does nothing")
        assertEquals(NoteAnswer(saved = Feel.HARD), store.answers.value[id])
    }

    @Test
    fun `a failed save can be tried again`() = runTest {
        val server = FakeNotifyServer().apply { feelStatus = 500 }
        val store = today(server).noteFeel
        store.save(id, Feel.GOOD)
        advanceUntilIdle()
        assertEquals(NoteAnswer(failed = true), store.answers.value[id])
        server.feelStatus = 200
        store.save(id, Feel.GOOD)
        advanceUntilIdle()
        assertEquals(NoteAnswer(saved = Feel.GOOD), store.answers.value[id])
    }

    @Test
    fun `a workout that is gone or closed takes the buttons away`() = runTest {
        for (status in listOf(404, 409)) {
            val store = today(FakeNotifyServer().apply { feelStatus = status }).noteFeel
            store.save(id, Feel.GOOD)
            advanceUntilIdle()
            assertEquals(NoteAnswer(closed = true), store.answers.value[id], "$status")
        }
    }

    @Test
    fun `an answer taken back elsewhere brings the question back at the next read`() = runTest {
        val server = FakeNotifyServer().apply { coachNote = asks }
        val store = today(server)
        store.noteFeel.save(id, Feel.GOOD)
        advanceUntilIdle()
        store.note.reload()
        advanceUntilIdle()
        assertNull(store.noteFeel.answers.value[id])
    }

    @Test
    fun `a read that started before the answer does not undo it`() = runTest {
        val server = FakeNotifyServer().apply { coachNote = asks; hold("/api/coach/note") }
        val store = today(server)
        store.note.reload()
        advanceUntilIdle()
        store.noteFeel.save(id, Feel.GOOD)
        advanceUntilIdle()
        server.release()
        advanceUntilIdle()
        assertEquals(id, (store.note.state.value as LoadState.Data).value.feelAsk?.activityId, "the late answer still asks")
        assertEquals(NoteAnswer(saved = Feel.GOOD), store.noteFeel.answers.value[id])
    }

    @Test
    fun `Wijzig brings the buttons back and the next tap replaces the answer`() = runTest {
        val server = FakeNotifyServer()
        val store = today(server).noteFeel
        store.save(id, Feel.HARD)
        advanceUntilIdle()
        store.reopen(id)
        assertNull(store.answers.value[id])
        store.save(id, Feel.GOOD)
        advanceUntilIdle()
        assertEquals(NoteAnswer(saved = Feel.GOOD), store.answers.value[id])
        assertEquals(listOf("$put {\"feel\":\"HARD\"}", "$put {\"feel\":\"GOOD\"}"), server.writes("PUT", "/api/workouts/$id/feel"))
    }

    @Test
    fun `an answer stored while the workout page still loads reads the page again`() = runTest {
        val server = FakeNotifyServer().apply { workout = Fixtures.workoutDetail; hold("/api/workouts/$id") }
        val stores = AppStores(this, server.api(this), { "2026-11-24" })
        stores.workouts.open(id)
        advanceUntilIdle()
        stores.today.noteFeel.save(id, Feel.GOOD)
        advanceUntilIdle()
        server.workout = Fixtures.workoutDetailFeel
        server.release()
        advanceUntilIdle()
        assertEquals(2, server.writes("GET", "/api/workouts/$id").size, "the read that began before the answer does not count")
        assertEquals(Feel.HARD, (stores.workouts.detail.state.value as LoadState.Data).value.feel?.feel, "what the second read said")
    }

    @Test
    fun `the workout page and the note show one answer`() = runTest {
        val server = FakeNotifyServer().apply { workout = Fixtures.workoutDetail }
        val stores = AppStores(this, server.api(this), { "2026-11-24" })
        stores.workouts.open(id)
        advanceUntilIdle()
        fun onPage() = (stores.workouts.detail.state.value as LoadState.Data).value.feel?.feel
        assertNull(onPage())

        stores.today.noteFeel.save(id, Feel.HARD)
        advanceUntilIdle()
        assertEquals(Feel.HARD, onPage(), "from the note to the page")
        stores.workouts.saveFeel(id, Feel.GOOD, null)
        advanceUntilIdle()
        assertEquals(Feel.GOOD, stores.today.noteFeel.answers.value[id]?.saved, "from the page to the note")
        stores.workouts.deleteFeel(id)
        advanceUntilIdle()
        assertNull(stores.today.noteFeel.answers.value[id], "a deleted answer brings the buttons back")
        assertEquals(1, server.writes("GET", "/api/workouts/$id").size, "no second read of the workout")
    }
}
