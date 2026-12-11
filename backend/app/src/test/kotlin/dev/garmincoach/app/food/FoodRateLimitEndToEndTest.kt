package dev.garmincoach.app.food

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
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
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.get
import java.time.Instant

private val off: WireMockServer by lazy { loopbackWireMock() }

private val clock = MutableClock(Instant.parse("2026-11-30T10:00:00Z"))

/**
 * ADR 0022 section 4: the server-wide buckets (product, search) refuse with 429 `FOOD_RATE_LIMIT` BEFORE Open Food Facts is
 * called, and the cache answers without using a token. Here the limits are 2 product reads and 1 search per minute.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.food.products-per-minute=2",
        "garmincoach.food.searches-per-minute=1",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class, FoodRateLimitEndToEndTest.TestBeans::class)
class FoodRateLimitEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock() = clock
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

    @BeforeEach
    fun forgetRequests() = off.resetRequests()

    private fun code(result: MvcResult): String? = JsonPath.read<String?>(result.response.contentAsString, "$.code")

    private fun product(code: String) =
        """{"status":"success","product":{"code":"$code","product_name":"P$code","nutriments":{"energy-kcal_100g":100}}}"""

    @Test
    fun `the third product read in a minute is 429 FOOD_RATE_LIMIT without a request to Open Food Facts, cached products still answer`() {
        for (c in listOf("1000000000001", "1000000000002")) off.stubFor(get(urlPathEqualTo("/api/v3/product/$c.json")).willReturn(aResponse().withBody(product(c))))
        off.stubFor(get(urlPathEqualTo("/api/v3/product/1000000000003.json")).willReturn(aResponse().withBody(product("1000000000003"))))

        assertThat(mvc.get("/api/food/products/barcode/1000000000001").andReturn().response.status).isEqualTo(200)
        assertThat(mvc.get("/api/food/products/barcode/1000000000002").andReturn().response.status).isEqualTo(200)
        val refused = mvc.get("/api/food/products/barcode/1000000000003").andReturn()

        assertThat(refused.response.status).isEqualTo(429)
        assertThat(code(refused)).isEqualTo("FOOD_RATE_LIMIT")
        assertThat(off.allServeEvents).describedAs("the refused call made no request").hasSize(2)
        assertThat(mvc.get("/api/food/products/barcode/1000000000001").andReturn().response.status).describedAs("from the cache: no token needed").isEqualTo(200)
        assertThat(off.allServeEvents).hasSize(2)

        clock.now = clock.now.plusSeconds(60)
        assertThat(mvc.get("/api/food/products/barcode/1000000000003").andReturn().response.status).isEqualTo(200)
        assertThat(off.allServeEvents).hasSize(3)
    }

    @Test
    fun `the second search in a minute is 429 FOOD_RATE_LIMIT without a request, and the product bucket does not matter`() {
        off.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withBody("""{"hits":[]}""")))
        clock.now = clock.now.plusSeconds(3600)
        off.resetRequests()

        assertThat(mvc.get("/api/food/products?q=brood").andReturn().response.status).isEqualTo(200)
        val refused = mvc.get("/api/food/products?q=melk").andReturn()

        assertThat(refused.response.status).isEqualTo(429)
        assertThat(code(refused)).isEqualTo("FOOD_RATE_LIMIT")
        assertThat(off.allServeEvents).hasSize(1)
    }
}
