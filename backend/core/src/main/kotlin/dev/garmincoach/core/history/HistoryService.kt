package dev.garmincoach.core.history

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.dashboard.KeyedRange
import dev.garmincoach.core.dashboard.ReadinessBand
import dev.garmincoach.core.dashboard.ReadinessStatus
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** One calendar date of the ADR 0013 series; every value is what `/api/dashboard?date=` reports for that date. */
data class HistoryDay(
    val date: LocalDate,
    val readinessScore: Int?,
    val readinessBand: ReadinessBand?,
    val readinessStatus: ReadinessStatus,
    val sleepScore: Int?,
    val sleepSeconds: Int?,
    val hrv: Int?,
    val restingHr: Int?,
    val bodyBatteryAtWake: Int?,
    /** 2 decimals (ADR 0004 R7). */
    val loadRatio: Double?,
)

/** ADR 0013: [days] from [from] to [to] oldest first, one per date; [bands] are TODAY's ranges, as on `/api/home`. */
data class History(
    val from: LocalDate,
    val to: LocalDate,
    val days: List<HistoryDay>,
    /** Always 5, factor order (ADR 0011 section 1). */
    val bands: List<KeyedRange>,
)

/** [days] is not one of [HistoryService.ALLOWED_DAYS]. Fixed text: the input is never echoed. */
class InvalidHistoryDaysException : RuntimeException("days must be one of ${HistoryService.ALLOWED_DAYS.joinToString()}")

/**
 * ADR 0013: the last N days ending at today (sync zone) from ONE batched [DashboardService.dashboards] call, so the
 * number of reads does not depend on N. Pure orchestration.
 */
class HistoryService(
    private val dashboards: DashboardService,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    fun history(userId: UserId, days: Int): History {
        if (days !in ALLOWED_DAYS) throw InvalidHistoryDaysException()
        val today = LocalDate.now(clock.withZone(zone))
        val from = today.minusDays(days - 1L)
        val dates = (days - 1L downTo 0L).map { today.minusDays(it) }
        val computed = dashboards.dashboards(userId, dates)
        return History(
            from = from,
            to = today,
            days = dates.map { computed.getValue(it).toDay() },
            // The same Dashboard of today that /api/home reads its ranges from (equal per DashboardService.dashboards).
            bands = computed.getValue(today).ranges,
        )
    }

    private fun Dashboard.toDay() = HistoryDay(
        date = date,
        readinessScore = readiness.score,
        readinessBand = readiness.band,
        readinessStatus = readiness.status,
        sleepScore = sleep.score.value,
        sleepSeconds = sleep.duration.value,
        hrv = hrv.lastNight.value,
        restingHr = restingHeartRate.value,
        bodyBatteryAtWake = bodyBattery.atWake.value,
        loadRatio = load.ratio,
    )

    companion object {
        /** ADR 0013: 7 d / 4 w / 3 m / 1 y. */
        val ALLOWED_DAYS: Set<Int> = linkedSetOf(7, 28, 90, 365)
        const val DEFAULT_DAYS = 28
    }
}
