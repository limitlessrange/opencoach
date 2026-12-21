package dev.opencoach.core.weight.port

import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate

/** Where a weigh-in came from (ADR 0033 section 5.3): Garmin's `weight_entry`, or the person's own `manual_weigh_in`. */
enum class WeightSource { GARMIN, MANUAL }

/**
 * One stored weigh-in, without the raw JSON. [date] is Garmin's calendar date, [weightKg] in kilograms (the official spec's unit, ADR 0021 R1).
 * [source] defaults to GARMIN, the only source until the manual union of ADR 0033 section 5.3 is wired.
 */
data class WeightReading(
    val timestamp: Instant,
    val date: LocalDate,
    val weightKg: Double,
    val source: WeightSource = WeightSource.GARMIN,
    /** Garmin's body fat percentage as stored; null for a manual weigh-in or a scale without it (ADR 0036 section 2). */
    val fatPct: Double? = null,
    /** Garmin's muscle mass in GRAMS as stored (ADR 0036 Context); null as [fatPct]. */
    val muscleGrams: Double? = null,
    /** Garmin's body water as a percentage as stored (ADR 0037 C2); null for a manual weigh-in or a scale without it. */
    val waterPct: Double? = null,
)

/** Outbound read port for the weight page (ADR 0021 section 9). */
interface WeightQueries {
    /** The user's weigh-ins with a calendar date in [from]..[to] (inclusive), oldest first. */
    fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<WeightReading>

    /** The user's latest weigh-in with a calendar date up to [upTo], however old (ADR 0021 R13); null when there is none. */
    fun latest(userId: UserId, upTo: LocalDate): WeightReading?

    /** The goal Garmin reports, in grams; null when the user has none. This is the Garmin source only (ADR 0021 section 7). */
    fun garminGoalGrams(userId: UserId): Double?
}
