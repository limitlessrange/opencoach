package dev.opencoach.mobile.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.test.assertEquals
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.ui.screens.food.FoodDayScreen
import dev.opencoach.mobile.ui.screens.food.FoodNav
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.today.BurnedTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** ADR 0022 F40: on the Eten page of a day before today the block of "Gegeten en verbrand" stands right above the tick. */
@OptIn(ExperimentalTestApi::class)
class FoodLogBlockUiTest {
    private val past = "2026-11-30"
    private fun fixture(name: String) = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "$name.json").readText()
    private fun day(status: String) = fixture("food-past").replaceFirst("\"incomplete\": true", "\"incomplete\": false, \"logStatus\": \"$status\"")

    @Test
    fun `a low day says so above the tick and its button confirms the day`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val routes = mapOf("/api/food?date=$past" to day("LOW"), "PUT /api/food/days/$past" to "204 ")
        setContent {
            MealsStage.Stage(routes, writes) { host ->
                LaunchedEffect(host) { host.stores.food.meals.ensure() }
                FoodDayScreen(host.stores.food, host.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), past)
            }
        }
        waitForTag(BurnedTags.logButton(past))
        val button = tagged(BurnedTags.logButton(past)).fetchSemanticsNode().boundsInRoot
        val tick = onNodeWithText(Lang.NL.food["food.incomplete"], useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(button.bottom <= tick.top, "the block stands above the tick ($button, $tick)")
        tagged(BurnedTags.logButton(past)).performClick()
        waitUntil(timeoutMillis = 10_000) { writes.any { it.startsWith("PUT /api/food/days/$past") && "\"complete\":true" in it } }
    }

    /** Review R4 finding 3: Gewicht's door pushes the day page on the tab's own store. */
    @Test
    fun `a pushed day gives the tab its day and its line back when it leaves`() = runDesktopComposeUiTest(393, 3000) {
        var pushed by mutableStateOf(false)
        var store: dev.opencoach.mobile.state.FoodStore? = null
        setContent {
            MealsStage.Stage(mapOf("/api/food?date=$past" to day("MARKED")), mutableListOf()) { host ->
                store = host.stores.food
                if (pushed) FoodDayScreen(host.stores.food, host.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), past, givesBack = true)
            }
        }
        waitForIdle()
        val food = checkNotNull(store)
        food.open(null)
        waitUntil(timeoutMillis = 10_000) { food.loaded() != null }
        val line = dev.opencoach.mobile.state.AddedLine("Kwark", dev.opencoach.mobile.api.MealSlot.LUNCH, date = food.date.value)
        food.added(line)
        val before = food.date.value
        pushed = true
        waitUntil(timeoutMillis = 10_000) { food.date.value == past }
        pushed = false
        waitForIdle()
        assertEquals(before, food.date.value)
        assertEquals(line, food.added.value)
    }

    @Test
    fun `a marked day has the tick only`()= runDesktopComposeUiTest(393, 3000) {
        setContent {
            MealsStage.Stage(mapOf("/api/food?date=$past" to day("MARKED")), mutableListOf()) { host ->
                FoodDayScreen(host.stores.food, host.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), past)
            }
        }
        waitUntil(timeoutMillis = 10_000) { onNodeWithText(Lang.NL.food["food.incomplete"], useUnmergedTree = true).let { n -> runCatching { n.fetchSemanticsNode() }.isSuccess } }
        waitForIdle()
        assertTrue(gone(BurnedTags.logButton(past)))
    }
}
