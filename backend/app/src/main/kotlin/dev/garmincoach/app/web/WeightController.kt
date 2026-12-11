package dev.garmincoach.app.web

import com.fasterxml.jackson.annotation.JsonCreator
import dev.garmincoach.core.weight.InvalidManualWeightException
import dev.garmincoach.core.weight.ManualWeightService
import dev.garmincoach.core.weight.WeightService
import jakarta.servlet.http.HttpServletRequest
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * The PUT body as Jackson read it (any JSON: the controller checks it is an object), wrapped like `FoodBodyRequest` so that Spring's DEBUG line
 * "Read ... to [...]" and any other print show no kg (ADR 0033 E28). A plain `Map` would print the value.
 */
class ManualWeightRequest @JsonCreator(mode = JsonCreator.Mode.DELEGATING) constructor(val json: Any?) {
    override fun toString(): String = "ManualWeightRequest(***)"
}

/**
 * ADR 0021 section 9: no parameters; the last 90 days with a weigh-in, judged in `garmincoach.sync.zone`.
 * ADR 0033 sections 5.3 and 9: the person's own weigh-ins. Check order: auth, path and body shape (400), `GARMIN_CONNECTED` (409), ranges (400), then the write.
 */
@RestController
@RequestMapping("/api")
class WeightController(private val service: WeightService, private val manual: ManualWeightService) {

    @GetMapping("/weight")
    fun weight(http: HttpServletRequest): WeightResponse = service.trend(http.userId()).toResponse()

    /** `{"kg": 81.4}` for one date; a second entry for the same date replaces the first. Answers the `GET /api/weight` body. */
    @PutMapping("/weight/manual/{date}")
    fun enter(@PathVariable date: String, @RequestBody(required = false) body: ManualWeightRequest?, http: HttpServletRequest): WeightResponse {
        val day = parseDate(date)
        val map = body?.json as? Map<*, *> ?: throw InvalidParameterException("The body must be a JSON object")
        val kg = (map["kg"] as? Number)?.let { BigDecimal(it.toString()) } ?: throw InvalidManualWeightException("kg")
        val userId = http.userId()
        manual.enter(userId, day, kg)
        return service.trend(userId).toResponse()
    }

    /** `204`, also when there was none; always allowed, whatever the mode. */
    @DeleteMapping("/weight/manual/{date}")
    fun delete(@PathVariable date: String, http: HttpServletRequest): ResponseEntity<Void> {
        manual.delete(http.userId(), parseDate(date))
        return ResponseEntity.noContent().build()
    }

    private fun parseDate(text: String): LocalDate = try {
        LocalDate.parse(text)
    } catch (_: DateTimeParseException) {
        throw InvalidManualWeightException("date")
    }

    /** 400 WEIGHT_INVALID with the `field` that is wrong (`kg | date`); fixed text, never the value. */
    @ExceptionHandler(InvalidManualWeightException::class)
    fun handleInvalid(e: InvalidManualWeightException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message.orEmpty()).also {
            it.setProperty("code", "WEIGHT_INVALID")
            it.setProperty("field", e.field)
        }
}
