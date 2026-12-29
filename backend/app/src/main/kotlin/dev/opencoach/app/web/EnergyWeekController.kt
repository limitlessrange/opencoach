package dev.opencoach.app.web

import dev.opencoach.core.energy.EnergyWeekEndException
import dev.opencoach.core.energy.EnergyWeekService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * ADR 0034 section 23: the seven days and twelve weeks of the CURRENT user up to `end` (default yesterday, at most today minus 92 days; else
 * `400 INVALID_PARAMETER`, judged before the consent). A read only: no table, no Garmin call. Nothing here logs a value (section 2.4).
 */
@RestController
@RequestMapping("/api/energy")
class EnergyWeekController(private val service: EnergyWeekService) {
    @GetMapping("/week")
    fun week(@RequestParam(required = false) end: String?, request: HttpServletRequest): EnergyWeekResponse {
        val last = end?.let {
            try {
                LocalDate.parse(it)
            } catch (_: DateTimeParseException) {
                throw InvalidParameterException(MESSAGE)
            }
        }
        return try {
            service.week(request.userId(), last).toResponse()
        } catch (_: EnergyWeekEndException) {
            throw InvalidParameterException(MESSAGE)
        }
    }

    private companion object {
        const val MESSAGE = "end must be an ISO date (YYYY-MM-DD) from 92 days ago up to yesterday"
    }
}
