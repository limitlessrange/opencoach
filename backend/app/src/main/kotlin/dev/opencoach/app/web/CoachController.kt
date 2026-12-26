package dev.opencoach.app.web

import dev.opencoach.app.auth.AuthException
import dev.opencoach.app.auth.Role
import dev.opencoach.app.coach.CoachConnectionInput
import dev.opencoach.app.coach.CoachConnectionService
import dev.opencoach.app.coach.CoachConnectionView
import dev.opencoach.app.coach.MealieDefaultService
import dev.opencoach.app.coach.MealieDefaultView
import dev.opencoach.app.coach.PriceInput
import dev.opencoach.app.coach.SetupService
import dev.opencoach.app.coach.CoachActionTransactions
import dev.opencoach.app.coach.cost.Cost
import dev.opencoach.core.coach.ActionCard
import dev.opencoach.core.coach.ActionOutcome
import dev.opencoach.core.coach.MessageExtras
import dev.opencoach.core.chat.ChatError
import dev.opencoach.core.chat.ChatException
import dev.opencoach.core.chat.CoachChatService
import dev.opencoach.core.chat.DailyNoteService
import com.fasterxml.jackson.annotation.JsonInclude
import dev.opencoach.core.chat.port.CoachMessage
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonSetter
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import java.time.Instant

/** `PUT /api/coach/connection` (ADR 0021 R16.3). `toString` hides the key, so that logging the request can never leak it. [apiKey] null = keep. */
data class CoachConnectionRequest(
    val provider: String?,
    val baseUrl: String?,
    val model: String?,
    val providerName: String?,
    val apiKey: String?,
    val structuredOutput: Boolean?,
) {
    /**
     * ADR 0021 R39.2: the backup model; null or blank = none. An ABSENT field keeps the stored one (R39 review: a client
     * that does not know the field yet, such as an older app, must not clear a backup set elsewhere), so the setter
     * records that the field was sent.
     */
    var fallbackModel: String? = null
        @JsonSetter("fallbackModel") set(value) {
            field = value
            fallbackModelSent = true
        }

    @get:JsonIgnore
    var fallbackModelSent: Boolean = false
        private set

    private val priceFields = PriceFields()

    /** ADR 0043 C10: the user's price of [model], USD per million tokens; absent = keep (dropped when the model changes), both null = clear. */
    var inputUsdPerMillion: JsonNode?
        get() = null
        @JsonSetter("inputUsdPerMillion") set(value) = priceFields.input(value)

    var outputUsdPerMillion: JsonNode?
        get() = null
        @JsonSetter("outputUsdPerMillion") set(value) = priceFields.output(value)

    fun price(): PriceInput = priceFields.toInput()

    override fun toString() = "CoachConnectionRequest(***)"
}

/**
 * The two optional price keys of a request as sent (ADR 0043 C10): a JSON number, null, or something else (malformed, answered 400 in the
 * contract's order by [PriceInput.validated]); "sent" is true when at least one key was in the body.
 */
class PriceFields {
    private var input: BigDecimal? = null
    private var output: BigDecimal? = null
    private var sent = false
    private var malformed = false

    fun input(node: JsonNode?) {
        input = number(node)
    }

    fun output(node: JsonNode?) {
        output = number(node)
    }

    private fun number(node: JsonNode?): BigDecimal? {
        sent = true
        if (node == null || node.isNull) return null
        if (node.isNumber) return node.decimalValue()
        malformed = true
        return null
    }

    fun toInput() = if (sent) PriceInput(input, output, sent = true, malformed = malformed) else PriceInput.ABSENT
}

/** `POST /api/coach/connection/estimate` (ADR 0043 C11): the link form's model, address and optional price; nothing is stored. */
class CoachEstimateRequest(val baseUrl: String?, val model: String?) {
    private val priceFields = PriceFields()

