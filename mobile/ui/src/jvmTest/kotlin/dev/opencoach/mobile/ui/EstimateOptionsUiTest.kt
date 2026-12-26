package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AddStep
import dev.opencoach.mobile.state.EstimateConfirmForm
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.EstimateTags
import dev.opencoach.mobile.ui.screens.food.FoodAddRoute
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0029 P6 on the confirm step: the verb opens the products in the item, a tap chooses one and closes the list. What a pick keeps is [dev.opencoach.mobile.EstimateOptionsTest]. */
@OptIn(ExperimentalTestApi::class)
class EstimateOptionsUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")

    @Composable
    private fun Host(a11y: dev.opencoach.mobile.ui.theme.PlatformA11y? = null, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val routes = mapOf("POST /api/food/estimate" to File(fixtures, "adr29-estimate-options.json").readText())
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-16" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {}, null)) { content(host) }
        }
    }

    private fun ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun ComposeUiTest.spoken(tag: String) = node(tag).config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")
    private fun ComposeUiTest.tap(tag: String) { onNodeWithTag(tag, useUnmergedTree = true).performClick(); waitForIdle() }

    private fun ComposeUiTest.confirm(
        a11y: dev.opencoach.mobile.ui.theme.PlatformA11y? = null,
        probe: ((String, androidx.compose.ui.text.TextLayoutResult) -> Unit)? = null,
    ): EstimateConfirmForm {
        var host: AppHost? = null
        setContent {
            Host(a11y) { h ->
                host = h
                LaunchedEffect(h) { h.stores.food.open(null) }
                CompositionLocalProvider(dev.opencoach.mobile.ui.components.LocalTextLayoutProbe provides probe) {
                    FoodAddRoute(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), "2026-12-16", step = true)
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { host != null }
        val add = checkNotNull(host).stores.foodAdd
        add.setEstimateText("kipfilet van de jumbo en van de ah en een appel")
        add.submitEstimate()
        waitUntil(timeoutMillis = 10_000) { add.step.value is AddStep.Estimate }
        waitUntil(timeoutMillis = 10_000) { has(EstimateTags.choose(0)) }
        return (add.step.value as AddStep.Estimate).form
    }

    @Test
    fun `the verb opens the products with the current one selected and a tap chooses one and closes the list`() = runDesktopComposeUiTest(393, 3200) {
        val form = confirm()
        assertEquals("Ander product: Kipfilet Jumbo", spoken(EstimateTags.choose(0)))
        assertEquals("Kies product: AH kipfilet", spoken(EstimateTags.choose(1)))
        assertTrue(!has(EstimateTags.choose(2)) && !has(EstimateTags.productLine(2)), "an item without options has no verb and no line")
        assertNotNull(node(EstimateTags.choose(0)).config.getOrNull(SemanticsActions.Expand))

        tap(EstimateTags.choose(0))
        assertEquals(listOf(true, false, false, false), (0..3).map { node(EstimateTags.option(0, it)).config.getOrNull(SemanticsProperties.Selected) })
        assertEquals("Schatting van de coach, 113 kcal per 100 g", spoken(EstimateTags.option(0, 3)))
        (0..3).forEach { assertTrue(node(EstimateTags.option(0, it)).boundsInRoot.height >= 44f, "option $it is at least 44 high") }

        tap(EstimateTags.option(0, 1))
        assertTrue(!has(EstimateTags.option(0, 0)), "the list is closed")
        assertEquals("Ander product: Gerookte Kipfilet Jumbo", spoken(EstimateTags.choose(0)))
        assertEquals("2379216703493", form.drafts.value[0].current().product?.code)
        assertEquals(listOf(0, 1, 2), form.drafts.value.map { it.key }, "the item stays in its place")
    }

    @Test
    fun `at AX5 the check of the chosen product stands beside it at the end of its row, level with the first line of its name, not on a line above`() {
        for (w in listOf(320, 393)) runDesktopComposeUiTest(w, 6000) {
            val names = mutableMapOf<String, androidx.compose.ui.text.TextLayoutResult>()
            confirm(dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5) { n, l -> names[n] = l }
            tap(EstimateTags.choose(0))
            val row = node(EstimateTags.option(0, 0))
            val check = node(dev.opencoach.mobile.ui.screens.food.ESTIMATE_CHECK_TAG)
            val rowLeft = row.positionInRoot.x
            val rowRight = rowLeft + row.size.width
            assertTrue(check.positionInRoot.x + check.size.width <= rowRight + 1f && check.positionInRoot.x > rowLeft + row.size.width / 2f, "$w: the check is at the end of the row")
            // Level with the name's first line: inside the top part of the row, never a line of its own above the name (the row holds three or more lines of text).
            // Retro 028 / review nit 12: not "somewhere in the top third" but the middle of the check on the middle of the FIRST line of the name (the row holds
            // 6 dp of padding above the name), within 2.5 dp (a mark taller than its line cannot go above the top of its row).
            val name = names.getValue("estimate.option.name.0")
            val firstMid = row.positionInRoot.y + 6f * density.density + (name.getLineTop(0) + name.getLineBottom(0)) / 2f
            val checkMid = check.positionInRoot.y + check.size.height / 2f
            assertTrue(kotlin.math.abs(checkMid - firstMid) <= 2.5f * density.density, "$w: the check's middle ($checkMid) is on the first line's middle ($firstMid)")
            assertTrue(name.lineCount > 1, "$w: the name wraps at AX5 (${name.lineCount} lines), so 'first line' means something")
            assertTrue(check.size.height < row.size.height / 3f, "$w: the check is an icon of one line, not a line of its own")
        }
    }

    /**
     * Review 8: an option that is not chosen keeps the room of the check, so its name has the same room (and wraps the same) before and after a tap. The name's
     * own constraints are read through the layout probe, for the same option in both states, at the default size and at AX5.
     */
    @Test
    fun `an option keeps the room of the check whether it is chosen or not, its name has the same width in both states`() {
        for (w in listOf(320, 393)) for (a in listOf(null, dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5)) runDesktopComposeUiTest(w, 6000) {
            val seen = mutableMapOf<String, androidx.compose.ui.text.TextLayoutResult>()
            confirm(a) { name, l -> seen[name] = l }
            tap(EstimateTags.choose(0))
            val openFirst = (0..3).associateWith { seen.getValue("estimate.option.name.$it").layoutInput.constraints.maxWidth }
            tap(EstimateTags.option(0, 1))
            tap(EstimateTags.choose(0))
            val openAfter = (0..3).associateWith { seen.getValue("estimate.option.name.$it").layoutInput.constraints.maxWidth }
            // Option 0 was chosen and is not now; option 1 was not and is now: their names have the room they had.
            if (a != null) assertEquals(openFirst, openAfter, "$w $a: the name's room is the same chosen or not")
            else {
                // F8: at the default size the unchosen options have no spacer: they are as they were before round E, wider than the chosen one by its check.
                assertEquals(openFirst.getValue(1), openAfter.getValue(0), "$w: unchosen names are the same width")
                assertTrue(openFirst.getValue(1) > openFirst.getValue(0), "$w: the chosen name is narrower than an unchosen one (the check takes room)")
            }
        }
    }

    @Test
    fun `a tap on the current product only closes the list and the coach's estimate is an answer, not a doubt`() = runDesktopComposeUiTest(393, 3200) {
        val form = confirm()
        form.drafts.value[0].fields.name.value = "Kip"
        tap(EstimateTags.choose(0))
        tap(EstimateTags.option(0, 0))
        assertTrue(!has(EstimateTags.option(0, 0)))
        assertEquals("Kip", form.drafts.value[0].current().name, "typed values stay")

        tap(EstimateTags.choose(0))
        tap(EstimateTags.option(0, 3))
        assertEquals("Ander product: Jumbo kipfilet", spoken(EstimateTags.choose(0)))
        assertNull(form.drafts.value[0].current().product)
    }

    @Test
    fun `keeping the coach's estimate settles a doubt and the focus comes back to the verb`() = runDesktopComposeUiTest(393, 3200) {
        val form = confirm()
        val verb = EstimateTags.choose(1)
        assertEquals("Kies product: AH kipfilet" to "ingeklapt", spoken(verb) to node(verb).config.getOrNull(SemanticsProperties.StateDescription))
        tap(verb)
        assertEquals("uitgeklapt", node(verb).config.getOrNull(SemanticsProperties.StateDescription))
        tap(EstimateTags.option(1, 2))
        assertTrue(form.drafts.value[1].chosen.value && !has(EstimateTags.option(1, 0)))
        assertEquals("Ander product: AH kipfilet", spoken(verb))
        assertEquals(true, node(verb).config.getOrNull(SemanticsProperties.Focused))
        assertEquals(false, form.drafts.value[0].chosen.value, "only this item is answered")
    }

    @Test
    fun `the list stands right under the product line and above the fields of Aanpassen`() = runDesktopComposeUiTest(393, 4200) {
        val form = confirm()
        form.drafts.value[1].editing.value = true
        form.drafts.value[1].choosing.value = true
        waitForIdle()
        val verb = node(EstimateTags.choose(1)).boundsInRoot
        val first = node(EstimateTags.option(1, 0)).boundsInRoot
        val last = node(EstimateTags.option(1, 2)).boundsInRoot
        val source = onNodeWithText("Productgegevens", substring = true, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val field = onNode(hasSetTextAction() and hasText("AH kipfilet"), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(first.left >= node(EstimateTags.productLine(1)).boundsInRoot.left + 16f, "the list is indented")
        assertEquals(listOf(verb.top, first.top, last.top, source.top, field.top).sorted(), listOf(verb.top, first.top, last.top, source.top, field.top))
    }

    @Test
    fun `the products can be chosen while Aanpassen is open`() = runDesktopComposeUiTest(393, 4200) {
        val form = confirm()
        form.drafts.value[1].editing.value = true
        waitForIdle()
        tap(EstimateTags.choose(1))
        tap(EstimateTags.option(1, 0))
        assertEquals("AH bio Kipfilet", form.drafts.value[1].fields.name.value)
        assertTrue(form.drafts.value[1].editing.value)
    }
}
