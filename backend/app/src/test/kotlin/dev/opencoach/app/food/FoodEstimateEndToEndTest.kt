package dev.opencoach.app.food

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.containing
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.connection.UserKeyStore
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.truncateData
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.UserId
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"
private const val KEY_A = "MODEL-KEY-OF-A-5a1e90"
private const val KEY_B = "MODEL-KEY-OF-B-c2d7f4"
private val BASE: Instant = Instant.parse("2026-11-29T10:00:00Z")

private val server: WireMockServer by lazy { loopbackWireMock() }

/**
 * ADR 0022 F4: `POST /api/food/estimate` with the user's own model behind WireMock (OpenAI-compatible), auth ON and two real
 * logins. Every code of section 7, S1 on the reply, nothing stored, only the text going to the model, and A's limit and
 * connection are A's, B's are B's. The limit is 2 per day for these tests; every test starts on a new local day.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=coach-a",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.integrations.fetch-timeout=1s",
        "garmincoach.food.daily-estimate-limit=2",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, FoodEstimateEndToEndTest.TestBeans::class)
@NoOwnerScope
class FoodEstimateEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock() = clock

        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), keyFile)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: TestDatabase
    @Autowired lateinit var auth: AuthService
    @Autowired lateinit var keys: UserKeyStore

    private var a = 0L
    private var b = 0L
    private lateinit var cookieA: String
    private lateinit var cookieB: String

    @BeforeEach
    fun users() {
        server.resetAll()
        db.owner.truncateData(ALL_DATA_TABLES + "server_setting")
        db.owner.update("DELETE FROM auth_session")
        clock.now = BASE.plus(Duration.ofDays(day.incrementAndGet().toLong())) // the counter of a day is in memory: a new day is a clean slate
        a = db.ownerId()
        db.owner.update("DELETE FROM app_user WHERE id <> ?", a)
        b = checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('coach-b', ?, 'USER', now()) RETURNING id", Long::class.java, auth.hash(PASSWORD),
            ),
        )
        keyDir.toFile().listFiles()?.filter { it.name != "garmin" }?.forEach { it.deleteRecursively() }
        keys.store(UserId(a)).store("GARMIN-KEY-OF-A")
        keys.keyChanged(UserId(a))
        cookieA = login("coach-a")
        cookieB = login("coach-b")
    }

    private fun login(username: String): String {
        val ip = "10.9.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"
        val result = mvc.perform(
            MockMvcRequestBuilders.post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).header("Origin", ALLOWED_ORIGIN)
                .content("""{"username":"$username","password":"$PASSWORD","client":"WEB"}""").with { it.also { r -> r.remoteAddr = ip } },
        ).andReturn()
        check(result.response.status in 200..299) { "login of $username: ${result.response.status}" }
        return checkNotNull(result.response.getHeader("Set-Cookie")).substringAfter("gc_session=").substringBefore(';')
    }

    private fun call(method: String, path: String, cookie: String?, body: String? = null, origin: Boolean = true): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), URI.create(path))
        if (cookie != null) request.cookie(Cookie("gc_session", cookie))
        if (method != "GET") {
            if (origin) request.header("Origin", ALLOWED_ORIGIN)
            request.contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun estimate(cookie: String?, text: String = "twee boterhammen met kaas", language: String? = "nl", origin: Boolean = true) =
        call("POST", "/api/food/estimate", cookie, """{"text":${MiniJson.quote(text)},"language":${language?.let { MiniJson.quote(it) } ?: "null"}}""", origin)

    private fun code(r: MockHttpServletResponse): String = JsonPath.read(r.contentAsString, "$.code")

    private fun link(cookie: String, key: String, structured: Boolean = true) {
        server.stubFor(get(urlPathEqualTo("/v1/models")).willReturn(aResponse().withBody("""{"data":[]}""")))
        val r = call(
            "PUT", "/api/coach/connection", cookie,
            """{"provider":"openai-compatible","baseUrl":"${server.loopbackUrl}/v1/","model":"m","providerName":"Test","apiKey":"$key","structuredOutput":$structured}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun enableCoach(cookie: String, enabled: Boolean = true) {
        val r = call(
            "PUT", "/api/coach/profile", cookie,
            """{"enabled":$enabled,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun modelAnswers(content: String, status: Int = 200) {
        val body = MiniJson.write(mapOf("choices" to listOf(mapOf("message" to mapOf("role" to "assistant", "content" to content), "finish_reason" to "stop"))))
        server.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withStatus(status).withBody(body)))
    }

    private fun item(name: String, amount: Int, unit: String, kcal: Int, protein: Int, carbs: Int, fat: Int) =
        mapOf("name" to name, "amount" to amount, "unit" to unit, "kcal" to kcal, "protein" to protein, "carbs" to carbs, "fat" to fat)

    private val good = MiniJson.write(
        mapOf("items" to listOf(item("Volkorenbrood", 70, "g", 170, 7, 30, 2), item("Kaas", 40, "g", 160, 10, 0, 13), item("Mysterieuze reep", 1, "serving", 100, 50, 50, 50))),
    )

    private fun entries() = db.owner.queryForObject("SELECT count(*) FROM food_entry", Int::class.java) ?: 0

    private fun modelCalls() = server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).size

    private fun linked() {
        link(cookieA, KEY_A)
        enableCoach(cookieA)
    }

    // ------------------------------------------------------------------------------------------------ 200

    @Test
    fun `a description comes back as the items that passed S1 with the dropped count, nothing is stored, and only the text goes to the model`() {
        linked()
        modelAnswers(good)

        val r = estimate(cookieA)

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("items", "dropped", "assumption", "droppedNames") // ADR 0029: assumption is null for a text estimate; ADR 0022 F17.1: droppedNames
        assertThat(json.read<Int>("$.dropped")).isEqualTo(1)
        assertThat(json.read<List<String>>("$.droppedNames")).containsExactly("Mysterieuze reep")
        assertThat(json.read<List<String>>("$.items[*].name")).containsExactly("Volkorenbrood", "Kaas")
        assertThat(json.read<Map<String, Any?>>("$.items[0]")).containsOnlyKeys("name", "amount", "unit", "kcal", "proteinG", "carbsG", "fatG", "alcoholG", "product", "portion", "count", "micros", "nova", "options") // ADR 0029 P6: options; ADR 0042: nova is null for an item whose group nobody knows; ADR 0041: micros is null for an item with none known; ADR 0022 F27: alcoholG is null for an item without alcohol; ADR 0029: product is null unless it came from Open Food Facts; ADR 0030: portion and count are null for an item in plain grams
        assertThat(json.read<String>("$.items[1].unit")).isEqualTo("g")
        assertThat(json.read<Number>("$.items[1].kcal").toDouble()).isEqualTo(160.0)
        assertThat(json.read<Number>("$.items[1].proteinG").toDouble()).isEqualTo(10.0)
        assertThat(entries()).isZero()

        server.verify(1, postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Authorization", equalTo("Bearer $KEY_A")))
        val sent = JsonPath.parse(server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString)
        assertThat(sent.read<List<String>>("$.messages[*].role")).containsExactly("system", "user")
        assertThat(sent.read<String>("$.messages[1].content")).isEqualTo("twee boterhammen met kaas")
        assertThat(sent.read<String>("$.response_format.type")).isEqualTo("json_schema")
        assertThat(sent.read<Boolean>("$.response_format.json_schema.strict")).isTrue()
        val all = server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString
        assertThat(all).doesNotContain("coach-a", "coach-b", KEY_A)
    }

    @Test
    fun `a beer keeps its carbs and alcohol, is confirmed as an entry with both, and the model was asked for alcohol`() {
        linked()
        modelAnswers(
            MiniJson.write(
                mapOf(
                    "items" to listOf(
                        item("Pils", 500, "ml", 215, 2, 18, 0) + mapOf("protein" to 2.5, "alcohol" to 19.7),
                        item("Brood", 70, "g", 170, 7, 30, 2) + mapOf("alcohol" to null),
                    ),
                ),
            ),
        )

        val r = estimate(cookieA, "een pils en een boterham")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Int>("$.dropped")).isZero()
        assertThat(json.read<Number>("$.items[0].carbsG").toDouble()).isEqualTo(18.0)
        assertThat(json.read<Number>("$.items[0].alcoholG").toDouble()).isEqualTo(19.7)
        assertThat(json.read<Any?>("$.items[1].alcoholG")).isNull()
        val sent = JsonPath.parse(server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString)
        assertThat(sent.read<List<String>>("$.response_format.json_schema.schema.properties.items.items.required")).contains("alcohol")
        assertThat(sent.read<String>("$.messages[0].content")).contains(dev.opencoach.core.food.EstimatePrompts.ALCOHOL_NL)

        // The person confirms the beer: POST /entries as ESTIMATE with the five values; the day shows alcohol in the entry and the totals.
        val posted = call(
            "POST", "/api/food/entries", cookieA,
            """{"date":"${clock.instant().atZone(java.time.ZoneOffset.UTC).toLocalDate()}","slot":"DINNER","source":"ESTIMATE","name":"Pils","amount":500,"unit":"ml","kcal":215,"proteinG":2.5,"carbsG":18,"fatG":0,"alcoholG":19.7}""",
        )
        assertThat(posted.status).describedAs(posted.contentAsString).isEqualTo(201)
        assertThat(JsonPath.read<Number>(posted.contentAsString, "$.alcoholG").toDouble()).isEqualTo(19.7)
        val day = call("GET", "/api/food?date=${clock.instant().atZone(java.time.ZoneOffset.UTC).toLocalDate()}", cookieA)
        assertThat(JsonPath.read<Number>(day.contentAsString, "$.totals.alcoholG").toDouble()).isEqualTo(19.7)
        assertThat(JsonPath.read<Number>(day.contentAsString, "$.entries[0].alcoholG").toDouble()).isEqualTo(19.7)
    }

    // ------------------------------------------------------------------------------------------------ micronutrients (ADR 0041)

    private fun today() = clock.instant().atZone(java.time.ZoneOffset.UTC).toLocalDate()

    private fun postEntry(micros: String, extra: String = "") = call(
        "POST", "/api/food/entries", cookieA,
        """{"date":"${today()}","slot":"DINNER","source":"ESTIMATE","name":"Zalm","amount":125,"unit":"g","kcal":260,"proteinG":25,"carbsG":0,"fatG":17.5$extra,"micros":$micros}""",
    )

    private fun micros(r: MockHttpServletResponse): Map<String, Number>? = JsonPath.read(r.contentAsString, "$.micros")

    @Test
    fun `the model's micros come back cleaned per item, a bad pair never costs the item, and the model is asked for them`() {
        linked()
        val salmon = item("Zalm", 125, "g", 260, 25, 0, 17) + mapOf(
            "micros" to listOf(
                mapOf("id" to "vitaminD", "amount" to 11.0), mapOf("id" to "calcium", "amount" to 99999), mapOf("id" to "vitaminZ", "amount" to 3),
                mapOf("id" to "salt", "amount" to 0.2), mapOf("id" to "iron", "amount" to -1), mapOf("id" to "zinc", "amount" to "veel"),
            ),
        )
        modelAnswers(MiniJson.write(mapOf("items" to listOf(salmon, item("Kaas", 40, "g", 160, 10, 0, 13)))))

        val r = estimate(cookieA)

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<List<String>>("$.items[*].name")).containsExactly("Zalm", "Kaas")
        assertThat(json.read<Map<String, Number>>("$.items[0].micros").mapValues { it.value.toDouble() }).isEqualTo(mapOf("vitaminD" to 11.0, "salt" to 0.2))
        assertThat(json.read<Any?>("$.items[1].micros")).describedAs("an item whose model sent none").isNull()
        val sent = JsonPath.parse(server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString)
        assertThat(sent.read<List<String>>("$.response_format.json_schema.schema.properties.items.items.required")).contains("micros")
    }

    @Test
    fun `the model's nova comes back as an ESTIMATE group per item, a bad or missing one is null and never costs the item, and the model is asked for it (ADR 0042 section 4)`() {
        linked()
        modelAnswers(
            MiniJson.write(
                mapOf(
                    "items" to listOf(
                        item("Cola", 330, "ml", 139, 0, 35, 0) + mapOf("nova" to 4), item("Zalm", 125, "g", 260, 25, 0, 17) + mapOf("nova" to 7),
                        item("Kaas", 40, "g", 160, 10, 0, 13), item("Brood", 70, "g", 170, 7, 30, 2) + mapOf("nova" to "2"), item("Ei", 60, "g", 90, 7, 1, 6) + mapOf("nova" to 1.5),
                    ),
                ),
            ),
        )

        val r = estimate(cookieA)

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<List<String>>("$.items[*].name")).containsExactly("Cola", "Zalm", "Kaas", "Brood", "Ei")
        assertThat(json.read<Map<String, Any?>>("$.items[0].nova")).isEqualTo(mapOf("group" to 4, "source" to "ESTIMATE"))
        assertThat(json.read<Any?>("$.items[1].nova")).describedAs("7 is not a group").isNull()
        assertThat(json.read<Any?>("$.items[2].nova")).describedAs("the model sent none").isNull()
        assertThat(json.read<Any?>("$.items[3].nova")).describedAs("the one cleaner (Nova.of) also reads the digit string \"2\"").isEqualTo(mapOf("group" to 2, "source" to "ESTIMATE"))
        assertThat(json.read<Any?>("$.items[4].nova")).describedAs("1.5 is not a group").isNull()
        val sent = JsonPath.parse(server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString)
        assertThat(sent.read<List<String>>("$.response_format.json_schema.schema.properties.items.items.required")).contains("nova")
        assertThat(sent.read<Map<String, Any?>>("$.response_format.json_schema.schema.properties.items.items.properties.nova")).containsKey("type")
    }

    @Test
    fun `an ESTIMATE entry keeps its cleaned micros and the day sums them with the shape of the ADR`() {
        val posted = postEntry("""{"vitaminD":11.0,"calcium":99999,"vitaminZ":3,"salt":0.2,"iron":"x"}""")

        assertThat(posted.status).describedAs(posted.contentAsString).isEqualTo(201)
        assertThat(micros(posted).orEmpty().mapValues { it.value.toDouble() }).describedAs("out of bound, unknown and non-number keys are dropped, never a 400")
            .isEqualTo(mapOf("vitaminD" to 11.0, "salt" to 0.2))
        assertThat(db.owner.queryForObject("SELECT micros::text FROM food_entry", String::class.java)).contains("vitaminD").doesNotContain("calcium")

        val day = JsonPath.parse(call("GET", "/api/food?date=${today()}", cookieA).contentAsString)
        assertThat(day.read<Map<String, Any?>>("$.micros")).containsOnlyKeys("counted", "withAny", "nutrients")
        assertThat(day.read<Int>("$.micros.counted")).isEqualTo(1)
        assertThat(day.read<Int>("$.micros.withAny")).isEqualTo(1)
        assertThat(day.read<List<String>>("$.micros.nutrients[*].id")).hasSize(21).startsWith("fibre", "vitaminA").endsWith("selenium", "salt")
        assertThat(day.read<Map<String, Any?>>("$.micros.nutrients[9]")).containsOnlyKeys("id", "unit", "amount", "known", "reference", "kind", "percent")
        assertThat(day.read<String>("$.micros.nutrients[9].id")).isEqualTo("vitaminD")
        assertThat(day.read<String>("$.micros.nutrients[9].unit")).isEqualTo("ug")
        assertThat(day.read<Number>("$.micros.nutrients[9].amount").toDouble()).isEqualTo(11.0)
        assertThat(day.read<Int>("$.micros.nutrients[9].percent")).isEqualTo(220)
        assertThat(day.read<String>("$.micros.nutrients[20].kind")).isEqualTo("MAX")
        assertThat(day.read<Int>("$.micros.nutrients[20].percent")).isEqualTo(3) // 0.2 g of 6 g = 3.3 %
        assertThat(day.read<Any?>("$.micros.nutrients[0].amount")).describedAs("fibre: nothing known").isNull()
        assertThat(day.read<Int>("$.micros.nutrients[0].known")).isZero()
        assertThat(day.read<Any?>("$.micros.nutrients[0].percent")).isNull()
    }

    @Test
    fun `a PATCH ignores micros in its body, scales the stored ones with the amount and clears them with a new unit`() {
        val id = JsonPath.read<Int>(postEntry("""{"vitaminD":11.0,"salt":0.2}""").contentAsString, "$.id")

        val doubled = call("PATCH", "/api/food/entries/$id", cookieA, """{"amount":250,"kcal":520,"proteinG":50,"carbsG":0,"fatG":35,"micros":{"vitaminD":1.0,"iron":5}}""")
        assertThat(doubled.status).describedAs(doubled.contentAsString).isEqualTo(200)
        assertThat(micros(doubled).orEmpty().mapValues { it.value.toDouble() }).isEqualTo(mapOf("vitaminD" to 22.0, "salt" to 0.4))

        val renamed = call("PATCH", "/api/food/entries/$id", cookieA, """{"name":"Zalm filet","micros":{"iron":5}}""")
        assertThat(micros(renamed).orEmpty().mapValues { it.value.toDouble() }).describedAs("a body micros alone changes nothing").isEqualTo(mapOf("vitaminD" to 22.0, "salt" to 0.4))

        val unit = call("PATCH", "/api/food/entries/$id", cookieA, """{"amount":250,"unit":"ml"}""")
        assertThat(unit.status).describedAs(unit.contentAsString).isEqualTo(200)
        assertThat(micros(unit)).describedAs("a unit change clears them").isNull()
        assertThat(db.owner.queryForObject("SELECT micros IS NULL FROM food_entry WHERE id = ?", Boolean::class.java, id)).isTrue()
    }

    @Test
    fun `a QUICK entry ignores micros and a day of only such entries knows none, with counted 1`() {
        val r = call(
            "POST", "/api/food/entries", cookieA,
            """{"date":"${today()}","slot":"SNACK","source":"QUICK","name":"Reep","amount":1,"unit":"serving","kcal":200,"micros":{"vitaminC":50}}""",
        )

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(201)
        assertThat(micros(r)).isNull()
        val day = JsonPath.parse(call("GET", "/api/food?date=${today()}", cookieA).contentAsString)
        assertThat(day.read<Int>("$.micros.counted")).isEqualTo(1)
        assertThat(day.read<Int>("$.micros.withAny")).isZero()
        assertThat(day.read<List<Any?>>("$.micros.nutrients[*].amount").filterNotNull()).isEmpty()
    }

    @Test
    fun `a stored micros key that is out of bound is ignored on read, not fatal`() {
        val id = JsonPath.read<Int>(postEntry("""{"vitaminD":11.0}""").contentAsString, "$.id")
        db.owner.update("UPDATE food_entry SET micros = '{\"vitaminD\":11,\"calcium\":99999,\"bogus\":1}'::jsonb WHERE id = ?", id)

        val day = call("GET", "/api/food?date=${today()}", cookieA)

        assertThat(day.status).isEqualTo(200)
        assertThat(JsonPath.read<Map<String, Number>>(day.contentAsString, "$.entries[0].micros").mapValues { it.value.toDouble() }).isEqualTo(mapOf("vitaminD" to 11.0))
    }

    // ------------------------------------------------------------------------------------------------ the codes

    @Test
    fun `400 INVALID_PARAMETER for a text of 2 or 501 characters or a language other than nl and en, and the model is not called`() {
        linked()
        modelAnswers(good)

        for (r in listOf(estimate(cookieA, "ab"), estimate(cookieA, "x".repeat(501)), estimate(cookieA, language = "fr"), estimate(cookieA, language = null), call("POST", "/api/food/estimate", cookieA, "{}"))) {
            assertThat(r.status).describedAs(r.contentAsString).isEqualTo(400)
            assertThat(code(r)).isEqualTo("INVALID_PARAMETER")
        }
        assertThat(modelCalls()).isZero()
    }

    @Test
    fun `409 COACH_DISABLED when the opt-in is off`() {
        link(cookieA, KEY_A)
        enableCoach(cookieA, enabled = false)
        modelAnswers(good)

        val r = estimate(cookieA)

        assertThat(r.status).isEqualTo(409)
        assertThat(code(r)).isEqualTo("COACH_DISABLED")
        assertThat(modelCalls()).isZero()
    }

    @Test
    fun `503 COACH_UNAVAILABLE without a linked model`() {
        enableCoach(cookieA)
        modelAnswers(good)

        val r = estimate(cookieA)

        assertThat(r.status).isEqualTo(503)
        assertThat(code(r)).isEqualTo("COACH_UNAVAILABLE")
        assertThat(modelCalls()).isZero()
    }

    @Test
    fun `429 ESTIMATE_DAILY_LIMIT after the limit, decided before the model is called`() {
        linked()
        modelAnswers(good)

        assertThat(estimate(cookieA).status).isEqualTo(200)
        assertThat(estimate(cookieA).status).isEqualTo(200)
        assertThat(modelCalls()).isEqualTo(2)
        val r = estimate(cookieA)

        assertThat(r.status).isEqualTo(429)
        assertThat(code(r)).isEqualTo("ESTIMATE_DAILY_LIMIT")
        assertThat(modelCalls()).describedAs("no call to the model for the refused estimate").isEqualTo(2)

        clock.now = clock.now.plus(Duration.ofDays(1))
        assertThat(estimate(cookieA).status).describedAs("the next local day").isEqualTo(200)
    }

    @Test
    fun `502 ESTIMATE_FAILED for a model error, a reply that is not JSON, an empty list, and none of it uses up the limit or stores anything`() {
        linked()

        server.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withStatus(500).withBody("boom")))
        // R39.4: a 5xx or 429 (the model is busy) is 503 MODEL_BUSY; a rejected key stays 502 ESTIMATE_FAILED.
        assertThat(estimate(cookieA).also { assertThat(code(it)).isEqualTo("MODEL_BUSY") }.status).isEqualTo(503)
        server.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withStatus(401).withBody("no")))
        assertThat(estimate(cookieA).also { assertThat(code(it)).isEqualTo("ESTIMATE_FAILED") }.status).isEqualTo(502)
        server.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withStatus(429).withBody("slow down")))
        assertThat(estimate(cookieA).also { assertThat(code(it)).isEqualTo("MODEL_BUSY") }.status).isEqualTo(503)
        modelAnswers("Ik kan dit niet schatten, sorry.")
        assertThat(estimate(cookieA).status).isEqualTo(502)
        modelAnswers("""{"items":[]}""")
        assertThat(estimate(cookieA).status).isEqualTo(502)

        assertThat(entries()).isZero()
        modelAnswers(good)
        assertThat(estimate(cookieA).status).describedAs("five failures left the limit of 2 untouched").isEqualTo(200)
        assertThat(estimate(cookieA).status).isEqualTo(200)
    }

    @Test
    fun `an estimate works on a connection without structured output, which sends no response_format`() {
        link(cookieA, KEY_A, structured = false)
        enableCoach(cookieA)
        modelAnswers(good)

        val r = estimate(cookieA)

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<List<String>>(r.contentAsString, "$.items[*].name")).containsExactly("Volkorenbrood", "Kaas")
        val sent = server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString
        assertThat(sent).doesNotContain("response_format")
        assertThat(JsonPath.read<String>(sent, "$.messages[0].content")).contains("\"protein\"", "\"carbs\"", "\"fat\"", "\"amount\"", "\"items\"")
    }

    @Test
    fun `an item with a control character in its name is dropped, not repaired, and a failure shows no model text`() {
        linked()
        modelAnswers("""{"items":[${MiniJson.write(item("Bro\u0000od", 70, "g", 170, 7, 30, 2))},${MiniJson.write(item("Raar", 70, "cup", 170, 7, 30, 2))},${MiniJson.write(item("Brood", 70, "g", 170, 7, 30, 2))}]}""")

        val r = estimate(cookieA)

        assertThat(r.status).isEqualTo(200)
        assertThat(JsonPath.read<List<String>>(r.contentAsString, "$.items[*].name")).containsExactly("Brood")
        assertThat(JsonPath.read<Int>(r.contentAsString, "$.dropped")).isEqualTo(2)

        modelAnswers("TOP-SECRET-MODEL-TEXT")
        val failed = estimate(cookieA)
        assertThat(failed.status).isEqualTo(502)
        assertThat(failed.contentAsString).doesNotContain("TOP-SECRET-MODEL-TEXT")
    }

    // ------------------------------------------------------------------------------------------------ the filter

    @Test
    fun `like every POST it needs the Origin and a login`() {
        linked()
        modelAnswers(good)

        assertThat(estimate(cookieA, origin = false).status).isEqualTo(403)
        assertThat(estimate(null).status).isEqualTo(401)
        assertThat(modelCalls()).isZero()
    }

    @Test
    fun `ADR 0029 the 2_5 MB body limit runs after the login, so an unauthenticated oversize body on either photo route is 401, and 400 PHOTO_INVALID once logged in`() {
        linked()
        modelAnswers(good)
        val huge = """{"text":"x","language":"nl","photo":{"mimeType":"image/png","data":"${"A".repeat(2_600_000)}"}}"""

        for (path in listOf("/api/food/estimate", "/api/coach/messages")) {
            assertThat(call("POST", path, null, huge).status).describedAs("$path without a session").isEqualTo(401)
            val loggedIn = call("POST", path, cookieA, huge)
            assertThat(loggedIn.status).describedAs(path).isEqualTo(400)
            assertThat(code(loggedIn)).isEqualTo("PHOTO_INVALID")
        }
        assertThat(modelCalls()).isZero()
    }

    @Test
    fun `ADR 0048 R3 the 1 MB limit of an ordinary route also runs after the login, so an unauthenticated oversize body is 401 and a logged in one 413 BODY_TOO_LARGE`() {
        linked()
        val huge = """{"date":"2026-11-29","slot":"SNACK","source":"QUICK","kcal":100,"name":"${"x".repeat(1_100_000)}"}"""

        assertThat(call("POST", "/api/food/entries", null, huge).status).describedAs("without a session").isEqualTo(401)
        val loggedIn = call("POST", "/api/food/entries", cookieA, huge)
        assertThat(loggedIn.status).isEqualTo(413)
        assertThat(code(loggedIn)).isEqualTo("BODY_TOO_LARGE")
    }

    // ------------------------------------------------------------------------------------------------ two users

    @Test
    fun `A's limit and connection are A's, B's are B's, and each key is only sent for its own user`() {
        linked()
        enableCoach(cookieB)
        modelAnswers(good)

        // B has no connection yet while A's exists.
        val unavailable = estimate(cookieB)
        assertThat(unavailable.status).isEqualTo(503)
        assertThat(code(unavailable)).isEqualTo("COACH_UNAVAILABLE")
        assertThat(modelCalls()).isZero()

        // A uses the day's limit.
        assertThat(estimate(cookieA).status).isEqualTo(200)
        assertThat(estimate(cookieA).status).isEqualTo(200)
        assertThat(code(estimate(cookieA))).isEqualTo("ESTIMATE_DAILY_LIMIT")

        // B links their own model: B's limit is untouched, and B's key is the one sent.
        link(cookieB, KEY_B)
        assertThat(estimate(cookieB).status).isEqualTo(200)
        server.verify(2, postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Authorization", equalTo("Bearer $KEY_A")))
        server.verify(1, postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Authorization", equalTo("Bearer $KEY_B")))
        assertThat(entries()).isZero()
    }

    @Test
    fun `B whose coach is off gets COACH_DISABLED while A with the coach on gets an estimate`() {
        linked()
        link(cookieB, KEY_B)
        modelAnswers(good)

        assertThat(code(estimate(cookieB))).isEqualTo("COACH_DISABLED")
        assertThat(estimate(cookieA).status).isEqualTo(200)
        server.verify(0, postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Authorization", containing(KEY_B)))
    }

    // ------------------------------------------------------------------------------------------------ ADR 0022 F32: estimate-macros

    private fun quick(cookie: String, name: String = "Bier", kcal: Int = 215, protein: Int? = null, carbs: Int? = null, fat: Int? = null): Long {
        val r = call(
            "POST", "/api/food/entries", cookie,
            """{"date":"2026-11-20","slot":"SNACK","source":"QUICK","name":${MiniJson.quote(name)},"amount":1,"unit":"serving","kcal":$kcal,"proteinG":$protein,"carbsG":$carbs,"fatG":$fat}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(201)
        return JsonPath.read<Number>(r.contentAsString, "$.id").toLong()
    }

    private fun estimateMacros(cookie: String?, id: Long, language: String? = "nl", origin: Boolean = true) =
        call("POST", "/api/food/entries/$id/estimate-macros", cookie, """{"language":${language?.let { MiniJson.quote(it) } ?: "null"}}""", origin)

    /** One beer item whose explained energy is 316 kcal (12 + 108 + 0 + 196), for a known 215. */
    private val beerReply = MiniJson.write(mapOf("items" to listOf(item("Bier", 1, "serving", 316, 3, 27, 0) + mapOf("alcohol" to 28))))

    @Test
    fun `estimate-macros answers the fill and stores nothing`() {
        linked()
        val id = quick(cookieA)
        modelAnswers(beerReply)

        val r = estimateMacros(cookieA, id)

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("proteinG", "carbsG", "fatG", "alcoholG", "filled")
        assertThat(json.read<Number>("$.proteinG").toDouble()).isEqualTo(2.0)
        assertThat(json.read<Number>("$.carbsG").toDouble()).isEqualTo(18.4)
        assertThat(json.read<Number>("$.fatG").toDouble()).isEqualTo(0.0)
        assertThat(json.read<Number>("$.alcoholG").toDouble()).isEqualTo(19.1)
        assertThat(json.read<List<String>>("$.filled")).containsExactly("proteinG", "carbsG", "fatG", "alcoholG")

        // nothing stored: the entry is as it was, and only the name and one serving went to the model
        val day = call("GET", "/api/food?date=2026-11-20", cookieA).contentAsString
        assertThat(JsonPath.read<Number>(day, "$.entries[0].kcal").toDouble()).isEqualTo(215.0)
        assertThat(JsonPath.read<Any?>(day, "$.entries[0].proteinG")).isNull()
        assertThat(JsonPath.read<Any?>(day, "$.entries[0].carbsG")).isNull()
        assertThat(JsonPath.read<Any?>(day, "$.entries[0].fatG")).isNull()
        assertThat(JsonPath.read<Any?>(day, "$.entries[0].alcoholG")).isNull()
        assertThat(entries()).isEqualTo(1)
        val sent = JsonPath.parse(server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString)
        assertThat(sent.read<String>("$.messages[1].content")).isEqualTo("Bier, 1 portie")
    }

    @Test
    fun `estimate-macros with a macro the coach does not know fills the others and answers null for it`() {
        linked()
        val id = quick(cookieA, kcal = 300)
        // carbs null in the coach's item: protein and fat are taken as estimated (79.5 g protein + 3 g fat = 345 kcal, on the bound of 300 + 45)
        modelAnswers(MiniJson.write(mapOf("items" to listOf(mapOf("name" to "Bier", "amount" to 1, "unit" to "serving", "kcal" to 345, "protein" to 79.5, "carbs" to null, "fat" to 3, "alcohol" to null)))))

        val r = estimateMacros(cookieA, id)

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("proteinG", "carbsG", "fatG", "alcoholG", "filled")
        assertThat(json.read<Number>("$.proteinG").toDouble()).isEqualTo(79.5)
        assertThat(json.read<Any?>("$.carbsG")).isNull()
        assertThat(json.read<Number>("$.fatG").toDouble()).isEqualTo(3.0)
        assertThat(json.read<Any?>("$.alcoholG")).isNull()
        assertThat(json.read<List<String>>("$.filled")).containsExactly("proteinG", "fatG")
    }

    @Test
    fun `another user's entry is 404`() {
        linked()
        link(cookieB, KEY_B)
        enableCoach(cookieB)
        val id = quick(cookieA)
        modelAnswers(beerReply)

        val other = estimateMacros(cookieB, id)
        assertThat(other.status).isEqualTo(404)
        assertThat(code(other)).isEqualTo("ENTRY_NOT_FOUND")
        assertThat(code(estimateMacros(cookieA, id + 1000))).isEqualTo("ENTRY_NOT_FOUND")
        assertThat(modelCalls()).isZero()
    }

    @Test
    fun `estimate-macros answers the codes of F32 and the model is only called when it can count`() {
        linked()
        val known = quick(cookieA, protein = 10, carbs = 25, fat = 8)
        val unknown = quick(cookieA)
        modelAnswers(beerReply)

        val allKnown = estimateMacros(cookieA, known)
        assertThat(allKnown.status).isEqualTo(409)
        assertThat(code(allKnown)).isEqualTo("MACROS_KNOWN")
        assertThat(modelCalls()).isZero()

        val badLanguage = estimateMacros(cookieA, unknown, language = "fr")
        assertThat(badLanguage.status).isEqualTo(400)
        assertThat(code(badLanguage)).isEqualTo("INVALID_PARAMETER")
        assertThat(modelCalls()).isZero()

        // 422: answered but explains 57 of 215 kcal; the answered estimate counts toward the limit of 2
        modelAnswers(MiniJson.write(mapOf("items" to listOf(item("Bier", 1, "serving", 57, 2, 10, 1)))))
        val refused = estimateMacros(cookieA, unknown)
        assertThat(refused.status).isEqualTo(422)
        assertThat(code(refused)).isEqualTo("MACROS_NOT_ESTIMATED")
        modelAnswers(beerReply)
        assertThat(estimateMacros(cookieA, unknown).status).isEqualTo(200)
        val limited = estimateMacros(cookieA, unknown)
        assertThat(limited.status).isEqualTo(429)
        assertThat(code(limited)).isEqualTo("ESTIMATE_DAILY_LIMIT")

        // the next day: a failing model is 502 / 503 and gives its slot back
        clock.now = clock.now.plus(Duration.ofDays(1))
        server.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withStatus(401).withBody("no")))
        assertThat(estimateMacros(cookieA, unknown).also { assertThat(code(it)).isEqualTo("ESTIMATE_FAILED") }.status).isEqualTo(502)
        server.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withStatus(500).withBody("boom")))
        assertThat(estimateMacros(cookieA, unknown).also { assertThat(code(it)).isEqualTo("MODEL_BUSY") }.status).isEqualTo(503)
        modelAnswers(beerReply)
        assertThat(estimateMacros(cookieA, unknown).status).isEqualTo(200)

        enableCoach(cookieA, enabled = false)
        assertThat(estimateMacros(cookieA, unknown).also { assertThat(code(it)).isEqualTo("COACH_DISABLED") }.status).isEqualTo(409)
        assertThat(estimateMacros(cookieA, known).also { assertThat(code(it)).describedAs("eligibility before the coach").isEqualTo("MACROS_KNOWN") }.status).isEqualTo(409)
    }

    @Test
    fun `estimate-macros without a linked model is COACH_UNAVAILABLE and like every POST needs the Origin and a login`() {
        enableCoach(cookieA)
        val id = quick(cookieA)
        modelAnswers(beerReply)

        val r = estimateMacros(cookieA, id)
        assertThat(r.status).isEqualTo(503)
        assertThat(code(r)).isEqualTo("COACH_UNAVAILABLE")
        assertThat(estimateMacros(cookieA, id, origin = false).status).isEqualTo(403)
        assertThat(estimateMacros(null, id).status).isEqualTo(401)
        assertThat(modelCalls()).isZero()
    }

    // ------------------------------------------------------------------------------------------------ ADR 0022 F34: estimate-macros for an item

    private fun itemBody(
        name: String? = "Banaan", amount: String? = "1", unit: String? = "serving", kcal: String? = "105",
        protein: String = "null", carbs: String = "null", fat: String = "null",
    ): String {
        val fields = listOfNotNull(
            name?.let { "\"name\":${MiniJson.quote(it)}" }, amount?.let { "\"amount\":$it" }, unit?.let { "\"unit\":${MiniJson.quote(it)}" }, kcal?.let { "\"kcal\":$it" },
            "\"proteinG\":$protein", "\"carbsG\":$carbs", "\"fatG\":$fat", "\"alcoholG\":null",
        )
        return "{" + fields.joinToString(",") + "}"
    }

    private fun estimateItem(cookie: String?, body: String = """{"language":"nl","item":${itemBody()}}""", origin: Boolean = true) =
        call("POST", "/api/food/estimate-macros", cookie, body, origin)

    private fun fixedMealsRows() = db.owner.queryForList("SELECT fixed_meals::text FROM coach_profile")

    /** One banana whose explained energy (4 * 1 + 4 * 24 + 9 * 0.4 = 103.6) is close to the known 105. */
    private val bananaReply = MiniJson.write(mapOf("items" to listOf(mapOf("name" to "Banaan", "amount" to 1, "unit" to "serving", "kcal" to 105, "protein" to 1, "carbs" to 24, "fat" to 0.4))))

    @Test
    fun `estimate-macros for an item answers the fill and stores nothing`() {
        linked()
        modelAnswers(bananaReply)
        val mealsBefore = fixedMealsRows()
        val entriesBefore = entries()

        val r = estimateItem(cookieA)

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("proteinG", "carbsG", "fatG", "alcoholG", "filled")
        assertThat(json.read<Any?>("$.alcoholG")).isNull()
        assertThat(json.read<List<String>>("$.filled")).containsExactly("proteinG", "carbsG", "fatG")
        assertThat(json.read<Number>("$.proteinG").toDouble()).isGreaterThan(0.0)
        assertThat(fixedMealsRows()).isEqualTo(mealsBefore)
        assertThat(entries()).isEqualTo(entriesBefore)
    }

    @Test
    fun `an item estimate sends the model only its name and amount`() {
        linked()
        modelAnswers(bananaReply)

        assertThat(estimateItem(cookieA).status).isEqualTo(200)

        val request = server.findAll(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))).single().bodyAsString
        assertThat(JsonPath.parse(request).read<String>("$.messages[1].content")).isEqualTo("Banaan, 1 portie")
        assertThat(request).doesNotContain("105")
    }

    @Test
    fun `an item estimate answers the codes of rule 2 in their check order`() {
        linked()
        modelAnswers(bananaReply)

        // body shape
        val noItem = estimateItem(cookieA, """{"language":"nl"}""")
        assertThat(noItem.status).isEqualTo(400)
        assertThat(code(noItem)).isEqualTo("INVALID_PARAMETER")

        // wrong JSON types are INVALID_FORMAT, not INVALID_PARAMETER (that is item absent or null only)
        val notObject = estimateItem(cookieA, """{"language":"nl","item":"x"}""")
        assertThat(notObject.status).isEqualTo(400)
        assertThat(code(notObject)).isEqualTo("INVALID_FORMAT")

        // S1 with its field: amount absent, unit absent, unknown unit, kcal absent, then S1's own rules
        for ((body, field) in listOf(
            itemBody(amount = null) to "amount",
            itemBody(unit = null) to "amount",
            itemBody(unit = "pinch") to "amount",
            itemBody(kcal = null) to "kcal",
            itemBody(amount = "0") to "amount",
            itemBody(protein = "-1") to "protein",
        )) {
            val r = estimateItem(cookieA, """{"language":"nl","item":$body}""")
            assertThat(r.status).describedAs(body).isEqualTo(400)
            assertThat(code(r)).describedAs(body).isEqualTo("INVALID_NUTRITION")
            assertThat(JsonPath.read<String>(r.contentAsString, "$.field")).describedAs(body).isEqualTo(field)
        }

        // eligibility (before the language): everything known, or a blank name
        for (body in listOf(itemBody(protein = "1", carbs = "25", fat = "0"), itemBody(name = "  "))) {
            val r = estimateItem(cookieA, """{"language":"fr","item":$body}""")
            assertThat(r.status).describedAs(body).isEqualTo(409)
            assertThat(code(r)).describedAs(body).isEqualTo("MACROS_KNOWN")
        }

        val badLanguage = estimateItem(cookieA, """{"language":"fr","item":${itemBody()}}""")
        assertThat(badLanguage.status).isEqualTo(400)
        assertThat(code(badLanguage)).isEqualTo("INVALID_PARAMETER")
        assertThat(modelCalls()).isZero()

        // 422: the coach answers but explains only 8 of the known 105 kcal, far below half
        modelAnswers(MiniJson.write(mapOf("items" to listOf(item("Banaan", 1, "serving", 10, 1, 1, 0)))))
        val refused = estimateItem(cookieA)
        assertThat(refused.status).isEqualTo(422)
        assertThat(code(refused)).isEqualTo("MACROS_NOT_ESTIMATED")

        enableCoach(cookieA, enabled = false)
        val disabled = estimateItem(cookieA)
        assertThat(disabled.status).isEqualTo(409)
        assertThat(code(disabled)).isEqualTo("COACH_DISABLED")
        assertThat(estimateItem(cookieA, origin = false).status).isEqualTo(403)
        assertThat(estimateItem(null).status).isEqualTo(401)
    }

    companion object {
        private val ips = AtomicInteger()
        private val day = AtomicInteger()
        private val clock = MutableClock(BASE)
        private val keyDir: Path = Files.createTempDirectory("garmincoach-food-estimate-key")
        private val keyFile: Path = keyDir.resolve("garmin").resolve("key")
    }
}
