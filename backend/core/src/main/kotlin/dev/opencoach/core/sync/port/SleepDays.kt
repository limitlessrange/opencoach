package dev.opencoach.core.sync.port

import dev.opencoach.core.model.UserId
import java.time.LocalDate

/** Read-only, for the first-sync progress (ADR 0033 section 4). */
fun interface SleepDays {
    /** Distinct dates in [from, to] (both included) with a `sleep` row of the user. */
    fun daysWithData(userId: UserId, from: LocalDate, to: LocalDate): Int
}
