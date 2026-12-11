package dev.garmincoach.app.web

import com.fasterxml.jackson.annotation.JsonCreator
import dev.garmincoach.core.food.BodyDraft
import dev.garmincoach.core.food.BodyProfile
import dev.garmincoach.core.food.BodyProfileService
import dev.garmincoach.core.food.BodyUnder18Exception
import dev.garmincoach.core.food.InvalidBodyException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** The body data as the API shows it (ADR 0033 section 9). Sensitive (section 7): [toString] never prints a value. */
data class BodyDataResponse(val heightCm: Int, val birthYear: Int, val sex: String, val activity: String) {
    override fun toString(): String = "BodyDataResponse(redacted)"
}

/** `{"body": {...}}`, or `{"body": null}` without a row. */
data class FoodBodyResponse(val body: BodyDataResponse?) {
    override fun toString(): String = "FoodBodyResponse(redacted)"
}

/**
 * The PUT body as Jackson read it (any JSON: the controller checks it is an object), wrapped so that Spring's DEBUG line "Read ... to [...]"
 * and any other print show no value (section 7). A plain `Map` would print every field.
 */
class FoodBodyRequest @JsonCreator(mode = JsonCreator.Mode.DELEGATING) constructor(val json: Any?) {
    override fun toString(): String = "FoodBodyRequest(***)"
}

private fun BodyProfile.toResponse() = BodyDataResponse(heightCm, birthYear, sex.name, activity.name)

/**
 * ADR 0033 sections 5.4 and 9: `GET/PUT/DELETE /api/food/body` of the CURRENT user, through the unchanged `/api` filter and the login session.
 * Allowed in every mode. Check order (section 9): auth, body shape (`400 INVALID_PARAMETER`: not a JSON object), field validation
 * (`400 BODY_INVALID` with `field`, then `400 BODY_UNDER_18`). Unknown body fields are ignored. The problems carry fixed texts and a field
 * name, never a value (section 7); their handlers live here because only this controller raises them.
 */
@RestController
@RequestMapping("/api/food/body")
class FoodBodyController(private val service: BodyProfileService) {

    @GetMapping
    fun get(request: HttpServletRequest): FoodBodyResponse = FoodBodyResponse(service.find(request.userId())?.toResponse())

    @PutMapping
    fun put(@RequestBody(required = false) body: FoodBodyRequest?, request: HttpServletRequest): FoodBodyResponse {
        val fields = body?.json as? Map<*, *> ?: throw InvalidParameterException("The body must be a JSON object")
        val draft = BodyDraft(
            heightCm = wholeNumber(fields["heightCm"]),
            birthYear = wholeNumber(fields["birthYear"]),
            sex = fields["sex"] as? String,
            activity = fields["activity"] as? String,
        )
        return FoodBodyResponse(service.save(request.userId(), draft).toResponse())
    }

    @DeleteMapping
    fun delete(request: HttpServletRequest): ResponseEntity<Void> {
        service.delete(request.userId())
        return ResponseEntity.noContent().build()
    }

    @ExceptionHandler(InvalidBodyException::class)
    fun handleInvalidBody(e: InvalidBodyException): ProblemDetail =
        problem("The body data has a value that is out of range", "BODY_INVALID").also { it.setProperty("field", e.field.wire) }

    @ExceptionHandler(BodyUnder18Exception::class)
    fun handleUnder18(): ProblemDetail = problem("A daily target is given from 18", "BODY_UNDER_18")

    private fun problem(detail: String, code: String): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail).also { it.setProperty("code", code) }

    /** A JSON number without a fraction that fits an Int (178 and 178.0); anything else (a string, 178.5, a boolean) is null, i.e. invalid. */
    private fun wholeNumber(value: Any?): Int? {
        val number = value as? Number ?: return null
        val asDouble = number.toDouble()
        if (asDouble % 1.0 != 0.0 || asDouble < Int.MIN_VALUE || asDouble > Int.MAX_VALUE) return null
        return asDouble.toInt()
    }
}
