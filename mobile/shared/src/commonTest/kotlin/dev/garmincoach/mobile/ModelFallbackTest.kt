package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CoachConnection
import dev.garmincoach.mobile.state.CoachStore
import dev.garmincoach.mobile.state.ModelForm
import dev.garmincoach.mobile.state.ModelList
import dev.garmincoach.mobile.state.ModelPreset
import dev.garmincoach.mobile.state.PickTarget
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0021 R39.2 and R39.5: the Reservemodel of the Taalmodel form (same list as Model, always sent, cleared by a Soort switch). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ModelFallbackTest {
    private val modelsPath = "/api/coach/connection/models"
    private val listJson = """{"models":["gemini-2.5-flash","gemini-2.5-pro","gemma-3-27b"]}"""

    private fun linked(fallback: String? = null): CoachConnection =
        ApiJson.decodeFromString(CoachConnection.serializer(), Fixtures.planConnection).copy(fallbackModel = fallback)

    private class Rig(val server: PlanServer, val form: ModelForm) {
        var opened = 0
        fun tapFallback() = form.openPicker(PickTarget.FALLBACK) { opened += 1 }
        fun tapModel() = form.openPicker(PickTarget.MODEL) { opened += 1 }
        fun putBody(): JsonObject = Json.parseToJsonElement(server.seen.single { it.method == "PUT" }.body ?: "").let { it as JsonObject }
    }

    private fun TestScope.rig(opening: CoachConnection?): Rig {
        val server = PlanServer { m, p, _, _ -> if (p == modelsPath) Answer(body = listJson) else if (m == "PUT") Answer(body = Fixtures.planConnection) else Answer(body = "{}") }
        val coach = CoachStore(this, server.api(this), language = { "nl" })
        return Rig(server, coach.newModelForm(opening, "Lokaal (Ollama)"))
    }

    @Test
    fun `a connection without a backup model sends fallbackModel null and a stored one is sent back`() = runTest {
        val none = rig(linked())
        assertEquals("", none.form.fallback.value)
        none.form.save {}
        advanceUntilIdle()
        assertEquals(JsonNull, none.putBody()["fallbackModel"], "the field is present as null, never absent")

        val kept = rig(linked("gemini-2.5-pro"))
        assertEquals("gemini-2.5-pro", kept.form.fallback.value)
        assertFalse(kept.form.dirty.value)
        kept.form.save {}
        advanceUntilIdle()
        assertEquals(JsonPrimitive("gemini-2.5-pro"), kept.putBody()["fallbackModel"])
    }

    @Test
    fun `switching Soort clears the backup and the prices together and a tap on the same Soort keeps both`() = runTest {
        val priced = ApiJson.decodeFromString(CoachConnection.serializer(), Fixtures.adr43ConnectionEstimate)
        val r = rig(priced)
        assertEquals("gemini-3.1-flash-lite", r.form.fallback.value)
        assertEquals("0,35", r.form.inPrice.value)
        r.form.choosePreset(ModelPreset.GEMINI)
        assertEquals("gemini-3.1-flash-lite", r.form.fallback.value)
        assertEquals("0,35", r.form.inPrice.value)
        r.form.choosePreset(ModelPreset.OLLAMA)
        assertEquals("", r.form.fallback.value)
        assertEquals("", r.form.inPrice.value)
        assertEquals("", r.form.outPrice.value)
        r.form.setModel("llama3")
        r.form.setKey("k")
        r.form.save {}
        advanceUntilIdle()
        assertEquals(JsonNull, r.putBody()["inputUsdPerMillion"], "the old server's price is not sent to the new Soort")
        assertEquals(JsonNull, r.putBody()["fallbackModel"])
    }

    @Test
    fun `picking the backup from the list and Geen are sent as the value and as null`() = runTest {
        val r = rig(linked())
        r.form.setKey("k")
        r.tapFallback()
        advanceUntilIdle()
        assertEquals(1, r.opened)
        assertEquals(ModelList.READY, r.form.list.value)
        r.form.pick("gemma-3-27b")
        assertEquals("gemma-3-27b", r.form.fallback.value)
        assertEquals("gemini-2.5-flash", r.form.model.value, "the pick filled the backup row, not Model")
        assertTrue(r.form.dirty.value)
        r.form.save {}
        advanceUntilIdle()
        assertEquals(JsonPrimitive("gemma-3-27b"), r.putBody()["fallbackModel"])

        val g = rig(linked("gemini-2.5-pro"))
        g.form.setKey("k")
        g.tapFallback()
        advanceUntilIdle()
        g.form.pickNone()
        assertEquals("", g.form.fallback.value)
        assertTrue(g.form.dirty.value)
        g.form.save {}
        advanceUntilIdle()
        assertEquals(JsonNull, g.putBody()["fallbackModel"])
    }

    @Test
    fun `Ander model for the backup turns only its row into free text and a blank text is none`() = runTest {
        val r = rig(linked())
        r.form.setKey("k")
        r.tapFallback()
        advanceUntilIdle()
        r.form.chooseOther("  my-own-model ")
        assertTrue(r.form.fallbackFree.value)
        assertFalse(r.form.freeText.value, "the Model row stays a picker")
        assertEquals("my-own-model", r.form.fallback.value)
        r.form.setFallback("  typed-model  ")
        r.form.save {}
        advanceUntilIdle()
        assertEquals(JsonPrimitive("typed-model"), r.putBody()["fallbackModel"], "trimmed")

        val blank = rig(linked("gemini-2.5-pro"))
        blank.form.setFallback("   ")
        blank.form.save {}
        advanceUntilIdle()
        assertEquals(JsonNull, blank.putBody()["fallbackModel"])
    }

    @Test
    fun `one list load serves both rows and a pick goes to the row that opened the list`() = runTest {
        val r = rig(linked())
        r.form.setKey("k")
        r.tapModel()
        advanceUntilIdle()
        r.form.pick("gemini-2.5-pro")
        r.tapFallback()
        advanceUntilIdle()
        assertEquals(1, r.server.count("POST $modelsPath"), "the second row reuses the loaded list")
        assertEquals(2, r.opened)
        r.form.pick("gemma-3-27b")
        assertEquals("gemini-2.5-pro", r.form.model.value)
        assertEquals("gemma-3-27b", r.form.fallback.value)
    }

    @Test
    fun `switching Soort clears the backup model and choosing the same Soort keeps it`() = runTest {
        val r = rig(linked("gemini-2.5-pro"))
        val current = r.form.preset.value
        r.form.choosePreset(current)
        assertEquals("gemini-2.5-pro", r.form.fallback.value, "the same Soort keeps it")
        r.form.choosePreset(if (current == ModelPreset.OLLAMA) ModelPreset.GEMINI else ModelPreset.OLLAMA)
        assertEquals("", r.form.fallback.value)
        r.form.setModel("llama3")
        r.form.setKey("k")
        r.form.save {}
        advanceUntilIdle()
        assertEquals(JsonNull, r.putBody()["fallbackModel"])
    }
}
