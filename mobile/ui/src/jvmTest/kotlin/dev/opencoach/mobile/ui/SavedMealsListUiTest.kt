package dev.opencoach.mobile.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.state.AddedLine
import dev.opencoach.mobile.state.MealFocusTarget
import dev.opencoach.mobile.state.MealPage
import dev.opencoach.mobile.ui.screens.food.SaveTags
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import dev.opencoach.mobile.text.MealsState
import dev.opencoach.mobile.ui.screens.food.MealLogTags
import dev.opencoach.mobile.ui.screens.food.MealTags
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** D97 3 and 9, slice 1: the door in the root, the list, the filter, the "+". The routes are the ADR's contract fixtures. */
@OptIn(ExperimentalTestApi::class)
class SavedMealsListUiTest {
    private fun androidx.compose.ui.test.ComposeUiTest.panel(routes: Map<String, String>, writes: MutableList<String>) {
        setContent { MealsStage.Stage(routes, writes) { MealsStage.Panel(it) } }
    }

    @Test
    fun `the door shows the count above the methods and reads as one button`() = runDesktopComposeUiTest(393, 1800) {
        panel(MealsStage.routes(), mutableListOf())
        waitForTag(MealTags.DOOR)
        assertEquals(listOf("Mijn maaltijden, 10"), SemanticsNodeInteractionSpoken(tagged(MealTags.DOOR)))
        val door = tagged(MealTags.DOOR).fetchSemanticsNode().boundsInRoot
        val methods = onAllNodes(hasText("Zoeken"), useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        assertTrue(door.top < methods, "the door is above the method row: $door vs $methods")
    }

    /** The panel, and the host once the stage made it: a test waits for the LIST's answer (not for the methods, which draw before it) before it asserts "no door". */
    private fun androidx.compose.ui.test.ComposeUiTest.panelHost(routes: Map<String, String>): () -> AppHost? {
        var host: AppHost? = null
        setContent { MealsStage.Stage(routes, mutableListOf()) { host = it; MealsStage.Panel(it) } }
        return { host }
    }

    @Test
    fun `no door while she has no meals`() = runDesktopComposeUiTest(393, 1800) {
        val routes = MealsStage.routes().also { it["/api/food/meals"] = """{ "meals": [] }""" }
        val host = panelHost(routes)
        waitUntil(timeoutMillis = 10_000) { host()?.stores?.food?.meals?.state?.value is MealsState.Loaded }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Zoeken"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(gone(MealTags.DOOR))
    }

    @Test
    fun `an older server without the list shows no door`() = runDesktopComposeUiTest(393, 1800) {
        val routes = MealsStage.routes().also { it["/api/food/meals"] = """404 {"code":"NOT_FOUND"}""" }
        val host = panelHost(routes)
        waitUntil(timeoutMillis = 10_000) { host()?.stores?.food?.meals?.state?.value is MealsState.Unsupported }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Zoeken"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(gone(MealTags.DOOR))
    }

    @Test
    fun `the list holds every meal with a plus and the filter shows above eight meals`() = runDesktopComposeUiTest(393, 4000) {
        panel(MealsStage.routes(), mutableListOf())
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.LIST)
        assertTrue(!gone(MealTags.FILTER), "ten meals: the filter shows")
        assertEquals(10, (1L..10L).count { !gone(MealTags.plus(it)) })
        val spoken = SemanticsNodeInteractionSpoken(tagged(MealTags.row(1))).single()
        assertTrue(spoken.startsWith("Havermout met banaan") && spoken.contains("412 kcal"), spoken)
    }

