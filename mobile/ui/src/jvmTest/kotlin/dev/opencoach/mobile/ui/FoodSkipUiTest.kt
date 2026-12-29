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
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.food.AddHooks
import dev.opencoach.mobile.ui.screens.food.FoodAddRoute
import dev.opencoach.mobile.ui.screens.food.FoodDayScreen
import dev.opencoach.mobile.ui.screens.food.FoodNav
import dev.opencoach.mobile.ui.screens.food.copyEatTag
import dev.opencoach.mobile.ui.screens.food.plannedEatTag
import dev.opencoach.mobile.ui.screens.food.plannedRowTag
import dev.opencoach.mobile.ui.screens.food.plannedSkipTag
import dev.opencoach.mobile.ui.screens.food.plannedSkippedTextTag
import dev.opencoach.mobile.ui.screens.food.plannedSwipeTag
import dev.opencoach.mobile.ui.screens.food.plannedUnskipTag
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0022 F35.5: "Niet gegeten" (link and swipe) and "Terugzetten" on the Eten day page; never in the add flow's Gepland pane. Synthetic fixtures of :shared. */
@OptIn(ExperimentalTestApi::class)
class FoodSkipUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String) = File(fixtures, "$name.json").readText()

    private val skipPath = "PUT /api/food/days/2026-12-01/skips"
    private val open = "p:41"
    private val skipped = "p:40"

    private fun routes() = mutableMapOf(
        "/api/food" to fx("food-planned-skipped"),
        "/api/food?date=2026-11-30" to fx("food-same-yesterday"),
        skipPath to "204 ",
    )

    /** The fixture day after the answer of a skip of [id] or a put-back. */
    private fun dayWith(id: Int, skipped: Boolean) = fx("food-planned-skipped").let {
        val from = "\"plannedMealId\": $id, \"slot\""
        // Flip the flag on the line of that meal (the line ends "skipped": <flag> }).
        it.lines().joinToString("\n") { l -> if (l.contains(from)) l.replace("\"skipped\": ${!skipped}", "\"skipped\": $skipped") else l }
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

    private fun androidx.compose.ui.test.ComposeUiTest.pane(routes: Map<String, String>, writes: MutableList<String>) {
        setContent {
            Native(routes, writes) { h ->
                androidx.compose.runtime.LaunchedEffect(h) { h.stores.food.open(null) }
                FoodAddRoute(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), "2026-12-01", step = false)
            }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun androidx.compose.ui.test.ComposeUiTest.waitForTag(tag: String) = waitUntil(timeoutMillis = 10_000) { has(tag) }
    private fun androidx.compose.ui.test.ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun spoken(n: androidx.compose.ui.semantics.SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")?.replace(dev.opencoach.mobile.text.FoodText.NBSP.toString(), " ")

    private fun androidx.compose.ui.test.ComposeUiTest.focused(tag: String) =
        onAllNodes(hasTestTag(tag) and isFocused()).fetchSemanticsNodes().isNotEmpty() ||
            onAllNodes(hasTestTag(tag) and hasAnyDescendant(isFocused())).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a skipped meal shows Niet gegeten with Terugzetten and no Gegeten`() = runDesktopComposeUiTest(393, 1600) {
        day(routes(), mutableListOf())
        waitForTag(plannedUnskipTag(skipped))
        assertEquals("Niet gegeten: Havermout met bessen", spoken(node(plannedSkippedTextTag(skipped))))
        assertEquals("Terugzetten: Havermout met bessen", spoken(node(plannedUnskipTag(skipped))))
        assertTrue(!has(plannedEatTag(skipped)), "no Gegeten on the skipped line")
        assertTrue(!has(plannedSkipTag(skipped)), "no Niet gegeten link on the skipped line")
        // The pending meal keeps Gegeten and gets the link, spoken like Gegeten's.
        assertEquals("Gegeten: Pompoensoep", spoken(node(plannedEatTag(open))))
        assertEquals("Niet gegeten: Pompoensoep", spoken(node(plannedSkipTag(open))))
        assertTrue(!has(plannedUnskipTag(open)))
        // A skipped fixed meal reads the same.
        assertTrue(has(plannedUnskipTag("f:6f1c2d3e-0000-4000-8000-000000000002")))
    }

    @Test
    fun `the Niet gegeten link sits on its own line under line two and the capsule stays at the trailing edge`() = runDesktopComposeUiTest(393, 1600) {
        day(routes(), mutableListOf())
        waitForTag(plannedSkipTag(open))
        val link = node(plannedSkipTag(open)).boundsInRoot
        val capsule = node(plannedEatTag(open)).boundsInRoot
        val row = node(plannedRowTag(open)).boundsInRoot
        val text = onAllNodes(hasContentDescription("Gepland: Pompoensoep", substring = true), useUnmergedTree = true).fetchSemanticsNodes().single().boundsInRoot
        assertTrue(link.top >= text.bottom - 1f, "the link is under line two: $link vs $text")
        assertTrue(link.height >= 44f * density.density - 1f, "44 pt: $link")
        assertTrue(link.left <= text.left + 4f * density.density, "left aligned: $link vs $text")
        assertTrue(capsule.left > row.width / 2 && capsule.right > row.right - 24f * density.density, "the capsule stays at the trailing edge: $capsule in $row")
    }

    @Test
    fun `the Terugzetten link sits at the trailing edge and vertically centred`() = runDesktopComposeUiTest(393, 1600) {
        day(routes(), mutableListOf())
        waitForTag(plannedUnskipTag(skipped))
        val link = node(plannedUnskipTag(skipped)).boundsInRoot
        val text = node(plannedSkippedTextTag(skipped)).boundsInRoot
        assertTrue(link.left >= text.right - 1f && link.right > 360f * density.density - 24f * density.density, "at the trailing edge: $link vs $text")
        assertTrue(kotlin.math.abs(link.center.y - text.center.y) < 8f * density.density || link.height > text.height, "vertically centred: $link vs $text")
        assertTrue(link.height >= 44f * density.density - 1f, "44 pt: $link")
    }

    @Test
    fun `at an accessibility size the Terugzetten link goes under the text and the link goes under line two`() = runDesktopComposeUiTest(393, 6000) {
        day(routes(), mutableListOf(), PlatformA11y.Ax5)
        waitForTag(plannedUnskipTag(skipped))
        val link = node(plannedUnskipTag(skipped)).boundsInRoot
        val text = node(plannedSkippedTextTag(skipped)).boundsInRoot
        assertTrue(link.top >= text.bottom - 1f, "under the text: $link vs $text")
        assertTrue(link.left <= text.left + 4f * density.density, "left aligned: $link vs $text")
        val skip = node(plannedSkipTag(open)).boundsInRoot
        val eatText = onAllNodes(hasContentDescription("Gepland: Pompoensoep", substring = true), useUnmergedTree = true).fetchSemanticsNodes().single().boundsInRoot
        assertTrue(skip.top >= eatText.bottom - 1f, "the link is under line two: $skip vs $eatText")
    }

    @Test
    fun `the Niet gegeten link is not in the add flow's Gepland pane and a skipped meal is a normal row there`() = runDesktopComposeUiTest(393, 1600) {
        pane(routes(), mutableListOf())
        waitForTag(plannedEatTag(open))
        assertTrue(!has(plannedSkipTag(open)) && !has(plannedSkipTag(skipped)), "no link in the pane")
        assertTrue(!has(plannedUnskipTag(skipped)), "no Terugzetten in the pane")
        assertTrue(has(plannedEatTag(skipped)), "a skipped meal can still be logged from the pane")
        assertTrue(!has(plannedSwipeTag(open)), "no swipe in the pane")
    }

    @Test
    fun `tapping Niet gegeten sends the PUT then shows the skipped line with focus on Terugzetten`() = runDesktopComposeUiTest(393, 1600) {
        val writes = mutableListOf<String>()
        val routes = routes()
        day(routes, writes)
        waitForTag(plannedSkipTag(open))
        routes["/api/food"] = dayWith(41, skipped = true)
        onNodeWithTag(plannedSkipTag(open), useUnmergedTree = true).performScrollTo().performClick()
        waitForTag(plannedUnskipTag(open))
        assertTrue(writes.any { it.startsWith("PUT /api/food/days/2026-12-01/skips") && it.contains("\"plannedMealId\":41") && it.contains("\"skipped\":true") }, "$writes")
        waitUntil(timeoutMillis = 5_000) { focused(plannedUnskipTag(open)) }
        assertTrue(!has(plannedEatTag(open)))
    }

    @Test
    fun `Terugzetten sends false and puts the planned row back with focus on Gegeten`() = runDesktopComposeUiTest(393, 1600) {
        val writes = mutableListOf<String>()
        val routes = routes()
        day(routes, writes)
        waitForTag(plannedUnskipTag(skipped))
        routes["/api/food"] = dayWith(40, skipped = false)
        onNodeWithTag(plannedUnskipTag(skipped), useUnmergedTree = true).performScrollTo().performClick()
        waitForTag(plannedEatTag(skipped))
        assertTrue(writes.any { it.startsWith("PUT /api/food/days/2026-12-01/skips") && it.contains("\"plannedMealId\":40") && it.contains("\"skipped\":false") }, "$writes")
        waitUntil(timeoutMillis = 5_000) { focused(plannedEatTag(skipped)) }
        assertTrue(!has(plannedUnskipTag(skipped)))
    }

    @Test
    fun `a swipe end-to-start skips the meal and the row snaps back`() = runDesktopComposeUiTest(393, 1600) {
        val writes = mutableListOf<String>()
        val routes = routes()
        day(routes, writes)
        waitForTag(plannedSwipeTag(open))
        onNodeWithTag(plannedSwipeTag(open), useUnmergedTree = true).performScrollTo().performTouchInput { swipeLeft() }
        waitUntil(timeoutMillis = 10_000) { writes.any { it.startsWith("PUT /api/food/days/2026-12-01/skips") } }
        assertTrue(writes.any { it.contains("\"plannedMealId\":41") && it.contains("\"skipped\":true") }, "$writes")
        // The answer does not change the day here: the row is back in place (never left dragged open).
        waitForTag(plannedEatTag(open))
        waitUntil(timeoutMillis = 5_000) { node(plannedRowTag(open)).boundsInRoot.left >= 0f }
    }

    @Test
    fun `a swipe from the leading edge does nothing`() = runDesktopComposeUiTest(393, 1600) {
        val writes = mutableListOf<String>()
        day(routes(), writes)
        waitForTag(plannedSwipeTag(open))
        onNodeWithTag(plannedSwipeTag(open), useUnmergedTree = true).performScrollTo().performTouchInput { swipeRight() }
        waitForIdle()
        assertTrue(writes.none { it.startsWith("PUT /api/food/days/2026-12-01/skips") }, "$writes")
    }

    @Test
    fun `a failed skip keeps the row and shows Niet opgeslagen with Opnieuw that repeats the skip`() = runDesktopComposeUiTest(393, 1600) {
        val writes = mutableListOf<String>()
        val routes = routes()
        routes[skipPath] = """500 {"code":"INTERNAL"}"""
        day(routes, writes)
        waitForTag(plannedSkipTag(open))
        onNodeWithTag(plannedSkipTag(open), useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(androidx.compose.ui.test.hasText("Opnieuw")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has(plannedEatTag(open)) && has(plannedSkipTag(open)), "the row stays")
        routes[skipPath] = "204 "
        onNodeWithText("Opnieuw").performClick()
        waitUntil(timeoutMillis = 10_000) { writes.count { it.startsWith("PUT /api/food/days/2026-12-01/skips") } == 2 }
        assertTrue(writes.none { it.startsWith("POST /api/food/entries") }, "the retry is the skip, not Gegeten: $writes")
    }

    @Test
    fun `a 404 MEAL_NOT_FOUND shows no failed line and focus goes to the slot heading`() = runDesktopComposeUiTest(393, 1600) {
        val routes = routes()
        routes[skipPath] = """404 {"code":"MEAL_NOT_FOUND"}"""
        day(routes, mutableListOf())
        waitForTag(plannedSkipTag(open))
        onNodeWithTag(plannedSkipTag(open), useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("Lunch") and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(androidx.compose.ui.test.hasText("Opnieuw")).fetchSemanticsNodes().isEmpty(), "no failed line")
    }

    /** #129: a slot heading is no Tab stop: it can take the focus only while a planned focus asks for it. */
    @Test
    fun `a slot heading takes no focus of its own`() = runDesktopComposeUiTest(393, 1600) {
        day(routes(), mutableListOf())
        waitForTag(plannedSkipTag(open))
        val headings = onAllNodes(hasContentDescription("Lunch")).fetchSemanticsNodes()
        assertTrue(headings.isNotEmpty(), "the Lunch heading is there")
        assertTrue(headings.none { androidx.compose.ui.semantics.SemanticsActions.RequestFocus in it.config }, "not focusable without being asked")
    }

    @Test
    fun `a slot that has only a skipped meal offers the copy row under it`() = runDesktopComposeUiTest(393, 1600) {
        day(routes(), mutableListOf())
        waitForTag(plannedUnskipTag(skipped))
        waitForTag(copyEatTag(MealSlot.BREAKFAST))
        val copy = node(copyEatTag(MealSlot.BREAKFAST)).boundsInRoot
        val line = node(plannedSkippedTextTag(skipped)).boundsInRoot
        assertTrue(line.top < copy.top, "the skipped line comes first, then the copy row: $line vs $copy")
    }

    @Test
    fun `Vandaag does not offer a skipped meal as its current planned meal`() {
        val day = dev.opencoach.mobile.api.ApiJson.decodeFromString(dev.opencoach.mobile.api.FoodDay.serializer(), fx("food-planned-skipped"))
        // 07:40 is breakfast: its only meal is skipped. 12:00 is lunch: its meal is pending.
        assertEquals(null, dev.opencoach.mobile.ui.screens.today.currentPlannedMeal(day, 7 * 60 + 40))
        assertEquals(41L, dev.opencoach.mobile.ui.screens.today.currentPlannedMeal(day, 12 * 60)?.plannedMealId)
        val back = day.copy(plannedMeals = day.plannedMeals.map { it.copy(skipped = false) })
        assertEquals(40L, dev.opencoach.mobile.ui.screens.today.currentPlannedMeal(back, 7 * 60 + 40)?.plannedMealId)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onNodeWithText(t: String) = onNode(androidx.compose.ui.test.hasText(t))
}
