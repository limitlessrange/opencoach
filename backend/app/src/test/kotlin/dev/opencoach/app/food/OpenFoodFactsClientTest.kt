package dev.opencoach.app.food

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.app.support.CLOSED_LOOPBACK_URL
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.core.food.FoodSourceException
import dev.opencoach.core.food.FoodSourceException.Kind
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.Per100
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.time.Duration
import java.time.Instant

/**
 * ADR 0022 section 4 against WireMock, as `garmin/http-failure-modes.md` models an outbound client: found, not found, OFF's 429,
 * 5xx, a timeout, nothing listening, garbage, and the server-wide buckets that refuse BEFORE a call. What leaves the server is the
 * barcode or the search text and the generic User-Agent, nothing of a user (section 0).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpenFoodFactsClientTest {
    private val server: WireMockServer = loopbackWireMock()
    private val mapper = JsonMapper.builder().build()
    private val clock = MutableClock(Instant.parse("2026-11-30T09:00:00Z"))
    private val userAgent = "OpenCoach/1.2.3 (self-hosted)"

    private fun client(
        productsPerMinute: Int = 12,
        searchesPerMinute: Int = 8,
        timeout: Duration = Duration.ofMillis(800),
        base: String = server.loopbackUrl,
    ) = OpenFoodFactsClient(
        OutboundHttp(timeout), mapper, URI.create(base), URI.create(base), userAgent,
        TokenBucket(productsPerMinute, clock), TokenBucket(searchesPerMinute, clock),
    )

    @AfterAll
    fun stop() = server.stop()

    @BeforeEach
    fun reset() = server.resetAll()

    private fun kind(block: () -> Unit): Kind {
        val thrown = runCatching(block).exceptionOrNull()
        assertThat(thrown).isInstanceOf(FoodSourceException::class.java)
        return (thrown as FoodSourceException).kind
    }

    private val found = """
        {"code":"8710400000000","status":"success","result":{"id":"product_found","name":"Product found"},
         "product":{"code":"8710400000000","product_name":"Whole wheat bread","product_name_nl":"Volkoren brood","product_name_en":"Wholemeal bread",
                    "brands":"Bakker Bart,Bart","serving_size":"1 stuk (35 g)","serving_quantity":35,
                    "nutriments":{"energy-kcal_100g":250,"proteins_100g":"10.5","carbohydrates_100g":40,"fat_100g":4.2}}}
    """.trimIndent()

    // ----------------------------------------------------------------------------------------------- product

    @Test
    fun `a found product is read from the v3 endpoint with exactly the fields of the ADR, per 100 g`() {
        server.stubFor(get(urlPathEqualTo("/api/v3/product/8710400000000.json")).willReturn(aResponse().withBody(found)))

        val product = client().product("8710400000000")

        assertThat(product.code).isEqualTo("8710400000000")
        assertThat(product.name).isEqualTo("Volkoren brood")
        assertThat(product.brand).isEqualTo("Bakker Bart")
        assertThat(product.per100).isEqualTo(Per100(250.0, 10.5, 40.0, 4.2))
        assertThat(product.servingG).isEqualTo(35.0)
        assertThat(product.servingLabel).isEqualTo("1 stuk (35 g)")
        assertThat(product.unit).isEqualTo(FoodUnit.GRAM)
        assertThat(product.raw.json).contains("Volkoren brood", "energy-kcal_100g")
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/v3/product/8710400000000.json"))
                .withQueryParam("fields", equalTo("code,product_name,product_name_nl,product_name_en,brands,serving_size,serving_quantity,nutriments,nova_group")),
        )
    }

    private fun alcoholOf(code: String, nutriments: String): Double? {
        server.stubFor(
            get(urlPathEqualTo("/api/v3/product/$code.json")).willReturn(
                aResponse().withBody("""{"status":"success","product":{"code":"$code","product_name":"Drank","serving_size":"300 ml","nutriments":$nutriments}}"""),
            ),
        )
        return client().product(code).per100.alcoholG
    }

    private fun microsOf(code: String, nutriments: String): Map<String, Double>? {
        server.stubFor(
            get(urlPathEqualTo("/api/v3/product/$code.json")).willReturn(
                aResponse().withBody("""{"status":"success","product":{"code":"$code","product_name":"Product","nutriments":$nutriments}}"""),
            ),
        )
        return client().product(code).per100.micros?.wire()
    }

    @Test
    fun `micronutrient keys are read per 100 in OFF grams and converted to the wire units (ADR 0041 section 3)`() {
        val micros = microsOf(
            "6000000000001",
            """{"fiber_100g":0.03,"vitamin-a_100g":0.0000008,"vitamin-b1_100g":0.0011,"vitamin-b2_100g":0.0014,"vitamin-pp_100g":0.016,
               "vitamin-b6_100g":0.0014,"vitamin-b9_100g":0.0000002,"vitamin-b12_100g":0.0000000025,"vitamin-c_100g":0.08,"vitamin-d_100g":0.000005,
               "vitamin-e_100g":0.012,"vitamin-k_100g":0.000075,"calcium_100g":0.8,"iron_100g":0.014,"magnesium_100g":0.375,"phosphorus_100g":0.7,
               "potassium_100g":2.0,"zinc_100g":0.01,"iodine_100g":0.00015,"selenium_100g":0.000055,"salt_100g":1.5}""",
        )

        assertThat(micros).isEqualTo(
            linkedMapOf(
                "fibre" to 0.03, "vitaminA" to 0.8, "vitaminB1" to 1.1, "vitaminB2" to 1.4, "vitaminB3" to 16.0, "vitaminB6" to 1.4,
                "vitaminB9" to 0.2, "vitaminB12" to 0.0025, "vitaminC" to 80.0, "vitaminD" to 5.0, "vitaminE" to 12.0, "vitaminK" to 75.0,
                "calcium" to 800.0, "iron" to 14.0, "magnesium" to 375.0, "phosphorus" to 700.0, "potassium" to 2000.0, "zinc" to 10.0,
                "iodine" to 150.0, "selenium" to 55.0, "salt" to 1.5,
            ),
        )
    }

    @Test
    fun `salt comes from salt_100g, else from sodium_100g times 2,5, and never from sodium when salt is there`() {
        assertThat(microsOf("6000000000002", """{"salt_100g":1.2,"sodium_100g":0.1}""")).isEqualTo(mapOf("salt" to 1.2))
        assertThat(microsOf("6000000000003", """{"sodium_100g":0.4}""")).isEqualTo(mapOf("salt" to 1.0))
        assertThat(microsOf("6000000000004", """{"energy-kcal_100g":10}""")).describedAs("no salt, no sodium").isNull()
    }

    @Test
    fun `a fallback key is used only when the first key is absent or JSON null, never when it is present but unusable (ADR 0041)`() {
        assertThat(microsOf("6000000000011", """{"salt_100g":"1.2","sodium_100g":0.4}""")).describedAs("a string salt is unknown, sodium is not consulted").isNull()
        assertThat(microsOf("6000000000012", """{"vitamin-b9_100g":"x","folates_100g":9e-7}""")).describedAs("a string b9 is unknown, folates is not consulted").isNull()
        assertThat(microsOf("6000000000013", """{"salt_100g":null,"sodium_100g":0.4}""")).describedAs("a JSON null counts as absent").isEqualTo(mapOf("salt" to 1.0))
    }

    @Test
    fun `folate comes from vitamin-b9_100g, else from folates_100g`() {
        assertThat(microsOf("6000000000005", """{"vitamin-b9_100g":0.0000001,"folates_100g":0.0000009}""")).isEqualTo(mapOf("vitaminB9" to 0.1))
        assertThat(microsOf("6000000000006", """{"folates_100g":0.0000009}""")).isEqualTo(mapOf("vitaminB9" to 0.9))
    }

    @Test
    fun `a micronutrient that is a string, negative or above 100 g per 100 g is unknown, the others stay and _value or _unit are never read`() {
        val micros = microsOf(
            "6000000000007",
            """{"calcium_100g":"0.12","iron_100g":-0.01,"zinc_100g":101,"magnesium_100g":0.05,"potassium_value":300,"potassium_unit":"mg",
               "vitamin-c_100g":null,"selenium_100g":true,"sodium_100g":50}""",
        )

        assertThat(micros).describedAs("only magnesium is a usable number; sodium 50 g x 2.5 passes 100 g").isEqualTo(mapOf("magnesium" to 50.0))
    }

    @Test
    fun `a value of exactly zero is a known zero and a product with no micronutrient at all has none`() {
        assertThat(microsOf("6000000000008", """{"calcium_100g":0}""")).isEqualTo(mapOf("calcium" to 0.0))
        assertThat(microsOf("6000000000009", """{"energy-kcal_100g":10}""")).isNull()
    }

    private fun novaOf(code: String, node: String): Int? {
        server.stubFor(
            get(urlPathEqualTo("/api/v3/product/$code.json")).willReturn(
                aResponse().withBody("""{"status":"success","product":{"code":"$code","product_name":"Product"$node}}"""),
            ),
        )
        return client().product(code).novaGroup
    }

    @Test
    fun `nova_group is read as an integer 1 to 4, or the string 1 to 4, and keeps the raw node untouched (ADR 0042 section 2)`() {
        assertThat(novaOf("6100000000001", ""","nova_group":4""")).isEqualTo(4)
        assertThat(novaOf("6100000000002", ""","nova_group":1""")).isEqualTo(1)
        assertThat(novaOf("6100000000003", ""","nova_group":"3"""")).describedAs("OFF has sent it as a string").isEqualTo(3)
        assertThat(novaOf("6100000000004", ""","nova_group":2.0""")).describedAs("an integral number").isEqualTo(2)
        server.stubFor(get(urlPathEqualTo("/api/v3/product/6100000000005.json")).willReturn(aResponse().withBody("""{"status":"success","product":{"code":"6100000000005","nova_group":4}}""")))
        assertThat(client().product("6100000000005").raw.json).contains("\"nova_group\":4")
    }

    @Test
    fun `an absent, out of range, fractional or non-number nova_group is unknown and never costs the product (ADR 0042 section 1)`() {
        for ((i, node) in listOf("", ""","nova_group":0""", ""","nova_group":5""", ""","nova_group":2.5""", ""","nova_group":"x"""", ""","nova_group":null""", ""","nova_group":true""", ""","nova_group":[4]""", ""","nova_group":-1""").withIndex()) {
            assertThat(novaOf("620000000000$i", node)).describedAs("nova_group node: $node").isNull()
        }
    }

    @Test
    fun `alcohol in percent by volume becomes grams per 100`() {
        // ADR 0022 F27.3: OFF's alcohol_100g is % vol; grams = % vol x 0.789 (ethanol g/ml), one decimal.
        assertThat(alcoholOf("5000000000001", """{"energy-kcal_100g":43,"alcohol_100g":5.0}""")).isEqualTo(3.9)
        assertThat(alcoholOf("5000000000002", """{"alcohol_100g":40}""")).isEqualTo(31.6)
        assertThat(alcoholOf("5000000000003", """{"alcohol_100g":100}""")).isEqualTo(78.9)
        assertThat(alcoholOf("5000000000004", """{"alcohol_100g":0.5}""")).isEqualTo(0.4)
    }

    @Test
    fun `an unusable alcohol value is unknown`() {
        assertThat(alcoholOf("5000000000011", """{"alcohol_100g":"5.0"}""")).describedAs("a string").isNull()
        assertThat(alcoholOf("5000000000012", """{"alcohol_100g":0}""")).describedAs("zero").isNull()
        assertThat(alcoholOf("5000000000013", """{"alcohol_100g":120}""")).describedAs("above 100").isNull()
        assertThat(alcoholOf("5000000000014", """{"alcohol_100g":-1}""")).describedAs("negative").isNull()
        assertThat(alcoholOf("5000000000015", """{"energy-kcal_100g":43}""")).describedAs("missing").isNull()
        assertThat(alcoholOf("5000000000016", """{"alcohol_100g":null}""")).describedAs("null").isNull()
    }

    @Test
    fun `a product without a Dutch name uses the English one, then the default, then the barcode, and unknown values stay null`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v3/product/1111111111111.json")).willReturn(
                aResponse().withBody("""{"status":"success","product":{"code":"1111111111111","product_name_en":"Oat drink","serving_size":"250 ml","nutriments":{"energy-kcal_100g":"abc","proteins_100g":-3}}}"""),
            ),
        )
        server.stubFor(get(urlPathEqualTo("/api/v3/product/2222222222222.json")).willReturn(aResponse().withBody("""{"status":"success","product":{"code":"2222222222222","product_name":"Default name"}}""")))
        server.stubFor(get(urlPathEqualTo("/api/v3/product/3333333333333.json")).willReturn(aResponse().withBody("""{"status":"success","product":{"code":"3333333333333","product_name":"  "}}""")))

        val oat = client().product("1111111111111")
        assertThat(oat.name).isEqualTo("Oat drink")
        assertThat(oat.unit).describedAs("a serving in ml makes it a ml product").isEqualTo(FoodUnit.MILLILITRE)
        assertThat(oat.per100).describedAs("a non-number and a negative one are unknown, never guessed").isEqualTo(Per100(null, null, null, null))
        assertThat(oat.servingG).isNull()
        assertThat(oat.brand).isNull()
        assertThat(client().product("2222222222222").name).isEqualTo("Default name")
        assertThat(client().product("3333333333333").name).isEqualTo("3333333333333")
    }

    @Test
    fun `a name is cleaned of control characters and cut to the S1 length`() {
        val long = "x".repeat(200)
        server.stubFor(get(urlPathEqualTo("/api/v3/product/4444444444444.json")).willReturn(aResponse().withBody("""{"status":"success","product":{"code":"4444444444444","product_name":"A\nB$long"}}""")))

        val name = client().product("4444444444444").name

        assertThat(name).startsWith("AB").hasSize(120)
    }

    @Test
    fun `product_not_found is a not-found, as HTTP 404 and as a 200 with errors`() {
        val errors = """{"status":"failure","result":{"id":"product_not_found"},"errors":[{"message":{"id":"product_not_found"},"field":{"id":"code"},"impact":{"id":"failure"}}]}"""
        server.stubFor(get(urlPathEqualTo("/api/v3/product/9999999999999.json")).willReturn(aResponse().withStatus(404).withBody(errors)))
        server.stubFor(get(urlPathEqualTo("/api/v3/product/8888888888888.json")).willReturn(aResponse().withBody(errors)))
        server.stubFor(get(urlPathEqualTo("/api/v3/product/7777777777777.json")).willReturn(aResponse().withBody("""{"status":"failure","errors":[{"message":{"id":"product_not_found"}}]}""")))

        assertThat(kind { client().product("9999999999999") }).isEqualTo(Kind.NOT_FOUND)
        assertThat(kind { client().product("8888888888888") }).isEqualTo(Kind.NOT_FOUND)
        assertThat(kind { client().product("7777777777777") }).isEqualTo(Kind.NOT_FOUND)
    }

    @Test
    fun `a 404 without product_not_found (a proxy page, a wrong base URL) is unavailable, not a missing barcode (ADR 0022 F6)`() {
        server.stubFor(get(urlPathEqualTo("/api/v3/product/9999999999999.json")).willReturn(aResponse().withStatus(404).withBody("<html><body>Not Found</body></html>")))
        server.stubFor(get(urlPathEqualTo("/api/v3/product/8888888888888.json")).willReturn(aResponse().withStatus(404).withBody("{}")))
        server.stubFor(get(urlPathEqualTo("/api/v3/product/7777777777777.json")).willReturn(aResponse().withStatus(404)))
        server.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withStatus(404).withBody("""{"hits":[]}""")))

        assertThat(kind { client().product("9999999999999") }).isEqualTo(Kind.UNAVAILABLE)
        assertThat(kind { client().product("8888888888888") }).isEqualTo(Kind.UNAVAILABLE)
        assertThat(kind { client().product("7777777777777") }).isEqualTo(Kind.UNAVAILABLE)
        assertThat(kind { client().search("brood") }).isEqualTo(Kind.UNAVAILABLE)
    }

    @Test
    fun `a serving label is cleaned of control characters like the names`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v3/product/5555555555555.json")).willReturn(
                aResponse().withBody("""{"status":"success","product":{"code":"5555555555555","product_name":"X","serving_size":"1 st\u0007uk\n(35 g)"}}"""),
            ),
        )

        assertThat(client().product("5555555555555").servingLabel).isEqualTo("1 stuk(35 g)")
    }

    @Test
    fun `a 429 from Open Food Facts is a rate limit`() {
        server.stubFor(get(urlPathEqualTo("/api/v3/product/8710400000000.json")).willReturn(aResponse().withStatus(429)))
        server.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withStatus(429)))

        assertThat(kind { client().product("8710400000000") }).isEqualTo(Kind.RATE_LIMITED)
        assertThat(kind { client().search("brood") }).isEqualTo(Kind.RATE_LIMITED)
    }

    @Test
    fun `a 5xx, any other error status and an answer that is not OFF's are unavailable`() {
        for (status in listOf(500, 502, 503, 400, 403)) {
            server.resetAll()
            server.stubFor(get(urlPathEqualTo("/api/v3/product/8710400000000.json")).willReturn(aResponse().withStatus(status).withBody("{}")))
            assertThat(kind { client().product("8710400000000") }).describedAs("HTTP $status").isEqualTo(Kind.UNAVAILABLE)
        }
        listOf("<html>captive portal</html>", "[]", """{"status":"failure"}""", """{"status":"success"}""", "").forEach { body ->
            server.resetAll()
            server.stubFor(get(urlPathEqualTo("/api/v3/product/8710400000000.json")).willReturn(aResponse().withBody(body)))
            assertThat(kind { client().product("8710400000000") }).describedAs("body `$body`").isEqualTo(Kind.UNAVAILABLE)
        }
    }

    @Test
    fun `a product whose barcode is another one than asked for is unavailable`() {
        server.stubFor(get(urlPathEqualTo("/api/v3/product/8710400000000.json")).willReturn(aResponse().withBody(found.replace("\"code\":\"8710400000000\",\"product_name\"", "\"code\":\"5000000000000\",\"product_name\""))))

        assertThat(kind { client().product("8710400000000") }).isEqualTo(Kind.UNAVAILABLE)
    }

    @Test
    fun `a call that outlasts the deadline, and a server that is not there, are unavailable`() {
        server.stubFor(get(urlPathEqualTo("/api/v3/product/8710400000000.json")).willReturn(aResponse().withFixedDelay(3000).withBody(found)))

        val started = System.nanoTime()
        assertThat(kind { client().product("8710400000000") }).isEqualTo(Kind.UNAVAILABLE)
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2))
        assertThat(kind { client(base = CLOSED_LOOPBACK_URL).product("8710400000000") }).isEqualTo(Kind.UNAVAILABLE)
        assertThat(kind { client(base = CLOSED_LOOPBACK_URL).search("brood") }).isEqualTo(Kind.UNAVAILABLE)
    }

    @Test
    fun `something that cannot be a barcode is a not-found and nothing is asked`() {
        listOf("abc", "123", "../../admin", "8710400000000/x", "8710400000000?x=1", "").forEach {
            assertThat(kind { client().product(it) }).describedAs(it).isEqualTo(Kind.NOT_FOUND)
        }

        assertThat(server.allServeEvents).isEmpty()
    }

    // ----------------------------------------------------------------------------------------------- search

    @Test
    fun `a search sends q, langs nl and en, page_size 20 and the fields, and reads the hits`() {
        server.stubFor(
            get(urlPathEqualTo("/search")).willReturn(
                aResponse().withBody(
                    """
                    {"count":3,"hits":[
                      {"code":"8710400000000","product_name":"Brood","brands":["Bakker","Anders"],"nutriments":{"energy-kcal_100g":250,"proteins_100g":10,"carbohydrates_100g":40,"fat_100g":4}},
                      {"code":"not-a-code","product_name":"Skipped"},
                      {"code":"5000000000000","product_name_nl":"Melk","serving_size":"200 ml","serving_quantity":"200","nutriments":{"energy-kcal_100g":"46"}},
                      {"code":"8710400000000","product_name":"Duplicate"}
                    ]}
                    """.trimIndent(),
                ),
            ),
        )

        val products = client().search("volkoren brood")

        assertThat(products.map { it.code }).containsExactly("8710400000000", "5000000000000")
        assertThat(products[0].brand).isEqualTo("Bakker")
        assertThat(products[0].per100.kcal).isEqualTo(250.0)
        assertThat(products[1].name).isEqualTo("Melk")
        assertThat(products[1].unit).isEqualTo(FoodUnit.MILLILITRE)
        assertThat(products[1].servingG).isEqualTo(200.0)
        assertThat(products[1].per100).isEqualTo(Per100(46.0, null, null, null))
        server.verify(
            getRequestedFor(urlPathEqualTo("/search"))
                .withQueryParam("q", equalTo("volkoren brood"))
                .withQueryParam("langs", equalTo("nl,en"))
                .withQueryParam("page_size", equalTo("20"))
                .withQueryParam("fields", equalTo("code,product_name,product_name_nl,product_name_en,brands,serving_size,serving_quantity,nutriments,nova_group")),
        )
    }

    @Test
    fun `the brand tags of search hits read as brands (ADR 0029 P5)`() {
        val brands = listOf("""["xx:Calvé","xx:Unilever"]""", """["xx:albert-heijn"]""", """["xx:lay-s"]""", """["xx:optimel"]""", """["xx:"]""", "[]")
        val hits = brands.mapIndexed { i, b -> """{"code":"871040000000$i","product_name":"P$i","brands":$b}""" }.joinToString(",")
        server.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withBody("""{"hits":[$hits]}""")))

        val products = client().search("iets")

        assertThat(products.map { it.brand }).containsExactly("Calvé", "Albert Heijn", "Lay's", "Optimel", null, null)
        assertThat(products.map { it.otherBrands }).containsExactly(listOf("Unilever"), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }

    @Test
    fun `a brand without a tag prefix is never changed`() {
        for (brand in listOf("albert-heijn", "De Ruijter", "M&M's", "AH", "Bio: puur")) assertThat(OffBrand.readable(brand)).isEqualTo(brand)
        assertThat(OffBrand.readable(null)).isNull()
        assertThat(OffBrand.readable(" ")).isNull()
        assertThat(OffBrand.readable("xx:M&M's")).isEqualTo("M&M's")
        assertThat(OffBrand.readable("xx:tony-s-chocolonely")).isEqualTo("Tony's Chocolonely")
        assertThat(OffBrand.readable("xx:coca-cola-santa")).isEqualTo("Coca Cola Santa") // -s only as a word of its own
    }

    @Test
    fun `search hits carry OFF's nova_group as an integer too, and a hit without it has none (ADR 0042 N5)`() {
        server.stubFor(
            get(urlPathEqualTo("/search")).willReturn(
                aResponse().withBody(
                    """{"hits":[{"code":"5449000000996","product_name":"Cola","nova_group":4},{"code":"8710400058519","product_name":"Melk","nova_group":1},{"code":"7172417736261","product_name":"Zonder"}]}""",
                ),
            ),
        )

        val products = client().search("cola melk")

        assertThat(products.map { it.novaGroup }).containsExactly(4, 1, null)
    }

    @Test
    fun `the search text is one encoded parameter, whatever it contains, and at most 20 hits come back`() {
        val hits = (1..30).joinToString(",") { """{"code":"${8710400000000L + it}","product_name":"P$it"}""" }
        server.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withBody("""{"hits":[$hits]}""")))

        val products = client().search("a&b=c#d é+ü")

        assertThat(products).hasSize(20)
        server.verify(getRequestedFor(urlPathEqualTo("/search")).withQueryParam("q", equalTo("a&b=c#d é+ü")))
        assertThat(server.allServeEvents.single().request.queryParameter("page_size").values()).containsExactly("20")
    }

    @Test
    fun `a search with no hits is empty, and a 5xx, a 404, or an answer without hits is unavailable`() {
        server.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withBody("""{"hits":[],"count":0}""")))
        assertThat(client().search("niets")).isEmpty()

        for ((status, body) in listOf(500 to "{}", 404 to "{}", 200 to "{}", 200 to "<html>", 200 to """{"hits":"x"}""")) {
            server.resetAll()
            server.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withStatus(status).withBody(body)))
            assertThat(kind { client().search("niets") }).describedAs("HTTP $status $body").isEqualTo(Kind.UNAVAILABLE)
        }
    }

    // ----------------------------------------------------------------------------------------------- limiter, privacy

    @Test
    fun `when the product bucket is empty the next call is refused before any request is made, and a minute later it works again`() {
        server.stubFor(get(urlPathEqualTo("/api/v3/product/8710400000000.json")).willReturn(aResponse().withBody(found)))
        val client = client(productsPerMinute = 2)

        client.product("8710400000000")
        client.product("8710400000000")
        assertThat(kind { client.product("8710400000000") }).isEqualTo(Kind.RATE_LIMITED)

        assertThat(server.allServeEvents).describedAs("the refused call made no request").hasSize(2)
        clock.now = clock.now.plusSeconds(60)
        client.product("8710400000000")
        assertThat(server.allServeEvents).hasSize(3)
    }

    @Test
    fun `the search bucket is separate from the product bucket and refuses before a request too`() {
        server.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withBody("""{"hits":[]}""")))
        server.stubFor(get(urlPathEqualTo("/api/v3/product/8710400000000.json")).willReturn(aResponse().withBody(found)))
        val client = client(productsPerMinute = 1, searchesPerMinute = 1)

        client.search("brood")
        assertThat(kind { client.search("brood") }).isEqualTo(Kind.RATE_LIMITED)
        assertThat(client.product("8710400000000").code).describedAs("the product bucket is untouched").isEqualTo("8710400000000")
        assertThat(server.allServeEvents).hasSize(2)
    }

    @Test
    fun `the default buckets are the ADR's 12 product reads and 8 searches per minute, shared by all callers`() {
        server.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withBody("""{"hits":[]}""")))
        server.stubFor(get(urlPathEqualTo("/api/v3/product/8710400000000.json")).willReturn(aResponse().withBody(found)))
        val client = client()

        repeat(12) { client.product("8710400000000") }
        repeat(8) { client.search("brood") }

        assertThat(kind { client.product("8710400000000") }).isEqualTo(Kind.RATE_LIMITED)
        assertThat(kind { client.search("brood") }).isEqualTo(Kind.RATE_LIMITED)
        assertThat(server.allServeEvents).hasSize(20)
    }

    @Test
    fun `a request carries the generic User-Agent and nothing else of ours, no cookie, no token, no user`() {
        server.stubFor(get(urlPathEqualTo("/api/v3/product/8710400000000.json")).willReturn(aResponse().withBody(found)))
        server.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withBody("""{"hits":[]}""")))
        val client = client()

        client.product("8710400000000")
        client.search("volkoren brood")

        assertThat(server.allServeEvents).hasSize(2)
        for (event in server.allServeEvents) {
            val headers = event.request.headers.all().map { it.key().lowercase() }.toSet()
            assertThat(event.request.getHeader("User-Agent")).isEqualTo(userAgent)
            assertThat(headers).describedAs("headers of ${event.request.url}").isSubsetOf("host", "user-agent", "accept", "connection", "accept-encoding", "content-length", "upgrade", "http2-settings")
            assertThat(event.request.queryParams.keys).isSubsetOf("fields", "q", "langs", "page_size")
            assertThat(event.request.bodyAsString).isEmpty()
        }
        assertThat(server.allServeEvents.map { it.request.url }).anySatisfy { assertThat(it).startsWith("/api/v3/product/8710400000000.json?") }
    }

    @Test
    fun `the token bucket refills continuously from the injected clock and never holds more than a minute's worth`() {
        val bucket = TokenBucket(6, clock)

        repeat(6) { assertThat(bucket.tryAcquire()).isTrue() }
        assertThat(bucket.tryAcquire()).isFalse()
        clock.now = clock.now.plusSeconds(9) // 6 per minute: one token per 10 s
        assertThat(bucket.tryAcquire()).isFalse()
        clock.now = clock.now.plusSeconds(1)
        assertThat(bucket.tryAcquire()).isTrue()
        assertThat(bucket.tryAcquire()).isFalse()
        clock.now = clock.now.plus(Duration.ofHours(1))
        repeat(6) { assertThat(bucket.tryAcquire()).isTrue() }
        assertThat(bucket.tryAcquire()).isFalse()
        assertThatThrownBy { TokenBucket(0, clock) }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
