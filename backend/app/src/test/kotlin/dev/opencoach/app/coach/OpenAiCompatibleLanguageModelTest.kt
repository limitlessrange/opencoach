package dev.opencoach.app.coach

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.absent
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.coach.model.OpenAiCompatibleLanguageModel
import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.app.support.CLOSED_LOOPBACK_URL
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.core.coach.port.ModelException
import dev.opencoach.core.coach.port.ModelMessage
import dev.opencoach.core.coach.port.ModelPurpose
import dev.opencoach.core.coach.port.ModelRequest
import dev.opencoach.core.coach.port.ModelStop
import dev.opencoach.core.coach.port.ModelUsage
import dev.opencoach.core.coach.port.ToolCall
import dev.opencoach.core.coach.port.ToolSpec
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.time.Duration

private const val KEY = "SECRET-MODEL-KEY-4f81c2"
private const val USER_TEXT = "my private question about my knee"
private const val PERPLEXITY = "https://api.perplexity.ai/orchestrator/v1/"

/**
 * ADR 0021 section 1: the OpenAI-compatible adapter against WireMock. The request shape (model, messages, tools,
 * response_format on and off, Bearer only with a key), the finish_reason mapping and every failure of the outbound table
 * (400/401/403 Rejected, 429 RateLimited, 5xx, timeout, IO and an unreadable body Unavailable); the key and the provider's
 * bodies never reach an exception message or a log line.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(OutputCaptureExtension::class)
class OpenAiCompatibleLanguageModelTest {
    private val server: WireMockServer = loopbackWireMock()
    private val mapper = JsonMapper.builder().build()

    @AfterAll
    fun stop() = server.stop()

    @BeforeEach
    fun reset() = server.resetAll()

    private fun model(key: String? = KEY, structured: Boolean = true, base: String = server.loopbackUrl + "/v1/", timeout: Duration = Duration.ofSeconds(5)) =
        OpenAiCompatibleLanguageModel(URI.create(base), "test-model", key, structured, OutboundHttp(timeout), mapper)

    private fun ok(body: String) = aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body)

    private fun completion(message: String, finish: String? = "stop") =
        """{"choices":[{"index":0,"message":$message,"finish_reason":${finish?.let { "\"$it\"" } ?: "null"}}]}"""

    private fun text(content: String) = """{"role":"assistant","content":"$content"}"""

    private val simple = ModelRequest(ModelPurpose.CHAT, "You are a coach", listOf(ModelMessage.User(USER_TEXT)))

    private fun body(): String = server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString

    private fun stubChat(response: com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder) {
        server.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(response))
    }

    // ----------------------------------------------------------------------------------------------- request shape

    @Test
    fun `the request carries model, the system message first and the user text, to chat completions below the base path`() {
        stubChat(ok(completion(text("hoi"))))

        val reply = model().complete(simple)

        assertThat(reply.text).isEqualTo("hoi")
        assertThat(JsonPath.read<String>(body(), "$.model")).isEqualTo("test-model")
        assertThat(JsonPath.read<String>(body(), "$.messages[0].role")).isEqualTo("system")
        assertThat(JsonPath.read<String>(body(), "$.messages[0].content")).isEqualTo("You are a coach")
        assertThat(JsonPath.read<String>(body(), "$.messages[1].role")).isEqualTo("user")
        assertThat(JsonPath.read<String>(body(), "$.messages[1].content")).isEqualTo(USER_TEXT)
        server.verify(postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Content-Type", equalTo("application/json")))
    }

    @Test
    fun `Authorization Bearer is sent with a key and absent without one`() {
        stubChat(ok(completion(text("hoi"))))

        model(key = KEY).complete(simple)
        model(key = null).complete(simple)
        model(key = "  ").complete(simple)

        val requests = server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions")))
        assertThat(requests.map { it.getHeader("Authorization") }).containsExactly("Bearer $KEY", null, null)
        server.verify(2, postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Authorization", absent()))
    }

    @Test
    fun `tools go as type function with their JSON schema, an assistant tool call and its result as assistant and tool messages`() {
        stubChat(ok(completion(text("klaar"))))
        val request = ModelRequest(
            ModelPurpose.CHAT, "sys",
            listOf(
                ModelMessage.User("hoi"),
                ModelMessage.Assistant(null, listOf(ToolCall("call-1", "get_week", "{\"x\":1}"))),
                ModelMessage.ToolResult("call-1", "get_week", "{\"days\":[]}", isError = false),
                ModelMessage.Assistant("een antwoord"),
            ),
            tools = listOf(ToolSpec("get_week", "The week", """{"type":"object","properties":{}}""")),
        )

        model().complete(request)

        val b = body()
        assertThat(JsonPath.read<String>(b, "$.tools[0].type")).isEqualTo("function")
        assertThat(JsonPath.read<String>(b, "$.tools[0].function.name")).isEqualTo("get_week")
        assertThat(JsonPath.read<String>(b, "$.tools[0].function.description")).isEqualTo("The week")
        assertThat(JsonPath.read<String>(b, "$.tools[0].function.parameters.type")).isEqualTo("object")
        assertThat(JsonPath.read<String>(b, "$.messages[2].role")).isEqualTo("assistant")
        assertThat(JsonPath.read<Any?>(b, "$.messages[2].content")).isNull()
        assertThat(JsonPath.read<String>(b, "$.messages[2].tool_calls[0].id")).isEqualTo("call-1")
        assertThat(JsonPath.read<String>(b, "$.messages[2].tool_calls[0].type")).isEqualTo("function")
        assertThat(JsonPath.read<String>(b, "$.messages[2].tool_calls[0].function.name")).isEqualTo("get_week")
        assertThat(JsonPath.read<String>(b, "$.messages[2].tool_calls[0].function.arguments")).isEqualTo("{\"x\":1}")
        assertThat(JsonPath.read<String>(b, "$.messages[3].role")).isEqualTo("tool")
        assertThat(JsonPath.read<String>(b, "$.messages[3].tool_call_id")).isEqualTo("call-1")
        assertThat(JsonPath.read<String>(b, "$.messages[3].content")).isEqualTo("{\"days\":[]}")
        assertThat(JsonPath.read<String>(b, "$.messages[4].content")).isEqualTo("een antwoord")
        assertThat(JsonPath.read<Any?>(b, "$")).isInstanceOf(Map::class.java)
    }

    @Test
    fun `with short thinking the food estimate and the chat ask for low reasoning effort, planning keeps the default`() {
        stubChat(ok(completion(text("hoi"))))
        val gemini = OpenAiCompatibleLanguageModel(URI.create(server.loopbackUrl + "/v1/"), "test-model", KEY, true, OutboundHttp(Duration.ofSeconds(5)), mapper, shortThinking = true)

        val efforts = ModelPurpose.entries.associateWith { purpose ->
            server.resetRequests()
            gemini.complete(simple.copy(purpose = purpose))
            JsonPath.read<Map<String, Any?>>(body(), "$")["reasoning_effort"]
        }

        assertThat(efforts).isEqualTo(
            mapOf(
                ModelPurpose.DRAFT_WEEK to null, ModelPurpose.REPAIR_WEEK to null, ModelPurpose.ADJUST to null,
                ModelPurpose.CHAT to "low", ModelPurpose.ESTIMATE_FOOD to "low", ModelPurpose.DAILY_NOTE to "low",
            ),
        )
    }

    @Test
    fun `without short thinking no request carries reasoning effort`() {
        stubChat(ok(completion(text("hoi"))))
        ModelPurpose.entries.forEach { purpose ->
            server.resetRequests()
            model().complete(simple.copy(purpose = purpose))
            assertThat(JsonPath.read<Map<String, Any?>>(body(), "$")).doesNotContainKey("reasoning_effort")
        }
    }

    @Test
    fun `reasoning effort is known to be accepted by Gemini's OpenAI endpoint and by Google models behind Perplexity`() {
        fun accepts(base: String, model: String) = OpenAiCompatibleLanguageModel.acceptsReasoningEffort(URI.create(base), model)

        assertThat(accepts("https://generativelanguage.googleapis.com/v1beta/openai/", "gemini-3.5-flash-lite")).isTrue()
        assertThat(accepts(PERPLEXITY, "google/gemini-3.5-flash-lite")).isTrue()
        assertThat(accepts(PERPLEXITY, " Google/Gemini-3.8-flash ")).isTrue()
        assertThat(accepts(PERPLEXITY, "perplexity/glm-5.3-flash")).describedAs("an unsupported value is a 400 there").isFalse()
        assertThat(accepts("https://api.perplexity.ai.evil.invalid/", "google/gemini-3.5-flash-lite")).isFalse()
        assertThat(accepts("http://192.168.1.20:11434/v1/", "google/gemini-3.5-flash-lite")).isFalse()
        assertThat(accepts("https://api.openai.com/v1/", "gpt-5.4-mini")).isFalse()
    }

    @Test
    fun `the cache key is one per purpose, names no user, and is sent only when the endpoint takes it`() {
        stubChat(ok(completion(text("hoi"))))
        val cached = OpenAiCompatibleLanguageModel(URI.create(server.loopbackUrl + "/v1/"), "test-model", KEY, true, OutboundHttp(Duration.ofSeconds(5)), mapper, cacheKey = true)

        cached.complete(simple)
        assertThat(JsonPath.read<String>(body(), "$.prompt_cache_key")).isEqualTo("opencoach-chat")
        server.resetRequests()
        cached.complete(simple.copy(purpose = ModelPurpose.DAILY_NOTE))
        assertThat(JsonPath.read<String>(body(), "$.prompt_cache_key")).isEqualTo("opencoach-daily_note")
        server.resetRequests()
        model().complete(simple)
        assertThat(JsonPath.read<Map<String, Any?>>(body(), "$")).doesNotContainKey("prompt_cache_key")

        assertThat(OpenAiCompatibleLanguageModel.acceptsCacheKey(URI.create(PERPLEXITY))).isTrue()
        assertThat(OpenAiCompatibleLanguageModel.acceptsCacheKey(URI.create("https://generativelanguage.googleapis.com/v1beta/openai/"))).describedAs("Google refuses unknown fields").isFalse()
        assertThat(OpenAiCompatibleLanguageModel.acceptsCacheKey(URI.create("http://192.168.1.20:11434/v1/"))).isFalse()
    }

    @Test
    fun `no tools means no tools field`() {
        stubChat(ok(completion(text("hoi"))))
        model().complete(simple)
        assertThat(JsonPath.read<Map<String, Any?>>(body(), "$")).doesNotContainKey("tools").doesNotContainKey("response_format")
    }

    @Test
    fun `a response schema with structured output on becomes a strict json_schema response_format`() {
        stubChat(ok(completion(text("{}"))))

        model(structured = true).complete(simple.copy(purpose = ModelPurpose.DRAFT_WEEK, responseSchema = """{"type":"object","additionalProperties":false}"""))

        val b = body()
        assertThat(JsonPath.read<String>(b, "$.response_format.type")).isEqualTo("json_schema")
        assertThat(JsonPath.read<Boolean>(b, "$.response_format.json_schema.strict")).isTrue()
        assertThat(JsonPath.read<String>(b, "$.response_format.json_schema.name")).isNotBlank()
        assertThat(JsonPath.read<Boolean>(b, "$.response_format.json_schema.schema.additionalProperties")).isFalse()
    }

    @Test
    fun `with structured output off the schema is not sent`() {
        stubChat(ok(completion(text("{}"))))

        model(structured = false).complete(simple.copy(responseSchema = """{"type":"object"}"""))

        assertThat(JsonPath.read<Map<String, Any?>>(body(), "$")).doesNotContainKey("response_format")
    }

    // ----------------------------------------------------------------------------------------------- the reply

    @Test
    fun `finish_reason stop is END, length is LENGTH, content_filter is REFUSED`() {
        for ((finish, stop) in listOf("stop" to ModelStop.END, "length" to ModelStop.LENGTH, "content_filter" to ModelStop.REFUSED)) {
            server.resetAll()
            stubChat(ok(completion(text("x"), finish)))
            assertThat(model().complete(simple).stop).describedAs(finish).isEqualTo(stop)
        }
    }

    @Test
    fun `tool_calls become TOOL_CALLS with the id, name and arguments text`() {
        stubChat(
            ok(
                completion(
                    """{"role":"assistant","content":null,"tool_calls":[{"id":"abc","type":"function","function":{"name":"get_day","arguments":"{\"date\":\"2026-12-01\"}"}}]}""",
                    "tool_calls",
                ),
            ),
        )

        val reply = model().complete(simple)

        assertThat(reply.stop).isEqualTo(ModelStop.TOOL_CALLS)
        assertThat(reply.text).isNull()
        assertThat(reply.toolCalls).containsExactly(ToolCall("abc", "get_day", """{"date":"2026-12-01"}"""))
    }

    @Test
    fun `a tool call's extra_content (Gemini 3's thought signature) is kept and sent back untouched with the call`() {
        val extra = """{"google":{"thought_signature":"c2lnbmF0dXJl"}}"""
        stubChat(
            ok(
                completion(
                    """{"role":"assistant","content":null,"tool_calls":[{"id":"abc","type":"function","function":{"name":"get_week","arguments":"{}"},"extra_content":$extra}]}""",
                    "tool_calls",
                ),
            ),
        )
        val call = model().complete(simple).toolCalls.single()
        assertThat(call.providerData).isEqualTo(extra)

        server.resetRequests()
        model().complete(simple.copy(messages = simple.messages + ModelMessage.Assistant(null, listOf(call)) + ModelMessage.ToolResult("abc", "get_week", "{}")))

        assertThat(JsonPath.read<Map<String, Any?>>(body(), "$.messages[2].tool_calls[0].extra_content")).isEqualTo(mapOf("google" to mapOf("thought_signature" to "c2lnbmF0dXJl")))
        // A call without provider data sends no extra_content (other servers may reject unknown fields).
        server.resetRequests()
        model().complete(simple.copy(messages = simple.messages + ModelMessage.Assistant(null, listOf(call.copy(providerData = null))) + ModelMessage.ToolResult("abc", "get_week", "{}")))
        assertThat(JsonPath.read<Map<String, Any?>>(body(), "$.messages[2].tool_calls[0]")).doesNotContainKey("extra_content")
    }

    @Test
    fun `a missing finish_reason with tool calls is TOOL_CALLS, a tool call without an id gets one, object arguments become text`() {
        stubChat(ok(completion("""{"role":"assistant","tool_calls":[{"function":{"name":"get_week","arguments":{"a":1}}}]}""", finish = null)))

        val reply = model().complete(simple)

        assertThat(reply.stop).isEqualTo(ModelStop.TOOL_CALLS)
        assertThat(reply.toolCalls.single()).matches { it.id == "call_0" && it.name == "get_week" && it.argumentsJson == """{"a":1}""" }
    }

    @Test
    fun `content as a list of text parts is joined`() {
        stubChat(ok(completion("""{"role":"assistant","content":[{"type":"text","text":"he"},{"type":"text","text":"llo"}]}""")))
        assertThat(model().complete(simple).text).isEqualTo("hello")
    }

    // ----------------------------------------------------------------------------------------------- failures

    @Test
    fun `400, 401, 403 and other client errors are Rejected`() {
        for (status in listOf(400, 401, 403, 404, 422)) {
            server.resetAll()
            stubChat(aResponse().withStatus(status).withBody("""{"error":"nope"}"""))
            assertThatThrownBy { model().complete(simple) }.describedAs("HTTP $status").isInstanceOf(ModelException.Rejected::class.java)
        }
    }

    @Test
    fun `429 is RateLimited`() {
        stubChat(aResponse().withStatus(429).withHeader("Retry-After", "30"))
        assertThatThrownBy { model().complete(simple) }.isInstanceOf(ModelException.RateLimited::class.java)
    }

    @Test
    fun `5xx is Unavailable`() {
        for (status in listOf(500, 502, 503, 504)) {
            server.resetAll()
            stubChat(aResponse().withStatus(status))
            assertThatThrownBy { model().complete(simple) }.describedAs("HTTP $status").isInstanceOf(ModelException.Unavailable::class.java)
        }
    }

    @Test
    fun `only a 5xx is marked retryable, a timeout and an unreadable reply are not (R39)`() {
        stubChat(aResponse().withStatus(503))
        assertThat((catchThrowable { model().complete(simple) } as ModelException.Unavailable).retryable).isTrue()
        server.resetAll()
        stubChat(ok(completion(text("late"))).withFixedDelay(2_000))
        assertThat((catchThrowable { model(timeout = Duration.ofMillis(300)).complete(simple) } as ModelException.Unavailable).retryable).isFalse()
        server.resetAll()
        stubChat(ok("not json"))
        assertThat((catchThrowable { model().complete(simple) } as ModelException.Unavailable).retryable).isFalse()
    }

    @Test
    fun `a model that does not answer within the timeout is Unavailable`() {
        stubChat(ok(completion(text("late"))).withFixedDelay(2_000))
        assertThatThrownBy { model(timeout = Duration.ofMillis(400)).complete(simple) }.isInstanceOf(ModelException.Unavailable::class.java)
    }

    @Test
    fun `the request's own timeout shortens the call below the adapter's timeout`() {
        stubChat(ok(completion(text("late"))).withFixedDelay(3_000))
        val started = System.nanoTime()

        assertThatThrownBy { model(timeout = Duration.ofSeconds(10)).complete(simple.copy(timeout = Duration.ofMillis(300))) }.isInstanceOf(ModelException.Unavailable::class.java)

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2))
    }

    @Test
    fun `a connection that is refused or cut is Unavailable`() {
        assertThatThrownBy { model(base = "$CLOSED_LOOPBACK_URL/v1/").complete(simple) }.isInstanceOf(ModelException.Unavailable::class.java)
        stubChat(aResponse().withFault(com.github.tomakehurst.wiremock.http.Fault.CONNECTION_RESET_BY_PEER))
        assertThatThrownBy { model().complete(simple) }.isInstanceOf(ModelException.Unavailable::class.java)
    }

    @Test
    fun `a 200 that is not JSON, has no choices or no message is Unavailable`() {
        for (body in listOf("not json at all", "{}", """{"choices":[]}""", """{"choices":[{"finish_reason":"stop"}]}""", "[]")) {
            server.resetAll()
            stubChat(ok(body))
            assertThatThrownBy { model().complete(simple) }.describedAs(body).isInstanceOf(ModelException.Unavailable::class.java)
        }
    }

    // ----------------------------------------------------------------------------------------------- ADR 0029: images

    private val jpeg = ByteArray(40) { (it * 7 + 3).toByte() }
    private val imageBase64 = java.util.Base64.getEncoder().encodeToString(jpeg)

    private fun imageModel(images: Boolean = true) =
        OpenAiCompatibleLanguageModel(URI.create(server.loopbackUrl + "/v1/"), "test-model", KEY, true, OutboundHttp(Duration.ofSeconds(5)), mapper, images = images)

    @Test
    fun `a message with a photo is sent as content parts, the text and an inline data URL image`() {
        stubChat(ok(completion(text("een boterham"))))
        val request = ModelRequest(
            ModelPurpose.ESTIMATE_FOOD, "system",
            listOf(ModelMessage.User("wat is dit", listOf(dev.opencoach.core.coach.port.ModelImage("image/jpeg", jpeg)))),
        )

        assertThat(imageModel().complete(request).text).isEqualTo("een boterham")

        assertThat(JsonPath.read<String>(body(), "$.messages[1].role")).isEqualTo("user")
        assertThat(JsonPath.read<String>(body(), "$.messages[1].content[0].type")).isEqualTo("text")
        assertThat(JsonPath.read<String>(body(), "$.messages[1].content[0].text")).isEqualTo("wat is dit")
        assertThat(JsonPath.read<String>(body(), "$.messages[1].content[1].type")).isEqualTo("image_url")
        assertThat(JsonPath.read<String>(body(), "$.messages[1].content[1].image_url.url")).isEqualTo("data:image/jpeg;base64,$imageBase64")
    }

    @Test
    fun `a photo-only message has no text part, and a text message keeps a plain string`() {
        stubChat(ok(completion(text("ok"))))
        val request = ModelRequest(
            ModelPurpose.CHAT, "system",
            listOf(ModelMessage.User("eerder"), ModelMessage.User(" ", listOf(dev.opencoach.core.coach.port.ModelImage("image/png", jpeg)))),
        )

        imageModel().complete(request)

        assertThat(JsonPath.read<String>(body(), "$.messages[1].content")).isEqualTo("eerder")
        assertThat(JsonPath.read<List<Any>>(body(), "$.messages[2].content")).hasSize(1)
        assertThat(JsonPath.read<String>(body(), "$.messages[2].content[0].image_url.url")).startsWith("data:image/png;base64,")
    }

    @Test
    fun `a model that does not take images fails a call with images with the typed exception and sends nothing`() {
        stubChat(ok(completion(text("never"))))
        val request = ModelRequest(ModelPurpose.CHAT, "system", listOf(ModelMessage.User("kijk", listOf(dev.opencoach.core.coach.port.ModelImage("image/jpeg", jpeg)))))

        assertThat(imageModel(images = false).acceptsImages).isFalse()
        assertThatThrownBy { imageModel(images = false).complete(request) }.isInstanceOf(ModelException.ImagesUnsupported::class.java)
        assertThat(server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions")))).isEmpty()
        assertThat(imageModel(images = false).complete(simple).text).isEqualTo("never") // text still works
    }

    @Test
    fun `images are accepted for every model of the configured hosts, Gemini by default`() {
        val default = dev.opencoach.app.config.CoachProperties().imageHosts
        assertThat(default).containsExactly("generativelanguage.googleapis.com")
        fun accepts(base: String, model: String, hosts: List<String> = default) = OpenAiCompatibleLanguageModel.acceptsImages(URI.create(base), model, hosts)

        assertThat(accepts("https://generativelanguage.googleapis.com/v1beta/openai/", "gemini-3.5-flash-lite")).isTrue()
        assertThat(accepts("http://192.0.2.10:11434/v1/", "google/gemini-3.5-flash-lite")).isFalse()
        assertThat(accepts("http://192.0.2.10:11434/v1/", "llama", listOf(" 192.0.2.10 "))).isTrue()
    }

    @Test
    fun `behind Perplexity the Gemini models accept images and the others do not`() {
        val hosts = dev.opencoach.app.config.CoachProperties().imageHosts
        fun accepts(base: String, model: String) = OpenAiCompatibleLanguageModel.acceptsImages(URI.create(base), model, hosts)

        assertThat(accepts(PERPLEXITY, "google/gemini-3.5-flash-lite")).isTrue()
        assertThat(accepts(PERPLEXITY, " Google/Gemini-3.8-flash ")).isTrue()
        assertThat(accepts(PERPLEXITY, "perplexity/glm-5.3-flash")).describedAs("its docs name no model that reads images").isFalse()
        assertThat(accepts("https://api.perplexity.ai.evil.invalid/", "google/gemini-3.5-flash-lite")).isFalse()
    }

    @Test
    fun `the image bytes appear in no exception message and no log line, however the call fails`(output: CapturedOutput) {
        val request = ModelRequest(ModelPurpose.CHAT, "system", listOf(ModelMessage.User("kijk", listOf(dev.opencoach.core.coach.port.ModelImage("image/jpeg", jpeg)))))
        for (failure in listOf(aResponse().withStatus(400).withBody("echo $imageBase64"), aResponse().withStatus(500).withBody("echo $imageBase64"), ok("not a completion $imageBase64"))) {
            server.resetAll()
            stubChat(failure)
            val e = catchThrowable { imageModel().complete(request) }
            assertThat(e).isInstanceOf(ModelException::class.java)
            assertThat(e.stackTraceToString()).doesNotContain(imageBase64)
        }
        assertThat(request.toString()).doesNotContain(imageBase64).doesNotContain(jpeg.joinToString(", "))
        assertThat(output.all).doesNotContain(imageBase64)
    }

    @Test
    fun `the key and the provider's body never appear in an exception, its toString or the log, however the call fails`(output: CapturedOutput) {
        val echo = """{"error":{"message":"bad request: $USER_TEXT with key $KEY"}}"""
        val failures = listOf(
            aResponse().withStatus(400).withBody(echo), aResponse().withStatus(401).withBody(echo), aResponse().withStatus(429).withBody(echo),
            aResponse().withStatus(500).withBody(echo), ok("$echo not completion"),
        )
        for (failure in failures) {
            server.resetAll()
            stubChat(failure)
            val e = catchThrowable { model().complete(simple) }
            assertThat(e).isInstanceOf(ModelException::class.java)
            assertThat(e.message).doesNotContain(KEY).doesNotContain(USER_TEXT).doesNotContain("bad request")
            assertThat(e.stackTraceToString()).doesNotContain(KEY).doesNotContain(USER_TEXT)
        }
        assertThat(model().toString()).doesNotContain(KEY).doesNotContain("127.0.0.1")
        assertThat(output.all).doesNotContain(KEY).doesNotContain(USER_TEXT)
    }

    // ----------------------------------------------------------------------------------------------- usage (ADR 0043)

    private fun withUsage(usage: String) = ok("""{"choices":[{"index":0,"message":${text("hoi")},"finish_reason":"stop"}],"usage":$usage}""")

    private fun usageOf(usage: String?): ModelUsage? {
        server.resetAll()
        stubChat(if (usage == null) ok(completion(text("hoi"))) else withUsage(usage))
        return model().complete(simple).usage
    }

    @Test
    fun `the counts the provider reports become the usage of the reply, under the model name the adapter sent`() {
        val usage = usageOf("""{"prompt_tokens":1200,"completion_tokens":300,"total_tokens":1500,"prompt_tokens_details":{"cached_tokens":800}}""")

        assertThat(usage).isEqualTo(ModelUsage("test-model", 1200, 300, 800))
    }

    @Test
    fun `a model name in the reply does not change which model the usage is attributed to`() {
        stubChat(ok("""{"model":"some-other-model","choices":[{"message":${text("hoi")},"finish_reason":"stop"}],"usage":{"prompt_tokens":1,"completion_tokens":2,"total_tokens":3}}"""))

        assertThat(model().complete(simple).usage?.model).isEqualTo("test-model")
    }

    @Test
    fun `output is the larger of completion tokens and total minus prompt, for servers that report reasoning tokens outside completion`() {
        assertThat(usageOf("""{"prompt_tokens":100,"completion_tokens":20,"total_tokens":420}""")?.outputTokens).isEqualTo(320)
        assertThat(usageOf("""{"prompt_tokens":100,"completion_tokens":50,"total_tokens":120}""")?.outputTokens).describedAs("completion is the larger").isEqualTo(50)
        assertThat(usageOf("""{"prompt_tokens":100,"total_tokens":130}""")?.outputTokens).describedAs("no completion count").isEqualTo(30)
    }

    @Test
    fun `a reply without a usage object is still a reply, with both counts null`() {
        assertThat(usageOf(null)).isEqualTo(ModelUsage("test-model", null, null, null))
        assertThat(usageOf("""{}""")).isEqualTo(ModelUsage("test-model", null, null, null))
        assertThat(usageOf("null")).isEqualTo(ModelUsage("test-model", null, null, null))
    }

    @Test
    fun `a missing, negative, string or fractional count is null and the others stay`() {
        assertThat(usageOf("""{"prompt_tokens":-5,"completion_tokens":20,"total_tokens":25}""")).isEqualTo(ModelUsage("test-model", null, 20, null))
        assertThat(usageOf("""{"prompt_tokens":"120","completion_tokens":20}""")).isEqualTo(ModelUsage("test-model", null, 20, null))
        assertThat(usageOf("""{"prompt_tokens":12.5,"completion_tokens":-1}""")).isEqualTo(ModelUsage("test-model", null, null, null))
        assertThat(usageOf("""{"prompt_tokens":10,"completion_tokens":2,"prompt_tokens_details":{"cached_tokens":"many"}}""")).isEqualTo(ModelUsage("test-model", 10, 2, null))
        assertThat(usageOf("""{"prompt_tokens":10,"completion_tokens":2,"prompt_tokens_details":{"cached_tokens":-3}}""")).isEqualTo(ModelUsage("test-model", 10, 2, null))
    }

    @Test
    fun `a reply the adapter rejects as malformed gives no reply and so no usage`() {
        stubChat(ok("""{"choices":[],"usage":{"prompt_tokens":5,"completion_tokens":5,"total_tokens":10}}"""))

        assertThatThrownBy { model().complete(simple) }.isInstanceOf(ModelException.Unavailable::class.java)
    }

    private fun catchThrowable(block: () -> Any?): Throwable = try {
        block()
        error("expected a failure")
    } catch (e: ModelException) {
        e
    }
}
