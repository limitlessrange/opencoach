package dev.opencoach.core.weight.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.weight.ManualWeighIn
import java.time.LocalDate

/** V47 `manual_weigh_in` (ADR 0033 section 5.3). SQL only in the adapter; every call names the user (ADR 0019). Never writes `weight_entry`. */
interface ManualWeights {
    /** Stores [weigh] for its date; a second one for the same date replaces it. */
    fun upsert(userId: UserId, weigh: ManualWeighIn)

    /** Removes the weigh-in of [date]; a no-op when there is none. */
    fun delete(userId: UserId, date: LocalDate)

    /** The user's manual weigh-ins with a date in [from]..[to] (inclusive), oldest first. */
    fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<ManualWeighIn>

    /** The user's latest manual weigh-in with a date up to [upTo], however old; null when there is none. */
    fun latest(userId: UserId, upTo: LocalDate): ManualWeighIn?
}
