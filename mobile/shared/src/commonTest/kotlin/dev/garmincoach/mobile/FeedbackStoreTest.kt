package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.APP_ORIGIN
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.photo.PhotoAttachment
import dev.garmincoach.mobile.photo.PhotoResult
import dev.garmincoach.mobile.photo.PhotoSource
import dev.garmincoach.mobile.settings.KeyValueStore
import dev.garmincoach.mobile.state.AppStores
import dev.garmincoach.mobile.state.FeedbackError
import dev.garmincoach.mobile.state.FeedbackPage
import dev.garmincoach.mobile.state.FeedbackStore
import dev.garmincoach.mobile.state.LoadState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the feedback endpoints answer in a test, and what the app sent (`METHOD path body` per request, plus the Origin of each write). */
class FakeFeedbackServer {
    val log = ConcurrentLog<String>()
    val origins = ConcurrentLog<String?>()
    /** The ADR 0032 section 6 answer of `GET /api/feedback`. */
    var info = """{"available":true,"screenshots":true,"dailyLimit":5}"""
    var infoStatus = 200
    var postStatus = 204
    var postCode = "FEEDBACK_FAILED"
    var network = false

    fun api(scope: TestScope): GarminCoachApi = GarminCoachApi(
        "http://stub",
        HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(scope.testScheduler)
            addHandler { req ->
                val body = (req.body as? TextContent)?.text.orEmpty()
                log += "${req.method.value} ${req.url.encodedPath} $body".trimEnd()
                if (req.method != HttpMethod.Get) origins += req.headers[HttpHeaders.Origin]
                if (network) error("offline")
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                when {
                    req.url.encodedPath == "/api/feedback" && req.method == HttpMethod.Get ->
                        respond(if (infoStatus == 200) info else """{"code":"X"}""", HttpStatusCode.fromValue(infoStatus), json)
                    req.url.encodedPath == "/api/feedback" && req.method == HttpMethod.Post ->
                        if (postStatus == 204) respond("", HttpStatusCode.NoContent) else respond("""{"code":"$postCode"}""", HttpStatusCode.fromValue(postStatus), json)
                    else -> respond("""{"code":"NOT_FOUND"}""", HttpStatusCode.NotFound, json)
                }
            }
        })),
    )

    fun posts(): List<String> = log.filter { it.startsWith("POST /api/feedback") }

    /** The JSON object of the one POST. */
    fun postBody(): JsonObject = Json.parseToJsonElement(posts().single().removePrefix("POST /api/feedback ")).jsonObject
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FeedbackStoreTest {
    private val shot = PhotoAttachment("image/jpeg", "AAEC")

    private fun TestScope.store(server: FakeFeedbackServer = FakeFeedbackServer(), picker: FakePhotoPicker = FakePhotoPicker(next = PhotoResult.Picked(shot))) =
        FeedbackStore(this, server.api(this), picker) { "0.1.0 (1)" }

    @Test
    fun `the request carries text page appVersion and the screenshot and no other field`() = runTest {
        val server = FakeFeedbackServer()
        val s = store(server)
        s.info.reload()
        advanceUntilIdle()
        s.page.setRoute("today", "herstel")
        s.setText("  De HRV-kaart klopt niet.  ")
        s.pickScreenshot()
        s.send()
        advanceUntilIdle()
        val body = server.postBody()
        assertEquals(setOf("text", "page", "appVersion", "screenshot"), body.keys)
        assertEquals("De HRV-kaart klopt niet.", body.getValue("text").jsonPrimitive.content)
        assertEquals("today/herstel", body.getValue("page").jsonPrimitive.content)
        assertEquals("0.1.0 (1)", body.getValue("appVersion").jsonPrimitive.content)
        assertEquals(JsonObject(mapOf("mimeType" to JsonPrimitive("image/jpeg"), "data" to JsonPrimitive("AAEC"))), body.getValue("screenshot"))
        assertEquals(listOf<String?>(APP_ORIGIN), server.origins.toList())
    }

    @Test
    fun `without a screenshot the body has none and without a page the page is null`() = runTest {
        val server = FakeFeedbackServer()
        val s = store(server)
        s.setText("Hallo")
        s.send()
        advanceUntilIdle()
        val body = server.postBody()
        assertEquals(setOf("text", "page", "appVersion"), body.keys)
        assertEquals(JsonNull, body.getValue("page"))
    }

    @Test
    fun `the route memory never sends an argument`() = runTest {
        val server = FakeFeedbackServer()
        val s = store(server)
        s.page.set("workout:4711")
        assertEquals("workout", s.page.value)
        s.setText("Het schema")
        s.send()
        advanceUntilIdle()
        assertEquals("workout", server.postBody().getValue("page").jsonPrimitive.content)
        // The shell's own door: the argument of a route is dropped, except the domain of a Vandaag domain page.
        val page = FeedbackPage()
        page.setRoute("strength-exercise", "bench-press")
        assertEquals("strength-exercise", page.value)
        page.setRoute("today", "heal:knee")
        assertEquals("today", page.value)
        page.setRoute("today", "herstel:hrv")
        assertEquals("today/herstel", page.value)
        page.setRoute("day", "2026-12-01")
        assertEquals("day", page.value)
        page.set("Not A Key!")
        assertNull(page.value)
    }

    @Test
    fun `Versturen is blocked for an empty or blank text and sends nothing`() = runTest {
        val server = FakeFeedbackServer()
        val s = store(server)
        assertFalse(s.canSend())
        s.setText("   \n ")
        assertFalse(s.canSend())
        assertFalse(s.form.canSave.value)
        s.send()
        advanceUntilIdle()
        assertTrue(server.posts().isEmpty())
        s.setText("x")
        assertTrue(s.form.canSave.value)
    }

    @Test
    fun `the text stops at 2000 and a paste over it is cut there`() = runTest {
        val s = store()
        s.setText("a".repeat(1990) + "b".repeat(30))
        assertEquals(2000, s.text.value.length)
        // An emoji (two code units) that would straddle the end is not left half.
        s.setText("a".repeat(1999) + "😀")
        assertEquals(1999, s.text.value.length)
    }

    @Test
    fun `a 204 shows the sent state and clears the text and the screenshot`() = runTest {
        val server = FakeFeedbackServer()
        val s = store(server)
        s.setText("Dank")
        s.pickScreenshot()
        s.send()
        advanceUntilIdle()
        assertTrue(s.sent.value)
        assertEquals("", s.text.value)
        assertNull(s.screenshot.value)
        assertNull(s.error.value)
        assertFalse(s.form.dirty.value)
        assertFalse(s.canSend())
    }

    @Test
    fun `again clears the sent state and shows an empty form`() = runTest {
        val s = store()
        s.setText("Dank")
        s.send()
        advanceUntilIdle()
        s.again()
        assertFalse(s.sent.value)
        assertEquals("", s.text.value)
        s.setText("Nog een")
        assertTrue(s.canSend())
    }

    @Test
    fun `a 429 names the limit and keeps the text and the screenshot`() = runTest {
        val server = FakeFeedbackServer().apply { postStatus = 429; postCode = "FEEDBACK_DAILY_LIMIT" }
        val s = store(server)
        s.setText("Zesde")
        s.pickScreenshot()
        s.send()
        advanceUntilIdle()
        assertEquals(FeedbackError.FEEDBACK_DAILY_LIMIT, s.error.value)
        assertEquals("Zesde", s.text.value)
        assertEquals(shot, s.screenshot.value)
        assertFalse(s.sent.value)
        assertTrue(s.canSend())
    }

    @Test
    fun `a 502 and a network error are FEEDBACK_FAILED and keep both`() = runTest {
        val server = FakeFeedbackServer().apply { postStatus = 502; postCode = "FEEDBACK_FAILED" }
        val s = store(server)
        s.setText("Tekst")
        s.pickScreenshot()
        s.send()
        advanceUntilIdle()
        assertEquals(FeedbackError.FEEDBACK_FAILED, s.error.value)
        assertEquals("Tekst", s.text.value)
        assertEquals(shot, s.screenshot.value)
        server.postStatus = 204
        server.network = true
        s.send()
        advanceUntilIdle()
        assertEquals(FeedbackError.FEEDBACK_FAILED, s.error.value)
        assertEquals("Tekst", s.text.value)
        assertEquals(shot, s.screenshot.value)
    }

    @Test
    fun `a 403 DEMO_READ_ONLY reads not available in the demo and keeps the text`() = runTest {
        val server = FakeFeedbackServer().apply { postStatus = 403; postCode = "DEMO_READ_ONLY" }
        val s = store(server)
        s.setText("Tekst")
        s.send()
        advanceUntilIdle()
        assertEquals(FeedbackError.DEMO_READ_ONLY, s.error.value)
        assertEquals("Tekst", s.text.value)
        assertEquals("Niet beschikbaar in de demo.", dev.garmincoach.mobile.text.FeedbackText.error(FeedbackError.DEMO_READ_ONLY, 5, dev.garmincoach.mobile.i18n.Lang.NL))
        assertEquals("Versturen lukte niet. Je tekst staat er nog; probeer het straks opnieuw.", dev.garmincoach.mobile.text.FeedbackText.error(FeedbackError.FEEDBACK_FAILED, 5, dev.garmincoach.mobile.i18n.Lang.NL))
    }

    @Test
    fun `an unexpected status is FEEDBACK_FAILED too`() = runTest {
        val server = FakeFeedbackServer().apply { postStatus = 500; postCode = "BOOM" }
        val s = store(server)
        s.setText("Tekst")
        s.send()
        advanceUntilIdle()
        assertEquals(FeedbackError.FEEDBACK_FAILED, s.error.value)
    }

    @Test
    fun `a 503 says it is off and reads the availability again`() = runTest {
        val server = FakeFeedbackServer().apply { postStatus = 503; postCode = "FEEDBACK_UNAVAILABLE" }
        val s = store(server)
        s.info.reload()
        advanceUntilIdle()
        assertTrue(s.available())
        server.info = """{"available":false,"screenshots":false,"dailyLimit":5}"""
        s.setText("Tekst")
        s.send()
        advanceUntilIdle()
        assertEquals(FeedbackError.FEEDBACK_UNAVAILABLE, s.error.value)
        assertEquals("Tekst", s.text.value)
        assertFalse(s.available())
    }

    @Test
    fun `a 400 PHOTO_INVALID removes the screenshot and keeps the text`() = runTest {
        val server = FakeFeedbackServer().apply { postStatus = 400; postCode = "PHOTO_INVALID" }
        val s = store(server)
        s.setText("Tekst")
        s.pickScreenshot()
        s.send()
        advanceUntilIdle()
        assertEquals(FeedbackError.PHOTO_INVALID, s.error.value)
        assertNull(s.screenshot.value)
        assertEquals("Tekst", s.text.value)
    }

    @Test
    fun `an unreadable pick shows PHOTO_INVALID and attaches nothing`() = runTest {
        val s = store(picker = FakePhotoPicker(next = PhotoResult.Unreadable))
        s.pickScreenshot()
        assertEquals(FeedbackError.PHOTO_INVALID, s.error.value)
        assertNull(s.screenshot.value)
    }

    @Test
    fun `the screenshot is asked from the photo library only`() = runTest {
        val picker = FakePhotoPicker(next = PhotoResult.Picked(shot))
        val s = store(picker = picker)
        s.pickScreenshot()
        assertEquals(listOf(PhotoSource.LIBRARY), picker.asked)
        assertEquals(shot, s.screenshot.value)
    }

    @Test
    fun `a pick still being prepared blocks Versturen and a cancelled pick attaches nothing`() = runTest {
        val picker = FakePhotoPicker(next = PhotoResult.Picked(shot)).apply { hold = true }
        val s = store(picker = picker)
        s.setText("Tekst")
        s.pickScreenshot()
        assertTrue(s.preparing.value)
        assertFalse(s.canSend())
        picker.finish(PhotoResult.Cancelled)
        assertFalse(s.preparing.value)
        assertNull(s.screenshot.value)
        assertTrue(s.canSend())
    }

    @Test
    fun `typing again clears the error line and the field is read-only while sending`() = runTest {
        val server = FakeFeedbackServer().apply { postStatus = 502 }
        val s = store(server)
        s.setText("Tekst")
        s.send()
        assertTrue(s.sending.value)
        s.setText("anders")
        assertEquals("Tekst", s.text.value)
        advanceUntilIdle()
        assertEquals(FeedbackError.FEEDBACK_FAILED, s.error.value)
        s.setText("Tekst!")
        assertNull(s.error.value)
    }

    @Test
    fun `the entry is unavailable on any failure of the read`() = runTest {
        val server = FakeFeedbackServer().apply { infoStatus = 404 }
        val s = store(server)
        s.info.reload()
        advanceUntilIdle()
        assertFalse(s.available())
        assertTrue(s.info.state.value is LoadState.Data)
        server.infoStatus = 200
        server.network = true
        s.info.reload()
        advanceUntilIdle()
        assertFalse(s.available())
        server.network = false
        s.info.reload()
        advanceUntilIdle()
        assertTrue(s.available())
        assertTrue(s.screenshotsAllowed())
        assertEquals(5, s.dailyLimit())
    }

    @Test
    fun `no screenshot is offered when the server takes none`() = runTest {
        val server = FakeFeedbackServer().apply { info = """{"available":true,"screenshots":false,"dailyLimit":3}""" }
        val s = store(server)
        s.info.reload()
        advanceUntilIdle()
        assertTrue(s.available())
        assertFalse(s.screenshotsAllowed())
        assertEquals(3, s.dailyLimit())
    }

    @Test
    fun `dirty follows the text and the screenshot`() = runTest {
        val s = store()
        assertFalse(s.form.dirty.value)
        s.pickScreenshot()
        assertTrue(s.form.dirty.value)
        s.removeScreenshot()
        assertFalse(s.form.dirty.value)
        s.setText("x")
        assertTrue(s.form.dirty.value)
    }

    @Test
    fun `a screenshot is not attached while the info does not allow screenshots`() = runTest {
        val server = FakeFeedbackServer().apply { info = """{"available":true,"screenshots":false,"dailyLimit":5}""" }
        val s = store(server)
        s.info.reload()
        advanceUntilIdle()
        s.setText("Tekst")
        s.pickScreenshot()
        s.send()
        advanceUntilIdle()
        assertTrue(s.sent.value)
        assertFalse(server.postBody().containsKey("screenshot"), "no screenshot in the body")
    }

    @Test
    fun `the attached screenshot is dropped when the info stops allowing screenshots`() = runTest {
        val server = FakeFeedbackServer()
        val s = store(server)
        s.info.reload()
        advanceUntilIdle()
        s.pickScreenshot()
        assertTrue(s.form.dirty.value)
        server.info = """{"available":true,"screenshots":false,"dailyLimit":5}"""
        s.info.reload()
        advanceUntilIdle()
        assertNull(s.screenshot.value)
        assertFalse(s.form.dirty.value)
    }

    @Test
    fun `discard clears the text the screenshot the sent state and the error`() = runTest {
        val server = FakeFeedbackServer().apply { postStatus = 502 }
        val s = store(server)
        s.info.reload()
        advanceUntilIdle()
        s.setText("Tekst")
        s.pickScreenshot()
        s.send()
        advanceUntilIdle()
        assertEquals(FeedbackError.FEEDBACK_FAILED, s.error.value)
        s.discard()
        assertEquals("", s.text.value)
        assertNull(s.screenshot.value)
        assertNull(s.error.value)
        assertFalse(s.form.dirty.value)
        server.postStatus = 204
        s.setText("Dank")
        s.send()
        advanceUntilIdle()
        assertTrue(s.sent.value)
        s.discard()
        assertFalse(s.sent.value)
        assertEquals("", s.text.value)
    }

    @Test
    fun `an answer that arrives after the form was left does not fill the next form`() = runTest {
        val s = store()
        s.setText("Dank")
        s.send()
        s.discard()
        advanceUntilIdle()
        assertFalse(s.sent.value)
        assertEquals("", s.text.value)
    }

    @Test
    fun `the version is sent only when it matches the servers pattern`() = runTest {
        fun TestScope.sentVersion(version: String): kotlinx.serialization.json.JsonElement? {
            val server = FakeFeedbackServer()
            val s = FeedbackStore(this, server.api(this), FakePhotoPicker(next = PhotoResult.Cancelled)) { version }
            s.setText("Hallo")
            s.send()
            advanceUntilIdle()
            return server.postBody()["appVersion"]
        }
        assertEquals(JsonPrimitive("0.1.0 (1)"), sentVersion("0.1.0 (1)"))
        assertEquals(JsonNull, sentVersion(""))
        assertEquals(JsonNull, sentVersion("0.1.0\n(1)"))
        assertEquals(JsonNull, sentVersion("v".repeat(41)))
    }

    // ---- ADR 0032 section 12: a screenshot the person took offers feedback ----

    private val taken = PhotoAttachment("image/jpeg", "CAPTURE")

    private fun TestScope.ready(server: FakeFeedbackServer = FakeFeedbackServer()): FeedbackStore {
        val s = store(server)
        s.info.reload()
        advanceUntilIdle()
        return s
    }

    @Test
    fun `accepting the offer attaches the capture as the screenshot and sets the page`() = runTest {
        val s = ready()
        assertTrue(s.offerCapture(taken, "workout", "12345"))
        assertTrue(s.offered.value)
        assertNull(s.screenshot.value, "nothing is attached before the tap")
        assertTrue(s.acceptCapture())
        assertFalse(s.offered.value)
        assertEquals(taken, s.screenshot.value)
        assertEquals("workout", s.page.value, "the argument never reaches the page")
        assertTrue(s.form.dirty.value)
        advanceUntilIdle()
    }

    @Test
    fun `a Vandaag domain page keeps its domain as the page of the capture`() = runTest {
        val s = ready()
        s.offerCapture(taken, "today", "herstel:hrv")
        s.acceptCapture()
        assertEquals("today/herstel", s.page.value)
        advanceUntilIdle()
    }

    @Test
    fun `the accepted capture goes with the request as the screenshot`() = runTest {
        val server = FakeFeedbackServer()
        val s = ready(server)
        s.offerCapture(taken, "week", "")
        s.acceptCapture()
        s.setText("Dit klopt niet")
        s.send()
        advanceUntilIdle()
        val body = server.postBody()
        assertEquals(JsonPrimitive("week"), body["page"])
        assertEquals("CAPTURE", body["screenshot"]?.jsonObject?.get("data")?.jsonPrimitive?.content)
    }

    @Test
    fun `Niet nu drops the capture and nothing is attached`() = runTest {
        val s = ready()
        s.offerCapture(taken, "week", "")
        s.dropCapture()
        assertFalse(s.offered.value)
        assertFalse(s.acceptCapture())
        assertNull(s.screenshot.value)
        advanceUntilIdle()
    }

    @Test
    fun `the offer goes after eight seconds`() = runTest {
        val s = ready()
        s.offerCapture(taken, "week", "")
        testScheduler.advanceTimeBy(FeedbackStore.CAPTURE_OFFER_MS - 1)
        testScheduler.runCurrent()
        assertTrue(s.offered.value, "still there just before the eight seconds")
        testScheduler.advanceTimeBy(2)
        testScheduler.runCurrent()
        assertFalse(s.offered.value)
        assertFalse(s.acceptCapture())
        advanceUntilIdle()
    }

    @Test
    fun `the offer stays while VoiceOver runs`() = runTest {
        val s = ready()
        s.offerCapture(taken, "week", "", autoHide = false)
        testScheduler.advanceTimeBy(10 * FeedbackStore.CAPTURE_OFFER_MS)
        testScheduler.runCurrent()
        assertTrue(s.offered.value)
        assertTrue(s.acceptCapture())
        advanceUntilIdle()
    }

    @Test
    fun `a new capture replaces the one on offer and restarts the eight seconds`() = runTest {
        val s = ready()
        s.offerCapture(taken, "week", "")
        testScheduler.advanceTimeBy(6_000)
        testScheduler.runCurrent()
        s.offerCapture(PhotoAttachment("image/jpeg", "SECOND"), "days", "")
        testScheduler.advanceTimeBy(6_000)
        testScheduler.runCurrent()
        assertTrue(s.offered.value, "twelve seconds after the first but six after the second")
        s.acceptCapture()
        assertEquals("SECOND", s.screenshot.value?.data)
        assertEquals("days", s.page.value)
        advanceUntilIdle()
    }

    @Test
    fun `the offer is dropped when the info stops allowing screenshots`() = runTest {
        val server = FakeFeedbackServer()
        val s = ready(server)
        s.offerCapture(taken, "week", "", autoHide = false)
        server.info = """{"available":true,"screenshots":false,"dailyLimit":5}"""
        s.info.reload()
        advanceUntilIdle()
        assertFalse(s.offered.value)
        assertFalse(s.acceptCapture())
        assertNull(s.screenshot.value)
    }

    @Test
    fun `accepting after the info stopped allowing screenshots drops the capture`() = runTest {
        val server = FakeFeedbackServer()
        val s = ready(server)
        s.offerCapture(taken, "week", "", autoHide = false)
        server.info = """{"available":false,"screenshots":false,"dailyLimit":5}"""
        s.info.reload()
        advanceUntilIdle()
        assertFalse(s.acceptCapture())
        assertNull(s.screenshot.value)
        assertFalse(s.form.dirty.value)
    }

    @Test
    fun `discard drops a capture that is still on offer`() = runTest {
        val s = ready()
        s.offerCapture(taken, "week", "")
        s.discard()
        assertFalse(s.offered.value)
        assertFalse(s.acceptCapture())
        advanceUntilIdle()
    }

    @Test
    fun `a screenshot while the form is on top is ignored`() = runTest {
        val s = ready()
        assertFalse(s.captureWanted(formOnTop = true))
        assertFalse(s.offerCapture(taken, "settings-feedback", "", formOnTop = true))
        assertFalse(s.offered.value)
        assertTrue(s.captureWanted(formOnTop = false))
    }

    @Test
    fun `a screenshot is ignored while feedback is not available or screenshots are off`() = runTest {
        val before = store()
        assertFalse(before.captureWanted(formOnTop = false), "before the info was read")
        assertFalse(before.offerCapture(taken, "week", ""))
        assertFalse(before.offered.value)
        val off = FakeFeedbackServer().apply { info = """{"available":true,"screenshots":false,"dailyLimit":5}""" }
        val s = ready(off)
        assertFalse(s.captureWanted(formOnTop = false))
        assertFalse(s.offerCapture(taken, "week", ""))
        val gone = FakeFeedbackServer().apply { info = """{"available":false,"screenshots":true,"dailyLimit":5}""" }
        assertFalse(ready(gone).captureWanted(formOnTop = false))
    }

    @Test
    fun `an ignored screenshot also takes the offer that was showing`() = runTest {
        val s = ready()
        s.offerCapture(taken, "week", "")
        assertFalse(s.offerCapture(taken, "settings-feedback", "", formOnTop = true))
        assertFalse(s.offered.value)
        advanceUntilIdle()
    }

    @Test
    fun `new app stores after a logout hold no offer`() = runTest {
        val server = FakeFeedbackServer()
        val first = AppStores(this, server.api(this))
        first.feedback.info.reload()
        advanceUntilIdle()
        first.feedback.offerCapture(taken, "week", "")
        val second = AppStores(this, server.api(this))
        assertFalse(second.feedback.offered.value)
        assertFalse(second.feedback.acceptCapture())
        first.feedback.dropCapture()
        advanceUntilIdle()
    }

    @Test
    fun `the form that opens over another form gives the bar back when it goes`() = runTest {
        val s = ready()
        val registry = dev.garmincoach.mobile.state.FormRegistry()
        val under = FeedbackStore(this, FakeFeedbackServer().api(this), FakePhotoPicker(next = PhotoResult.Cancelled)).form
        registry.register(under)
        registry.register(s.form)
        assertTrue(registry.active.value === s.form)
        registry.unregister(s.form)
        assertTrue(registry.active.value === under)
        registry.unregister(under)
        assertNull(registry.active.value)
    }

    @Test
    fun `a form unregistered while it is not on top never becomes active again`() = runTest {
        val s = ready()
        val registry = dev.garmincoach.mobile.state.FormRegistry()
        val under = FeedbackStore(this, FakeFeedbackServer().api(this), FakePhotoPicker(next = PhotoResult.Cancelled)).form
        registry.register(under)
        registry.register(s.form)
        registry.unregister(under)
        assertTrue(registry.active.value === s.form)
        registry.unregister(s.form)
        assertNull(registry.active.value)
    }

    @Test
    fun `the feedback form appearing by any route drops the offer`() = runTest {
        val s = ready()
        s.offerCapture(taken, "week", "", autoHide = false)
        s.formShown()
        assertFalse(s.offered.value)
        assertFalse(s.acceptCapture())
        assertNull(s.screenshot.value)
    }

    @Test
    fun `a second set of app stores does not share the draft of the first`() = runTest {
        val server = FakeFeedbackServer()
        val first = AppStores(this, server.api(this))
        first.feedback.setText("Hallo")
        val second = AppStores(this, server.api(this))
        assertEquals("", second.feedback.text.value)
        assertFalse(second.feedback.available())
        assertNull(second.feedback.page.value)
    }
}

/** ADR 0032 section 7: the text and the screenshot are in memory only. A store that counts every write of the device preferences. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FeedbackStorageTest {
    private class CountingStore : KeyValueStore {
        val writes = mutableListOf<String>()
        override fun keys(): Set<String> = emptySet()
        override fun get(key: String): String? = null
        override fun set(key: String, value: String) { writes += key }
    }

    @Test
    fun `a full send with a screenshot writes nothing to the device preferences`() = runTest {
        val server = FakeFeedbackServer()
        val prefs = CountingStore()
        val stores = AppStores(
            this, server.api(this), prefs = prefs,
            photos = FakePhotoPicker(next = PhotoResult.Picked(PhotoAttachment("image/jpeg", "AAEC"))),
        )
        val before = prefs.writes.size
        stores.feedback.info.reload()
        advanceUntilIdle()
        stores.feedback.page.setRoute("today", "herstel")
        stores.feedback.setText("Een lange tekst met een screenshot erbij")
        stores.feedback.pickScreenshot()
        stores.feedback.send()
        advanceUntilIdle()
        assertTrue(stores.feedback.sent.value)
        assertEquals(1, server.posts().size)
        assertEquals(emptyList(), prefs.writes.drop(before), "writes during the send")
    }
}
