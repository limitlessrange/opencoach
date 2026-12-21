package dev.opencoach.core.insights.port

import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate

/** The six daily values the effect cards use. Null = Garmin did not report it. */
data class EffectDay(
    val date: LocalDate,
    val hrvLastNight: Int?,
    val restingHeartRate: Int?,
    val sleepScore: Int?,
    val sleepSeconds: Int?,
    val sleepEnd: Instant?,
    val stressAvg: Int?,
)

/** Read port for the effect cards (ADR 0008 I9): only the values they use, not the whole daily row. */
interface EffectDayQueries {
    /** One row per date in [range] that has a daily summary, sleep or HRV row, ascending. */
    fun days(userId: UserId, range: DateRange): List<EffectDay>
}
