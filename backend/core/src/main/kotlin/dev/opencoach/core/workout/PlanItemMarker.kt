package dev.opencoach.core.workout

import dev.opencoach.core.model.UserId
import java.time.LocalDate

/**
 * What a workout the person typed does to the plan item it was entered from (ADR 0033 section 5.5). [ManualWorkoutService] asks it, the
 * planner does it, `config` wires it (ADR 0045 section 2, rule 2c). An item is a plan row (its positive id) or an item of the week that is
 * no plan row (its negative id, ADR 0025 A17 a). Both calls run in the caller's transaction.
 */
interface PlanItemMarker {
    /** Sets [item] DONE when it is an open item (PLANNED or MOVED) of [date] in the plan that counts; false, and nothing changed, otherwise. */
    fun markDone(userId: UserId, item: Long, date: LocalDate): Boolean

    /** Puts [item] back as it was before [markDone], only while it is still DONE; an item the person re-planned or skipped since is theirs. */
    fun putBack(userId: UserId, item: Long)
}
