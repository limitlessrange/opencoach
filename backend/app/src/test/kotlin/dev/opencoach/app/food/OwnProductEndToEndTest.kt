package dev.opencoach.app.food

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.Instant

private val off: WireMockServer by lazy { loopbackWireMock() }

private const val GRANOLA = "8710400000011"
private const val TODAY = "2026-11-30"

/**
 * ADR 0022 F28 end to end with auth off (every request is the owner): create an own product, scan its barcode (Open Food Facts, a WireMock
 * server that must stay silent, is never asked), log 2 plakjes of it, change the product and see that the entry is unchanged, then delete
 * the product and see the entry keep its copy. Every status code of the four routes and of source OWN on `POST /api/food/entries`.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.zone=UTC",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.food.off-timeout=1s",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class, OwnProductEndToEndTest.TestBeans::class)
class OwnProductEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock() = MutableClock(Instant.parse("2026-11-30T10:00:00Z"))
    }

    companion object {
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

    @BeforeEach
    fun clean() {
        off.resetAll()
        listOf("food_entry", "food_own_product", "food_portion_memory", "food_product").forEach { db.owner.update("DELETE FROM $it") }
    }

    private fun MvcResult.body(): String = response.contentAsString
    private fun MvcResult.status(): Int = response.status
    private fun <T> MvcResult.json(path: String): T = JsonPath.read(body(), path)
    private fun MvcResult.num(path: String): Double = json<Number>(path).toDouble()

    private fun getJson(path: String): MvcResult = mvc.get(path).andReturn()
    private fun post(path: String, body: String): MvcResult = mvc.post(path) { contentType = MediaType.APPLICATION_JSON; header("Origin", ALLOWED_ORIGIN); content = body }.andReturn()
    private fun put(path: String, body: String): MvcResult = mvc.put(path) { contentType = MediaType.APPLICATION_JSON; header("Origin", ALLOWED_ORIGIN); content = body }.andReturn()
    private fun patch(path: String, body: String): MvcResult = mvc.patch(path) { contentType = MediaType.APPLICATION_JSON; header("Origin", ALLOWED_ORIGIN); content = body }.andReturn()
    private fun delete(path: String): MvcResult = mvc.delete(path) { header("Origin", ALLOWED_ORIGIN) }.andReturn()

    private fun granola(kcal: Int = 400, barcode: String? = GRANOLA, name: String = "Mijn granola") =
        """{"name":"$name","brand":"Huismerk","barcode":${barcode?.let { "\"$it\"" }},"unit":"g","per100":{"kcal":$kcal,"proteinG":10,"carbsG":${kcal * 3 / 20},"fatG":${kcal * 7 / 200}}}"""

    private fun ownEntry(id: Long, extra: String) = """{"date":"$TODAY","slot":"BREAKFAST","source":"OWN","ownProductId":$id,$extra}"""

    private fun offRequests() = off.findAll(getRequestedFor(anyUrl())).size

    @Test
    fun `create, scan its barcode, log 2 plakjes, change the product, the entry is unchanged`() {
        // 1. create
        val created = post("/api/food/own-products", granola())
        assertThat(created.status()).describedAs(created.body()).isEqualTo(201)
        val id = created.json<Number>("$.ownProductId").toLong()
        assertThat(created.json<String>("$.source")).isEqualTo("OWN")
        assertThat(created.json<String>("$.code")).isEqualTo(GRANOLA)
        assertThat(created.json<String>("$.name")).isEqualTo("Mijn granola")
        assertThat(created.json<String>("$.brand")).isEqualTo("Huismerk")
        assertThat(created.json<String>("$.unit")).isEqualTo("g")
        assertThat(created.num("$.per100.kcal")).isEqualTo(400.0)
        assertThat(created.json<Any?>("$.servingG")).isNull()
        assertThat(created.json<Any?>("$.servingLabel")).isNull()
        assertThat(created.json<Any?>("$.portion")).isNull()
        assertThat(created.json<Any?>("$.nova")).describedAs("an own product has no NOVA group (ADR 0042)").isNull()

        // 2. scan its barcode: the own product, and Open Food Facts is not asked (nothing cached either)
        val scanned = getJson("/api/food/products/barcode/$GRANOLA")
        assertThat(scanned.status()).describedAs(scanned.body()).isEqualTo(200)
        assertThat(scanned.json<String>("$.source")).isEqualTo("OWN")
        assertThat(scanned.json<Number>("$.ownProductId").toLong()).isEqualTo(id)
        assertThat(offRequests()).describedAs("Open Food Facts was asked").isZero()
        assertThat(db.owner.queryForObject("SELECT count(*) FROM food_product", Long::class.java)).isZero()

        // 3. log 2 plakjes (20 g each): the server computes everything, a client's numbers are ignored
        val logged = post("/api/food/entries", ownEntry(id, """"portion":{"name":"plakje","grams":20,"ml":null},"count":2,"kcal":1,"proteinG":99,"name":"hack""""))
        assertThat(logged.status()).describedAs(logged.body()).isEqualTo(201)
        val entryId = logged.json<Number>("$.id").toLong()
        assertThat(logged.json<String>("$.source")).isEqualTo("OWN")
        assertThat(logged.json<String>("$.name")).isEqualTo("Mijn granola")
        assertThat(logged.num("$.amount")).isEqualTo(40.0)
        assertThat(logged.json<String>("$.unit")).isEqualTo("g")
        assertThat(logged.num("$.kcal")).isEqualTo(160.0)
        assertThat(logged.num("$.proteinG")).isEqualTo(4.0)
        assertThat(logged.json<Number>("$.ownProductId").toLong()).isEqualTo(id)
        assertThat(logged.json<Any?>("$.productCode")).isNull()
        assertThat(logged.json<Any?>("$.servingG")).isNull()
        assertThat(logged.json<String>("$.brand")).isEqualTo("Huismerk")
        assertThat(logged.num("$.per100.kcal")).isEqualTo(400.0)
        assertThat(logged.json<String>("$.portion.name")).isEqualTo("plakje")
        assertThat(logged.num("$.portion.grams")).isEqualTo(20.0)
        assertThat(logged.num("$.count")).isEqualTo(2.0)
        assertThat(logged.json<Boolean>("$.editable")).isTrue()
        assertThat(getJson("/api/food?date=$TODAY").json<Boolean>("$.offAttribution")).describedAs("no OFF attribution for an own entry").isFalse()

        // the portion is remembered under own:<id> and offered on the product
        assertThat(db.owner.queryForList("SELECT food_key FROM food_portion_memory", String::class.java)).containsExactly("own:$id")
        val listed = getJson("/api/food/own-products")
        assertThat(listed.json<List<String>>("$.products[*].name")).containsExactly("Mijn granola")
        assertThat(listed.json<String>("$.products[0].portion.name")).isEqualTo("plakje")
        assertThat(listed.num("$.products[0].portion.grams")).isEqualTo(20.0)
        assertThat(listed.num("$.products[0].count")).isEqualTo(1.0)

        // 4. change the product: the entry stays as it was
        val changed = put("/api/food/own-products/$id", granola(kcal = 450, name = "Granola nieuw"))
        assertThat(changed.status()).describedAs(changed.body()).isEqualTo(200)
        assertThat(changed.num("$.per100.kcal")).isEqualTo(450.0)
        val day = getJson("/api/food?date=$TODAY")
        assertThat(day.num("$.entries[0].kcal")).isEqualTo(160.0)
        assertThat(day.json<String>("$.entries[0].name")).isEqualTo("Mijn granola")
        assertThat(day.num("$.entries[0].per100.kcal")).describedAs("the entry shows its copy").isEqualTo(400.0)
        // ... also on a PATCH: 3 plakjes are 60 g of the numbers the entry has, not of the new product
        val three = patch("/api/food/entries/$entryId", """{"count":3}""")
        assertThat(three.status()).describedAs(three.body()).isEqualTo(200)
        assertThat(three.num("$.amount")).isEqualTo(60.0)
        assertThat(three.num("$.kcal")).isEqualTo(240.0)

        // recent: one line, the live product's name and per 100 with the entry's last amount
        val recent = getJson("/api/food/recent")
        assertThat(recent.json<List<String>>("$.items[*].source")).containsExactly("OWN")
        assertThat(recent.json<String>("$.items[0].name")).isEqualTo("Granola nieuw")
        assertThat(recent.json<Number>("$.items[0].ownProductId").toLong()).isEqualTo(id)
        assertThat(recent.num("$.items[0].per100.kcal")).isEqualTo(450.0)
        assertThat(recent.num("$.items[0].amount")).isEqualTo(60.0)

        // 5. delete the product: the entry keeps its copy, the link is gone, recent skips it, the amount still edits from the snapshot
        assertThat(delete("/api/food/own-products/$id").status()).isEqualTo(204)
        val after = getJson("/api/food?date=$TODAY")
        assertThat(after.json<Any?>("$.entries[0].ownProductId")).isNull()
        assertThat(after.num("$.entries[0].kcal")).isEqualTo(240.0)
        assertThat(after.json<String>("$.entries[0].brand")).isEqualTo("Huismerk")
        assertThat(getJson("/api/food/recent").json<List<Any>>("$.items")).isEmpty()
        val halved = patch("/api/food/entries/$entryId", """{"amount":30,"unit":"g"}""")
        assertThat(halved.status()).describedAs(halved.body()).isEqualTo(200)
        assertThat(halved.num("$.kcal")).isEqualTo(120.0)
        assertThat(getJson("/api/food/own-products").json<List<Any>>("$.products")).isEmpty()
        assertThat(offRequests()).describedAs("Open Food Facts was asked during the whole story").isZero()
    }

    @Test
    fun `the errors of the own product routes`() {
        val first = post("/api/food/own-products", granola())
        val id = first.json<Number>("$.ownProductId").toLong()

        // 400 with the field of the form
        fun field(body: String) = post("/api/food/own-products", body).let { assertThat(it.status()).describedAs(it.body()).isEqualTo(400); assertThat(it.json<String>("$.code")).isEqualTo("INVALID_NUTRITION"); it.json<String>("$.field") }
        assertThat(field("""{"unit":"g","per100":{"kcal":100}}""")).isEqualTo("name")
        assertThat(field("""{"name":" ","unit":"g","per100":{"kcal":100}}""")).isEqualTo("name")
        assertThat(field("""{"name":"x","brand":"${"b".repeat(121)}","unit":"g","per100":{"kcal":100}}""")).isEqualTo("brand")
        assertThat(field("""{"name":"x","barcode":"12ab","unit":"g","per100":{"kcal":100}}""")).isEqualTo("barcode")
        assertThat(field("""{"name":"x","unit":"serving","per100":{"kcal":100}}""")).describedAs("an unknown unit").isEqualTo("amount")
        assertThat(field("""{"name":"x","unit":"cup","per100":{"kcal":100}}""")).isEqualTo("amount")
        assertThat(field("""{"name":"x","per100":{"kcal":100}}""")).describedAs("no unit").isEqualTo("amount")
        assertThat(field("""{"name":"x","unit":"g"}""")).isEqualTo("kcal")
        assertThat(field("""{"name":"x","unit":"g","per100":{"kcal":901}}""")).isEqualTo("kcal")
        assertThat(field("""{"name":"x","unit":"g","per100":{"kcal":100,"proteinG":101}}""")).isEqualTo("protein")
        assertThat(field("""{"name":"x","unit":"g","per100":{"kcal":100,"carbsG":-1}}""")).isEqualTo("carbs")
        assertThat(field("""{"name":"x","unit":"g","per100":{"kcal":100,"fatG":101}}""")).isEqualTo("fat")
        assertThat(field("""{"name":"x","unit":"g","per100":{"kcal":100,"alcoholG":101}}""")).isEqualTo("alcohol")
        assertThat(field("""{"name":"x","unit":"g","per100":{"kcal":100,"proteinG":50,"carbsG":50,"fatG":50}}""")).isEqualTo("macros")
        // 409 BARCODE_TAKEN on create and on change; the same product keeps its own barcode
        val dup = post("/api/food/own-products", granola(name = "Dubbel"))
        assertThat(dup.status()).isEqualTo(409)
        assertThat(dup.json<String>("$.code")).isEqualTo("BARCODE_TAKEN")
        val other = post("/api/food/own-products", granola(barcode = "8710400000028", name = "Ander")).json<Number>("$.ownProductId").toLong()
        assertThat(put("/api/food/own-products/$other", granola(name = "Ander")).json<String>("$.code")).isEqualTo("BARCODE_TAKEN")
        assertThat(put("/api/food/own-products/$id", granola(kcal = 410)).status()).isEqualTo(200)
        // 404 OWN_PRODUCT_NOT_FOUND
        for (result in listOf(put("/api/food/own-products/424242", granola()), delete("/api/food/own-products/424242"))) {
            assertThat(result.status()).isEqualTo(404)
            assertThat(result.json<String>("$.code")).isEqualTo("OWN_PRODUCT_NOT_FOUND")
        }
        // 409 OWN_PRODUCT_LIMIT at 200 products
        db.owner.update(
            "INSERT INTO food_own_product (user_id, name, unit, kcal_per_100, created_at, updated_at) SELECT ?, 'Product ' || g, 'g', 100, now(), now() FROM generate_series(1, 198) g", db.ownerId(),
        )
        val limit = post("/api/food/own-products", granola(barcode = null, name = "Net te veel"))
        assertThat(limit.status()).isEqualTo(409)
        assertThat(limit.json<String>("$.code")).isEqualTo("OWN_PRODUCT_LIMIT")
        assertThat(getJson("/api/food/own-products").json<List<Any>>("$.products")).hasSize(200)
    }

    @Test
    fun `the errors of an OWN entry`() {
        val id = post("/api/food/own-products", granola()).json<Number>("$.ownProductId").toLong()

        fun failing(body: String) = post("/api/food/entries", body).also { assertThat(it.status()).describedAs(it.body()).isEqualTo(400) }
        assertThat(failing(ownEntry(id, """"amount":1,"unit":"serving"""")).json<String>("$.field")).describedAs("an own product has no serving").isEqualTo("amount")
        assertThat(failing(ownEntry(id, """"amount":50,"unit":"ml"""")).json<String>("$.field")).isEqualTo("amount")
        assertThat(failing(ownEntry(id, """"amount":3001,"unit":"g"""")).json<String>("$.field")).isEqualTo("amount")
        assertThat(failing(ownEntry(id, """"unit":"g"""")).json<String>("$.field")).describedAs("no amount").isEqualTo("amount")
        assertThat(failing(ownEntry(424242, """"amount":50,"unit":"g"""")).json<String>("$.code")).describedAs("an unknown product").isEqualTo("INVALID_SOURCE")
        assertThat(failing("""{"date":"$TODAY","slot":"BREAKFAST","source":"OWN","amount":50,"unit":"g"}""").json<String>("$.code")).describedAs("no product").isEqualTo("INVALID_SOURCE")
        assertThat(db.owner.queryForObject("SELECT count(*) FROM food_entry", Long::class.java)).isZero()

        val ok = post("/api/food/entries", ownEntry(id, """"amount":150,"unit":"g""""))
        assertThat(ok.status()).describedAs(ok.body()).isEqualTo(201)
        assertThat(ok.num("$.kcal")).isEqualTo(600.0)
        // an OWN entry's name is not editable, its nutrition is the snapshot's, a client's numbers in a PATCH are ignored
        val patched = patch("/api/food/entries/${ok.json<Number>("$.id").toLong()}", """{"name":"hack","kcal":1,"proteinG":1,"amount":100}""")
        assertThat(patched.status()).isEqualTo(200)
        assertThat(patched.json<String>("$.name")).isEqualTo("Mijn granola")
        assertThat(patched.num("$.kcal")).isEqualTo(400.0)
    }

    @Test
    fun `an own barcode that is also an Open Food Facts barcode is never asked at Open Food Facts, and a barcode nobody owns still is`() {
        post("/api/food/own-products", granola())

        assertThat(getJson("/api/food/products/barcode/$GRANOLA").json<String>("$.source")).isEqualTo("OWN")
        assertThat(offRequests()).isZero()

        // Without an own product the lookup is Open Food Facts as before (here a miss, as OFF answers it).
        off.stubFor(
            com.github.tomakehurst.wiremock.client.WireMock.get(com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo("/api/v3/product/5000000000000.json"))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(404).withBody("""{"status":"failure","result":{"id":"product_not_found"},"errors":[{"message":{"id":"product_not_found"}}]}""")),
        )
        val miss = getJson("/api/food/products/barcode/5000000000000")
        assertThat(miss.status()).isEqualTo(404)
        assertThat(miss.json<String>("$.code")).isEqualTo("PRODUCT_NOT_FOUND")
        assertThat(offRequests()).isEqualTo(1)
    }
}
