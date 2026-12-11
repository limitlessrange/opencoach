package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.ChatMessage
import dev.garmincoach.mobile.api.ChatReply
import dev.garmincoach.mobile.api.ChatRole
import dev.garmincoach.mobile.api.EstimateResponse
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.photo.PhotoAttachment
import dev.garmincoach.mobile.photo.PhotoPicker
import dev.garmincoach.mobile.photo.PhotoResult
import dev.garmincoach.mobile.photo.PhotoSource
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.state.AddStep
import dev.garmincoach.mobile.state.ChatProblem
import dev.garmincoach.mobile.state.ChatStore
import dev.garmincoach.mobile.state.EstimateState
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.text.FoodText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A fake camera and library: [next] is what the next pick ends with; the sources asked for are recorded. */
class FakePhotoPicker(
    override val cameraAvailable: Boolean = true,
    var access: CameraAccess = CameraAccess.AUTHORIZED,
    var next: PhotoResult = PhotoResult.Picked(PhotoAttachment("image/jpeg", "AAEC")),
) : PhotoPicker {
    val asked = mutableListOf<PhotoSource>()
    /** When true the pick stays open (the photo is being prepared) until [finish] is called. */
    var hold: Boolean = false
    private var held: ((PhotoResult) -> Unit)? = null
    fun finish(result: PhotoResult = next) { held?.invoke(result); held = null }
    override fun access(): CameraAccess = access
    override fun pick(source: PhotoSource, onResult: (PhotoResult) -> Unit) { asked += source; if (hold) held = onResult else onResult(next) }
    override fun openSettings() {}
}

