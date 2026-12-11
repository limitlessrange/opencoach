package dev.garmincoach.app.web

import dev.garmincoach.core.status.HealingService
import dev.garmincoach.core.status.StatusService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** ADR 0014: "how am I doing" (always 200) and the spot page of one body part (unknown id: 400 INVALID_PART). */
@RestController
@RequestMapping("/api")
class StatusController(private val status: StatusService, private val healing: HealingService) {

    @GetMapping("/status")
    fun status(http: HttpServletRequest): StatusResponse = status.status(http.userId()).toResponse()

    @GetMapping("/healing/{part}")
    fun healing(request: HttpServletRequest, @PathVariable part: String): HealingResponse =
        healing.healing(request.userId(), part).toResponse()
}
