package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CoachConnection
import dev.opencoach.mobile.api.CoachConnectionInput
import dev.opencoach.mobile.api.GarminKeyInput
import dev.opencoach.mobile.api.IntegrationsResponse
import dev.opencoach.mobile.api.UserRole
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.NlForms
import dev.opencoach.mobile.i18n.EnForms
import dev.opencoach.mobile.state.AdminNote
import dev.opencoach.mobile.state.AdminStore
import dev.opencoach.mobile.state.BaseForm
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.FeedForm
import dev.opencoach.mobile.state.FormError
import dev.opencoach.mobile.state.FormOutcome
import dev.opencoach.mobile.state.FormRegistry
import dev.opencoach.mobile.state.GarminKeyForm
import dev.opencoach.mobile.state.GarminStore
import dev.opencoach.mobile.state.KeyNotice
import dev.opencoach.mobile.state.MealieForm
import dev.opencoach.mobile.state.MealieServerForm
import dev.opencoach.mobile.state.ModelForm
import dev.opencoach.mobile.state.ModelPreset
import dev.opencoach.mobile.state.Msg
import dev.opencoach.mobile.state.PasswordForm
import dev.opencoach.mobile.state.SaveForm
import dev.opencoach.mobile.state.Slot
import dev.opencoach.mobile.state.UserAddForm
import dev.opencoach.mobile.state.UserResetForm
import dev.opencoach.mobile.state.sameOrigin
import dev.opencoach.mobile.text.FormText
import dev.opencoach.mobile.text.SettingsView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0021 R32: every settings form (week-coach.md section 16). The fake server records each request with its body. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SettingsFormsTest {
    private val secret = "S3CR3T-VALUE-9f1c"

    private fun fail(status: Int, code: String) = Answer(status, problem(code))
    private fun TestScope.setup(handler: (String, String, String?) -> Answer): Triple<PlanServer, dev.opencoach.mobile.api.OpenCoachApi, CoachStore> {
        val server = PlanServer { m, p, _, b -> handler(m, p, b) }
        val api = server.api(this)
        return Triple(server, api, CoachStore(this, api, language = { "nl" }))
    }

    private var done = 0
    private val onDone = { done += 1 }

    private fun FormError?.at(slot: Slot, msg: Msg) {
        assertNotNull(this, "an error at $slot")
        assertEquals(slot, this.slot)
        assertEquals(msg, this.msg)
    }

    private fun SaveForm.saveAndWait(scope: TestScope) {
        save(onDone)
        scope.advanceUntilIdle()
    }

    // ---- Garmin key ----

    private fun TestScope.garmin(answer: (String, String, String?) -> Answer): Triple<PlanServer, GarminKeyForm, GarminStore> {
        val (server, api, _) = setup(answer)
        val store = GarminStore(this, api)
        return Triple(server, GarminKeyForm(this, api, store), store)
    }

    @Test
    fun `the Garmin key is saved with the app origin and the expiry date and then cleared`() = runTest {
        val (server, form, store) = garmin { m, p, _ -> if (m == "PUT" && p == "/api/garmin/key") Answer(body = Fixtures.garminConnection) else fail(404, "X") }
        form.setKey(secret)
        form.setExpiresOn("2027-02-12")
        form.saveAndWait(this)
        val put = server.seen.single { it.method == "PUT" }
        assertEquals("""{"apiKey":"$secret","expiresOn":"2027-02-12"}""", put.body)
        assertEquals(dev.opencoach.mobile.api.APP_ORIGIN, put.origin)
        assertEquals(1, done)
        assertEquals("", form.key.value, "the key is cleared after a success")
        assertEquals(KeyNotice.SAVED, store.notice.value)
    }

    @Test
    fun `no expiry date means the field is left out of the body`() = runTest {
        val (server, form, _) = garmin { _, _, _ -> Answer(body = Fixtures.garminConnection) }
        form.setKey(secret)
        form.saveAndWait(this)
        assertEquals("""{"apiKey":"$secret"}""", server.seen.single().body)
    }

    @Test
    fun `Garmin key errors go under the key field and the key is cleared after the failure`() = runTest {
        for ((status, code, msg) in listOf(Triple(400, "INVALID_FORMAT", Msg.GARMIN_INVALID_FORMAT), Triple(422, "KEY_REJECTED", Msg.GARMIN_KEY_REJECTED), Triple(502, "GARMIN_UNREACHABLE", Msg.GARMIN_UNREACHABLE))) {
            done = 0
            val (_, form, _) = garmin { _, _, _ -> fail(status, code) }
            form.setKey(secret)
            form.saveAndWait(this)
            form.errorAt(Slot.KEY).at(Slot.KEY, msg)
            assertEquals("", form.key.value, "cleared after $code")
            assertEquals(0, done, "the form stays open on $code")
            assertFalse(form.saving.value)
        }
    }

    @Test
    fun `an ENV managed key on save pops the form and reads the connection again`() = runTest {
        val (server, form, _) = garmin { m, _, _ -> if (m == "PUT") fail(409, "MANAGED_BY_ENVIRONMENT") else Answer(body = Fixtures.garminConnection) }
        form.setKey(secret)
        form.saveAndWait(this)
        assertEquals(1, done)
        assertEquals(1, server.count("GET /api/garmin/connection"))
        assertEquals("", form.key.value)
        assertFalse(form.accepted, "a LEAVE saved nothing: the first-run flow starts no sync for it")
    }

    @Test
    fun `an accepted Garmin key is reported as accepted`() = runTest {
        val (_, form, _) = garmin { _, _, _ -> Answer(body = Fixtures.garminConnection) }
        form.setKey(secret)
        form.saveAndWait(this)
        assertTrue(form.accepted)
    }

    @Test
    fun `a Garmin save that gets no answer or a server error says so at the top`() = runTest {
        val (_, a, _) = garmin { _, _, _ -> Answer(502, "{}") }
        a.setKey(secret)
        a.saveAndWait(this)
        a.errorAt(Slot.TOP).at(Slot.TOP, Msg.BACKEND_UNREACHABLE)
        val (_, b, _) = garmin { _, _, _ -> fail(500, "BOOM") }
        b.setKey(secret)
        b.saveAndWait(this)
        b.errorAt(Slot.TOP).at(Slot.TOP, Msg.SOMETHING_WRONG)
        assertEquals("", b.key.value)
    }

    @Test
    fun `Opslaan of the Garmin key is disabled while the key is empty and a second tap while saving sends nothing`() = runTest {
        val (server, form, _) = garmin { _, _, _ -> Answer(body = Fixtures.garminConnection) }
        assertFalse(form.canSave.value)
        form.save(onDone)
        advanceUntilIdle()
        assertEquals(0, server.seen.size, "an empty key is never sent")
        form.setKey(secret)
        assertTrue(form.canSave.value)
        form.save(onDone)
        form.save(onDone)
        advanceUntilIdle()
        assertEquals(1, server.count("PUT /api/garmin/key"), "one PUT for two taps")
        assertEquals(1, done)
    }

    @Test
    fun `a typed Garmin key makes the form dirty and the dirty flag is a Boolean`() = runTest {
        val (_, form, _) = garmin { _, _, _ -> Answer() }
        assertFalse(form.dirty.value)
        form.setKey("a")
        assertTrue(form.dirty.value)
        form.setKey("")
        assertFalse(form.dirty.value)
    }

    /** ADR 0050 A6: a tap on a notification waits for the save and then looks at the form; a saved form holds nothing to throw away. */
    @Test
    fun `a saved form is clean before saving ends and a refused one stays dirty`() = runTest {
        class Plain(private val outcome: FormOutcome) : BaseForm(this) {
            init { publish(canSave = true, dirty = true) }
            override suspend fun attempt() = outcome
            // A real form publishes again here: a cleared secret, but the other fields still differ from how they opened.
            override fun clearSecrets() = publish(canSave = true, dirty = true)
        }
        for ((outcome, dirtyAfter) in listOf(FormOutcome.SAVED to false, FormOutcome.LEAVE to false, FormOutcome.STAY to true)) {
            val form = Plain(outcome)
            val whenSavingEnded = mutableListOf<Boolean>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                form.saving.drop(1).collect { if (!it) whenSavingEnded += form.dirty.value }
            }
            form.save {}
            assertTrue(form.saving.value && form.dirty.value, "$outcome: still unsaved while saving")
            advanceUntilIdle()
            assertEquals(listOf(dirtyAfter), whenSavingEnded, "$outcome")
        }
    }

    @Test
    fun `a secret never appears in a request body toString or an error of the form`() = runTest {
        assertEquals("GarminKeyInput(apiKey=***, expiresOn=null)", GarminKeyInput(secret).toString())
        assertFalse(dev.opencoach.mobile.api.FeedInput("Werk", secret).toString().contains(secret))
        assertFalse(dev.opencoach.mobile.api.MealieInput(null, secret).toString().contains(secret))
        assertFalse(dev.opencoach.mobile.api.PasswordInput(secret, secret).toString().contains(secret))
        assertFalse(CoachConnectionInput("openai-compatible", apiKey = secret).toString().contains(secret))
        assertFalse(dev.opencoach.mobile.api.UserCreateInput("kim", secret, UserRole.USER).toString().contains(secret))
        val (_, form, _) = garmin { _, _, _ -> fail(422, "KEY_REJECTED") }
        form.setKey(secret)
        form.saveAndWait(this)
        assertFalse(form.errors.value.toString().contains(secret))
    }

    @Test
    fun `removing the Garmin key reads the state again and an ENV key is not an error`() = runTest {
        var status = 204
        val (server, api, _) = setup { m, _, _ -> if (m == "DELETE") (if (status == 204) Answer(204, "") else fail(status, "MANAGED_BY_ENVIRONMENT")) else Answer(body = Fixtures.garminConnection) }
        val store = GarminStore(this, api)
        store.remove()
        advanceUntilIdle()
        assertEquals(KeyNotice.REMOVED, store.notice.value)
        assertEquals(1, server.count("GET /api/garmin/connection"))
        status = 409
        store.remove()
        advanceUntilIdle()
        assertNull(store.notice.value)
        assertEquals(2, server.count("GET /api/garmin/connection"))
    }

    // ---- Calendar feed ----

    private fun TestScope.feed(answer: (String, String, String?) -> Answer): Triple<PlanServer, FeedForm, CoachStore> {
        val (server, api, coach) = setup(answer)
        return Triple(server, FeedForm(this, api, coach), coach)
    }

    @Test
    fun `a feed needs a name and a link and is posted trimmed then the link is cleared`() = runTest {
        val (server, form, _) = feed { m, _, _ -> if (m == "POST") Answer(201, """{"id":9,"label":"Werk","status":"PENDING"}""") else Answer(body = Fixtures.planIntegrations) }
        assertFalse(form.canSave.value)
        form.setName("  Werk ")
        assertFalse(form.canSave.value)
        form.setLink(" https://example.invalid/x.ics ")
        assertTrue(form.canSave.value)
        form.saveAndWait(this)
        assertEquals("""{"label":"Werk","url":"https://example.invalid/x.ics"}""", server.seen.single { it.method == "POST" }.body)
        assertEquals(1, done)
        assertEquals("", form.link.value)
        assertTrue(server.count("GET /api/integrations") >= 1, "Koppelingen is read again")
    }

    @Test
    fun `a bad feed link goes under Link and a 500 goes to the top and the link is cleared`() = runTest {
        val (_, a, _) = feed { _, _, _ -> fail(400, "INVALID_URL") }
        a.setName("Werk"); a.setLink(secret)
        a.saveAndWait(this)
        a.errorAt(Slot.LINK).at(Slot.LINK, Msg.INVALID_URL_FEED)
        assertEquals("", a.link.value)
        val (_, b, _) = feed { _, _, _ -> fail(500, "BOOM") }
        b.setName("Werk"); b.setLink(secret)
        b.saveAndWait(this)
        b.errorAt(Slot.TOP).at(Slot.TOP, Msg.NOT_SAVED)
        assertEquals("", b.link.value)
        assertEquals(0, done)
    }

    @Test
    fun `too many feeds and a missing secrets key pop the form and read Koppelingen again`() = runTest {
        val (_, a, coach) = feed { m, _, _ -> if (m == "POST") fail(409, "TOO_MANY_FEEDS") else Answer(body = Fixtures.planIntegrations) }
        a.setName("Werk"); a.setLink(secret)
        a.saveAndWait(this)
        assertEquals(1, done)
        assertTrue(coach.feedMax.value)
        val (server, b, _) = feed { m, _, _ -> if (m == "POST") fail(503, "SECRETS_KEY_MISSING") else Answer(body = Fixtures.planIntegrations) }
        b.setName("Werk"); b.setLink(secret)
        b.saveAndWait(this)
        assertEquals(2, done)
        assertTrue(server.count("GET /api/integrations") >= 1)
    }

    // ---- Mealie ----

    private fun TestScope.mealie(opening: String?, answer: (String, String, String?) -> Answer): Triple<PlanServer, MealieForm, CoachStore> {
        val (server, api, coach) = setup(answer)
        return Triple(server, MealieForm(this, api, coach, opening), coach)
    }

    @Test
    fun `Mealie sends no address when the field is empty and keeps the prefilled one otherwise`() = runTest {
        val (s1, a, _) = mealie(null) { _, _, _ -> Answer(body = """{"configured":true}""") }
        a.setToken(secret)
        a.saveAndWait(this)
        assertEquals("""{"baseUrl":null,"token":"$secret"}""", s1.seen.single { it.method == "PUT" }.body)
        assertEquals("", a.token.value)
        val (s2, b, _) = mealie("http://mealie:9000") { _, _, _ -> Answer(body = """{"configured":true}""") }
        assertFalse(b.dirty.value, "a prefilled address alone is not an edit")
        b.setToken(secret)
        b.saveAndWait(this)
        assertEquals("""{"baseUrl":"http://mealie:9000","token":"$secret"}""", s2.seen.single { it.method == "PUT" }.body)
    }

    @Test
    fun `Mealie errors go to the field they concern and the token is cleared`() = runTest {
        for ((status, code, slot, msg) in listOf(
            listOf(400, "INVALID_URL", Slot.ADDRESS, Msg.INVALID_URL_MEALIE),
            listOf(502, "MEALIE_UNREACHABLE", Slot.ADDRESS, Msg.MEALIE_UNREACHABLE),
            listOf(422, "MEALIE_TOKEN_REJECTED", Slot.TOKEN, Msg.MEALIE_TOKEN_REJECTED),
            listOf(500, "BOOM", Slot.TOP, Msg.NOT_SAVED),
        )) {
            val (_, form, _) = mealie("http://mealie:9000") { _, _, _ -> fail(status as Int, code as String) }
            form.setToken(secret)
            form.saveAndWait(this)
            form.errorAt(slot as Slot).at(slot, msg as Msg)
            assertEquals("", form.token.value, "cleared after $code")
        }
    }

    @Test
    fun `Mealie with no secrets key pops and reads again and an edit clears the field error`() = runTest {
        val (server, form, _) = mealie(null) { m, _, _ -> if (m == "PUT") fail(503, "SECRETS_KEY_MISSING") else Answer(body = Fixtures.planIntegrations) }
        form.setToken(secret)
        form.saveAndWait(this)
        assertEquals(1, done)
        assertTrue(server.count("GET /api/integrations") >= 1)
        val (_, bad, _) = mealie(null) { _, _, _ -> fail(422, "MEALIE_TOKEN_REJECTED") }
        bad.setToken(secret)
        bad.saveAndWait(this)
        assertNotNull(bad.errorAt(Slot.TOKEN))
        bad.setToken("x")
        assertNull(bad.errorAt(Slot.TOKEN))
    }

    @Test
    fun `the server Mealie address saves null when empty and an ENV managed answer pops`() = runTest {
        val (server, api, coach) = setup { m, _, _ -> if (m == "PUT") Answer(body = """{"mealie":{"defaultUrl":null}}""") else Answer(body = """{"mealie":{"defaultUrl":null}}""") }
        val admin = AdminStore(this, api)
        val form = MealieServerForm(this, api, admin, coach, "http://mealie:9000")
        assertFalse(form.canSave.value, "enabled once the value changed")
        form.setAddress("")
        assertTrue(form.canSave.value)
        form.saveAndWait(this)
        assertEquals("""{"defaultUrl":null}""", server.seen.single { it.method == "PUT" }.body)
        assertEquals(1, done)
        val (_, api2, coach2) = setup { m, _, _ -> if (m == "PUT") fail(409, "ENV_MANAGED") else Answer(body = """{"mealie":{"defaultUrl":"x","managedBy":"ENV"}}""") }
        val bad = MealieServerForm(this, api2, AdminStore(this, api2), coach2, null)
        bad.setAddress("http://x")
        bad.saveAndWait(this)
        assertEquals(2, done)
        val invalid = setup { _, _, _ -> fail(400, "INVALID_URL") }
        val f3 = MealieServerForm(this, invalid.second, AdminStore(this, invalid.second), invalid.third, null)
        f3.setAddress("nope")
        f3.saveAndWait(this)
        f3.errorAt(Slot.ADDRESS).at(Slot.ADDRESS, Msg.INVALID_URL_MEALIE)
    }

    // ---- The language model ----

    private val linkedConnection: CoachConnection get() = ApiJson.decodeFromString(CoachConnection.serializer(), Fixtures.planConnection)

    private fun TestScope.model(opening: CoachConnection?, answer: (String, String, String?) -> Answer): Triple<PlanServer, ModelForm, CoachStore> {
        val (server, api, coach) = setup(answer)
        return Triple(server, ModelForm(this, api, coach, opening, "Lokaal (Ollama)"), coach)
    }

    private fun savedAnswer() = Answer(body = Fixtures.planConnection)

    @Test
    fun `a new link starts on Gemini and a preset only fills Adres and Naam never the key`() = runTest {
        val (_, form, _) = model(null) { _, _, _ -> savedAnswer() }
        assertEquals(ModelPreset.GEMINI, form.preset.value)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/", form.url.value)
        form.setKey(secret)
        form.choosePreset(ModelPreset.OLLAMA)
        assertEquals("http://localhost:11434/v1/", form.url.value)
        assertEquals("", form.name.value)
        assertEquals(secret, form.key.value, "a preset leaves the key alone")
        form.choosePreset(ModelPreset.OTHER)
        assertEquals("", form.url.value)
    }

    @Test
    fun `a linked model opens on its own preset with its values`() = runTest {
        val (_, form, _) = model(linkedConnection) { _, _, _ -> savedAnswer() }
        assertEquals(ModelPreset.OTHER, form.preset.value, "example.invalid is no preset address")
        assertEquals("gemini-2.5-flash", form.model.value)
        assertEquals("Google Gemini", form.name.value)
        assertFalse(form.dirty.value)
        assertTrue(form.keyKept)
    }

    @Test
    fun `an empty Adres or Model answers on the tap and sends nothing`() = runTest {
        val (server, form, _) = model(null) { _, _, _ -> savedAnswer() }
        form.setUrl("")
        form.saveAndWait(this)
        form.errorAt(Slot.ADDRESS).at(Slot.ADDRESS, Msg.MODEL_URL_REQUIRED)
        form.errorAt(Slot.MODEL).at(Slot.MODEL, Msg.MODEL_REQUIRED)
        assertEquals(0, server.seen.size)
        assertEquals(0, done)
        assertTrue(form.canSave.value, "Opslaan is never disabled for empty fields")
    }

    @Test
    fun `a changed address with a stored key needs the key again and the client says so before the request`() = runTest {
        val (server, form, _) = model(linkedConnection) { _, _, _ -> savedAnswer() }
        form.setUrl("https://other.invalid/v1/")
        form.saveAndWait(this)
        form.errorAt(Slot.KEY).at(Slot.KEY, Msg.KEY_REQUIRED)
        assertEquals(0, server.seen.count { it.path != "/api/coach/connection/estimate" }, "no save (the live estimate is its own pure request)")
        form.setKey(secret)
        form.saveAndWait(this)
        assertEquals(secret, ApiJson.decodeFromString(CoachConnectionInput.serializer(), server.seen.single { it.method == "PUT" }.body ?: "").apiKey)
        assertEquals("", form.key.value)
    }

    @Test
    fun `a blank key keeps the stored one with null and the provider name follows the preset`() = runTest {
        val (server, form, coach) = model(linkedConnection) { _, _, _ -> savedAnswer() }
        form.saveAndWait(this)
        val sent = ApiJson.decodeFromString(CoachConnectionInput.serializer(), server.seen.single { it.method == "PUT" }.body ?: "")
        assertNull(sent.apiKey)
        assertEquals("Google Gemini", sent.providerName)
        assertTrue(sent.structuredOutput)
        assertEquals(1, done)
        assertEquals(dev.opencoach.mobile.state.CoachNotice.MODEL_SAVED, coach.notice.value)
        val (s2, ollama, _) = model(null) { _, _, _ -> savedAnswer() }
        ollama.choosePreset(ModelPreset.OLLAMA)
        ollama.setModel("llama3")
        ollama.saveAndWait(this)
        val ollamaBody = ApiJson.decodeFromString(CoachConnectionInput.serializer(), s2.seen.single { it.method == "PUT" }.body ?: "")
        assertEquals("Lokaal (Ollama)", ollamaBody.providerName)
        assertFalse(ollamaBody.structuredOutput)
    }

    @Test
    fun `the model PUT carries both price keys every time and the key never goes to the estimate`() = runTest {
        val (server, form, _) = model(linkedConnection) { _, _, _ -> savedAnswer() }
        form.setKey(secret)
        form.setInPrice("0,30")
        form.setOutPrice("2,5")
        form.saveAndWait(this)
        val body = server.seen.single { it.method == "PUT" }.body ?: ""
        val sent = ApiJson.decodeFromString(CoachConnectionInput.serializer(), body)
        assertEquals(0.30, sent.inputUsdPerMillion)
        assertEquals(2.5, sent.outputUsdPerMillion)
        assertEquals(secret, sent.apiKey)
        val ask = server.seen.single { it.path == "/api/coach/connection/estimate" }
        assertEquals("POST", ask.method)
        assertFalse((ask.body ?: "").contains(secret), "the estimate body has no key")
        assertEquals(dev.opencoach.mobile.api.APP_ORIGIN, ask.origin, "a POST carries the app origin")
    }

    @Test
    fun `model errors go to the field they concern and the key is cleared after each`() = runTest {
        for ((status, code, slot, msg) in listOf(
            listOf(400, "INVALID_URL", Slot.ADDRESS, Msg.INVALID_URL_MODEL),
            listOf(502, "COACH_UNREACHABLE", Slot.ADDRESS, Msg.COACH_UNREACHABLE),
            listOf(422, "COACH_KEY_REJECTED", Slot.KEY, Msg.COACH_KEY_REJECTED),
            listOf(503, "SECRETS_KEY_MISSING", Slot.TOP, Msg.SECRETS_MISSING),
            listOf(500, "BOOM", Slot.TOP, Msg.NOT_SAVED),
        )) {
            val (_, form, _) = model(null) { _, _, _ -> fail(status as Int, code as String) }
            form.setModel("m")
            form.setKey(secret)
            form.saveAndWait(this)
            form.errorAt(slot as Slot).at(slot, msg as Msg)
            assertEquals("", form.key.value, "cleared after $code")
            assertFalse(form.saving.value)
        }
        assertEquals(0, done)
    }

    @Test
    fun `an ENV managed model pops and reads again and 400 INVALID_FORMAT after an address change asks for the key`() = runTest {
        val (server, env, _) = model(null) { m, _, _ -> if (m == "PUT") fail(409, "ENV_MANAGED") else Answer(body = Fixtures.planConnection) }
        env.setModel("m")
        env.saveAndWait(this)
        assertEquals(1, done)
        assertEquals(1, server.count("GET /api/coach/connection"))
        // A stored key that no longer opens: same address, empty key field, the server says 400 INVALID_FORMAT.
        val (_, bad, _) = model(linkedConnection) { _, _, _ -> fail(400, "INVALID_FORMAT") }
        bad.saveAndWait(this)
        bad.errorAt(Slot.KEY).at(Slot.KEY, Msg.KEY_REQUIRED)
        // With no stored key there is nothing to ask for again.
        val (_, none, _) = model(linkedConnection.copy(apiKeySet = false)) { _, _, _ -> fail(400, "INVALID_FORMAT") }
        none.saveAndWait(this)
        none.errorAt(Slot.KEY).at(Slot.KEY, Msg.NOT_SAVED)
    }

    @Test
    fun `the security read loads the states then reports a failure and a 403 and a retry loads again`() = runTest {
        var answer = Answer(200, """{"loginRole":{"state":"OK"},"backup":{"state":"ACT","lastAt":"2026-12-14T02:15:04Z"},"secondFactor":{"state":"NOT_AVAILABLE","admins":2},"version":"0.1.0 461a6a8"}""")
        val (server, api, _) = setup { m, p, _ -> if (m == "GET" && p == "/api/admin/security") answer else Answer(204, "") }
        val admin = AdminStore(this, api)
        admin.security.reload()
        advanceUntilIdle()
        val loaded = (admin.security.state.value as? dev.opencoach.mobile.state.LoadState.Data)?.value
        assertNotNull(loaded, "the page's data")
        assertEquals(dev.opencoach.mobile.api.SecurityState.ACT, loaded.backup.state)
        assertEquals(2, loaded.secondFactor.admins)
        assertEquals(1, server.count("GET /api/admin/security"))

        answer = Answer(500, "")
        admin.security.reload()
        advanceUntilIdle()
        val failed = admin.security.state.value as? dev.opencoach.mobile.state.LoadState.Error
        assertNotNull(failed, "a failed read is an error state with a retry")
        assertFalse(dev.opencoach.mobile.text.SecurityText.forbidden(failed.error))

        answer = fail(403, "ADMIN_REQUIRED")
        admin.security.reload()
        advanceUntilIdle()
        val forbidden = admin.security.state.value as? dev.opencoach.mobile.state.LoadState.Error
        assertNotNull(forbidden)
        assertTrue(dev.opencoach.mobile.text.SecurityText.forbidden(forbidden.error))
        assertEquals("Alleen een beheerder kan dit.", NlForms["err.ADMIN_REQUIRED"])

        answer = Answer(200, """{"loginRole":{"state":"UNKNOWN"},"backup":{"state":"UNKNOWN"},"secondFactor":{"state":"NOT_AVAILABLE","admins":1},"version":"1"}""")
        admin.security.reload()
        advanceUntilIdle()
        assertTrue(admin.security.state.value is dev.opencoach.mobile.state.LoadState.Data)
    }

    @Test
    fun `every write of the settings forms carries the app Origin`() = runTest {
        val (server, api, coach) = setup { m, p, _ ->
            when {
                p == "/api/garmin/key" && m == "PUT" -> Answer(body = Fixtures.garminConnection)
                p == "/api/integrations/calendar/feeds" -> Answer(201, """{"id":9,"label":"Werk","status":"PENDING"}""")
                p == "/api/integrations/mealie" && m == "PUT" -> Answer(body = """{"configured":true}""")
                p == "/api/admin/mealie" -> Answer(body = """{"mealie":{}}""")
                p == "/api/coach/connection" && m == "PUT" -> Answer(body = Fixtures.planConnection)
                p == "/api/admin/users" && m == "POST" -> Answer(201, """{"id":7,"username":"kim","role":"USER"}""")
                m == "GET" -> Answer(body = "[]")
                else -> Answer(204, "")
            }
        }
        val garmin = GarminStore(this, api)
        val admin = AdminStore(this, api)
        GarminKeyForm(this, api, garmin).also { it.setKey(secret) }.saveAndWait(this)
        garmin.remove()
        FeedForm(this, api, coach).also { it.setName("Werk"); it.setLink(secret) }.saveAndWait(this)
        MealieForm(this, api, coach, null).also { it.setToken(secret) }.saveAndWait(this)
        MealieServerForm(this, api, admin, coach, "a").also { it.setAddress("b") }.saveAndWait(this)
        ModelForm(this, api, coach, null, "Lokaal (Ollama)").also { it.setModel("m") }.saveAndWait(this)
        PasswordForm(this, api, false) {}.also { it.setCurrent("old-password-1"); it.setNew("a-long-new-password"); it.setRepeat("a-long-new-password") }.saveAndWait(this)
        UserAddForm(this, api, admin).also { it.setUsername("kim"); it.setPassword(secret) }.saveAndWait(this)
        UserResetForm(this, api, admin, dev.opencoach.mobile.api.AdminUser(7, "kim")).also { it.setPassword(secret) }.saveAndWait(this)
        coach.removeFeed(9); coach.removeMealie(); coach.removeModel()
        admin.setDisabled(7, true)
        advanceUntilIdle()
        admin.delete(7) {}
        advanceUntilIdle()
        api.logoutAll()
        val writes = server.seen.filter { it.method != "GET" }
        assertTrue(writes.size >= 15, "every write was made: ${writes.map { it.toString() }}")
        assertTrue(writes.all { it.origin == dev.opencoach.mobile.api.APP_ORIGIN }, "writes without the app Origin: ${writes.filter { it.origin != dev.opencoach.mobile.api.APP_ORIGIN }}")
        assertTrue(server.seen.filter { it.method == "GET" }.all { it.origin == null }, "a GET carries no Origin")
        assertEquals(listOf("PUT /api/garmin/key", "DELETE /api/garmin/key"), writes.map { it.toString() }.filter { it.endsWith("/api/garmin/key") })
    }

    /** ADR 0044 D12: every form that a demo server refuses shows `demo.readOnly` at the top of the form (no new layout) and keeps the page open. */
    @Test
    fun `a demo server refusal reads not available in the demo in every form`() = runTest {
        val demo = { _: String, _: String, _: String? -> fail(403, "DEMO_READ_ONLY") }
        val (_, api, coach) = setup(demo)
        val garmin = GarminStore(this, api)
        val admin = AdminStore(this, api)
        val forms: Map<String, dev.opencoach.mobile.state.BaseForm> = mapOf(
            "garmin key" to GarminKeyForm(this, api, garmin).also { it.setKey(secret) },
            "calendar feed" to FeedForm(this, api, coach).also { it.setName("Werk"); it.setLink(secret) },
            "mealie" to MealieForm(this, api, coach, null).also { it.setToken(secret) },
            "server mealie" to MealieServerForm(this, api, admin, coach, "a").also { it.setAddress("b") },
            "model" to ModelForm(this, api, coach, null, "Lokaal (Ollama)").also { it.setModel("m") },
            "password" to PasswordForm(this, api, false) {}.also { it.setCurrent("old-password-1"); it.setNew("a-long-new-password"); it.setRepeat("a-long-new-password") },
            "user add" to UserAddForm(this, api, admin).also { it.setUsername("kim"); it.setPassword(secret) },
            "user reset" to UserResetForm(this, api, admin, dev.opencoach.mobile.api.AdminUser(7, "kim")).also { it.setPassword(secret) },
        )
        for ((name, form) in forms) {
            done = 0
            form.saveAndWait(this)
            form.errorAt(Slot.TOP).at(Slot.TOP, Msg.DEMO_READ_ONLY)
            assertEquals("Niet beschikbaar in de demo.", FormText.message(form.errorAt(Slot.TOP)!!, Lang.NL), name)
            assertEquals("Not available in the demo.", FormText.message(form.errorAt(Slot.TOP)!!, Lang.EN), name)
            assertEquals(0, done, "$name stays open")
        }
    }

    /** ADR 0044 D12: a removal or an admin action a demo server refuses says so where the app already shows its failure. */
    @Test
    fun `a demo server refusal reads not available in the demo for the Garmin key removal and the admin actions and the removals`() = runTest {
        val (_, api, coach) = setup { _, _, _ -> fail(403, "DEMO_READ_ONLY") }
        val garmin = GarminStore(this, api)
        val admin = AdminStore(this, api)
        garmin.remove()
        advanceUntilIdle()
        assertEquals(KeyNotice.DEMO_READ_ONLY, garmin.notice.value)
        assertEquals("Niet beschikbaar in de demo.", FormText.keyNotice(garmin.notice.value, Lang.NL))
        admin.setDisabled(7, true)
        advanceUntilIdle()
        assertEquals("Niet beschikbaar in de demo.", FormText.adminNote(admin.note.value!!, Lang.NL))
        assertEquals("Not available in the demo.", FormText.adminNote(admin.note.value!!, Lang.EN))
        coach.removeMealie()
        advanceUntilIdle()
        assertEquals(dev.opencoach.mobile.state.CoachNotice.DEMO_READ_ONLY, coach.notice.value)
    }

    @Test
    fun `the key hint of the model shows only while the stored key could be kept`() = runTest {
        val (_, form, _) = model(linkedConnection) { _, _, _ -> savedAnswer() }
        assertTrue(form.keyKept)
        form.setUrl("https://other.invalid:8443/v1/")
        assertFalse(form.keyKept)
        form.setUrl("HTTPS://EXAMPLE.invalid/other/path")
        assertTrue(form.keyKept, "scheme host and port decide, not the path")
        assertTrue(sameOrigin("https://a.invalid", "https://a.invalid:443/x"))
        assertFalse(sameOrigin("http://a.invalid", "https://a.invalid"))
        assertFalse(sameOrigin("", ""))
    }

    // ---- Password ----

    private fun TestScope.password(initial: Boolean = false, answer: (String, String, String?) -> Answer): Triple<PlanServer, PasswordForm, MutableStateFlow<Int>> {
        val (server, api, _) = setup(answer)
        val changed = MutableStateFlow(0)
        return Triple(server, PasswordForm(this, api, initial) { changed.value += 1 }, changed)
    }

    private fun PasswordForm.fill(cur: String = "old-password-1", new: String = "a-long-new-password", repeat: String = new) {
        setCurrent(cur); setNew(new); setRepeat(repeat)
    }

    @Test
    fun `the password checks run on the tap send nothing and keep the fields`() = runTest {
        val (server, form, _) = password { _, _, _ -> Answer(204, "") }
        form.fill(repeat = "different-password")
        form.saveAndWait(this)
        form.errorAt(Slot.REPEAT).at(Slot.REPEAT, Msg.MISMATCH)
        form.fill(new = "short", repeat = "short")
        form.saveAndWait(this)
        form.errorAt(Slot.NEW).at(Slot.NEW, Msg.TOO_SHORT)
        form.fill(new = "é".repeat(40), repeat = "é".repeat(40))
        form.saveAndWait(this)
        form.errorAt(Slot.NEW).at(Slot.NEW, Msg.TOO_LONG)
        form.fill(cur = "")
        form.saveAndWait(this)
        form.errorAt(Slot.CURRENT).at(Slot.CURRENT, Msg.WRONG_CURRENT)
        assertEquals(0, server.seen.size)
        assertEquals("a-long-new-password", form.new.value, "a check on the tap keeps what was typed")
    }

    @Test
    fun `a changed password is sent once clears all three fields and tells the store`() = runTest {
        val (server, form, changed) = password { _, _, _ -> Answer(204, "") }
        form.fill()
        form.save(onDone)
        form.save(onDone)
        advanceUntilIdle()
        assertEquals(1, server.count("PUT /api/auth/password"))
        assertEquals("""{"currentPassword":"old-password-1","newPassword":"a-long-new-password"}""", server.seen.single().body)
        assertEquals(1, changed.value)
        assertEquals(1, done)
        assertEquals("", form.current.value + form.new.value + form.repeat.value)
    }

    @Test
    fun `password errors from the server go to the right field and the three fields are cleared`() = runTest {
        for ((status, code, slot, msg) in listOf(
            listOf(401, "INVALID_CREDENTIALS", Slot.CURRENT, Msg.WRONG_CURRENT),
            listOf(400, "PASSWORD_UNCHANGED", Slot.NEW, Msg.UNCHANGED),
            listOf(400, "PASSWORD_TOO_SHORT", Slot.NEW, Msg.TOO_SHORT),
            listOf(400, "PASSWORD_TOO_LONG", Slot.NEW, Msg.TOO_LONG),
            listOf(403, "ORIGIN_NOT_ALLOWED", Slot.TOP, Msg.REFUSED),
            listOf(502, "X", Slot.TOP, Msg.NETWORK),
            listOf(500, "BOOM", Slot.TOP, Msg.SOMETHING_WRONG),
        )) {
            val (_, form, changed) = password { _, _, _ -> fail(status as Int, code as String) }
            form.fill()
            form.saveAndWait(this)
            form.errorAt(slot as Slot).at(slot, msg as Msg)
            assertEquals("", form.current.value + form.new.value + form.repeat.value, "cleared after $code")
            assertEquals(0, changed.value)
        }
    }

    @Test
    fun `a throttled password change says the wait in minutes and the first login form uses the initial password word`() = runTest {
        val (_, form, _) = password { _, _, _ -> Answer(429, problem("TOO_MANY_ATTEMPTS")) }
        form.fill()
        form.saveAndWait(this)
        form.errorAt(Slot.TOP).at(Slot.TOP, Msg.TOO_MANY)
        val (_, first, _) = password(initial = true) { _, _, _ -> fail(401, "INVALID_CREDENTIALS") }
        first.fill()
        first.saveAndWait(this)
        first.errorAt(Slot.CURRENT).at(Slot.CURRENT, Msg.WRONG_INITIAL)
        assertEquals("Het beginwachtwoord klopt niet.", FormText.message(first.errorAt(Slot.CURRENT)!!, Lang.NL))
        assertEquals("Te veel verkeerde pogingen. Probeer het over 9 minuten opnieuw.", FormText.message(FormError(Slot.TOP, Msg.TOO_MANY, 9), Lang.NL))
        assertEquals("Too many wrong attempts. Try again in 1 minute.", FormText.message(FormError(Slot.TOP, Msg.TOO_MANY, 1), Lang.EN))
    }

    // ---- Gebruikers ----

    @Test
    fun `adding a user sends the role and the start password then clears it and leaves a note`() = runTest {
        val (server, api, _) = setup { _, _, _ -> Answer(201, """{"id":7,"username":"kim","role":"USER"}""") }
        val admin = AdminStore(this, api)
        val form = UserAddForm(this, api, admin)
        assertFalse(form.canSave.value)
        form.setUsername(" kim ")
        form.setPassword(secret)
        form.setRole(UserRole.ADMIN)
        form.saveAndWait(this)
        assertEquals("""{"username":"kim","initialPassword":"$secret","role":"ADMIN"}""", server.seen.single { it.method == "POST" }.body)
        assertEquals("", form.password.value)
        assertEquals(AdminNote(AdminNote.Kind.ADDED, name = "kim"), admin.note.value)
        assertEquals("Geef kim het beginwachtwoord. Bij de eerste keer inloggen kiest kim een eigen wachtwoord.", FormText.adminNote(admin.note.value!!, Lang.NL))
    }

    @Test
    fun `user add errors go to Gebruikersnaam or Beginwachtwoord and the start password is cleared`() = runTest {
        for ((status, code, slot, msg) in listOf(
            listOf(400, "INVALID_USERNAME", Slot.USERNAME, Msg.INVALID_USERNAME),
            listOf(409, "USERNAME_TAKEN", Slot.USERNAME, Msg.USERNAME_TAKEN),
            listOf(400, "PASSWORD_TOO_SHORT", Slot.PASSWORD, Msg.TOO_SHORT),
            listOf(400, "PASSWORD_TOO_LONG", Slot.PASSWORD, Msg.TOO_LONG),
            listOf(400, "INVALID_USER", Slot.TOP, Msg.INVALID_USER),
            listOf(500, "BOOM", Slot.TOP, Msg.SOMETHING_WRONG),
        )) {
            val (_, api, _) = setup { _, _, _ -> fail(status as Int, code as String) }
            val form = UserAddForm(this, api, AdminStore(this, api))
            form.setUsername("kim"); form.setPassword(secret)
            form.saveAndWait(this)
            form.errorAt(slot as Slot).at(slot, msg as Msg)
            assertEquals("", form.password.value, "cleared after $code")
        }
    }

    @Test
    fun `an over long start password is refused before the request`() = runTest {
        val (server, api, _) = setup { _, _, _ -> Answer(201, "{}") }
        val form = UserAddForm(this, api, AdminStore(this, api))
        form.setUsername("kim"); form.setPassword("é".repeat(40))
        form.saveAndWait(this)
        form.errorAt(Slot.PASSWORD).at(Slot.PASSWORD, Msg.TOO_LONG)
        assertEquals(0, server.seen.size)
    }

    @Test
    fun `a new start password for a user notes the reset and a vanished user pops and reads the list again`() = runTest {
        val user = dev.opencoach.mobile.api.AdminUser(7, "kim", UserRole.USER)
        val (server, api, _) = setup { m, _, _ -> if (m == "PUT") Answer(204, "") else Answer(body = "[]") }
        val admin = AdminStore(this, api)
        val form = UserResetForm(this, api, admin, user)
        form.setPassword(secret)
        form.saveAndWait(this)
        assertEquals("""{"initialPassword":"$secret"}""", server.seen.single { it.method == "PUT" }.body)
        assertEquals(AdminNote.Kind.RESET, admin.note.value?.kind)
        assertEquals("", form.password.value)
        val (_, api2, _) = setup { m, _, _ -> if (m == "PUT") fail(404, "USER_NOT_FOUND") else Answer(body = "[]") }
        val gone = UserResetForm(this, api2, AdminStore(this, api2), user)
        gone.setPassword(secret)
        gone.saveAndWait(this)
        assertEquals(2, done, "popped")
        assertEquals("", gone.password.value)
    }

    @Test
    fun `a refused disable shows the err word and USER_NOT_FOUND reads the list again`() = runTest {
        for ((code, word) in listOf("LAST_ADMIN" to "Er moet minstens één actieve beheerder blijven.", "OWNER_PROTECTED" to "De eigenaar van deze server kan niet worden uitgeschakeld of verwijderd.", "CANNOT_CHANGE_SELF" to "Dit kan niet bij je eigen account.")) {
            val (_, api, _) = setup { _, _, _ -> fail(409, code) }
            val admin = AdminStore(this, api)
            admin.setDisabled(1, true)
            advanceUntilIdle()
            assertEquals(word, FormText.adminNote(admin.note.value!!, Lang.NL))
        }
        val (server, api, _) = setup { m, _, _ -> if (m == "DELETE") fail(404, "USER_NOT_FOUND") else Answer(body = "[]") }
        val admin = AdminStore(this, api)
        var popped = false
        admin.delete(3) { popped = true }
        advanceUntilIdle()
        assertFalse(popped)
        assertEquals("Deze gebruiker bestaat niet meer.", FormText.adminNote(admin.note.value!!, Lang.NL))
        assertEquals(1, server.count("GET /api/admin/users"))
    }

    @Test
    fun `deleting a user pops the page and enabling commits at once`() = runTest {
        val (server, api, _) = setup { m, _, _ -> if (m == "GET") Answer(body = "[]") else Answer(204, "") }
        val admin = AdminStore(this, api)
        var popped = false
        admin.delete(3) { popped = true }
        advanceUntilIdle()
        assertTrue(popped)
        admin.setDisabled(3, false)
        advanceUntilIdle()
        assertEquals("""{"disabled":false}""", server.seen.single { it.path.endsWith("/disabled") }.body)
    }

    // ---- Words and rules ----

    @Test
    fun `the form words have the same keys in Dutch and English and the Garmin hint is the web sentence`() {
        assertEquals(NlForms.keys, EnForms.keys)
        assertEquals("Garmin heeft de sleutel geweigerd. Vervang hem door een nieuwe.", NlForms["garmin.invalidKey"])
        assertEquals("Maak een sleutel aan in de Garmin Connect-instellingen. Garmin toont de sleutel maar één keer; kies hoe lang hij geldig blijft (30/90 dagen, 6 maanden, 1 jaar).",
            NlForms["garmin.hintBefore"] + NlForms["garmin.hintLink"] + NlForms["garmin.hintAfter"])
    }

    @Test
    fun `the secrets sentence differs for an admin and a user and every error message has a word`() {
        assertEquals("Koppelingen staan nog uit op deze server. Vraag je beheerder ze aan te zetten.", FormText.secretsMissing(false, "UNWRITABLE", Lang.NL))
        assertTrue(FormText.secretsMissing(true, "INVALID_ENV_KEY", Lang.NL).contains("OPENCOACH_SECRETS_KEY"))
        for (lang in Lang.entries) for (m in Msg.entries) assertTrue(FormText.message(FormError(Slot.TOP, m, 2), lang).isNotBlank(), "$lang $m")
    }

    @Test
    fun `ENV managed rows are read only and a missing secrets key hides the add and replace rows`() {
        val conn = ApiJson.decodeFromString(dev.opencoach.mobile.api.GarminConnection.serializer(), Fixtures.garminConnection)
        assertEquals(SettingsView.GarminRows(stateOpensForm = false, replace = true, remove = true, managed = false), SettingsView.garmin(conn))
        assertEquals(SettingsView.GarminRows(false, false, false, true), SettingsView.garmin(conn.copy(managedByEnvironment = true)))
        assertEquals(SettingsView.GarminRows(true, false, false, false), SettingsView.garmin(conn.copy(state = dev.opencoach.mobile.api.ConnectionState.NOT_CONNECTED)))
        val i = ApiJson.decodeFromString(IntegrationsResponse.serializer(), Fixtures.planIntegrations)
        assertTrue(SettingsView.links(i, false, true, false).addFeed)
        val off = SettingsView.links(i.copy(secretsReady = false), false, true, false)
        assertFalse(off.addFeed || off.mealieForm)
        assertTrue(off.serverAddress)
        assertTrue(SettingsView.links(i, true, false, false).feedMaxNote)
        assertFalse(SettingsView.links(i, true, false, false).addFeed)
        assertTrue(SettingsView.links(i, false, true, true).serverAddressReadOnly)
        val m = linkedConnection
        assertEquals(SettingsView.ModelRows(linked = true, connectRow = true, remove = true, envNote = false), SettingsView.model(m))
        assertEquals(SettingsView.ModelRows(linked = true, connectRow = false, remove = false, envNote = true), SettingsView.model(m.copy(managedBy = "ENV")))
        assertEquals(SettingsView.ModelRows(linked = false, connectRow = true, remove = false, envNote = false), SettingsView.model(m.copy(provider = "none")))
    }

    @Test
    fun `the registry hands the native bar the form on screen and forgets it when the page leaves`() = runTest {
        val registry = FormRegistry()
        val (_, form, _) = garmin { _, _, _ -> Answer(body = Fixtures.garminConnection) }
        registry.register(form)
        form.setKey(secret)
        registry.save(onDone)
        advanceUntilIdle()
        assertEquals(1, done)
        registry.unregister(form)
        assertNull(registry.active.value)
        registry.save(onDone)
        assertEquals(1, done)
    }
}
