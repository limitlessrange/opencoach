package dev.garmincoach.core.checkin

import dev.garmincoach.core.dashboard.ReadinessBand
import java.time.Instant
import java.time.LocalDate

/** The morning check-in of [date] (ADR 0008 section 3, ADR 0009 section 3: energy only). Scale 1..5, 1 = very low. */
data class CheckIn(
    val date: LocalDate,
    val energy: Int,
    val updatedAt: Instant,
)

/** A check-in value is outside 1..5 or otherwise not acceptable. The message is fixed text, never request data. */
class InvalidCheckinException(message: String) : RuntimeException(message)

enum class Tier { LOW, MID, HIGH }

/** ADR 0008 section 3: [YOU_HIGHER] = your energy tier is above Garmin's readiness tier. */
enum class Agreement { SAME, YOU_HIGHER, YOU_LOWER }

/** One day of the 14-day "you vs. Garmin" strip (ADR 0008 section 4). */
data class YouVsGarminDay(
    val date: LocalDate,
    val energy: Int?,
    val readinessScore: Int?,
    val readinessBand: ReadinessBand?,
    val agreement: Agreement?,
)

object YouVsGarmin {
    const val DAYS = 14

    /** Energy 1-2 LOW, 3 MID, 4-5 HIGH. */
    fun energyTier(energy: Int): Tier = when {
        energy <= 2 -> Tier.LOW
        energy == 3 -> Tier.MID
        else -> Tier.HIGH
    }

    fun bandTier(band: ReadinessBand): Tier = when (band) {
        ReadinessBand.TAKE_IT_EASY -> Tier.LOW
        ReadinessBand.MODERATE -> Tier.MID
        ReadinessBand.READY -> Tier.HIGH
    }

    /** Null when there is no check-in or no readiness band. */
    fun agreement(energy: Int?, band: ReadinessBand?): Agreement? {
        if (energy == null || band == null) return null
        val you = energyTier(energy)
        val garmin = bandTier(band)
        return when {
            you == garmin -> Agreement.SAME
            you > garmin -> Agreement.YOU_HIGHER
            else -> Agreement.YOU_LOWER
        }
    }
}
