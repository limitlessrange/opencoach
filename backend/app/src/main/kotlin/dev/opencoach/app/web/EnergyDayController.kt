package dev.opencoach.app.web

import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.energy.EnergyDay
import dev.opencoach.core.energy.EnergyDayDateException
import dev.opencoach.core.energy.EnergyDayService
import dev.opencoach.core.energy.EnergyPatternsService
import dev.opencoach.core.energy.ExerciseService
import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.NotificationService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * ADR 0034 sections 6, 9 and 10: the Energie day and its patterns of the CURRENT user. `date` defaults to today and must lie in today minus 27 days up to
 * today (else `400 INVALID_PARAMETER`, judged before the consent). Without the current consent the answer is the state `CONSENT_MISSING` and nothing else
 * is read. Nothing here logs a value (section 2.4).
 */
@RestController
@RequestMapping("/api/energy")
class EnergyDayController(
    private val service: EnergyDayService,
    private val patterns: EnergyPatternsService,
    private val exercises: ExerciseService,
    private val notifications: NotificationService,
    private val clock: Clock,
    private val properties: SyncProperties,
) {

    /** `questions=new` (section 20.4) looks for new questions and stores them: the screen was opened or returned to, never a poll. Any other value counts as absent. */
    @GetMapping("/day")
    fun day(
        @RequestParam(required = false) date: String?,
        @RequestParam(required = false) questions: String?,
        request: HttpServletRequest,
    ): EnergyDayResponse {
        val requested = date?.let {
            try {
                LocalDate.parse(it)
            } catch (_: DateTimeParseException) {
                throw InvalidParameterException("date must be an ISO date (YYYY-MM-DD) within the last 28 days")
            }
        }
        val day = try {
            service.day(request.userId(), requested, askForNew = questions == "new")
        } catch (_: EnergyDayDateException) {
            throw InvalidParameterException("date must be an ISO date (YYYY-MM-DD) within the last 28 days")
        }
        return withAdapterFields(request.userId(), day)
    }

    /**
     * ADR 0035 section 12.5: the day of TODAY carries what is served of something small; every other date never does (the service judges the date). A read:
     * nothing is written. The day service stays out of it, so the adapter lays it over `batteries` of the response.
     */
    private fun withExercise(userId: UserId, day: EnergyDay.Full, response: EnergyDayFullResponse): EnergyDayFullResponse {
        val batteries = day.batteries ?: return response
        return response.copy(batteries = exercises.serve(userId, day.date, batteries).toResponse())
    }

    /**
     * The response of the day with the two fields the day service does not know, both added here by the adapter (ADR 0045): `batteries.exercise`
     * ([withExercise], ADR 0035 section 12.5) and `askReminderAt` (section 11.7: only for today, in a state that sends `batteries` (not null), while the
     * answer to "an evening reminder?" is not asked yet). Never logged.
     */
    private fun withAdapterFields(userId: UserId, day: EnergyDay): EnergyDayResponse {
        val plain = day.toResponse()
        if (day !is EnergyDay.Full || day.batteries == null || plain !is EnergyDayFullResponse) return plain
        val response = withExercise(userId, day, plain)
        if (day.date != LocalDate.now(clock.withZone(properties.zone))) return response
        return response.copy(askReminderAt = notifications.askDayCheckAt(userId)?.format(HH_MM))
    }

    private companion object {
        val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }

    @GetMapping("/patterns")
    fun patterns(request: HttpServletRequest): EnergyPatternsResponse = patterns.patterns(request.userId()).toResponse()
}
