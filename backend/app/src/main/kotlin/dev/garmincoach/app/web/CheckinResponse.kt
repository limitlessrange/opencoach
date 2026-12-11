package dev.garmincoach.app.web

import dev.garmincoach.core.checkin.CheckIn
import dev.garmincoach.core.checkin.YouVsGarminDay
import java.time.Instant
import java.time.LocalDate

/** ADR 0008 section 4. Web-only DTOs; nulls are explicit `null`, enums by name. */
data class CheckInResponse(
    val date: LocalDate,
    val energy: Int,
    val updatedAt: Instant,
)

/** `GET /api/checkin/today`. */
data class TodayCheckinResponse(val date: LocalDate, val checkin: CheckInResponse?)

data class YouVsGarminDayResponse(
    val date: LocalDate,
    val energy: Int?,
    val readinessScore: Int?,
    val readinessBand: String?,
    val agreement: String?,
)

fun CheckIn.toResponse() = CheckInResponse(date, energy, updatedAt)

fun YouVsGarminDay.toResponse() = YouVsGarminDayResponse(date, energy, readinessScore, readinessBand?.name, agreement?.name)
