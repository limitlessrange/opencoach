package dev.garmincoach.core.checkin

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.dashboard.ReadinessStatus
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.port.CheckinRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** ADR 0008 section 3: only today can be written; "today" is computed at call time in [zone]. */
class CheckinService(
    private val repository: CheckinRepository,
    private val clock: Clock,
    private val zone: ZoneId,
    private val dashboards: DashboardService,
    /** Called after a check-in is saved (ADR 0021 section 4.3: the adjust triggers); must not throw or block. */
    private val onSaved: (UserId) -> Unit = {},
) {
    fun today(): LocalDate = LocalDate.now(clock.withZone(zone))

    fun find(userId: UserId, date: LocalDate): CheckIn? = repository.find(userId, date)

    fun saveToday(userId: UserId, energy: Int): CheckIn {
        if (energy !in SCALE) throw InvalidCheckinException("energy must be an integer from 1 to 5")
        val checkIn = CheckIn(
            date = today(),
            energy = energy,
            updatedAt = Instant.now(clock).truncatedTo(ChronoUnit.SECONDS),
        )
        repository.upsert(userId, checkIn)
        onSaved(userId)
        return checkIn
    }

    /**
     * Exactly [YouVsGarmin.DAYS] entries, oldest first, the last one is [date]. Readiness per day is
     * `DashboardService.dashboard(day).readiness` (ADR 0004), all 14 from one batched read; null score and band when it has insufficient data.
     */
    fun youVsGarmin(userId: UserId, date: LocalDate): List<YouVsGarminDay> {
        val first = date.minusDays(YouVsGarmin.DAYS - 1L)
        val energies = repository.range(userId, DateRange(first, date)).associate { it.date to it.energy }
        val days = DateRange(first, date).dates().toList()
        val byDay = dashboards.dashboards(userId, days)
        return days.map { day ->
            val readiness = byDay.getValue(day).readiness.takeIf { it.status == ReadinessStatus.OK }
            val energy = energies[day]
            YouVsGarminDay(day, energy, readiness?.score, readiness?.band, YouVsGarmin.agreement(energy, readiness?.band))
        }
    }

    private companion object {
        val SCALE = 1..5
    }
}
