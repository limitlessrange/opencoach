package dev.opencoach.mobile

import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** #235: while the next day loads the rows of the old day are still on screen; what they send goes to their own date. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodRowDateTest {
    private fun TestScope.opened(backend: FoodBackend): FoodStore =
        FoodStore(foodEnv(backend.server)).also { it.open(null); advanceUntilIdle() }

    private fun FoodStore.shown(): FoodDay = assertIs<LoadState.Data<FoodDay>>(day.state.value).value

    @Test
    fun `Gegeten on a row of the old day while the next day loads is posted to that row's date`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodPlannedSkipped)
        val store = opened(backend)
        val meal = store.shown().plannedMeals.single { it.plannedMealId == 41L }
        store.previous()
        store.eatPlanned(meal)
        advanceUntilIdle()
        assertEquals("2026-12-01", backend.posts().single().obj().str("date"))
    }

    @Test
    fun `a date given to Gegeten wins over the day still on screen`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodPlannedSkipped)
        val store = opened(backend)
        val meal = store.shown().plannedMeals.single { it.plannedMealId == 41L }
        store.previous()
        store.open(null)
        store.eatPlanned(meal, on = "2026-12-02")
        advanceUntilIdle()
        assertEquals("2026-12-02", backend.posts().single().obj().str("date"))
    }

    @Test
    fun `Niet gegeten and the incomplete tick of the old day go to that day`() = runTest {
        val backend = FoodBackend(day = Fixtures.foodPlannedSkipped)
        val store = opened(backend)
        val meal = store.shown().plannedMeals.single { it.plannedMealId == 41L }
        store.previous()
        store.skipPlanned(meal)
        store.setIncomplete(true)
        advanceUntilIdle()
        assertEquals(
            listOf("/api/food/days/2026-12-01", "/api/food/days/2026-12-01/skips"),
            backend.server.seen.filter { it.method == "PUT" }.map { it.path }.sorted(),
        )
    }
}
