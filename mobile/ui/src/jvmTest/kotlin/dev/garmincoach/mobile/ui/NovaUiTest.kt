package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.FOOD_ADD
import dev.garmincoach.mobile.ui.screens.food.FoodDayScreen
import dev.garmincoach.mobile.ui.screens.food.FoodNav
import dev.garmincoach.mobile.ui.screens.food.MICROS_DAY
import dev.garmincoach.mobile.ui.screens.food.NOVA_DAY
import dev.garmincoach.mobile.ui.screens.food.NOVA_DAY_BAR
import dev.garmincoach.mobile.ui.screens.food.NOVA_DAY_BAR_FILL
import dev.garmincoach.mobile.ui.screens.food.NOVA_DAY_EXPLAIN
import dev.garmincoach.mobile.ui.screens.food.NOVA_DAY_SOURCE
import dev.garmincoach.mobile.ui.screens.food.NOVA_DAY_TOGGLE
import dev.garmincoach.mobile.ui.screens.food.entryRowTag
import dev.garmincoach.mobile.ui.screens.food.novaChipTag
import dev.garmincoach.mobile.ui.screens.food.novaDayLineTag
import dev.garmincoach.mobile.ui.screens.food.novaExplainRowTag
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcColors
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0042 section 8, the day view (A1a): the section sits after the meal list and directly before Vitamines en mineralen in every state and size, is
 * absent without a block, says the server's numbers, draws one neutral bar that screen readers skip, and has an explain disclosure with a spoken
 * state; the chip ends the note line of a non-GARMIN row and is part of the row's accessible name.
 */
