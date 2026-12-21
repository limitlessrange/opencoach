package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.state.CheckinAnswer
import dev.opencoach.mobile.state.SaverView
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.state.TrackState

/** What the all-spots row shows: the word selected in it (null = none) and the line under its title. */
data class AllSpotsState(val selected: BodyAnswer?, val line: CheckinLine)

/**
 * The all-spots row of the check-in card (design v5 section 13.5 "All sore spots in one tap", BL-264), with no screen in it: when it stands,
 * who is one of "all", what it shows of the spots, and where the page goes when it opens. The row has no answer of its own and sends no
 * request of its own: a tap in it is a tap on every spot's track, through the day's queue (`CheckinSaver`).
 */
object AllSpotsRow {
    /**
     * The row stands in a visit that STARTED with three or more spots, and is not the real "Wijzig" form (the answered card was opened, with
     * nothing held). A visit that starts with a SPOT save held (running, waiting or failed; the energy key counts for nothing) counts every
     * spot the card shows with its mark and day ([shownAtStart], also one stored meanwhile; a name-only spot is not counted); any other visit counts the spots asked without
     * an answer ([dueAtStart]).
     */
    fun stands(dueAtStart: Int, shownAtStart: Int, heldAtStart: Set<String>, doneAtStart: Boolean, collapsed: Boolean): Boolean {
        if (doneAtStart && !collapsed && heldAtStart.isEmpty()) return false
        val spotHeld = heldAtStart.any { it != TodayStore.ENERGY }
        return (if (spotHeld) shownAtStart else dueAtStart) >= MIN_SPOTS
    }

    const val MIN_SPOTS = 3

    /**
     * "All": the spots of the card that have their mark and day ([candidates]: key to whether it has them; a name-only row has not), without
     * the ones that left "all" ([leftAll]: refused for good at the last tap in the row).
     */
    fun members(candidates: List<Pair<String, Boolean>>, leftAll: Set<String>): List<String> =
        candidates.filter { (key, full) -> full && key !in leftAll }.map { it.first }

    /** The spots refused for good when the row is tapped: from that tap they are not one of "all" any more and the number goes down. */
    fun leavingAt(view: SaverView): Set<String> = view.tracks.filterValues { it is TrackState.Refused }.keys

    /**
     * What the row shows: a word is selected exactly when every one of [members] shows that word; the line follows the state table. A spot
     * not stored (failed, being sent again, or refused) is "not stored"; one under way keeps "one tap for all" until every answer is in.
     */
    fun state(members: List<String>, view: SaverView): AllSpotsState {
        val words = members.map { (view.picked[it] as? CheckinAnswer.Spot)?.answer }
        val selected = words.firstOrNull()?.takeIf { w -> words.all { it == w } }
        val n = members.size
        val failed = members.count { val t = view.tracks[it]; t is TrackState.Failed || t is TrackState.Refused }
        val underWay = members.any { view.tracks[it] == TrackState.Pending }
        val line = when {
            // The line waits for every save: "not saved" comes only when no spot is still under way (a first failure while others are pending keeps "one tap for all").
            failed > 0 && !underWay -> CheckinLine.AllFailed(failed)
            selected != null && members.all { view.tracks[it] == TrackState.Saved } -> CheckinLine.AllSaved(n)
            else -> CheckinLine.AllOnce(n)
        }
        return AllSpotsState(selected, line)
    }

    /**
     * The spots a tap on [word] answers: every one of [members], also one with another answer. A spot that already shows [word] with
     * nothing wrong (stored, or under way with it) is left as it is; a failed one is sent again.
     */
    fun targets(members: List<String>, view: SaverView, word: BodyAnswer): List<String> = members.filter { part ->
        val showing = (view.picked[part] as? CheckinAnswer.Spot)?.answer == word
        val t = view.tracks[part]
        !(showing && t !is TrackState.Failed)
    }

    /**
     * The lines whose room the row's line keeps at an accessibility size: the tallest of its four lines (one tap for all n, all n saved, n not
     * saved, one not saved), since the answers stand under it and never move when the line changes.
     */
    fun reserve(n: Int): List<CheckinLine> = listOf(CheckinLine.AllOnce(n), CheckinLine.AllSaved(n), CheckinLine.AllFailed(n), CheckinLine.AllFailed(1))

    /**
     * Whether an error vibration plays when the failed tracks go from [before] to [now]: one per tap in the row however many of its saves fail
     * ([fromRow]: the spots last tapped from the row; [rowBuzzed]: this row tap already vibrated), else one per failed save as before.
     */
    fun errorBuzz(before: Set<String>, now: Set<String>, fromRow: Set<String>, rowBuzzed: Boolean): Boolean {
        val fresh = now - before
        if (fresh.isEmpty()) return false
        return !(rowBuzzed && fresh.all { it in fromRow })
    }

    /** A spot tapped from the row keeps its own line silent: after a tap in the row only the row's line speaks. */
    fun silent(part: String, quiet: Set<String>): Boolean = part in quiet

    /**
     * How far the page moves up when the spots open, so that the row (with one or two spots: the first spot) with its answers stands at least
     * [margin] above the tab bar ([bottomClear]; the page runs under it). Never so far that its top leaves the page. At large text
     * ([titleToTop]) the title comes to the top instead. All in pixels of the page's own viewport; 0 = stays.
     */
    fun scrollDelta(rowTop: Float, rowBottom: Float, viewport: Float, bottomClear: Float, margin: Float, titleToTop: Boolean): Float {
        if (titleToTop) return maxOf(0f, rowTop - margin)
        val over = rowBottom - (viewport - bottomClear - margin)
        return maxOf(0f, minOf(over, rowTop - margin))
    }
}
