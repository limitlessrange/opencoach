package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.state.CheckinAnswer
import dev.opencoach.mobile.state.CheckinSaver
import dev.opencoach.mobile.state.SaverView
import dev.opencoach.mobile.state.TrackState
import dev.opencoach.mobile.text.CheckinCard
import dev.opencoach.mobile.text.CheckinLine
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
 * Design v5 section 13.5, the action table "Action, for one spot", at the queue's level: one test per cell of the table, and the failure
 * modes (409 NO_FOLLOW_UP, 409 with another code, 5xx, time-out, no connection, a re-read while a save runs). The screens have their own
 * tests (`AskedTableUiTest`); these say what the queue does without one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckinTableTest {
    private val spot = "gastrocnemius-right"
    private fun word(a: BodyAnswer): CheckinAnswer = CheckinAnswer.Spot(a)

    private fun refusedError() = ApiException(ApiException.Kind.HTTP, 409, CheckinSaver.NO_FOLLOW_UP)

    private class H(scope: TestScope, initial: Map<String, CheckinAnswer>, val spot: String, hang: Boolean = false) {
        val sent = mutableListOf<CheckinAnswer>()
        private val open = mutableListOf<CompletableDeferred<Unit>>()
        var rereads = 0
        var rereadGate: CompletableDeferred<Boolean>? = null
        var mayStart = true
        val saver = CheckinSaver(
            scope.backgroundScope, initial,
            send = { _, value ->
                sent += value
                if (hang) awaitCancellation()
                val d = CompletableDeferred<Unit>()
                open += d
                d.await()
            },
            reread = { rereads++; rereadGate?.await() ?: true },
            mayStart = { mayStart },
            refused = CheckinSaver::isRefused,
        ).also { it.attach("visit 1", { listOf(spot) }, { true }) }
        val view: SaverView get() = saver.view.value
        fun TestScope.ok(i: Int) { open[i].complete(Unit); runCurrent() }
        fun TestScope.fail(i: Int, e: Exception) { open[i].completeExceptionally(e); runCurrent() }
    }

    private fun TestScope.h(initial: Map<String, CheckinAnswer> = emptyMap()) = H(this, initial, spot)
    private fun TestScope.settle() { advanceTimeBy(2000); runCurrent() }

    // ---- the failure modes ----

    @Test
    fun `isRefused is true only for a 409 with the code NO_FOLLOW_UP`() {
        assertTrue(CheckinSaver.isRefused(refusedError()))
        assertFalse(CheckinSaver.isRefused(ApiException(ApiException.Kind.HTTP, 409, "SOMETHING_ELSE")))
        assertFalse(CheckinSaver.isRefused(ApiException(ApiException.Kind.HTTP, 409, null)))
        assertFalse(CheckinSaver.isRefused(ApiException(ApiException.Kind.HTTP, 500, CheckinSaver.NO_FOLLOW_UP)))
        assertFalse(CheckinSaver.isRefused(ApiException(ApiException.Kind.NETWORK)))
        assertFalse(CheckinSaver.isRefused(IllegalStateException("409")))
    }

    @Test
    fun `a 409 NO_FOLLOW_UP is refused for good and not held`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, refusedError()) }
        assertEquals(TrackState.Refused(word(BodyAnswer.WORSE)), t.view.tracks[spot])
        assertFalse(t.view.heldKeys.contains(spot), "a refused answer is not held")
        assertNull(t.view.picked[spot], "back to the stored word, there is none")
    }

    @Test
    fun `a 409 with another code is a failed save with Opnieuw`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.HTTP, 409, "SOMETHING_ELSE")) }
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = false), t.view.tracks[spot])
        assertTrue(t.view.heldKeys.contains(spot))
    }

    @Test
    fun `a 500 is a failed save with Opnieuw`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.HTTP, 500, "BOOM")) }
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = false), t.view.tracks[spot])
    }

    @Test
    fun `no connection is a failed save with Opnieuw that names the cause`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = false, offline = true), t.view.tracks[spot])
        // the line passes the cause on, on the card and on a page
        assertEquals(CheckinLine.Failed(word(BodyAnswer.WORSE), retrying = false, offline = true), CheckinCard.spotLine(t.view, spot, provisional = false))
        assertEquals(CheckinLine.Failed(word(BodyAnswer.WORSE), retrying = false, offline = true), CheckinCard.pageSpotLine(t.view, spot, provisional = false, hasAnswer = false))
        // "Opnieuw" reaches the server this time and it answers an error: the cause is another one now
        t.saver.retry(spot); runCurrent()
        with(t) { fail(1, ApiException(ApiException.Kind.HTTP, 500, "BOOM")) }
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = false), t.view.tracks[spot])
    }

    @Test
    fun `an unreadable answer is no missing connection`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.INVALID_RESPONSE, 200)) }
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = false), t.view.tracks[spot])
    }

    @Test
    fun `a time-out is a failed save and never refused`() = runTest {
        val t = H(this, emptyMap(), spot, hang = true)
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        advanceTimeBy(CheckinSaver.SAVE_TIMEOUT_MS + 100); runCurrent()
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = false, offline = true), t.view.tracks[spot])
    }

    @Test
    fun `a re-read that comes while a save runs waits for it and a refusal then ends it without Meegenomen`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        advanceTimeBy(2000); runCurrent()
        assertEquals(0, t.rereads, "no re-read while a save runs")
        with(t) { fail(0, refusedError()) }
        runCurrent()
        assertFalse(t.view.complete, "a refused answer never says Meegenomen")
    }

    @Test
    fun `Opnieuw cannot be used on a refused answer and a new tap sends again`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, refusedError()) }
        t.saver.retry(spot); runCurrent()
        assertEquals(1, t.sent.size, "Opnieuw does nothing on a refusal")
        t.saver.tap(spot, word(BodyAnswer.BETTER)); runCurrent()
        assertEquals(listOf(word(BodyAnswer.WORSE), word(BodyAnswer.BETTER)), t.sent)
        assertEquals(TrackState.Pending, t.view.tracks[spot])
    }

    @Test
    fun `a tap that waited behind a refused answer is dropped`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); t.saver.tap(spot, word(BodyAnswer.BETTER)); runCurrent()
        with(t) { fail(0, refusedError()) }
        assertEquals(1, t.sent.size)
        assertEquals(TrackState.Refused(word(BodyAnswer.WORSE)), t.view.tracks[spot])
    }

    @Test
    fun `a new visit is without the refusal`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, refusedError()) }
        t.saver.attach("visit 2", { listOf(spot) }, { true })
        assertNull(t.view.tracks[spot])
    }

    @Test
    fun `endRefusals ends a refusal and keeps a failure`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, refusedError()) }
        t.saver.endRefusals()
        assertNull(t.view.tracks[spot], "the refusal is the last visit's")
        t.saver.tap(spot, word(BodyAnswer.BETTER)); runCurrent()
        with(t) { fail(1, ApiException(ApiException.Kind.HTTP, 500, "BOOM")) }
        t.saver.endRefusals()
        assertEquals(TrackState.Failed(word(BodyAnswer.BETTER), retrying = false), t.view.tracks[spot])
    }

    @Test
    fun `a refusal plans the re-read after the wait like a stored answer`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, refusedError()) }
        advanceTimeBy(1100); runCurrent()
        assertEquals(0, t.rereads, "not before the 1.2 s wait")
        advanceTimeBy(200); runCurrent()
        assertEquals(1, t.rereads, "the re-read runs after the wait")
        assertFalse(t.view.complete, "a refused answer never says Meegenomen")
    }

    @Test
    fun `a failure that is not a refusal plans no re-read`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.HTTP, 500, "BOOM")) }
        settle()
        assertEquals(0, t.rereads)
    }

    @Test
    fun `a failure is kept into a new visit`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.HTTP, 500, "BOOM")) }
        t.saver.attach("visit 2", { listOf(spot) }, { true })
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = false), t.view.tracks[spot])
    }

    // ---- the action table: columns runs or waits | failed | Opnieuw under way | stored ----

    @Test
    fun `table another word while it runs selects that word and sends it last`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); t.saver.tap(spot, word(BodyAnswer.SAME)); runCurrent()
        assertEquals(word(BodyAnswer.SAME), t.view.picked[spot])
        with(t) { ok(0) }
        assertEquals(listOf(word(BodyAnswer.WORSE), word(BodyAnswer.SAME)), t.sent)
    }

    @Test
    fun `table another word after a failure takes the line away and sends that word`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        t.saver.tap(spot, word(BodyAnswer.BETTER)); runCurrent()
        assertEquals(TrackState.Pending, t.view.tracks[spot])
        assertEquals(word(BodyAnswer.BETTER), t.sent.last())
    }

    @Test
    fun `table another word while Opnieuw is under way is the waiting tap that is sent next`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        t.saver.retry(spot); runCurrent()
        t.saver.tap(spot, word(BodyAnswer.SAME)); runCurrent()
        with(t) { ok(1) }
        assertEquals(listOf(word(BodyAnswer.WORSE), word(BodyAnswer.WORSE), word(BodyAnswer.SAME)), t.sent)
    }

    @Test
    fun `table another word on a stored answer sends that word`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { ok(0) }
        t.saver.tap(spot, word(BodyAnswer.GONE)); runCurrent()
        assertEquals(word(BodyAnswer.GONE), t.sent.last())
        assertEquals(word(BodyAnswer.GONE), t.view.picked[spot])
    }

    @Test
    fun `table the answer lands and Weg too selects the word with the saved line`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.GONE)); runCurrent()
        with(t) { ok(0) }
        assertEquals(word(BodyAnswer.GONE), t.view.picked[spot])
        assertEquals(TrackState.Saved, t.view.tracks[spot])
    }

    @Test
    fun `table after the page read again a running save stays and a stored one stays selected`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        val at = t.saver.readStarted()
        t.saver.serve(mapOf(spot to word(BodyAnswer.SAME)), at)
        assertEquals(word(BodyAnswer.WORSE), t.view.picked[spot], "a running track takes no served answer")
        with(t) { ok(0) }
        assertEquals(word(BodyAnswer.WORSE), t.view.picked[spot])
        assertEquals(TrackState.Saved, t.view.tracks[spot])
    }

    @Test
    fun `table after the page read again a failed save keeps the stored word and the line`() = runTest {
        val t = h(mapOf(spot to word(BodyAnswer.SAME)))
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        t.saver.serve(mapOf(spot to word(BodyAnswer.SAME)), t.saver.readStarted())
        assertEquals(word(BodyAnswer.SAME), t.view.picked[spot])
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = false, offline = true), t.view.tracks[spot])
    }

    @Test
    fun `table after the page read again Opnieuw under way stays under way`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        t.saver.retry(spot); runCurrent()
        t.saver.serve(mapOf(spot to word(BodyAnswer.SAME)), t.saver.readStarted())
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = true, offline = true), t.view.tracks[spot])
    }

    @Test
    fun `table after the page read again a stored Weg stays with its saved line`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.GONE)); runCurrent()
        with(t) { ok(0) }
        t.saver.serve(mapOf(spot to word(BodyAnswer.GONE)), t.saver.readStarted())
        assertEquals(word(BodyAnswer.GONE), t.view.picked[spot])
        assertEquals(TrackState.Saved, t.view.tracks[spot])
    }

    @Test
    fun `table it fails goes back to the stored word with the failed line and a failure while it fails again keeps the line`() = runTest {
        val t = h(mapOf(spot to word(BodyAnswer.SAME)))
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.HTTP, 500, "BOOM")) }
        assertEquals(word(BodyAnswer.SAME), t.view.picked[spot])
        t.saver.retry(spot); runCurrent()
        with(t) { fail(1, ApiException(ApiException.Kind.HTTP, 500, "BOOM")) }
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = false), t.view.tracks[spot])
    }

    @Test
    fun `table it is refused for good goes back to the stored word and a second refusal keeps the sentence`() = runTest {
        val t = h(mapOf(spot to word(BodyAnswer.SAME)))
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, refusedError()) }
        assertEquals(word(BodyAnswer.SAME), t.view.picked[spot])
        assertEquals(TrackState.Refused(word(BodyAnswer.WORSE)), t.view.tracks[spot])
        t.saver.tap(spot, word(BodyAnswer.BETTER)); runCurrent()
        with(t) { fail(1, refusedError()) }
        assertEquals(TrackState.Refused(word(BodyAnswer.BETTER)), t.view.tracks[spot])
    }

    @Test
    fun `table away and back keeps the running track open with the tapped word`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        t.saver.attach("visit 2", { listOf(spot) }, { true })
        assertEquals(word(BodyAnswer.WORSE), t.view.picked[spot])
        assertEquals(TrackState.Pending, t.view.tracks[spot])
    }

    @Test
    fun `table away and back when it fails meanwhile shows the stored word and the failed line`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        t.saver.attach("visit 2", { listOf(spot) }, { true })
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = false, offline = true), t.view.tracks[spot])
        assertNull(t.view.picked[spot])
    }

    @Test
    fun `table away and back with Opnieuw under way keeps the line not usable`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        t.saver.retry(spot); runCurrent()
        t.saver.attach("visit 2", { listOf(spot) }, { true })
        assertEquals(TrackState.Failed(word(BodyAnswer.WORSE), retrying = true, offline = true), t.view.tracks[spot])
    }

    @Test
    fun `table away and back after it stored loses the saved line and keeps the word`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { ok(0) }
        assertEquals(TrackState.Saved, t.view.tracks[spot])
        t.saver.attach("visit 2", { listOf(spot) }, { true })
        assertNull(t.view.tracks[spot], "the Opgeslagen line is the visit's")
        assertEquals(word(BodyAnswer.WORSE), t.view.picked[spot])
    }

    @Test
    fun `table another screen is the same queue so the word and the line are the same`() = runTest {
        val t = h()
        // the spot page, the body page and the card all tap this one queue
        t.saver.tap(spot, word(BodyAnswer.BETTER)); runCurrent()
        with(t) { ok(0) }
        val other = t.view
        assertEquals(word(BodyAnswer.BETTER), other.picked[spot])
        assertEquals(TrackState.Saved, other.tracks[spot])
    }

    @Test
    fun `table another screen with a failure shows the stored word and the failed line`() = runTest {
        val t = h(mapOf(spot to word(BodyAnswer.SAME)))
        t.saver.tap(spot, word(BodyAnswer.BETTER)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        assertEquals(word(BodyAnswer.SAME), t.view.picked[spot])
        assertTrue(t.view.tracks[spot] is TrackState.Failed)
    }

    @Test
    fun `table a later status with the same answer changes nothing on a stored track and keeps a failed line`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        val failed = t.view
        t.saver.serve(emptyMap(), t.saver.readStarted())
        assertEquals(failed, t.view)
    }

    @Test
    fun `table a later status with another answer takes the line away and selects that answer`() = runTest {
        val t = h(mapOf(spot to word(BodyAnswer.SAME)))
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        t.saver.serve(mapOf(spot to word(BodyAnswer.BETTER)), t.saver.readStarted())
        assertEquals(word(BodyAnswer.BETTER), t.view.picked[spot])
        assertNull(t.view.tracks[spot])
    }

    @Test
    fun `table a later status with another answer on a stored track selects that answer`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { ok(0) }
        t.saver.serve(mapOf(spot to word(BodyAnswer.BETTER)), t.saver.readStarted())
        assertEquals(word(BodyAnswer.BETTER), t.view.picked[spot])
    }

    @Test
    fun `table a status that started earlier changes nothing`() = runTest {
        val t = h()
        val early = t.saver.readStarted()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { ok(0) }
        t.saver.serve(mapOf(spot to word(BodyAnswer.BETTER)), early)
        assertEquals(word(BodyAnswer.WORSE), t.view.picked[spot])
    }

    @Test
    fun `table a status that no longer lists the spot leaves the queue's track as it was`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { ok(0) }
        t.saver.serve(emptyMap(), t.saver.readStarted())
        assertEquals(word(BodyAnswer.WORSE), t.view.picked[spot])
        assertEquals(TrackState.Saved, t.view.tracks[spot])
    }

    @Test
    fun `table app closed means a new queue that knows nothing so the spot is asked again`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        val fresh = h()
        assertNull(fresh.view.tracks[spot])
        assertNull(fresh.view.picked[spot])
        assertTrue(fresh.view.heldKeys.isEmpty())
    }

    @Test
    fun `table a new day or a log-out ends it and nothing waiting is sent and the line goes`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); t.saver.tap(spot, word(BodyAnswer.SAME)); runCurrent()
        t.mayStart = false
        with(t) { ok(0) }
        settle()
        assertEquals(1, t.sent.size, "the waiting tap is never sent")
        assertEquals(0, t.rereads)
        t.saver.tap(spot, word(BodyAnswer.BETTER)); runCurrent()
        assertEquals(1, t.sent.size, "an ended queue takes no tap")
    }

    @Test
    fun `table a log-out while it fails ends the queue and sends nothing`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.WORSE)); t.saver.tap(spot, word(BodyAnswer.SAME)); runCurrent()
        t.mayStart = false
        with(t) { fail(0, ApiException(ApiException.Kind.NETWORK)) }
        assertEquals(1, t.sent.size)
    }

    @Test
    fun `a refusal blocks Meegenomen even when everything else is stored`() = runTest {
        val t = h()
        t.saver.tap(spot, word(BodyAnswer.SAME)); runCurrent()
        with(t) { ok(0) }
        t.saver.tap(spot, word(BodyAnswer.WORSE)); runCurrent()
        with(t) { fail(1, refusedError()) }
        settle()
        assertTrue(t.rereads >= 1, "the re-read ran")
        assertFalse(t.view.complete)
    }
}
