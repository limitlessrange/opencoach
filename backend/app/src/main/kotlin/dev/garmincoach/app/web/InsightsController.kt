package dev.garmincoach.app.web

import dev.garmincoach.core.insights.InsightsService
import dev.garmincoach.core.journal.JournalInsightsService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** ADR 0008 section 4 and ADR 0010 section 7: no parameters; "today" is judged in core with `garmincoach.sync.zone`. */
@RestController
@RequestMapping("/api")
class InsightsController(private val service: InsightsService, private val journal: JournalInsightsService) {

    @GetMapping("/insights")
    fun insights(http: HttpServletRequest): InsightsResponse {
        val userId = http.userId()
        val result = service.insights(userId)
        return result.toResponse(journal.insights(userId, result.asOf))
    }
}