    var inputUsdPerMillion: JsonNode?
        get() = null
        @JsonSetter("inputUsdPerMillion") set(value) = priceFields.input(value)

    var outputUsdPerMillion: JsonNode?
        get() = null
        @JsonSetter("outputUsdPerMillion") set(value) = priceFields.output(value)

    fun price(): PriceInput = priceFields.toInput()

    override fun toString() = "CoachEstimateRequest(***)"
}

data class CoachEstimateResponse(val cost: Cost?)

/** `POST /api/coach/connection/models` (R34). `toString` hides the key. */
data class CoachModelsRequest(val provider: String?, val baseUrl: String?, val apiKey: String?) {
    override fun toString() = "CoachModelsRequest(***)"
}

data class CoachModelsResponse(val models: List<String>)

/**
 * ADR 0021 R16.3: each user's OWN language model. The key is write-only (as the Garmin key, ADR 0002): no endpoint returns
 * it, only `apiKeySet`.
 */
@RestController
@RequestMapping("/api/coach/connection")
class CoachConnectionController(private val service: CoachConnectionService) {

    @GetMapping
    fun connection(request: HttpServletRequest): CoachConnectionView = service.view(request.userId())

    @PutMapping
    fun save(@RequestBody body: CoachConnectionRequest, request: HttpServletRequest): CoachConnectionView =
        service.save(request.userId(), CoachConnectionInput(
            body.provider, body.baseUrl, body.model, body.providerName, body.apiKey, body.structuredOutput, body.fallbackModel,
            keepFallback = !body.fallbackModelSent, price = body.price(),
        ))

    /** ADR 0043 C11: pure computation for the link form (no model call, nothing stored, no 409). */
    @PostMapping("/estimate")
    fun estimate(@RequestBody body: CoachEstimateRequest): CoachEstimateResponse = CoachEstimateResponse(service.estimate(body.baseUrl, body.model, body.price()))

    @PostMapping("/models")
    fun models(@RequestBody body: CoachModelsRequest, request: HttpServletRequest): CoachModelsResponse =
        CoachModelsResponse(service.listModels(request.userId(), body.provider, body.baseUrl, body.apiKey))

    @DeleteMapping
    fun delete(request: HttpServletRequest): ResponseEntity<Void> {
        service.delete(request.userId())
        return ResponseEntity.noContent().build()
    }
}

/** `POST /api/coach/messages` (ADR 0021 section 9, R5): [language] (`nl` | `en`) is stored on the profile. */
data class CoachMessageRequest(val text: String?, val language: String?, val photo: PhotoBody? = null)

/** ADR 0025 section 5: a card the person taps; every text is rendered by the server in the profile's language. */
data class ActionCardResponse(
    val id: Long,
    val kind: String,
    val status: String,
    val title: String,
    val lines: List<String>,
    val confirmLabel: String,
    val dismissLabel: String,
    val doneText: String?,
    val refresh: List<String>,
)

data class CoachLinkResponse(val route: String, val label: String)

/** [actions] and [links] are empty arrays when the message has none (ADR 0025 section 5). */
data class CoachMessageResponse(
    val id: Long,
    val role: String,
    val text: String,
    val createdAt: Instant,
    val proposalIds: List<Long>,
    val kind: String,
    val actions: List<ActionCardResponse> = emptyList(),
    val links: List<CoachLinkResponse> = emptyList(),
    /** ADR 0029: the person sent a photo with this message (the text then starts with the marker `[foto]`/`[photo]`); the photo itself is never kept. */
    val photo: Boolean = false,
)

/** `POST /api/coach/actions/{id}/accept|dismiss` answer (ADR 0025 section 5). */
data class ActionResponse(val action: ActionCardResponse)

internal fun ActionCard.toResponse() = ActionCardResponse(id, kind, status, title, lines, confirmLabel, dismissLabel, doneText, refresh)

data class CoachMessagesResponse(val messages: List<CoachMessageResponse>, val hasMore: Boolean)

