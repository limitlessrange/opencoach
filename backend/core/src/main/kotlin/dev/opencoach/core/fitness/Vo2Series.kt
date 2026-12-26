package dev.opencoach.core.fitness

import dev.opencoach.core.fitness.port.Vo2Point
import dev.opencoach.core.model.Vo2MaxSport
import java.time.LocalDate

/** ADR 0014 S22, shared by the status fitness card and the weekly verdict (ADR 0020). */
object Vo2Series {
    /** GENERIC when it has a value, else CYCLING; precise value else value; ascending by date. */
    fun of(rows: List<Vo2Point>): Pair<Vo2MaxSport, List<Pair<LocalDate, Double>>> {
        val generic = ofSport(rows, Vo2MaxSport.GENERIC)
        return if (generic.isNotEmpty()) Vo2MaxSport.GENERIC to generic else Vo2MaxSport.CYCLING to ofSport(rows, Vo2MaxSport.CYCLING)
    }

    private fun ofSport(rows: List<Vo2Point>, sport: Vo2MaxSport) =
        rows.filter { it.sport == sport }.mapNotNull { p -> (p.preciseValue ?: p.value)?.let { p.date to it } }.sortedBy { it.first }
}
