package dev.opencoach.mobile

import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.state.CheckinAnswer
import dev.opencoach.mobile.state.CheckinSaver
import dev.opencoach.mobile.state.SaverView
import dev.opencoach.mobile.state.TrackState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5 "Saving, both clients": the order of saves, the selection and "Meegenomen" as a state machine, with no screen. The
 * same cases as the web's `tests/checkinSaver.test.ts`, plus the request that never answers (ends as a failed save after 10 s).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckinSaverTest {
    private fun energy(n: Int) = CheckinAnswer.Energy(n)
    private fun spot(a: BodyAnswer) = CheckinAnswer.Spot(a)

    /** A server that answers when the test says so; [sent] is what it received, in order. */
    private class Harness(scope: TestScope, initial: Map<String, CheckinAnswer>, ids: List<String>, neverAnswers: Boolean = false) {
        val sent = mutableListOf<Pair<String, CheckinAnswer>>()
        private val open = mutableListOf<CompletableDeferred<Unit>>()
        var rereads = 0
        var rereadOk = true
        var rereadGate: CompletableDeferred<Boolean>? = null
        var stored = 0
        var canComplete = true
        var mayStart = true
        val saver = CheckinSaver(
            scope.backgroundScope, initial,
            send = { key, value ->
                sent += key to value
                if (neverAnswers) awaitCancellation()
                val d = CompletableDeferred<Unit>()
                open += d
                d.await()
            },
            reread = { rereads++; rereadGate?.await() ?: rereadOk },
            onStored = { stored++ },
            mayStart = { mayStart },
        ).also { it.attach("visit 1", { ids }, { canComplete }) }
        val view: SaverView get() = saver.view.value
        fun TestScope.ok(i: Int) { open[i].complete(Unit); runCurrent() }
        fun TestScope.fail(i: Int) { open[i].completeExceptionally(IllegalStateException("500")); runCurrent() }
    }

    /** The saver lives in `backgroundScope`, which `advanceUntilIdle` does not wait for: move the clock past the 1.2 s wait, then run what is due. */
    private fun TestScope.settle() { advanceTimeBy(2000); runCurrent() }

    private fun TestScope.harness(initial: Map<String, CheckinAnswer> = emptyMap(), ids: List<String> = listOf("energy")) = Harness(this, initial, ids)

    @Test
    fun `one request per track at a time and of the taps that wait only the last is sent`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2)); t.saver.tap("energy", energy(3)); t.saver.tap("energy", energy(4))
        runCurrent()
        assertEquals(listOf(energy(2)), t.sent.map { it.second })
        assertEquals(energy(4), t.view.picked["energy"])
        with(t) { ok(0) }
        assertEquals(listOf(energy(2), energy(4)), t.sent.map { it.second })
        with(t) { ok(1) }
        assertEquals(TrackState.Saved, t.view.tracks["energy"])
        assertEquals(energy(4), t.view.picked["energy"])
    }

    @Test
    fun `two tracks save side by side`() = runTest {
        val t = harness(ids = listOf("energy", "knee"))
        t.saver.tap("energy", energy(2)); t.saver.tap("knee", spot(BodyAnswer.SAME))
        runCurrent()
        assertEquals(2, t.sent.size)
    }

    @Test
    fun `the older answer fails and the newer waiting tap is sent and decides`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2)); t.saver.tap("energy", energy(3))
        runCurrent()
        with(t) { fail(0) }
        assertEquals(listOf(energy(2), energy(3)), t.sent.map { it.second })
        assertEquals(energy(3), t.view.picked["energy"])
        assertEquals(TrackState.Pending, t.view.tracks["energy"])
        with(t) { ok(1) }
        assertEquals(TrackState.Saved, t.view.tracks["energy"])
    }

    @Test
    fun `the older answer lands and the newer one fails so the selection is the stored answer and the failure names the newer`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2)); t.saver.tap("energy", energy(3))
        runCurrent()
        with(t) { ok(0); fail(1) }
        assertEquals(energy(2), t.view.picked["energy"])
        assertEquals(TrackState.Failed(energy(3), retrying = false), t.view.tracks["energy"])
    }

    @Test
    fun `a first answer that fails leaves no selection and Opnieuw sends it again in place and a second failure keeps the line`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2))
        runCurrent()
        with(t) { fail(0) }
        assertNull(t.view.picked["energy"])
        t.saver.retry("energy")
        runCurrent()
        assertEquals(TrackState.Failed(energy(2), retrying = true), t.view.tracks["energy"])
        t.saver.retry("energy") // not usable while it sends
        runCurrent()
        assertEquals(listOf(energy(2), energy(2)), t.sent.map { it.second })
        with(t) { fail(1) }
        assertEquals(TrackState.Failed(energy(2), retrying = false), t.view.tracks["energy"])
    }

    @Test
    fun `Opnieuw sends the tapped value and never the stored one`() = runTest {
        val t = harness(initial = mapOf("energy" to energy(5)))
        t.saver.tap("energy", energy(1))
        runCurrent()
        with(t) { fail(0) }
        assertEquals(energy(5), t.view.picked["energy"])
        t.saver.retry("energy")
        runCurrent()
        assertEquals(listOf(energy(1), energy(1)), t.sent.map { it.second })
    }

    @Test
    fun `the re-read starts 1_2 s after the last tap on any track and a tap restarts the wait`() = runTest {
        val t = harness(ids = listOf("energy", "knee"))
        t.saver.tap("energy", energy(2))
        runCurrent()
        with(t) { ok(0) }
        advanceTimeBy(1000)
        t.saver.tap("knee", spot(BodyAnswer.SAME))
        runCurrent()
        with(t) { ok(1) }
        advanceTimeBy(1100)
        assertEquals(0, t.rereads)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(1, t.rereads)
    }

    @Test
    fun `the re-read never starts while a save is under way and follows its answer`() = runTest {
        val t = harness(ids = listOf("energy", "knee"))
        t.saver.tap("energy", energy(2))
        runCurrent()
        with(t) { ok(0) }
        t.saver.tap("knee", spot(BodyAnswer.SAME))
        runCurrent()
        advanceTimeBy(5000)
        assertEquals(0, t.rereads)
        with(t) { ok(1) }
        settle()
        assertEquals(1, t.rereads)
        assertTrue(t.view.complete)
    }

    @Test
    fun `Meegenomen only when every question is stored and nothing failed`() = runTest {
        val t = harness(ids = listOf("energy", "knee"))
        t.saver.tap("energy", energy(2))
        runCurrent()
        with(t) { ok(0) }
        settle()
        assertFalse(t.view.complete, "the knee was never answered")
        t.saver.tap("knee", spot(BodyAnswer.SAME))
        runCurrent()
        with(t) { fail(1) }
        settle()
        assertFalse(t.view.complete, "a failed track")
        t.saver.retry("knee")
        runCurrent()
        with(t) { ok(2) }
        settle()
        assertTrue(t.view.complete)
    }

    @Test
    fun `a tap during the re-read means that re-read does not cover it and the one after the last tap does`() = runTest {
        val t = harness()
        val first = CompletableDeferred<Boolean>()
        t.rereadGate = first
        t.saver.tap("energy", energy(2))
        runCurrent()
        with(t) { ok(0) }
        advanceTimeBy(1300)
        t.saver.tap("energy", energy(3)) // while the re-read runs
        runCurrent()
        first.complete(true)
        runCurrent()
        assertFalse(t.view.complete)
        t.rereadGate = null
        with(t) { ok(1) }
        settle()
        assertTrue(t.view.complete)
    }

    @Test
    fun `a tap after Meegenomen takes it away at once and a failure after it shows the failed track`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2))
        runCurrent()
        with(t) { ok(0) }
        settle()
        assertTrue(t.view.complete)
        t.saver.tap("energy", energy(3))
        assertFalse(t.view.complete)
        runCurrent()
        with(t) { fail(1) }
        assertFalse(t.view.complete)
        val failed = t.view.tracks["energy"] as TrackState.Failed
        assertEquals(energy(3), failed.value)
    }

    @Test
    fun `a failed re-read never says Meegenomen`() = runTest {
        val t = harness()
        t.rereadOk = false
        t.saver.tap("energy", energy(2))
        runCurrent()
        with(t) { ok(0) }
        settle()
        assertEquals(1, t.rereads)
        assertFalse(t.view.complete)
    }

    @Test
    fun `nothing says Meegenomen where the call is the check-in itself`() = runTest {
        val t = harness()
        t.canComplete = false
        t.saver.tap("energy", energy(2))
        runCurrent()
        with(t) { ok(0) }
        settle()
        assertFalse(t.view.complete)
        assertEquals(TrackState.Saved, t.view.tracks["energy"])
    }

    // ---- The queue belongs to the day, not to the card (v5 section 13.5, lead rulings 2026-12-16) ----

    @Test
    fun `leaving the card within 1_2 s of a tap still re-reads once and the card that comes back finds Meegenomen`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2))
        runCurrent()
        with(t) { ok(0) }
        // The card is gone (another tab): nothing tells the queue, and a card that comes back in the same visit attaches again.
        advanceTimeBy(500)
        t.saver.attach("visit 1", { listOf("energy") }, { true })
        settle()
        assertEquals(1, t.rereads, "once")
        assertTrue(t.view.complete)
        assertEquals(1, t.stored, "the week is read again for a stored answer (ADR 0021)")
    }

    @Test
    fun `Moe then Oke on a slow line and the card gone before Moe lands sends Oke and the card that comes back shows it with how it went`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2)) // Moe, slow
        t.saver.tap("energy", energy(3)) // Oké waits
        runCurrent()
        t.saver.attach("visit 1", { listOf("energy") }, { true }) // the card left and came back
        with(t) { ok(0) }
        assertEquals(listOf(energy(2), energy(3)), t.sent.map { it.second }, "Oké is sent after Moe landed")
        assertEquals(energy(3), t.view.picked["energy"])
        with(t) { fail(1) }
        assertEquals(energy(2), t.view.picked["energy"], "the stored answer is Moe")
        assertEquals(TrackState.Failed(energy(3), retrying = false), t.view.tracks["energy"], "and the card says how Oké went")
    }

    @Test
    fun `a card that comes back while a request runs never starts a second one for the same track`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2))
        runCurrent()
        t.saver.attach("visit 1", { listOf("energy") }, { true })
        t.saver.tap("energy", energy(3))
        runCurrent()
        assertEquals(listOf(energy(2)), t.sent.map { it.second }, "one request for the track at a time")
        with(t) { ok(0) }
        assertEquals(listOf(energy(2), energy(3)), t.sent.map { it.second })
    }

    @Test
    fun `a new log-out or day ends the queue and a tap that waits is never sent and nothing is re-read`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2))
        t.saver.tap("energy", energy(3))
        runCurrent()
        t.saver.end()
        with(t) { ok(0) }
        settle()
        assertEquals(listOf(energy(2)), t.sent.map { it.second })
        assertEquals(0, t.rereads)
        t.saver.tap("energy", energy(4))
        runCurrent()
        assertEquals(1, t.sent.size, "an ended queue takes no tap")
    }

    @Test
    fun `a waiting tap is not sent once the person is logged out although the queue was not told`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2))
        t.saver.tap("energy", energy(3))
        runCurrent()
        t.mayStart = false
        with(t) { ok(0) }
        settle()
        assertEquals(listOf(energy(2)), t.sent.map { it.second })
        assertEquals(energy(2), t.view.picked["energy"], "Oké is not shown as stored: the server holds Moe")
        assertEquals(TrackState.Saved, t.view.tracks["energy"])
        assertEquals(0, t.rereads, "and nothing is read again after a log-out")
        assertEquals(0, t.stored, "nor is the week read again for the account that is gone")
        t.saver.tap("energy", energy(4))
        runCurrent()
        assertEquals(1, t.sent.size, "a tap after the log-out is not sent either")
    }

    @Test
    fun `a waiting tap after a log-out is not named when the first answer failed either`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2))
        t.saver.tap("energy", energy(3))
        runCurrent()
        t.mayStart = false
        with(t) { fail(0) }
        assertEquals(listOf(energy(2)), t.sent.map { it.second })
        assertNull(t.view.picked["energy"])
        assertEquals(TrackState.Failed(energy(2), retrying = false), t.view.tracks["energy"], "the line names Moe, never the Oké that was not sent")
    }

    @Test
    fun `while it is still the same session the waiting tap is sent whoever the user is`() = runTest {
        // mayStart is the session test only: true here, with no user name anywhere in the queue.
        val t = harness()
        t.saver.tap("energy", energy(2))
        t.saver.tap("energy", energy(3))
        runCurrent()
        with(t) { ok(0) }
        assertEquals(listOf(energy(2), energy(3)), t.sent.map { it.second })
        with(t) { ok(1) }
        assertEquals(energy(3), t.view.picked["energy"])
        assertEquals(TrackState.Saved, t.view.tracks["energy"])
    }

    @Test
    fun `the same visit keeps Meegenomen and the saved line and a new visit takes them away but keeps a failure and the words`() = runTest {
        val t = harness(ids = listOf("energy", "knee"))
        t.saver.tap("energy", energy(2)); t.saver.tap("knee", spot(BodyAnswer.SAME))
        runCurrent()
        with(t) { ok(0); fail(1) }
        settle()
        t.saver.retry("knee")
        runCurrent()
        with(t) { ok(2) }
        settle()
        assertTrue(t.view.complete)
        t.saver.attach("visit 1", { listOf("energy", "knee") }, { true })
        assertTrue(t.view.complete, "the card came back in the same visit")
        assertEquals(TrackState.Saved, t.view.tracks["energy"])
        t.saver.tap("knee", spot(BodyAnswer.BETTER))
        runCurrent()
        with(t) { fail(3) }
        t.saver.attach("visit 2", { listOf("energy", "knee") }, { true })
        assertFalse(t.view.complete)
        assertNull(t.view.tracks["energy"], "the Opgeslagen line of the earlier visit is gone")
        assertEquals(energy(2), t.view.picked["energy"])
        assertEquals(TrackState.Failed(spot(BodyAnswer.BETTER), retrying = false), t.view.tracks["knee"])
    }

    @Test
    fun `a newer served status fills a track that has no own tap and counts it as stored`() = runTest {
        val t = harness(ids = listOf("energy", "knee"))
        t.saver.tap("energy", energy(2))
        runCurrent()
        t.saver.serve(mapOf("knee" to spot(BodyAnswer.BETTER)), t.saver.readStarted()) // answered on the spot page or on another device
        assertEquals(spot(BodyAnswer.BETTER), t.view.picked["knee"])
        with(t) { ok(0) }
        settle()
        assertTrue(t.view.complete, "the knee counts as stored, so Meegenomen can still come")
    }

    @Test
    fun `a status whose read started before the own answer was stored changes nothing and a running or waiting track takes none`() = runTest {
        val t = harness(ids = listOf("energy", "knee", "back"))
        val early = t.saver.readStarted() // the read leaves BEFORE any of the taps below
        t.saver.tap("energy", energy(2)); t.saver.tap("knee", spot(BodyAnswer.SAME)); t.saver.tap("back", spot(BodyAnswer.WORSE))
        runCurrent()
        with(t) { ok(0); fail(2) }
        t.saver.serve(mapOf("energy" to energy(5), "knee" to spot(BodyAnswer.BETTER), "back" to spot(BodyAnswer.GONE)), early)
        assertEquals(energy(2), t.view.picked["energy"], "stored after that read started")
        assertEquals(spot(BodyAnswer.SAME), t.view.picked["knee"], "under way")
        assertNull(t.view.picked["back"], "failed: the lost answer is named, the stored one (none) stays")
        assertEquals(TrackState.Failed(spot(BodyAnswer.WORSE), retrying = false), t.view.tracks["back"])
        // A read that starts later still leaves the track that is under way alone.
        t.saver.serve(mapOf("knee" to spot(BodyAnswer.BETTER)), t.saver.readStarted())
        assertEquals(spot(BodyAnswer.SAME), t.view.picked["knee"])
    }

    @Test
    fun `own save Moe then a newer status with Fris selects Fris in the same visit and in a new one`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2))
        runCurrent()
        with(t) { ok(0) }
        assertEquals(TrackState.Saved, t.view.tracks["energy"])
        t.saver.serve(mapOf("energy" to energy(4)), t.saver.readStarted()) // Fris, given elsewhere, read after the save
        assertEquals(energy(4), t.view.picked["energy"])
        assertNull(t.view.tracks["energy"], "no Opgeslagen for an answer someone else gave")
        // The same, but the card was away and a new visit starts before the newer status arrives.
        val u = harness()
        u.saver.tap("energy", energy(2))
        runCurrent()
        with(u) { ok(0) }
        u.saver.attach("visit 2", { listOf("energy") }, { true })
        u.saver.serve(mapOf("energy" to energy(4)), u.saver.readStarted())
        assertEquals(energy(4), u.view.picked["energy"])
    }

    @Test
    fun `Oke stored and then a status whose read started before arrives with Moe so Oke stays in the same visit and in a new one`() = runTest {
        val t = harness()
        val early = t.saver.readStarted()
        t.saver.tap("energy", energy(3))
        runCurrent()
        with(t) { ok(0) }
        t.saver.serve(mapOf("energy" to energy(2)), early)
        assertEquals(energy(3), t.view.picked["energy"])
        assertEquals(TrackState.Saved, t.view.tracks["energy"])
        t.saver.attach("visit 2", { listOf("energy") }, { true })
        t.saver.serve(mapOf("energy" to energy(2)), early)
        assertEquals(energy(3), t.view.picked["energy"], "a new visit clears no track and does not make an old read newer")
    }

    @Test
    fun `a failure line stays when a newer status holds the stored answer and goes when it holds another one`() = runTest {
        val t = harness(initial = mapOf("energy" to energy(2)))
        t.saver.tap("energy", energy(3))
        runCurrent()
        with(t) { fail(0) }
        t.saver.serve(mapOf("energy" to energy(2)), t.saver.readStarted())
        assertEquals(TrackState.Failed(energy(3), retrying = false), t.view.tracks["energy"], "the server still holds Moe")
        t.saver.serve(mapOf("energy" to energy(4)), t.saver.readStarted())
        assertNull(t.view.tracks["energy"], "answered elsewhere: the failure is gone")
        assertEquals(energy(4), t.view.picked["energy"])
    }

    @Test
    fun `a new visit clears no track a save under way stays under way`() = runTest {
        val t = harness()
        t.saver.tap("energy", energy(2))
        runCurrent()
        t.saver.attach("visit 2", { listOf("energy") }, { true })
        assertEquals(TrackState.Pending, t.view.tracks["energy"])
        assertEquals(energy(2), t.view.picked["energy"])
        assertTrue(t.view.holds)
    }

    @Test
    fun `Meegenomen looks only at the questions of this visit so a failed spot that is not asked does not hold it back`() = runTest {
        val t = harness(ids = listOf("energy"))
        t.saver.tap("knee", spot(BodyAnswer.SAME))
        runCurrent()
        with(t) { fail(0) }
        t.saver.tap("energy", energy(3))
        runCurrent()
        with(t) { ok(1) }
        settle()
        assertTrue(t.view.complete)
    }

    @Test
    fun `a request that never answers ends as a failed save after the time-out and not before`() = runTest {
        val t = Harness(this, emptyMap(), listOf("energy"), neverAnswers = true)
        t.saver.tap("energy", energy(2))
        runCurrent()
        advanceTimeBy(CheckinSaver.SAVE_TIMEOUT_MS - 100)
        assertEquals(TrackState.Pending, t.view.tracks["energy"])
        advanceTimeBy(200)
        runCurrent()
        assertEquals(TrackState.Failed(energy(2), retrying = false, offline = true), t.view.tracks["energy"])
        assertNull(t.view.picked["energy"])
        assertEquals(10_000L, CheckinSaver.SAVE_TIMEOUT_MS, "the web gives a save 10 s too")
    }
}
