package dev.garmincoach.app.web

import dev.garmincoach.core.history.HistoryService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** ADR 0013. `days` arrives as text so that every malformed or unsupported value is the same 400 problem. */
@RestController
@RequestMapping("/api")
class HistoryController(private val service: HistoryService) {

    @GetMapping("/history")
    fun history(@RequestParam(required = false) days: String?, http: HttpServletRequest): HistoryResponse {
        val n = if (days == null) HistoryService.DEFAULT_DAYS else days.toIntOrNull()
        if (n == null || n !in HistoryService.ALLOWED_DAYS) throw InvalidParameterException(DAYS_MESSAGE)
        return service.history(http.userId(), n).toResponse()
    }

    private companion object {
        val DAYS_MESSAGE = "days must be one of ${HistoryService.ALLOWED_DAYS.joinToString()}"
    }
}
