package dev.opencoach.core.body.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.body.BodyActivity
import dev.opencoach.core.body.BodyLogRow
import dev.opencoach.core.model.BodyPart
import java.time.LocalDate

/** Local body log (ADR 0009 section 2): not a Garmin record, SQL only in the adapter. Every call is for one user (ADR 0019). */
interface BodyLogRepository : BodyLogQueries {
    /** Insert or replace the row of (row.date, row.part); the first `created_at` is kept. */
    fun upsert(userId: UserId, row: BodyLogRow)

    fun delete(userId: UserId, date: LocalDate, part: BodyPart)
}

/** What other features read of the body log (ADR 0045 §7 R1). */
interface BodyLogQueries {
    /** All rows of [userId], oldest first, then catalogue order. History is small (one row per part and day). */
    fun all(userId: UserId): List<BodyLogRow>

    fun find(userId: UserId, date: LocalDate, part: BodyPart): BodyLogRow?

    /** Activities of [userId] with a non-null `type_key` whose local start date is in [from, to], newest first. */
    fun activitiesByLocalDate(userId: UserId, from: LocalDate, to: LocalDate): List<BodyActivity>

    fun activity(userId: UserId, id: Long): BodyActivity?
}
