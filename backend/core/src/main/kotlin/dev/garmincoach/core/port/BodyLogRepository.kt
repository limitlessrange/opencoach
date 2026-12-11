package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.body.BodyActivity
import dev.garmincoach.core.body.BodyLogRow
import dev.garmincoach.core.body.BodyPart
import java.time.LocalDate

/** Local body log (ADR 0009 section 2): not a Garmin record, SQL only in the adapter. Every call is for one user (ADR 0019). */
interface BodyLogRepository {
    /** All rows of [userId], oldest first, then catalogue order. History is small (one row per part and day). */
    fun all(userId: UserId): List<BodyLogRow>

    fun find(userId: UserId, date: LocalDate, part: BodyPart): BodyLogRow?

    /** Insert or replace the row of (row.date, row.part); the first `created_at` is kept. */
    fun upsert(userId: UserId, row: BodyLogRow)

    fun delete(userId: UserId, date: LocalDate, part: BodyPart)

    /** Activities of [userId] with a non-null `type_key` whose local start date is in [from, to], newest first. */
    fun activitiesByLocalDate(userId: UserId, from: LocalDate, to: LocalDate): List<BodyActivity>

    fun activity(userId: UserId, id: Long): BodyActivity?
}
