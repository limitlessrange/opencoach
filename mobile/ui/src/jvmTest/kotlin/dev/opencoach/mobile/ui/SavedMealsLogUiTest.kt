package dev.opencoach.mobile.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.state.MealPage
import dev.opencoach.mobile.ui.screens.food.MealLogTags
import dev.opencoach.mobile.ui.screens.food.MealTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** D97 4 and 9, slice 2: the log step, with its stepper, its preview, its items and Toevoegen. */
@OptIn(ExperimentalTestApi::class)
class SavedMealsLogUiTest {
    private var host: AppHost? = null

    private fun androidx.compose.ui.test.ComposeUiTest.step(writes: MutableList<String>, a11y: PlatformA11y? = null, routes: Map<String, String> = MealsStage.routes()) {
        setContent { MealsStage.Stage(routes, writes, a11y) { host = it; MealsStage.Panel(it) } }
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.row(1))
        tagged(MealTags.row(1)).performScrollTo().performClick()
        waitForTag(MealLogTags.STEP)
    }

    private fun form() = (host?.stores?.foodAdd?.meals?.page?.value as? MealPage.Detail)?.form ?: error("no log step open")

    private fun androidx.compose.ui.test.ComposeUiTest.stepperSpoken(): String =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.StateDescription) }.single { it.contains("portie") }.replace(dev.opencoach.mobile.text.FoodText.NBSP.toString(), " ")

    @Test
    fun `a meal opens with its name its preview and every item as one stop`() = runDesktopComposeUiTest(393, 2400) {
        step(mutableListOf())
        assertEquals("Havermout met banaan", onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.joinToString("") }.first { it.startsWith("Havermout") })
        for (id in listOf(101L, 102L, 103L)) {
            val node = onNodeWithTag(MealLogTags.item(id)).fetchSemanticsNode()
            val spoken = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().single()
            assertTrue(spoken.contains("kcal"), spoken)
            assertTrue(node.children.isEmpty(), "one stop: the row hides its parts")
        }
    }

    @Test
    fun `the stepper moves in half portions and the preview follows`() = runDesktopComposeUiTest(393, 2400) {
        step(mutableListOf())
        waitForIdle()
        assertEquals("1 portie", stepperSpoken())
        form().step(1)
        waitUntil(timeoutMillis = 10_000) { stepperSpoken() == "1,5 porties" }
        assertEquals("1,5", form().state.value.portions)
    }

    @Test
    fun `a bad portions text is spoken with the stepper and sends nothing`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        step(writes)
        form().setPortions("abc")
        form().commit()
        waitUntil(timeoutMillis = 10_000) { stepperSpoken().contains(". ") }
        assertTrue(writes.none { it.startsWith("POST /api/food/days") }, "$writes")
    }

    @Test
    fun `Toevoegen logs the portions to the picked meal and returns to the root`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        step(writes)
        form().step(1)
        waitForIdle()
        tagged(MealLogTags.ADD).performScrollTo().performClick()
        waitForTag(MealTags.DOOR)
        val post = writes.single { it.startsWith("POST /api/food/days/2026-12-01/meals") }
        assertTrue(post.contains("\"mealId\":1") && post.contains("\"portions\":1.5"), post)
        assertTrue(gone(MealLogTags.STEP), "back at the root")
    }

    /** The width the field's text needs against the width the field has: a field narrower than its text scrolls it out of sight (M1). */
    private fun androidx.compose.ui.test.ComposeUiTest.fieldRoom(): Pair<Float, Float> {
        val node = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText), useUnmergedTree = true).fetchSemanticsNodes().first()
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        node.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        val text = results.firstOrNull()?.let { it.getLineRight(0) - it.getLineLeft(0) } ?: error("no text layout")
        return text to node.boundsInRoot.width
    }

    @Test
    fun `the portions field is wide enough for its text at the largest accessibility size`() = runDesktopComposeUiTest(393, 6000) {
        step(mutableListOf(), PlatformA11y.Ax5)
        for (text in listOf("1,5", "12,25")) {
            form().setPortions(text)
            waitForIdle()
            val (needed, has) = fieldRoom()
            // The field's padding (24 dp) and 8 dp of slack: a field exactly as wide as its text scrolls it away as soon as the real font is wider.
            val padding = 32f * density.density
            assertTrue(needed + padding <= has, "$text needs $needed px plus $padding px of padding and slack and the field is $has px")
        }
    }

    @Test
    fun `the item names keep the width at an accessibility size and the amounts stack under them`() = runDesktopComposeUiTest(393, 6000) {
        step(mutableListOf(), PlatformA11y.Ax5)
        val node = tagged(MealLogTags.item(101)).fetchSemanticsNode()
        assertTrue(node.boundsInRoot.width > 250f * density.density, "the row takes the width: ${node.boundsInRoot}")
        assertTrue(node.boundsInRoot.height > 60f * density.density, "stacked: ${node.boundsInRoot}")
    }
}
