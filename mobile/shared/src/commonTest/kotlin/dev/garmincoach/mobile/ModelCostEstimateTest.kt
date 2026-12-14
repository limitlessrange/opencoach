package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CoachConnection
import dev.garmincoach.mobile.api.CoachConnectionInput
import dev.garmincoach.mobile.api.CoachEstimateInput
import dev.garmincoach.mobile.api.PriceSource
import dev.garmincoach.mobile.state.CoachStore
import dev.garmincoach.mobile.state.ModelForm
import dev.garmincoach.mobile.state.ModelPreset
import dev.garmincoach.mobile.state.Msg
import dev.garmincoach.mobile.state.Slot
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0043 section 7 and C18 in the Taalmodel form: the price fields (both or neither, 0..1000, sent always) and the live estimate
 * (400 ms after the last change, the newest answer wins, quiet on failure, never the key, gone the moment its inputs change).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ModelCostEstimateTest {
    private val estimatePath = "/api/coach/connection/estimate"
    private val secret = "S3CR3T-VALUE-9f1c"
    private val linked: CoachConnection get() = ApiJson.decodeFromString(CoachConnection.serializer(), Fixtures.planConnection)
    private val withUserPrice: CoachConnection get() = ApiJson.decodeFromString(CoachConnection.serializer(), Fixtures.adr43ConnectionEstimate)

    /** The answer the server gives for a model (ADR 0043 estimate-response, the amount made recognisable by the model name length). */
    private fun costJson(eur: Double, source: String = "TABLE", input: Double = 0.25, output: Double = 1.5) =
        """{"cost":{"basis":"ESTIMATE","state":"PRICED","eurPerMonth":$eur,"days":null,"calls":null,"priceSource":"$source","inputUsdPerMillion":$input,"outputUsdPerMillion":$output,"pricesAsOf":"2026-12-13","usdToEur":0.9242}}"""

    private class Rig(val server: PlanServer, val form: ModelForm, val coach: CoachStore) {
        fun asks(): List<CoachEstimateInput> = server.seen.filter { it.path == "/api/coach/connection/estimate" }.map { ApiJson.decodeFromString(CoachEstimateInput.serializer(), it.body ?: "") }
        fun puts(): List<JsonObject> = server.seen.filter { it.method == "PUT" }.map { Json.parseToJsonElement(it.body ?: "") as JsonObject }
    }

    private fun TestScope.rig(opening: CoachConnection?, estimate: (CoachEstimateInput) -> Answer = { Answer(body = costJson(0.94)) }): Rig {
        val server = PlanServer { m, p, _, b ->
            when {
                p == estimatePath -> estimate(ApiJson.decodeFromString(CoachEstimateInput.serializer(), b ?: ""))
                m == "PUT" -> Answer(body = Fixtures.planConnection)
                else -> Answer(body = "{}")
            }
        }
        val coach = CoachStore(this, server.api(this), language = { "nl" })
        return Rig(server, coach.newModelForm(opening, "Lokaal (Ollama)"), coach)
    }

    // ---- the live estimate ----

    @Test
    fun `the estimate is asked 400 ms after the last change with address model and prices and never the key`() = runTest {
        val r = rig(null)
        r.form.setKey(secret)
        r.form.setModel("gemini-3.1-flash-lite")
        advanceTimeBy(399)
        runCurrent()
        assertEquals(0, r.asks().size, "nothing before the pause is over")
        assertNull(r.form.liveCost.value)
        advanceUntilIdle()
        val ask = r.asks().single()
        assertEquals("gemini-3.1-flash-lite", ask.model)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/", ask.baseUrl)
        assertNull(ask.inputUsdPerMillion)
        assertNull(ask.outputUsdPerMillion)
        assertFalse(r.server.seen.single { it.path == estimatePath }.body.orEmpty().contains(secret), "the key is never in the body")
        assertFalse(r.server.seen.single { it.path == estimatePath }.body.orEmpty().contains("apiKey"))
        assertEquals(0.94, r.form.liveCost.value?.eurPerMonth)
    }

    @Test
    fun `a change inside the pause restarts it and only the last state is asked`() = runTest {
        val r = rig(null)
        r.form.setModel("gemini-3.1-flash-lite")
        advanceTimeBy(300)
        r.form.setModel("gemini-3.5-flash-lite")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(0, r.asks().size, "600 ms after the first change, 300 after the last: still waiting")
        advanceUntilIdle()
        assertEquals(listOf("gemini-3.5-flash-lite"), r.asks().map { it.model })
    }

    @Test
    fun `the amount of the previous model is gone at once when Model changes and the new one comes after the pause`() = runTest {
        val r = rig(null) { ask -> Answer(body = costJson(if (ask.model == "a") 1.0 else 2.0)) }
        r.form.setModel("a")
        advanceUntilIdle()
        assertEquals(1.0, r.form.liveCost.value?.eurPerMonth)
        r.form.setModel("b")
        assertNull(r.form.liveCost.value, "gone before the new answer, not replaced after it")
        advanceUntilIdle()
        assertEquals(2.0, r.form.liveCost.value?.eurPerMonth)
    }

    @Test
    fun `the newest answer wins when an older request answers last`() = runTest {
        var slowNext = true
        val r = rig(null) { ask -> Answer(body = costJson(if (ask.model == "old") 1.0 else 2.0)) }
        r.server.latency = { path -> if (path == estimatePath && slowNext) { slowNext = false; 5_000L } else 0L }
        r.form.setModel("old")
        advanceTimeBy(500)
        runCurrent()
        assertEquals(1, r.asks().size, "the first request is in flight")
        r.form.setModel("new")
        advanceUntilIdle()
        assertEquals(listOf("old", "new"), r.asks().map { it.model })
        assertEquals(2.0, r.form.liveCost.value?.eurPerMonth, "the late answer for the old model never shows")
    }

    @Test
    fun `an answer for the form that was closed never shows and nothing is asked after it`() = runTest {
        val r = rig(null)
        r.server.latency = { path -> if (path == estimatePath) 1_000L else 0L }
        r.form.setModel("gemini-3.1-flash-lite")
        advanceTimeBy(500)
        runCurrent()
        assertEquals(1, r.asks().size)
        r.form.release()
        advanceUntilIdle()
        assertNull(r.form.liveCost.value, "the answer that arrives after release is dropped")
        val again = rig(null)
        again.form.setModel("gemini-3.1-flash-lite")
        again.form.release()
        advanceUntilIdle()
        assertEquals(0, again.asks().size, "a form closed inside the pause asks nothing")
    }

    @Test
    fun `a failed estimate and a null cost hide the lines and change nothing else`() = runTest {
        val failing = rig(null) { Answer(500, problem("BOOM")) }
        failing.form.setModel("m")
        advanceUntilIdle()
        assertNull(failing.form.liveCost.value)
        assertTrue(failing.form.errors.value.isEmpty(), "no error line for a failed estimate")
        assertTrue(failing.form.canSave.value)

        val unreachable = rig(null) { Answer(502, problem("COACH_UNREACHABLE")) }
        unreachable.form.setModel("m")
        advanceUntilIdle()
        assertTrue(unreachable.form.errors.value.isEmpty())

        val none = rig(null) { Answer(body = """{"cost":null}""") }
        none.form.setModel("m")
        advanceUntilIdle()
        assertEquals(1, none.asks().size)
        assertNull(none.form.liveCost.value)
    }

    @Test
    fun `nothing is asked without a Model or while the prices are not a valid pair`() = runTest {
        val r = rig(null)
        r.form.setModel("  ")
        advanceUntilIdle()
        assertEquals(0, r.asks().size, "no model, no estimate")
        r.form.setModel("m")
        r.form.setInPrice("0,30")
        advanceUntilIdle()
        assertEquals(0, r.asks().size, "one price only")
        r.form.setOutPrice("abc")
        advanceUntilIdle()
        assertEquals(0, r.asks().size, "not a number")
        assertNull(r.form.liveCost.value)
        r.form.setOutPrice("2,5")
        advanceUntilIdle()
        val ask = r.asks().single()
        assertEquals(0.30, ask.inputUsdPerMillion)
        assertEquals(2.5, ask.outputUsdPerMillion)
    }

    @Test
    fun `a price that stops being valid takes the amount away and Model emptied does too`() = runTest {
        val r = rig(null)
        r.form.setModel("m")
        advanceUntilIdle()
        assertNotNull(r.form.liveCost.value)
        r.form.setInPrice("1")
        assertNull(r.form.liveCost.value, "half a price: the amount of the built-in price is no answer for it")
        r.form.setInPrice("")
        advanceUntilIdle()
        assertNotNull(r.form.liveCost.value)
        r.form.setModel("")
        assertNull(r.form.liveCost.value)
    }

    @Test
    fun `typing the key or the backup does not ask again or take the amount away`() = runTest {
        val r = rig(null)
        r.form.setModel("m")
        advanceUntilIdle()
        assertEquals(1, r.asks().size)
        r.form.setKey(secret)
        r.form.setFallback("other")
        r.form.setName("x")
        assertNotNull(r.form.liveCost.value, "the amount stays")
        advanceUntilIdle()
        assertEquals(1, r.asks().size)
    }

    @Test
    fun `an address change asks again for the new address`() = runTest {
        val r = rig(null)
        r.form.setModel("m")
        advanceUntilIdle()
        r.form.setUrl("https://other.example/v1/")
        assertNull(r.form.liveCost.value)
        advanceUntilIdle()
        assertEquals(listOf("https://generativelanguage.googleapis.com/v1beta/openai/", "https://other.example/v1/"), r.asks().map { it.baseUrl })
    }

    @Test
    fun `a linked form asks for the saved model and prices on open`() = runTest {
        val r = rig(withUserPrice)
        advanceUntilIdle()
        val ask = r.asks().single()
        assertEquals("gemini-3.5-flash-lite", ask.model)
        assertEquals(0.35, ask.inputUsdPerMillion)
        assertEquals(2.8, ask.outputUsdPerMillion)
    }

    // ---- the price fields ----

    @Test
    fun `the fields are prefilled from the saved price with the language separator and an untouched price is sent back unchanged`() = runTest {
        val r = rig(withUserPrice)
        assertEquals("0,35", r.form.inPrice.value)
        assertEquals("2,8", r.form.outPrice.value)
        assertFalse(r.form.dirty.value)
        r.form.save {}
        advanceUntilIdle()
        val put = r.puts().single()
        assertEquals(JsonPrimitive(0.35), put["inputUsdPerMillion"])
        assertEquals(JsonPrimitive(2.8), put["outputUsdPerMillion"])
    }

    @Test
    fun `empty fields are sent as null and typed ones as numbers with a comma or a point`() = runTest {
        val none = rig(linked)
        none.form.save {}
        advanceUntilIdle()
        assertEquals(JsonNull, none.puts().single()["inputUsdPerMillion"], "present as null, never absent: an absent pair would keep the stored one")
        assertEquals(JsonNull, none.puts().single()["outputUsdPerMillion"])

        val typed = rig(linked)
        typed.form.setInPrice("0,3")
        typed.form.setOutPrice("2.5")
        assertTrue(typed.form.dirty.value)
        typed.form.save {}
        advanceUntilIdle()
        val sent = ApiJson.decodeFromString(CoachConnectionInput.serializer(), typed.server.seen.single { it.method == "PUT" }.body ?: "")
        assertEquals(0.3, sent.inputUsdPerMillion)
        assertEquals(2.5, sent.outputUsdPerMillion)
    }

    @Test
    fun `one empty price and an out of range price are refused on the price row and nothing is sent`() = runTest {
        val one = rig(linked)
        one.form.setInPrice("0,30")
        one.form.save {}
        advanceUntilIdle()
        assertEquals(Msg.PRICE_BOTH, one.form.errorAt(Slot.PRICE)?.msg)
        assertEquals(0, one.puts().size)
        one.form.setOutPrice("2")
        assertNull(one.form.errorAt(Slot.PRICE), "editing a price field clears its error")

        for (bad in listOf("1001", "-1", "0,12345", "abc")) {
            val r = rig(linked)
            r.form.setInPrice(bad)
            r.form.setOutPrice("1")
            r.form.save {}
            advanceUntilIdle()
            assertEquals(Msg.PRICE_INVALID, r.form.errorAt(Slot.PRICE)?.msg, "input $bad")
            assertEquals(0, r.puts().size, "input $bad")
        }
    }

    @Test
    fun `an unexpected 400 on save is the generic save error and the form stays`() = runTest {
        val server = PlanServer { m, _, _, _ -> if (m == "PUT") Answer(400, problem("INVALID_FORMAT")) else Answer(body = "{}") }
        val form = CoachStore(this, server.api(this), language = { "nl" }).newModelForm(null, "Lokaal (Ollama)")
        form.setModel("m")
        form.setInPrice("0,3")
        form.setOutPrice("2")
        var done = 0
        form.save { done += 1 }
        advanceUntilIdle()
        assertEquals(0, done)
        assertEquals(Msg.NOT_SAVED, form.errors.value.single().msg)
        assertNull(form.errorAt(Slot.PRICE), "no price sentence for a 400 the client did not predict")
        assertEquals(1, server.seen.count { it.method == "PUT" }, "the request did go out")
    }

    @Test
    fun `switching Soort clears both price fields and the estimate and a tap on the same Soort keeps them`() = runTest {
        val r = rig(null)
        r.form.setModel("m")
        r.form.setInPrice("0,3")
        r.form.setOutPrice("2")
        advanceUntilIdle()
        r.form.choosePreset(ModelPreset.GEMINI)
        assertEquals("0,3", r.form.inPrice.value, "the Soort already shown: nothing is cleared")
        r.form.choosePreset(ModelPreset.OLLAMA)
        assertEquals("", r.form.inPrice.value)
        assertEquals("", r.form.outPrice.value)
        assertNull(r.form.liveCost.value)
    }

    @Test
    fun `changing Model keeps what is typed in the price fields`() = runTest {
        val r = rig(linked)
        r.form.setInPrice("0,3")
        r.form.setOutPrice("2")
        r.form.setModel("another-model")
        assertEquals("0,3", r.form.inPrice.value)
        r.form.save {}
        advanceUntilIdle()
        assertEquals(JsonPrimitive(0.3), r.puts().single()["inputUsdPerMillion"], "the PUT carries the price for the new model")
    }

    @Test
    fun `the live estimate of a user price names the user as its source`() = runTest {
        val r = rig(null) { ask -> Answer(body = costJson(1.47, "USER", ask.inputUsdPerMillion ?: 0.0, ask.outputUsdPerMillion ?: 0.0)) }
        r.form.setModel("m")
        r.form.setInPrice("0,35")
        r.form.setOutPrice("2,8")
        advanceUntilIdle()
        assertEquals(PriceSource.USER, r.form.liveCost.value?.priceSource)
        assertEquals(0.35, r.asks().single().inputUsdPerMillion)
    }
}
