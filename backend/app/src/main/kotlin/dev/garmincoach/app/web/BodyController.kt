package dev.garmincoach.app.web

import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodyService
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.InvalidBodyEntryException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * ADR 0009 sections 2 and 7: the body log. Only today can be written (no date parameter). The body is parsed by hand so
 * that every malformed input is `INVALID_BODY_ENTRY` with fixed text (the input is never echoed).
 */
@RestController
@RequestMapping("/api/body/today")
class BodyController(private val service: BodyService, private val json: JsonMapper) {

    @PutMapping("/{part}")
    fun putRating(request: HttpServletRequest, @PathVariable part: String, @RequestBody(required = false) body: String?): BodyResponse {
        val p = part(part)
        val node = parse(body)
        val kind = enumOf<BodyKind>(node, "kind")
        val severity = enumOf<BodySeverity>(node, "severity")
        return service.putRating(request.userId(), p, kind, severity, tag(node)).toResponse()
    }

    @DeleteMapping("/{part}")
    fun deleteRating(request: HttpServletRequest, @PathVariable part: String): BodyResponse =
        service.deleteRating(request.userId(), part(part)).toResponse()

    @PutMapping("/{part}/follow-up")
    fun putAnswer(request: HttpServletRequest, @PathVariable part: String, @RequestBody(required = false) body: String?): BodyResponse {
        val p = part(part)
        val node = parse(body)
        return service.putAnswer(request.userId(), p, enumOf<BodyAnswer>(node, "answer"), tag(node)).toResponse()
    }

    private fun part(id: String): BodyPart =
        BodyPart.entries.firstOrNull { it.id == id } ?: throw InvalidBodyEntryException("Unknown body part")

    private fun parse(body: String?): JsonNode {
        val node = try {
            if (body.isNullOrBlank()) null else json.readTree(body)
        } catch (_: RuntimeException) {
            null
        }
        if (node == null || !node.isObject) throw InvalidBodyEntryException("Request body must be a JSON object")
        return node
    }

    private inline fun <reified E : Enum<E>> enumOf(node: JsonNode, field: String): E {
        val value = node.get(field)
        return enumValues<E>().firstOrNull { value != null && value.isString && it.name == value.stringValue() }
            ?: throw InvalidBodyEntryException("$field is missing or not one of ${enumValues<E>().joinToString { it.name }}")
    }

    /** Optional: absent or null = no tag; otherwise a JSON integer (membership in the tag options is the service's). */
    private fun tag(node: JsonNode): Long? {
        val value = node.get("tagActivityId")
        if (value == null || value.isNull) return null
        if (!value.isIntegralNumber || !value.canConvertToLong()) throw InvalidBodyEntryException("tagActivityId must be an integer or null")
        return value.longValue()
    }
}
