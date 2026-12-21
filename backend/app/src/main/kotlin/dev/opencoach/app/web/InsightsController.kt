package dev.opencoach.app.web

import dev.opencoach.core.journal.InsightsPageService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** ADR 0008 section 4 and ADR 0010 section 7: no parameters; "today" is judged in core with `garmincoach.sync.zone`. */
@RestController
@RequestMapping("/api")
class InsightsController(private val service: InsightsPageService) {

    @GetMapping("/insights")
    fun insights(http: HttpServletRequest): InsightsResponse {
        val page = service.page(http.userId())
        return page.effects.toResponse(page.journal)
    }
}
