package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AddStep
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.FOOD_UNDO
import dev.opencoach.mobile.ui.screens.food.FoodAddRoute
import dev.opencoach.mobile.ui.screens.food.FoodDayScreen
import dev.opencoach.mobile.ui.screens.food.FoodNav
import dev.opencoach.mobile.ui.screens.food.RECENT_SLOT_MENU
import dev.opencoach.mobile.ui.screens.food.copyEatTag
import dev.opencoach.mobile.ui.screens.food.copyRowTag
import dev.opencoach.mobile.ui.screens.food.recentAddTag
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** D75: the "Gisteren ... Ook vandaag" row, its undo, the stacked AX layout, and the "+" of "Eerder toegevoegd". Synthetic fixtures of :shared. */
@OptIn(ExperimentalTestApi::class)
class FoodSameUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String) = File(fixtures, "$name.json").readText()

    private fun routes() = mutableMapOf(
        "/api/food" to fx("food-empty"),
        "/api/food?date=2026-11-30" to fx("food-same-yesterday"),
        "POST /api/food/days/2026-12-01/copy" to "201 " + fx("food-copy"),
        "DELETE /api/food/entries/902" to "204 ",
        "DELETE /api/food/entries/903" to "204 ",
        "POST /api/food/entries" to """201 {"id":99,"slot":"BREAKFAST","source":"QUICK","name":"x","amount":1,"unit":"serving","kcal":1}""",
        "DELETE /api/food/entries/99" to "204 ",
    )

    /** A day without an unlogged planned meal and the coach off (ADR 0022 F31.2): the add flow opens on Zoeken, where "Eerder toegevoegd" is. */
    private fun noPlan() = routes().also {
        it["/api/food"] = fx("food-over")
        it["/api/coach/profile"] = fx("plan-profile").replace("\"enabled\": true", "\"enabled\": false")
    }

    @Composable
    private fun Native(routes: Map<String, String>, writes: MutableList<String>, a11y: PlatformA11y? = null, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 7 * 60 + 40 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(host) }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.day(routes: Map<String, String>, writes: MutableList<String>, a11y: PlatformA11y? = null) {
        setContent {
            Native(routes, writes, a11y) { h -> FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null) }
        }
    }

    private fun plain(s: String) = s.replace(dev.opencoach.mobile.text.FoodText.NBSP.toString(), " ")

    private fun androidx.compose.ui.test.ComposeUiTest.shows(matcher: androidx.compose.ui.test.SemanticsMatcher) = onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun androidx.compose.ui.test.ComposeUiTest.waitForTag(tag: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `an empty breakfast shows the row with the label the names the kcal and the capsule`() = runDesktopComposeUiTest(393, 1400) {
        day(routes(), mutableListOf())
        waitForTag(copyEatTag(MealSlot.BREAKFAST))
        val spoken = onAllNodes(hasContentDescription("Gisteren: Griekse yoghurt 10% en Granola", substring = true), useUnmergedTree = true).fetchSemanticsNodes().single()
        assertEquals(listOf("Gisteren: Griekse yoghurt 10% en Granola, 320 kcal"), spoken.config.getOrNull(SemanticsProperties.ContentDescription)?.map(::plain))
        val capsule = onNodeWithTag(copyEatTag(MealSlot.BREAKFAST), useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(listOf("Ook vandaag: ontbijt zoals gisteren"), capsule.config.getOrNull(SemanticsProperties.ContentDescription))
        // Lunch has not started at 07:40 and dinner has a planned meal: the one row is breakfast.
        assertEquals(1, onAllNodes(hasTestTag(copyEatTag(MealSlot.BREAKFAST)) or hasTestTag(copyEatTag(MealSlot.LUNCH)) or hasTestTag(copyEatTag(MealSlot.DINNER)) or hasTestTag(copyEatTag(MealSlot.SNACK)), useUnmergedTree = true).fetchSemanticsNodes().size)
        // The capsule sits at the trailing edge, beside the text.
        val row = onNodeWithTag(copyRowTag(MealSlot.BREAKFAST), useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(capsule.boundsInRoot.center.y < row.boundsInRoot.bottom && capsule.boundsInRoot.left > row.boundsInRoot.width / 2, "beside the text: ${capsule.boundsInRoot} in ${row.boundsInRoot}")
    }

    @Test
    fun `one tap copies and shows the result line with the undo and the undo deletes every copied entry`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        val routes = routes()
        day(routes, writes)
        waitForTag(copyEatTag(MealSlot.BREAKFAST))
        // After the copy the day holds the copied entries.
        routes["/api/food"] = fx("food-same-after")
        onNodeWithTag(copyEatTag(MealSlot.BREAKFAST), useUnmergedTree = true).performScrollTo().performClick()
        waitForTag(FOOD_UNDO)
        assertTrue(writes.any { it.startsWith("POST /api/food/days/2026-12-01/copy") && it.contains("\"from\":\"2026-11-30\"") && it.contains("\"slot\":\"BREAKFAST\"") }, "$writes")
        assertTrue(shows(hasText("Griekse yoghurt 10% en Granola toegevoegd bij ontbijt.")), "the result line")
        val undo = onNodeWithTag(FOOD_UNDO, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(listOf("Ongedaan maken: Griekse yoghurt 10% en Granola"), undo.config.getOrNull(SemanticsProperties.ContentDescription))
        // No copy row once the slot holds entries.
        assertTrue(onAllNodesWithTag(copyEatTag(MealSlot.BREAKFAST), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        routes["/api/food"] = fx("food-empty")
        onNodeWithTag(FOOD_UNDO, useUnmergedTree = true).performScrollTo().performClick()
        waitForTag(copyEatTag(MealSlot.BREAKFAST))
        assertTrue(writes.any { it.startsWith("DELETE /api/food/entries/902") } && writes.any { it.startsWith("DELETE /api/food/entries/903") }, "$writes")
        assertTrue(shows(hasText("Griekse yoghurt 10% en Granola verwijderd.")), "food.deleted names the same items")
        assertTrue(onAllNodesWithTag(FOOD_UNDO, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no undo after the undo")
    }

    @Test
    fun `a copy that went stale says so under the slot`() = runDesktopComposeUiTest(393, 1400) {
        val routes = routes()
        routes["POST /api/food/days/2026-12-01/copy"] = """409 {"code":"COPY_STALE"}"""
        day(routes, mutableListOf())
        waitForTag(copyEatTag(MealSlot.BREAKFAST))
        onNodeWithTag(copyEatTag(MealSlot.BREAKFAST), useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Dit is intussen veranderd; er is niets gekopieerd.")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `at an accessibility size the capsule stacks under the text and the names keep the width`() = runDesktopComposeUiTest(393, 4200) {
        day(routes(), mutableListOf(), PlatformA11y.Ax5)
        waitForTag(copyEatTag(MealSlot.BREAKFAST))
        val capsule = onNodeWithTag(copyEatTag(MealSlot.BREAKFAST), useUnmergedTree = true).fetchSemanticsNode()
        val text = onAllNodes(hasContentDescription("Gisteren: Griekse yoghurt 10% en Granola", substring = true), useUnmergedTree = true).fetchSemanticsNodes().single()
        assertTrue(capsule.boundsInRoot.top >= text.boundsInRoot.bottom - 1f, "the capsule is under the text: ${capsule.boundsInRoot} vs ${text.boundsInRoot}")
        assertTrue(text.boundsInRoot.width > 200f * density.density, "the text column takes the width: ${text.boundsInRoot.width / density.density} dp")
        assertTrue(capsule.boundsInRoot.left <= text.boundsInRoot.left + 4f * density.density, "left aligned: ${capsule.boundsInRoot} vs ${text.boundsInRoot}")
    }

    // ---- "Eerder toegevoegd" ----

    private fun androidx.compose.ui.test.ComposeUiTest.pane(routes: Map<String, String>, writes: MutableList<String>, date: String, hostOut: (AppHost) -> Unit = {}) {
        setContent {
            Native(routes, writes) { h ->
                hostOut(h)
                androidx.compose.runtime.LaunchedEffect(h) { h.stores.food.open(date.takeIf { it != "2026-12-01" }) }
                FoodAddRoute(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), date, step = false)
            }
        }
    }

    @Test
    fun `a recent row has a round plus that adds with the last amount and offers the undo`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        pane(noPlan(), writes, "2026-12-01")
        waitForTag(recentAddTag(0))
        val plus = onNodeWithTag(recentAddTag(0), useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(listOf("Havermout toevoegen, 60 g"), plus.config.getOrNull(SemanticsProperties.ContentDescription)?.map(::plain))
        assertTrue(plus.size.width / density.density in 43.5f..44.5f && plus.size.height / density.density in 43.5f..44.5f, "44 pt: ${plus.size}")
        // The picker above the list shows the clock's meal.
        val menu = onNodeWithTag(RECENT_SLOT_MENU, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(listOf("Maaltijd: Ontbijt"), menu.config.getOrNull(SemanticsProperties.ContentDescription))
        onNodeWithTag(recentAddTag(0), useUnmergedTree = true).performClick()
        waitForTag(FOOD_UNDO)
        assertTrue(writes.any { it.startsWith("POST /api/food/entries") && it.contains("\"productCode\":\"8710400000011\"") && it.contains("\"slot\":\"BREAKFAST\"") && it.contains("\"amount\":60.0") }, "$writes")
        // Drawn "✓ Havermout toegevoegd bij ontbijt."; the live region says the words without the mark (#293).
        assertTrue(shows(hasText("Havermout toegevoegd bij ontbijt.")), "the pane result line")
        assertTrue(!shows(hasText("✓ Havermout toegevoegd bij ontbijt.")), "no mark is spoken")
        // The list did not move: the same item is still the first row.
        assertEquals(listOf("Havermout toevoegen, 60 g"), onNodeWithTag(recentAddTag(0), useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.map(::plain))
        onNodeWithTag(FOOD_UNDO, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(FOOD_UNDO, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        assertTrue(writes.any { it.startsWith("DELETE /api/food/entries/99") }, "$writes")
    }

    /** The server positions of the recent rows (their plus tags) in drawn order, top to bottom, with each plus's top edge. */
    private fun androidx.compose.ui.test.ComposeUiTest.drawn(): List<Pair<Int, Float>> =
        (0..5).mapNotNull { i ->
            onAllNodesWithTag(recentAddTag(i), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.let { i to it.boundsInRoot.top }
        }.sortedBy { it.second }

    private fun androidx.compose.ui.test.ComposeUiTest.allNodes(): List<androidx.compose.ui.semantics.SemanticsNode> =
        onAllNodes(androidx.compose.ui.test.isRoot(), useUnmergedTree = true).fetchSemanticsNodes().flatMap { root ->
            fun walk(n: androidx.compose.ui.semantics.SemanticsNode): List<androidx.compose.ui.semantics.SemanticsNode> = listOf(n) + n.children.flatMap(::walk)
            walk(root)
        }

    @Test
    fun `with no item logged at the picked meal the label Andere maaltijden leads the list and picking one that has items drops it`() = runDesktopComposeUiTest(393, 2200) {
        var host: AppHost? = null
        // Every Avondeten dropped from the meals: group A of Avondeten is empty.
        val r = noPlan().also { it["/api/food/recent"] = fx("food-recent").replace("\"DINNER\"", "\"SNACK\"") }
        pane(r, mutableListOf(), "2026-12-01") { host = it }
        waitForTag(recentAddTag(0))
        runOnIdle { host?.stores?.foodAdd?.pickRecentSlot(MealSlot.DINNER) }
        waitForIdle()
        val label = allNodes().filter { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Andere maaltijden" } == true }
        assertEquals(1, label.size)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), drawn().map { it.first })
        assertTrue(label.single().boundsInRoot.bottom <= drawn().first().second, "the label leads the list")
        runOnIdle { host?.stores?.foodAdd?.pickRecentSlot(MealSlot.BREAKFAST) }
        waitForIdle()
        // Ontbijt has items, so the label sits between its group and the rest (still one).
        assertEquals(1, allNodes().count { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Andere maaltijden" } == true })
    }

    @Test
    fun `an answer without meals shows no label even with a meal picked`() = runDesktopComposeUiTest(393, 2200) {
        val none = fx("food-recent").replace(Regex("\"slots\": \\[[^]]*\\]"), "\"slots\": []")
        val r = noPlan().also { it["/api/food/recent"] = none }
        pane(r, mutableListOf(), "2026-12-01")
        waitForTag(recentAddTag(0))
        assertEquals(0, allNodes().count { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Andere maaltijden" } == true })
        assertEquals(listOf(0, 1, 2, 3, 4, 5), drawn().map { it.first })
    }

    @Test
    fun `picking Avondeten re-sorts the rows at once and the label sits between the groups unfocusable`() = runDesktopComposeUiTest(393, 2200) {
        var host: AppHost? = null
        val writes = mutableListOf<String>()
        pane(noPlan(), writes, "2026-12-01") { host = it }
        waitForTag(recentAddTag(0))
        assertEquals(listOf(0, 1, 2, 3, 4, 5).sorted(), drawn().map { it.first }.sorted())
        // Ontbijt (the clock's meal): Havermout, melk, yoghurt, then the break, then brood, pannenkoek, koffie.
        assertEquals(listOf(0, 1, 3, 2, 4, 5), drawn().map { it.first })
        runOnIdle { host?.stores?.foodAdd?.pickRecentSlot(MealSlot.DINNER) }
        waitForIdle()
        val order = drawn()
        // Avondeten: melk (1), pannenkoek (4), the break, Havermout (0), brood (2), yoghurt (3), koffie (5); tags follow the items.
        assertEquals(listOf(1, 4, 0, 2, 3, 5), order.map { it.first })
        assertEquals(listOf("Halfvolle melk toevoegen, 200 ml"), onNodeWithTag(recentAddTag(1), useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.map(::plain))
        // Between pannenkoek and Havermout stands exactly one node: the plain label "Andere maaltijden" (no second line, nothing focusable).
        val between = allNodes().filter { it.boundsInRoot.top > order[1].second + 44 * density.density && it.boundsInRoot.bottom < order[2].second }
        val labels = between.filter { it.config.getOrNull(SemanticsProperties.Text) != null || it.config.getOrNull(SemanticsProperties.ContentDescription) != null }
        assertEquals(listOf("Andere maaltijden"), labels.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }, "$between")
        assertTrue(labels.all { it.config.getOrNull(SemanticsProperties.Focused) == null && it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick) == null }, "the label is not focusable")
        // A plus after the re-sort still adds to the picked meal.
        onNodeWithTag(recentAddTag(1), useUnmergedTree = true).performClick()
        waitForTag(FOOD_UNDO)
        assertTrue(writes.any { it.startsWith("POST /api/food/entries") && it.contains("\"productCode\":\"8710400000028\"") && it.contains("\"slot\":\"DINNER\"") }, "$writes")
        assertEquals(listOf(1, 4, 0, 2, 3, 5), drawn().map { it.first })
    }

    @Test
    fun `another day with no meal picked shows the server order`() = runDesktopComposeUiTest(393, 2200) {
        pane(noPlan(), mutableListOf(), "2026-11-30")
        waitForTag(recentAddTag(0))
        assertEquals(listOf(0, 1, 2, 3, 4, 5), drawn().map { it.first })
        val gaps = drawn().zipWithNext { a, b -> b.second - a.second }
        assertTrue(gaps.max() - gaps.min() < 40 * density.density, "no wide step: $gaps")
    }

    @Test
    fun `the row body still opens the amount step`()= runDesktopComposeUiTest(393, 1800) {
        var host: AppHost? = null
        pane(noPlan(), mutableListOf(), "2026-12-01") { host = it }
        waitForTag(recentAddTag(0))
        onAllNodes(hasContentDescription("Havermout, Huismerk", substring = true)).onFirst().performClick()
        waitUntil(timeoutMillis = 5_000) { host?.stores?.foodAdd?.step?.value is AddStep.Amount }
    }

    @Test
    fun `without a picked meal on another day the plus says the meal is missing and posts nothing`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        pane(noPlan(), writes, "2026-11-30")
        waitForTag(recentAddTag(0))
        val menu = onNodeWithTag(RECENT_SLOT_MENU, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(listOf("Maaltijd: Kies"), menu.config.getOrNull(SemanticsProperties.ContentDescription))
        onNodeWithTag(recentAddTag(0), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Kies bij welke maaltijd dit hoort.")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(writes.none { it.startsWith("POST /api/food/entries") }, "$writes")
    }

    // ---- N16: the focus moves (D75 section 3) through Compose focus, not only the store ----

    /** Whether the merged node with [tag] holds the focus. */
    private fun androidx.compose.ui.test.ComposeUiTest.focused(tag: String) =
        onAllNodes(hasTestTag(tag) and isFocused()).fetchSemanticsNodes().isNotEmpty() ||
            onAllNodes(hasTestTag(tag) and hasAnyDescendant(isFocused())).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `after the undo of a copy the focus is on that slot's Ook vandaag`() = runDesktopComposeUiTest(393, 1400) {
        val routes = routes()
        day(routes, mutableListOf())
        waitForTag(copyEatTag(MealSlot.BREAKFAST))
        routes["/api/food"] = fx("food-same-after")
        onNodeWithTag(copyEatTag(MealSlot.BREAKFAST), useUnmergedTree = true).performScrollTo().performClick()
        waitForTag(FOOD_UNDO)
        waitForIdle()
        assertTrue(onAllNodesWithTag(copyEatTag(MealSlot.BREAKFAST), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no capsule while the slot holds the copy")
        routes["/api/food"] = fx("food-empty")
        onNodeWithTag(FOOD_UNDO, useUnmergedTree = true).performScrollTo().performClick()
        waitForTag(copyEatTag(MealSlot.BREAKFAST))
        waitUntil(timeoutMillis = 5_000) { focused(copyEatTag(MealSlot.BREAKFAST)) }
    }

    @Test
    fun `a plus without a meal puts the focus on the meal menu every time`() = runDesktopComposeUiTest(393, 1800) {
        var focus: androidx.compose.ui.focus.FocusManager? = null
        setContent {
            Native(noPlan(), mutableListOf()) { h ->
                focus = androidx.compose.ui.platform.LocalFocusManager.current
                androidx.compose.runtime.LaunchedEffect(h) { h.stores.food.open("2026-11-30") }
                FoodAddRoute(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), "2026-11-30", step = false)
            }
        }
        waitForTag(recentAddTag(0))
        assertTrue(!focused(RECENT_SLOT_MENU), "nothing has the focus before the tap")
        onNodeWithTag(recentAddTag(0), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { focused(RECENT_SLOT_MENU) }
        // A second "+" while the line already shows moves the focus there again.
        runOnIdle { focus?.clearFocus(force = true) }
        waitUntil(timeoutMillis = 5_000) { !focused(RECENT_SLOT_MENU) }
        onNodeWithTag(recentAddTag(0), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { focused(RECENT_SLOT_MENU) }
    }
}
