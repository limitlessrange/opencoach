package dev.opencoach.mobile

import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.FitOk
import dev.opencoach.mobile.api.FloorBasis
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.api.ManualWorkoutList
import dev.opencoach.mobile.api.Phase
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.TargetHistoryDay
import dev.opencoach.mobile.api.TargetSource
import dev.opencoach.mobile.api.VerloopWeek
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.settings.TodayPrefs
import dev.opencoach.mobile.state.BodyDraft
import dev.opencoach.mobile.state.FunctionsStore
import dev.opencoach.mobile.state.Loader
import dev.opencoach.mobile.state.ManualStore
import dev.opencoach.mobile.state.ManualWeightEntry
import dev.opencoach.mobile.state.ManualWorkoutDraft
import dev.opencoach.mobile.state.parseKg
import dev.opencoach.mobile.state.tenthsHalfUp
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.VerloopText
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The server of these tests: each request is logged as `METHOD path body`; [answers] maps `METHOD path-prefix` to a status and a body
 * (the first matching prefix wins); anything else is a 200 with [fallback].
 */
private class RouteServer(private val answers: Map<String, Pair<Int, String>>, private val fallback: String = "{}") {
    val log = ConcurrentLog<String>()

    fun api(scope: TestScope): OpenCoachApi = OpenCoachApi(
        "http://stub",
        HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(scope.testScheduler)
            addHandler { req ->
                val line = "${req.method.value} ${req.url.encodedPath}"
                log += "$line ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                val hit = answers.entries.firstOrNull { line.startsWith(it.key) }?.value
                if (hit != null) respond(hit.second, HttpStatusCode.fromValue(hit.first), json)
                else respond(fallback, HttpStatusCode.OK, json)
            }
        })),
    )

    fun count(prefix: String): Int = log.toList().count { it.startsWith(prefix) }
}

