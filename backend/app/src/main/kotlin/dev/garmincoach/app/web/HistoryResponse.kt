package dev.garmincoach.app.web

import dev.garmincoach.core.history.History
import dev.garmincoach.core.history.HistoryDay
import java.time.LocalDate

/** ADR 0013. Web-only DTOs; nulls are written as explicit `null`, enums by name. */
data class HistoryResponse(
    val from: LocalDate,
    val to: LocalDate,
    /** One entry per date from [from] to [to], oldest first. */
    val days: List<HistoryDayResponse>,
    /** TODAY's ranges keyed by factor (SLEEP, HRV, RESTING_HR, BODY_BATTERY, LOAD), identical to `/api/home` `ranges`. */
    val bands: Map<String, RangeResponse>,
)

data class HistoryDayResponse(
    val date: LocalDate,
    val readinessScore: Int?,
    val readinessBand: String?,
    val readinessStatus: String,
    val sleepScore: Int?,
    val sleepSeconds: Int?,
    val hrv: Int?,
    val restingHr: Int?,
    val bodyBatteryAtWake: Int?,
    val loadRatio: Double?,
)

fun History.toResponse() = HistoryResponse(
    from = from,
    to = to,
    days = days.map { it.toResponse() },
    bands = bands.associateTo(LinkedHashMap()) { it.key.name to it.range.toResponse() },
)

private fun HistoryDay.toResponse() = HistoryDayResponse(
    date, readinessScore, readinessBand?.name, readinessStatus.name, sleepScore, sleepSeconds, hrv, restingHr,
    bodyBatteryAtWake, loadRatio,
)
