package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.BodyResponse
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.FunctionsView
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.GarminMode
import dev.garmincoach.mobile.api.ManualWorkoutList
import dev.garmincoach.mobile.api.PlanIntensity
import dev.garmincoach.mobile.api.PlannedKind
import dev.garmincoach.mobile.api.Status
import dev.garmincoach.mobile.api.SyncStatus
import dev.garmincoach.mobile.api.TargetNeeds
import dev.garmincoach.mobile.api.TargetSource
import dev.garmincoach.mobile.api.WeightResponse
import dev.garmincoach.mobile.api.WeightSource
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.noGarmin
import dev.garmincoach.mobile.i18n.v3
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.ManualWorkoutDraft
import dev.garmincoach.mobile.state.ManualWorkoutForm
import dev.garmincoach.mobile.state.ManualWeightEntry
import dev.garmincoach.mobile.text.NoGarminText
import dev.garmincoach.mobile.text.StatusText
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the manual endpoints answer and what the app sent (`METHOD path body`). */
private class FakeManualServer(var status: Int = 200, var code: String = "", var field: String = "") {
    val log = ConcurrentLog<String>()

    fun api(scope: TestScope): GarminCoachApi = GarminCoachApi(
        "http://stub",
        HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(scope.testScheduler)
            addHandler { req ->
                log += "${req.method.value} ${req.url.encodedPath} ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                if (status != 200) respond("""{"code":"$code","field":"$field"}""", HttpStatusCode.fromValue(status), json)
                else if (req.url.encodedPath.startsWith("/api/workouts/manual")) respond(
                    """{"id":9,"date":"2026-12-05","kind":"RUN","title":null,"minutes":35,"intensity":"NORMAL","distanceKm":null,"planItem":null,"createdAt":"2026-12-05T09:14:03Z"}""",
                    HttpStatusCode.OK, json,
                )
                else respond("""{"date":"2026-12-05","kg":81.0}""", HttpStatusCode.OK, json)
            }
        })),
    )
}

/** ADR 0033 O3: the contract fixtures, the headline table of section 5.2, the E10 field words and the manual forms. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class NoGarminTest {
    private val strict = Json { ignoreUnknownKeys = false }
    private val lenient = Json { ignoreUnknownKeys = true }
    private val today = "2026-12-05"

    @Test
    fun `every ADR 0033 fixture decodes strictly`() {
        listOf(
            Fixtures.adr33StatusCheckinNone, Fixtures.adr33StatusCheckinEnergy1, Fixtures.adr33StatusCheckinEnergy2, Fixtures.adr33StatusCheckinEnergy3,
            Fixtures.adr33StatusCheckinEnergy4, Fixtures.adr33StatusCheckinPainBad, Fixtures.adr33StatusCheckinSpotNoCheckin,
        ).forEach { strict.decodeFromString<Status>(it) }
        listOf(Fixtures.adr33FoodBodyTarget, Fixtures.adr33FoodTargetNeedsBody, Fixtures.adr33FoodTargetNeedsWeight).forEach { strict.decodeFromString<FoodDay>(it) }
        listOf(Fixtures.adr33FunctionsNone, Fixtures.adr33FunctionsPending, Fixtures.adr33FunctionsWaiting, Fixtures.adr33FunctionsConnectedEvidence).forEach { strict.decodeFromString<FunctionsView>(it) }
        strict.decodeFromString<ManualWorkoutList>(Fixtures.adr33ManualWorkoutsList)
        strict.decodeFromString<BodyResponse>(Fixtures.adr33FoodBody)
        strict.decodeFromString<WeightResponse>(Fixtures.adr33WeightManualPoints)
        strict.decodeFromString<SyncStatus>(Fixtures.adr33SyncStatusBackfill)
    }

    @Test
    fun `the fixtures carry the new codes and none decodes to UNKNOWN`() {
        assertEquals(TargetSource.BODY, strict.decodeFromString<FoodDay>(Fixtures.adr33FoodBodyTarget).target?.source)
        assertEquals(TargetNeeds.BODY, strict.decodeFromString<FoodDay>(Fixtures.adr33FoodTargetNeedsBody).targetNeeds)
        assertEquals(TargetNeeds.WEIGHT, strict.decodeFromString<FoodDay>(Fixtures.adr33FoodTargetNeedsWeight).targetNeeds)
        assertEquals(GarminMode.NONE, strict.decodeFromString<FunctionsView>(Fixtures.adr33FunctionsNone).garmin)
        assertTrue(strict.decodeFromString<WeightResponse>(Fixtures.adr33WeightManualPoints).points.any { it.source == WeightSource.MANUAL })
    }

    @Test
    fun `an unknown target source and an unknown mode decode to UNKNOWN`() {
        val day = lenient.decodeFromString<FoodDay>(Fixtures.adr33FoodBodyTarget.replace("\"BODY\"", "\"FUTURE\""))
        assertEquals(TargetSource.UNKNOWN, day.target?.source)
        val view = lenient.decodeFromString<FunctionsView>(Fixtures.adr33FunctionsNone.replace("\"NONE\"", "\"FUTURE\""))
        assertEquals(GarminMode.UNKNOWN, view.garmin)
        // The mode on show reads UNKNOWN, loading and an error as CONNECTED: nothing is hidden.
        assertEquals(GarminMode.CONNECTED, NoGarminText.mode(LoadState.Data(view)))
        assertEquals(GarminMode.CONNECTED, NoGarminText.mode(LoadState.Loading))
    }

    private fun status(json: String) = strict.decodeFromString<Status>(json)

    @Test
    fun `no check-in asks the question and a good energy says so in the words of section 13`() {
        val ng = Lang.NL.noGarmin
        assertEquals(ng["nog.ask.s1"] to ng["nog.ask.s2"], StatusText.checkinHeadline(status(Fixtures.adr33StatusCheckinNone), Lang.NL))
        assertEquals(ng["nog.ok.s1"] to ng["nog.good.s2"], StatusText.checkinHeadline(status(Fixtures.adr33StatusCheckinEnergy3), Lang.NL))
        assertEquals(ng["nog.good.s1"] to ng["nog.good.s2"], StatusText.checkinHeadline(status(Fixtures.adr33StatusCheckinEnergy4), Lang.NL))
    }

    @Test
    fun `a low energy or a pain with a bad rest keeps the lead of its own call`() {
        listOf(Fixtures.adr33StatusCheckinEnergy1, Fixtures.adr33StatusCheckinEnergy2, Fixtures.adr33StatusCheckinPainBad).forEach {
            val s = status(it)
            assertTrue(StatusText.isCheckin(s))
            assertNull(StatusText.checkinHeadline(s, Lang.NL))
        }
    }

    @Test
    fun `under a check-in call the verdict never says night pending or learning and carries the honest line`() {
        // A5: the asking headline (no check-in yet, no level) has no honest line; NoGarminFixTest covers it.
        listOf(Fixtures.adr33StatusCheckinEnergy4, Fixtures.adr33StatusCheckinPainBad).forEach {
            val v = StatusText.verdict(status(it), Lang.NL, emptyList(), planned = true, noGarmin = true)
            assertEquals(Lang.NL.noGarmin["nog.honest"], v.honest)
            // "Advies volgt" is the answer before any check-in (no level yet); with a call it is never the night-pending outline.
            if (v.stair.step > 0) assertFalse(v.stair.word == Lang.NL.v3.adviceFollows)
        }
    }

    @Test
    fun `a CONNECTED verdict has no honest line`() {
        val v = StatusText.verdict(lenient.decodeFromString<Status>(Fixtures.status), Lang.NL, emptyList(), planned = true, noGarmin = false)
        assertNull(v.honest)
    }

    @Test
    fun `every 400 field maps to its word and an unknown field to none`() {
        assertEquals("nog.weight.error.kg", NoGarminText.weightErrorKey("kg"))
        assertEquals("nog.error.date", NoGarminText.weightErrorKey("date"))
        assertNull(NoGarminText.weightErrorKey("other"))
        mapOf(
            "date" to "nog.error.date", "kind" to "nog.workout.error.kind", "intensity" to "nog.workout.error.intensity", "minutes" to "nog.workout.error.minutes",
            "distanceKm" to "nog.workout.error.distance", "title" to "nog.workout.error.title", "planItem" to "nog.workout.error.planItem",
        ).forEach { (field, key) -> assertEquals(key, NoGarminText.workoutErrorKey(field)) }
        assertEquals("nog.body.error.height", NoGarminText.bodyErrorKey("BODY_INVALID", "heightCm"))
        assertEquals("nog.body.error.birthYear", NoGarminText.bodyErrorKey("BODY_INVALID", "birthYear"))
        assertEquals("nog.body.error.activity", NoGarminText.bodyErrorKey("BODY_INVALID", "activity"))
        assertEquals("nog.body.error.BODY_UNDER_18", NoGarminText.bodyErrorKey("BODY_UNDER_18", null))
        assertEquals("birthYear", NoGarminText.bodyField("BODY_UNDER_18", null))
        // `sex` cannot occur from these clients (E15): no word.
        assertNull(NoGarminText.bodyErrorKey("BODY_INVALID", "sex"))
    }

    private fun TestScope.workoutForm(server: FakeManualServer, edit: dev.garmincoach.mobile.api.ManualWorkout? = null, planItem: Long? = null, events: MutableList<String>): ManualWorkoutForm =
        ManualWorkoutForm(
            this, server.api(this), today, edit, null, planItem,
            onSaved = { events += "saved" }, onConnected = { events += "connected" }, onGone = { events += "gone" },
        )

    private val valid = ManualWorkoutDraft(PlannedKind.RUN, today, "35", PlanIntensity.NORMAL, "5,2", "")

    @Test
    fun `an empty sheet tells each missing field and sends nothing`() = runTest {
        val server = FakeManualServer()
        val events = mutableListOf<String>()
        val f = workoutForm(server, events = events)
        f.save {}
        advanceUntilIdle()
        assertEquals(setOf("kind", "minutes", "intensity"), f.fieldErrors.value.keys)
        assertTrue(server.log.toList().isEmpty())
    }

    @Test
    fun `a date outside the last 31 days is refused before a request`() = runTest {
        val server = FakeManualServer()
        val f = workoutForm(server, events = mutableListOf())
        f.set(valid.copy(date = "2026-10-01"))
        f.save {}
        advanceUntilIdle()
        assertEquals("nog.error.date", f.fieldErrors.value["date"])
        assertTrue(server.log.toList().isEmpty())
    }

    @Test
    fun `a saved sheet posts with the plan item and the distance`() = runTest {
        val server = FakeManualServer()
        val events = mutableListOf<String>()
        val f = workoutForm(server, planItem = 7L, events = events)
        f.set(valid)
        var done = false
        f.save { done = true }
        advanceUntilIdle()
        assertTrue(done)
        assertEquals(listOf("saved"), events)
        val post = server.log.toList().single()
        assertTrue(post.startsWith("POST /api/workouts/manual "), post)
        assertTrue("\"planItem\":7" in post && "\"distanceKm\":5.2" in post, post)
    }

    @Test
    fun `a 409 leaves the sheet and hides the field`() = runTest {
        val server = FakeManualServer(409, "GARMIN_CONNECTED")
        val events = mutableListOf<String>()
        val f = workoutForm(server, events = events)
        f.set(valid)
        var done = false
        f.save { done = true }
        advanceUntilIdle()
        assertEquals(listOf("connected"), events)
        assertTrue(done)
        assertTrue(f.fieldErrors.value.isEmpty())
    }

    @Test
    fun `a 400 field from the server lands under that field`() = runTest {
        val server = FakeManualServer(400, "WORKOUT_INVALID", "minutes")
        val f = workoutForm(server, events = mutableListOf())
        f.set(valid)
        f.save {}
        advanceUntilIdle()
        assertEquals("nog.workout.error.minutes", f.fieldErrors.value["minutes"])
    }

    @Test
    fun `a 404 on an edit says the training is gone and leaves`() = runTest {
        val server = FakeManualServer(404, "MANUAL_WORKOUT_NOT_FOUND")
        val events = mutableListOf<String>()
        val existing = strict.decodeFromString<ManualWorkoutList>(Fixtures.adr33ManualWorkoutsList).workouts.first()
        val f = workoutForm(server, edit = existing, events = events)
        f.set(f.draft.value.copy(minutes = "40"))
        var done = false
        f.save { done = true }
        advanceUntilIdle()
        assertEquals(listOf("gone"), events)
        assertTrue(done)
    }

    @Test
    fun `a weigh-in outside the last 31 days is refused before a request`() = runTest {
        val server = FakeManualServer()
        var changed = 0
        val entry = ManualWeightEntry(this, server.api(this), { today }, onChanged = { changed++ }, onConnected = {})
        entry.setKg("81,4")
        entry.setDate("2026-10-01")
        entry.save()
        advanceUntilIdle()
        assertEquals("date", entry.error.value?.field)
        assertTrue(server.log.toList().isEmpty())
        assertEquals(0, changed)
    }

    @Test
    fun `a good weigh-in is sent once and read again`() = runTest {
        val server = FakeManualServer()
        var changed = 0
        val entry = ManualWeightEntry(this, server.api(this), { today }, onChanged = { changed++ }, onConnected = {})
        entry.setKg("81,4")
        entry.save()
        advanceUntilIdle()
        assertEquals(1, server.log.toList().size)
        assertTrue(server.log.toList().single().startsWith("PUT /api/weight/manual/2026-12-05 "))
        assertEquals(1, changed)
        assertTrue(entry.saved.value)
    }
}
