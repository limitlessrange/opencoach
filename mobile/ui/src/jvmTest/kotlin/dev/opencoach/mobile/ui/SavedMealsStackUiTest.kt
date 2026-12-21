package dev.opencoach.mobile.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.state.MealFrom
import dev.opencoach.mobile.ui.screens.food.MealChangeTags
import dev.opencoach.mobile.ui.screens.food.MealLogTags
import dev.opencoach.mobile.ui.screens.food.MealPageRoute
import dev.opencoach.mobile.ui.screens.food.MealSaveRoute
import dev.opencoach.mobile.ui.screens.food.MealTags
import dev.opencoach.mobile.ui.screens.food.SaveTags
import dev.opencoach.mobile.text.known
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * D97 3 on a phone under the SwiftUI shell: every page of the native stack is its own composition and draws ITS page (the list under the log step stays the
 * list), the day page says when the pages are drawn in place (from 940 pt), and the save sheet holds the store's form.
 */
@OptIn(ExperimentalTestApi::class)
class SavedMealsStackUiTest {
    private var host: AppHost? = null
    private val h get() = host ?: error("no host")
    private val flow get() = h.stores.foodAdd.meals

    private fun androidx.compose.ui.test.ComposeUiTest.route(key: String) {
        setContent {
            MealsStage.Stage(MealsStage.routes(), mutableListOf()) {
                host = it
                androidx.compose.runtime.LaunchedEffect(it) { it.stores.food.open(null); it.stores.foodAdd.ensureOpen("2026-12-01") }
                MealPageRoute(it.stores.foodAdd, it.stores.food, key)
            }
        }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.food?.meals?.state?.value?.known != null }
    }

    @Test
    fun `the list page stays the list while the log step is the page on top`() = runDesktopComposeUiTest(393, 2400) {
        route("food-meals")
        flow.openList()
        flow.openMeal(1, MealFrom.LIST)
        waitForIdle()
        waitForTag(MealTags.LIST)
        assertTrue(gone(MealLogTags.STEP), "the log step is the next page of the stack, not this one")
    }

    @Test
    fun `the log step page keeps its content while its pop is still animating`() = runDesktopComposeUiTest(393, 2400) {
        route("food-meal")
        assertTrue(gone(MealLogTags.STEP), "no meal is open yet")
        flow.openList()
        flow.openMeal(1, MealFrom.LIST)
        waitForTag(MealLogTags.STEP)
        flow.back()
        waitForIdle()
        assertTrue(!gone(MealLogTags.STEP), "back left the page in the store; the page that is going keeps what it showed")
    }

    @Test
    fun `the log step page also draws under the change page`() = runDesktopComposeUiTest(393, 2400) {
        route("food-meal")
        flow.openMeal(1, MealFrom.SEARCH)
        waitForTag(MealLogTags.STEP)
        flow.openChange()
        waitForIdle()
        assertTrue(!gone(MealLogTags.STEP))
        assertTrue(gone(MealChangeTags.PAGE), "the change page is its own page of the stack")
    }

    @Test
    fun `the change page draws only for the change page`() = runDesktopComposeUiTest(393, 2400) {
        route("food-meal-change")
        flow.openMeal(1, MealFrom.SEARCH)
        waitForIdle()
        assertTrue(gone(MealChangeTags.PAGE), "the log step is open, not the change page")
        flow.openChange()
        waitForTag(MealChangeTags.PAGE)
    }

    @Test
    fun `the day says it is docked from 940 pt wide and not on a phone`() = runDesktopComposeUiTest(1100, 1800) {
        setContent { MealsStage.Stage(MealsStage.routes(), mutableListOf()) { host = it; MealsStage.Day(it) } }
        waitUntil(timeoutMillis = 10_000) { flow.docked.value }
        assertTrue(flow.docked.value)
    }

    @Test
    fun `a phone day is not docked`() = runDesktopComposeUiTest(393, 1800) {
        setContent { MealsStage.Stage(MealsStage.routes(), mutableListOf()) { host = it; MealsStage.Day(it) } }
        waitForTag(SaveTags.verb(MealSlot.BREAKFAST))
        assertFalse(flow.docked.value)
    }

    @Test
    fun `the save sheet draws the form the store holds and nothing without one`() = runDesktopComposeUiTest(393, 2400) {
        setContent {
            MealsStage.Stage(MealsStage.routes(), mutableListOf()) {
                host = it
                androidx.compose.runtime.LaunchedEffect(it) { it.stores.food.open(null) }
                MealSaveRoute(it.stores.food)
            }
        }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.food?.meals?.verbShown(MealSlot.BREAKFAST) == true }
        assertTrue(gone(SaveTags.FORM), "no form is open")
        h.stores.food.meals.openSave(MealSlot.BREAKFAST)
        waitForTag(SaveTags.FORM)
        assertTrue(gone(SaveTags.TITLE) && gone(SaveTags.SAVE), "the sheet's bar has the title and the buttons")
        h.stores.food.meals.closeSave()
        waitForIdle()
        assertTrue(gone(SaveTags.FORM))
        assertEquals(null, h.stores.food.meals.saveForm.value)
    }
}
