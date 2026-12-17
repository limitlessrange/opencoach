@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package dev.opencoach.mobile.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.state.AddMethod
import dev.opencoach.mobile.state.AddedLine
import dev.opencoach.mobile.state.MealPage
import dev.opencoach.mobile.text.FixedMealItems
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.SavedMealText
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.AddMode
import dev.opencoach.mobile.ui.screens.food.AddPanel
import dev.opencoach.mobile.ui.screens.food.MealChangeTags
import dev.opencoach.mobile.ui.screens.food.MealLogTags
import dev.opencoach.mobile.ui.screens.food.MealTags
import dev.opencoach.mobile.ui.screens.food.OwnTags
import dev.opencoach.mobile.ui.screens.food.SaveTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The design review of the saved-meals screens (D97 round 2): geometry, one spoken node, the delete question, the long name, one filled button. */
class SavedMealsReviewUiTest {
    private var host: AppHost? = null
    private val long = "Pasta met tomatensaus, courgette, champignons plus basilicum"

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.firstOrNull() ?: error("no text layout on $node")
    }

    private fun ComposeUiTest.panel(a11y: PlatformA11y? = null, routes: Map<String, String> = MealsStage.routes(), writes: MutableList<String> = mutableListOf()) {
        setContent { MealsStage.Stage(routes, writes, a11y) { host = it; MealsStage.Panel(it) } }
        waitForTag(MealTags.DOOR)
    }

    private fun ComposeUiTest.day(a11y: PlatformA11y? = null) {
        setContent { MealsStage.Stage(MealsStage.routes(), mutableListOf(), a11y) { host = it; MealsStage.Day(it) } }
        waitForTag(SaveTags.verb(MealSlot.BREAKFAST))
    }

    private fun ComposeUiTest.openSave() {
        tagged(SaveTags.verb(MealSlot.BREAKFAST)).performScrollTo().performClick()
        waitForTag(SaveTags.FORM)
    }

    private fun ComposeUiTest.openChange(meal: Long, writes: MutableList<String> = mutableListOf(), routes: Map<String, String> = MealsStage.routes(), a11y: PlatformA11y? = null) {
        panel(a11y, routes, writes)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.row(meal))
        tagged(MealTags.row(meal)).performScrollTo().performClick()
        waitForTag(MealLogTags.CHANGE)
        tagged(MealLogTags.CHANGE).performScrollTo().performClick()
        waitForTag(MealChangeTags.PAGE)
    }

    private fun changeForm() = (host?.stores?.foodAdd?.meals?.page?.value as? MealPage.Change)?.form ?: error("no change page open")

    // ---- S2: the tick sits on the first line of the name ----

    private fun ComposeUiTest.boxAgainstFirstLine(id: Long) {
        val box = tagged(SaveTags.box(id)).fetchSemanticsNode().boundsInRoot
        val name = tagged(SaveTags.rowName(id)).fetchSemanticsNode()
        val l = layoutOf(name)
        // The first line as it sits inside the node (the font may overhang the node by a pixel).
        val lineCentre = name.boundsInRoot.top + (l.getLineTop(0).coerceAtLeast(0f) + l.getLineBottom(0).coerceAtMost(name.boundsInRoot.height)) / 2f
        val off = kotlin.math.abs(box.center.y - lineCentre) / density.density
        assertTrue(off <= 1f, "the box centre is $off dp from the first line's centre (box $box, line centre $lineCentre, name ${name.boundsInRoot} line ${l.getLineTop(0)}..${l.getLineBottom(0)} lines ${l.lineCount})")
    }

    @Test
    fun `the tick box is centred on the first line of the name at the default size`() = runDesktopComposeUiTest(393, 3000) {
        day()
        openSave()
        for (id in listOf(31L, 32L, 33L)) boxAgainstFirstLine(id)
    }

    @Test
    fun `the tick box is centred on the first line of the name at the largest accessibility size`() = runDesktopComposeUiTest(393, 9000) {
        day(PlatformA11y.Ax5)
        openSave()
        for (id in listOf(31L, 32L, 33L)) boxAgainstFirstLine(id)
    }

    @Test
    fun `a hairline stands between two tick rows`() = runDesktopComposeUiTest(393, 3000) {
        day()
        openSave()
        val first = tagged(SaveTags.row(31)).fetchSemanticsNode().boundsInRoot
        val second = tagged(SaveTags.row(32)).fetchSemanticsNode().boundsInRoot
        assertTrue(second.top - first.bottom >= 0.5f * density.density, "gap ${second.top - first.bottom}")
    }

    @Test
    fun `the inline save form has air above its name field`() = runDesktopComposeUiTest(393, 3000) {
        day()
        openSave()
        val form = tagged(SaveTags.FORM).fetchSemanticsNode().boundsInRoot
        val title = tagged(SaveTags.TITLE).fetchSemanticsNode().boundsInRoot
        assertTrue(title.top - form.top >= 16f * density.density - 1f, "form $form title $title")
        assertTrue(form.bottom - tagged(SaveTags.CANCEL).fetchSemanticsNode().boundsInRoot.bottom >= 8f * density.density - 1f, "air under the buttons")
    }

    @Test
    fun `a line under the rows starts at the form's edge like the Onderdelen head`() = runDesktopComposeUiTest(393, 3000) {
        day()
        openSave()
        val head = tagged(SaveTags.ITEMS).fetchSemanticsNode().boundsInRoot.left
        assertEquals(head, tagged(SaveTags.TOTAL).fetchSemanticsNode().boundsInRoot.left, 0.5f)
        assertEquals(head, tagged(SaveTags.LEFT_OUT).fetchSemanticsNode().boundsInRoot.left, 0.5f)
        assertEquals(tagged(SaveTags.FORM).fetchSemanticsNode().boundsInRoot.left, head, 0.5f)
    }

    // ---- S1: the name wraps at an accessibility size and a line break becomes a space ----

    @Test
    fun `a pasted line break in the save name becomes a space`() = runDesktopComposeUiTest(393, 3000) {
        day()
        openSave()
        onNode(hasSetTextAction() and (hasTestTag(SaveTags.NAME) or hasAnyAncestor(hasTestTag(SaveTags.NAME))), useUnmergedTree = true).performTextReplacement("Ontbijt\nmet fruit")
        waitForIdle()
        assertEquals("Ontbijt met fruit", host?.stores?.food?.meals?.saveForm?.value?.state?.value?.name)
    }

    @Test
    fun `a pasted line break in the change name becomes a space`() = runDesktopComposeUiTest(393, 3500) {
        openChange(1)
        onNode(hasSetTextAction() and (hasTestTag(MealChangeTags.NAME) or hasAnyAncestor(hasTestTag(MealChangeTags.NAME))), useUnmergedTree = true).performTextReplacement("Haver\nmout")
        waitForIdle()
        assertEquals("Haver mout", changeForm().state.value.name)
    }

    @Test
    fun `a long name wraps over lines in the change field at the largest accessibility size`() = runDesktopComposeUiTest(393, 9000) {
        openChange(4, a11y = PlatformA11y.Ax5)
        val node = onNode(hasSetTextAction() and (hasTestTag(MealChangeTags.NAME) or hasAnyAncestor(hasTestTag(MealChangeTags.NAME))), useUnmergedTree = true).fetchSemanticsNode()
        val l = layoutOf(node)
        assertEquals(long, changeForm().state.value.name)
        assertTrue(l.lineCount >= 2 && !l.didOverflowWidth, "lines ${l.lineCount}")
    }

    // ---- M2: one part per line at an accessibility size, one spoken node ----

    @Test
    fun `the save total is one part per line at the largest size and one spoken line`() = runDesktopComposeUiTest(393, 9000) {
        day(PlatformA11y.Ax5)
        openSave()
        val form = host?.stores?.food?.meals?.saveForm?.value ?: error("no form")
        val day = (host?.stores?.food?.day?.state?.value as dev.opencoach.mobile.state.LoadState.Data).value
        val rows = form.view(day).rows
        val parts = SavedMealText.saveTotalParts(rows, dev.opencoach.mobile.i18n.Lang.NL)
        val line = SavedMealText.saveTotalLine(rows, dev.opencoach.mobile.i18n.Lang.NL) ?: error("no line")
        val unmerged = tagged(SaveTags.TOTAL).fetchSemanticsNode()
        assertEquals(parts.size + 1, unmerged.children.size, "the head and one Text per part")
        val tops = unmerged.children.map { it.boundsInRoot.top }
        assertEquals(tops.sorted(), tops, "in order")
        assertTrue(tops.distinct().size == tops.size, "each on its own line: $tops")
        val shown = unmerged.children.drop(1).mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.joinToString("") }
        assertTrue(shown.any { it.endsWith("g") }, "$shown")
        val carbs = shown.first { it.startsWith("koolhydraten") }
        assertTrue(carbs.startsWith("koolhydraten "), "a part wraps between its words: $carbs")
        assertTrue(Regex("\\d${FoodText.NBSP}g$").containsMatchIn(carbs), "a number keeps its unit on the same line: $carbs")
        assertEquals(FoodText.plain(line), SemanticsNodeInteractionSpoken(tagged(SaveTags.TOTAL)).single())
        assertEquals(FixedMealItems.totalHead(dev.opencoach.mobile.i18n.Lang.NL), unmerged.children.first().config.getOrNull(SemanticsProperties.Text)?.joinToString(""))
    }

    @Test
    fun `the save total is one Text at the default size`() = runDesktopComposeUiTest(393, 3000) {
        day()
        openSave()
        assertTrue(tagged(SaveTags.TOTAL).fetchSemanticsNode().children.isEmpty())
    }

    @Test
    fun `the change page lines and total are one part per line at the largest size`() = runDesktopComposeUiTest(393, 12000) {
        openChange(1, a11y = PlatformA11y.Ax5)
        val view = changeForm().view()
        val total = tagged(MealChangeTags.TOTAL).fetchSemanticsNode()
        assertEquals(view.totalParts.size + 1, total.children.size)
        val line = tagged(MealChangeTags.line(101)).fetchSemanticsNode()
        assertEquals(view.rows.first { it.id == 101L }.parts.size, line.children.size)
        assertEquals(FoodText.plain(view.rows.first { it.id == 101L }.line), SemanticsNodeInteractionSpoken(tagged(MealChangeTags.line(101))).single())
    }

    @Test
    fun `the log step preview is one part per line at the largest size`() = runDesktopComposeUiTest(393, 9000) {
        panel(PlatformA11y.Ax5)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.row(1))
        tagged(MealTags.row(1)).performScrollTo().performClick()
        waitForTag(MealLogTags.PREVIEW)
        val form = (host?.stores?.foodAdd?.meals?.page?.value as MealPage.Detail).form
        val parts = form.view(host?.stores?.food?.meals?.state?.value ?: error("no list"), dev.opencoach.mobile.i18n.Lang.NL)?.previewParts.orEmpty()
        assertTrue(parts.size >= 2)
        assertEquals(parts.size, tagged(MealLogTags.PREVIEW).fetchSemanticsNode().children.size)
    }

    // ---- S6: the lines under the items stand at one left edge, below the field ----

    @Test
    fun `every line under an item has one left edge and the counted ones stand below their field`() = runDesktopComposeUiTest(393, 4000) {
        openChange(1)
        val lefts = listOf(101L, 102L, 103L).map { tagged(MealChangeTags.line(it)).fetchSemanticsNode().boundsInRoot.left }
        assertEquals(lefts[0], lefts[1], 0.5f)
        assertEquals(lefts[0], lefts[2], 0.5f)
        val size = tagged(MealChangeTags.size(102)).fetchSemanticsNode().boundsInRoot
        assertTrue(tagged(MealChangeTags.line(102)).fetchSemanticsNode().boundsInRoot.top >= size.bottom - 1f, "below the field")
    }

    // ---- S7 ----

    @Test
    fun `the log step item rows have air of eleven dp above their text`() = runDesktopComposeUiTest(393, 3000) {
        panel()
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.row(1))
        tagged(MealTags.row(1)).performScrollTo().performClick()
        waitForTag(MealLogTags.item(103))
        val row = tagged(MealLogTags.item(103)).fetchSemanticsNode()
        val child = row.children.minOf { it.boundsInRoot.top }
        assertTrue(child - row.boundsInRoot.top >= 11f * density.density - 1f, "row ${row.boundsInRoot} first child top $child")
    }

    // ---- S9 and N5 ----

    @Test
    fun `a cancelled delete question leaves the page out of confirming`() = runDesktopComposeUiTest(393, 3500) {
        val writes = mutableListOf<String>()
        openChange(1, writes)
        val form = changeForm()
        tagged(MealChangeTags.DELETE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Annuleren") and !hasTestTag(MealChangeTags.CANCEL)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Annuleren") and !hasTestTag(MealChangeTags.CANCEL))[0].performScrollTo().performClick()
        waitForIdle()
        assertTrue(!form.state.value.confirming, "nothing was asked of the form")
        assertTrue(writes.none { it.startsWith("DELETE") }, "$writes")
    }

    @Test
    fun `after a cancelled question Opslaan runs and the delete verb stays`() = runDesktopComposeUiTest(393, 3500) {
        val writes = mutableListOf<String>()
        val routes = MealsStage.routes().also { it["PUT /api/food/meals/1"] = "HANG" }
        openChange(1, writes, routes)
        val form = changeForm()
        tagged(MealChangeTags.DELETE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Annuleren") and !hasTestTag(MealChangeTags.CANCEL)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Annuleren") and !hasTestTag(MealChangeTags.CANCEL))[0].performScrollTo().performClick()
        form.setName("Havermout met banaan en meer")
        waitForIdle()
        tagged(MealChangeTags.SAVE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { form.state.value.busy }
        assertTrue(!form.state.value.confirming, "the spinner is in Opslaan")
        assertTrue(!gone(MealChangeTags.DELETE), "the verb stays while a write runs")
    }

    @Test
    fun `the delete verb stays while the delete runs`() = runDesktopComposeUiTest(393, 3500) {
        val routes = MealsStage.routes().also { it["DELETE /api/food/meals/1"] = "HANG" }
        openChange(1, routes = routes)
        val form = changeForm()
        tagged(MealChangeTags.DELETE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Verwijderen") and !hasTestTag(MealChangeTags.DELETE)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Verwijderen") and !hasTestTag(MealChangeTags.DELETE))[0].performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { form.state.value.busy && form.state.value.confirming }
        assertTrue(!gone(MealChangeTags.DELETE), "the verb is still there with the spinner beside it")
    }

    // ---- N1, N4 ----

    @Test
    fun `the door with a failed list has its tail under its label at the largest size`() = runDesktopComposeUiTest(393, 3000) {
        panel(PlatformA11y.Ax5, MealsStage.routes().also { it["/api/food/meals"] = """500 {"code":"INTERNAL"}""" })
        val door = tagged(MealTags.DOOR).fetchSemanticsNode()
        val kids = door.children
        val title = kids.first { it.config.getOrNull(SemanticsProperties.Text)?.joinToString("") == "Mijn maaltijden" }.boundsInRoot
        val tail = kids.first { (it.config.getOrNull(SemanticsProperties.Text)?.joinToString("") ?: "").contains("niet") }.boundsInRoot
        assertTrue(tail.top >= title.bottom - 1f, "tail $tail title $title")
        assertEquals(title.left, tail.left, 0.5f)
    }

    @Test
    fun `the back verb is spoken without the arrow`() = runDesktopComposeUiTest(393, 3000) {
        panel()
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.BACK)
        val spoken = SemanticsNodeInteractionSpoken(tagged(MealTags.BACK)).single()
        assertTrue(!spoken.contains("‹") && spoken.isNotBlank(), spoken)
    }

    // ---- W1 ----

    @Test
    fun `the line of a delete is gone from the root after Back from the list`() = runDesktopComposeUiTest(393, 3500) {
        openChange(1)
        tagged(MealChangeTags.DELETE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Verwijderen") and !hasTestTag(MealChangeTags.DELETE)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Verwijderen") and !hasTestTag(MealChangeTags.DELETE))[0].performScrollTo().performClick()
        waitForTag(MealTags.NOTICE)
        tagged(MealTags.BACK).performScrollTo().performClick()
        waitForTag(MealTags.DOOR)
        assertTrue(gone(MealTags.NOTICE), "the root shows no line of the list")
    }

    // ---- the Zoeken group above Eigen producten ----

    @Test
    fun `her meals stand above Eigen producten in Zoeken`() = runDesktopComposeUiTest(393, 3500) {
        val own = """{"products":[{"code":"own:3","name":"Havermout van de bakker","brand":null,"per100":{"kcal":240,"proteinG":9,"carbsG":42,"fatG":2},"unit":"g","source":"OWN","ownProductId":3}]}"""
        val routes = MealsStage.routes().also { it["/api/food/own-products"] = own }
        setContent {
            MealsStage.Stage(routes, mutableListOf()) { h ->
                host = h
                LaunchedEffect(h) {
                    h.stores.food.open(null)
                    h.stores.foodAdd.ensureOpen("2026-12-01")
                    h.stores.foodAdd.selectMethod(AddMethod.SEARCH)
                    h.stores.foodAdd.setQuery("havermout")
                }
                Page(maxWidth = 580.dp) { AddPanel(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), AddMode.DOCKED) }
            }
        }
        waitForTag(MealTags.GROUP)
        waitForTag(OwnTags.ROWS)
        val group = tagged(MealTags.GROUP).fetchSemanticsNode().boundsInRoot
        val ownRows = tagged(OwnTags.ROWS).fetchSemanticsNode().boundsInRoot
        assertTrue(group.bottom <= ownRows.top + 1f, "group $group above own $ownRows")
    }

    // ---- a 60 character name ----

    private fun ComposeUiTest.wrapsWhole(name: String) {
        val node = onAllNodes(hasText(name), useUnmergedTree = true).fetchSemanticsNodes().first()
        val l = layoutOf(node)
        assertTrue(l.lineCount >= 2 && !l.didOverflowHeight && !l.didOverflowWidth, "lines ${l.lineCount} overflow ${l.didOverflowWidth}/${l.didOverflowHeight}")
        assertTrue(node.boundsInRoot.right <= 393f * density.density + 1f, "inside the screen: ${node.boundsInRoot}")
    }

    @Test
    fun `a long meal name wraps in the list`() = runDesktopComposeUiTest(393, 4000) {
        panel()
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.row(4))
        wrapsWhole(long)
    }

    @Test
    fun `a long meal name wraps in the log step`() = runDesktopComposeUiTest(393, 4000) {
        panel()
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.row(4))
        tagged(MealTags.row(4)).performScrollTo().performClick()
        waitForTag(MealLogTags.STEP)
        val heading = onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading), useUnmergedTree = true).fetchSemanticsNodes()
            .first { it.config.getOrNull(SemanticsProperties.Text)?.joinToString("")?.startsWith("Pasta") == true }
        val l = layoutOf(heading)
        assertTrue(l.lineCount >= 2 && !l.didOverflowHeight && !l.didOverflowWidth, "lines ${l.lineCount}")
    }

    @Test
    fun `a long meal name is whole in the change field`() = runDesktopComposeUiTest(393, 4000) {
        openChange(4)
        assertEquals(long, changeForm().state.value.name)
        val node = onNode(hasSetTextAction() and (hasTestTag(MealChangeTags.NAME) or hasAnyAncestor(hasTestTag(MealChangeTags.NAME))), useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(long, node.config.getOrNull(SemanticsProperties.EditableText)?.text)
    }

    @Test
    fun `a long meal name wraps in the day page line`() = runDesktopComposeUiTest(393, 4000) {
        day()
        host?.stores?.food?.added(AddedLine(long, MealSlot.BREAKFAST, meal = true, date = "2026-12-01"))
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText(long, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val node = onAllNodes(hasText(long, substring = true), useUnmergedTree = true).fetchSemanticsNodes().first()
        val l = layoutOf(node)
        assertTrue(l.lineCount >= 2 && !l.didOverflowHeight && !l.didOverflowWidth, "lines ${l.lineCount}")
    }

    // ---- S4: one filled button on the iPad ----

    private fun ComposeUiTest.darkLeftOf(tag: String): Boolean {
        val b = tagged(tag).fetchSemanticsNode().boundsInRoot
        val px = onRoot().captureToImage().toPixelMap()
        val x = (b.left + 30f).toInt().coerceIn(0, px.width - 1)
        val y = b.center.y.toInt().coerceIn(0, px.height - 1)
        return px[x, y].luminance() < 0.3f
    }

    @Test
    fun `beside the open save form the panel's Toevoegen is an outline and only Opslaan is filled`() = runDesktopComposeUiTest(1100, 1400) {
        setContent { MealsStage.Stage(MealsStage.routes(), mutableListOf()) { h -> host = h; MealsStage.Day(h) } }
        waitForTag(SaveTags.verb(MealSlot.BREAKFAST))
        val add = host?.stores?.foodAdd ?: error("no add")
        add.ensureOpen("2026-12-01")
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.row(1))
        tagged(MealTags.row(1)).performClick()
        waitForTag(MealLogTags.ADD)
        tagged(SaveTags.verb(MealSlot.BREAKFAST)).performScrollTo().performClick()
        waitForTag(SaveTags.SAVE)
        waitForIdle()
        assertTrue(darkLeftOf(SaveTags.SAVE), "Opslaan is the one filled button")
        assertTrue(!darkLeftOf(MealLogTags.ADD), "Toevoegen beside it is an outline")
    }
}
