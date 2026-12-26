package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CoachConnection
import dev.opencoach.mobile.api.CoachModelsInput
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.ModelForm
import dev.opencoach.mobile.state.ModelList
import dev.opencoach.mobile.state.ModelPreset
import dev.opencoach.mobile.state.Msg
import dev.opencoach.mobile.state.Slot
import dev.opencoach.mobile.text.FormText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0021 R34/R35: the model picker of the Taalmodel form. `POST /api/coach/connection/models` is answered by a fake server. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ModelPickerTest {
    private val secret = "S3CR3T-VALUE-9f1c"
    private val modelsPath = "/api/coach/connection/models"
    private val listJson = """{"models":["gemini-2.5-flash","gemini-2.5-pro","gemma-3-27b"]}"""

    private val linked: CoachConnection get() = ApiJson.decodeFromString(CoachConnection.serializer(), Fixtures.planConnection)

    private class Rig(val server: PlanServer, val form: ModelForm, val coach: CoachStore) {
        var opened = 0
        fun tap() = form.openPicker { opened += 1 }
    }

    private fun TestScope.rig(opening: CoachConnection?, answer: (String, String) -> Answer): Rig {
        val server = PlanServer { m, p, _, _ -> answer(m, p) }
        val api = server.api(this)
        val coach = CoachStore(this, api, language = { "nl" })
        return Rig(server, coach.newModelForm(opening, "Lokaal (Ollama)"), coach)
    }

    private fun ok() = { _: String, _: String -> Answer(body = listJson) }
    private fun failing(status: Int, code: String) = { _: String, _: String -> Answer(status, problem(code)) }

    private fun sent(server: PlanServer) = ApiJson.decodeFromString(CoachModelsInput.serializer(), server.seen.single { it.path == modelsPath }.body ?: "")

    @Test
    fun `tapping Model loads in place with what is typed and opens the list only on a 200 with ids`() = runTest {
        val r = rig(null, ok())
        r.form.setKey(secret)
        r.tap()
        assertEquals(ModelList.LOADING, r.form.list.value)
        assertEquals(0, r.opened, "nothing opens while loading")
        r.tap()
        advanceUntilIdle()
        assertEquals(1, r.server.count("POST $modelsPath"), "a tap while loading is ignored")
        assertEquals(ModelList.READY, r.form.list.value)
        assertEquals(1, r.opened)
        assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemma-3-27b"), r.form.models.value)
        val call = r.server.seen.single { it.path == modelsPath }
        assertEquals("POST", call.method)
        assertEquals("app://garmincoach", call.origin)
        val body = sent(r.server)
        assertEquals("openai-compatible", body.provider)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/", body.baseUrl)
        assertEquals(secret, body.apiKey)
        assertEquals(secret, r.form.key.value, "the key stays in the form for the PUT")
    }

    @Test
    fun `a model picked from the list is the one the live estimate asks for and the backup pick is not`() = runTest {
        val estimate = "/api/coach/connection/estimate"
        val cost = """{"cost":{"basis":"ESTIMATE","state":"PRICED","eurPerMonth":0.94,"days":null,"calls":null,"priceSource":"TABLE","inputUsdPerMillion":0.25,"outputUsdPerMillion":1.5,"pricesAsOf":"2026-12-13","usdToEur":0.9242}}"""
        val r = rig(linked) { _, p -> if (p == estimate) Answer(body = cost) else Answer(body = listJson) }
        r.form.setKey(secret)
        advanceUntilIdle()
        assertEquals(listOf("gemini-2.5-flash"), r.server.seen.filter { it.path == estimate }.map { Json.parseToJsonElement(it.body ?: "").jsonObject["model"]?.jsonPrimitive?.content })
        r.form.openPicker(dev.opencoach.mobile.state.PickTarget.MODEL) {}
        advanceUntilIdle()
        r.form.pick("gemma-3-27b")
        assertNull(r.form.liveCost.value, "the old model's amount is gone when another is picked")
        advanceUntilIdle()
        assertEquals("gemma-3-27b", r.server.seen.last { it.path == estimate }.body?.let { Json.parseToJsonElement(it).jsonObject["model"]?.jsonPrimitive?.content })
        assertEquals(0.94, r.form.liveCost.value?.eurPerMonth)
        val asked = r.server.seen.count { it.path == estimate }
        r.form.openPicker(dev.opencoach.mobile.state.PickTarget.FALLBACK) {}
        advanceUntilIdle()
        r.form.pick("gemini-2.5-pro")
        advanceUntilIdle()
        assertEquals(asked, r.server.seen.count { it.path == estimate }, "the backup is not what the estimate prices")
        assertNotNull(r.form.liveCost.value)
    }

    @Test
    fun `a second tap opens the loaded list and an edit of Adres key or Soort drops it`() = runTest {
        val r = rig(null, ok())
        r.form.setKey(secret)
        r.tap()
        advanceUntilIdle()
        r.tap()
        advanceUntilIdle()
        assertEquals(1, r.server.count("POST $modelsPath"))
        assertEquals(2, r.opened)
        r.form.setKey(secret + "x")
        assertEquals(ModelList.IDLE, r.form.list.value)
        assertTrue(r.form.models.value.isEmpty())
        r.tap()
        advanceUntilIdle()
        assertEquals(2, r.server.count("POST $modelsPath"))
        r.form.setUrl("https://other.invalid/v1/")
        assertEquals(ModelList.IDLE, r.form.list.value)
        r.form.setKey(secret)
        r.tap()
        advanceUntilIdle()
        assertEquals(ModelList.READY, r.form.list.value)
        r.form.choosePreset(ModelPreset.OLLAMA)
        assertEquals(ModelList.IDLE, r.form.list.value)
        assertTrue(r.form.models.value.isEmpty())
    }

    @Test
    fun `picking a model sets the value keeps the form dirty and does not save`() = runTest {
        val r = rig(linked, ok())
        assertFalse(r.form.dirty.value)
        r.tap()
        advanceUntilIdle()
        r.form.pick("gemini-2.5-pro")
        assertEquals("gemini-2.5-pro", r.form.model.value)
        assertTrue(r.form.dirty.value)
        assertFalse(r.form.freeText.value)
        assertEquals(0, r.server.seen.count { it.method == "PUT" })
    }

    @Test
    fun `the search filters the list case-insensitively`() = runTest {
        val r = rig(null, ok())
        r.form.setKey(secret)
        r.tap()
        advanceUntilIdle()
        assertEquals(3, r.form.visibleModels("").size)
        assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-pro"), r.form.visibleModels("  GEMINI "))
        assertEquals(listOf("gemma-3-27b"), r.form.visibleModels("27B"))
        assertTrue(r.form.visibleModels("zzz").isEmpty())
    }

    @Test
    fun `Ander model replaces the picker with the text box prefilled with the search text`() = runTest {
        val r = rig(linked, ok())
        assertFalse(r.form.freeText.value)
        r.form.chooseOther()
        assertTrue(r.form.freeText.value)
        assertTrue(r.form.focusFree)
        assertEquals("gemini-2.5-flash", r.form.model.value, "no search text keeps the current value")
        r.form.chooseOther("  mijn-model ")
        assertEquals("mijn-model", r.form.model.value)
        r.form.setUrl("https://other.invalid/v1/")
        assertFalse(r.form.freeText.value, "editing Adres brings the picker back")
    }

    @Test
    fun `each load error goes under its field and the text box replaces the picker`() = runTest {
        for ((status, code, slot, msg) in listOf(
            listOf(400, "INVALID_URL", Slot.ADDRESS, Msg.INVALID_URL_MODEL),
            listOf(400, "INVALID_FORMAT", Slot.KEY, Msg.NOT_SAVED),
            listOf(422, "COACH_KEY_REJECTED", Slot.KEY, Msg.COACH_KEY_REJECTED),
            listOf(502, "COACH_UNREACHABLE", Slot.ADDRESS, Msg.COACH_UNREACHABLE),
            listOf(503, "SECRETS_KEY_MISSING", Slot.TOP, Msg.SECRETS_MISSING),
        )) {
            val r = rig(null, failing(status as Int, code as String))
            r.form.setKey(secret)
            r.tap()
            advanceUntilIdle()
            assertEquals(ModelList.FAILED, r.form.list.value, code)
            assertEquals(0, r.opened, "a failure never opens the list: $code")
            val e = r.form.errorAt(slot as Slot)
            assertNotNull(e, code)
            assertEquals(msg as Msg, e.msg, code)
            assertTrue(r.form.noModels.value, code)
            assertTrue(r.form.freeText.value, code)
            assertEquals(secret, r.form.key.value, "the key stays for the PUT after $code")
        }
    }

    @Test
    fun `a network failure or a 5xx shows the generic line and not no models`() = runTest {
        for (status in listOf(500, 404)) {
            val r = rig(null, failing(status, "BOOM"))
            r.form.setKey(secret)
            r.tap()
            advanceUntilIdle()
            assertEquals(Msg.SOMETHING_WRONG, r.form.errorAt(Slot.TOP)?.msg)
            assertFalse(r.form.noModels.value)
            assertTrue(r.form.freeText.value)
        }
    }

    @Test
    fun `INVALID_FORMAT asks for the key again only when a stored key was left out of the request`() = runTest {
        val r = rig(linked, failing(400, "INVALID_FORMAT"))
        r.form.setUrl("https://other.invalid/v1/")
        r.form.setKey(secret)
        r.form.setKey("")
        r.tap()
        advanceUntilIdle()
        assertEquals(Msg.KEY_REQUIRED, r.form.errorAt(Slot.KEY)?.msg)
    }

    @Test
    fun `an ENV managed answer reads the connection again and leaves the form`() = runTest {
        val r = rig(null) { _, p -> if (p == modelsPath) Answer(409, problem("ENV_MANAGED")) else Answer(body = Fixtures.planConnection) }
        r.form.setKey(secret)
        r.tap()
        advanceUntilIdle()
        assertEquals(1, r.server.count("GET /api/coach/connection"))
        assertTrue(r.form.leave.value)
        assertEquals(0, r.opened)
    }

    @Test
    fun `an empty list says no models and offers the text box`() = runTest {
        val r = rig(null) { _, _ -> Answer(body = """{"models":[]}""") }
        r.form.setKey(secret)
        r.tap()
        advanceUntilIdle()
        assertTrue(r.form.noModels.value)
        assertTrue(r.form.freeText.value)
        assertEquals(0, r.opened)
    }

    @Test
    fun `only Gemini with no key and no stored key says key first and sends nothing`() = runTest {
        val gemini = rig(null, ok())
        assertTrue(gemini.form.keyFirst)
        gemini.tap()
        advanceUntilIdle()
        assertEquals(0, gemini.server.seen.size)
        val other = rig(null, ok())
        other.form.choosePreset(ModelPreset.OTHER)
        other.form.setUrl("https://models.example.invalid/v1/")
        assertFalse(other.form.keyFirst, "Anders may be a keyless server (R35)")
        other.tap()
        advanceUntilIdle()
        assertNull(sent(other.server).apiKey)
        assertEquals(1, other.opened)
        gemini.form.setKey(secret)
        assertFalse(gemini.form.keyFirst)
    }

    @Test
    fun `Ollama needs no key and sends null`() = runTest {
        val r = rig(null, ok())
        r.form.choosePreset(ModelPreset.OLLAMA)
        assertFalse(r.form.keyFirst)
        r.tap()
        advanceUntilIdle()
        val body = sent(r.server)
        assertEquals("http://localhost:11434/v1/", body.baseUrl)
        assertNull(body.apiKey)
        assertTrue(r.server.seen.single { it.path == modelsPath }.body.orEmpty().contains(""""apiKey":null"""))
    }

    @Test
    fun `a stored key on the same server is not key first and goes as null while a new address needs a key`() = runTest {
        val r = rig(linked, ok())
        assertFalse(r.form.keyFirst)
        r.tap()
        advanceUntilIdle()
        assertNull(sent(r.server).apiKey)
        assertEquals("https://example.invalid/v1beta/openai/", sent(r.server).baseUrl)
        r.form.choosePreset(ModelPreset.GEMINI)
        assertTrue(r.form.keyFirst, "the stored key does not follow a new address (R29.3)")
    }

    @Test
    fun `an empty Adres answers on the tap and sends nothing`() = runTest {
        val r = rig(null, ok())
        r.form.choosePreset(ModelPreset.OLLAMA)
        r.form.setUrl("")
        r.tap()
        val error = r.form.errorAt(Slot.ADDRESS)
        assertEquals(Msg.MODEL_URL_REQUIRED, error?.msg)
        assertEquals("Vul het adres van de server in.", error?.let { FormText.message(it, Lang.NL) })
        advanceUntilIdle()
        assertEquals(0, r.server.seen.size)
    }

    @Test
    fun `releasing the form drops the key and ends its scope while the store scope lives on`() = runTest {
        val r = rig(null) { _, _ -> Answer(body = listJson) }
        r.form.setKey(secret)
        r.tap()
        r.coach.releaseModelForm()
        advanceUntilIdle()
        assertEquals("", r.form.key.value)
        assertNull(r.coach.modelForm.value)
        assertEquals(0, r.opened, "a released form's load is cancelled")
        r.coach.reload()
        advanceUntilIdle()
        assertTrue(r.server.count("GET /api/setup") >= 1, "the store still works")
    }
}
