package dev.garmincoach.app.web

import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.core.body.BodyService
import dev.garmincoach.core.checkin.CheckinService
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.insights.InsightsService
import dev.garmincoach.core.workout.WorkoutResponseService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** `date` is not an ISO date, before [EARLIEST_DATE] or after today. Fixed text: the input is never echoed. */
class InvalidDateException : RuntimeException("date must be an ISO date (YYYY-MM-DD) from 2000-01-01 up to today")

/** ADR 0004 R12: no Garmin data before it, and the window arithmetic and SQL dates stay in range. */
internal val EARLIEST_DATE: LocalDate = LocalDate.of(2000, 1, 1)

/** ADR 0004 section 4. "Today" is judged in `garmincoach.sync.zone`; dates before 2000-01-01 are invalid (R12). */
@RestController
@RequestMapping("/api")
class DashboardController(
    private val service: DashboardService,
    private val workouts: WorkoutResponseService,
    private val checkins: CheckinService,
    private val insights: InsightsService,
    private val body: BodyService,
    private val clock: Clock,
    private val properties: SyncProperties,
) {

    @GetMapping("/dashboard")
    fun dashboard(@RequestParam(required = false) date: String?, http: HttpServletRequest): DashboardResponse {
        val userId = http.userId()
        val today = LocalDate.now(clock.withZone(properties.zone))
        val requested = date?.let { parse(it) } ?: today
        if (requested.isAfter(today) || requested.isBefore(EARLIEST_DATE)) throw InvalidDateException()
        return service.dashboardWithTrends(userId, requested).toResponse(
            workouts = workouts.onLocalDate(userId, requested).map { it.toDashboardResponse() },
            checkin = checkins.find(userId, requested)?.toResponse(),
            body = body.entriesOn(userId, requested).map { it.toResponse() },
            youVsGarmin = checkins.youVsGarmin(userId, requested).map { it.toResponse() },
            // ADR 0008 I5: effects are "as of now"; browsing past days must not recompute them.
            insights = if (requested == today) insights.dashboardCards(userId).map { it.toResponse() } else null,
        )
    }

    private fun parse(date: String): LocalDate =
        try {
            LocalDate.parse(date)
        } catch (_: DateTimeParseException) {
            throw InvalidDateException()
        }
}
