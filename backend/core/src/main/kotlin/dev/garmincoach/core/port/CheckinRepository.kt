package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.checkin.CheckIn
import dev.garmincoach.core.model.DateRange
import java.time.LocalDate

/** Morning check-ins (ADR 0008 section 3): local data, not a Garmin record. At most one per user and date. */
interface CheckinRepository {
    /**
     * Insert, or on an existing date update energy and `updated_at` (= [checkIn].updatedAt);
     * the creation time of the first save is kept.
     */
    fun upsert(userId: UserId, checkIn: CheckIn)

    fun find(userId: UserId, date: LocalDate): CheckIn?

    /** Check-ins in the inclusive [range], oldest first. */
    fun range(userId: UserId, range: DateRange): List<CheckIn>
}
