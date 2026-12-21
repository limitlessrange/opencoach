package dev.opencoach.mobile.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.ui.screens.food.SaveTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** D97 2 and 9, slice 3: the verbs row under a meal with items, the save form in place, its ticks, the replace question and the width that stays. */
@OptIn(ExperimentalTestApi::class)
class SavedMealsSaveUiTest {
    private var host: AppHost? = null

    private fun androidx.compose.ui.test.ComposeUiTest.day(writes: MutableList<String>, a11y: PlatformA11y? = null, routes: Map<String, String> = MealsStage.routes()) {
        setContent { MealsStage.Stage(routes, writes, a11y) { host = it; MealsStage.Day(it) } }
        waitForTag(SaveTags.verb(MealSlot.BREAKFAST))
    }

    private fun form() = host?.stores?.food?.meals?.saveForm?.value ?: error("no save form open")

    private fun androidx.compose.ui.test.ComposeUiTest.open(slot: MealSlot = MealSlot.BREAKFAST) {
        tagged(SaveTags.verb(slot)).performScrollTo().performClick()
        waitForTag(SaveTags.FORM)
    }

    @Test
    fun `a slot with saveable items offers the verb and an empty slot does not`() = runDesktopComposeUiTest(393, 3000) {
        day(mutableListOf())
        assertTrue(!gone(SaveTags.verb(MealSlot.LUNCH)), "lunch has two items")
        assertTrue(gone(SaveTags.verb(MealSlot.SNACK)), "the snack slot is empty")
    }

    @Test
    fun `the verb opens the form in place of the verb row with the name field and a tick per item`() = runDesktopComposeUiTest(393, 3000) {
        day(mutableListOf())
        open()
        assertTrue(gone(SaveTags.verb(MealSlot.BREAKFAST)), "the form replaces the verb row")
        for (id in listOf(31L, 32L, 33L)) assertTrue(!gone(SaveTags.row(id)), "row $id")
        val spoken = SemanticsNodeInteractionSpoken(onNodeWithTag(SaveTags.row(31))).single()
        assertTrue(spoken.startsWith("Havermout"), spoken)
    }

    @Test
    fun `an untick leaves the item out and Opslaan sends only the ticked ids`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        day(writes)
        open()
        form().setName("Ontbijt")
        form().toggle(33)
        waitForIdle()
        tagged(SaveTags.SAVE).performScrollTo().performClick()
        waitForTag(SaveTags.notice(MealSlot.BREAKFAST))
        val post = writes.single { it.startsWith("POST /api/food/meals") }
        assertTrue(post.contains("\"name\":\"Ontbijt\"") && post.contains("31") && post.contains("32") && !post.contains("33") && !post.contains("\"replace\":true"), post)
        assertTrue(gone(SaveTags.FORM), "the form closed")
    }

    @Test
    fun `a name that is taken asks and only Vervangen sends replace true`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val routes = MealsStage.routes().also { it["POST /api/food/meals"] = MealsStage.wrapped("saved-meals-taken-post") }
        day(writes, routes = routes)
        open()
        form().setName("Havermout met banaan")
        waitForIdle()
        tagged(SaveTags.SAVE).performScrollTo().performClick()
        waitForTag(SaveTags.QUESTION)
        assertTrue(writes.none { it.contains("\"replace\":true") }, "$writes")
        routes["POST /api/food/meals"] = MealsStage.wrapped("saved-meals-save-201")
        tagged(SaveTags.REPLACE).performScrollTo().performClick()
        waitForTag(SaveTags.notice(MealSlot.BREAKFAST))
        assertEquals(1, writes.count { it.startsWith("POST /api/food/meals") && it.contains("\"replace\":true") }, "$writes")
    }

    @Test
    fun `the form keeps its place and width across a tick and the question`() = runDesktopComposeUiTest(393, 3000) {
        val routes = MealsStage.routes().also { it["POST /api/food/meals"] = MealsStage.wrapped("saved-meals-taken-post") }
        day(mutableListOf(), routes = routes)
        open()
        form().setName("Havermout met banaan")
        waitForIdle()
        val before = tagged(SaveTags.FORM).fetchSemanticsNode().boundsInRoot
        form().toggle(33)
        waitForIdle()
        val ticked = tagged(SaveTags.FORM).fetchSemanticsNode().boundsInRoot
        assertEquals(before.left, ticked.left)
        assertEquals(before.top, ticked.top)
        assertEquals(before.width, ticked.width)
        tagged(SaveTags.SAVE).performScrollTo().performClick()
        waitForTag(SaveTags.QUESTION)
        val asked = tagged(SaveTags.FORM).fetchSemanticsNode().boundsInRoot
        assertEquals(before.left, asked.left)
        assertEquals(before.top, asked.top)
        assertEquals(before.width, asked.width)
    }

    @Test
    fun `the form keeps its place and width at the largest accessibility size`() = runDesktopComposeUiTest(393, 9000) {
        val routes = MealsStage.routes().also { it["POST /api/food/meals"] = MealsStage.wrapped("saved-meals-taken-post") }
        day(mutableListOf(), PlatformA11y.Ax5, routes)
        open()
        form().setName("Havermout met banaan")
        waitForIdle()
        val before = tagged(SaveTags.FORM).fetchSemanticsNode().boundsInRoot
        form().toggle(33)
        tagged(SaveTags.SAVE).performScrollTo().performClick()
        waitForTag(SaveTags.QUESTION)
        val asked = tagged(SaveTags.FORM).fetchSemanticsNode().boundsInRoot
        assertEquals(before.top, asked.top)
        assertEquals(before.left, asked.left)
        assertEquals(before.width, asked.width)
    }

    @Test
    fun `at the largest accessibility size Annuleren and Opslaan stack and keep the full width`() = runDesktopComposeUiTest(393, 9000) {
        day(mutableListOf(), PlatformA11y.Ax5)
        open()
        val save = tagged(SaveTags.SAVE).fetchSemanticsNode().boundsInRoot
        val cancel = tagged(SaveTags.CANCEL).fetchSemanticsNode().boundsInRoot
        assertTrue(save.width > 250f * density.density && cancel.width > 250f * density.density, "no word breaks in a narrow button: $save $cancel")
        assertTrue(cancel.top >= save.bottom - 1f, "Annuleren under Opslaan: $cancel vs $save")
    }

    @Test
    fun `a stale answer keeps the typed name and says so in a line`() = runDesktopComposeUiTest(393, 3000) {
        val routes = MealsStage.routes().also { it["POST /api/food/meals"] = """409 {"code":"MEAL_STALE"}""" }
        day(mutableListOf(), routes = routes)
        open()
        form().setName("Ontbijt")
        waitForIdle()
        tagged(SaveTags.SAVE).performScrollTo().performClick()
        waitForTag(SaveTags.STALE)
        assertEquals("Ontbijt", form().state.value.name)
    }

    @Test
    fun `a typed name asks before the form is dropped`() = runDesktopComposeUiTest(393, 3000) {
        day(mutableListOf())
        open()
        form().setName("Ontbijt")
        waitForIdle()
        tagged(SaveTags.CANCEL).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { form().state.value.discardAsk || !gone(SaveTags.FORM) }
        assertTrue(!gone(SaveTags.FORM), "the form stays until she confirms")
    }
}
