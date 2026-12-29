package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CoachConnection
import dev.opencoach.mobile.api.CoachCost
import dev.opencoach.mobile.api.CoachEstimateInput
import dev.opencoach.mobile.api.CoachEstimateResponse
import dev.opencoach.mobile.api.CostBasis
import dev.opencoach.mobile.api.CostState
import dev.opencoach.mobile.api.PriceSource
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0043 section 5: every contract fixture (copied verbatim from `docs/adr/0043-fixtures`) decodes strictly, with no code falling to UNKNOWN. */
class CostDecodeTest {
    private val strict = Json { ignoreUnknownKeys = false; explicitNulls = true }

    private fun connection(json: String): CoachConnection = strict.decodeFromString(CoachConnection.serializer(), json)

    private fun CoachCost.noUnknown() {
        assertTrue(basis != CostBasis.UNKNOWN && state != CostState.UNKNOWN && priceSource != PriceSource.UNKNOWN, "an unknown code in $this")
    }

    @Test
    fun `the measured fixture of 18 days decodes with its table price`() {
        val cost = assertNotNull(connection(Fixtures.adr43ConnectionMeasured).cost).also { it.noUnknown() }
        assertEquals(CostBasis.MEASURED, cost.basis)
        assertEquals(CostState.PRICED, cost.state)
        assertEquals(0.87, cost.eurPerMonth)
        assertEquals(18, cost.days)
        assertEquals(214, cost.calls)
        assertEquals(PriceSource.TABLE, cost.priceSource)
        assertEquals(0.30, cost.inputUsdPerMillion)
        assertEquals(2.50, cost.outputUsdPerMillion)
        assertEquals("2026-12-13", cost.pricesAsOf)
        assertEquals(0.9242, cost.usdToEur)
        assertNull(connection(Fixtures.adr43ConnectionMeasured).price)
    }

    @Test
    fun `the first day fixture decodes with one day and nine calls`() {
        val cost = assertNotNull(connection(Fixtures.adr43ConnectionMeasuredFirstDay).cost).also { it.noUnknown() }
        assertEquals(CostBasis.MEASURED, cost.basis)
        assertEquals(1, cost.days)
        assertEquals(9, cost.calls)
        assertEquals(2.41, cost.eurPerMonth)
    }

    @Test
    fun `the estimate fixture decodes with the user price on the connection and in the cost`() {
        val c = connection(Fixtures.adr43ConnectionEstimate)
        assertEquals(0.35, c.price?.inputUsdPerMillion)
        assertEquals(2.80, c.price?.outputUsdPerMillion)
        val cost = assertNotNull(c.cost).also { it.noUnknown() }
        assertEquals(CostBasis.ESTIMATE, cost.basis)
        assertEquals(PriceSource.USER, cost.priceSource)
        assertNull(cost.days)
        assertNull(cost.calls)
        assertEquals(1.47, cost.eurPerMonth)
    }

    @Test
    fun `the unknown price fixture has no amount and no price`() {
        val cost = assertNotNull(connection(Fixtures.adr43ConnectionUnknownPrice).cost).also { it.noUnknown() }
        assertEquals(CostState.UNKNOWN_PRICE, cost.state)
        assertNull(cost.eurPerMonth)
        assertNull(cost.priceSource)
        assertNull(cost.inputUsdPerMillion)
    }

    @Test
    fun `the local fixture is free over ten days`() {
        val cost = assertNotNull(connection(Fixtures.adr43ConnectionLocal).cost).also { it.noUnknown() }
        assertEquals(CostState.LOCAL, cost.state)
        assertEquals(0.0, cost.eurPerMonth)
        assertEquals(10, cost.days)
        assertEquals(96, cost.calls)
        assertNull(cost.priceSource)
    }

    @Test
    fun `the unlinked fixture has neither price nor cost`() {
        val c = connection(Fixtures.adr43ConnectionUnlinked)
        assertEquals("none", c.provider)
        assertNull(c.price)
        assertNull(c.cost)
    }

    @Test
    fun `the estimate request is what the app sends and the response decodes`() {
        val req = strict.decodeFromString(CoachEstimateInput.serializer(), Fixtures.adr43EstimateRequest)
        assertEquals("gemini-3.1-flash-lite", req.model)
        assertNull(req.inputUsdPerMillion)
        assertEquals(strict.parseToJsonElement(Fixtures.adr43EstimateRequest), strict.parseToJsonElement(ApiJson.encodeToString(CoachEstimateInput.serializer(), req)), "encoded the same keys, nulls included")
        val cost = assertNotNull(strict.decodeFromString(CoachEstimateResponse.serializer(), Fixtures.adr43EstimateResponse).cost).also { it.noUnknown() }
        assertEquals(CostBasis.ESTIMATE, cost.basis)
        assertEquals(0.94, cost.eurPerMonth)
        assertEquals(PriceSource.TABLE, cost.priceSource)
    }

    @Test
    fun `a code the app does not know decodes to UNKNOWN`() {
        val c = ApiJson.decodeFromString(CoachCost.serializer(), """{"basis":"FORECAST","state":"FREE_TIER","priceSource":"CONTRACT","pricesAsOf":"2026-12-13","usdToEur":0.9242}""")
        assertEquals(CostBasis.UNKNOWN, c.basis)
        assertEquals(CostState.UNKNOWN, c.state)
        assertEquals(PriceSource.UNKNOWN, c.priceSource)
    }

    @Test
    fun `a known price rise decodes and a cost of an older server without the key has none`() {
        val rise = ApiJson.decodeFromString(CoachCost.serializer(), """{"basis":"ESTIMATE","state":"PRICED","eurPerMonth":2.67,"nextPrice":{"from":"2027-01-01","eurPerMonth":5.34}}""")
        assertEquals("2027-01-01", rise.nextPrice?.from)
        assertEquals(5.34, rise.nextPrice?.eurPerMonth)
        assertNull(ApiJson.decodeFromString(CoachCost.serializer(), """{"basis":"ESTIMATE","state":"PRICED","eurPerMonth":2.67}""").nextPrice)
    }

    @Test
    fun `the connection of the older server without price and cost still decodes`() {
        val c = ApiJson.decodeFromString(CoachConnection.serializer(), """{"provider":"openai-compatible","model":"m"}""")
        assertNull(c.price)
        assertNull(c.cost)
    }
}
