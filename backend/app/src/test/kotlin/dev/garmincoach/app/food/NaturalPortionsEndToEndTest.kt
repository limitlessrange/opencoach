package dev.garmincoach.app.food

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.auth.AuthService
import dev.garmincoach.app.connection.UserKeyStore
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.ALL_DATA_TABLES
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.truncateData
import dev.garmincoach.core.json.MiniJson
import dev.garmincoach.core.model.UserId
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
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
import java.sql.Timestamp
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"
private const val KEY_A = "MODEL-KEY-OF-A-5a1e90"
private const val KEY_B = "MODEL-KEY-OF-B-c2d7f4"
private val BASE: Instant = Instant.parse("2026-12-02T10:00:00Z")
private const val CODE = "8710000000123"

private val server: WireMockServer by lazy { loopbackWireMock() }

/**
 * ADR 0030 through the REST contract with two real logins: the fixed list, estimate items with a portion, entries that count a
 * portion (amount = count x grams on the server), the memory that an entry teaches and the next estimate uses, the product
 * default portion, and that A's memory is never B's.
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
        "garmincoach.food.daily-estimate-limit=20",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, NaturalPortionsEndToEndTest.TestBeans::class)
@NoOwnerScope
class NaturalPortionsEndToEndTest {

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
        db.owner.update("DELETE FROM food_product")
        db.owner.update("DELETE FROM auth_session")
        clock.now = BASE.plus(Duration.ofDays(day.incrementAndGet().toLong()))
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
        for ((cookie, key) in listOf(cookieA to KEY_A, cookieB to KEY_B)) {
            link(cookie, key)
            enableCoach(cookie)
        }
    }

    private fun login(username: String): String {
        val ip = "10.8.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"
        val result = mvc.perform(
            MockMvcRequestBuilders.post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).header("Origin", ALLOWED_ORIGIN)
                .content("""{"username":"$username","password":"$PASSWORD","client":"WEB"}""").with { it.also { r -> r.remoteAddr = ip } },
        ).andReturn()
        check(result.response.status in 200..299) { "login of $username: ${result.response.status}" }
        return checkNotNull(result.response.getHeader("Set-Cookie")).substringAfter("gc_session=").substringBefore(';')
    }

    private fun call(method: String, path: String, cookie: String?, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), URI.create(path))
        if (cookie != null) request.cookie(Cookie("gc_session", cookie))
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN)
            request.contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun link(cookie: String, key: String) {
        server.stubFor(get(urlPathEqualTo("/v1/models")).willReturn(aResponse().withBody("""{"data":[]}""")))
        val r = call(
            "PUT", "/api/coach/connection", cookie,
            """{"provider":"openai-compatible","baseUrl":"${server.loopbackUrl}/v1/","model":"m","providerName":"Test","apiKey":"$key","structuredOutput":true}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun enableCoach(cookie: String) {
        val r = call(
            "PUT", "/api/coach/profile", cookie,
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    /** The model answers two plakjes of 10 g for every estimate. */
    private fun modelAnswersTwoSlices() {
        val reply = """{"items":[{"name":"Kalkoenfilet","amount":20,"unit":"g","kcal":22,"protein":4.4,"carbs":0.2,"fat":0.4,"portion":{"name":"plakje","grams":10,"ml":null},"count":2}]}"""
        val body = MiniJson.write(mapOf("choices" to listOf(mapOf("message" to mapOf("role" to "assistant", "content" to reply), "finish_reason" to "stop"))))
        server.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withBody(body)))
    }

    private fun estimate(cookie: String) = call("POST", "/api/food/estimate", cookie, """{"text":"twee plakjes kalkoenfilet","language":"nl"}""")

    private fun entryBody(grams: Double, count: Double, amount: Double? = 999.0, extra: String = "") =
        """{"date":"2026-12-01","slot":"LUNCH","source":"ESTIMATE","name":"Kalkoenfilet","amount":${amount ?: "null"},"unit":"g","kcal":44,"proteinG":8.8,"carbsG":0.4,"fatG":0.8,"portion":{"name":"plakje","grams":$grams,"ml":null},"count":$count$extra}"""

    private fun memoryRows(user: Long) = db.owner.queryForList("SELECT food_key || ':' || portion_name || ':' || size || ':' || unit FROM food_portion_memory WHERE user_id = ? ORDER BY 1", String::class.java, user)

    // ------------------------------------------------------------------------------------------------ the list

    @Test
    fun `GET portions is the fixed list with singular and plural in both languages`() {
        val r = call("GET", "/api/food/portions", cookieA)

        assertThat(r.status).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<List<String>>("$.portions[*].name")).containsExactly("plakje", "stuk", "boterham", "eetlepel", "theelepel", "kopje", "glas", "schaaltje", "bord", "portie")
        assertThat(json.read<Map<String, Any?>>("$.portions[0]")).containsOnlyKeys("name", "singular", "plural")
        assertThat(json.read<Map<String, String>>("$.portions[0].singular")).containsEntry("nl", "plakje").containsEntry("en", "slice")
        assertThat(json.read<Map<String, String>>("$.portions[0].plural")).containsEntry("nl", "plakjes").containsEntry("en", "slices")
        assertThat(json.read<Map<String, String>>("$.portions[6].plural")).containsEntry("nl", "glazen").containsEntry("en", "glasses")
        assertThat(call("GET", "/api/food/portions", null).status).describedAs("login is needed").isEqualTo(401)
    }

    // ------------------------------------------------------------------------------------------------ estimate, entries, memory

    @Test
    fun `an estimate item carries the portion and the count and its amount is count times grams`() {
        modelAnswersTwoSlices()

        val r = estimate(cookieA)

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$.items[0]")).containsOnlyKeys("name", "amount", "unit", "kcal", "proteinG", "carbsG", "fatG", "product", "portion", "count", "alcoholG", "micros", "nova")
        assertThat(json.read<Map<String, Any?>>("$.items[0].portion")).containsOnlyKeys("name", "grams", "ml")
        assertThat(json.read<String>("$.items[0].portion.name")).isEqualTo("plakje")
        assertThat(json.read<Number>("$.items[0].portion.grams").toDouble()).isEqualTo(10.0)
        assertThat(json.read<Any?>("$.items[0].portion.ml")).isNull()
        assertThat(json.read<Number>("$.items[0].count").toDouble()).isEqualTo(2.0)
        assertThat(json.read<Number>("$.items[0].amount").toDouble()).isEqualTo(20.0)
        assertThat(json.read<String>("$.items[0].unit")).isEqualTo("g")
    }

    @Test
    fun `an entry written with a portion teaches the grams, the next estimate of that food uses them, and B's estimate does not`() {
        modelAnswersTwoSlices()

        val created = call("POST", "/api/food/entries", cookieA, entryBody(grams = 12.0, count = 4.0))

        assertThat(created.status).describedAs(created.contentAsString).isEqualTo(201)
        val entry = JsonPath.parse(created.contentAsString)
        assertThat(entry.read<Number>("$.amount").toDouble()).describedAs("the client's 999 is replaced by 4 x 12").isEqualTo(48.0)
        assertThat(entry.read<String>("$.unit")).isEqualTo("g")
        assertThat(entry.read<String>("$.portion.name")).isEqualTo("plakje")
        assertThat(entry.read<Number>("$.portion.grams").toDouble()).isEqualTo(12.0)
        assertThat(entry.read<Number>("$.count").toDouble()).isEqualTo(4.0)
        assertThat(memoryRows(a)).containsExactly("kalkoenfilet:plakje:12.0:g")
        assertThat(memoryRows(b)).isEmpty()

        val ofA = JsonPath.parse(estimate(cookieA).contentAsString)
        assertThat(ofA.read<Number>("$.items[0].portion.grams").toDouble()).describedAs("A's own memory").isEqualTo(12.0)
        assertThat(ofA.read<Number>("$.items[0].amount").toDouble()).isEqualTo(24.0)
        assertThat(ofA.read<Number>("$.items[0].kcal").toDouble()).isEqualTo(26.4)
        val ofB = JsonPath.parse(estimate(cookieB).contentAsString)
        assertThat(ofB.read<Number>("$.items[0].portion.grams").toDouble()).describedAs("B has no memory: the model's grams").isEqualTo(10.0)
        assertThat(ofB.read<Number>("$.items[0].amount").toDouble()).isEqualTo(20.0)
    }

    @Test
    fun `PATCH with a new count recomputes the amount and the nutrition, and the day, recent and the entry carry the portion`() {
        val id = JsonPath.read<Number>(call("POST", "/api/food/entries", cookieA, entryBody(grams = 10.0, count = 4.0, amount = null)).contentAsString, "$.id").toLong()

        val patched = call("PATCH", "/api/food/entries/$id", cookieA, """{"count":6}""")

        assertThat(patched.status).describedAs(patched.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(patched.contentAsString)
        assertThat(json.read<Number>("$.amount").toDouble()).isEqualTo(60.0)
        assertThat(json.read<Number>("$.count").toDouble()).isEqualTo(6.0)
        assertThat(json.read<Number>("$.kcal").toDouble()).isEqualTo(66.0)
        assertThat(json.read<Number>("$.portion.grams").toDouble()).isEqualTo(10.0)

        val day = JsonPath.parse(call("GET", "/api/food?date=2026-12-01", cookieA).contentAsString)
        assertThat(day.read<String>("$.entries[0].portion.name")).isEqualTo("plakje")
        assertThat(day.read<Number>("$.entries[0].count").toDouble()).isEqualTo(6.0)
        val recent = JsonPath.parse(call("GET", "/api/food/recent", cookieA).contentAsString)
        assertThat(recent.read<String>("$.items[0].portion.name")).isEqualTo("plakje")
        assertThat(recent.read<Number>("$.items[0].count").toDouble()).isEqualTo(6.0)
        assertThat(JsonPath.parse(call("GET", "/api/food?date=2026-12-01", cookieB).contentAsString).read<List<Any>>("$.entries")).describedAs("B sees none of it").isEmpty()
    }

    @Test
    fun `an entry without a portion is as before, with portion and count null`() {
        val created = call("POST", "/api/food/entries", cookieA, """{"date":"2026-12-01","slot":"SNACK","source":"QUICK","name":"Reep","amount":1,"unit":"serving","kcal":200}""")

        assertThat(created.status).isEqualTo(201)
        val json = JsonPath.parse(created.contentAsString)
        assertThat(json.read<Any?>("$.portion")).isNull()
        assertThat(json.read<Any?>("$.count")).isNull()
        assertThat(memoryRows(a)).isEmpty()
    }

    @Test
    fun `a portion that is unknown, has no count, has both grams and ml or sits on a quick entry is 400 INVALID_NUTRITION field amount`() {
        val bodies = listOf(
            entryBody(10.0, 2.0).replace("\"plakje\"", "\"scoop\""),
            entryBody(10.0, 2.0).replace(",\"count\":2.0", ""),
            entryBody(10.0, 2.0).replace("\"ml\":null", "\"ml\":50"),
            entryBody(10.0, 0.0),
            entryBody(501.0, 2.0), // above 500 g per plakje
            entryBody(10.0, 101.0), // above 100
            entryBody(1.0, 2.0).replace("\"grams\":1.0", "\"grams\":-1.0"),
            entryBody(10.0, 2.0).replace("\"plakje\"", "\"bord\"").replace("\"grams\":10.0", "\"grams\":1000.5"), // bord stops at 1000
            entryBody(10.0, 2.0).replace("\"ESTIMATE\"", "\"QUICK\""),
        )

        for (body in bodies) {
            val r = call("POST", "/api/food/entries", cookieA, body)
            assertThat(r.status).describedAs(body + " -> " + r.contentAsString).isEqualTo(400)
            assertThat(JsonPath.read<String>(r.contentAsString, "$.code")).isEqualTo("INVALID_NUTRITION")
            assertThat(JsonPath.read<String>(r.contentAsString, "$.field")).isEqualTo("amount")
        }
        assertThat(db.owner.queryForObject("SELECT count(*) FROM food_entry", Int::class.java)).isZero()
        assertThat(memoryRows(a)).describedAs("nothing out of range is remembered").isEmpty()
    }

    @Test
    fun `a bord of 800 g is within its limit and is remembered`() {
        val r = call("POST", "/api/food/entries", cookieA, entryBody(800.0, 1.0).replace("\"plakje\"", "\"bord\"").replace("\"kcal\":44", "\"kcal\":900").replace(",\"proteinG\":8.8,\"carbsG\":0.4,\"fatG\":0.8", ""))

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(201)
        assertThat(memoryRows(a)).containsExactly("kalkoenfilet:bord:800.0:g")
    }

    @Test
    fun `a model portion out of range is dropped and the item keeps the model's grams`() {
        val reply = """{"items":[{"name":"Kalkoenfilet","amount":20,"unit":"g","kcal":22,"protein":4.4,"carbs":0.2,"fat":0.4,"portion":{"name":"plakje","grams":9000,"ml":null},"count":2}]}"""
        val body = MiniJson.write(mapOf("choices" to listOf(mapOf("message" to mapOf("role" to "assistant", "content" to reply), "finish_reason" to "stop"))))
        server.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withBody(body)))

        val json = JsonPath.parse(estimate(cookieA).contentAsString)

        assertThat(json.read<Any?>("$.items[0].portion")).isNull()
        assertThat(json.read<Any?>("$.items[0].count")).isNull()
        assertThat(json.read<Number>("$.items[0].amount").toDouble()).isEqualTo(20.0)
    }

    @Test
    fun `the validator still applies to the computed amount`() {
        val r = call("POST", "/api/food/entries", cookieA, entryBody(grams = 10.0, count = 400.0, amount = 100.0))

        assertThat(r.status).isEqualTo(400)
        assertThat(JsonPath.read<String>(r.contentAsString, "$.field")).isEqualTo("amount")
    }

    // ------------------------------------------------------------------------------------------------ products

    private fun seedProduct() {
        db.owner.update(
            """
            INSERT INTO food_product (code, name, brand, kcal_per_100, protein_per_100, carbs_per_100, fat_per_100, serving_g, serving_label, unit, fetched_at, raw)
            VALUES (?, 'Ovengebakken kalkoenfilet', 'Jumbo', 110, 22, 1, 2, 12, '1 plakje (12 g)', 'g', ?, '{}')
            """.trimIndent(),
            CODE, Timestamp.from(clock.now),
        )
    }

    @Test
    fun `a product comes with the portion its serving names, then with the person's own grams, and B's stay the serving's`() {
        seedProduct()

        val before = JsonPath.parse(call("GET", "/api/food/products/barcode/$CODE", cookieA).contentAsString)
        assertThat(before.read<String>("$.portion.name")).isEqualTo("plakje")
        assertThat(before.read<Number>("$.portion.grams").toDouble()).isEqualTo(12.0)
        assertThat(before.read<Number>("$.count").toDouble()).isEqualTo(1.0)

        val created = call(
            "POST", "/api/food/entries", cookieA,
            """{"date":"2026-12-01","slot":"LUNCH","source":"OFF","productCode":"$CODE","portion":{"name":"plakje","grams":14,"ml":null},"count":3}""",
        )
        assertThat(created.status).describedAs(created.contentAsString).isEqualTo(201)
        assertThat(JsonPath.read<Number>(created.contentAsString, "$.amount").toDouble()).isEqualTo(42.0)
        assertThat(JsonPath.read<Number>(created.contentAsString, "$.kcal").toDouble()).isEqualTo(46.2)
        assertThat(memoryRows(a)).containsExactly("$CODE:plakje:14.0:g")

        assertThat(JsonPath.read<Number>(call("GET", "/api/food/products/barcode/$CODE", cookieA).contentAsString, "$.portion.grams").toDouble()).isEqualTo(14.0)
        assertThat(JsonPath.read<Number>(call("GET", "/api/food/products/barcode/$CODE", cookieB).contentAsString, "$.portion.grams").toDouble()).isEqualTo(12.0)    }

    companion object {
        private val ips = AtomicInteger()
        private val day = AtomicInteger()
        private val clock = MutableClock(BASE)
        private val keyDir: Path = Files.createTempDirectory("garmincoach-portions-key")
        private val keyFile: Path = keyDir.resolve("garmin").resolve("key")
    }
}
