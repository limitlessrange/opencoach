package dev.garmincoach.app.web

import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.journal.DismissReason
import dev.garmincoach.core.journal.InvalidJournalEntryException
import dev.garmincoach.core.journal.JournalDayRef
import dev.garmincoach.core.journal.JournalItem
import dev.garmincoach.core.journal.JournalService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.LocalTime

/**
 * ADR 0010 section 7: the journal. The path comes first (400 before 404), then the body. The body is parsed by hand
 * so that every malformed input is `INVALID_JOURNAL_ENTRY` with fixed text (the input is never echoed).
 */
@RestController
@RequestMapping("/api/journal")
class JournalController(private val service: JournalService, private val json: JsonMapper) {

    @GetMapping
    fun journal(http: HttpServletRequest): JournalResponse = service.journal(http.userId()).toResponse()

    @PutMapping("/{day}/{item}")
    fun put(
        @PathVariable day: String,
        @PathVariable item: String,
        @RequestBody(required = false) body: String?,
        http: HttpServletRequest,
    ): JournalResponse {
        val dayRef = day(day)
        val journalItem = item(item)
        val node = parse(body, required = false)
        val time = time(node)
        val parts = parts(node)
        return service.put(http.userId(), dayRef, journalItem, time, parts).toResponse()
    }

    @DeleteMapping("/{day}/{item}")
    fun delete(@PathVariable day: String, @PathVariable item: String, http: HttpServletRequest): JournalResponse =
        service.delete(http.userId(), day(day), item(item)).toResponse()

    @PutMapping("/moments/{id}/label")
    fun label(@PathVariable id: String, @RequestBody(required = false) body: String?, http: HttpServletRequest): JournalResponse =
        service.label(http.userId(), id) {
            val node = parse(body, required = true)
            val value = node?.get("item")
            val item = JournalItem.entries.firstOrNull { value != null && value.isString && it.name == value.stringValue() }
                ?: throw InvalidJournalEntryException("item is missing or not a journal item")
            item to parts(node)
        }.toResponse()

    @PutMapping("/moments/{id}/dismiss")
    fun dismiss(@PathVariable id: String, @RequestBody(required = false) body: String?, http: HttpServletRequest): JournalResponse =
        service.dismiss(http.userId(), id) {
            val node = parse(body, required = false)
            val value = node?.get("reason")
            if (value == null || value.isNull) {
                null
            } else {
                DismissReason.entries.firstOrNull { value.isString && it.name == value.stringValue() }
                    ?: throw InvalidJournalEntryException("reason must be one of ${DismissReason.entries.joinToString { it.name }} or null")
            }
        }.toResponse()

    private fun day(value: String): JournalDayRef =
        JournalDayRef.entries.firstOrNull { it.name.lowercase() == value }
            ?: throw InvalidJournalEntryException("day must be today or yesterday")

    private fun item(value: String): JournalItem =
        JournalItem.entries.firstOrNull { it.name == value } ?: throw InvalidJournalEntryException("Unknown journal item")

    /** Blank body = no fields when not [required]; anything else must be a JSON object. */
    private fun parse(body: String?, required: Boolean): JsonNode? {
        if (body.isNullOrBlank() && !required) return null
        val node = try {
            if (body.isNullOrBlank()) null else json.readTree(body)
        } catch (_: RuntimeException) {
            null
        }
        if (node == null || !node.isObject) throw InvalidJournalEntryException("Request body must be a JSON object")
        return node
    }

    private fun time(node: JsonNode?): LocalTime? {
        val value = node?.get("time")
        if (value == null || value.isNull) return null
        val text = if (value.isString) value.stringValue() else null
        if (text == null || !TIME.matches(text)) throw InvalidJournalEntryException("time must be HH:mm (00:00 to 23:59) or null")
        return LocalTime.of(text.substring(0, 2).toInt(), text.substring(3, 5).toInt())
    }

    private fun parts(node: JsonNode?): List<BodyPart> {
        val value = node?.get("parts")
        if (value == null || value.isNull) return emptyList()
        if (!value.isArray) throw InvalidJournalEntryException("parts must be an array of body part ids")
        return (0 until value.size()).map { value.get(it) }.map { p ->
            BodyPart.entries.firstOrNull { p.isString && it.id == p.stringValue() } ?: throw InvalidJournalEntryException("Unknown body part")
        }
    }

    private companion object {
        val TIME = Regex("^([01][0-9]|2[0-3]):[0-5][0-9]$")
    }
}
