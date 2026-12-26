package dev.opencoach.app.web

import dev.opencoach.app.account.OwnRetention
import dev.opencoach.app.account.PartChange
import dev.opencoach.app.account.RetentionChange
import dev.opencoach.app.account.RetentionChoice
import dev.opencoach.app.account.RetentionPreview
import dev.opencoach.app.account.RetentionPut
import dev.opencoach.app.auth.AuthException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class RetentionResponse(val history: Int?, val chats: Int?)

data class HistoryPreviewResponse(val keepFrom: String, val days: Int, val workouts: Int)

data class ChatsPreviewResponse(val keepFrom: String, val messages: Int)

data class RetentionPreviewResponse(val history: HistoryPreviewResponse?, val chats: ChatsPreviewResponse?)

private fun RetentionChoice.toResponse() = RetentionResponse(history, chats)

private fun RetentionPreview.toResponse() = RetentionPreviewResponse(
    history?.let { HistoryPreviewResponse(it.keepFrom.toString(), it.days, it.workouts) },
    chats?.let { ChatsPreviewResponse(it.keepFrom.toString(), it.messages) },
)

/**
 * ADR 0049 section 2.5: how long the CURRENT person lets history and coach chats stay. No password (nothing goes before the night, and it can be turned
 * back) and it works with login off (the owner's data): the person comes from [UserScopeFilter] like on every data endpoint. The demo refuses the PUT
 * in [DemoReadOnlyFilter]; the nightly job is `OwnRetentionJob`.
 */
@RestController
@RequestMapping("/api/account/retention")
class RetentionController(private val retention: OwnRetention) {

    @GetMapping
    fun choice(http: HttpServletRequest): RetentionResponse = retention.choice(http.userId().value).toResponse()

    @GetMapping("/preview")
    fun preview(
        @RequestParam(required = false) history: String?,
        @RequestParam(required = false) chats: String?,
        http: HttpServletRequest,
    ): RetentionPreviewResponse {
        val months = monthsOf(history, chats)
        if (history == null && chats == null) throw InvalidParameterException("A preview asks for history, chats or both")
        return retention.preview(http.userId().value, months.history, months.chats).toResponse()
    }

    @PutMapping
    fun save(@RequestBody(required = false) body: Any?, http: HttpServletRequest): RetentionResponse {
        val map = body as? Map<*, *> ?: throw InvalidParameterException("The body must be a JSON object")
        // An absent key leaves that choice as it is; an explicit null keeps everything (a page sends only the group the person tapped).
        fun part(key: String): PartChange = if (map.containsKey(key)) PartChange.Months(whole(map[key])) else PartChange.Unchanged
        val change = RetentionChange(part("history"), part("chats"))
        if (change.sendsNothing) throw InvalidParameterException("history, chats or both are required; null keeps everything")
        val sent = change.over(RetentionChoice(null, null))
        if (!RetentionChoice.valid(sent.history, sent.chats)) throw InvalidParameterException("history is 12, 24, 60 or null; chats is 3, 12 or null")
        val confirmed = when (val value = map["confirmed"]) {
            null -> false
            is Boolean -> value
            else -> throw InvalidParameterException("confirmed must be true or false")
        }
        return when (val result = retention.put(http.userId().value, change, confirmed)) {
            is RetentionPut.Saved -> result.choice.toResponse()
            RetentionPut.ConfirmRequired -> throw AuthException.retentionConfirmRequired()
        }
    }

    /** A JSON number without a fraction, or null; anything else (a string, a fraction, a flag) is a wrong type. */
    private fun whole(value: Any?): Int? = when (value) {
        null -> null
        is Int -> value
        is Long -> value.toInt().takeIf { it.toLong() == value } ?: throw InvalidParameterException("Not a whole number")
        else -> throw InvalidParameterException("Not a whole number")
    }

    private fun monthsOf(history: String?, chats: String?): RetentionChoice {
        val h = history?.let { it.toIntOrNull() ?: throw InvalidParameterException("history must be a number") }
        val c = chats?.let { it.toIntOrNull() ?: throw InvalidParameterException("chats must be a number") }
        if (!RetentionChoice.valid(h, c)) throw InvalidParameterException("history is 12, 24 or 60; chats is 3 or 12")
        return RetentionChoice(h, c)
    }
}
