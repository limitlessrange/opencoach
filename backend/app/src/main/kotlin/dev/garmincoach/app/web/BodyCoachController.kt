package dev.garmincoach.app.web

import dev.garmincoach.core.bodycoach.BodyCoachService
import dev.garmincoach.core.status.InvalidPartException
import dev.garmincoach.core.strength.UnknownExerciseException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.json.JsonMapper

/**
 * ADR 0016 section 5. The done body is parsed by hand so that every malformed input is `INVALID_PART` with fixed text
 * (the input is never echoed). Writes pass the `/api` Host/Origin/JSON filter unchanged. Photos come from the classpath.
 */
@RestController
class BodyCoachController(private val service: BodyCoachService, private val json: JsonMapper) {

    @GetMapping("/api/body/suggestions")
    fun suggestions(request: HttpServletRequest): SuggestionsResponse = service.suggestions(request.userId()).toResponse()

    @GetMapping("/api/body/suggestions/{part}")
    fun suggestion(request: HttpServletRequest, @PathVariable part: String): PartSuggestionsResponse =
        service.suggestion(request.userId(), part).toResponse()

    @GetMapping("/api/exercises/{id}")
    fun exercise(@PathVariable id: String): LibraryExerciseResponse = service.exercise(id).toResponse(service.librarySource)

    @GetMapping("/api/exercises/{id}/photos/{n}")
    fun photo(@PathVariable id: String, @PathVariable n: String): ResponseEntity<ByteArray> {
        val index = n.takeIf { INDEX.matches(it) }?.toIntOrNull() ?: throw UnknownExerciseException()
        return ResponseEntity.ok()
            .contentType(MediaType.IMAGE_JPEG)
            .header(HttpHeaders.CACHE_CONTROL, IMMUTABLE_CACHE)
            .body(service.photo(id, index))
    }

    @PutMapping("/api/exercises/{id}/done")
    fun done(request: HttpServletRequest, @PathVariable id: String, @RequestBody(required = false) body: String?): PartSuggestionsResponse =
        service.markDone(request.userId(), id, part(body)).toResponse()

    @DeleteMapping("/api/exercises/{id}/done")
    fun undo(request: HttpServletRequest, @PathVariable id: String, @RequestParam(required = false) part: String?): PartSuggestionsResponse =
        service.undoDone(request.userId(), id, part).toResponse()

    private fun part(body: String?): String {
        val node = try {
            if (body.isNullOrBlank()) null else json.readTree(body)
        } catch (_: RuntimeException) {
            null
        }
        val value = node?.takeIf { it.isObject }?.get("part")
        if (value == null || !value.isString) throw InvalidPartException()
        return value.stringValue()
    }

    private companion object {
        val INDEX = Regex("^(0|[1-9][0-9]{0,3})$")
        const val IMMUTABLE_CACHE = "public, max-age=31536000, immutable"
    }
}
