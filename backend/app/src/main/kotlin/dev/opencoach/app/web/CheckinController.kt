package dev.opencoach.app.web

import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.checkin.InvalidCheckinException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * ADR 0008 sections 3 and 4, ADR 0009 section 3 (energy only; unknown fields such as the old soreness/areas are
 * ignored). No date parameter: only today can be read or written here ("today" in
 * `garmincoach.sync.zone`, computed per request). The body is parsed by hand so that "4", 3.5, null and malformed JSON
 * are all `INVALID_CHECKIN` instead of being coerced by Jackson.
 */
@RestController
@RequestMapping("/api/checkin")
class CheckinController(private val service: CheckinService, private val json: JsonMapper) {

    @GetMapping("/today")
    fun today(request: HttpServletRequest): TodayCheckinResponse {
        val date = service.today()
        return TodayCheckinResponse(date, service.find(request.userId(), date)?.toResponse())
    }

    @PutMapping("/today")
    fun saveToday(request: HttpServletRequest, @RequestBody(required = false) body: String?): CheckInResponse =
        service.saveToday(request.userId(), energy(parse(body))).toResponse()

    private fun parse(body: String?): JsonNode {
        val node = try {
            if (body.isNullOrBlank()) null else json.readTree(body)
        } catch (_: JacksonException) {
            null
        }
        if (node == null || !node.isObject) throw InvalidCheckinException("Request body must be a JSON object")
        return node
    }

    /** A JSON integer; strings, decimals (also 4.0) and null are rejected. The range is checked by the service. */
    private fun energy(node: JsonNode): Int {
        val value = node.get("energy")
        if (value == null || !value.isIntegralNumber || !value.canConvertToInt()) {
            throw InvalidCheckinException("energy must be an integer from 1 to 5")
        }
        return value.intValue()
    }
}
