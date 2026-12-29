package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.Batteries
import dev.opencoach.mobile.api.BatteryExercise
import dev.opencoach.mobile.api.BatteryPart
import dev.opencoach.mobile.api.ExerciseState

// ADR 0035 section 12.12 (something small at a very low score, a table of states): what the block in the complete card of today draws, and what the visit holds
// about it. Pure, so a test can prove each cell; the day store holds the value and the Composable only draws the plan. In code it is an *exercise*; no screen says that word.

/** The three verbs that are said to the server: "Niet nu", "Nooit meer tonen" and "Ongedaan maken" (the `a` of the table). */
enum class SmallAct { NOT_NOW, NEVER, UNDO }

/** What the visit knows about the last said verb: nothing, on its way, or not stored. [id] tells a late answer which tap it belongs to. */
sealed interface SmallActState {
    data object None : SmallActState
    data class Busy(val a: SmallAct, val id: Int) : SmallActState
    data class Failed(val a: SmallAct, val id: Int) : SmallActState
}

/**
 * The visit's own value (section 12.12 "What is held"): [open] = the row is open, [number] = what the person chose (null = the served one), [opened] = opened in this
 * visit, [act]. The rest is `batteries.exercise` of the day as last applied.
 */
data class Small(val open: Boolean = false, val number: Int? = null, val opened: Boolean = false, val act: SmallActState = SmallActState.None)

/** The identity of what is on the page: a new one starts [Small] again (table of section 12.12). */
data class SmallSeen(val date: String, val part: BatteryPart, val state: ExerciseState) {
    override fun toString(): String = "SmallSeen(redacted)"
}

/** What the block draws. [busy] = every verb and the row are announced as disabled (still focusable); [failed] = the verb of this act says "Niet opgeslagen." with "Opnieuw". */
sealed interface SmallPlan {
    val busy: Boolean
    val failed: SmallAct?

    /** The lead, the row (title, time, chevron) and, when closed and not yet opened, "Niet nu"; [open]: the text, `free` and "Liever iets anders". [number] is the one drawn. */
    data class Offer(val part: BatteryPart, val number: Int, val open: Boolean, val showNotNow: Boolean, override val busy: Boolean, override val failed: SmallAct?) : SmallPlan {
        override fun toString(): String = "Offer(redacted)"
    }

    /** The line of `NOT_NOW` (aside, "Ongedaan maken", "Nooit meer tonen") or of `NEVER` (off, "Ongedaan maken"). */
    data class Line(val state: ExerciseState, override val busy: Boolean, override val failed: SmallAct?) : SmallPlan
}

/** Which place focus goes to in the block: the row, the line of a state, or the verb of an act. */
sealed interface SmallFocusTarget {
    data object Row : SmallFocusTarget
    data object Line : SmallFocusTarget
    data class Verb(val a: SmallAct) : SmallFocusTarget
}

object BatterySmall {
    /** The exercise the card may draw: today's page, an editable and complete card. Anything else (Gisteren, a partial card, no consent, an old server) has none. */
    fun served(b: Batteries?, yesterday: Boolean): BatteryExercise? = if (yesterday || b == null || !b.editable || !b.complete) null else b.exercise

    /** The next number of the four of a part; after 4 comes 1. */
    fun next(number: Int): Int = number % 4 + 1

    /** The exercise state a verb asks the server for. */
    fun stateOf(a: SmallAct): ExerciseState = when (a) {
        SmallAct.NOT_NOW -> ExerciseState.NOT_NOW
        SmallAct.NEVER -> ExerciseState.NEVER
        SmallAct.UNDO -> ExerciseState.OFFERED
    }

    /** The verb of [a] is on the page in this state of the block: "Niet nu" on the closed row of an offer not opened in this visit, the others on the lines. */
    fun actDrawn(a: SmallAct, state: ExerciseState, small: Small): Boolean = when (a) {
        SmallAct.NOT_NOW -> state == ExerciseState.OFFERED && !small.open && !small.opened
        SmallAct.NEVER -> state == ExerciseState.NOT_NOW
        SmallAct.UNDO -> state == ExerciseState.NOT_NOW || state == ExerciseState.NEVER
    }

    /**
     * What the block draws, or null = nothing. [exercise] is [served]; [dateError] = the card refused its date (midnight passed under an open check): it shows its rows and
     * no verb, so no block either.
     */
    fun plan(exercise: BatteryExercise?, small: Small, dateError: Boolean): SmallPlan? {
        if (exercise == null || dateError) return null
        val busy = small.act is SmallActState.Busy
        val failed = (small.act as? SmallActState.Failed)?.a?.takeIf { actDrawn(it, exercise.state, small) }
        return when (exercise.state) {
            ExerciseState.NOT_NOW, ExerciseState.NEVER -> SmallPlan.Line(exercise.state, busy, failed)
            ExerciseState.OFFERED, ExerciseState.OPENED ->
                SmallPlan.Offer(exercise.part, small.number ?: exercise.number, small.open, actDrawn(SmallAct.NOT_NOW, exercise.state, small), busy, failed)
            ExerciseState.UNKNOWN -> null
        }
    }

    /** The question about the reminder waits while the block is there: `open` is not drawn; `busy`, `failed` and `on` stay (section 12.12). */
    fun remindWaits(plan: SmallPlan?): Boolean = plan != null

    /** `battery.small.explain` is the last sentence of "Wat is dit?" only while the block is there, and not beside the `NEVER` line: the two would contradict. */
    fun explains(plan: SmallPlan?): Boolean = plan != null && !(plan is SmallPlan.Line && plan.state == ExerciseState.NEVER)

    /**
     * What a new [now] does to the visit's [small] (table: "the same part, another state", "another part", "left out"): another date, another part, the block gone or a state
     * of `NOT_NOW` or `NEVER` start it again; another state of the same part keeps it, and a failure stays only while the verb of its act is still drawn.
     */
    fun reconcile(small: Small, prev: SmallSeen?, now: SmallSeen?): Small {
        if (now == null || prev == null || prev.date != now.date || prev.part != now.part || now.state == ExerciseState.NOT_NOW || now.state == ExerciseState.NEVER) return Small()
        val act = small.act
        return if (act is SmallActState.Failed && !actDrawn(act.a, now.state, small)) small.copy(act = SmallActState.None) else small
    }

    /** Where the focus of a said answer goes: the line of the state the server served, else (opened elsewhere) the row. */
    fun focusAfter(served: BatteryExercise): SmallFocusTarget =
        if (served.state == ExerciseState.NOT_NOW || served.state == ExerciseState.NEVER) SmallFocusTarget.Line else SmallFocusTarget.Row

    /** `battery.small.<part>.<n>.<piece>`: the key of a title, time or text of one of the twelve. */
    fun key(part: BatteryPart, number: Int, piece: String): String = "battery.small.${part.name}.$number.$piece"
}
