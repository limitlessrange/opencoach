package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.JournalDayKey
import dev.garmincoach.mobile.api.JournalItem
import dev.garmincoach.mobile.api.StrengthRange
import dev.garmincoach.mobile.api.StrengthSettingsInput
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApiClientTest {
    private val requests = ConcurrentLog<HttpRequestData>()
    private val bodies = ConcurrentLog<String>()

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        GarminCoachApi("http://localhost:18381/", HttpClient(MockEngine { req ->
            requests += req
            bodies += req.body.toByteArray().decodeToString()
            handler(req)
        }))

    private fun MockRequestHandleScope.json(text: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(text, status, headersOf(HttpHeaders.ContentType, "application/json"))

    @Test
    fun `a GET goes to the server address without an Origin`() = runTest {
        val home = api { json(Fixtures.home) }.home()
        assertEquals("2026-11-22", home.date)
        val req = requests.single()
        assertEquals("http://localhost:18381/api/home", req.url.toString())
        assertEquals(HttpMethod.Get, req.method)
        assertNull(req.headers[HttpHeaders.Origin])
    }

    @Test
    fun `the dashboard of a given day asks with the date parameter`() = runTest {
        api { json(Fixtures.dashboardPast) }.dashboard("2026-10-01")
        assertEquals("http://localhost:18381/api/dashboard?date=2026-10-01", requests.single().url.toString())
    }

    @Test
    fun `a write sends the app Origin and a JSON body`() = runTest {
        val journal = api { json(Fixtures.journal) }.putJournalEntry(JournalDayKey.TODAY, JournalItem.SAUNA, time = "19:30")
        assertEquals(JournalItem.SAUNA, journal.today.entries.single().item)
        val req = requests.single()
        assertEquals(HttpMethod.Put, req.method)
        assertEquals("/api/journal/today/SAUNA", req.url.encodedPath)
        assertEquals("app://garmincoach", req.headers[HttpHeaders.Origin])
        assertTrue(req.body.contentType.toString().startsWith("application/json"))
        assertEquals("""{"time":"19:30","parts":[]}""", bodies.single())
    }

    @Test
    fun `the check-in write sends only the energy`() = runTest {
        api { json("""{"date":"2026-11-22","energy":4,"updatedAt":"2026-11-22T07:00:00Z"}""") }.putCheckin(4)
        assertEquals("/api/checkin/today", requests.single().url.encodedPath)
        assertEquals("""{"energy":4}""", bodies.single())
    }

    @Test
    fun `a DELETE sends the app Origin and no body`() = runTest {
        api { json(Fixtures.bodyPut) }.deleteBodyRating("knee-left")
        val req = requests.single()
        assertEquals(HttpMethod.Delete, req.method)
        assertEquals("/api/body/today/knee-left", req.url.encodedPath)
        assertEquals("app://garmincoach", req.headers[HttpHeaders.Origin])
        assertEquals("", bodies.single())
    }

    @Test
    fun `an error answer carries its status and ProblemDetail code`() = runTest {
        val e = assertFailsWith<ApiException> { api { json(Fixtures.workout404, HttpStatusCode.NotFound) }.workout(999999999) }
        assertEquals(ApiException.Kind.HTTP, e.kind)
        assertEquals(404, e.status)
        assertEquals("WORKOUT_NOT_FOUND", e.code)
    }

    @Test
    fun `an error answer without a body still has its status`() = runTest {
        val e = assertFailsWith<ApiException> { api { respondError(HttpStatusCode.BadGateway) }.home() }
        assertEquals(502, e.status)
        assertNull(e.code)
    }

    @Test
    fun `an unreadable success body is an invalid response`() = runTest {
        val e = assertFailsWith<ApiException> { api { json("""{"nope":true}""") }.home() }
        assertEquals(ApiException.Kind.INVALID_RESPONSE, e.kind)
    }

    @Test
    fun `no answer at all is a network error`() = runTest {
        val e = assertFailsWith<ApiException> { api { throw IllegalStateException("connection refused") }.syncStatus() }
        assertEquals(ApiException.Kind.NETWORK, e.kind)
        assertNull(e.status)
    }

    // ---- Strength (ADR 0015 section 5) ----

    private val adviceId = "UPDATE_WORKOUT:BENCH_PRESS.DUMBBELL_BENCH_PRESS:24801123073"

    @Test
    fun `the strength overview is a GET without an Origin`() = runTest {
        val o = api { json(Fixtures.adrStrengthOverview) }.strength()
        assertEquals(2, o.advice.size)
        val req = requests.single()
        assertEquals(HttpMethod.Get, req.method)
        assertEquals("http://localhost:18381/api/strength", req.url.toString())
        assertNull(req.headers[HttpHeaders.Origin])
    }

    @Test
    fun `an exercise asks for its range in days`() = runTest {
        val d = api { json(Fixtures.adrStrengthExercise) }.strengthExercise("BENCH_PRESS.DUMBBELL_BENCH_PRESS", StrengthRange.YEAR)
        assertEquals("BENCH_PRESS.DUMBBELL_BENCH_PRESS", d.exerciseKey)
        assertEquals("/api/strength/exercises/BENCH_PRESS.DUMBBELL_BENCH_PRESS", requests.single().url.encodedPath)
        assertEquals("365", requests.single().url.parameters["days"])
        assertEquals(listOf(90, 182, 365), StrengthRange.entries.map { it.days })
    }

    @Test
    fun `saving the settings is a PUT with the app Origin and the four numbers`() = runTest {
        api { json(Fixtures.adrStrengthExercise) }.putStrengthSettings("BENCH_PRESS.DUMBBELL_BENCH_PRESS", StrengthSettingsInput(8, 12, 3, 2.5))
        val req = requests.single()
        assertEquals(HttpMethod.Put, req.method)
        assertEquals("/api/strength/exercises/BENCH_PRESS.DUMBBELL_BENCH_PRESS/settings", req.url.encodedPath)
        assertEquals("app://garmincoach", req.headers[HttpHeaders.Origin])
        assertTrue(req.body.contentType.toString().startsWith("application/json"))
        assertEquals("""{"repLow":8,"repHigh":12,"sets":3,"stepKg":2.5}""", bodies.single())
    }

    @Test
    fun `resetting the settings is a DELETE with the app Origin and no body`() = runTest {
        api { json(Fixtures.adrStrengthExercise) }.deleteStrengthSettings("SQUAT")
        val req = requests.single()
        assertEquals(HttpMethod.Delete, req.method)
        assertEquals("/api/strength/exercises/SQUAT/settings", req.url.encodedPath)
        assertEquals("app://garmincoach", req.headers[HttpHeaders.Origin])
        assertEquals("", bodies.single())
    }

    @Test
    fun `done and dismiss are bodyless PUTs and undo is a DELETE each with the app Origin`() = runTest {
        val a = api { json(Fixtures.adrStrengthEmpty) }
        a.strengthAdviceDone(adviceId)
        a.strengthAdviceDismiss(adviceId)
        a.strengthAdviceUndo(adviceId)
        assertEquals(listOf(HttpMethod.Put, HttpMethod.Put, HttpMethod.Delete), requests.map { it.method })
        assertEquals(listOf("api", "strength", "advice", adviceId, "done"), requests[0].url.segments)
        assertEquals(listOf("api", "strength", "advice", adviceId, "dismiss"), requests[1].url.segments)
        assertEquals(listOf("api", "strength", "advice", adviceId), requests[2].url.segments)
        assertTrue(requests.all { it.headers[HttpHeaders.Origin] == "app://garmincoach" })
        assertTrue(bodies.all { it.isEmpty() })
    }

    // ---- Pain-aware coach (ADR 0016 section 5) ----

    @Test
    fun `the body suggestions are a GET without an Origin`() = runTest {
        val s = api { json(Fixtures.adrBodySuggestions) }.bodySuggestions()
        assertEquals(5, s.spots.size)
        val req = requests.single()
        assertEquals(HttpMethod.Get, req.method)
        assertEquals("http://localhost:18381/api/body/suggestions", req.url.toString())
        assertNull(req.headers[HttpHeaders.Origin])
    }

    @Test
    fun `the suggestions of one part are a GET with the part in the path`() = runTest {
        val p = api { json(Fixtures.adrBodySuggestionsPart) }.partSuggestions("lower-back")
        assertTrue(p.open)
        val req = requests.single()
        assertEquals(HttpMethod.Get, req.method)
        assertEquals("/api/body/suggestions/lower-back", req.url.encodedPath)
        assertNull(req.headers[HttpHeaders.Origin])
    }

    @Test
    fun `an exercise is a GET by its id`() = runTest {
        val e = api { json(Fixtures.adrBodyExercise) }.exercise("Seated_Floor_Hamstring_Stretch")
        assertEquals("Seated Floor Hamstring Stretch", e.name)
        val req = requests.single()
        assertEquals(HttpMethod.Get, req.method)
        assertEquals("/api/exercises/Seated_Floor_Hamstring_Stretch", req.url.encodedPath)
        assertNull(req.headers[HttpHeaders.Origin])
    }

    @Test
    fun `Gedaan is a PUT with the app Origin and the part as JSON body`() = runTest {
        val p = api { json(Fixtures.adrBodySuggestionsPart) }.exerciseDone("Hug_Knees_To_Chest", "lower-back")
        assertEquals("lower-back", p.part)
        val req = requests.single()
        assertEquals(HttpMethod.Put, req.method)
        assertEquals("/api/exercises/Hug_Knees_To_Chest/done", req.url.encodedPath)
        assertEquals("app://garmincoach", req.headers[HttpHeaders.Origin])
        assertTrue(req.body.contentType.toString().startsWith("application/json"))
        assertEquals("""{"part":"lower-back"}""", bodies.single())
    }

    @Test
    fun `undoing Gedaan is a DELETE with the app Origin the part as a query and no body`() = runTest {
        api { json(Fixtures.adrBodySuggestionsPart) }.undoExerciseDone("90_90_Hamstring", "knee-left")
        val req = requests.single()
        assertEquals(HttpMethod.Delete, req.method)
        assertEquals("/api/exercises/90_90_Hamstring/done", req.url.encodedPath)
        assertEquals("knee-left", req.url.parameters["part"])
        assertEquals("app://garmincoach", req.headers[HttpHeaders.Origin])
        assertEquals("", bodies.single())
    }

    @Test
    fun `a photo is read from the server address in front of the payload path`() = runTest {
        val bytes = byteArrayOf(1, 2, 3)
        val a = api { respond(bytes, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/jpeg")) }
        assertEquals("http://localhost:18381/api/exercises/Pyramid/photos/0", a.url("/api/exercises/Pyramid/photos/0"))
        assertEquals(bytes.toList(), a.photo("/api/exercises/Pyramid/photos/0").toList())
        val req = requests.single()
        assertEquals(HttpMethod.Get, req.method)
        assertEquals("http://localhost:18381/api/exercises/Pyramid/photos/0", req.url.toString())
        assertNull(req.headers[HttpHeaders.Origin])
    }

    @Test
    fun `an unknown exercise answers with its code`() = runTest {
        val e = assertFailsWith<ApiException> {
            api { json("""{"code":"UNKNOWN_EXERCISE"}""", HttpStatusCode.NotFound) }.exercise("Nope")
        }
        assertEquals(404, e.status)
        assertEquals("UNKNOWN_EXERCISE", e.code)
    }

    @Test
    fun `an unknown exercise and bad settings carry their ProblemDetail codes`() = runTest {
        val notFound = assertFailsWith<ApiException> {
            api { json("""{"status":404,"code":"UNKNOWN_EXERCISE"}""", HttpStatusCode.NotFound) }.strengthExercise("NOPE")
        }
        assertEquals(404, notFound.status)
        assertEquals("UNKNOWN_EXERCISE", notFound.code)
        val invalid = assertFailsWith<ApiException> {
            api { json("""{"status":400,"code":"INVALID_SETTINGS"}""", HttpStatusCode.BadRequest) }.putStrengthSettings("SQUAT", StrengthSettingsInput(12, 8, 3, 2.0))
        }
        assertEquals(400, invalid.status)
        assertEquals("INVALID_SETTINGS", invalid.code)
        val noAdvice = assertFailsWith<ApiException> {
            api { json("""{"status":404,"code":"NO_ADVICE"}""", HttpStatusCode.NotFound) }.strengthAdviceDone("x")
        }
        assertEquals("NO_ADVICE", noAdvice.code)
    }
}
