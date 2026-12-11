package dev.garmincoach.app.web

import dev.garmincoach.core.port.ActivityFeelRepository
import dev.garmincoach.core.workout.WorkoutCursor
import dev.garmincoach.core.workout.WorkoutResponseService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** `before`, `limit` or the id is malformed or out of range. Fixed text: the input is never echoed. */
class InvalidParameterException(message: String) : RuntimeException(message)

class WorkoutNotFoundException : RuntimeException("No workout with this id")

/** ADR 0007 section 3. Parameters arrive as text so that every malformed value is the same 400 problem. */
@RestController
@RequestMapping("/api/workouts")
class WorkoutController(
    private val service: WorkoutResponseService,
    /** ADR 0031 section 6: the detail carries the per-workout feel. */
    private val feels: ActivityFeelRepository,
) {

    @GetMapping
    fun list(
        @RequestParam(required = false) type: String?,
        @RequestParam(required = false) before: String?,
        @RequestParam(required = false) limit: String?,
        http: HttpServletRequest,
    ): WorkoutListResponse {
        val cursor = before?.let {
            WorkoutCursor.parse(it)
                ?: throw InvalidParameterException("before must be a cursor from nextBefore or an ISO-8601 instant, e.g. 2026-11-18T18:05:00Z")
        }
        val size = limit?.let { it.toIntOrNull() } ?: DEFAULT_LIMIT.takeIf { limit == null }
        if (size == null || size !in 1..MAX_LIMIT) throw InvalidParameterException("limit must be an integer from 1 to $MAX_LIMIT")
        return service.list(http.userId(), type, cursor, size).toResponse()
    }

    /** Another user's activity id is exactly an unknown id: 404, never 403 (ADR 0019 U10). */
    @GetMapping("/{id}")
    fun detail(@PathVariable id: String, http: HttpServletRequest): WorkoutDetailResponse {
        val workoutId = id.toLongOrNull() ?: throw InvalidParameterException("id must be a number")
        val detail = service.detail(http.userId(), workoutId) ?: throw WorkoutNotFoundException()
        return detail.toResponse(feels.find(http.userId(), workoutId)?.toResponse())
    }

    private companion object {
        const val DEFAULT_LIMIT = 30
        const val MAX_LIMIT = 100
    }
}
