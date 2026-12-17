package dev.opencoach.mobile.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import kotlin.test.assertNotNull
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.AddMode
import dev.opencoach.mobile.ui.screens.food.AddPanel
import dev.opencoach.mobile.ui.screens.food.MealLogTags
import dev.opencoach.mobile.ui.screens.food.MealTags
import kotlin.test.Test
import kotlin.test.assertTrue

/** D97 3 "In Zoeken", slice 5: her meals above the rest, at most five, set apart by a rule, no plus; the row opens the log step and Back returns. */
@OptIn(ExperimentalTestApi::class)
class SavedMealsSearchUiTest {
    private var host: AppHost? = null

    private fun androidx.compose.ui.test.ComposeUiTest.search(query: String) {
        setContent {
            MealsStage.Stage(MealsStage.routes(), mutableListOf()) { h ->
                host = h
                LaunchedEffect(h) {
                    h.stores.food.open(null)
                    h.stores.foodAdd.ensureOpen("2026-12-01")
                    h.stores.foodAdd.selectMethod(AddMethod.SEARCH)
                    h.stores.foodAdd.setQuery(query)
                }
                Page(maxWidth = 580.dp) { AddPanel(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), AddMode.DOCKED) }
            }
        }
    }

    @Test
    fun `typed text shows her matching meals in a group with at most five rows and a rule under it`() = runDesktopComposeUiTest(393, 3000) {
        search("me")
        waitForTag(MealTags.GROUP)
        val rows = (1L..10L).count { !gone(MealTags.found(it)) }
        assertTrue(rows in 2..5, "$rows rows")
        assertTrue((1L..10L).all { gone(MealTags.plus(it)) }, "no plus in Zoeken")
        val group = tagged(MealTags.GROUP).fetchSemanticsNode().boundsInRoot
        val rule = tagged(MealTags.GROUP_RULE).fetchSemanticsNode().boundsInRoot
        assertTrue(rule.top >= group.bottom - 1f, "the rule is under the group: $rule vs $group")
    }

    @Test
    fun `one character shows no group`() = runDesktopComposeUiTest(393, 3000) {
        search("m")
        waitForIdle()
        assertTrue(gone(MealTags.GROUP))
    }

    /** Review S1 (found row): the row takes focus once after Back; typing until it goes and deleting until it returns leaves focus where it is. */
    @Test
    fun `a found row that comes back after typing does not take focus again`() = runDesktopComposeUiTest(393, 3000) {
        search("havermout")
        waitForTag(MealTags.found(1))
        tagged(MealTags.found(1)).performScrollTo().performClick()
        waitForTag(MealLogTags.STEP)
        tagged(MealTags.BACK).performClick()
        waitUntil(timeoutMillis = 10_000) { !gone(MealTags.found(1)) && tagged(MealTags.found(1)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true }
        val add = assertNotNull(host).stores.foodAdd
        waitUntil(timeoutMillis = 10_000) { add.meals.focusAsk.value == null }
        add.setQuery("havermoutzz")
        waitUntil(timeoutMillis = 10_000) { gone(MealTags.found(1)) }
        add.setQuery("havermout")
        waitForTag(MealTags.found(1))
        waitForIdle()
        assertTrue(tagged(MealTags.found(1)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) != true, "the row must not take focus from the field")
    }

    @Test
    fun `a found meal opens the log step and Back returns to Zoeken`() = runDesktopComposeUiTest(393, 3000) {
        search("havermout")
        waitForTag(MealTags.found(1))
        tagged(MealTags.found(1)).performScrollTo().performClick()
        waitForTag(MealLogTags.STEP)
        tagged(MealTags.BACK).performClick()
        waitForTag(MealTags.GROUP)
        assertTrue(gone(MealLogTags.STEP))
    }
}