data class CoachReplyResponse(val reply: CoachMessageResponse, val proposals: List<ProposalResponse>)

/** `POST /api/coach/messages/open` (R37): [language] as in the send request; the body is optional. */
data class CoachOpenRequest(val language: String?, val intent: String? = null)

/** [proposals] is always empty (R37.2 drops them); kept so clients parse it like [CoachReplyResponse]. */
data class CoachOpenResponse(val reply: CoachMessageResponse?, val proposals: List<ProposalResponse> = emptyList())

internal fun CoachMessage.toResponse(extras: MessageExtras = MessageExtras()) = CoachMessageResponse(
    id, role.name, text, createdAt, proposalIds, kind.name,
    extras.actions.map { it.toResponse() }, extras.links.map { CoachLinkResponse(it.route, it.label) }, photo,
)

/**
 * ADR 0021 section 5 and 9. A turn runs synchronously in the request (the client waits up to 120 s) and holds no database
 * transaction while the model works; a turn that fails stores nothing (R8).
 */
@RestController
@RequestMapping("/api/coach/messages")
class CoachChatController(private val chat: CoachChatService) {

    @GetMapping
    fun messages(
        @RequestParam(required = false) before: Long?,
        @RequestParam(required = false, defaultValue = "30") limit: Int,
        request: HttpServletRequest,
    ): CoachMessagesResponse {
        val page = chat.history(request.userId(), before, limit)
        return CoachMessagesResponse(page.messages.map { it.toResponse(page.extras[it.id] ?: MessageExtras()) }, page.hasMore)
    }

    @PostMapping
    fun send(@RequestBody body: CoachMessageRequest, request: HttpServletRequest): CoachReplyResponse {
        val turn = chat.send(request.userId(), body.text.orEmpty(), body.language, Photos.check(body.photo))
        return CoachReplyResponse(turn.reply.toResponse(turn.extras), turn.proposals.map { it.toResponse() })
    }

    /** ADR 0021 R37: the coach opens the intake in an empty conversation. An empty or missing body is fine; `reply` null = nothing to open. */
    @PostMapping("/open")
    fun open(@RequestBody(required = false) body: CoachOpenRequest?, request: HttpServletRequest): CoachOpenResponse {
        // The opening stores no cards or links (ADR 0025 section 4). `intent` "CHECKIN" (A10.1): the check-in questions, also in a conversation with messages.
        val reply = when (body?.intent) {
            null -> chat.open(request.userId(), body?.language)
            "CHECKIN" -> chat.openCheckin(request.userId(), body.language)
            else -> throw ChatException(ChatError.INVALID_INTENT)
        }
        return CoachOpenResponse(reply?.toResponse())
    }
}

/** ADR 0027 N8: the workout the note asks about, while it has no feel. */
data class NoteFeelAskResponse(val activityId: Long)

/** `GET /api/coach/note` (ADR 0027 section 3): `status` READY, WRITING or NONE; the other fields are absent when they do not apply. */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class CoachNoteResponse(
    val status: String, val date: String? = null, val partOfDay: String? = null, val text: String? = null, val writtenAt: Instant? = null,
    val feelAsk: NoteFeelAskResponse? = null,
)

/** ADR 0027: the note never waits for the model; a missing note is written on the coach executor and answered WRITING. */
@RestController
@RequestMapping("/api/coach/note")
class CoachNoteController(private val notes: DailyNoteService) {

    @GetMapping
    fun note(request: HttpServletRequest): CoachNoteResponse {
        val v = notes.current(request.userId())
        return CoachNoteResponse(v.state.name, v.date?.toString(), v.part?.name, v.text, v.writtenAt, v.feelAskActivityId?.let(::NoteFeelAskResponse))
    }
}

/** The refusals of the tap endpoints (ADR 0025 section 5); [card] is set for 422 (the FAILED card). Fixed texts, never payload. */
class CoachActionProblem(val status: HttpStatus, val code: String, message: String, val card: ActionCardResponse? = null) : RuntimeException(message)

