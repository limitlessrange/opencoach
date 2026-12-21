package dev.opencoach.mobile.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.state.MealPage
import dev.opencoach.mobile.ui.screens.food.MealChangeTags
import dev.opencoach.mobile.ui.screens.food.MealLogTags
import dev.opencoach.mobile.ui.screens.food.MealTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** D97 5 and 9, slice 4: the change page, a removal, the delete and what comes after it. */
@OptIn(ExperimentalTestApi::class)
class SavedMealsChangeUiTest {
    private var host: AppHost? = null

    private fun androidx.compose.ui.test.ComposeUiTest.change(writes: MutableList<String>, a11y: PlatformA11y? = null, routes: Map<String, String> = MealsStage.routes(), meal: Long = 1) {
        setContent { MealsStage.Stage(routes, writes, a11y) { host = it; MealsStage.Panel(it) } }
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.row(meal))
        tagged(MealTags.row(meal)).performScrollTo().performClick()
        waitForTag(MealLogTags.CHANGE)
        tagged(MealLogTags.CHANGE).performScrollTo().performClick()
        waitForTag(MealChangeTags.PAGE)
    }

    private fun form() = (host?.stores?.foodAdd?.meals?.page?.value as? MealPage.Change)?.form ?: error("no change page open")

    @Test
    fun `the page shows the name and a row for every item`() = runDesktopComposeUiTest(393, 3000) {
        change(mutableListOf())
        for (id in listOf(101L, 102L, 103L)) assertTrue(!gone(MealChangeTags.line(id)), "item $id")
        assertTrue(!gone(MealChangeTags.TOTAL), "the total line")
    }

    @Test
    fun `an untouched item goes up without a size`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        change(writes)
        form().setName("Havermout met banaan en meer")
        waitForIdle()
        tagged(MealChangeTags.SAVE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { writes.any { it.startsWith("PUT /api/food/meals/1") } }
        val put = writes.single { it.startsWith("PUT /api/food/meals/1") }
        assertTrue(!put.contains("\"amount\""), put)
    }

    @Test
    fun `removing items stops at one and then the verb is gone`() = runDesktopComposeUiTest(393, 3500) {
        change(mutableListOf())
        form().remove(101)
        waitForIdle()
        assertTrue(!gone(MealChangeTags.remove(102)) && !gone(MealChangeTags.remove(103)), "two left: both can go")
        form().remove(102)
        waitForIdle()
        assertTrue(gone(MealChangeTags.remove(103)), "one left: no way to remove it")
    }

    @Test
    fun `Verwijderen asks first and then deletes the meal and shows the list`() = runDesktopComposeUiTest(393, 3500) {
        val writes = mutableListOf<String>()
        change(writes)
        tagged(MealChangeTags.DELETE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Verwijderen") and !hasTestTag(MealChangeTags.DELETE)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(writes.none { it.startsWith("DELETE /api/food/meals") }, "nothing sent before the confirmation")
        onAllNodes(hasText("Verwijderen") and !hasTestTag(MealChangeTags.DELETE))[0].performScrollTo().performClick()
        waitForTag(MealTags.LIST)
        assertEquals(1, writes.count { it.startsWith("DELETE /api/food/meals/1") }, "$writes")
        assertTrue(gone(MealChangeTags.PAGE), "the page is gone")
    }

    @Test
    fun `deleting the last meal ends at the root`() = runDesktopComposeUiTest(393, 3500) {
        val routes = MealsStage.routes().also { it["/api/food/meals"] = ONE }
        change(mutableListOf(), routes = routes)
        tagged(MealChangeTags.DELETE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Verwijderen") and !hasTestTag(MealChangeTags.DELETE)).fetchSemanticsNodes().isNotEmpty() }
        routes["/api/food/meals"] = """{ "meals": [] }"""
        onAllNodes(hasText("Verwijderen") and !hasTestTag(MealChangeTags.DELETE))[0].performScrollTo().performClick()
        waitForTag(MealTags.NOTICE)
        assertTrue(gone(MealTags.LIST) && gone(MealChangeTags.PAGE) && gone(MealTags.DOOR), "the root without a door")
    }

    @Test
    fun `at the largest accessibility size the rows keep the width and nothing is cut`() = runDesktopComposeUiTest(393, 9000) {
        change(mutableListOf(), PlatformA11y.Ax5)
        val line = tagged(MealChangeTags.line(101)).fetchSemanticsNode().boundsInRoot
        assertTrue(line.width > 250f * density.density, "the line takes the width: $line")
        assertTrue(line.right <= 393f * density.density + 1f, "inside the screen: $line")
    }

    private companion object {
        val ONE = """{ "meals": [ { "id": 1, "name": "Havermout met banaan", "kcal": 412, "proteinG": 14.0, "carbsG": 62.0, "fatG": 9.0, "items": [
            { "id": 101, "source": "OFF", "name": "Havermout", "brand": "Huismerk", "amount": 60, "unit": "g", "portion": null, "count": null, "kcal": 225, "proteinG": 8.0, "carbsG": 38.0, "fatG": 4.0, "alcoholG": null },
            { "id": 102, "source": "QUICK", "name": "Koffie met melk", "brand": null, "amount": 1, "unit": "serving", "portion": null, "count": null, "kcal": 82, "proteinG": 5.0, "carbsG": 8.0, "fatG": 5.0, "alcoholG": null } ] } ] }"""
    }
}
