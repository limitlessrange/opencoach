package dev.opencoach.app.food

import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.app.support.MutableClock
import dev.opencoach.core.food.FoodSourceException
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.stub.StubServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.time.Instant
import java.time.ZoneOffset

/**
 * The stand-in of ADR 0022 section 9 and the real adapter agree: the stack that docker compose `stub` wires (`/off` and
 * `/off-search` as the two base URLs) is read by [OpenFoodFactsClient] with no special case.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpenFoodFactsAgainstStubTest {
    private val clock = MutableClock(Instant.parse("2026-11-30T10:00:00Z"))
    private val stub = StubServer(7L, ZoneOffset.UTC, clock, "127.0.0.1", 0).start()
    private val base = "http://127.0.0.1:${stub.port}"
    private val client = OpenFoodFactsClient(
        OutboundHttp(), JsonMapper.builder().build(), URI.create("$base/off"), URI.create("$base/off-search"),
        "OpenCoach/test (self-hosted)", TokenBucket(100, clock), TokenBucket(100, clock),
    )

    @AfterAll
    fun stop() = stub.close()

    @Test
    fun `a barcode of the stub is read with name, brand, per100 and serving, a liquid is ml, a product without calories has null kcal`() {
        val bread = client.product("8710000000011")
        assertThat(bread.name).isEqualTo("Volkoren brood")
        assertThat(bread.brand).isEqualTo("Bakkerij Stub")
        assertThat(bread.per100.kcal).isEqualTo(247.0)
        assertThat(bread.servingG).isEqualTo(35.0)
        assertThat(bread.unit).isEqualTo(FoodUnit.GRAM)
        assertThat(client.product("8710000000028").unit).isEqualTo(FoodUnit.MILLILITRE)
        assertThat(client.product("8710000000073").per100.kcal).isNull()
    }

    @Test
    fun `an unknown barcode of the stub is a not-found`() {
        assertThatThrownBy { client.product("9999999999999") }.isInstanceOf(FoodSourceException::class.java)
            .extracting { (it as FoodSourceException).kind }.isEqualTo(FoodSourceException.Kind.NOT_FOUND)
    }

    @Test
    fun `a search of the stub finds products with their per100`() {
        val found = client.search("brood")

        assertThat(found.map { it.code }).containsExactly("8710000000011")
        assertThat(found.single().per100.proteinG).isEqualTo(10.0)
        assertThat(found.single().brand).isEqualTo("Bakkerij Stub")
        assertThat(client.search("zuivel").map { it.name }).containsExactly("Halfvolle melk", "Griekse yoghurt")
    }
}
