package dev.opencoach.core.weight

import java.time.Instant
import java.time.LocalDate

/** One V47 `manual_weigh_in` (ADR 0033 section 5.3): the person's own weight for [date] (their zone), at most one per day. [enteredAt] is its timestamp as a reading. */
data class ManualWeighIn(val date: LocalDate, val weightKg: Double, val enteredAt: Instant) {
    /** ADR 0048 R2: a weight is sensitive (section 7); no log line or exception message prints it. */
    override fun toString(): String = "ManualWeighIn(redacted)"
}
