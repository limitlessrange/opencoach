package dev.garmincoach.core.coach.port

import dev.garmincoach.core.model.UserId

// ADR 0021 section 1: provider-neutral language model port. No Jackson, no HTTP; JSON travels as String.

enum class ModelStatus { AVAILABLE, NOT_CONFIGURED }

enum class ModelPurpose { DRAFT_WEEK, REPAIR_WEEK, ADJUST, CHAT, ESTIMATE_FOOD, DAILY_NOTE }

enum class ModelStop { END, TOOL_CALLS, LENGTH, REFUSED }

interface LanguageModel {
    val status: ModelStatus

    /**
     * ADR 0029 section 2: true when the adapter can send [ModelImage]s. A model that cannot fails a call with images with
     * [ModelException.ImagesUnsupported]; the backup model (R39) is only used for such a call when it can.
     */
    val acceptsImages: Boolean get() = false

    /** @throws ModelException */
    fun complete(request: ModelRequest): ModelReply
}

data class ModelRequest(
    val purpose: ModelPurpose,
    val system: String,
    val messages: List<ModelMessage>,
    val tools: List<ToolSpec> = emptyList(),
    /** JSON Schema text; the adapter asks for JSON output if it can. */
    val responseSchema: String? = null,
    /** An upper bound for THIS call (e.g. what is left of a chat turn's deadline); null = the adapter's own timeout. An adapter may only shorten its own timeout with it. */
    val timeout: java.time.Duration? = null,
)

sealed interface ModelMessage {
    data class User(val text: String, val images: List<ModelImage> = emptyList()) : ModelMessage
    data class Assistant(val text: String?, val toolCalls: List<ToolCall> = emptyList()) : ModelMessage
    data class ToolResult(val callId: String, val name: String, val json: String, val isError: Boolean = false) : ModelMessage
}

/**
 * ADR 0029 section 2: one photo of a call, `image/jpeg` or `image/png`. Only ever in the request of ONE call: never stored and
 * never logged, so [toString] shows the size only (a data class with a ByteArray would print the identity, and equality is by content).
 */
class ModelImage(val mimeType: String, val bytes: ByteArray) {
    override fun toString() = "ModelImage($mimeType, ${bytes.size} bytes)"
    override fun equals(other: Any?) = other is ModelImage && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    override fun hashCode() = 31 * mimeType.hashCode() + bytes.contentHashCode()
}

data class ToolSpec(val name: String, val description: String, val parametersSchema: String)

/**
 * [providerData] (ADR 0021 R40): opaque provider data the adapter got with the call and must send back with it in the
 * same turn (Gemini 3's thought signature). Core never reads it; it only carries it from the reply into the next request.
 */
data class ToolCall(val id: String, val name: String, val argumentsJson: String, val providerData: String? = null) {
    override fun toString() = "ToolCall(id=$id, name=$name)"
}

/** ADR 0043: what the provider reported for ONE answered call. [model] = the model that answered. Counts only, never text. */
data class ModelUsage(val model: String, val inputTokens: Long?, val outputTokens: Long?, val cachedTokens: Long? = null)

/** [usage] (ADR 0043): set by the adapter that answered; core never reads it. A defaulted field, so positional `ModelReply(text, calls, stop)` stays valid. */
data class ModelReply(val text: String?, val toolCalls: List<ToolCall>, val stop: ModelStop, val usage: ModelUsage? = null)

sealed class ModelException(message: String) : RuntimeException(message) {
    /**
     * Network, 5xx, timeout, unreadable reply. [retryable] (ADR 0021 R39.3): a 5xx the server may recover from within
     * seconds; false for a timeout, an unreachable server or an unreadable reply.
     */
    class Unavailable(message: String, val retryable: Boolean = false) : ModelException(message)

    /** 429. */
    class RateLimited(message: String) : ModelException(message)

    /**
     * ADR 0021 R39.4: the model (and its backup, if any) failed with [Unavailable] or [RateLimited]; the message is the last
     * attempt's fixed text. Callers answer 503 `MODEL_BUSY` instead of 502.
     */
    class Busy(message: String) : ModelException(message)

    /** 400/401/403: a configuration or key problem. */
    class Rejected(message: String) : ModelException(message)

    /** ADR 0029 section 2: the call carries images and the model (or, for a failed main model, its backup) cannot take them. Callers answer 422 `PHOTO_UNSUPPORTED`. */
    class ImagesUnsupported(message: String = "The language model cannot read images") : ModelException(message)
}

/**
 * ADR 0021 R16 item 4: the model of one user. Each user's key is only ever used for that user's calls; a user without
 * a connection gets a model whose status is [ModelStatus.NOT_CONFIGURED].
 */
fun interface LanguageModels {
    fun forUser(userId: UserId): LanguageModel
}
