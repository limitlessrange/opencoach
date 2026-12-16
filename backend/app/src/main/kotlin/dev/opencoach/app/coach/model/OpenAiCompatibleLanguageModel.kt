package dev.opencoach.app.coach.model

import dev.opencoach.app.integrations.OutboundException
import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.core.coach.port.LanguageModel
import dev.opencoach.core.coach.port.ModelException
import dev.opencoach.core.coach.port.ModelMessage
import dev.opencoach.core.coach.port.ModelPurpose
import dev.opencoach.core.coach.port.ModelReply
import dev.opencoach.core.coach.port.ModelRequest
import dev.opencoach.core.coach.port.ModelStatus
import dev.opencoach.core.coach.port.ModelStop
import dev.opencoach.core.coach.port.ModelUsage
import dev.opencoach.core.coach.port.ToolCall
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.net.URI

/**
 * ADR 0021 section 1, provider `openai-compatible`: one `POST {baseUrl}chat/completions` per [complete], over the JDK
 * [OutboundHttp] and Jackson (no SDK). Covers Gemini's OpenAI endpoint, Ollama, LM Studio, vLLM and any
 * `/chat/completions` server.
 *
 * The request carries `model`, `messages` (system first), `tools` (`type: function`) and, when the request has a
 * response schema and [structuredOutput] is on, `response_format: json_schema` with `strict: true`. `Authorization:
 * Bearer` is sent only when there is a key. The reply's `finish_reason` maps `stop` to END, `tool_calls` to TOOL_CALLS,
 * `length` to LENGTH and `content_filter` to REFUSED. 429 is [ModelException.RateLimited]; the other 4xx (400, 401, 403 ...)
 * are [ModelException.Rejected] (a configuration or key problem); 5xx, timeouts, network errors and a body that is not
 * a chat completion are [ModelException.Unavailable]. No retry here: core decides.
 *
 * The key and the provider's bodies never leave this class: exception messages are fixed text with at most the status
 * code (an error body can echo the request), nothing is logged, and [toString] hides everything.
 *
 * [shortThinking] (ADR 0021 R38): for a thinking model (Gemini 3) the food estimate and the chat ask for
 * `reasoning_effort: low`, so a short answer does not run past the 30 s estimate limit; planning keeps the model's default.
 * Only set for a provider and model known to accept the field ([acceptsReasoningEffort]); other servers may reject unknown fields.
 *
 * [cacheKey] (ADR 0021 R49.6): sends `prompt_cache_key`, one fixed word per purpose, for a provider that documents it ([acceptsCacheKey]).
 */
