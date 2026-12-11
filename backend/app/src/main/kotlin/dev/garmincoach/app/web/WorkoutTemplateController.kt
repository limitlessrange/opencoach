package dev.garmincoach.app.web

import dev.garmincoach.core.builder.Focus
import dev.garmincoach.core.builder.InvalidWorkoutException
import dev.garmincoach.core.builder.WorkoutIssue
import dev.garmincoach.core.builder.WorkoutJson
import dev.garmincoach.core.builder.WorkoutMissingException
import dev.garmincoach.core.builder.WorkoutService
import dev.garmincoach.core.builder.WorkoutView
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.time.LocalDate

/** A step as the person's page shows it (ADR 0026 section 5): the stored step, how many photos the library has for it and its instructions in the request language. */
data class WorkoutStepResponse(
    val exerciseId: String?,
    val name: String,
    val garmin: String?,
    val sets: Int,
    val reps: Int?,
    val holdSeconds: Int?,
    val durationSeconds: Int?,
    val perSide: Boolean,
    val weightKg: Double?,
    val restSeconds: Int,
    val how: String?,
    val why: String,
    val photos: Int,
    val instructions: List<String>,
    /** ADR 0026 B13: the word (in the request language) of the body part with an open spot that this step loads now, else null. */
    val loadsSpot: String?,
)

data class WorkoutFocusRef(val id: Long, val topic: String)

data class WorkoutSlotResponse(val weekday: String, val start: String)

/** `focusId` is the contract; [focus] (id and topic) and [schedule] (the fixed sessions that plan it) are what the pages show next to it. */
data class WorkoutTemplateResponse(
    val id: Long,
    val name: String,
    val kind: String,
    val minutes: Int,
    val focusId: Long?,
    val focus: WorkoutFocusRef?,
    val steps: List<WorkoutStepResponse>,
    val schedule: List<WorkoutSlotResponse>,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class WorkoutTemplatesResponse(val workouts: List<WorkoutTemplateResponse>)

/** `PATCH /api/workouts/templates/{id}`: only the fields sent change; [steps] is the whole new array (ADR 0026 section 5). */
data class WorkoutPatchBody(val name: String?, val minutes: Int?, val steps: List<Map<String, Any?>>?)

data class FocusResponse(
    val id: Long,
    val topic: String,
    val conclusion: String,
    val status: String,
    val reviewOn: LocalDate,
    val createdAt: Instant,
    val closedAt: Instant?,
    val outcome: String?,
)

data class FocusListResponse(val focus: List<FocusResponse>)

/** `POST /api/coach/focus/{id}/close`: [outcome] is optional. */
data class FocusCloseBody(val outcome: String?)

internal fun WorkoutView.toResponse() = WorkoutTemplateResponse(
    workout.id, workout.name, workout.kind.name, workout.minutes, workout.focusId, focus?.let { WorkoutFocusRef(it.id, it.topic) },
    steps.map { v ->
        val s = v.step
        WorkoutStepResponse(s.exerciseId, s.name, s.garmin, s.sets, s.reps, s.holdSeconds, s.durationSeconds, s.perSide, s.weightKg, s.restSeconds, s.how, s.why, v.photos, v.instructions, v.loadsSpot)
    },
    schedule.map { WorkoutSlotResponse(it.weekday.name, it.start.clockTime()) },
    workout.createdAt, workout.updatedAt,
)

internal fun Focus.toResponse() = FocusResponse(id, topic, conclusion, status.name, reviewOn, createdAt, closedAt, outcome)

/**
 * ADR 0026 section 5: the person's own workouts (the workout builder's templates) and focuses. Another user's id answers like an id
 * nobody has (404). Exercise photos are the existing ADR 0016 endpoint. `?lang=nl|en` picks the language of the instructions;
 * without it the person's profile language does.
 */
@RestController
class WorkoutTemplateController(private val service: WorkoutService) {

    @GetMapping("/api/workouts/templates")
    fun list(request: HttpServletRequest, @RequestParam(required = false) lang: String?): WorkoutTemplatesResponse =
        WorkoutTemplatesResponse(service.list(request.userId(), language(lang)).map { it.toResponse() })

    @GetMapping("/api/workouts/templates/{id}")
    fun get(request: HttpServletRequest, @PathVariable id: Long, @RequestParam(required = false) lang: String?): WorkoutTemplateResponse =
        (service.get(request.userId(), id, language(lang)) ?: throw WorkoutMissingException()).toResponse()

    @PatchMapping("/api/workouts/templates/{id}")
    fun patch(request: HttpServletRequest, @PathVariable id: Long, @RequestBody body: WorkoutPatchBody, @RequestParam(required = false) lang: String?): WorkoutTemplateResponse {
        val steps = body.steps?.let { raw ->
            try {
                raw.map { WorkoutJson.fromMap(it, WorkoutJson::cleanText) }
            } catch (_: IllegalArgumentException) {
                throw InvalidWorkoutException(WorkoutIssue("steps", WorkoutIssue.Reason.FORMAT))
            } catch (_: ArithmeticException) {
                throw InvalidWorkoutException(WorkoutIssue("steps", WorkoutIssue.Reason.FORMAT))
            }
        }
        return service.edit(request.userId(), id, body.name?.let(WorkoutJson::cleanText), body.minutes, steps, language(lang)).toResponse()
    }

    @DeleteMapping("/api/workouts/templates/{id}")
    fun delete(request: HttpServletRequest, @PathVariable id: Long): ResponseEntity<Void> {
        if (!service.delete(request.userId(), id)) throw WorkoutMissingException()
        return ResponseEntity.noContent().build()
    }

    @GetMapping("/api/coach/focus")
    fun focus(request: HttpServletRequest): FocusListResponse = FocusListResponse(service.focusList(request.userId()).map { it.toResponse() })

    @PostMapping("/api/coach/focus/{id}/close")
    fun close(request: HttpServletRequest, @PathVariable id: Long, @RequestBody(required = false) body: FocusCloseBody?): FocusResponse =
        service.closeOrGet(request.userId(), id, body?.outcome?.let(WorkoutJson::cleanText)).toResponse()

    private fun language(lang: String?): String? = lang?.takeIf { it == "nl" || it == "en" }
}
