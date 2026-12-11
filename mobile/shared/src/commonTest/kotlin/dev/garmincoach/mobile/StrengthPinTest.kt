package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.RecentSet
import dev.garmincoach.mobile.api.StrengthExercise
import dev.garmincoach.mobile.api.StrengthExerciseDetail
import dev.garmincoach.mobile.api.StrengthOverview
import dev.garmincoach.mobile.api.StrengthRange
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.strength
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.StrengthStore
import dev.garmincoach.mobile.text.StrengthText
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B19 (ADR 0015 K14-K17, D86): pinned lifts, the estimated max and the last five sets. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StrengthPinTest {
    private val NB = Char(0xA0).toString()
    private val bench = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"
    private val plank = "PLANK"

    private fun recent(vararg kg: Double?) = kg.mapIndexed { i, k -> RecentSet("2026-11-${10 + i}", 24_700_000_000 + i, k, if (k == null) 30 else 6, k?.let { it * 1.2 }) }

    /** The ADR overview with the shape of the `_base` scenario: bench press pinned with five sets (6 reps at 80 kg), a bodyweight lift pinned. */
    private fun pinnedOverview(): StrengthOverview {
        val o = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adrStrengthOverview)
        val benchRow = o.exercises.first { it.exerciseKey == bench }.copy(pinned = true, e1rmKg = 96.0, recent = recent(70.0, 72.5, 75.0, 77.5, 80.0))
        val plankRow = o.exercises.first { it.exerciseKey == plank }.copy(pinned = true, recent = recent(null, null, null))
        return o.copy(exercises = listOf(benchRow, plankRow) + o.exercises.filter { it.exerciseKey != bench && it.exerciseKey != plank })
    }

    /** The overview as the backend serves it today (regenerated ADR fixture, ADR 0015 K16): bench press pinned with five `recent`. */
    private fun served() = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adrStrengthOverview)

    @Test
    fun `the strength contract decodes the new fields and an old answer decodes to the defaults`() {
        val o = pinnedOverview()
        val back = ApiJson.decodeFromString<StrengthOverview>(ApiJson.encodeToString(StrengthOverview.serializer(), o))
        assertEquals(listOf(true, true), back.exercises.take(2).map { it.pinned })
        assertEquals(5, back.exercises.first().recent.size)
        assertEquals(96.0, back.exercises.first().e1rmKg)
        // The real shape of the backend's overview: one pinned exercise with five sets, the rest unpinned with an estimate and no `recent`.
        val real = served()
        assertEquals(listOf(true, false, false, false), real.exercises.map { it.pinned })
        assertEquals(5, real.exercises.first().recent.size)
        assertEquals(25.0, real.exercises.first().e1rmKg)
        assertTrue(real.exercises.drop(1).all { it.recent.isEmpty() })
        assertNull(real.exercises.first { it.exerciseKey == plank }.e1rmKg, "a bodyweight lift has no estimate")
        val d = ApiJson.decodeFromString<StrengthExerciseDetail>(Fixtures.adrStrengthExercise)
        assertFalse(d.pinned)
        assertTrue(d.sessions.all { it.e1rmKg != null }, "every session of the bench press has an estimate")
        // An answer of an older server has none of the new fields.
        val old = ApiJson.decodeFromString<StrengthOverview>("""{"exercises":[{"exerciseKey":"X","lastDate":"2026-11-21"}]}""")
        assertFalse(old.exercises.single().pinned)
        assertTrue(old.exercises.single().recent.isEmpty())
        assertNull(old.exercises.single().e1rmKg)
    }

    @Test
    fun `the pinned section holds the pinned lifts in served order and the list below leaves them out`() {
        val o = pinnedOverview()
        assertEquals(listOf(bench, plank), StrengthText.pinned(o).map { it.exerciseKey })
        assertTrue(StrengthText.unpinned(o).none { it.pinned })
        assertEquals(o.exercises.size - 2, StrengthText.unpinned(o).size)
        val none = served().let { s -> s.copy(exercises = s.exercises.map { it.copy(pinned = false, recent = emptyList()) }) }
        assertTrue(StrengthText.pinned(none).isEmpty(), "no pins: no section")
        assertEquals(none.exercises, StrengthText.unpinned(none))
    }

    @Test
    fun `a pinned row names the estimate and the last sets oldest to newest`() {
        val e = pinnedOverview().exercises.first()
        val row = StrengthText.pinnedRow(e, Lang.NL)
        assertEquals("geschat max 96${NB}kg", row.e1rm)
        assertEquals(listOf("70${NB}kg${NB}× 6", "72,5${NB}kg${NB}× 6", "75${NB}kg${NB}× 6", "77,5${NB}kg${NB}× 6", "80${NB}kg${NB}× 6"), row.recent)
        assertEquals(
            "Dumbbell bench press, geschat max 96${NB}kg. Laatste 5 trainingen: ${row.recent.joinToString(", ")}.",
            row.spoken,
        )
        assertEquals("est. max 96${NB}kg", StrengthText.pinnedRow(e, Lang.EN).e1rm)
        assertTrue(StrengthText.pinnedRow(e, Lang.EN).spoken.contains("Last 5 workouts: 70${NB}kg${NB}× 6"))
    }

    @Test
    fun `a bodyweight lift has no estimate and reads Eigen gewicht and fewer than five sets name their count`() {
        val plankRow = pinnedOverview().exercises[1]
        val row = StrengthText.pinnedRow(plankRow, Lang.NL)
        assertNull(row.e1rm)
        assertEquals(List(3) { "Eigen${NB}gewicht${NB}× 30" }, row.recent)
        assertTrue(row.spoken.contains("Laatste 3 trainingen: "), row.spoken)
        assertFalse(row.spoken.contains("geschat max"))
        assertEquals("Bodyweight${NB}× 30", StrengthText.pinnedRow(plankRow, Lang.EN).recent.first())
        // Without any recent set the row is the name alone.
        val bare = StrengthText.pinnedRow(plankRow.copy(recent = emptyList()), Lang.NL)
        assertTrue(bare.recent.isEmpty())
        assertEquals("Plank", bare.spoken)
        // An estimate with a half kilo keeps its decimal, a whole one does not.
        assertEquals("geschat max 92,5${NB}kg", StrengthText.e1rm(92.5, Lang.NL))
        assertEquals("geschat max 92${NB}kg", StrengthText.e1rm(92.0, Lang.NL))
        assertNull(StrengthText.e1rm(null, Lang.NL))
    }

    @Test
    fun `the pin words read verbatim in Dutch and English`() {
        val nl = Lang.NL.strength
        val en = Lang.EN.strength
        assertEquals("Vastgezet", nl.pinnedTitle)
        assertEquals("Pinned", en.pinnedTitle)
        assertEquals("Vastzetten bovenaan Kracht", nl.pinToggle)
        assertEquals("Pin to the top of Strength", en.pinToggle)
        assertEquals("Je kunt 5 oefeningen vastzetten. Maak er eerst een los.", nl.pinLimit)
        assertEquals("You can pin 5 exercises. Unpin one first.", en.pinLimit)
        assertEquals("geschat max 92,5${NB}kg", nl.e1rmValue("92,5"))
        assertEquals("est. max 92.5${NB}kg", en.e1rmValue("92.5"))
        assertEquals("Geschat max: wat je volgens je beste set één keer zou kunnen tillen.", nl.e1rmExplain)
        assertEquals("Estimated max: what your best set suggests you could lift once.", en.e1rmExplain)
        assertEquals("Laatste 5 trainingen: a, b.", nl.recentSpoken(5, "a, b"))
        assertEquals("Last 5 workouts: a, b.", en.recentSpoken(5, "a, b"))
        assertEquals("Laatste training: a.", nl.recentSpokenOne("a"))
        assertEquals("Last workout: a.", en.recentSpokenOne("a"))
        // One recent session reads the singular form, not "Laatste 1 trainingen".
        val one = StrengthText.pinnedRow(pinnedOverview().exercises.first().copy(recent = recent(70.0)), Lang.NL)
        assertTrue(one.spoken.endsWith("Laatste training: 70${NB}kg${NB}× 6."), one.spoken)
    }

    // ---- The store ----

    private val calls = mutableListOf<String>()
    private var pinned = false
    private val pinStatuses = ArrayDeque<HttpStatusCode>()

    private fun TestScope.store(): StrengthStore = StrengthStore(this, GarminCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
        dispatcher = StandardTestDispatcher(testScheduler)
        addHandler { req ->
            calls += "${req.method.value} ${req.url.encodedPath}"
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            val path = req.url.encodedPath
            when {
                path.endsWith("/pin") -> {
                    val status = pinStatuses.removeFirstOrNull() ?: HttpStatusCode.OK
                    if (status == HttpStatusCode.OK) {
                        pinned = req.method == HttpMethod.Put
                        respond(detail(), HttpStatusCode.OK, json)
                    } else respond("""{"code":"${if (status == HttpStatusCode.Conflict) "PIN_LIMIT" else "BOOM"}"}""", status, json)
                }
                path == "/api/strength" -> respond(ApiJson.encodeToString(StrengthOverview.serializer(), pinnedOverview().let { o -> if (pinned) o else o.copy(exercises = o.exercises.map { it.copy(pinned = false, recent = emptyList()) }) }), HttpStatusCode.OK, json)
                else -> respond(detail(), HttpStatusCode.OK, json)
            }
        }
    }))))

    private fun detail(): String = ApiJson.encodeToString(StrengthExerciseDetail.serializer(), ApiJson.decodeFromString<StrengthExerciseDetail>(Fixtures.adrStrengthExercise).copy(pinned = pinned))

    private fun StrengthStore.shown(): Boolean = assertIs<LoadState.Data<StrengthExerciseDetail>>(exercise(bench, StrengthRange.SIX_MONTHS).state.value).value.pinned

    @Test
    fun `a tap on the switch shows at once PUTs the pin and reads the overview again`() = runTest {
        pinned = false
        val store = store()
        store.overview.reload()
        store.exercise(bench, StrengthRange.SIX_MONTHS)
        advanceUntilIdle()
        assertFalse(store.shown())
        calls.clear()
        store.setPinned(bench, true)
        assertTrue(store.shown(), "saved on tap: the switch is on before the answer")
        advanceUntilIdle()
        assertEquals(1, calls.count { it == "PUT /api/strength/exercises/$bench/pin" })
        assertTrue(calls.contains("GET /api/strength"), "the overview is read again")
        assertTrue(store.shown())
        assertTrue(assertIs<LoadState.Data<StrengthOverview>>(store.overview.state.value).value.exercises.first().pinned)
        store.setPinned(bench, false)
        advanceUntilIdle()
        assertEquals(1, calls.count { it == "DELETE /api/strength/exercises/$bench/pin" })
        assertFalse(store.shown())
    }

    @Test
    fun `a pin that does not arrive puts the switch back and says not saved and retry repeats it`() = runTest {
        pinned = false
        val store = store()
        store.exercise(bench, StrengthRange.SIX_MONTHS)
        advanceUntilIdle()
        pinStatuses += HttpStatusCode.InternalServerError
        store.setPinned(bench, true)
        advanceUntilIdle()
        assertFalse(store.shown(), "reverted")
        assertEquals(mapOf(bench to true), store.pinFailed.value)
        assertTrue(store.pinLimit.value.isEmpty())
        store.retryPin(bench)
        advanceUntilIdle()
        assertTrue(store.shown())
        assertTrue(store.pinFailed.value.isEmpty())
    }

    @Test
    fun `a sixth pin answers 409 and the switch stays off with the limit line`() = runTest {
        pinned = false
        val store = store()
        store.exercise(bench, StrengthRange.SIX_MONTHS)
        advanceUntilIdle()
        pinStatuses += HttpStatusCode.Conflict
        store.setPinned(bench, true)
        advanceUntilIdle()
        assertFalse(store.shown())
        assertEquals(setOf(bench), store.pinLimit.value)
        assertTrue(store.pinFailed.value.isEmpty(), "a refusal is not a failed write")
        // The next tap clears the line.
        store.setPinned(bench, true)
        assertTrue(store.pinLimit.value.isEmpty())
        advanceUntilIdle()
    }
}
