package dev.garmincoach.stub

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** ADR 0022 section 9: the stub's Open Food Facts routes, in the shape of the real v3 product read and search-a-licious. No token is needed. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubOpenFoodFactsTest {
    private val stub = StubHarness()
    private val http = HttpClient.newHttpClient()
    private val mapper = JsonMapper.builder().build()

    @AfterAll
    fun stop() {
        http.close()
        stub.close()
    }

    private fun get(path: String, method: String = "GET"): Reply {
        // The bearer is for the Mealie route of the last test; the OFF routes take no credentials and ignore it.
        val request = HttpRequest.newBuilder(URI.create(stub.baseUrl + path)).header("Authorization", "Bearer any-token")
            .method(method, HttpRequest.BodyPublishers.noBody()).build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofByteArray())
        return Reply(response.statusCode(), response.body())
    }

    @Test
    fun `a known barcode is a v3 success with per 100 nutriments and a serving`() {
        val reply = get("/off/api/v3/product/8710000000011.json?fields=code,product_name,nutriments")
        val root = mapper.readTree(reply.text)

        assertThat(reply.status).isEqualTo(200)
        assertThat(root.path("status").asString()).isEqualTo("success")
        assertThat(root.path("result").path("id").asString()).isEqualTo("product_found")
        val product = root.path("product")
        assertThat(product.path("code").asString()).isEqualTo("8710000000011")
        assertThat(product.path("product_name_nl").asString()).isEqualTo("Volkoren brood")
        assertThat(product.path("brands").asString()).isEqualTo("Bakkerij Stub")
        assertThat(product.path("nutriments").path("energy-kcal_100g").asDouble()).isEqualTo(247.0)
        assertThat(product.path("serving_quantity").asDouble()).isEqualTo(35.0)
    }

    @Test
    fun `the beer carries alcohol_100g in percent by volume and the other products none (ADR 0022 F27)`() {
        val beer = mapper.readTree(get("/off/api/v3/product/8710000000080.json").text).path("product")
        assertThat(beer.path("product_name_nl").asString()).isEqualTo("Pilsener")
        assertThat(beer.path("serving_size").asString()).isEqualTo("1 flesje (300 ml)")
        assertThat(beer.path("nutriments").path("alcohol_100g").asDouble()).isEqualTo(5.0)
        assertThat(beer.path("nutriments").path("energy-kcal_100g").asDouble()).isEqualTo(43.0)
        val bread = mapper.readTree(get("/off/api/v3/product/8710000000011.json").text).path("product")
        assertThat(bread.path("nutriments").has("alcohol_100g")).isFalse()
    }

    @Test
    fun `the milk lists micro nutriments in grams per 100 and the bread none (ADR 0041)`() {
        val milk = mapper.readTree(get("/off/api/v3/product/8710000000028.json").text).path("product").path("nutriments")
        assertThat(milk.path("calcium_100g").asDouble()).isEqualTo(0.12)
        assertThat(milk.path("vitamin-b12_100g").asDouble()).isEqualTo(0.0000004)
        assertThat(milk.path("sodium_100g").asDouble()).isEqualTo(0.04)
        assertThat(milk.has("salt_100g")).describedAs("salt is derived from sodium by the app").isFalse()
        val bread = mapper.readTree(get("/off/api/v3/product/8710000000011.json").text).path("product").path("nutriments")
        assertThat(bread.has("calcium_100g")).isFalse()
    }

    @Test
    fun `the products carry nova_group as an integer on the product read and on search hits, and the bar without nutrition has none (ADR 0042)`() {
        fun nova(path: String) = mapper.readTree(get(path).text).path("product").path("nova_group")
        assertThat(nova("/off/api/v3/product/8710000000028.json").isIntegralNumber).isTrue()
        assertThat(nova("/off/api/v3/product/8710000000028.json").asInt()).describedAs("milk").isEqualTo(1)
        assertThat(nova("/off/api/v3/product/8710000000011.json").asInt()).describedAs("bread").isEqualTo(3)
        assertThat(nova("/off/api/v3/product/8710000000042.json").asInt()).describedAs("peanut butter").isEqualTo(4)
        assertThat(nova("/off/api/v3/product/8710000000073.json").isMissingNode).describedAs("the bar: OFF could not compute one").isTrue()
        val hits = mapper.readTree(get("/off-search/search?q=Stub&page_size=50").text).path("hits")
        assertThat(hits.filter { it.has("nova_group") }.map { it.path("code").asString() }).doesNotContain("8710000000073").contains("8710000000028", "8710000000042")
        assertThat(hits.filter { it.has("nova_group") }.all { it.path("nova_group").isIntegralNumber }).isTrue()
    }

    @Test
    fun `an unknown barcode is a 404 with product_not_found, as Open Food Facts answers a miss`() {
        val reply = get("/off/api/v3/product/9999999999999.json")
        val root = mapper.readTree(reply.text)

        assertThat(reply.status).isEqualTo(404)
        assertThat(root.path("status").asString()).isEqualTo("failure")
        assertThat(root.path("errors").first().path("message").path("id").asString()).isEqualTo("product_not_found")
    }

    @Test
    fun `one product has no calories, one is a liquid`() {
        val unknown = mapper.readTree(get("/off/api/v3/product/8710000000073.json").text).path("product")
        val milk = mapper.readTree(get("/off/api/v3/product/8710000000028.json").text).path("product")

        assertThat(unknown.path("nutriments").has("energy-kcal_100g")).isFalse()
        assertThat(milk.path("serving_size").asString()).contains("ml")
    }

    @Test
    fun `a search finds products by name or brand, case-insensitively, with brands as a list`() {
        val root = mapper.readTree(get("/off-search/search?q=MELK&langs=nl,en&page_size=20").text)
        val byBrand = mapper.readTree(get("/off-search/search?q=zuivel+stub").text)

        assertThat(root.path("hits").toList().map { it.path("code").asString() }).containsExactly("8710000000028")
        assertThat(root.path("hits").first().path("brands").isArray).isTrue()
        assertThat(byBrand.path("hits").toList().map { it.path("code").asString() }).containsExactly("8710000000028", "8710000000035")
        assertThat(mapper.readTree(get("/off-search/search?q=Zuivel").text).path("hits").size()).isEqualTo(2)
        assertThat(mapper.readTree(get("/off-search/search?q=niets-bestaat-zo").text).path("hits").size()).isZero()
    }

    @Test
    fun `a search without q, another method and an unknown path are refused`() {
        assertThat(get("/off-search/search").status).isEqualTo(422)
        assertThat(get("/off-search/search?q=melk", "POST").status).isEqualTo(405)
        assertThat(get("/off/api/v3/product/8710000000011.json", "DELETE").status).isEqualTo(405)
        assertThat(get("/off-search/other").status).isEqualTo(404)
        assertThat(get("/off/api/v2/nothing").status).isEqualTo(404)
    }

    @Test
    fun `the Mealie recipes carry protein, carbohydrate and fat as strings that add up to the calories`() {
        val all = mapper.readTree(get("/mealie/api/recipes?page=1&perPage=100").text).path("items")
        val withMacros = all.toList().filter { it.path("nutrition").has("proteinContent") }

        assertThat(withMacros).hasSize(10)
        for (recipe in withMacros) {
            val n = recipe.path("nutrition")
            val energy = 4 * n.path("proteinContent").asString().toDouble() + 4 * n.path("carbohydrateContent").asString().toDouble() + 9 * n.path("fatContent").asString().toDouble()
            assertThat(energy).isBetween(n.path("calories").asString().toDouble() - 10, n.path("calories").asString().toDouble() + 10)
        }
    }
}
