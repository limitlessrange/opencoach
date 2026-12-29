package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.SavedMeals
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.AddedLine
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.MealNotice
import dev.opencoach.mobile.state.MealPage
import dev.opencoach.mobile.state.MealStack
import dev.opencoach.mobile.text.known
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** #233 (b)(c) and #236 (a)(c): the docked add panel of the iPad and the one result line of the add flow. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodDockedPanelTest {
    private class Rig(val backend: FoodBackend, val food: FoodStore, val add: FoodAddStore)

    private fun TestScope.opened(): Rig {
        val backend = FoodBackend()
        backend.overrides["GET /api/food/meals"] = Answer(body = Fixtures.savedMealsList)
        val env = foodEnv(backend.server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { true }, { "Google Gemini" })
        food.open(null)
        advanceUntilIdle()
        add.open("2026-12-01")
        advanceUntilIdle()
        return Rig(backend, food, add)
    }

    @Test
    fun `what was chosen in the docked panel after the sheet closed stays when the screen turns`() = runTest {
        val r = opened()
        r.add.meals.setDocked(true)
        r.add.meals.setSheetOpen(true)
        r.add.sheetClosed()
        advanceUntilIdle()
        r.add.selectMethod(AddMethod.QUICK)
        // The screen turns to narrow and back: the day page asks for its panel again.
        r.add.ensureOpen("2026-12-01")
        assertEquals(AddMethod.QUICK, r.add.effectiveMethod())
    }

    @Test
    fun `the docked panel adds to the day of Eten again after a sheet of today closed`() = runTest {
        val r = opened()
        r.add.meals.setDocked(true)
        r.food.previous()
        advanceUntilIdle()
        r.add.open("2026-12-01")
        r.add.meals.setSheetOpen(true)
        r.add.sheetClosed()
        advanceUntilIdle()
        assertEquals(r.food.date.value, r.add.date.value)
        assertEquals("2026-11-30", r.food.date.value)
    }

    @Test
    fun `text of today survives the sheet closing onto a panel that shows another day`() = runTest {
        val r = opened()
        r.add.meals.setDocked(true)
        r.food.previous()
        advanceUntilIdle()
        r.add.open("2026-12-01")
        r.add.meals.setSheetOpen(true)
        r.add.setEstimateText("twee boterhammen met kaas")
        r.add.sheetClosed()
        advanceUntilIdle()
        assertEquals("2026-11-30", r.add.date.value, "#233 (c): the panel adds to Eten's day")
        assertEquals("", r.add.estimateText.value)
        // The "+" of Vandaag again: today.
        r.add.meals.setSheetOpen(true)
        r.add.ensureOpen("2026-12-01")
        assertEquals("twee boterhammen met kaas", r.add.estimateText.value)
    }

    @Test
    fun `the root says removed only on the day it was removed from`() {
        val removed = AddedLine("Kwark", MealSlot.LUNCH, date = "2026-12-01")
        assertEquals(removed, MealStack.deletedLine(null, null, removed, "2026-12-01"))
        assertNull(MealStack.deletedLine(null, null, removed, "2026-11-30"))
        assertNull(MealStack.deletedLine(AddedLine("Ei", MealSlot.LUNCH, date = null), null, removed, "2026-12-01"))
        assertNull(MealStack.deletedLine(null, MealNotice("food.deleted", "x", error = false, seq = 1), removed, "2026-12-01"))
    }

    @Test
    fun `a list that empties keeps the added line that is newer than its notice`() = runTest {
        val r = opened()
        val flow = r.add.meals
        val meal = assertNotNull(r.food.meals.state.value.known).first()
        r.backend.overrides["POST /api/food/days/2026-12-01/meals"] = Answer(404, problem("SAVED_MEAL_NOT_FOUND"))
        r.backend.server.latency = { path -> if (path == "/api/food/entries") 1_000L else 0L }
        val items = (r.add.recent.state.value as LoadState.Data).value.items
        val item = items.first { r.add.canQuickAdd(it) }
        r.add.addRecent(items.indexOf(item), item)
        runCurrent()
        flow.openList()
        flow.plus(meal.id)
        advanceUntilIdle()
        assertEquals(MealPage.Browse, flow.page.value)
        assertNotNull(r.add.result.value, "the late answer's line")
        r.backend.overrides["GET /api/food/meals"] = Answer(body = ApiJson.encodeToString(SavedMeals.serializer(), SavedMeals(emptyList())))
        r.food.meals.reload()
        advanceUntilIdle()
        assertEquals(MealPage.Root, flow.page.value)
        assertNotNull(r.add.result.value, "the newer line stays")
        assertNull(flow.notice.value, "one line at the root")
    }
}
