package dev.opencoach.core.fitness.port

import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.Vo2MaxSport
import java.time.LocalDate

/** One `vo2_max` row; both values as stored (nullable). */
data class Vo2Point(val date: LocalDate, val sport: Vo2MaxSport, val value: Double?, val preciseValue: Double?)

/** One `fitness_age` snapshot ("as of" [date]). */
data class FitnessAgePoint(val date: LocalDate, val fitnessAge: Double?, val chronologicalAge: Int?, val achievableFitnessAge: Double?)

/** The two slow fitness series the weekly verdict reads (ADR 0020); the status shows them too. */
interface FitnessQueries {
    /** VO2 max rows in [range], ascending by date, then sport. */
    fun vo2Max(userId: UserId, range: DateRange): List<Vo2Point>

    /** Fitness-age snapshots in [range], ascending by date. */
    fun fitnessAge(userId: UserId, range: DateRange): List<FitnessAgePoint>
}
