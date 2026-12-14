package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.api.PlannedMealItem
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.PlannedFocusTarget
import dev.garmincoach.mobile.text.FixedMealText
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.text.PlannedRowMode
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0022 F35: "Niet gegeten" and "Terugzetten" on the app (store, decoding, what counts as pending, which row shows what). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodSkipTest {
    private val skipsPath = "/api/food/days/2026-12-01/skips"
    private val fixedId = "6f1c2d3e-0000-4000-8000-000000000002"

    private fun TestScope.store(backend: FoodBackend) = FoodStore(foodEnv(backend.server))
    private fun FoodStore.day(): FoodDay = assertIs<LoadState.Data<FoodDay>>(day.state.value).value
    private fun FoodBackend.puts() = server.seen.filter { it.method == "PUT" && it.path == skipsPath }

    private fun FoodBackend.opened(scope: TestScope): FoodStore = scope.store(this).also { it.open(null); scope.advanceUntilIdle() }

    @Test
    fun `a day without skipped in its answer decodes every meal as not skipped`() {
        assertTrue(foodDay(Fixtures.foodDay).plannedMeals.none { it.skipped })
        assertFalse(foodDay(Fixtures.fixedMealsFoodDay).plannedMeals.any { it.skipped })
    }

    @Test
    fun `a day with a skipped meal decodes skipped for a plan meal and a fixed meal`() {
        val day = foodDay(Fixtures.foodPlannedSkipped)
        assertEquals(listOf(true, false, true), day.plannedMeals.map { it.skipped })
        assertTrue(day.plannedMeals.last().fixed)
    }

    @Test
    fun `Niet gegeten sends the skip PUT and the day re-reads`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodPlannedSkipped)
        val store = backend.opened(this)
        val reads = backend.server.count("GET /api/food")
        val meal = store.day().plannedMeals.single { it.plannedMealId == 41L }
        store.skipPlanned(meal)
        assertTrue(meal.key in store.busyPlanned.value)
        advanceUntilIdle()
        val put = backend.puts().single()
        assertEquals(41.0, put.obj().num("plannedMealId"))
        assertEquals(true, put.obj().str("skipped").toBoolean())
        assertFalse("fixedMealId" in put.obj(), "exactly one id is sent")
        assertEquals("app://garmincoach", put.origin)
        assertTrue(backend.server.count("GET /api/food") > reads)
        assertTrue(store.busyPlanned.value.isEmpty())
        assertTrue(store.failedPlanned.value.isEmpty())
        assertEquals(PlannedFocusTarget.UNSKIP, store.plannedFocus.value?.target)
    }

    @Test
    fun `a fixed meal is skipped by its fixed meal id`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodPlannedSkipped)
        val store = backend.opened(this)
        store.skipPlanned(store.day().plannedMeals.single { it.fixedMealId == fixedId })
        advanceUntilIdle()
        val body = backend.puts().single().obj()
        assertEquals(fixedId, body.str("fixedMealId"))
        assertFalse("plannedMealId" in body, "exactly one id is sent")
    }

    @Test
    fun `Terugzetten sends skipped false`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodPlannedSkipped)
        val store = backend.opened(this)
        val meal = store.day().plannedMeals.single { it.plannedMealId == 40L }
        assertTrue(meal.skipped)
        store.unskipPlanned(meal)
        advanceUntilIdle()
        val body = backend.puts().single().obj()
        assertEquals(40.0, body.num("plannedMealId"))
        assertEquals("false", body.str("skipped"))
        assertEquals(PlannedFocusTarget.EAT, store.plannedFocus.value?.target)
    }

    @Test
    fun `a swipe moves no focus`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodPlannedSkipped)
        val store = backend.opened(this)
        store.skipPlanned(store.day().plannedMeals.single { it.plannedMealId == 41L }, focus = false)
        advanceUntilIdle()
        assertEquals(1, backend.puts().size)
        assertNull(store.plannedFocus.value)
    }

    @Test
    fun `a failed skip keeps the row and says so and the retry repeats the same PUT`() = runTest {
        val backend = FoodBackend(mutableMapOf("PUT $skipsPath" to Answer(500, problem("INTERNAL"))), Fixtures.foodPlannedSkipped)
        val store = backend.opened(this)
        val meal = store.day().plannedMeals.single { it.plannedMealId == 41L }
        store.skipPlanned(meal)
        advanceUntilIdle()
        assertEquals(setOf(meal.key), store.failedPlanned.value)
        assertEquals(setOf(meal.key), store.failedSkip.value)
        assertTrue(store.busyPlanned.value.isEmpty())
        assertNull(store.plannedFocus.value)
        assertTrue(store.day().plannedMeals.single { it.plannedMealId == 41L }.let { !it.skipped }, "the row is still there, unskipped")
        backend.overrides.remove("PUT $skipsPath")
        store.skipPlanned(meal)
        advanceUntilIdle()
        assertTrue(store.failedPlanned.value.isEmpty())
        assertTrue(store.failedSkip.value.isEmpty())
        assertEquals(2, backend.puts().size)
        assertEquals(backend.puts()[0].body, backend.puts()[1].body)
    }

    @Test
    fun `a plan meal without any id sends no PUT and shows the failure line`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodPlannedSkipped)
        val store = backend.opened(this)
        val malformed = PlannedMealItem(slot = MealSlot.LUNCH, recipeName = "Zonder id")
        store.skipPlanned(malformed)
        advanceUntilIdle()
        assertTrue(backend.puts().isEmpty())
        assertEquals(setOf(malformed.key), store.failedSkip.value)
        assertEquals(setOf(malformed.key), store.failedPlanned.value)
        assertTrue(store.busyPlanned.value.isEmpty())
    }

    @Test
    fun `a failed Gegeten is not a failed skip`() = runTest {
        val backend = FoodBackend(mutableMapOf("POST /api/food/entries" to Answer(500, problem("INTERNAL"))), Fixtures.foodPlannedSkipped)
        val store = backend.opened(this)
        val meal = store.day().plannedMeals.single { it.plannedMealId == 41L }
        store.eatPlanned(meal)
        advanceUntilIdle()
        assertEquals(setOf(meal.key), store.failedPlanned.value)
        assertTrue(store.failedSkip.value.isEmpty())
    }

    @Test
    fun `a 404 MEAL_NOT_FOUND re-reads the day and shows no failed line`() = runTest {
        val backend = FoodBackend(mutableMapOf("PUT $skipsPath" to Answer(404, problem("MEAL_NOT_FOUND"))), Fixtures.foodPlannedSkipped)
        val store = backend.opened(this)
        val reads = backend.server.count("GET /api/food")
        val meal = store.day().plannedMeals.single { it.plannedMealId == 41L }
        store.skipPlanned(meal)
        advanceUntilIdle()
        assertTrue(backend.server.count("GET /api/food") > reads)
        assertTrue(store.failedPlanned.value.isEmpty())
        assertTrue(store.busyPlanned.value.isEmpty())
        assertEquals(PlannedFocusTarget.HEADING, store.plannedFocus.value?.target)
        assertEquals(MealSlot.LUNCH, store.plannedFocus.value?.slot)
    }

    @Test
    fun `a row that is busy sends one request only`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodPlannedSkipped)
        val store = backend.opened(this)
        val meal = store.day().plannedMeals.single { it.plannedMealId == 41L }
        store.skipPlanned(meal)
        store.skipPlanned(meal)
        store.eatPlanned(meal)
        advanceUntilIdle()
        assertEquals(1, backend.puts().size)
        assertTrue(backend.posts().isEmpty())
    }

    @Test
    fun `a skipped meal is not pending and is not Vandaag's current planned meal`() {
        val day = foodDay(Fixtures.foodPlannedSkipped)
        assertEquals(listOf(false, true, false), day.plannedMeals.map { it.pending })
        // The Vandaag row asks `pending` for the current slot: breakfast is skipped, lunch is not.
        assertNull(day.plannedMeals.firstOrNull { it.pending && it.slot == MealSlot.BREAKFAST })
        assertEquals(41L, day.plannedMeals.firstOrNull { it.pending && it.slot == MealSlot.LUNCH }?.plannedMealId)
        assertFalse(PlannedMealItem(plannedMealId = 1, skipped = true).pending)
        assertFalse(PlannedMealItem(plannedMealId = 1, logged = true).pending)
    }

    @Test
    fun `a slot with only a skipped meal gets the copy row again`() {
        val past = foodDay(Fixtures.foodPast)
        val today = foodDay(Fixtures.foodPlannedSkipped)
        // Breakfast shows the skipped line yet counts as empty; lunch has a pending meal and does not.
        assertTrue(FoodText.slotGroups(today).any { it.slot == MealSlot.BREAKFAST })
        val slots = FoodText.copySlots(today, 18 * 60)
        assertTrue(MealSlot.BREAKFAST in slots)
        assertFalse(MealSlot.LUNCH in slots)
        assertEquals(MealSlot.BREAKFAST, FoodText.copyRows(today, past, 8 * 60).first().slot)
        val unskipped = today.copy(plannedMeals = today.plannedMeals.map { it.copy(skipped = false) })
        assertFalse(MealSlot.BREAKFAST in FoodText.copySlots(unskipped, 18 * 60))
    }

    @Test
    fun `a skipped fixed meal does not stop Maak dit je vaste`() {
        val entries = foodDay(Fixtures.foodDay).entries.filter { it.slot == MealSlot.LUNCH && it.source != dev.garmincoach.mobile.api.FoodSource.GARMIN }
        val pending = PlannedMealItem(fixedMealId = "fm-1", slot = MealSlot.LUNCH, recipeName = "Vast", kcalPerServing = 300.0)
        assertTrue(FixedMealText.makeable(entries, listOf(pending)) == null)
        assertTrue(FixedMealText.makeable(entries, listOf(pending.copy(skipped = true))) != null)
    }

    @Test
    fun `the add flow's Gepland still lists a skipped meal`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodPlannedSkipped)
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { true }, { "Google Gemini" })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        assertEquals(listOf(40L, 41L, null), add.planned().map { it.plannedMealId })
        assertTrue(add.planned().first().skipped)
    }

    @Test
    fun `the day page shows a skipped meal as the skipped line and the pane as a normal row`() {
        val skipped = foodDay(Fixtures.foodPlannedSkipped).plannedMeals[0]
        val open = foodDay(Fixtures.foodPlannedSkipped).plannedMeals[1]
        assertEquals(PlannedRowMode.SKIPPED, FoodText.plannedRowMode(skipped, pane = false))
        assertEquals(PlannedRowMode.EAT, FoodText.plannedRowMode(skipped, pane = true))
        assertEquals(PlannedRowMode.EAT_SKIP, FoodText.plannedRowMode(open, pane = false))
        assertEquals(PlannedRowMode.EAT, FoodText.plannedRowMode(open, pane = true))
        assertEquals(PlannedRowMode.EAT_SKIP, FoodText.plannedRowMode(skipped.copy(skipped = false), pane = false))
    }
}
