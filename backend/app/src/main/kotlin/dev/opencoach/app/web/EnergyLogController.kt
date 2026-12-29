package dev.opencoach.app.web

import dev.opencoach.core.energy.CategoryInput
import dev.opencoach.core.energy.BatteryInput
import dev.opencoach.core.energy.BatteryService
import dev.opencoach.core.energy.EnergyCategoryService
import dev.opencoach.core.energy.EnergyMomentService
import dev.opencoach.core.energy.EnergyQuestionService
import dev.opencoach.core.energy.ExerciseInput
import dev.opencoach.core.energy.ExerciseService
import dev.opencoach.core.energy.MomentInput
import dev.opencoach.core.energy.Patch
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** An id in the path that is not a number is the shape 400 (INVALID_PARAMETER), judged before the consent. The text never echoes the value. */
private fun parseCategoryId(text: String): Long = text.toLongOrNull() ?: throw InvalidParameterException("The category id must be a number")

private fun parseMomentId(text: String): UUID = runCatching { UUID.fromString(text) }.getOrNull() ?: throw InvalidParameterException("The moment id must be a UUID")

private fun parseQuestionId(text: String): UUID = runCatching { UUID.fromString(text) }.getOrNull() ?: throw InvalidParameterException("The question id must be a UUID")

/**
 * ADR 0034 sections 4, 5 and 9: the one-tap log and the daily check of the CURRENT user, through the unchanged `/api` filter and the login session.
 * Check order of every write: auth, body shape (400 INVALID_PARAMETER), consent (409 ENERGY_CONSENT_REQUIRED), fields (400 `*_INVALID` with `field`),
 * not found (404). Reads need no consent, like `GET /api/energy/settings`. Nothing here logs a request, a body or a value (section 2.4).
 */
@RestController
@RequestMapping("/api/energy")
class EnergyLogController(
    private val categories: EnergyCategoryService,
    private val moments: EnergyMomentService,
    private val questions: EnergyQuestionService,
    private val batteries: BatteryService,
    private val exercises: ExerciseService,
) {

    @GetMapping("/categories")
    fun listCategories(request: HttpServletRequest): CategoriesResponse = categories.list(request.userId()).toResponse()

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    fun createCategory(@RequestBody(required = false) body: Any?, request: HttpServletRequest): OwnCategoryResponse {
        val json = bodyObject(body)
        return categories.create(request.userId(), CategoryInput(json["name"], json["icon"])).toResponse()
    }

    @PutMapping("/categories/{id}")
    fun updateCategory(@PathVariable id: String, @RequestBody(required = false) body: Any?, request: HttpServletRequest): OwnCategoryResponse {
        val parsed = parseCategoryId(id)
        val json = bodyObject(body)
        return categories.update(request.userId(), parsed, CategoryInput(json["name"], json["icon"])).toResponse()
    }

    /** Archives a category that moments use, deletes one without (ADR 0034 section 4.4). */
    @DeleteMapping("/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteCategory(@PathVariable id: String, request: HttpServletRequest) {
        categories.delete(request.userId(), parseCategoryId(id))
    }

    /** Create or update by the client's id: a retry or a double tap writes the one row. */
    @PutMapping("/moments/{id}")
    fun saveMoment(@PathVariable id: String, @RequestBody(required = false) body: Any?, request: HttpServletRequest): EnergyMomentResponse {
        val parsed = parseMomentId(id)
        val json = bodyObject(body)
        return moments.save(request.userId(), parsed, MomentInput(json["category"], json["ownCategory"], json["at"], json["minutes"], json["question"])).toResponse()
    }

    /** 204 also when there is no such moment. `undo=true` takes the answer to its question back too (ADR 0034 section 20.5); any other value is a plain delete. */
    @DeleteMapping("/moments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteMoment(@PathVariable id: String, @RequestParam(required = false) undo: String?, request: HttpServletRequest) {
        moments.delete(request.userId(), parseMomentId(id), undo = undo == "true")
    }

    /**
     * ADR 0034 section 20.5: "niets bijzonders". The body is not read. 204 also when nothing changed: an unknown question, another person's, one that is too
     * old, or one that is no longer open.
     */
    @PutMapping("/questions/{id}/nothing")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setQuestionAside(@PathVariable id: String, request: HttpServletRequest) {
        questions.nothing(request.userId(), parseQuestionId(id))
    }

    /** Takes "niets bijzonders" back; an activity that another device gave as the answer stays. 204 as [setQuestionAside]. */
    @DeleteMapping("/questions/{id}/nothing")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun takeQuestionBack(@PathVariable id: String, request: HttpServletRequest) {
        questions.undoNothing(request.userId(), parseQuestionId(id))
    }

    /**
     * ADR 0035 section 5.3: answers per statement for a date (today or yesterday). Order: auth, shape (400 INVALID_PARAMETER: the body or `answers` is
     * not an object), consent 409, then `date`, `item`, `answer`, `overLimit` (400 BATTERY_INVALID with `field`). All or nothing.
     */
    @PutMapping("/batteries/{date}")
    fun saveBatteries(@PathVariable date: String, @RequestBody(required = false) body: Any?, request: HttpServletRequest): BatteryDayResponse {
        val json = bodyObject(body)
        val answers = if (json.containsKey("answers")) {
            json["answers"] as? Map<*, *> ?: throw InvalidParameterException("answers must be a JSON object")
        } else {
            null
        }
        val overLimit: Patch<Any?> = if (json.containsKey("overLimit")) Patch.Value(json["overLimit"]) else Patch.Absent
        return batteries.save(request.userId(), date, BatteryInput(answers, overLimit)).toResponse()
    }

    /**
     * ADR 0035 section 12.6: what the person did with something small. Order: auth, shape (400 INVALID_PARAMETER: the body is not an object), consent 409, then
     * `date` (not today), `state`, `part`, `number` (400 EXERCISE_INVALID with `field`), then 409 EXERCISE_GONE. The 200 is the `batteries` object of today.
     */
    @PutMapping("/exercise/{date}")
    fun saveExercise(@PathVariable date: String, @RequestBody(required = false) body: Any?, request: HttpServletRequest): BatteryDayResponse {
        val json = bodyObject(body)
        return exercises.put(request.userId(), date, ExerciseInput(json["state"], json["part"], json["number"])).toResponse()
    }

    /** ADR 0035 section 5.4: retired, right after auth: the body and the date are not read, nothing is read or written (EB10). */
    @PutMapping("/check/{date}")
    fun saveCheck(): Unit = throw CheckRetiredException()

    /** ADR 0035 section 5.4: retired like the PUT. */
    @DeleteMapping("/check/{date}")
    fun deleteCheck(): Unit = throw CheckRetiredException()
}

/** 410 CHECK_RETIRED: the one-number daily check was replaced by the batteries (ADR 0035 section 5.4). */
class CheckRetiredException : RuntimeException("The daily check has been replaced")
