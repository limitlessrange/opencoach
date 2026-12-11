package dev.garmincoach.core.checkin

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.port.CheckinRepository
import java.time.LocalDate
import java.util.SortedMap

/** In-memory [CheckinRepository], keyed by user. [rows] is the rows of [TEST_USER]. */
class FakeCheckinRepository : CheckinRepository {
    private val byUser = mutableMapOf<UserId, SortedMap<LocalDate, CheckIn>>()

    fun rowsOf(userId: UserId): SortedMap<LocalDate, CheckIn> = byUser.getOrPut(userId) { sortedMapOf() }

    val rows: SortedMap<LocalDate, CheckIn> get() = rowsOf(TEST_USER)

    override fun upsert(userId: UserId, checkIn: CheckIn) {
        rowsOf(userId)[checkIn.date] = checkIn
    }
    override fun find(userId: UserId, date: LocalDate) = rowsOf(userId)[date]
    override fun range(userId: UserId, range: DateRange) = rowsOf(userId).values.filter { it.date in range.start..range.end }
}
