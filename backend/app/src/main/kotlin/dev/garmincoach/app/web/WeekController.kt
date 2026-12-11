package dev.garmincoach.app.web

import dev.garmincoach.app.coach.CoachWork
import dev.garmincoach.core.planner.IsoWeeks
import dev.garmincoach.core.planner.MoveService
import dev.garmincoach.core.planner.OccurrenceService
import dev.garmincoach.core.planner.PlanSessions
import dev.garmincoach.core.planner.PlannerError
import dev.garmincoach.core.planner.PlannerException
import dev.garmincoach.core.planner.ProposalService
import dev.garmincoach.core.planner.WeekPlannerService
import dev.garmincoach.core.planner.WeekViewService
import dev.garmincoach.core.planner.WorkoutStatus
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

/** `POST /api/week/draft`: [language] (`nl` | `en`) is stored on the profile (ADR 0021 R5). */
data class DraftRequest(val week: String?, val language: String?)

data class DraftResponse(val planId: Long)

data class WorkoutStatusRequest(val status: String?)

/** ADR 0021 R44: `{ "date": "2026-12-04" }`; a missing or malformed date is a 400 before anything is read. */
data class MoveRequest(val date: LocalDate)

/** ADR 0021 section 9: the week, its drafts and the plan lifecycle. Slow work runs on the coach executor, never here. */
@RestController
@RequestMapping("/api")
class WeekController(
    private val planner: WeekPlannerService,
    private val view: WeekViewService,
    private val proposals: ProposalService,
    private val work: CoachWork,
    private val occurrences: OccurrenceService,
    private val moves: MoveService,
) {

    @GetMapping("/week")
    fun week(@RequestParam(required = false) week: String?, request: HttpServletRequest): PlannedWeekResponse {
        val monday = week?.let { IsoWeeks.parse(it) ?: throw PlannerException(PlannerError.INVALID_WEEK) } ?: view.currentWeek()
        return view.week(request.userId(), monday).toResponse()
    }

    @PostMapping("/week/draft")
    fun draft(@RequestBody body: DraftRequest, request: HttpServletRequest): ResponseEntity<DraftResponse> {
        val userId = request.userId()
        val monday = body.week?.let { IsoWeeks.parse(it) } ?: throw PlannerException(PlannerError.INVALID_WEEK)
        val planId = planner.startDraft(userId, monday, body.language)
        work.later(userId, "week draft") { planner.generate(userId, planId) }
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(DraftResponse(planId))
    }

    @PostMapping("/week/plans/{id}/accept")
    fun accept(@PathVariable id: Long, request: HttpServletRequest): PlannedWeekResponse {
        val userId = request.userId()
        val accepted = planner.accept(userId, id)
        work.later(userId, "Mealie meal plan") { planner.afterAccept(userId, id, accepted.archivedPlanIds) }
        return view.week(userId, accepted.weekStart).toResponse()
    }

    @PostMapping("/week/plans/{id}/discard")
    fun discard(@PathVariable id: Long, request: HttpServletRequest): ResponseEntity<Void> {
        val userId = request.userId()
        planner.discard(userId, id)
        // The status changed here; the Mealie deletes (one HTTP call each) run on the coach executor, which reads the entry
        // ids when it gets to them (after a sync of this plan that was queued earlier, which stops once the plan is discarded).
        work.later(userId, "Mealie meal plan cleanup") { planner.deleteEntriesOf(userId, id) }
        return ResponseEntity.noContent().build()
    }

    /** R7: re-sends only the meals that are not in Mealie yet. */
    @PostMapping("/week/plans/{id}/mealie-sync")
    fun mealieSync(@PathVariable id: Long, request: HttpServletRequest): ResponseEntity<Void> {
        val userId = request.userId()
        planner.prepareMealieRetry(userId, id)
        work.later(userId, "Mealie retry") { planner.syncMeals(userId, id) }
        return ResponseEntity.status(HttpStatus.ACCEPTED).build()
    }

    @PatchMapping("/week/workouts/{id}")
    fun setStatus(@PathVariable id: Long, @RequestBody body: WorkoutStatusRequest, request: HttpServletRequest): WorkoutResponse {
        val status = when (body.status) {
            "DONE" -> WorkoutStatus.DONE
            "SKIPPED" -> WorkoutStatus.SKIPPED
            "PLANNED" -> WorkoutStatus.PLANNED
            else -> throw PlannerException(PlannerError.INVALID_STATUS)
        }
        // ADR 0025 A17 a: a negative id is an item that is not a plan row; it goes to the occurrence status (an installed client keeps working).
        if (id < 0) {
            val occurrence = PlanSessions.occurrenceIdOf(id) ?: throw PlannerException(PlannerError.PLANNED_WORKOUT_NOT_FOUND)
            return occurrences.setStatus(request.userId(), occurrence, status).toResponse(null)
        }
        return planner.setWorkoutStatus(request.userId(), id, status).toResponse(null)
    }

    /** ADR 0021 R44: stores an OPEN USER proposal with the new day; nothing is applied until the card is accepted. */
    @PostMapping("/week/workouts/{id}/move")
    fun move(@PathVariable id: Long, @RequestBody body: MoveRequest, request: HttpServletRequest): PlannedWeekResponse {
        val userId = request.userId()
        return view.week(userId, moves.move(userId, id, body.date)).toResponse()
    }

    /** ADR 0025 A15: the status of an item that is not a plan row (`fx:<date>:<HH:mm>` or `ov:<id>`). */
    @PatchMapping("/week/occurrences/{occurrenceId}")
    fun setOccurrenceStatus(@PathVariable occurrenceId: String, @RequestBody body: WorkoutStatusRequest, request: HttpServletRequest): WorkoutResponse {
        val status = when (body.status) {
            "DONE" -> WorkoutStatus.DONE
            "SKIPPED" -> WorkoutStatus.SKIPPED
            "PLANNED" -> WorkoutStatus.PLANNED
            else -> throw PlannerException(PlannerError.INVALID_STATUS)
        }
        return occurrences.setStatus(request.userId(), occurrenceId, status).toResponse(null)
    }

    @PostMapping("/coach/proposals/{id}/accept")
    fun acceptProposal(@PathVariable id: Long, request: HttpServletRequest): PlannedWeekResponse {
        val userId = request.userId()
        // Two accepts on one day that collide in the database lose one of them: the suggestion is closed (R27).
        val weekStart = try {
            proposals.accept(userId, id)
        } catch (_: org.springframework.dao.ConcurrencyFailureException) {
            throw PlannerException(PlannerError.PROPOSAL_CLOSED)
        }
        return view.week(userId, weekStart).toResponse()
    }

    @PostMapping("/coach/proposals/{id}/dismiss")
    fun dismissProposal(@PathVariable id: Long, request: HttpServletRequest): ResponseEntity<Void> {
        proposals.dismiss(request.userId(), id)
        return ResponseEntity.noContent().build()
    }
}
