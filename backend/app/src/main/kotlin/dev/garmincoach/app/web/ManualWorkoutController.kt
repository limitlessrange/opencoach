package dev.garmincoach.app.web

import com.fasterxml.jackson.annotation.JsonCreator
import dev.garmincoach.core.workout.ManualWorkout
import dev.garmincoach.core.workout.ManualWorkoutInput
import dev.garmincoach.core.workout.ManualWorkoutService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.temporal.ChronoUnit

/**
 * One manual workout (ADR 0033 section 9). `title` is the person's own text; it is returned to them and goes nowhere else: [toString] prints no
 * value, so Spring's DEBUG line "Writing [...]" shows none (section 7, E28).
 */
data class ManualWorkoutResponse(
    val id: Long,
    val date: String,
    val kind: String,
    val title: String?,
    val minutes: Int,
    val intensity: String,
    val distanceKm: Double?,
    val planItem: Long?,
    val createdAt: String,
) {
    override fun toString(): String = "ManualWorkoutResponse(redacted)"
}

data class ManualWorkoutListResponse(val workouts: List<ManualWorkoutResponse>) {
    override fun toString(): String = "ManualWorkoutListResponse(redacted)"
}

/**
 * The POST/PUT body as Jackson read it (any JSON: the controller checks it is an object), wrapped like `FoodBodyRequest` so that Spring's DEBUG
 * line "Read ... to [...]" and any other print show no title (ADR 0033 E28). A plain `Map` would print every field.
 */
class ManualWorkoutRequest @JsonCreator(mode = JsonCreator.Mode.DELEGATING) constructor(val json: Any?) {
    override fun toString(): String = "ManualWorkoutRequest(***)"
}

private fun ManualWorkout.toResponse() = ManualWorkoutResponse(
    id, date.toString(), kind.name, title, minutes, intensity.name, distanceKm, planItem, createdAt.truncatedTo(ChronoUnit.SECONDS).toString(),
)

/**
 * ADR 0033 sections 5.5 and 9: the CURRENT user's own workouts. Check order: path and body shape (400), GARMIN_CONNECTED (409), field validation
 * (400 WORKOUT_INVALID), not found (404). A manual id is never an activity id: `GET /api/workouts/{id}` does not know these.
 */
@RestController
@RequestMapping("/api/workouts/manual")
class ManualWorkoutController(private val service: ManualWorkoutService) {

    @GetMapping
    fun list(request: HttpServletRequest): ManualWorkoutListResponse = ManualWorkoutListResponse(service.list(request.userId()).map { it.toResponse() })

    @PostMapping
    fun create(@RequestBody(required = false) body: ManualWorkoutRequest?, request: HttpServletRequest): ResponseEntity<ManualWorkoutResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(service.create(request.userId(), input(body?.json)).toResponse())

    @PutMapping("/{id}")
    fun update(@PathVariable id: Long, @RequestBody(required = false) body: ManualWorkoutRequest?, request: HttpServletRequest): ManualWorkoutResponse =
        service.update(request.userId(), id, input(body?.json)).toResponse()

    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: Long, request: HttpServletRequest): ResponseEntity<Void> {
        service.delete(request.userId(), id)
        return ResponseEntity.noContent().build()
    }

    /** Unknown fields are ignored (section 9); anything but a JSON object is a 400 INVALID_PARAMETER. */
    private fun input(body: Any?): ManualWorkoutInput {
        val map = body as? Map<*, *> ?: throw InvalidParameterException("The body must be a JSON object")
        return ManualWorkoutInput(map["date"], map["kind"], map["title"], map["minutes"], map["intensity"], map["distanceKm"], map["planItem"])
    }
}
