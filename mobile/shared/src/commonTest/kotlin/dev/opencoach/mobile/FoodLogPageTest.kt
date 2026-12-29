package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EstimateItem
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodTotals
import dev.opencoach.mobile.api.LogStatus
import dev.opencoach.mobile.api.TargetHistoryDay
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.FoodEnv
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.Burned
import dev.opencoach.mobile.text.BurnedLog
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.LogLine
import dev.opencoach.mobile.text.LogPhase
import dev.opencoach.mobile.text.LogSend
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0022 F40 (the log block on a day's own page, the door from "Gegeten en verbrand") and ADR 0029 P7 (a failed lookup). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodLogPageTest {
    private val past = "2026-11-30"
    private val today = "2026-12-01"

    private fun day(status: LogStatus?, date: String = past, incomplete: Boolean = false) =
        foodDay().copy(date = date, logStatus = status, totals = FoodTotals(kcal = 900.0), incomplete = incomplete)

    private fun json(day: FoodDay) = ApiJson.encodeToString(FoodDay.serializer(), day)

    /** Eten on yesterday, whose answer says [status]. */
    private fun TestScope.onPast(status: LogStatus?): Pair<FoodBackend, FoodStore> {
        val backend = FoodBackend(day = json(day(status)))
        val store = FoodStore(foodEnv(backend.server))
        store.open(past)
        advanceUntilIdle()
        return backend to store
    }

    private fun FoodStore.shown() = assertIs<LoadState.Data<FoodDay>>(day.state.value).value
    private fun FoodBackend.puts() = server.seen.filter { it.method == "PUT" }

    @Test
    fun `the day page has a line only before today and only for low and confirmed`() {
        assertEquals(LogLine.LOW, BurnedLog.pageLineOf(day(LogStatus.LOW), today))
        assertEquals(LogLine.CONFIRMED, BurnedLog.pageLineOf(day(LogStatus.CONFIRMED), today))
        for (status in listOf(LogStatus.MARKED, LogStatus.ENOUGH, LogStatus.UNKNOWN, null)) assertNull(BurnedLog.pageLineOf(day(status), today), "$status")
        assertNull(BurnedLog.pageLineOf(day(LogStatus.LOW, date = today), today), "today")
        assertNull(BurnedLog.pageLineOf(day(LogStatus.LOW, date = "2026-12-02"), today), "later")
        assertNull(foodDay().logStatus, "an older server sends none")
    }

    @Test
    fun `confirming sends complete and reads the day again and the answer wins`() = runTest {
        val (backend, store) = onPast(LogStatus.LOW)
        backend.day = json(day(LogStatus.CONFIRMED))
        val reads = backend.server.count("GET /api/food")
        store.tapDayLog(past, LogSend.COMPLETE)
        assertTrue(store.dayLogSaving.value?.busy == true)
        advanceUntilIdle()
        val put = backend.puts().single()
        assertEquals("/api/food/days/$past", put.path)
        assertEquals("true", put.obj().str("complete"))
        assertTrue(backend.server.count("GET /api/food") > reads)
        assertEquals(LogStatus.CONFIRMED, store.shown().logStatus)
        assertNull(store.dayLogSaving.value)
    }

    @Test
    fun `a failed save says so and the retry sends the same again`() = runTest {
        val (backend, store) = onPast(LogStatus.CONFIRMED)
        backend.overrides["PUT /api/food/days/$past"] = Answer(500, problem("X"))
        store.tapDayLog(past, LogSend.INCOMPLETE)
        advanceUntilIdle()
        assertEquals(LogPhase.SAVE_FAILED, store.dayLogSaving.value?.phase)
        val view = BurnedLog.pageView(Lang.NL, store.shown(), today, store.dayLogSaving.value)
        assertEquals(2, view?.lines?.size)
        backend.overrides.remove("PUT /api/food/days/$past")
        store.tapDayLog(past, LogSend.COMPLETE)
        advanceUntilIdle()
        assertEquals(listOf("true", "true"), backend.puts().map { it.obj().str("incomplete") })
    }

    @Test
    fun `a failed read after a stored answer says so`() = runTest {
        val (backend, store) = onPast(LogStatus.LOW)
        backend.overrides["GET /api/food"] = Answer(500, problem("X"))
        store.tapDayLog(past, LogSend.COMPLETE)
        advanceUntilIdle()
        assertEquals(LogPhase.READ_FAILED, store.dayLogSaving.value?.phase)
    }

    @Test
    fun `t22 a day answered yesterday stays on show when it is saved after midnight and its re-read fails`() = runTest {
        val dayMs = 86_400_000L
        var now = 10 * dayMs - 60_000L
        val backend = FoodBackend(day = json(day(LogStatus.LOW)))
        val store = FoodStore(FoodEnv(this, backend.server.api(this), { Lang.NL }, { 5 }, { today }, nowMs = { now }, dayOf = { it.floorDiv(dayMs) }))
        store.open(past); advanceUntilIdle()
        now += 6 * 60_000L // 00:05
        backend.overrides["GET /api/food"] = Answer(500, problem("X"))
        store.tapDayLog(past, LogSend.COMPLETE)
        advanceUntilIdle()
        assertEquals(1, backend.puts().size, "saved")
        assertEquals(past, store.shown().date, "no error page in its place")
        assertEquals(LogPhase.READ_FAILED, store.dayLogSaving.value?.phase)
    }

    @Test
    fun `the tick of a day before today reads the day again so the line follows`() = runTest {
        val (backend, store) = onPast(LogStatus.LOW)
        backend.day = json(day(LogStatus.MARKED, incomplete = true))
        store.setIncomplete(true)
        advanceUntilIdle()
        assertEquals(LogStatus.MARKED, store.shown().logStatus)
    }

    @Test
    fun `another day drops the saving`() = runTest {
        val (backend, store) = onPast(LogStatus.LOW)
        backend.overrides["PUT /api/food/days/$past"] = Answer(500, problem("X"))
        store.tapDayLog(past, LogSend.COMPLETE)
        advanceUntilIdle()
        store.previous()
        assertNull(store.dayLogSaving.value)
    }

    private fun history(intake: Double?, burned: Double?, complete: Boolean = false) =
        TargetHistoryDay(date = past, intakeKcal = intake, burnedKcal = burned, complete = complete)

    @Test
    fun `a day that is not complete or has nothing written opens with a door to Eten`() {
        val nothing = history(null, 2400.0)
        val partial = history(900.0, null)
        for (d in listOf(nothing, partial)) {
            assertTrue(Burned.door(d, isToday = false, foodOn = true))
            assertTrue(Burned.canOpen(d, isToday = false, foodOn = true))
            assertFalse(Burned.door(d, isToday = true, foodOn = true), "never today")
            assertFalse(Burned.door(d, isToday = false, foodOn = false), "only while Eten is on")
        }
        assertFalse(Burned.door(history(2000.0, null, complete = true), isToday = false, foodOn = true), "a complete day")
        // Without a burned value and without a line of design 8 the door alone opens it.
        assertTrue(Burned.canOpen(partial, isToday = false, foodOn = true))
        assertFalse(Burned.canOpen(partial, isToday = false, foodOn = false))
    }

    @Test
    fun `an item whose lookup failed says so where the doubt stands and only then`() {
        val failed = EstimateItem(name = "kwark", amount = 200.0, lookupFailed = true)
        assertEquals("Open Food Facts gaf geen antwoord. Dit is de schatting van de coach.", FoodText.estimateProductLine(failed, Lang.NL))
        assertTrue(FoodText.estimateLookupFailed(failed))
        assertNull(FoodText.estimateProductLine(failed.copy(lookupFailed = false), Lang.NL), "no product is not the same as could not look")
        val older = ApiJson.decodeFromString(EstimateItem.serializer(), """{"name":"kwark"}""")
        assertFalse(older.lookupFailed)
    }
}
