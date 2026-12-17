package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.Spot
import dev.opencoach.mobile.api.SpotAnswer
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.StatusCheckin
import dev.opencoach.mobile.state.CheckinAnswer
import dev.opencoach.mobile.state.SaverView
import dev.opencoach.mobile.state.TrackState
import dev.opencoach.mobile.text.CheckinCard
import dev.opencoach.mobile.text.CheckinLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The decisions of the check-in card (design v5 section 13.5) as pure rules: which questions a visit holds, what the server already has,
 * which line says what. The screen draws what these say; its tests only prove the drawing follows them.
 */
class CheckinCardTest {
    private val base = ApiJson.decodeFromString<Status>(Fixtures.status)
    private fun spot(part: String, answered: Boolean = false, kind: BodyKind = BodyKind.STIFF) =
        Spot(part, kind, BodySeverity.MILD, since = "2026-11-20", day = 3, answeredToday = answered)

    private fun status(spots: List<Spot> = emptyList(), done: Boolean = false, energy: Int? = null, answers: List<SpotAnswer> = emptyList(), provisional: Boolean = false) =
        base.copy(
            recovery = base.recovery.copy(spots = spots),
            verdict = base.verdict.copy(provisional = provisional, checkin = StatusCheckin(done = done, energy = energy, spotAnswers = answers)),
        )

    private fun view(picked: Map<String, CheckinAnswer> = emptyMap(), tracks: Map<String, TrackState> = emptyMap(), complete: Boolean = false) = SaverView(picked, tracks, complete)
    private val e2 = CheckinAnswer.Energy(2)

    @Test
    fun `an open check-in asks energy and every due spot and leaves out an unknown one`() {
        val s = status(listOf(spot("knee"), spot("calf"), spot("neck", kind = BodyKind.UNKNOWN)))
        assertEquals(listOf("energy", "knee", "calf"), CheckinCard.questions(s, expanded = false).map { it.key })
    }

    @Test
    fun `energy already stored and spots due still asks the energy track with its word selected`() {
        val s = status(listOf(spot("knee")), done = true, energy = 4)
        assertEquals(listOf("energy", "knee"), CheckinCard.questions(s, expanded = false).map { it.key })
        assertEquals(CheckinAnswer.Energy(4), CheckinCard.stored(s)["energy"])
    }

    @Test
    fun `everything answered asks nothing so the card is the collapsed line and Wijzig asks it all again`() {
        val s = status(listOf(spot("knee", answered = true)), done = true, energy = 4, answers = listOf(SpotAnswer("knee", BodyAnswer.SAME)))
        assertEquals(emptyList(), CheckinCard.questions(s, expanded = false))
        assertEquals(listOf("energy", "knee"), CheckinCard.questions(s, expanded = true).map { it.key })
        assertEquals(mapOf("energy" to CheckinAnswer.Energy(4), "knee" to CheckinAnswer.Spot(BodyAnswer.SAME)), CheckinCard.stored(s))
    }

    @Test
    fun `nothing stored selects nothing`() {
        assertEquals(emptyMap(), CheckinCard.stored(status()))
    }

    @Test
    fun `the link names all due spots and goes once they are open or when none is due`() {
        val qs = CheckinCard.questions(status(listOf(spot("a"), spot("b"), spot("c"))), expanded = false)
        assertEquals(3, CheckinCard.spotsLink(qs, opened = false))
        assertNull(CheckinCard.spotsLink(qs, opened = true))
        assertNull(CheckinCard.spotsLink(CheckinCard.questions(status(), expanded = false), opened = false))
    }

    @Test
    fun `provisional follows the served field and nothing else`() {
        assertTrue(CheckinCard.provisional(status(provisional = true)))
        assertFalse(CheckinCard.provisional(status(provisional = false)))
        // the night PENDING or MISSING alone says nothing: only verdict.provisional does
        val pending = base.copy(night = base.night.copy(status = dev.opencoach.mobile.api.NightStatus.MISSING))
        assertEquals(pending.verdict.provisional, CheckinCard.provisional(pending))
    }

    private fun energy(v: SaverView, provisional: Boolean = false, ask: Boolean = false, link: Boolean = false, changed: Boolean = false) =
        CheckinCard.energyLine(v, provisional, ask, link, changed)

    @Test
    fun `first view says what a tap does and the provisional words when the advice is provisional`() {
        assertEquals(CheckinLine.Counts, energy(view()))
        assertEquals(CheckinLine.Provisional, energy(view(), provisional = true))
    }

    @Test
    fun `when the headline itself asks the status line is empty`() {
        assertEquals(CheckinLine.Empty, energy(view(), ask = true))
    }

    @Test
    fun `a tap under way keeps the first line and a stored tap says Opgeslagen in its long form`() {
        val picked = mapOf("energy" to e2)
        assertEquals(CheckinLine.Counts, energy(view(picked, mapOf("energy" to TrackState.Pending))))
        assertEquals(CheckinLine.Saved(false), energy(view(picked, mapOf("energy" to TrackState.Saved))))
        assertEquals(CheckinLine.Saved(true), energy(view(picked, mapOf("energy" to TrackState.Saved)), provisional = true))
    }

    @Test
    fun `beside the spots link a stored tap says only Opgeslagen`() {
        assertEquals(CheckinLine.SavedShort, energy(view(mapOf("energy" to e2), mapOf("energy" to TrackState.Saved)), link = true))
    }

