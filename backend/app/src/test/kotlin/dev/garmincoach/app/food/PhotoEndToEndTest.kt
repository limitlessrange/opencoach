package dev.garmincoach.app.food

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.week.SwitchableModels
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelPurpose
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.coach.port.ToolCall
import dev.garmincoach.core.json.MiniJson
import dev.garmincoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.Random
import javax.imageio.ImageIO

private val off: WireMockServer by lazy { loopbackWireMock() }
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")

/**
 * ADR 0029 end to end (REST -> core -> Postgres, Open Food Facts as WireMock, a scripted model): `POST /api/food/estimate` and
 * `POST /api/coach/messages` with a photo. Validation (400 PHOTO_INVALID), the body limit, empty text with a photo, 422
 * PHOTO_UNSUPPORTED, the `[foto]` marker, the product path (model names "Calve Pindakaas" -> fixture search -> a product item),
 * the A14 food card in a photo turn, and privacy: no image bytes in the stored message, the history sent to the model, the
 * food-facts requests or the logs.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.food.off-timeout=1s",
        "garmincoach.food.searches-per-minute=10",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, PhotoEndToEndTest.TestConfig::class)
class PhotoEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)

        @Bean
        @Primary
        fun switchableModels() = SwitchableModels()
    }

    companion object {
        /** A JSON body of about 2.6 MB: above the 2.5 MB limit of the two photo routes. */
        const val PHOTO_BODY_OVER = 2_600_000

        @JvmStatic
        @DynamicPropertySource
        fun offUrls(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.food.off-base-url") { off.loopbackUrl }
            registry.add("garmincoach.food.off-search-url") { off.loopbackUrl }
        }

        @JvmStatic
        @AfterAll
        fun stop() = off.stop()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: TestDatabase
    @Autowired lateinit var models: SwitchableModels

    private val png: ByteArray = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(48, 32, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
    private val pngBase64: String = Base64.getEncoder().encodeToString(png)

    @BeforeEach
    fun clean() {
        off.resetAll()
        listOf("coach_action", "coach_message", "coach_proposal", "food_entry", "coach_profile").forEach { db.owner.update("DELETE FROM $it") }
        db.owner.update("DELETE FROM food_product")
        profile(enabled = true)
        models.model = FakeLanguageModel { _, _ -> error("no model") }
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun profile(enabled: Boolean) {
        val r = call(
            "PUT", "/api/coach/profile",
            """{"enabled":$enabled,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun photoJson(mime: String? = "image/png", data: String? = pngBase64) =
        """{"mimeType":${mime?.let(MiniJson::quote) ?: "null"},"data":${data?.let(MiniJson::quote) ?: "null"}}"""

    private fun estimate(text: String?, photo: String? = photoJson(), language: String = "nl") =
        call("POST", "/api/food/estimate", """{"text":${text?.let(MiniJson::quote) ?: "null"},"language":"$language"${photo?.let { ""","photo":$it""" } ?: ""}}""")

    private fun say(text: String?, photo: String? = photoJson(), language: String? = null) =
        call("POST", "/api/coach/messages", """{"text":${text?.let(MiniJson::quote) ?: "null"}${language?.let { ""","language":"$it"""" } ?: ""}${photo?.let { ""","photo":$it""" } ?: ""}}""")

    private fun code(r: MockHttpServletResponse): String = JsonPath.read(r.contentAsString, "$.code")

    private fun answer(text: String) = ModelReply(text, emptyList(), ModelStop.END)

    private fun tool(name: String, args: String) = ModelReply(null, listOf(ToolCall("c-$name", name, args)), ModelStop.TOOL_CALLS)

    private fun storedMessages() = db.owner.queryForObject("SELECT count(*) FROM coach_message", Int::class.java) ?: 0

    private fun stubPeanutButter() {
        off.stubFor(
            get(urlPathEqualTo("/search")).willReturn(
                aResponse().withBody(
                    """{"hits":[{"code":"8710000000017","product_name":"Pindakaas","brands":"Calvé","serving_size":"15 g","serving_quantity":15,
                        "nutriments":{"energy-kcal_100g":600,"proteins_100g":25,"carbohydrates_100g":12,"fat_100g":50}}]}""",
                ),
            ),
        )
    }

    private fun entryJson(name: String, product: String) =
        """{"name":${MiniJson.quote(name)},"amount":15,"unit":"g","kcal":90,"protein":4,"carbs":2,"fat":7,"product":$product}"""

    private val calveHint = """{"barcode":null,"brand":"Calvé","name":"Pindakaas"}"""

    // ------------------------------------------------------------------------------------------------ estimate

    @Test
    fun `a photo without text is estimated, the response has assumption and product keys, and nothing is stored`() {
        models.model = FakeLanguageModel { _, _ -> answer("""{"items":[${entryJson("Pasta", "null")}],"assumption":"ongeveer 1 bord, ~450 g"}""") }

        val r = estimate(text = "")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("items", "dropped", "assumption", "droppedNames")
        assertThat(json.read<List<String>>("$.droppedNames")).isEmpty() // ADR 0022 F17.1: [] when nothing was dropped
        assertThat(json.read<String>("$.assumption")).isEqualTo("ongeveer 1 bord, ~450 g")
        assertThat(json.read<Map<String, Any?>>("$.items[0]")).containsOnlyKeys("name", "amount", "unit", "kcal", "proteinG", "carbsG", "fatG", "product", "portion", "count", "alcoholG", "micros", "nova")
        assertThat(json.read<Any?>("$.items[0].product")).isNull()
        assertThat(db.owner.queryForObject("SELECT count(*) FROM food_entry", Int::class.java)).isZero()
        val model = models.model as FakeLanguageModel
        assertThat(model.requests.single().purpose).isEqualTo(ModelPurpose.ESTIMATE_FOOD)
        assertThat((model.requests.single().messages.single() as ModelMessage.User).images.single().bytes).isEqualTo(png)
    }

    @Test
    fun `a photo item has the model's cleaned micros, and one resolved to an OFF product has the label values first and the model's for the gaps (ADR 0041 V7)`() {
        off.stubFor(
            get(urlPathEqualTo("/search")).willReturn(
                aResponse().withBody(
                    """{"hits":[{"code":"8710000000017","product_name":"Pindakaas","brands":"Calvé","serving_size":"15 g","serving_quantity":15,
                        "nutriments":{"energy-kcal_100g":600,"proteins_100g":25,"carbohydrates_100g":12,"fat_100g":50,"vitamin-e_100g":0.009,"salt_100g":0.5}}]}""",
                ),
            ),
        )
        val micros = """"micros":[{"id":"vitaminE","amount":99},{"id":"iron","amount":1.0},{"id":"calcium","amount":99999},{"id":"vitaminZ","amount":2}]"""
        val plain = """{"name":"Pasta","amount":150,"unit":"g","kcal":90,"protein":4,"carbs":2,"fat":7,"product":null,$micros}"""
        val resolved = """{"name":"Calvé Pindakaas","amount":15,"unit":"g","kcal":90,"protein":4,"carbs":2,"fat":7,"product":$calveHint,$micros}"""
        models.model = FakeLanguageModel { _, _ -> answer("""{"items":[$plain,$resolved],"assumption":"x"}""") }

        val r = estimate(text = "pasta en pindakaas")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Number>>("$.items[0].micros").mapValues { it.value.toDouble() }).describedAs("bound and id cleaning on a photo item").isEqualTo(mapOf("vitaminE" to 99.0, "iron" to 1.0))
        val label = json.read<Map<String, Number>>("$.items[1].micros").mapValues { it.value.toDouble() }
        assertThat(label.keys).containsExactlyInAnyOrder("vitaminE", "iron", "salt")
        assertThat(label.getValue("vitaminE")).describedAs("OFF 9 mg per 100 g x 15 g, not the model's 99").isCloseTo(1.35, org.assertj.core.data.Offset.offset(0.01))
        assertThat(label.getValue("salt")).isCloseTo(0.075, org.assertj.core.data.Offset.offset(0.01))
        assertThat(label.getValue("iron")).describedAs("the model fills what OFF does not list").isEqualTo(1.0)
    }

    @Test
    fun `the model naming Calve Pindakaas finds the fixture product and the item is its per-100 nutrition times the amount`(output: CapturedOutput) {
        stubPeanutButter()
        models.model = FakeLanguageModel { _, _ -> answer("""{"items":[${entryJson("Calvé Pindakaas", calveHint)}],"assumption":"1 boterham, ~15 g"}""") }

        val r = estimate(text = "pot pindakaas")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$.items[0].product")).isEqualTo(mapOf("code" to "8710000000017", "name" to "Pindakaas", "brand" to "Calvé"))
        assertThat(json.read<String>("$.items[0].name")).isEqualTo("Pindakaas")
        assertThat(json.read<Number>("$.items[0].amount").toDouble()).isEqualTo(15.0)
        assertThat(json.read<Number>("$.items[0].kcal").toDouble()).isEqualTo(90.0)
        assertThat(json.read<Number>("$.items[0].proteinG").toDouble()).isEqualTo(3.75)
        assertThat(json.read<Number>("$.items[0].fatG").toDouble()).isEqualTo(7.5)
        // only the label text went to Open Food Facts: no photo, no cookie, no user text
        val requests = off.allServeEvents.map { it.request }
        assertThat(requests).hasSize(1)
        assertThat(requests.single().queryParams["q"]?.firstValue()).isEqualTo("Calvé Pindakaas")
        assertThat(requests.single().url).doesNotContain(pngBase64.take(20)).doesNotContain("pot")
        assertThat(output.all).doesNotContain(pngBase64)
    }

    @Test
    fun `a text estimate is unchanged and gets assumption null`() {
        models.model = FakeLanguageModel { _, _ -> answer("""{"items":[{"name":"Brood","amount":70,"unit":"g","kcal":170,"protein":7,"carbs":30,"fat":2}]}""") }

        val r = estimate(text = "brood", photo = null)

        assertThat(r.status).isEqualTo(200)
        assertThat(JsonPath.read<Any?>(r.contentAsString, "$.assumption")).isNull()
        assertThat(JsonPath.read<Any?>(r.contentAsString, "$.items[0].product")).isNull()
        assertThat((models.model as FakeLanguageModel).requests.single().messages.filterIsInstance<ModelMessage.User>().flatMap { it.images }).isEmpty()
    }

    @Test
    fun `an empty text without a photo is still 400 INVALID_PARAMETER`() {
        val model = FakeLanguageModel { _, _ -> answer("{}") }
        models.model = model

        for (r in listOf(estimate(text = "", photo = null), estimate(text = null, photo = null), estimate(text = "ab", photo = null))) {
            assertThat(r.status).isEqualTo(400)
            assertThat(code(r)).isEqualTo("INVALID_PARAMETER")
        }
        assertThat(model.requests).isEmpty()
    }

    @Test
    fun `400 PHOTO_INVALID for a type, size or content that is not allowed, and the model is not called`() {
        val model = FakeLanguageModel { _, _ -> answer("{}") }
        models.model = model
        val wide = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(2049, 8, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
        val noise = BufferedImage(800, 800, BufferedImage.TYPE_INT_RGB).also { img -> Random(3).let { rnd -> for (x in 0 until 800) for (y in 0 until 800) img.setRGB(x, y, rnd.nextInt()) } }
        val big = ByteArrayOutputStream().also { ImageIO.write(noise, "png", it) }.toByteArray() // about 1.9 MB
        val bad = listOf(
            photoJson(mime = "image/gif"), photoJson(mime = null), photoJson(data = null), photoJson(data = ""), photoJson(data = "not base64 !!"),
            photoJson(mime = "image/jpeg"), // the bytes are a PNG
            photoJson(data = Base64.getEncoder().encodeToString("GIF89a".toByteArray())),
            photoJson(data = Base64.getEncoder().encodeToString(wide)),
            photoJson(data = Base64.getEncoder().encodeToString(big)),
            photoJson(data = Base64.getEncoder().encodeToString(png.copyOf(png.size / 2))),
        )

        for (photo in bad) {
            for (r in listOf(estimate(text = "brood", photo = photo), say("hoi", photo))) {
                assertThat(r.status).describedAs(r.contentAsString).isEqualTo(400)
                assertThat(code(r)).isEqualTo("PHOTO_INVALID")
                assertThat(r.contentAsString).doesNotContain("data")
            }
        }
        assertThat(model.requests).isEmpty()
        assertThat(storedMessages()).isZero()
    }

    @Test
    fun `a body above 2_5 MB on either route is 400 PHOTO_INVALID before anything is read, other routes keep their limit`() {
        val model = FakeLanguageModel { _, _ -> answer("{}") }
        models.model = model
        val huge = photoJson(data = "A".repeat(PHOTO_BODY_OVER))

        assertThat(estimate(text = "brood", photo = huge).also { assertThat(code(it)).isEqualTo("PHOTO_INVALID") }.status).isEqualTo(400)
        assertThat(say("hoi", huge).also { assertThat(code(it)).isEqualTo("PHOTO_INVALID") }.status).isEqualTo(400)
        assertThat(model.requests).isEmpty()
        // a route that is not one of the two is not limited by this filter (it fails on its own rules, not with PHOTO_INVALID)
        val other = call("POST", "/api/food/entries", """{"date":"2026-11-29","slot":"SNACK","source":"QUICK","kcal":100,"name":${MiniJson.quote("x".repeat(PHOTO_BODY_OVER))}}""")
        assertThat(other.contentAsString).doesNotContain("PHOTO_INVALID")
    }

    @Test
    fun `422 PHOTO_UNSUPPORTED when the model cannot read photos, a text estimate still works`() {
        val model = FakeLanguageModel { _, _ -> answer("""{"items":[{"name":"Brood","amount":70,"unit":"g","kcal":170,"protein":7,"carbs":30,"fat":2}]}""") }
        model.acceptsImages = false
        models.model = model

        val r = estimate(text = "brood")

        assertThat(r.status).isEqualTo(422)
        assertThat(code(r)).isEqualTo("PHOTO_UNSUPPORTED")
        assertThat(estimate(text = "brood", photo = null).status).isEqualTo(200)
    }

    // ------------------------------------------------------------------------------------------------ the coach

    @Test
    fun `a photo message is stored as the marker plus the text, flagged photo, and the model sees the image in that turn only`(output: CapturedOutput) {
        val model = FakeLanguageModel { _, _ -> answer("Lekker.") }
        models.model = model

        val first = say("mijn lunch", language = "nl")
        val second = say("en nu?", photo = null)

        assertThat(first.status).describedAs(first.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(first.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$.reply")).containsOnlyKeys("id", "role", "text", "createdAt", "proposalIds", "kind", "actions", "links", "photo")
        assertThat(json.read<Boolean>("$.reply.photo")).isFalse()
        assertThat(second.status).isEqualTo(200)

        val listed = JsonPath.parse(call("GET", "/api/coach/messages").contentAsString)
        assertThat(listed.read<List<String>>("$.messages[*].text")).containsExactly("[foto] mijn lunch", "Lekker.", "en nu?", "Lekker.")
        assertThat(listed.read<List<Boolean>>("$.messages[*].photo")).containsExactly(true, false, false, false)

        val firstRequest = model.requests.first().messages.filterIsInstance<ModelMessage.User>().last()
        assertThat(firstRequest.images.single().bytes).isEqualTo(png)
        val secondUsers = model.requests.last().messages.filterIsInstance<ModelMessage.User>()
        assertThat(secondUsers.flatMap { it.images }).describedAs("history replay has no image").isEmpty()
        assertThat(secondUsers.first().text).isEqualTo("[foto] mijn lunch")

        // privacy: not in the database, not in the logs
        val stored = db.owner.queryForList("SELECT text FROM coach_message", String::class.java).joinToString("\n")
        assertThat(stored).doesNotContain(pngBase64).doesNotContain("iVBOR")
        assertThat(db.owner.queryForList("SELECT payload::text FROM coach_action", String::class.java).joinToString()).doesNotContain(pngBase64)
        assertThat(output.all).doesNotContain(pngBase64).doesNotContain(pngBase64.take(40))
    }

    @Test
    fun `a photo alone is a message, in English it is marked photo, and without text or photo it is 400 INVALID_MESSAGE`() {
        models.model = FakeLanguageModel { _, _ -> answer("ok") }

        assertThat(say(text = null, language = "en").status).isEqualTo(200)
        assertThat(say(text = "", photo = null).also { assertThat(code(it)).isEqualTo("INVALID_MESSAGE") }.status).isEqualTo(400)
        assertThat(say(text = null, photo = null).status).isEqualTo(400)

        val listed = JsonPath.parse(call("GET", "/api/coach/messages").contentAsString)
        assertThat(listed.read<List<String>>("$.messages[*].text")).containsExactly("[photo]", "ok")
        assertThat(storedMessages()).isEqualTo(2)
    }

    @Test
    fun `a jar on a photo is looked up in Open Food Facts by the coach and ends in a FOOD_LOG card with macros in that turn`() {
        stubPeanutButter()
        val model = FakeLanguageModel { _, n ->
            when (n) {
                1 -> tool("search_food_products", """{"query":"Calvé pindakaas"}""")
                2 -> tool(
                    "log_food",
                    """{"slot":"breakfast","items":[{"name":"Calvé Pindakaas","amount":15,"unit":"g","kcal":90,"proteinG":3.75,"carbsG":1.8,"fatG":7.5}]}""",
                )
                else -> answer("Een boterham pindakaas, ~15 g: 90 kcal. Ik ging uit van een gebruikelijke portie.")
            }
        }
        models.model = model

        val r = say(text = null)

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<String>("$.reply.actions[0].kind")).isEqualTo("FOOD_LOG")
        assertThat(json.read<List<String>>("$.reply.actions[0].lines").joinToString()).contains("15 g").contains("90 kcal")
        off.verify(1, getRequestedFor(urlPathEqualTo("/search")))
        assertThat(off.allServeEvents.single().request.queryParams["q"]?.firstValue()).isEqualTo("Calvé pindakaas")
        assertThat(model.requests[0].system).contains("This message carries a photo")
        assertThat(model.requests[0].tools.map { it.name }).contains("search_food_products", "log_food")
        val result = model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().single()
        assertThat(result.json).contains("8710000000017").contains("Calvé")
    }

    @Test
    fun `422 PHOTO_UNSUPPORTED in the chat stores nothing, and a text message still works`() {
        val model = FakeLanguageModel { _, _ -> answer("ok") }
        model.acceptsImages = false
        models.model = model

        val r = say("kijk")

        assertThat(r.status).isEqualTo(422)
        assertThat(code(r)).isEqualTo("PHOTO_UNSUPPORTED")
        assertThat(storedMessages()).isZero()
        assertThat(say("tekst", photo = null).status).isEqualTo(200)
    }

}
