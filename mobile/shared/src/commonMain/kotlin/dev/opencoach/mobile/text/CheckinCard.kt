package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.Spot
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.state.CheckinAnswer
import dev.opencoach.mobile.state.SaverView
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.state.TrackState

/** One question of a visit to the check-in card: the energy track ([spot] null) or a sore spot's follow-up. */
data class CheckinQuestion(val key: String, val spot: Spot?) {
    /** A sore spot's follow-up (also the name-only one); the energy track is not. */
    val isSpot: Boolean get() = key != TodayStore.ENERGY

    /**
     * A spot the status does not list as open (answered "Weg", or its rating removed) that is held or answered today: drawn with its name,
     * "t.o.v. gisteren", track and line, and no mark, kind, day or rail (v5 section 13.5).
     */
    val nameOnly: Boolean get() = isSpot && spot == null
}

/** What the card's status line, or a spot's own line, says. The words are the client's ([dev.opencoach.mobile.ui.i18n]); this is which one. */
sealed interface CheckinLine {
    /** Nothing, but the line stands there at its full height (no jump while answering). */
    data object Empty : CheckinLine
    /** `checkin.counts`. */
    data object Counts : CheckinLine
    /** `checkin.provisional`. */
    data object Provisional : CheckinLine
    /** "✓ " + `checkin.saved`, or `checkin.savedProvisional`. */
    data class Saved(val provisional: Boolean) : CheckinLine
    /** "✓ " + `checkin.savedShort`. */
    data object SavedShort : CheckinLine
    /** "✓ " + "Meegenomen · je advies blijft/is nu {Rustige dag}"; [changed] = the call is another one than at the start of the visit. */
    data class Taken(val changed: Boolean) : CheckinLine
    /** `checkin.failed` with the lost answer + " · Opnieuw"; [retrying]: Opnieuw has been tapped and has no answer yet. */
    data class Failed(val answer: CheckinAnswer, val retrying: Boolean) : CheckinLine
}

/**
 * The decisions of the check-in card on Vandaag (design v5 section 13.5), with no screen in them: which questions the visit holds, which
 * answers the server already has, which line says what, and whether the link to the sore spots shows. [dev.opencoach.mobile.state.CheckinSaver]
 * holds the order of saving; this holds what the card makes of it. The web's `CheckInPanel.tsx` makes the same decisions.
 */
object CheckinCard {
    /** `verdict.provisional` as served (the web reads it too); not worked out from the night. */
    fun provisional(status: Status): Boolean = status.verdict.provisional

    /**
     * The questions of THIS visit, fixed at its start: answering never removes one (D5: no height change while answering). Energy stands
     * while it is open, and also while spots are due with its stored word selected; [expanded] ("Wijzig") asks everything again. Empty =
     * nothing to ask: the card is the collapsed "Meegenomen" line.
     */
    fun questions(status: Status, expanded: Boolean): List<CheckinQuestion> {
        val spots = status.recovery.spots.filter { it.kind != BodyKind.UNKNOWN && (expanded || !it.answeredToday) }
        val energy = expanded || !status.verdict.checkin.done || spots.isNotEmpty()
        // "Wijzig" also asks a spot answered today that the status no longer lists as open ("Weg"): the server still takes a new answer.
        val listed = status.recovery.spots.map { it.part }.toSet()
        val gone = if (expanded) status.verdict.checkin.spotAnswers.map { it.part }.distinct().filter { it !in listed }.map { CheckinQuestion(it, null) } else emptyList()
        return (if (energy) listOf(CheckinQuestion(TodayStore.ENERGY, null)) else emptyList()) + spots.map { CheckinQuestion(it.part, it) } + gone
    }

    /**
     * Whether the visit asks the "Wijzig" [questions]: the answered card was opened, or the visit started while the queue held anything (the
     * energy track too; v5 section 13.5, "a held answer is always on screen").
     */
    fun expanded(doneAtStart: Boolean, collapsed: Boolean, heldAtStart: Set<String>): Boolean = (doneAtStart && !collapsed) || heldAtStart.isNotEmpty()

    /**
     * The visit's [base] questions plus every spot held during the visit ([held], in the order it became held) that is not among them,
     * added at the end. Nothing is ever taken away within a visit. A held spot that the status lists gets its row; one it does not list is
     * name-only.
     */
    fun withHeld(base: List<CheckinQuestion>, status: Status, held: Collection<String>): List<CheckinQuestion> {
        val have = base.map { it.key }.toSet()
        val extra = held.filter { it != TodayStore.ENERGY && it !in have }.distinct().map { part ->
            CheckinQuestion(part, status.recovery.spots.firstOrNull { it.part == part && it.kind != BodyKind.UNKNOWN })
        }
        return base + extra
    }