    @Test
    fun `typing in the filter that matches nothing says so and keeps no rows`() = runDesktopComposeUiTest(393, 4000) {
        panel(MealsStage.routes(), mutableListOf())
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.FILTER)
        tagged(MealTags.FILTER).performTextInput("zzzz")
        waitForTag(MealTags.NO_MATCH)
        assertEquals(0, (1L..10L).count { !gone(MealTags.row(it)) })
    }

    @Test
    fun `the plus logs the meal once and returns to the root with the result line and the undo`() = runDesktopComposeUiTest(393, 4000) {
        val writes = mutableListOf<String>()
        panel(MealsStage.routes(), writes)
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.plus(1))
        tagged(MealTags.plus(1)).performScrollTo().performClick()
        waitForTag(MealTags.DOOR)
        assertEquals(1, writes.count { it.startsWith("POST /api/food/days/2026-12-01/meals") }, "$writes")
        assertTrue(writes.single { it.startsWith("POST /api/food/days/2026-12-01/meals") }.contains("\"mealId\":1"), "$writes")
        assertTrue(gone(MealTags.LIST), "back at the root")
    }

    private fun androidx.compose.ui.test.ComposeUiTest.waitFocused(tag: String) {
        waitForTag(tag)
        waitUntil(timeoutMillis = 10_000) { tagged(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true }
    }

    /** Review S6: the docked panel has no bar to move accessibility focus, so each page does it (the test reads the focused node). */
    @Test
    fun `in the docked panel focus goes to the heading of a page and back to the row and the door`() = runDesktopComposeUiTest(393, 4000) {
        val host = panelHost(MealsStage.routes())
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitFocused(MealTags.HEADING)
        tagged(MealTags.row(1)).performScrollTo().performClick()
        waitFocused(MealLogTags.TITLE)
        tagged(MealTags.BACK).performClick()
        waitFocused(MealTags.row(1))
        tagged(MealTags.BACK).performClick()
        waitFocused(MealTags.DOOR)
        assertEquals(MealPage.Root, host()?.stores?.foodAdd?.meals?.page?.value)
        // Review S1: the ask is spent once the focus is put, so a door or row that composes again does not take it back.
        waitUntil(timeoutMillis = 10_000) { host()?.stores?.foodAdd?.meals?.focusAsk?.value == null }
    }

    /** Review S4: after "+" in the docked panel the result line of the meal takes focus (the page that had it is gone), and the ask is spent. */
    @Test
    fun `in the docked panel the result line of a meal takes focus after the plus`() = runDesktopComposeUiTest(393, 4000) {
        val host = panelHost(MealsStage.routes())
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.plus(1))
        tagged(MealTags.plus(1)).performScrollTo().performClick()
        waitFocused(MealTags.RESULT)
        waitUntil(timeoutMillis = 10_000) { host()?.stores?.foodAdd?.meals?.focusAsk?.value == null }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.titledPanelHost(routes: Map<String, String>): () -> AppHost? {
        var host: AppHost? = null
        setContent { MealsStage.Stage(routes, mutableListOf()) { host = it; MealsStage.Panel(it, title = true) } }
        return { host }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.hasLine(text: String) =
        onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Review S1 (list row): after a back the row takes focus once; a filter typed later does not hand it to the row when it returns. */
    @Test
    fun `a list row that comes back after typing in the filter does not take focus again`() = runDesktopComposeUiTest(393, 4000) {
        val host = panelHost(MealsStage.routes())
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.row(1))
        tagged(MealTags.row(1)).performScrollTo().performClick()
        waitFocused(MealLogTags.TITLE)
        tagged(MealTags.BACK).performClick()
        waitFocused(MealTags.row(1))
        val flow = assertNotNull(host()).stores.foodAdd.meals
        waitUntil(timeoutMillis = 10_000) { flow.focusAsk.value == null }
        flow.setFilter("zzzz")
        waitUntil(timeoutMillis = 10_000) { gone(MealTags.row(1)) }
        flow.setFilter("")
        waitForTag(MealTags.row(1))
        waitForIdle()
        assertTrue(tagged(MealTags.row(1)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) != true, "the row must not take focus from the filter")
    }

    /** Review S3: the list that closes by itself (retry or re-read finds no meal) leaves focus on the root's title in the docked panel. */
    @Test
    fun `an empty retry ends with focus on the title of the root`() = runDesktopComposeUiTest(393, 4000) {
        val routes = MealsStage.routes().also { it["/api/food/meals"] = """500 {"code":"INTERNAL"}""" }
        titledPanelHost(routes)
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.RETRY)
        routes["/api/food/meals"] = """{ "meals": [] }"""
        tagged(MealTags.RETRY).performClick()
        waitFocused(MealTags.ROOT_TITLE)
    }

    @Test
    fun `an empty re-read of an open list ends with focus on the title of the root`() = runDesktopComposeUiTest(393, 4000) {
        val routes = MealsStage.routes()
        val host = titledPanelHost(routes)
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.LIST)
        routes["/api/food/meals"] = """{ "meals": [] }"""
        assertNotNull(host()).stores.food.tabSelected()
        waitFocused(MealTags.ROOT_TITLE)
        assertTrue(gone(MealTags.LIST))
    }

    private fun androidx.compose.ui.test.ComposeUiTest.focused(tag: String) =
        tagged(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true

    /** The heading took focus after the retry; the first character in the filter must not give it focus once more. */
    @Test
    fun `typing in the filter after a retry leaves focus out of the heading`() = runDesktopComposeUiTest(393, 4000) {
        val routes = MealsStage.routes()
        val good = routes["/api/food/meals"].orEmpty()
        routes["/api/food/meals"] = """500 {"code":"INTERNAL"}"""
        titledPanelHost(routes)
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.RETRY)
        routes["/api/food/meals"] = good
        tagged(MealTags.RETRY).performClick()
        waitForTag(MealTags.FILTER)
        waitFocused(MealTags.HEADING)
        tagged(MealTags.FILTER).performTextInput("h")
        waitForIdle()
        assertTrue(!focused(MealTags.HEADING), "the field keeps the focus while she types")
    }

    /** D97 6: "+" on the last meal, which is gone: the error line at the root has the focus, not the panel's title. */
    @Test
    fun `the error line of a last meal that is gone takes focus and not the title`() = runDesktopComposeUiTest(393, 4000) {
        val first = requireNotNull(Json.parseToJsonElement(MealsStage.fx("saved-meals-list")).jsonObject["meals"]).jsonArray.first()
        val routes = MealsStage.routes().also {
            it["/api/food/meals"] = """{ "meals": [$first] }"""
            it["POST /api/food/days/2026-12-01/meals"] = """404 {"code":"SAVED_MEAL_NOT_FOUND"}"""
        }
        titledPanelHost(routes)
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.plus(1))
        tagged(MealTags.plus(1)).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { gone(MealTags.LIST) }
        waitForTag(MealTags.NOTICE)
        waitForIdle()
        assertTrue(focused(MealTags.NOTICE), "the line has the focus")
        assertTrue(!focused(MealTags.ROOT_TITLE))
    }

    /** Review N4: with a notice of the meals flow and the day's "verwijderd" line both set, the root draws only the notice. */
    @Test
    fun `the root draws one line when a notice and a deleted line both exist`() = runDesktopComposeUiTest(393, 4000) {
        val first = requireNotNull(Json.parseToJsonElement(MealsStage.fx("saved-meals-list")).jsonObject["meals"]).jsonArray.first()
        val routes = MealsStage.routes().also {
            it["/api/food/meals"] = """{ "meals": [$first] }"""
            it["POST /api/food/days/2026-12-01/meals"] = """404 {"code":"SAVED_MEAL_NOT_FOUND"}"""
        }
        val host = panelHost(routes)
        waitForTag(MealTags.DOOR)
        val food = assertNotNull(host()).stores.food
        food.added(AddedLine("Pannenkoek", MealSlot.BREAKFAST, date = "2026-12-01"), listOf(99))
        food.undo()
        waitUntil(timeoutMillis = 10_000) { hasLine("Pannenkoek verwijderd") }
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.plus(1))
        tagged(MealTags.plus(1)).performScrollTo().performClick()
        waitForTag(MealTags.NOTICE)
        waitUntil(timeoutMillis = 10_000) { gone(MealTags.LIST) }
        assertTrue(!hasLine("Pannenkoek verwijderd"), "the deleted line gives way to the notice")
    }

    /** Review M1: the day page draws the line of an add (and of a delete) only on the day its entries are on. */
    @Test
    fun `the day page draws the added line only on the day of its entries`() = runDesktopComposeUiTest(393, 4000) {
        var host: AppHost? = null
        setContent { MealsStage.Stage(MealsStage.routes(), mutableListOf()) { host = it; MealsStage.Day(it) } }
        waitForTag(SaveTags.verb(MealSlot.BREAKFAST))
        val food = assertNotNull(host).stores.food
        food.added(AddedLine("Pannenkoek", MealSlot.BREAKFAST, date = "2026-12-01"))
        waitUntil(timeoutMillis = 10_000) { hasLine("Pannenkoek") }
        food.added(AddedLine("Roerei", MealSlot.BREAKFAST, date = "2026-11-30"))
        waitUntil(timeoutMillis = 10_000) { !hasLine("Pannenkoek") }
        waitForIdle()
        assertTrue(!hasLine("Roerei"), "an entry of another day has no line on this page")
    }

    /** Review M1: the docked panel and the open "+" sheet share one flow; behind the sheet the panel stays at its root. */
    @Test
    fun `the docked panel stays at its root while the add sheet shows the pages`() = runDesktopComposeUiTest(393, 4000) {
        val host = panelHost(MealsStage.routes())
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.LIST)
        val flow = assertNotNull(host()).stores.foodAdd.meals
        flow.setSheetOpen(true)
        waitUntil(timeoutMillis = 10_000) { gone(MealTags.LIST) }
        waitForTag(MealTags.DOOR)
        assertEquals(MealPage.Browse, flow.page.value, "the flow itself stays on the list: the sheet shows it")
        flow.setSheetOpen(false)
        waitForTag(MealTags.LIST)
    }

    /** #236: a focus ask made while the "+" sheet is open belongs to the sheet's page; the panel behind it leaves it. */
    @Test
    fun `the panel behind the add sheet does not spend a focus ask`() = runDesktopComposeUiTest(393, 4000) {
        val host = panelHost(MealsStage.routes())
        waitForTag(MealTags.DOOR)
        val flow = assertNotNull(host()).stores.foodAdd.meals
        flow.setSheetOpen(true)
        waitForIdle()
        flow.openList()
        flow.back()
        waitForTag(MealTags.DOOR)
        waitForIdle()
        mainClock.advanceTimeBy(500)
        waitForIdle()
        assertEquals(MealFocusTarget.DOOR, flow.focusAsk.value?.target)
    }
}