/** ADR 0025 section 5: tap a card. The card's own user only (another user's id is a 404); the tap runs once. */
@RestController
@RequestMapping("/api/coach/actions")
class CoachActionController(private val transactions: CoachActionTransactions) {

    @PostMapping("/{id}/accept")
    fun accept(@PathVariable id: Long, request: HttpServletRequest): ActionResponse = when (val outcome = transactions.accept(request.userId(), id)) {
        is ActionOutcome.Decided -> ActionResponse(outcome.card.toResponse())
        is ActionOutcome.Invalid -> throw CoachActionProblem(HttpStatus.UNPROCESSABLE_CONTENT, "ACTION_INVALID", "The action can no longer be done; nothing changed", outcome.card.toResponse())
        ActionOutcome.NotFound -> throw notFound()
        ActionOutcome.Closed -> throw closed()
    }

    @PostMapping("/{id}/dismiss")
    fun dismiss(@PathVariable id: Long, request: HttpServletRequest): ActionResponse = when (val outcome = transactions.dismiss(request.userId(), id)) {
        is ActionOutcome.Decided -> ActionResponse(outcome.card.toResponse())
        ActionOutcome.NotFound -> throw notFound()
        ActionOutcome.Closed -> throw closed()
        is ActionOutcome.Invalid -> throw closed() // dismiss never fails; unreachable
    }

    private fun notFound() = CoachActionProblem(HttpStatus.NOT_FOUND, "ACTION_NOT_FOUND", "No such action")

    private fun closed() = CoachActionProblem(HttpStatus.CONFLICT, "ACTION_CLOSED", "The action is already done or dismissed")
}

data class SetupStepResponse(val id: String, val done: Boolean)

data class SetupResponse(val steps: List<SetupStepResponse>, val show: Boolean)

/** `GET /api/setup` and `POST /api/setup/dismiss` (ADR 0021 R15.4, R16.6): the first-time setup checklist of the current user. */
@RestController
@RequestMapping("/api/setup")
class SetupController(private val service: SetupService) {

    @GetMapping
    fun setup(request: HttpServletRequest): SetupResponse {
        val user = checkNotNull(SessionRequests.currentUser(request)) { "no current user on a data request" }
        val view = service.setup(request.userId(), user.role)
        return SetupResponse(view.steps.map { SetupStepResponse(it.id.name, it.done) }, view.show)
    }

    @PostMapping("/dismiss")
    fun dismiss(request: HttpServletRequest): ResponseEntity<Void> {
        service.dismiss(request.userId())
        return ResponseEntity.noContent().build()
    }
}

data class AdminMealieRequest(val defaultUrl: String?)

data class AdminSetupResponse(val mealie: MealieDefaultView)

/**
 * ADR 0021 R15.3, R16.3: server-wide settings, ADMIN only (`403 ADMIN_REQUIRED` for a USER; with auth off the owner is an
 * admin). Only the household Mealie address is left: every model connection is per user.
 */
@RestController
@RequestMapping("/api/admin")
class AdminSetupController(private val mealie: MealieDefaultService) {

    @GetMapping("/setup")
    fun setup(request: HttpServletRequest): AdminSetupResponse {
        requireAdmin(request)
        return AdminSetupResponse(mealie.view())
    }

    @PutMapping("/mealie")
    fun saveMealie(@RequestBody body: AdminMealieRequest, request: HttpServletRequest): AdminSetupResponse {
        requireAdmin(request)
        mealie.save(body.defaultUrl)
        return AdminSetupResponse(mealie.view())
    }

    private fun requireAdmin(request: HttpServletRequest) {
        val user = checkNotNull(SessionRequests.currentUser(request)) { "no current user on a data request" }
        if (user.role != Role.ADMIN) throw AuthException.adminRequired()
    }
}
