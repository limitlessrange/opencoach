package dev.garmincoach.app.web

import dev.garmincoach.core.strength.AdviceDecision
import dev.garmincoach.core.strength.ExerciseSettingValues
import dev.garmincoach.core.strength.InvalidSettingsException
import dev.garmincoach.core.strength.StrengthService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * ADR 0015 section 5. `days` arrives as text so that every malformed or unsupported value is the same 400 problem
 * (like `/api/history`). The settings body is parsed by hand so that every malformed input is `INVALID_SETTINGS` with
 * fixed text (the input is never echoed). Writes pass the `/api` Host/Origin/JSON filter unchanged.
 */
@RestController
@RequestMapping("/api/strength")
class StrengthController(private val service: StrengthService, private val json: JsonMapper) {

    @GetMapping
    fun overview(http: HttpServletRequest): StrengthResponse = service.overview(http.userId()).toResponse()

    @GetMapping("/exercises/{key}")
    fun exercise(@PathVariable key: String, @RequestParam(required = false) days: String?, http: HttpServletRequest): StrengthExerciseResponse =
        service.exercise(http.userId(), key, days(days)).toResponse()

    @PutMapping("/exercises/{key}/settings")
    fun saveSettings(@PathVariable key: String, @RequestBody(required = false) body: String?, http: HttpServletRequest): StrengthExerciseResponse =
        service.saveSettings(http.userId(), key, settings(body), StrengthService.DEFAULT_DAYS).toResponse()

    @DeleteMapping("/exercises/{key}/settings")
    fun deleteSettings(@PathVariable key: String, http: HttpServletRequest): StrengthExerciseResponse =
        service.deleteSettings(http.userId(), key, StrengthService.DEFAULT_DAYS).toResponse()

    /** ADR 0015 K15: pin (idempotent; the sixth is 409 PIN_LIMIT). No body; the exercise response, like the settings writes. */
    @PutMapping("/exercises/{key}/pin")
    fun pin(@PathVariable key: String, http: HttpServletRequest): StrengthExerciseResponse =
        service.pin(http.userId(), key, StrengthService.DEFAULT_DAYS).toResponse()

    @DeleteMapping("/exercises/{key}/pin")
    fun unpin(@PathVariable key: String, http: HttpServletRequest): StrengthExerciseResponse =
        service.unpin(http.userId(), key, StrengthService.DEFAULT_DAYS).toResponse()

    @PutMapping("/advice/{id}/done")
    fun done(@PathVariable id: String, http: HttpServletRequest): StrengthResponse =
        service.decide(http.userId(), id, AdviceDecision.DONE).toResponse()

    @PutMapping("/advice/{id}/dismiss")
    fun dismiss(@PathVariable id: String, http: HttpServletRequest): StrengthResponse =
        service.decide(http.userId(), id, AdviceDecision.DISMISSED).toResponse()

    @DeleteMapping("/advice/{id}")
    fun undo(@PathVariable id: String, http: HttpServletRequest): StrengthResponse = service.undo(http.userId(), id).toResponse()

    private fun days(value: String?): Int {
        val n = if (value == null) StrengthService.DEFAULT_DAYS else value.toIntOrNull()
        if (n == null || n !in StrengthService.ALLOWED_DAYS) throw InvalidParameterException(DAYS_MESSAGE)
        return n
    }

    private fun settings(body: String?): ExerciseSettingValues {
        val node = try {
            if (body.isNullOrBlank()) null else json.readTree(body)
        } catch (_: RuntimeException) {
            null
        }
        if (node == null || !node.isObject) throw InvalidSettingsException("Request body must be a JSON object")
        return ExerciseSettingValues(int(node, "repLow"), int(node, "repHigh"), int(node, "sets"), number(node, "stepKg"))
    }

    private fun int(node: JsonNode, field: String): Int {
        val value = node.get(field)
        if (value == null || !value.isIntegralNumber || !value.canConvertToInt()) throw InvalidSettingsException("$field must be an integer")
        return value.intValue()
    }

    private fun number(node: JsonNode, field: String): Double {
        val value = node.get(field)
        if (value == null || !value.isNumber) throw InvalidSettingsException("$field must be a number")
        return value.doubleValue()
    }

    private companion object {
        val DAYS_MESSAGE = "days must be one of ${StrengthService.ALLOWED_DAYS.joinToString()}"
    }
}