private const val ESTIMATE_WITH_PRODUCT = """{"items":[{"name":"Calvé Pindakaas","amount":15,"unit":"g","kcal":94,"proteinG":3.8,"carbsG":1.5,"fatG":7.6,"product":{"code":"8712100325953","name":"Pindakaas","brand":"Calvé"}},{"name":"Volkoren boterham","amount":1,"unit":"serving","kcal":90,"proteinG":3.5,"carbsG":15,"fatG":1}],"dropped":0,"assumption":"1 boterham met ~15 g pindakaas"}"""

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodPhotoTest {
    private class Rig(val backend: FoodBackend, val add: FoodAddStore, val picker: FakePhotoPicker)

    private fun TestScope.opened(picker: FakePhotoPicker = FakePhotoPicker(), backend: FoodBackend = FoodBackend()): Rig {
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, coachEnabled = { true }, providerName = { "Google Gemini" }, photos = picker)
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        return Rig(backend, add, picker)
    }

    private fun Rig.estimateRequest(): JsonObject = backend.server.seen.single { it.path == "/api/food/estimate" }.obj()

    @Test
    fun `a photo alone is sent as photo with mimeType and data and an empty text`() = runTest {
        val r = opened()
        r.add.attachPhoto(PhotoSource.LIBRARY)
        r.add.submitEstimate()
        advanceUntilIdle()
        val body = r.estimateRequest()
        assertEquals("", body.str("text"))
        assertEquals("nl", body.str("language"))
        val photo = body["photo"]?.jsonObject
        assertNotNull(photo)
        assertEquals("image/jpeg", (photo["mimeType"] as JsonPrimitive).content)
        assertEquals("AAEC", (photo["data"] as JsonPrimitive).content)
        assertIs<AddStep.Estimate>(r.add.step.value)
    }

    @Test
    fun `the slot is busy from the pick until the photo is in and Schat in waits meanwhile`() = runTest {
        val r = opened(FakePhotoPicker().also { it.hold = true })
        r.add.setEstimateText("een appel")
        r.add.attachPhoto(PhotoSource.LIBRARY)
        assertTrue(r.add.photoPreparing.value)
        r.add.submitEstimate()
        advanceUntilIdle()
        assertEquals(0, r.backend.server.count("POST /api/food/estimate"), "no request while the photo is being prepared")
        r.picker.finish()
        assertFalse(r.add.photoPreparing.value)
        assertNotNull(r.add.photo.value)
        r.add.submitEstimate()
        advanceUntilIdle()
        assertEquals(1, r.backend.server.count("POST /api/food/estimate"))
    }

    @Test
    fun `a cancelled pick leaves no busy slot`() = runTest {
        val r = opened(FakePhotoPicker().also { it.hold = true })
        r.add.attachPhoto(PhotoSource.LIBRARY)
        assertTrue(r.add.photoPreparing.value)
        r.picker.finish(PhotoResult.Cancelled)
        assertFalse(r.add.photoPreparing.value)
        assertNull(r.add.photo.value)
    }

    @Test
    fun `a text without a photo has no photo key in the body`() = runTest {
        val r = opened()
        r.add.setEstimateText("een appel")
        r.add.submitEstimate()
        advanceUntilIdle()
        assertFalse("photo" in r.estimateRequest().keys)
    }

    @Test
    fun `no text and no photo sends nothing`() = runTest {
        val r = opened()
        r.add.submitEstimate()
        advanceUntilIdle()
        assertTrue(assertIs<EstimateState.Problem>(r.add.estimate.value).tooShort)
        assertEquals(0, r.backend.server.count("POST /api/food/estimate"))
    }

    @Test
    fun `a photo with a short text is still a request`() = runTest {
        val r = opened()
        r.add.attachPhoto(PhotoSource.LIBRARY)
        r.add.setEstimateText("ab")
        r.add.submitEstimate()
        advanceUntilIdle()
        assertEquals("ab", r.estimateRequest().str("text"))
    }

    @Test
    fun `the photo is dropped after a successful estimate and the assumption and product come through`() = runTest {
        val r = opened(backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(body = ESTIMATE_WITH_PRODUCT))))
        r.add.attachPhoto(PhotoSource.CAMERA)
        r.add.submitEstimate()
        advanceUntilIdle()
        assertNull(r.add.photo.value)
        val form = assertIs<AddStep.Estimate>(r.add.step.value).form
        assertEquals("1 boterham met ~15 g pindakaas", form.assumption)
        assertEquals("8712100325953", form.drafts.value[0].product?.code)
        assertNull(form.drafts.value[1].product)
        assertEquals(PhotoSource.CAMERA, r.picker.asked.single())
    }

    @Test
    fun `an item from Open Food Facts says so in its line and a plain estimate does not`() {
        val answer = ApiJson.decodeFromString(EstimateResponse.serializer(), ESTIMATE_WITH_PRODUCT)
        assertTrue(FoodText.estimateItemLine(answer.items[0], Lang.NL).endsWith("uit Open Food Facts"))
        assertTrue(FoodText.estimateItemLine(answer.items[0], Lang.EN).endsWith("from Open Food Facts"))
        assertFalse(FoodText.estimateItemLine(answer.items[1], Lang.NL).contains("Open Food Facts"))
    }

    @Test
    fun `a response without product and assumption decodes as before`() {
        val answer = ApiJson.decodeFromString(EstimateResponse.serializer(), """{"items":[{"name":"x","amount":1,"unit":"serving","kcal":1}],"dropped":0}""")
        assertNull(answer.assumption)
        assertNull(answer.items.single().product)
    }

    @Test
    fun `PHOTO_INVALID drops the photo and says photo dot invalid`() = runTest {
        val r = opened(backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(400, problem("PHOTO_INVALID")))))
        r.add.attachPhoto(PhotoSource.LIBRARY)
        r.add.submitEstimate()
        advanceUntilIdle()
        val error = assertNotNull(assertIs<EstimateState.Problem>(r.add.estimate.value).error)
        assertEquals("Deze foto kan ik niet lezen. Probeer een andere.", FoodText.estimateProblem(error, Lang.NL))
        assertEquals("I can't read this photo. Try another one.", FoodText.estimateProblem(error, Lang.EN))
        assertNull(r.add.photo.value)
    }

    @Test
    fun `PHOTO_UNSUPPORTED says photo dot unsupported and keeps the text`() = runTest {
        val r = opened(backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(422, problem("PHOTO_UNSUPPORTED")))))
        r.add.setEstimateText("pindakaas")
        r.add.attachPhoto(PhotoSource.LIBRARY)
        r.add.submitEstimate()
        advanceUntilIdle()
        val error = assertNotNull(assertIs<EstimateState.Problem>(r.add.estimate.value).error)
        assertEquals("Je taalmodel kan geen foto's lezen. Beschrijf het in tekst.", FoodText.estimateProblem(error, Lang.NL))
        assertEquals("Your language model can't read photos. Describe it in text.", FoodText.estimateProblem(error, Lang.EN))
        assertNull(r.add.photo.value)
        assertEquals("pindakaas", r.add.estimateText.value)
    }

    @Test
    fun `another failure keeps the photo for Schat in again`() = runTest {
        val r = opened(backend = FoodBackend(mutableMapOf("POST /api/food/estimate" to Answer(502, problem("ESTIMATE_FAILED")))))
        r.add.attachPhoto(PhotoSource.LIBRARY)
        r.add.submitEstimate()
        advanceUntilIdle()
        assertNotNull(r.add.photo.value)
    }

    @Test
    fun `removing the photo and reopening the flow on another date both drop it`() = runTest {
        val r = opened()
        r.add.attachPhoto(PhotoSource.LIBRARY)
        assertNotNull(r.add.photo.value)
        r.add.removePhoto()
        assertNull(r.add.photo.value)
        r.add.attachPhoto(PhotoSource.LIBRARY)
        r.add.open("2026-11-30")
        assertNull(r.add.photo.value)
    }

    @Test
    fun `without a camera only the library is offered and a camera pick is ignored`() = runTest {
        val r = opened(FakePhotoPicker(cameraAvailable = false))
        assertFalse(r.add.canTakePhoto())
        r.add.attachPhoto(PhotoSource.CAMERA)
        assertTrue(r.picker.asked.isEmpty())
        assertNull(r.add.photo.value)
    }

    @Test
    fun `a refused camera offers only the library`() = runTest {
        val r = opened(FakePhotoPicker(access = CameraAccess.DENIED))
        assertFalse(r.add.canTakePhoto())
    }

    @Test
    fun `an unreadable pick attaches nothing and says so`() = runTest {
        val r = opened(FakePhotoPicker(next = PhotoResult.Unreadable))
        r.add.attachPhoto(PhotoSource.LIBRARY)
        assertNull(r.add.photo.value)
        assertTrue(r.add.photoUnreadable.value)
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatPhotoTest {
    private fun reply() = ApiJson.encodeToString(ChatReply.serializer(), ChatReply(ChatMessage(9, ChatRole.COACH, "Dat is ongeveer 450 kcal.", "2026-12-01T10:00:00Z")))

    private fun TestScope.chat(server: PlanServer, picker: FakePhotoPicker = FakePhotoPicker()) =
        ChatStore(this, server.api(this), today = { "2026-12-01" }, language = { "nl" }, photos = picker)

    private fun PlanServer.post(): JsonObject = (seen.last { it.method == "POST" }).obj()

    @Test
    fun `the composer slot is busy while the photo is prepared and nothing is sent meanwhile`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(body = reply()) }
        val picker = FakePhotoPicker().also { it.hold = true }
        val chat = chat(server, picker)
        chat.attachPhoto(PhotoSource.LIBRARY)
        assertTrue(chat.photoPreparing.value)
        chat.send("Dit at ik net")
        advanceUntilIdle()
        assertTrue(server.seen.none { it.method == "POST" }, "send waits for the photo")
        picker.finish(PhotoResult.Cancelled)
        assertFalse(chat.photoPreparing.value)
        assertNull(chat.photo.value)
    }

    @Test
    fun `a photo with text is one turn with photo in the body and the composer photo dropped`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(body = reply()) }
        val chat = chat(server)
        chat.attachPhoto(PhotoSource.CAMERA)
        chat.send("Dit at ik net")
        assertNull(chat.photo.value, "the thumbnail leaves the composer when the turn starts")
        advanceUntilIdle()
        val body = server.post()
        assertEquals("Dit at ik net", body.str("text"))
        assertEquals("image/jpeg", (body["photo"]?.jsonObject?.get("mimeType") as JsonPrimitive).content)
        assertEquals("AAEC", (body["photo"]?.jsonObject?.get("data") as JsonPrimitive).content)
        val sent = chat.state.value.messages.first { it.role == ChatRole.USER }
        assertTrue(sent.photo)
    }

    @Test
    fun `a photo alone is a turn with an empty text`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(body = reply()) }
        val chat = chat(server)
        chat.attachPhoto(PhotoSource.LIBRARY)
        chat.send("   ")
        advanceUntilIdle()
        assertEquals("", server.post().str("text"))
        assertEquals(2, chat.state.value.messages.size)
    }

    @Test
    fun `a text turn has no photo key and its message has no photo marker`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(body = reply()) }
        val chat = chat(server)
        chat.send("Hoi")
        advanceUntilIdle()
        assertFalse("photo" in server.post().keys)
        assertFalse(chat.state.value.messages.first { it.role == ChatRole.USER }.photo)
    }

    @Test
    fun `nothing is sent without text and without a photo`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(body = reply()) }
        val chat = chat(server)
        chat.send("")
        advanceUntilIdle()
        assertEquals(0, server.seen.size)
    }

    @Test
    fun `Opnieuw sends the same photo again after a failed turn`() = runTest {
        var failing = true
        val server = PlanServer { _, _, _, _ -> if (failing) Answer(502, problem("COACH_FAILED")) else Answer(body = reply()) }
        val chat = chat(server)
        chat.attachPhoto(PhotoSource.LIBRARY)
        chat.send("pindakaas")
        advanceUntilIdle()
        assertEquals(ChatProblem.FAILED, chat.state.value.problem)
        assertTrue(chat.state.value.pendingPhoto)
        failing = false
        chat.retry()
        advanceUntilIdle()
        val posts = server.seen.filter { it.method == "POST" }
        assertEquals(2, posts.size)
        assertEquals("AAEC", (posts.last().obj()["photo"]?.jsonObject?.get("data") as JsonPrimitive).content)
        assertFalse(chat.state.value.pendingPhoto)
    }

    @Test
    fun `PHOTO_UNSUPPORTED gives the text back to the composer and drops the photo`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(422, problem("PHOTO_UNSUPPORTED")) }
        val chat = chat(server)
        chat.attachPhoto(PhotoSource.LIBRARY)
        chat.send("Wat is dit")
        advanceUntilIdle()
        assertEquals(ChatProblem.PHOTO_UNSUPPORTED, chat.state.value.problem)
        assertNull(chat.state.value.pending)
        assertEquals("Wat is dit", chat.takePrefill())
        assertNull(chat.photo.value)
    }

    @Test
    fun `PHOTO_INVALID is its own problem and attaching another photo clears it`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(400, problem("PHOTO_INVALID")) }
        val chat = chat(server)
        chat.attachPhoto(PhotoSource.LIBRARY)
        chat.send("")
        advanceUntilIdle()
        assertEquals(ChatProblem.PHOTO_INVALID, chat.state.value.problem)
        chat.attachPhoto(PhotoSource.LIBRARY)
        assertNull(chat.state.value.problem)
    }

    @Test
    fun `a stored photo turn is recognised after a timeout by its marker and the photo flag`() = runTest {
        var posted = false
        val stored = ApiJson.encodeToString(
            dev.garmincoach.mobile.api.CoachMessages.serializer(),
            dev.garmincoach.mobile.api.CoachMessages(listOf(ChatMessage(5, ChatRole.USER, "[foto] pindakaas", "2026-12-01T10:00:00Z", photo = true))),
        )
        val server = PlanServer { method, _, _, _ -> if (method == "POST") { posted = true; Answer(504, "") } else Answer(body = stored) }
        val chat = ChatStore(this, server.api(this), today = { "2026-12-01" }, language = { "nl" }, nowEpoch = { 0L }, photos = FakePhotoPicker())
        chat.attachPhoto(PhotoSource.LIBRARY)
        chat.send("pindakaas")
        advanceUntilIdle()
        assertTrue(posted)
        assertNull(chat.state.value.problem)
        assertNull(chat.state.value.pending)
        assertEquals(5L, chat.state.value.messages.single().id)
    }

    @Test
    fun `the photo marker is taken off a stored text and other text is left alone`() {
        assertEquals("pindakaas", FoodText.withoutPhotoMarker("[foto] pindakaas"))
        assertEquals("peanut butter", FoodText.withoutPhotoMarker("[photo] peanut butter"))
        assertEquals("", FoodText.withoutPhotoMarker("[foto]"))
        assertEquals("een foto van mij", FoodText.withoutPhotoMarker("een foto van mij"))
    }

    @Test
    fun `a message without the photo field decodes as no photo`() {
        val m = ApiJson.decodeFromString(ChatMessage.serializer(), """{"id":1,"role":"USER","text":"Hoi"}""")
        assertFalse(m.photo)
        val p = ApiJson.decodeFromString(ChatMessage.serializer(), """{"id":2,"role":"USER","text":"[foto] x","photo":true}""")
        assertTrue(p.photo)
    }
}
