package dev.garmincoach.mobile

import dev.garmincoach.mobile.state.AddMethod
import dev.garmincoach.mobile.state.FoodAddStore
import dev.garmincoach.mobile.state.FoodStore
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** B3: with Gepland as the default method, tapping Zoeken must change what the add pane observes. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FoodMethodSwitchTest {
    @Test
    fun `selecting Zoeken while Gepland is the effective default changes the emitted state`() = runTest {
        val env = foodEnv(FoodBackend().server)
        val food = FoodStore(env)
        val add = FoodAddStore(env, food, FakeScanner(), { false }, { "Google Gemini" })
        // The coach is off (F31.2: Zoeken is then the default). The flow opens before the day arrives: the raw method is SEARCH, the day then has a planned meal, so Gepland is the default.
        add.open("2026-12-01")
        food.open(null)
        advanceUntilIdle()
        assertEquals(AddMethod.SEARCH, add.method.value)
        assertEquals(AddMethod.PLANNED, add.effectiveMethod())
        assertFalse(add.chose.value)
        val seen = mutableListOf<Pair<AddMethod, Boolean>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { combine(add.method, add.chose) { m, c -> m to c }.collect { seen += it } }
        add.selectMethod(AddMethod.SEARCH)
        assertEquals(AddMethod.SEARCH, add.effectiveMethod())
        assertTrue(add.chose.value)
        assertEquals(listOf(AddMethod.SEARCH to false, AddMethod.SEARCH to true), seen, "the pane is told that the person chose")
    }
}
