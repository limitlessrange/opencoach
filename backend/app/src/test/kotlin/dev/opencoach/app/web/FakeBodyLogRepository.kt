package dev.opencoach.app.web

import dev.opencoach.core.model.UserId
import dev.opencoach.core.body.BodyActivity
import dev.opencoach.core.body.BodyLogRow
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.port.BodyLogRepository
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
