package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CoachConnection
import dev.garmincoach.mobile.api.CoachConnectionInput
import dev.garmincoach.mobile.api.CoachModelsInput
import dev.garmincoach.mobile.state.CoachStore
import dev.garmincoach.mobile.state.ModelForm
import dev.garmincoach.mobile.state.ModelList
import dev.garmincoach.mobile.state.ModelPreset
import dev.garmincoach.mobile.state.Msg
import dev.garmincoach.mobile.state.Slot
import dev.garmincoach.mobile.text.FormText
import dev.garmincoach.mobile.i18n.Lang
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0021 R48: the Perplexity preset of the Taalmodel form. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PerplexityPresetTest {
    private val secret = "S3CR3T-VALUE-9f1c"
    private val modelsPath = "/api/coach/connection/models"
    private val base = "https://api.perplexity.ai/orchestrator/v1/"
    private val listJson = """{"models":["google/gemini-3.5-flash-lite","perplexity/glm-5.3-flash","anthropic/claude-sonnet"]}"""

    private val stored: CoachConnection get() = ApiJson.decodeFromString(CoachConnection.serializer(), Fixtures.planConnection)
    private val storedPerplexity: CoachConnection
        get() = stored.copy(baseUrl = base, model = "perplexity/other", fallbackModel = "google/stored-backup", providerName = "Perplexity", apiKeySet = true)

    private class Rig(val server: PlanServer, val form: ModelForm) {
        fun put(): CoachConnectionInput = ApiJson.decodeFromString(CoachConnectionInput.serializer(), server.seen.single { it.method == "PUT" }.body ?: "")
    }

    private fun TestScope.rig(opening: CoachConnection?, failWith: Answer? = null): Rig {
        val server = PlanServer { m, p, _, _ ->
            if (failWith != null && (p == modelsPath || m == "PUT")) failWith
            else if (p == modelsPath) Answer(body = listJson) else if (m == "PUT") Answer(body = Fixtures.planConnection) else Answer(body = "{}")
        }
        val coach = CoachStore(this, server.api(this), language = { "nl" })
        return Rig(server, coach.newModelForm(opening, "Lokaal (Ollama)"))
    }

    @Test
    fun `choosing Perplexity sets address name model and backup and leaving clears the backup`() = runTest {
        val r = rig(null)
        r.form.choosePreset(ModelPreset.PERPLEXITY)
        assertEquals(base, r.form.url.value)
        assertEquals("Perplexity", r.form.name.value)
        assertEquals("google/gemini-3.5-flash-lite", r.form.model.value)
        assertEquals("perplexity/glm-5.3-flash", r.form.fallback.value)
        r.form.choosePreset(ModelPreset.OLLAMA)
        assertEquals("", r.form.fallback.value, "a backup belongs to its server")
    }

    @Test
    fun `leaving Perplexity clears the model and the backup`() = runTest {
        val r = rig(null)
        r.form.choosePreset(ModelPreset.PERPLEXITY)
        r.form.choosePreset(ModelPreset.GEMINI)
        assertEquals("", r.form.model.value)
        assertEquals("", r.form.fallback.value)
    }

    @Test
    fun `choosing the kind already shown keeps the typed model`() = runTest {
        val r = rig(null)
        r.form.choosePreset(ModelPreset.PERPLEXITY)
        r.form.setModel("perplexity/other")
        r.form.choosePreset(ModelPreset.PERPLEXITY)
        assertEquals("perplexity/other", r.form.model.value)
    }

    @Test
    fun `saving Perplexity with a key sends the preset address model backup and name`() = runTest {
        val r = rig(null)
        r.form.choosePreset(ModelPreset.PERPLEXITY)
        r.form.setKey(secret)
        r.form.save {}
        advanceUntilIdle()
        val sent = r.put()
        assertEquals("openai-compatible", sent.provider)
        assertEquals(base, sent.baseUrl)
        assertEquals("google/gemini-3.5-flash-lite", sent.model)
        assertEquals("perplexity/glm-5.3-flash", sent.fallbackModel)
        assertEquals("Perplexity", sent.providerName)
        assertEquals(secret, sent.apiKey)
    }

    @Test
    fun `saving Perplexity without any key asks for it and sends nothing`() = runTest {
        val r = rig(null)
        r.form.choosePreset(ModelPreset.PERPLEXITY)
        r.form.save {}
        advanceUntilIdle()
        val err = r.form.errorAt(Slot.KEY)
        assertNotNull(err)
        assertEquals(Msg.KEY_NEEDED, err.msg)
        assertEquals(0, r.server.seen.count { it.path != "/api/coach/connection/estimate" }, "nothing is saved or fetched (the live estimate, ADR 0043, is its own pure request)")
        assertEquals("Plak eerst je API-sleutel.", FormText.message(err, Lang.NL, false, null))
        // Another kind with no key keeps today's behaviour: the request goes out.
        val g = rig(null)
        g.form.setModel("m")
        g.form.save {}
        advanceUntilIdle()
        assertEquals(1, g.server.seen.count { it.method == "PUT" })
    }

    @Test
    fun `an address on api perplexity ai opens as Perplexity with its stored model and backup and saves without a key`() = runTest {
        assertEquals(ModelPreset.PERPLEXITY, ModelPreset.of("https://api.perplexity.ai/orchestrator/v1/"))
        assertEquals(ModelPreset.PERPLEXITY, ModelPreset.of("https://API.perplexity.ai/other"))
        assertEquals(ModelPreset.OTHER, ModelPreset.of("https://example.invalid/?x=api.perplexity.ai"))
        assertEquals(ModelPreset.OTHER, ModelPreset.of("https://api.perplexity.ai.evil.invalid/v1/"))
        val r = rig(storedPerplexity)
        assertEquals(ModelPreset.PERPLEXITY, r.form.preset.value)
        assertEquals("perplexity/other", r.form.model.value)
        assertEquals("google/stored-backup", r.form.fallback.value)
        assertFalse(r.form.dirty.value)
        assertTrue(r.form.keyKept)
        r.form.save {}
        advanceUntilIdle()
        val sent = r.put()
        assertNull(sent.apiKey, "the stored key is kept")
        assertEquals("perplexity/other", sent.model)
        assertEquals("Perplexity", sent.providerName)
    }

    @Test
    fun `Perplexity asks for the key before the list and then loads it from the Perplexity address`() = runTest {
        val r = rig(null)
        r.form.choosePreset(ModelPreset.PERPLEXITY)
        assertTrue(r.form.keyFirst)
        var opened = 0
        r.form.openPicker { opened += 1 }
        advanceUntilIdle()
        assertEquals(0, r.server.seen.count { it.path != "/api/coach/connection/estimate" }, "nothing is fetched while the key is asked first")
        r.form.setKey(secret)
        assertFalse(r.form.keyFirst)
        r.form.openPicker { opened += 1 }
        advanceUntilIdle()
        assertEquals(ModelList.READY, r.form.list.value)
        assertEquals(1, opened)
        val body = ApiJson.decodeFromString(CoachModelsInput.serializer(), r.server.seen.single { it.path == modelsPath }.body ?: "")
        assertEquals(base, body.baseUrl)
        assertEquals(secret, body.apiKey)
        r.form.pick("anthropic/claude-sonnet")
        assertEquals("anthropic/claude-sonnet", r.form.model.value)
    }

    @Test
    fun `an unreachable Perplexity on save or on the list shows on the key row never on the hidden address`() = runTest {
        for (code in listOf("COACH_UNREACHABLE", "INVALID_URL")) {
            val onSave = rig(null, Answer(502, problem(code)))
            onSave.form.choosePreset(ModelPreset.PERPLEXITY)
            onSave.form.setKey(secret)
            onSave.form.save {}
            advanceUntilIdle()
            assertEquals(Msg.COACH_UNREACHABLE_PERPLEXITY, onSave.form.errorAt(Slot.KEY)?.msg, "save $code")
            assertNull(onSave.form.errorAt(Slot.ADDRESS))
            val onList = rig(null, Answer(502, problem(code)))
            onList.form.choosePreset(ModelPreset.PERPLEXITY)
            onList.form.setKey(secret)
            onList.form.openPicker {}
            advanceUntilIdle()
            assertEquals(Msg.COACH_UNREACHABLE_PERPLEXITY, onList.form.errorAt(Slot.KEY)?.msg, "list $code")
            assertNull(onList.form.errorAt(Slot.ADDRESS))
        }
        assertEquals("Perplexity is nu niet bereikbaar. Probeer het later opnieuw.", FormText.message(dev.garmincoach.mobile.state.FormError(Slot.KEY, Msg.COACH_UNREACHABLE_PERPLEXITY), Lang.NL, false, null))
        // Other kinds keep the address row.
        val gem = rig(null, Answer(502, problem("COACH_UNREACHABLE")))
        gem.form.setKey(secret)
        gem.form.setModel("m")
        gem.form.save {}
        advanceUntilIdle()
        assertEquals(Msg.COACH_UNREACHABLE, gem.form.errorAt(Slot.ADDRESS)?.msg)
    }

    @Test
    fun `a linked Gemini key is not kept on Perplexity so switching without a key asks for it and sends nothing`() = runTest {
        val r = rig(stored.copy(apiKeySet = true))
        assertTrue(r.form.keyKept)
        r.form.choosePreset(ModelPreset.PERPLEXITY)
        assertFalse(r.form.keyKept)
        r.form.save {}
        advanceUntilIdle()
        assertEquals(Msg.KEY_NEEDED, r.form.errorAt(Slot.KEY)?.msg, "Perplexity asks to paste a key, as the web does")
        assertEquals(0, r.server.seen.count { it.path != "/api/coach/connection/estimate" })
    }

    @Test
    fun `a backslash never makes userinfo so evil example backslash at api perplexity ai is not Perplexity`() {
        assertEquals(ModelPreset.OTHER, ModelPreset.of("https://evil.example\\@api.perplexity.ai/"))
        assertEquals(ModelPreset.PERPLEXITY, ModelPreset.of("https://user@api.perplexity.ai/v1/"))
    }

    @Test
    fun `the key first hint is not shown for Perplexity though its rows stay disabled`() = runTest {
        val r = rig(null)
        assertTrue(r.form.showsKeyFirstHint, "Gemini")
        r.form.choosePreset(ModelPreset.PERPLEXITY)
        assertTrue(r.form.keyFirst)
        assertFalse(r.form.showsKeyFirstHint)
    }

    @Test
    fun `the kinds are Gemini then Perplexity then Ollama then Other`() {
        assertEquals(listOf(ModelPreset.GEMINI, ModelPreset.PERPLEXITY, ModelPreset.OLLAMA, ModelPreset.OTHER), ModelPreset.entries.toList())
        assertEquals(listOf(ModelPreset.PERPLEXITY), ModelPreset.entries.filter { !it.showsAddress }, "only Perplexity hides the Adres row")
    }
}
