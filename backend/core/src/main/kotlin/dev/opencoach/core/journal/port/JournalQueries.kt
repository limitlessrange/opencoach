package dev.opencoach.core.journal.port

import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate

/** A stored `body_battery_event` row (ADR 0010 section 4). */
data class StoredBbEvent(
    val date: LocalDate,
    val type: String,
    val start: Instant,
    val durationSeconds: Long?,
    val impact: Int?,
)

/** One intraday heart-rate sample (non-null bpm only). */
data class HeartRateSample(val at: Instant, val bpm: Int)

/** Read port for the journal's Garmin-side inputs (ADR 0010 sections 3 and 5). SQL only in the adapter. */
interface JournalQueries {
    /** Events of rows with `calendar_date` in the inclusive range, ascending by start, then type. */
    fun bodyBatteryEvents(userId: UserId, from: LocalDate, to: LocalDate): List<StoredBbEvent>

    /** Calendar dates in the inclusive range that have a `body_battery` row (DAY_RECHARGE absent vs 0). */
    fun bodyBatteryDays(userId: UserId, from: LocalDate, to: LocalDate): Set<LocalDate>

    /** Non-null intraday heart-rate samples with from <= at < to, ascending (ADR 0010 J7: from `daily_heart_rate.raw`). */
    fun heartRateSamples(userId: UserId, from: Instant, to: Instant): List<HeartRateSample>
}
