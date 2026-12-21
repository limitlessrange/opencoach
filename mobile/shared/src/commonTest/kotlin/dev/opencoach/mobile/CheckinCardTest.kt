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
import dev.opencoach.mobile.text.AllSpotsRow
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
    fun `a spot of day 1 does not count toward the three of the all-spots row`() {
        val dayOne = Spot("hip", BodyKind.STIFF, BodySeverity.MILD, since = base.date, day = 1, answeredToday = false)
        val twoDue = status(listOf(spot("knee"), spot("calf"), dayOne))
        val asked = CheckinCard.questions(twoDue, expanded = false).count { it.isSpot }
        assertEquals(2, asked, "the day-1 spot is asked nowhere")
        assertFalse(AllSpotsRow.stands(asked, asked, emptySet(), doneAtStart = false, collapsed = false), "two due spots and a day-1 spot: no row")
        val threeDue = status(listOf(spot("knee"), spot("calf"), spot("hip")))
        val three = CheckinCard.questions(threeDue, expanded = false).count { it.isSpot }
        assertTrue(AllSpotsRow.stands(three, three, emptySet(), doneAtStart = false, collapsed = false))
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

    // ---- BL-233: a held answer is always on screen ----

    private val failedKnee = TrackState.Failed(CheckinAnswer.Spot(BodyAnswer.WORSE), retrying = false)

    @Test
    fun `held keys are the tracks that run wait or failed and nothing else`() {
        val v = view(tracks = mapOf("energy" to TrackState.Saved, "knee" to TrackState.Pending, "calf" to failedKnee))
        assertEquals(setOf("knee", "calf"), v.heldKeys)
    }

    @Test
    fun `a visit that starts with something held asks what Wijzig asks`() {
        val s = status(listOf(spot("knee", answered = true), spot("ankle")), done = true, energy = 3, answers = listOf(SpotAnswer("knee", BodyAnswer.SAME)))
        fun asked(held: Set<String>) = CheckinCard.questions(s, CheckinCard.expanded(doneAtStart = false, collapsed = false, heldAtStart = held)).map { it.key }
        assertEquals(listOf("energy", "ankle"), asked(emptySet()), "nothing held: the normal start")
        assertEquals(listOf("energy", "knee", "ankle"), asked(setOf("knee")))
        assertEquals(listOf("energy", "knee", "ankle"), asked(setOf("energy")), "energy held: the same")
        assertTrue(CheckinCard.expanded(doneAtStart = true, collapsed = false, heldAtStart = emptySet()), "Wijzig")
        assertFalse(CheckinCard.expanded(doneAtStart = true, collapsed = true, heldAtStart = emptySet()))
    }

    @Test
    fun `Wijzig asks a spot answered Weg today that the status no longer lists and a plain start does not`() {
        val s = status(emptyList(), done = true, energy = 3, answers = listOf(SpotAnswer("knee", BodyAnswer.GONE)))
        val wijzig = CheckinCard.questions(s, expanded = true)
        assertEquals(listOf("energy", "knee"), wijzig.map { it.key })
        assertTrue(wijzig.last().nameOnly)
        assertNull(wijzig.last().spot)
        assertEquals(CheckinAnswer.Spot(BodyAnswer.GONE), CheckinCard.stored(s)["knee"], "its answer is selected")
        assertEquals(emptyList(), CheckinCard.questions(s, expanded = false))
        assertFalse(wijzig.first().isSpot)
        assertEquals(1, CheckinCard.spotsLink(wijzig, opened = false), "name-only counts as a spot behind the link")
    }

    @Test
    fun `a spot held later is added at the end once and a name only when the status does not list it`() {
        val s = status(listOf(spot("knee"), spot("ankle")))
        val base = CheckinCard.questions(s, expanded = false)
        assertEquals(base, CheckinCard.withHeld(base, s, emptySet()), "nothing held: nothing added")
        assertEquals(base, CheckinCard.withHeld(base, s, listOf("energy", "knee")), "energy and a spot already asked add nothing")
        val withGone = CheckinCard.withHeld(base, s, listOf("shoulder", "shoulder"))
        assertEquals(listOf("energy", "knee", "ankle", "shoulder"), withGone.map { it.key })
        assertTrue(withGone.last().nameOnly)
        val listed = status(listOf(spot("knee"), spot("calf", answered = true)), done = true, energy = 3)
        val plain = CheckinCard.questions(listed, expanded = false)
        assertEquals(listOf("energy", "knee"), plain.map { it.key })
        val added = CheckinCard.withHeld(plain, listed, listOf("calf")).last()
        assertEquals("calf", added.key)
        assertEquals("calf", added.spot?.part, "a listed spot keeps its row")
        assertFalse(added.nameOnly)
    }

    @Test
    fun `the spots stand open once a spot is held and energy held opens none`() {
        assertFalse(CheckinCard.spotsOpen(opened = false, heldInVisit = emptyList()))
        assertFalse(CheckinCard.spotsOpen(opened = false, heldInVisit = listOf("energy")))
        assertTrue(CheckinCard.spotsOpen(opened = false, heldInVisit = listOf("knee")))
        assertTrue(CheckinCard.spotsOpen(opened = true, heldInVisit = emptyList()))
    }

    @Test
    fun `a page selects the queue word else the served answer and shows a failure only for its own part`() {
        val v = view(picked = mapOf("knee" to CheckinAnswer.Spot(BodyAnswer.WORSE)), tracks = mapOf("knee" to failedKnee))
        assertEquals(BodyAnswer.WORSE, CheckinCard.pickedSpot(v, "knee", BodyAnswer.SAME), "the queue's word wins")
        assertEquals(BodyAnswer.SAME, CheckinCard.pickedSpot(v, "ankle", BodyAnswer.SAME), "no queue word: as served")
        assertNull(CheckinCard.pickedSpot(v, "ankle", null))
        assertEquals(failedKnee, CheckinCard.failedSpot(v, "knee"))
        assertNull(CheckinCard.failedSpot(v, "ankle"))
        assertNull(CheckinCard.failedSpot(view(tracks = mapOf("knee" to TrackState.Pending)), "knee"))
    }

    @Test
    fun `the energy row reserves the short stored line beside the spots link and the long one without it`() {
        assertEquals(listOf(CheckinLine.Counts, CheckinLine.SavedShort), CheckinCard.energyReserve(provisional = false, spotsLink = true, asksAtStart = true))
        assertEquals(listOf(CheckinLine.Provisional, CheckinLine.SavedShort), CheckinCard.energyReserve(provisional = true, spotsLink = true, asksAtStart = true))
        assertEquals(listOf(CheckinLine.Counts, CheckinLine.Saved(false)), CheckinCard.energyReserve(provisional = false, spotsLink = false, asksAtStart = true))
        assertEquals(listOf(CheckinLine.Provisional, CheckinLine.Saved(true)), CheckinCard.energyReserve(provisional = true, spotsLink = false, asksAtStart = true))
        assertEquals(listOf(CheckinLine.Saved(true)), CheckinCard.spotReserve(provisional = true))
    }

    @Test
    fun `a visit that starts with the energy stored keeps no room for the line before a tap`() {
        assertEquals(listOf(CheckinLine.SavedShort), CheckinCard.energyReserve(provisional = false, spotsLink = true, asksAtStart = false))
        assertEquals(listOf(CheckinLine.Saved(true)), CheckinCard.energyReserve(provisional = true, spotsLink = false, asksAtStart = false))
    }

    @Test
    fun `a visit starts with the line before the tap only when the row itself shows Counts or Provisional`() {
        assertTrue(CheckinCard.asksAtStart(view(), provisional = false, askAtStart = false))
        assertTrue(CheckinCard.asksAtStart(view(), provisional = true, askAtStart = false))
        assertFalse(CheckinCard.asksAtStart(view(), provisional = false, askAtStart = true), "the CHECKIN call starts with the empty line")
        assertFalse(CheckinCard.asksAtStart(view(mapOf("energy" to e2), mapOf("energy" to TrackState.Failed(e2, false))), provisional = false, askAtStart = false), "a failed line")
    }

    @Test
    fun `a tap the status does not hold yet shows the stored line at the start so no room for Telt mee is kept`() {
        // Case A: tapped, left Vandaag, back before the re-read: the queue holds the energy (Saved), the status does not.
        assertFalse(CheckinCard.asksAtStart(view(mapOf("energy" to e2), mapOf("energy" to TrackState.Saved)), provisional = false, askAtStart = false))
        assertFalse(CheckinCard.asksAtStart(view(mapOf("energy" to e2)), provisional = false, askAtStart = false), "stored before the visit")
    }

    @Test
    fun `a changed tap still pending at the start shows Telt mee so its room is kept even though the status holds an energy`() {
        // Case B: the status holds an energy, a changed tap is Pending; the row shows Counts, which the saved line replaces.
        assertTrue(CheckinCard.asksAtStart(view(mapOf("energy" to e2), mapOf("energy" to TrackState.Pending)), provisional = false, askAtStart = false))
        assertTrue(CheckinCard.asksAtStart(view(mapOf("energy" to e2), mapOf("energy" to TrackState.Pending)), provisional = true, askAtStart = false))
    }

    @Test
    fun `a CHECKIN call never says Meegenomen`() {
        assertFalse(CheckinCard.mayComplete(checkinAtStart = true))
        assertTrue(CheckinCard.mayComplete(checkinAtStart = false))
    }
}