    @Test
    fun `an answer from an earlier visit stands selected with the short Opgeslagen`() {
        assertEquals(CheckinLine.SavedShort, energy(view(mapOf("energy" to e2)), link = true))
    }

    @Test
    fun `a failed save names the lost answer and wins over the saved line`() {
        val failed = TrackState.Failed(CheckinAnswer.Energy(3), retrying = false)
        assertEquals(CheckinLine.Failed(CheckinAnswer.Energy(3), false), energy(view(mapOf("energy" to e2), mapOf("energy" to failed))))
        assertEquals(CheckinLine.Failed(CheckinAnswer.Energy(3), true), energy(view(tracks = mapOf("energy" to failed.copy(retrying = true)))))
    }

    @Test
    fun `everything stored after the re-read says Meegenomen and the call changing says is nu`() {
        val done = view(mapOf("energy" to e2), mapOf("energy" to TrackState.Saved), complete = true)
        assertEquals(CheckinLine.Taken(false), energy(done))
        assertEquals(CheckinLine.Taken(true), energy(done, changed = true))
    }

    @Test
    fun `the own line of a spot is empty until it is answered then Opgeslagen or the failure`() {
        assertEquals(CheckinLine.Empty, CheckinCard.spotLine(view(), "knee", provisional = false))
        assertEquals(CheckinLine.Empty, CheckinCard.spotLine(view(tracks = mapOf("knee" to TrackState.Pending)), "knee", provisional = false))
        assertEquals(CheckinLine.Saved(false), CheckinCard.spotLine(view(tracks = mapOf("knee" to TrackState.Saved)), "knee", provisional = false))
        assertEquals(CheckinLine.Saved(true), CheckinCard.spotLine(view(tracks = mapOf("knee" to TrackState.Saved)), "knee", provisional = true))
        val lost = CheckinAnswer.Spot(BodyAnswer.WORSE)
        assertEquals(CheckinLine.Failed(lost, false), CheckinCard.spotLine(view(tracks = mapOf("knee" to TrackState.Failed(lost, false))), "knee", provisional = false))
    }

    @Test
    fun `the call is called changed only when there is a word to name and it differs from the start of the visit`() {
        assertTrue(CheckinCard.callChanged(CallLevel.NORMAL, CallLevel.EASY, "Rustige dag"))
        assertFalse(CheckinCard.callChanged(CallLevel.NORMAL, CallLevel.NORMAL, "Normale dag"))
        assertFalse(CheckinCard.callChanged(CallLevel.NORMAL, CallLevel.EASY, null))
    }

    @Test
    fun `focus goes back to the track only when Opnieuw had it and the answer was stored`() {
        assertTrue(CheckinCard.focusTrackAfterRetry(true, TrackState.Saved))
        assertFalse(CheckinCard.focusTrackAfterRetry(false, TrackState.Saved), "the person moved on")
        assertFalse(CheckinCard.focusTrackAfterRetry(true, TrackState.Failed(e2, retrying = false)), "failed again: stays on Opnieuw")
        assertFalse(CheckinCard.focusTrackAfterRetry(true, TrackState.Failed(e2, retrying = true)))
    }

    @Test
    fun `the error haptic plays once per failed save also for a second track and for Opnieuw failing again`() {
        val failed = TrackState.Failed(e2, retrying = false)
        val one = CheckinCard.failedTracks(view(tracks = mapOf("energy" to failed)))
        assertEquals(setOf("energy"), one)
        assertTrue(CheckinCard.newFailure(emptySet(), one), "the first failure")
        val two = CheckinCard.failedTracks(view(tracks = mapOf("energy" to failed, "knee" to failed)))
        assertTrue(CheckinCard.newFailure(one, two), "a second track fails while the first still shows")
        assertFalse(CheckinCard.newFailure(two, one), "a track that recovers plays nothing")
        assertFalse(CheckinCard.newFailure(one, one), "nothing new")
        val sending = CheckinCard.failedTracks(view(tracks = mapOf("energy" to failed.copy(retrying = true))))
        assertTrue(sending.isEmpty(), "Opnieuw sending is not a failed save")
        assertTrue(CheckinCard.newFailure(sending, one), "and failing again is one")
    }

    @Test
    fun `the card stays open while the queue holds a save that runs waits or failed even when the status says all is answered`() {
        val failed = TrackState.Failed(e2, retrying = false)
        assertTrue(view(tracks = mapOf("energy" to TrackState.Pending)).holds)
        assertTrue(view(tracks = mapOf("energy" to failed)).holds)
        assertFalse(view(tracks = mapOf("energy" to TrackState.Saved)).holds, "stored is not held")
        assertFalse(view().holds)
        assertFalse(CheckinCard.open(doneAtStart = true, wijzig = false, held = false), "answered before the visit: collapsed")
        assertTrue(CheckinCard.open(doneAtStart = true, wijzig = false, held = true), "a save held: open")
        assertTrue(CheckinCard.open(doneAtStart = true, wijzig = true, held = false), "Wijzig")
        assertTrue(CheckinCard.open(doneAtStart = false, wijzig = false, held = false), "not answered yet")
    }

    @Test
    fun `a CHECKIN call never says Meegenomen`() {
        assertFalse(CheckinCard.mayComplete(checkinAtStart = true))
        assertTrue(CheckinCard.mayComplete(checkinAtStart = false))
    }
}