    /** The due spots stand open: opened by the link, or because a spot was held in this visit (its track and line must be on screen). */
    fun spotsOpen(opened: Boolean, heldInVisit: Collection<String>): Boolean = opened || heldInVisit.any { it != TodayStore.ENERGY }

    /** What the server holds for today: the energy step and every spot answer; the card starts with these selected. */
    fun stored(status: Status): Map<String, CheckinAnswer> {
        val answers = linkedMapOf<String, CheckinAnswer>()
        status.verdict.checkin.energy?.let { answers[TodayStore.ENERGY] = CheckinAnswer.Energy(it) }
        status.verdict.checkin.spotAnswers.forEach { answers[it.part] = CheckinAnswer.Spot(it.answer) }
        return answers
    }

    /** How many due spots the link "Nog 3 plekken ›" names; null = no link (all of them are open, or none is due). */
    fun spotsLink(questions: List<CheckinQuestion>, opened: Boolean): Int? = questions.count { it.isSpot }.takeIf { !opened && it > 0 }

    /** The status line under the five words (the energy track's own line). */
    fun energyLine(view: SaverView, provisional: Boolean, askAtStart: Boolean, spotsLink: Boolean, callChanged: Boolean): CheckinLine {
        val track = view.tracks[TodayStore.ENERGY]
        return when {
            view.complete -> CheckinLine.Taken(callChanged)
            track is TrackState.Failed -> CheckinLine.Failed(track.value, track.retrying)
            // Stored before this visit (no track state) or saved in it: "Opgeslagen"; the long form only when the spots link is not beside it.
            view.picked.containsKey(TodayStore.ENERGY) && track != TrackState.Pending ->
                if (track == TrackState.Saved && !spotsLink) CheckinLine.Saved(provisional) else CheckinLine.SavedShort
            askAtStart -> CheckinLine.Empty
            provisional -> CheckinLine.Provisional
            else -> CheckinLine.Counts
        }
    }

    /** A spot's own line under its track (reserved from the moment the track is open). */
    fun spotLine(view: SaverView, key: String, provisional: Boolean): CheckinLine = when (val track = view.tracks[key]) {
        TrackState.Saved -> CheckinLine.Saved(provisional)
        is TrackState.Failed -> CheckinLine.Failed(track.value, track.retrying)
        else -> CheckinLine.Empty
    }

    /**
     * The word selected on a spot's track on a PAGE (the spot page, the body page): the queue's picked word, else the answer as served.
     * The page keeps no copy of a tap.
     */
    fun pickedSpot(view: SaverView, part: String, served: BodyAnswer?): BodyAnswer? = (view.picked[part] as? CheckinAnswer.Spot)?.answer ?: served

    /** The failed save of [part] to show under its track on a page ("Niet opgeslagen" + "Opnieuw"), or null. */
    fun failedSpot(view: SaverView, part: String): TrackState.Failed? = view.tracks[part] as? TrackState.Failed

    /** "is nu" instead of "blijft": the call is another one than the one the visit started with (and there is one to name). */
    fun callChanged(atStart: CallLevel?, now: CallLevel?, word: String?): Boolean = word != null && now != atStart

    /**
     * "Opnieuw" stored the answer: the focus goes to the track, but only when it was still on "Opnieuw" (the button is gone, so the page
     * has it); a person who moved on is not pulled back. Failed again: nowhere, the focus stays on "Opnieuw".
     */
    fun focusTrackAfterRetry(wasOnRetry: Boolean, track: TrackState?): Boolean = wasOnRetry && track == TrackState.Saved

    /** The tracks whose last save failed and is not being sent again right now. */
    fun failedTracks(view: SaverView): Set<String> =
        view.tracks.filterValues { it is TrackState.Failed && !it.retrying }.keys

    /** The error haptic plays once per failed save: when a track is in [now] that was not in [before] (a second track too; "Opnieuw" failing again). */
    fun newFailure(before: Set<String>, now: Set<String>): Boolean = (now - before).isNotEmpty()

    /**
     * Whether the card stands open (v5 section 13.5): it was not complete when the visit started, or "Wijzig" opened it, or the day's queue
     * holds a save that is running, waiting or failed ([held], latched for the visit) even when the served status says all is answered.
     */
    fun open(doneAtStart: Boolean, wijzig: Boolean, held: Boolean): Boolean = !doneAtStart || wijzig || held

    /** Which words the card has no "Meegenomen" for: a CHECKIN call (the headline above already is the check-in, ADR 0033 D92). */
    fun mayComplete(checkinAtStart: Boolean): Boolean = !checkinAtStart
}