@OptIn(ExperimentalTestApi::class)
class NovaUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private val nb = Char(0xA0)

    @Composable
    private fun Day(body: String, a11y: PlatformA11y?) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/food" to body)))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-13" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                FoodDayScreen(host.stores.food, host.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null)
            }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun androidx.compose.ui.test.ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun androidx.compose.ui.test.ComposeUiTest.tops(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot.top }
    private fun androidx.compose.ui.test.ComposeUiTest.text(tag: String) =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    /** The tops of the day rows of [ids] (every one must be on the page: a vacuous empty list would pass any "above" check). */
    private fun androidx.compose.ui.test.ComposeUiTest.rowTops(ids: List<Long>) = ids.flatMap { tops(entryRowTag(it)) }

    private fun placed(fixture: String, a11y: PlatformA11y?, height: Int, ids: List<Long>) = runDesktopComposeUiTest(393, height) {
        setContent { Day(fx(fixture), a11y) }
        waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
        assertTrue(has(NOVA_DAY), "$fixture: the section is drawn")
        assertTrue(top(FOOD_ADD) < top(NOVA_DAY), "$fixture: the add row stays above the section")
        val entries = rowTops(ids)
        assertTrue(entries.size == ids.size && entries.all { it < top(NOVA_DAY) },"$fixture: the section is after the meal list: entries $entries, section ${top(NOVA_DAY)}")
        val incomplete = onAllNodes(hasText("Niet alles ingevuld", substring = true), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot.top }
        assertTrue(incomplete.isNotEmpty() && incomplete.all { it < top(NOVA_DAY) }, "$fixture: after Niet alles ingevuld: $incomplete, section ${top(NOVA_DAY)}")
        // directly before Vitamines en mineralen: the micros section follows, with nothing of the day in between
        assertTrue(has(MICROS_DAY), "$fixture: the micros section is drawn")
        assertTrue(top(NOVA_DAY) < top(MICROS_DAY), "$fixture: the NOVA section is above Vitamines en mineralen: ${top(NOVA_DAY)} < ${top(MICROS_DAY)}")
        assertTrue(top(NOVA_DAY_SOURCE) < top(MICROS_DAY), "$fixture: its foot is above the micros title")
    }

    @Test
    fun `the section sits after the meal list and before Vitamines en mineralen in every state at the default size and AX5`() {
        for ((f, ids) in listOf(
            "adr42-food-day-none-known" to listOf(54L), "adr42-food-day-partial" to listOf(51L, 55L, 52L, 54L), "adr42-food-day-full" to listOf(55L, 52L),
        )) {
            placed(f, null, 4200, ids)
            placed(f, PlatformA11y.Ax5, 16000, ids)
        }
    }

    @Test
    fun `the section sits in the same order on a wide page`() = runDesktopComposeUiTest(1180, 3200) {
        setContent { Day(fx("adr42-food-day-partial"), null) }
        waitUntil(timeoutMillis = 10_000) { has(MICROS_DAY) }
        assertTrue(top(NOVA_DAY) < top(MICROS_DAY))
        val rows = rowTops(listOf(51L, 55L, 52L, 54L))
        assertEquals(4, rows.size)
        assertTrue(rows.all { it < top(NOVA_DAY) })
    }

    @Test
    fun `no section when the day has no nova block`() {
        // an older server or a stub scenario without the key, and a Garmin day
        val without = fx("adr42-food-day-partial").replace("\"nova\": { \"state\"", "\"novaX\": { \"state\"")
        for (body in listOf(without, fx("food-garmin"), fx("food-day"))) runDesktopComposeUiTest(393, 4200) {
            setContent { Day(body, null) }
            waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
            assertTrue(!has(NOVA_DAY), "no NOVA section")
        }
        runDesktopComposeUiTest(393, 4200) {
            setContent { Day(without, null) }
            waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
            assertTrue(has(MICROS_DAY), "the page still shows the micros section the block did not take away")
        }
    }

    @Test
    fun `the partial section says the servers numbers and the none section only the none sentence`() {
        runDesktopComposeUiTest(393, 4200) {
            setContent { Day(fx("adr42-food-day-partial"), null) }
            waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
            assertEquals("Minstens 24$nb% van je kcal kwam uit ultrabewerkt eten", text(novaDayLineTag(0)))
            assertEquals("NOVA-groep bekend voor 86$nb% van je kcal", text(novaDayLineTag(1)))
        }
        runDesktopComposeUiTest(393, 4200) {
            setContent { Day(fx("adr42-food-day-full"), null) }
            waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
            assertEquals("35$nb% van je kcal kwam uit ultrabewerkt eten", text(novaDayLineTag(0)))
            assertEquals("NOVA-groep bekend voor al je kcal", text(novaDayLineTag(1)))
        }
        runDesktopComposeUiTest(393, 4200) {
            setContent { Day(fx("adr42-food-day-none-known"), null) }
            waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
            assertTrue(text(novaDayLineTag(0))?.startsWith("Nog geen NOVA-groep bekend") == true)
            assertTrue(!has(novaDayLineTag(1)), "only one sentence")
            assertTrue(!has(NOVA_DAY_BAR), "no bar in NONE")
        }
    }

    @Test
    fun `the bar is filled to the server percent and no bar for a share of zero`() {
        runDesktopComposeUiTest(393, 4200) {
            setContent { Day(fx("adr42-food-day-partial"), null) }
            waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
            val track = onNodeWithTag(NOVA_DAY_BAR, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val fill = onNodeWithTag(NOVA_DAY_BAR_FILL, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val share = fill.width / track.width
            assertTrue(share in 0.235f..0.245f, "24 % of the track: $share")
        }
        runDesktopComposeUiTest(393, 4200) {
            val zero = fx("adr42-food-day-full").replace("\"upfKcal\": 139.0, \"percent\": 35", "\"upfKcal\": 0.0, \"percent\": 0")
            setContent { Day(zero, null) }
            waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
            assertEquals("Geen ultrabewerkt eten op deze dag", text(novaDayLineTag(0)))
            assertTrue(!has(NOVA_DAY_BAR), "no bar for 0 %")
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.pixels(tag: String): IntArray {
        val img = onNodeWithTag(tag, useUnmergedTree = true).captureToImage()
        return IntArray(img.width * img.height).also { img.readPixels(it) }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.layout(tag: String): androidx.compose.ui.text.TextLayoutResult {
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val action = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        assertTrue(action != null && action(results) && results.isNotEmpty(), "$tag has a text layout")
        return results.first()
    }

    @Test
    fun `the bar fill is ink3`() = runDesktopComposeUiTest(393, 4200) {
        setContent { Day(fx("adr42-food-day-partial"), null) }
        waitUntil(timeoutMillis = 10_000) { has(NOVA_DAY_BAR_FILL) }
        waitForIdle()
        val ink3 = GcColors.Light.ink3.toArgb()
        assertTrue(pixels(NOVA_DAY_BAR_FILL).count { it == ink3 } > 20, "the fill is neutral ink3, not the accent")
    }

    @Test
    fun `the share number is weighted 640 in ink`() = runDesktopComposeUiTest(393, 4200) {
        setContent { Day(fx("adr42-food-day-partial"), null) }
        waitUntil(timeoutMillis = 10_000) { has(novaDayLineTag(0)) }
        val text = onNodeWithTag(novaDayLineTag(0), useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.firstOrNull()
        assertTrue(text != null, "line 0 has text")
        val heavy = text.spanStyles.filter { it.item.fontWeight?.weight == 640 }
        assertEquals(1, heavy.size, "exactly one 640 span")
        assertEquals("24${nb}%", text.text.substring(heavy.single().start, heavy.single().end), "over the number with its no-break space")
        assertEquals(GcColors.Light.ink, heavy.single().item.color, "in ink")
    }

    @Test
    fun `the none sentence is a foot line`() = runDesktopComposeUiTest(393, 4200) {
        setContent { Day(fx("adr42-food-day-none-known"), null) }
        waitUntil(timeoutMillis = 10_000) { has(novaDayLineTag(0)) }
        val line = layout(novaDayLineTag(0)).layoutInput.style
        val foot = layout(NOVA_DAY_SOURCE).layoutInput.style
        assertEquals(foot.fontSize, line.fontSize, "the same size as the source foot")
        assertEquals(GcColors.Light.ink2, line.color, "ink2")
    }

    @Test
    fun `the day section reads share line then bar then coverage then explain then source at the default size and AX5`() {
        for ((a11y, h) in listOf(null to 4200, PlatformA11y.Ax5 to 16000)) {
            runDesktopComposeUiTest(393, h) {
                setContent { Day(fx("adr42-food-day-partial"), a11y) }
                waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
                val order = listOf(novaDayLineTag(0), NOVA_DAY_BAR, novaDayLineTag(1), NOVA_DAY_TOGGLE, NOVA_DAY_SOURCE)
                val tops = order.map { top(it) }
                assertTrue(tops.zipWithNext().all { (a, b) -> a < b }, "$a11y: share line, bar, coverage, explain, source: ${order.zip(tops)}")
            }
        }
    }

    @Test
    fun `the explain rows weight the text up to and including the colon and nothing after it`() = runDesktopComposeUiTest(393, 4200) {
        setContent { Day(fx("adr42-food-day-partial"), null) }
        waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
        onNodeWithTag(NOVA_DAY_TOGGLE).performClick()
        waitUntil(timeoutMillis = 10_000) { has(novaExplainRowTag(NOVA_DAY_EXPLAIN, 0)) }
        for (i in 0..3) {
            val text = onNodeWithTag(novaExplainRowTag(NOVA_DAY_EXPLAIN, i), useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.firstOrNull()
            assertTrue(text != null, "row $i has text")
            val colon = text.text.indexOf(':') + 1
            val heavy = text.spanStyles.filter { it.item.fontWeight?.weight == 640 }
            assertEquals(listOf(0 to colon), heavy.map { it.start to it.end }, "row $i: weight 640 from the start to the colon (${text.text})")
        }
    }

    @Test
    fun `screen readers skip the bar and read each sentence as text`() = runDesktopComposeUiTest(393, 4200) {
        setContent { Day(fx("adr42-food-day-partial"), null) }
        waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
        val merged = onAllNodesWithTag(NOVA_DAY_BAR_FILL).fetchSemanticsNodes()
        assertTrue(merged.isEmpty(), "the fill is not in the accessibility tree (merged)")
        val bar = onNodeWithTag(NOVA_DAY_BAR).fetchSemanticsNode()
        assertNull(bar.config.getOrNull(SemanticsProperties.ContentDescription))
        assertNull(bar.config.getOrNull(SemanticsProperties.Text))
        assertTrue(has(novaDayLineTag(0)) && has(novaDayLineTag(1)))
    }

    @Test
    fun `the explain disclosure is a button with a spoken state and a chevron and opens the four groups`() = runDesktopComposeUiTest(393, 4200) {
        setContent { Day(fx("adr42-food-day-partial"), null) }
        waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
        val toggle = { onNodeWithTag(NOVA_DAY_TOGGLE).fetchSemanticsNode() }
        assertEquals(listOf("Wat zijn de NOVA-groepen?"), toggle().config.getOrNull(SemanticsProperties.ContentDescription))
        assertEquals("ingeklapt", toggle().config.getOrNull(SemanticsProperties.StateDescription))
        assertTrue(toggle().boundsInRoot.height >= 44f, "a 44 point target: ${toggle().boundsInRoot.height}")
        assertTrue(!has(NOVA_DAY_EXPLAIN), "collapsed: no explanation")
        onNodeWithTag(NOVA_DAY_TOGGLE).performClick()
        waitForIdle()
        assertEquals("uitgeklapt", toggle().config.getOrNull(SemanticsProperties.StateDescription))
        assertTrue(has(NOVA_DAY_EXPLAIN))
        assertTrue(onAllNodes(hasText("4 Ultrabewerkt", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(onAllNodes(hasText("⌄") or hasText("⌃"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no typed arrow character")
        // still above the micros section and its source stays at the foot
        assertTrue(top(NOVA_DAY_EXPLAIN) < top(NOVA_DAY_SOURCE) && top(NOVA_DAY_SOURCE) < top(MICROS_DAY))
    }

    @Test
    fun `chips end the note line of every non GARMIN row and are part of its accessible name`() = runDesktopComposeUiTest(393, 4200) {
        setContent { Day(fx("adr42-food-day-partial"), null) }
        waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
        assertEquals("NOVA${nb}1", text(novaChipTag(51)))
        assertEquals("±${nb}NOVA${nb}4", text(novaChipTag(55)))
        assertEquals("NOVA${nb}1", text(novaChipTag(52)))
        assertTrue(!has(novaChipTag(54)), "an item without a group has no chip")
        for (id in listOf(51L, 55L, 52L)) {
            val row = onNodeWithTag(entryRowTag(id)).fetchSemanticsNode()
            val chip = onNodeWithTag(novaChipTag(id), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(chip.top >= row.boundsInRoot.top && chip.bottom <= row.boundsInRoot.bottom, "the chip is inside its row $id")
        }
        val milk = onNodeWithTag(entryRowTag(51)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        assertTrue(milk?.contains("NOVA-groep 1, Onbewerkt") == true && milk.contains("Halfvolle melk"), milk)
        val cola = onNodeWithTag(entryRowTag(55)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        assertTrue(cola?.contains("NOVA-groep 4, Ultrabewerkt, geschat") == true, cola)
        val quick = onNodeWithTag(entryRowTag(54)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        assertTrue(quick?.contains("NOVA") == false, quick)
        assertNull(onNodeWithTag(entryRowTag(51)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text), "the chip is not a separate node on the merged tree")
    }

    @Test
    fun `at AX5 the chips and the section stay inside the screen`() = runDesktopComposeUiTest(393, 16000) {
        setContent { Day(fx("adr42-food-day-partial"), PlatformA11y.Ax5) }
        waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
        for (id in listOf(51L, 55L, 52L)) {
            val chip = onNodeWithTag(novaChipTag(id), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(chip.left >= 0f && chip.right <= 393f, "chip $id inside the width: $chip")
        }
        for (tag in listOf(NOVA_DAY, novaDayLineTag(0), novaDayLineTag(1), NOVA_DAY_TOGGLE, NOVA_DAY_SOURCE)) {
            val b = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(b.left >= 0f && b.right <= 393f, "$tag inside the width: $b")
        }
    }
}
