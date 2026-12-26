package dev.opencoach.core.builder

import dev.opencoach.core.bodycoach.OpenSpot
import dev.opencoach.core.model.UserId

/** The body spots a workout has to take into account today; the wiring fills it with what the planner reads too (ADR 0045 rule 2c). */
fun interface OpenSpotSource {
    fun open(userId: UserId): List<OpenSpot>
}