/** ADR 0033 O3 fix round (docs/design/onboarding/o3-fixes.md): the shared rules behind B2-B7, A2, A5 and A13. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class NoGarminFixTest {
    private val strict = Json { ignoreUnknownKeys = false }
    private val lenient = Json { ignoreUnknownKeys = true }
    private val today = "2026-12-05"
    private val conflict = 409 to """{"code":"GARMIN_CONNECTED"}"""
    private val broken = 500 to """{"code":"INTERNAL"}"""

    private fun status(json: String) = lenient.decodeFromString<Status>(json)
    private fun plain(s: String) = s.replace(Char(0xA0), ' ')

    // ---- B3 (E35): floorBasis and "Zo leert het" ----

    @Test
    fun `floorBasis BODY reads the body floor line`() {
        val target = strict.decodeFromString<FoodDay>(Fixtures.adr33FoodBodyTarget).target
        assertNotNull(target)
        assertEquals(FloorBasis.BODY, target.floorBasis)
        assertEquals("target.floorNote.BODY", FoodText.floorNoteKey(target))
    }

    @Test
    fun `a missing or unknown floorBasis says the Garmin floor line`() {
        val missing = lenient.decodeFromString<FoodDay>(Fixtures.adr33FoodBodyTarget.replace(",\n    \"floorBasis\" : \"BODY\"", "")).target
        assertNotNull(missing)
        assertNull(missing.floorBasis)
        assertEquals("target.floorNote", FoodText.floorNoteKey(missing))
        val unknown = lenient.decodeFromString<FoodDay>(Fixtures.adr33FoodBodyTarget.replace("\"floorBasis\" : \"BODY\"", "\"floorBasis\" : \"FUTURE\"")).target
        assertNotNull(unknown)
        assertEquals(FloorBasis.UNKNOWN, unknown.floorBasis)
        assertEquals("target.floorNote", FoodText.floorNoteKey(unknown))
        val none = lenient.decodeFromString<FoodDay>(Fixtures.adr33FoodBodyTarget.replace("\"floorBasis\" : \"BODY\"", "\"floorBasis\" : \"NONE\"")).target
        assertNotNull(none)
        assertEquals("target.floorNote.NONE", FoodText.floorNoteKey(none))
    }

    @Test
    fun `without a Garmin the learn lines send the person to Gewicht and never name Garmin`() {
        val target = strict.decodeFromString<FoodDay>(Fixtures.adr33FoodBodyTarget).target
        listOf(Lang.NL, Lang.EN).forEach { lang ->
            val lines = FoodText.learnLines(target, null, lang, mode = GarminMode.NONE).map(::plain)
            assertTrue(plain(lang.food["target.learn.weight.manual"]) in lines, lines.toString())
            assertTrue(plain(lang.food["target.floorNote.BODY"]) in lines, lines.toString())
            assertTrue(lines.none { "Garmin" in it }, lines.toString())
        }
        // With a Garmin the weight line stays the Garmin Connect one.
        val connected = FoodText.learnLines(target, null, Lang.NL, mode = GarminMode.CONNECTED).map(::plain)
        assertTrue(plain(Lang.NL.food["target.learn.weight"]) in connected, connected.toString())
    }

    @Test
    fun `without a Garmin only the GARMIN expenditure is hidden`() {
        val days = listOf(
            TargetHistoryDay("2026-12-01", expenditureKcal = 2400.0, source = TargetSource.ADAPTIVE),
            TargetHistoryDay("2026-12-02", expenditureKcal = 2300.0, source = TargetSource.GARMIN),
            TargetHistoryDay("2026-12-03", expenditureKcal = 2138.0, source = TargetSource.BODY),
        )
        // E47 (o3-fixes-2 C5): ADAPTIVE is learned from the person's own intake and weigh-ins, so it is drawn in every mode.
        assertEquals(listOf(2400.0, null, 2138.0), FoodText.chartExpenditure(days, GarminMode.NONE).map { it.expenditureKcal })
        assertEquals(listOf(2400.0, null, 2138.0), FoodText.chartExpenditure(days, null).map { it.expenditureKcal }, "a mode not known yet hides Garmin's too")
        assertEquals(listOf(2400.0, 2300.0, 2138.0), FoodText.chartExpenditure(days, GarminMode.CONNECTED).map { it.expenditureKcal })
        // A source this app cannot place is drawn (as the web hides only GARMIN).
        val unknown = listOf(TargetHistoryDay("2026-12-01", expenditureKcal = 2200.0, source = TargetSource.UNKNOWN), TargetHistoryDay("2026-12-02", expenditureKcal = 2300.0))
        assertEquals(listOf(2200.0, 2300.0), FoodText.chartExpenditure(unknown, GarminMode.NONE).map { it.expenditureKcal })
    }

    // ---- B4 (E36), B6 (E38), A2, A5 and E37: the CHECKIN verdict ----

    @Test
    fun `the BODY lead uses the verb row of its kind`() {
        assertEquals("Je rechterkuit doet pijn", StatusText.bodyIs("rechterkuit", BodyKind.PAIN, Lang.NL))
        assertEquals("Je rechterkuit heeft spierpijn", StatusText.bodyIs("rechterkuit", BodyKind.SORE, Lang.NL))
        assertEquals("Je rechterkuit is stijf", StatusText.bodyIs("rechterkuit", BodyKind.STIFF, Lang.NL))
        assertEquals("Your right calf hurts", StatusText.bodyIs("right calf", BodyKind.PAIN, Lang.EN))
        val v = StatusText.verdict(status(Fixtures.adr33StatusCheckinPainBad), Lang.NL, emptyList(), noGarmin = true)
        val s1 = plain(v.sentence1.orEmpty())
        assertTrue(s1.startsWith("Je linkerknie doet pijn, dag 1"), s1)
    }

    @Test
    fun `under a CHECKIN call Fits ignores the night gate and keeps the rest row`() {
        val painBad = status(Fixtures.adr33StatusCheckinPainBad)
        val rows = StatusText.fits(painBad, Lang.NL)
        assertEquals(listOf(Lang.NL.v3.fitsAvoid), rows.map { it.label })
        assertTrue(Lang.NL.v3.restAvoid.lowercase() in rows.single().text.joinToString("") { it.text }.lowercase())
    }

    /** ADR 0048 R20: a REST call of the Garmin kind has the one restAvoid line and no PATTERN rows; under CHECKIN the PATTERN rows stay. */
    private fun restWithPattern(basis: dev.opencoach.mobile.api.CallBasis): Status {
        val s = status(Fixtures.adr33StatusCheckinPainBad)
        val pattern = dev.opencoach.mobile.api.FitAvoid("running", dev.opencoach.mobile.api.Intensity.HARD, dev.opencoach.mobile.api.AvoidBecause.PATTERN, "knee-left", BodyKind.PAIN)
        return s.copy(
            night = dev.opencoach.mobile.api.Night(dev.opencoach.mobile.api.NightStatus.IN),
            verdict = s.verdict.copy(call = s.verdict.call.copy(basis = basis), fits = s.verdict.fits.copy(avoid = listOf(pattern))),
        )
    }

    @Test
    fun `a REST call of the Garmin kind has one restAvoid line and no PATTERN rows`() {
        val text = StatusText.fits(restWithPattern(dev.opencoach.mobile.api.CallBasis.GARMIN), Lang.NL).single().text.joinToString("") { it.text }
        assertEquals(Lang.NL.v3.restAvoid.replaceFirstChar { it.uppercase() }, text)
    }

    @Test
    fun `a REST call under CHECKIN keeps its PATTERN rows`() {
        val text = StatusText.fits(restWithPattern(dev.opencoach.mobile.api.CallBasis.CHECKIN), Lang.NL).single().text.joinToString("") { it.text }
        assertTrue(text.startsWith("Hardlopen"), text)
        assertTrue(Lang.NL.v3.restAvoid in text, text)
    }

    @Test
    fun `an evening CHECKIN call shows its fits and no night rows`() {
        val s = status(Fixtures.adr33StatusCheckinEnergy4).let { it.copy(phase = Phase.EVENING, verdict = it.verdict.copy(fits = it.verdict.fits.copy(ok = listOf(FitOk("running"))))) }
        val labels = StatusText.fits(s, Lang.NL).map { it.label }
        assertEquals(listOf(Lang.NL.v3.fitsOk), labels)
    }

    @Test
    fun `the honest line belongs to a call and not to the asking headline`() {
        assertNull(StatusText.verdict(status(Fixtures.adr33StatusCheckinNone), Lang.NL, emptyList(), noGarmin = true).honest)
        listOf(Fixtures.adr33StatusCheckinEnergy4, Fixtures.adr33StatusCheckinPainBad, Fixtures.adr33StatusCheckinEnergy1).forEach {
            assertEquals(Lang.NL.noGarmin["nog.honest"], StatusText.verdict(status(it), Lang.NL, emptyList(), noGarmin = true).honest)
        }
        assertNull(StatusText.verdict(status(Fixtures.status), Lang.NL, emptyList()).honest)
    }

    @Test
    fun `a CHECKIN call has no Gereedheid row and a GARMIN call keeps it`() {
        listOf(Fixtures.adr33StatusCheckinNone, Fixtures.adr33StatusCheckinEnergy4).forEach {
            assertFalse(StatusText.verdict(status(it), Lang.NL, emptyList(), noGarmin = false).readinessShown)
        }
        assertTrue(StatusText.verdict(status(Fixtures.status), Lang.NL, emptyList()).readinessShown)
    }

    @Test
    fun `a PENDING person under a CHECKIN call gets no Garmin answers and no week row`() {
        listOf(Fixtures.adr33StatusCheckinNone, Fixtures.adr33StatusCheckinEnergy4).forEach {
            val m = StatusText.today(status(it), Lang.NL, noGarmin = false)
            assertTrue(m.answers.isEmpty())
            assertNull(m.week)
        }
        assertEquals(3, StatusText.today(status(Fixtures.status), Lang.NL).answers.size)
    }

    @Test
    fun `a CHECKIN verdict never says night pending in any of its parts`() {
        val t = Lang.NL.v3
        listOf(Fixtures.adr33StatusCheckinNone, Fixtures.adr33StatusCheckinEnergy3, Fixtures.adr33StatusCheckinPainBad).forEach {
            listOf(true, false).forEach { noGarmin ->
                val v = StatusText.verdict(status(it), Lang.NL, emptyList(), noGarmin = noGarmin)
                assertNull(v.pending)
                assertTrue(v.learningRows.isEmpty())
                assertFalse(v.sentence1 == t.learningIntro)
                assertTrue(v.because?.none { p -> p.text == t.learningIntro } ?: true)
            }
        }
    }

    // ---- B7 (E42): Verloop without a key ----

    @Test
    fun `the Verloop of mode NONE is the lede and the weeks with sport lines only`() {
        val base = status(Fixtures.adr33StatusCheckinNone)
        val week = strict.decodeFromString<VerloopWeek>(Fixtures.adr33VerloopWeekManualRun)
        val s = base.copy(weeks = base.weeks.dropLast(1) + week)
        val m = VerloopText.noGarminModel(s, Lang.NL)
        assertEquals(Lang.NL.noGarmin["nog.verloop"], m.ledeHead)
        assertTrue(m.slope.isEmpty())
        assertTrue(m.days.isEmpty())
        assertEquals(4, m.weeks.size)
        val now = m.weeks.first()
        assertFalse(now.garmin)
        assertEquals(listOf("Hardlopen 1 keer", "5,2 km"), now.sports.first().parts.map(::plain))
        assertNull(now.performing)
        assertNull(now.recovered)
        assertNull(now.shortNights)
        assertEquals("", now.word.text)
        assertFalse("ochtend" in now.spoken)
        // The CONNECTED model of the same status still says its counts and the week word.
        assertTrue(VerloopText.model(s, null, Lang.NL).weeks.first().garmin)
    }

    // ---- A13: the decimal fields round half up on the typed digits ----

    @Test
    fun `a typed decimal rounds half up on its digits`() {
        assertEquals(815L, tenthsHalfUp("81,45"))
        assertEquals(814L, tenthsHalfUp("81,44"))
        assertEquals(810L, tenthsHalfUp("81"))
        assertEquals(53L, tenthsHalfUp("5.25"))
        assertEquals(5L, tenthsHalfUp(",45"))
        assertNull(tenthsHalfUp(""))
        assertNull(tenthsHalfUp("8a"))
        assertNull(tenthsHalfUp("-81"))
        assertEquals(81.5, parseKg("81,45"))
        assertNull(parseKg("29,9"))
    }

    // ---- B2 (E30): a 409 on every manual write; A13: a failed delete says so ----

    private fun TestScope.store(server: RouteServer): ManualStore {
        val api = server.api(this)
        return ManualStore(
            this, api, { today }, FunctionsStore(this, api), onWeightChanged = {}, onWorkoutChanged = {}, onBodyChanged = {},
            weight = Loader(this) { api.weight() },
        )
    }

    @Test
    fun `a weigh-in 409 calls onConnected and shows no field error`() = runTest {
        val server = RouteServer(mapOf("PUT /api/weight/manual" to conflict))
        var connected = 0
        val entry = ManualWeightEntry(this, server.api(this), { today }, onChanged = {}, onConnected = { connected++ })
        entry.setKg("81,4")
        entry.save()
        advanceUntilIdle()
        assertEquals(1, connected)
        assertNull(entry.error.value)
        assertFalse(entry.saved.value)
    }

    @Test
    fun `a weigh-in 400 on kg lands under the kg field`() = runTest {
        val server = RouteServer(mapOf("PUT /api/weight/manual" to (400 to """{"code":"WEIGHT_INVALID","field":"kg"}""")))
        val entry = ManualWeightEntry(this, server.api(this), { today }, onChanged = {}, onConnected = {})
        entry.setKg("81,4")
        entry.save()
        advanceUntilIdle()
        assertEquals("kg", entry.error.value?.field)
        assertEquals("nog.weight.error.kg", entry.error.value?.key)
    }

    @Test
    fun `the Gewicht form 409 leaves the connected line and reads the mode again`() = runTest {
        val server = RouteServer(mapOf("PUT /api/weight/manual" to conflict, "GET /api/functions" to (200 to Fixtures.adr33FunctionsConnectedEvidence)))
        val store = store(server)
        val entry = store.weightEntry()
        entry.setKg("81,4")
        entry.save()
        advanceUntilIdle()
        assertEquals(ManualStore.CONNECTED, store.weightResult.value)
        assertEquals(1, server.count("GET /api/functions"))
        store.clearWeightResult()
        assertNull(store.weightResult.value)
    }

    @Test
    fun `a workout 409 from a plan item leaves the connected line over the list and under the item`() = runTest {
        val server = RouteServer(mapOf("POST /api/workouts/manual" to conflict, "GET /api/workouts/manual" to (200 to Fixtures.adr33ManualWorkoutsList)))
        val store = store(server)
        val draft = ManualWorkoutDraft(PlannedKind.RUN, today, "35", PlanIntensity.NORMAL, "", "")
        store.beginFromPlan(ManualStore.PlanEntry(-7L, draft, "Duurloop", justDone = {}))
        val f = store.workoutForm(prefill = draft, planItem = -7L)
        f.set(draft)
        f.save {}
        advanceUntilIdle()
        assertEquals(ManualStore.CONNECTED, store.workoutResult.value)
        assertEquals(ManualStore.PlanDone(-7L, "Duurloop", connected = true), store.planDone.value)
        assertEquals(1, server.count("GET /api/functions"))
    }

    @Test
    fun `a workout opened after it was deleted says it is gone`() = runTest {
        val store = store(RouteServer(emptyMap()))
        store.workoutGone()
        assertEquals("nog.workout.error.MANUAL_WORKOUT_NOT_FOUND", store.workoutResult.value)
        store.clearWorkoutResult()
        assertNull(store.workoutResult.value)
    }

    @Test
    fun `a failed delete says not saved`() = runTest {
        val server = RouteServer(
            mapOf("DELETE /api/weight/manual" to broken, "DELETE /api/workouts/manual/1" to broken, "DELETE /api/workouts/manual/2" to (404 to """{"code":"MANUAL_WORKOUT_NOT_FOUND"}"""), "DELETE /api/food/body" to broken),
            fallback = Fixtures.adr33ManualWorkoutsList,
        )
        val store = store(server)
        store.deleteWeight(today)
        advanceUntilIdle()
        assertEquals(ManualStore.NOT_SAVED, store.weightResult.value)
        store.deleteWorkout(1)
        advanceUntilIdle()
        assertEquals(ManualStore.NOT_SAVED, store.workoutResult.value)
        store.deleteWorkout(2)
        advanceUntilIdle()
        assertEquals("nog.workout.error.MANUAL_WORKOUT_NOT_FOUND", store.workoutResult.value)
        var done = false
        store.removeBody { done = true }
        advanceUntilIdle()
        assertEquals(ManualStore.NOT_SAVED, store.bodyResult.value)
        assertFalse(done)
    }

    @Test
    fun `every result key has words in both languages`() {
        listOf(Lang.NL, Lang.EN).forEach { lang ->
            listOf(ManualStore.CONNECTED, ManualStore.NOT_SAVED, "nog.weight.deleted", "nog.workout.error.MANUAL_WORKOUT_NOT_FOUND", "nog.body.removed").forEach { key ->
                val w = NoGarminText.resultWord(key, lang)
                assertTrue(w.isNotBlank() && w != key, "$key: $w")
            }
        }
        assertEquals("Er is al een Garmin gekoppeld.", NoGarminText.resultWord(ManualStore.CONNECTED, Lang.NL))
        assertEquals("Niet opgeslagen.", NoGarminText.resultWord(ManualStore.NOT_SAVED, Lang.NL))
    }

    // ---- the body form (section 5.4, E15, E30) ----

    @Test
    fun `the body form writes the weight before the body and an unanswered sex as UNSAID`() = runTest {
        val server = RouteServer(mapOf("PUT /api/weight/manual" to (200 to Fixtures.adr33WeightManualPoints), "PUT /api/food/body" to (200 to Fixtures.adr33FoodBody)))
        val store = store(server)
        val f = store.bodyForm(null, askWeight = true)
        f.set(BodyDraft(heightCm = "178", birthYear = "1990", activity = dev.opencoach.mobile.api.BodyActivity.entries.first(), kg = "81,45"))
        var done = false
        f.save { done = true }
        advanceUntilIdle()
        assertTrue(done)
        val puts = server.log.toList().filter { it.startsWith("PUT ") }
        assertEquals(2, puts.size, puts.toString())
        assertTrue(puts[0].startsWith("PUT /api/weight/manual/2026-12-05 ") && "81.5" in puts[0], puts[0])
        assertTrue(puts[1].startsWith("PUT /api/food/body ") && "\"UNSAID\"" in puts[1], puts[1])
    }

    @Test
    fun `the body form refuses someone under 18 before a request`() = runTest {
        val server = RouteServer(emptyMap())
        val f = store(server).bodyForm(null, askWeight = false)
        f.set(BodyDraft(heightCm = "178", birthYear = "2012", activity = dev.opencoach.mobile.api.BodyActivity.entries.first()))
        f.save {}
        advanceUntilIdle()
        assertEquals("nog.body.error.BODY_UNDER_18", f.fieldErrors.value["birthYear"])
        assertTrue(server.log.toList().none { it.startsWith("PUT ") })
    }

    @Test
    fun `a 409 on the body form weight still saves the body and leaves the connected line`() = runTest {
        val server = RouteServer(mapOf("PUT /api/weight/manual" to conflict, "PUT /api/food/body" to (200 to Fixtures.adr33FoodBody)))
        val store = store(server)
        val f = store.bodyForm(null, askWeight = true)
        f.set(BodyDraft(heightCm = "178", birthYear = "1990", activity = dev.opencoach.mobile.api.BodyActivity.entries.first(), kg = "81,4"))
        var done = false
        f.save { done = true }
        advanceUntilIdle()
        assertTrue(done)
        assertEquals(1, server.count("PUT /api/food/body"))
        assertEquals(ManualStore.CONNECTED, store.bodyResult.value)
        assertEquals(1, server.count("GET /api/functions"))
    }

    // ---- A12: the device remembers the last mode ----

    @Test
    fun `the device remembers whether the last mode was CONNECTED`() {
        val kv = InMemoryStore()
        val prefs = TodayPrefs(kv)
        assertFalse(prefs.lastSawConnected)
        prefs.lastSawConnected = true
        assertTrue(TodayPrefs(kv).lastSawConnected)
        prefs.lastSawConnected = false
        assertFalse(TodayPrefs(kv).lastSawConnected)
    }

    @Test
    fun `the manual list fixture still decodes`() {
        assertTrue(strict.decodeFromString<ManualWorkoutList>(Fixtures.adr33ManualWorkoutsList).workouts.isNotEmpty())
        assertTrue(strict.decodeFromString<WeightResponse>(Fixtures.adr33WeightManualPoints).points.isNotEmpty())
    }
}
