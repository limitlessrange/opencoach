package dev.garmincoach.core.weight

import java.time.DayOfWeek
import java.time.LocalDate

/** ADR 0022 F25.2: what Week shows for a day of the weigh plan. Never a weight value. */
enum class WeighInState { PLANNED, DONE }

/** ADR 0022 F25: the weigh plan (the coach profile's `weighDays`) against the weigh-ins Garmin has. */
object WeighDays {
    /**
     * F25.2: null on a day that is not planned under the current plan (a weigh-in there is not shown in Week); DONE on a planned
     * day with a Garmin weigh-in of that local date; else PLANNED (a missed past day included: no miss state).
     */
    fun state(date: LocalDate, weighDays: Set<DayOfWeek>, weighedDates: Set<LocalDate>): WeighInState? = when {
        date.dayOfWeek !in weighDays -> null
        date in weighedDates -> WeighInState.DONE
        else -> WeighInState.PLANNED
    }
}
