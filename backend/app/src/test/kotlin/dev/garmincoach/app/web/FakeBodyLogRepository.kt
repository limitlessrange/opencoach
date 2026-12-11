package dev.garmincoach.app.web

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.body.BodyActivity
import dev.garmincoach.core.body.BodyLogRow
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.port.BodyLogRepository
import java.time.LocalDate

/** In-memory [BodyLogRepository] for the web slice tests. */
class FakeBodyLogRepository : BodyLogRepository {
    val rows = mutableListOf<BodyLogRow>()
    val activities = mutableListOf<BodyActivity>()

    override fun all(userId: UserId) = rows.sortedWith(compareBy({ it.date }, { it.part.ordinal }))
    override fun find(userId: UserId, date: LocalDate, part: BodyPart) = rows.firstOrNull { it.date == date && it.part == part }
    override fun upsert(userId: UserId, row: BodyLogRow) {
        val old = find(userId, row.date, row.part)
        rows.removeAll { it.date == row.date && it.part == row.part }
        rows += row.copy(createdAt = old?.createdAt ?: row.createdAt)
    }
    override fun delete(userId: UserId, date: LocalDate, part: BodyPart) {
        rows.removeAll { it.date == date && it.part == part }
    }
    override fun activitiesByLocalDate(userId: UserId, from: LocalDate, to: LocalDate) =
        activities.filter { it.startTimeLocal.toLocalDate() in from..to }.sortedByDescending { it.startTime }
    override fun activity(userId: UserId, id: Long) = activities.firstOrNull { it.id == id }
}
