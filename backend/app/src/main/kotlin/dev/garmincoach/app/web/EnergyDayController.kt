package dev.garmincoach.app.web

import dev.garmincoach.core.energy.EnergyDayDateException
import dev.garmincoach.core.energy.EnergyDayService
import dev.garmincoach.core.energy.EnergyPatternsService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * ADR 0034 sections 6, 9 and 10: the Energie day and its patterns of the CURRENT user. `date` defaults to today and must lie in today minus 27 days up to
 * today (else `400 INVALID_PARAMETER`, judged before the consent). Without the current consent the answer is the state `CONSENT_MISSING` and nothing else
 * is read. Nothing here logs a value (section 2.4).
 */
@RestController
@RequestMapping("/api/energy")
class EnergyDayController(private val service: EnergyDayService, private val patterns: EnergyPatternsService) {

    @GetMapping("/day")
    fun day(@RequestParam(required = false) date: String?, request: HttpServletRequest): EnergyDayResponse {
        val requested = date?.let {
            try {
                LocalDate.parse(it)
            } catch (_: DateTimeParseException) {
                throw InvalidParameterException("date must be an ISO date (YYYY-MM-DD) within the last 28 days")
            }
        }
        return try {
            service.day(request.userId(), requested).toResponse()
        } catch (_: EnergyDayDateException) {
            throw InvalidParameterException("date must be an ISO date (YYYY-MM-DD) within the last 28 days")
        }
    }

    @GetMapping("/patterns")
    fun patterns(request: HttpServletRequest): EnergyPatternsResponse = patterns.patterns(request.userId()).toResponse()
}