class OpenAiCompatibleLanguageModel(
    /** Ends with `/`. */
    private val baseUrl: URI,
    private val model: String,
    private val apiKey: String?,
    private val structuredOutput: Boolean,
    private val http: OutboundHttp,
    private val mapper: JsonMapper,
    private val shortThinking: Boolean = false,
    /** ADR 0029: this model on this server takes `image_url` parts ([acceptsImages]); any other fails a call with images with [ModelException.ImagesUnsupported]. */
    private val images: Boolean = false,
    private val cacheKey: Boolean = false,
) : LanguageModel {

    override val status: ModelStatus = ModelStatus.AVAILABLE

    override val acceptsImages: Boolean = images

    override fun complete(request: ModelRequest): ModelReply {
        if (!images && request.messages.any { it is ModelMessage.User && it.images.isNotEmpty() }) throw ModelException.ImagesUnsupported()
        val body = mapper.writeValueAsString(requestBody(request))
        val headers = buildMap {
            put("Content-Type", "application/json")
            put("Accept", "application/json")
            apiKey?.takeIf { it.isNotBlank() }?.let { put("Authorization", "Bearer $it") }
        }
        val reply = try {
            http.send("POST", baseUrl.resolve("chat/completions"), headers, body, request.timeout)
        } catch (e: OutboundException) {
            throw ModelException.Unavailable("The language model could not be reached (${e.kind.name})")
        }
        when {
            reply.status in 200..299 -> Unit
            reply.status == 429 -> throw ModelException.RateLimited("The language model is rate limited (429)")
            reply.status == 408 || reply.status >= 500 -> throw ModelException.Unavailable("The language model failed (${reply.status})", retryable = reply.status >= 500)
            else -> throw ModelException.Rejected("The language model rejected the request (${reply.status})")
        }
        return parse(reply.body)
    }

    private fun requestBody(request: ModelRequest): ObjectNode {
        val root = mapper.createObjectNode()
        root.put("model", model)
        if (shortThinking && request.purpose in SHORT_THINKING) root.put("reasoning_effort", "low")
        if (cacheKey) root.put("prompt_cache_key", "opencoach-" + request.purpose.name.lowercase())
        val messages = root.putArray("messages")
        messages.addObject().put("role", "system").put("content", request.system)
        for (m in request.messages) {
            when (m) {
                is ModelMessage.User ->
                    if (m.images.isEmpty()) {
                        messages.addObject().put("role", "user").put("content", m.text)
                    } else {
                        // ADR 0029: OpenAI-style content parts; the image is an inline data URL (never fetched, never stored).
                        val parts = messages.addObject().put("role", "user").putArray("content")
                        if (m.text.isNotBlank()) parts.addObject().put("type", "text").put("text", m.text)
                        m.images.forEach { img ->
                            parts.addObject().put("type", "image_url").putObject("image_url")
                                .put("url", "data:${img.mimeType};base64,${java.util.Base64.getEncoder().encodeToString(img.bytes)}")
                        }
                    }
                is ModelMessage.Assistant -> messages.addObject().also { node ->
                    node.put("role", "assistant")
                    if (m.text != null) node.put("content", m.text) else node.putNull("content")
                    if (m.toolCalls.isNotEmpty()) {
                        val calls = node.putArray("tool_calls")
                        m.toolCalls.forEach { c ->
                            val call = calls.addObject()
                            call.put("id", c.id).put("type", "function")
                            call.putObject("function").put("name", c.name).put("arguments", c.argumentsJson)
                            // R40: echo what the provider attached to the call (Gemini 3's thought signature), untouched.
                            c.providerData?.let { call.set(EXTRA_CONTENT, mapper.readTree(it)) }
                        }
                    }
                }
                is ModelMessage.ToolResult -> messages.addObject().put("role", "tool").put("tool_call_id", m.callId).put("content", m.json)
            }
        }
        if (request.tools.isNotEmpty()) {
            val tools = root.putArray("tools")
            request.tools.forEach { t ->
                val function = tools.addObject().put("type", "function").putObject("function")
                function.put("name", t.name).put("description", t.description)
                function.set("parameters", mapper.readTree(t.parametersSchema))
            }
        }
        if (request.responseSchema != null && structuredOutput) {
            val format = root.putObject("response_format").put("type", "json_schema").putObject("json_schema")
            format.put("name", "response").put("strict", true)
            format.set("schema", mapper.readTree(request.responseSchema))
        }
        return root
    }

    private fun parse(bytes: ByteArray): ModelReply {
        val root = try {
            mapper.readTree(bytes)
        } catch (_: JacksonException) {
            throw malformed()
        }
        val choice = root.path("choices").takeIf { it.isArray && it.size() > 0 }?.get(0) ?: throw malformed()
        val message = choice.path("message").takeIf { it.isObject } ?: throw malformed()
        val calls = message.path("tool_calls").takeIf { it.isArray }?.mapIndexedNotNull { i, node -> toolCall(i, node) }.orEmpty()
        val text = content(message.path("content"))
        val stop = when (choice.path("finish_reason").takeIf { it.isString }?.asString()) {
            "tool_calls", "function_call" -> ModelStop.TOOL_CALLS
            "length" -> ModelStop.LENGTH
            "content_filter" -> ModelStop.REFUSED
            else -> if (calls.isNotEmpty()) ModelStop.TOOL_CALLS else ModelStop.END
        }
        return ModelReply(text, calls, stop, usage(root.path("usage")))
    }

    /**
     * ADR 0043 section 1: counts only. `output` = the larger of `completion_tokens` and `total_tokens - prompt_tokens` (servers that
     * report reasoning tokens outside `completion_tokens`; both are billed as output). A missing, non-integer or negative value is null;
     * the model is the name this adapter sent, not the reply's `model` field.
     */
    private fun usage(node: JsonNode): ModelUsage {
        val prompt = count(node.path("prompt_tokens"))
        val completion = count(node.path("completion_tokens"))
        val total = count(node.path("total_tokens"))
        val remainder = if (prompt != null && total != null && total >= prompt) total - prompt else null
        val output = listOfNotNull(completion, remainder).maxOrNull()
        return ModelUsage(model, prompt, output, count(node.path("prompt_tokens_details").path("cached_tokens")))
    }

    private fun count(node: JsonNode): Long? = node.takeIf { it.isIntegralNumber && it.canConvertToLong() }?.asLong()?.takeIf { it >= 0 }

    /** `content` is a string; some servers send a list of parts with `text`. */
    private fun content(node: JsonNode): String? = when {
        node.isString -> node.asString()
        node.isArray -> node.mapNotNull { it.path("text").takeIf(JsonNode::isString)?.asString() }.joinToString("").ifEmpty { null }
        else -> null
    }

    private fun toolCall(index: Int, node: JsonNode): ToolCall? {
        val function = node.path("function").takeIf { it.isObject } ?: return null
        val name = function.path("name").takeIf { it.isString }?.asString()?.takeIf { it.isNotBlank() } ?: return null
        val arguments = function.path("arguments").let { if (it.isString) it.asString() else if (it.isObject) mapper.writeValueAsString(it) else "{}" }
        // A server that omits the id still needs one to pair the tool result.
        val id = node.path("id").takeIf { it.isString }?.asString()?.takeIf { it.isNotBlank() } ?: "call_$index"
        // R40: Gemini 3 puts a thought signature in `extra_content` and rejects the next request (400) without it.
        val extra = node.path(EXTRA_CONTENT).takeIf { it.isObject }?.let { mapper.writeValueAsString(it) }
        return ToolCall(id, name, arguments, extra)
    }

    private fun malformed() = ModelException.Unavailable("The language model answered something that is not a chat completion")

    override fun toString() = "OpenAiCompatibleLanguageModel(***)"

    companion object {
        /** The non-standard per-call field Gemini's OpenAI endpoint uses for `{"google": {"thought_signature": …}}` (R40). */
        private const val EXTRA_CONTENT = "extra_content"

        /** The purposes that ask a thinking model to think briefly (R38). */
        val SHORT_THINKING = setOf(ModelPurpose.ESTIMATE_FOOD, ModelPurpose.CHAT, ModelPurpose.DAILY_NOTE)

        private const val GEMINI_HOST = "generativelanguage.googleapis.com"
        private const val PERPLEXITY_HOST = "api.perplexity.ai"

        /**
         * Gemini's OpenAI-compatible endpoint, which maps `reasoning_effort` to its thinking level, and the Gemini models behind Perplexity
         * (R49.4; there each model takes its own subset of values and answers 400 to another one).
         */
        fun acceptsReasoningEffort(base: URI, model: String): Boolean = base.host.equals(GEMINI_HOST, ignoreCase = true) || geminiBehindPerplexity(base, model)

        /** R49.6: Perplexity documents `prompt_cache_key` for its chat completions. */
        fun acceptsCacheKey(base: URI): Boolean = base.host.equals(PERPLEXITY_HOST, ignoreCase = true)

        /**
         * ADR 0029 P1, P4: every model of a configured image-capable host (`garmincoach.coach.image-hosts`, default Gemini's), and the Gemini
         * models behind Perplexity; that host also serves models that may not read images, so there the model decides.
         */
        fun acceptsImages(base: URI, model: String, imageHosts: List<String>): Boolean =
            imageHosts.any { it.trim().equals(base.host, ignoreCase = true) } || geminiBehindPerplexity(base, model)

        private fun geminiBehindPerplexity(base: URI, model: String): Boolean =
            base.host.equals(PERPLEXITY_HOST, ignoreCase = true) && model.trim().startsWith("google/gemini-", ignoreCase = true)
    }
}
