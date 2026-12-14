package dev.garmincoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.text.SoftHyphens
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.ENTRY_KCAL
import dev.garmincoach.mobile.ui.screens.food.EntryEditorScreen
import dev.garmincoach.mobile.ui.screens.food.FOOD_ADD
import dev.garmincoach.mobile.ui.screens.food.FOOD_DAY_MACROS
import dev.garmincoach.mobile.ui.screens.food.FoodDayScreen
import dev.garmincoach.mobile.ui.screens.food.FoodNav
import dev.garmincoach.mobile.ui.screens.food.MICROS_DAY
import dev.garmincoach.mobile.ui.screens.food.MICROS_DAY_COLUMNS
import dev.garmincoach.mobile.ui.screens.food.MICROS_DAY_NONE
import dev.garmincoach.mobile.ui.screens.food.MICROS_DAY_SOURCE
import dev.garmincoach.mobile.ui.screens.food.MICROS_DAY_UNKNOWN
import dev.garmincoach.mobile.ui.screens.food.MicrosItemBlock
import dev.garmincoach.mobile.ui.screens.food.microsDayRowTag
import dev.garmincoach.mobile.ui.screens.food.microsItemRowTag
import dev.garmincoach.mobile.ui.screens.food.microsItemToggleTag
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0041 section 8 (design review A1): the day section sits AFTER the meal list and before the end of the page in every state and size, is absent
 * where it must be, says one sentence per row, breaks no word inside at AX5 and goes two columns at a wide width; the item block is a chevron
 * disclosure with a spoken state; the entry editor shows it after the slot picker and hides it while amount, unit or kcal are typed away.
 */
@OptIn(ExperimentalTestApi::class)
class MicrosUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    @Composable
    private fun Host(fixture: String, a11y: PlatformA11y?, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/food" to fx(fixture))))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-13" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(host) }
        }
    }

    @Composable
    private fun Day(fixture: String, a11y: PlatformA11y?) = Host(fixture, a11y) { h ->
        FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun androidx.compose.ui.test.ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun androidx.compose.ui.test.ComposeUiTest.left(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
    private fun androidx.compose.ui.test.ComposeUiTest.tops(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot.top }

    private fun placed(fixture: String, a11y: PlatformA11y?, height: Int) = runDesktopComposeUiTest(393, height) {
        setContent { Day(fixture, a11y) }
        waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
        assertTrue(has(MICROS_DAY), "$fixture: the section is drawn")
        if (fixture == "adr41-food-day-partial") assertTrue(has(FOOD_DAY_MACROS), "$fixture has a macro line")
        if (has(FOOD_DAY_MACROS)) assertTrue(top(FOOD_DAY_MACROS) < top(FOOD_ADD), "$fixture: the macros stay with the add row")
        // the first read stays together: the add row is above the section; every entry row is above it too (the section is reference reading after the meals)
        assertTrue(top(FOOD_ADD) < top(MICROS_DAY), "$fixture: the add row stays above the section")
        val entries = tops(ENTRY_KCAL)
        assertTrue(entries.all { it < top(MICROS_DAY) }, "$fixture: the section is after the meal list: entries $entries, section ${top(MICROS_DAY)}")
        // ... and after the "Niet alles ingevuld" block, the last thing of the day itself
        val incomplete = onAllNodes(hasText("Niet alles ingevuld", substring = true), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot.top }
        assertTrue(incomplete.isNotEmpty() && incomplete.all { it < top(MICROS_DAY) }, "$fixture: after Niet alles ingevuld: $incomplete, section ${top(MICROS_DAY)}")
    }

    @Test
    fun `the section sits after the meal list in every state at the default size and AX5`() {
        for (f in listOf("adr41-food-day-none-known", "adr41-food-day-partial", "food-day-micros-full")) {
            placed(f, null, 3600)
            placed(f, PlatformA11y.Ax5, 12000)
        }
    }

    @Test
    fun `the none state is one calm sentence and no rows`() = runDesktopComposeUiTest(393, 3000) {
        setContent { Day("adr41-food-day-none-known", null) }
        waitUntil(timeoutMillis = 10_000) { has(MICROS_DAY) }
        assertTrue(has(MICROS_DAY_NONE))
        assertTrue(!has(microsDayRowTag("vitaminC")))
    }

    @Test
    fun `no section on a Garmin day and none on a day without a micros block`() {
        for (f in listOf("food-garmin", "food-day")) runDesktopComposeUiTest(393, 3000) {
            setContent { Day(f, null) }
            waitUntil(timeoutMillis = 10_000) { has(FOOD_ADD) }
            assertTrue(!has(MICROS_DAY), "$f: no micros section")
        }
    }

    @Test
    fun `a row is one spoken sentence on the merged tree and its parts are not separate nodes`() = runDesktopComposeUiTest(393, 3600) {
        setContent { Day("adr41-food-day-partial", null) }
        waitUntil(timeoutMillis = 10_000) { has(MICROS_DAY) }
        val row = onNodeWithTag(microsDayRowTag("vitaminC")).fetchSemanticsNode()
        // the row shows "150 %"; the sentence keeps the full words
        assertEquals(listOf("Vitamine C, minstens 120 mg, 150 % van de dagwaarde"), row.config.getOrNull(SemanticsProperties.ContentDescription))
        assertNull(row.config.getOrNull(SemanticsProperties.Text), "the visible texts are cleared from the merged tree")
        val salt = onNodeWithTag(microsDayRowTag("salt")).fetchSemanticsNode()
        assertEquals(listOf("Zout, minstens 0,4 g van max. 6 g"), salt.config.getOrNull(SemanticsProperties.ContentDescription))
    }

    @Test
    fun `a row shows its percent at the end of the bar and salt shows none`() = runDesktopComposeUiTest(393, 3600) {
        setContent { Day("adr41-food-day-partial", null) }
        waitUntil(timeoutMillis = 10_000) { has(MICROS_DAY) }
        val nb = Char(0xA0)
        val vitC = onNodeWithTag(microsDayRowTag("vitaminC"), useUnmergedTree = true).fetchSemanticsNode()
        val texts = onAllNodes(hasText("150${nb}%"), useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(1, texts.size, "one 150 % on the page")
        assertTrue(texts.single().boundsInRoot.top >= vitC.boundsInRoot.top && texts.single().boundsInRoot.bottom <= vitC.boundsInRoot.bottom, "inside the row of Vitamine C")
        // "van de dagwaarde" lives in the spoken sentences only, not in 20 visible rows
        assertTrue(onAllNodes(hasText("van de dagwaarde", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no row repeats the long phrase")
        val saltRow = onNodeWithTag(microsDayRowTag("salt"), useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(onAllNodes(hasText("%", substring = true), useUnmergedTree = true).fetchSemanticsNodes().none { it.boundsInRoot.top >= saltRow.boundsInRoot.top && it.boundsInRoot.bottom <= saltRow.boundsInRoot.bottom }, "salt has no percent")
    }

    @Test
    fun `at AX5 no line of the footnotes breaks inside a word`() = runDesktopComposeUiTest(393, 12000) {
        setContent { Day("adr41-food-day-partial", PlatformA11y.Ax5) }
        waitUntil(timeoutMillis = 10_000) { has(MICROS_DAY_SOURCE) }
        val shy = SoftHyphens.SHY
        for (tag in listOf(MICROS_DAY_SOURCE, MICROS_DAY_UNKNOWN)) {
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            assertTrue(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
            val l = layouts.single()
            val text = l.layoutInput.text.text
            val lines = (0 until l.lineCount).map { text.substring(l.getLineStart(it), l.getLineEnd(it)) }
            assertTrue(lines.size > 2, "$tag wraps at AX5: $lines")
            // a line may end with a space, a hyphen of the text, or a soft hyphen of the curated table; nothing else (a word cut in the middle)
            lines.dropLast(1).forEach { ln -> assertTrue(ln.last() == ' ' || ln.last() == '-' || ln.last() == shy, "$tag breaks inside a word: ${ln.takeLast(8)} in $lines") }
        }
    }

    @Test
    fun `at a wide width Vitamines and Mineralen sit side by side and on a phone they stack`() {
        runDesktopComposeUiTest(1180, 2400) {
            setContent { Day("food-day-micros-full", null) }
            waitUntil(timeoutMillis = 10_000) { has(MICROS_DAY) }
            assertTrue(has(MICROS_DAY_COLUMNS))
            assertTrue(left(microsDayRowTag("calcium")) > left(microsDayRowTag("vitaminC")) + 100f, "minerals in the second column")
            assertTrue(left(microsDayRowTag("fibre")) < left(microsDayRowTag("calcium")), "fibre spans above")
        }
        runDesktopComposeUiTest(393, 3600) {
            setContent { Day("food-day-micros-full", null) }
            waitUntil(timeoutMillis = 10_000) { has(MICROS_DAY) }
            assertTrue(!has(MICROS_DAY_COLUMNS))
            assertEquals(left(microsDayRowTag("calcium")), left(microsDayRowTag("vitaminC")))
        }
    }

    @Test
    fun `the item block is a disclosure with a chevron icon and a spoken state and no typed arrow`() = runDesktopComposeUiTest(393, 1200) {
        setContent {
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    Box(Modifier.width(361.dp)) { MicrosItemBlock(mapOf("fibre" to 4.5, "iron" to 2.0, "salt" to 0.2), "k") }
                }
            }
        }
        waitForIdle()
        val toggle = { onNodeWithTag(microsItemToggleTag("k")).fetchSemanticsNode() }
        assertEquals("ingeklapt", toggle().config.getOrNull(SemanticsProperties.StateDescription))
        assertTrue(!has(microsItemRowTag("k", "fibre")), "collapsed: no rows")
        onNodeWithTag(microsItemToggleTag("k")).performClick()
        waitForIdle()
        assertEquals("uitgeklapt", toggle().config.getOrNull(SemanticsProperties.StateDescription))
        assertTrue(has(microsItemRowTag("k", "fibre")))
        assertTrue(onAllNodes(hasText("⌄") or hasText("⌃"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no typed arrow character")
        // salt reads "van max." and has no percent line
        assertEquals(listOf("Zout, 0,2 g van max. 6 g"), onNodeWithTag(microsItemRowTag("k", "salt")).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription))
    }

    @Test
    fun `an estimate item opened for editing shows its block after the fields and closed it stays under the item`() = runDesktopComposeUiTest(393, 3000) {
        var host: AppHost? = null
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("POST /api/food/estimate" to fx("adr41-estimate-photo"))))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-13" }, minuteOfDay = { 12 * 60 })
            }
            host = h
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    LaunchedEffect(h) { h.stores.food.open(null) }
                    dev.garmincoach.mobile.ui.screens.food.FoodAddRoute(h.stores.foodAdd, h.stores.food, AddHooks({}, {}), "2026-12-13", step = true)
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { host != null }
        val add = checkNotNull(host).stores.foodAdd
        add.setEstimateText("zalm met broccoli en aardappelen")
        add.submitEstimate()
        waitUntil(timeoutMillis = 10_000) { add.step.value is dev.garmincoach.mobile.state.AddStep.Estimate }
        val form = (add.step.value as dev.garmincoach.mobile.state.AddStep.Estimate).form
        val broccoli = form.drafts.value[1]
        val toggle = microsItemToggleTag("estimate.${broccoli.key}")
        waitUntil(timeoutMillis = 10_000) { has(toggle) }
        val closedTop = top(toggle)
        assertTrue(onAllNodes(hasText("portie"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "closed: no fields")
        broccoli.editing.value = true
        // the amount's unit switch (g, ml, portie) is one of the fields: it appears only when the item is open
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("portie"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val unitSwitch = onAllNodes(hasText("portie"), useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        assertTrue(top(toggle) > unitSwitch, "open for editing: the block is below the fields (block ${top(toggle)}, unit switch $unitSwitch); closed it was at $closedTop")
    }

    @Test
    fun `the entry editor shows the block after the slot picker and hides it while the amount is typed away`() = runDesktopComposeUiTest(393, 2400) {
        var host: AppHost? = null
        setContent { Host("adr41-food-day-partial", null) { h -> host = h; LaunchedEffect(h) { h.stores.food.open(null) }; EntryEditorScreen(h.stores.food, 52, onClose = {}) } }
        val toggle = microsItemToggleTag("entry.52")
        waitUntil(timeoutMillis = 10_000) { has(toggle) }
        val slot = onAllNodes(hasText("Tussendoor"), useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        assertTrue(slot < top(toggle), "the block comes after the slot picker: slot $slot, block ${top(toggle)}")
        val form = checkNotNull(checkNotNull(host).stores.food.editor.value)
        form.fields.amount.value = "250"
        waitForIdle()
        assertTrue(!has(toggle), "typed amount: the stored micros are hidden")
        form.fields.amount.value = "125"
        waitForIdle()
        assertTrue(has(toggle), "typed back: shown again")
        form.fields.kcal.value = "300"
        waitForIdle()
        assertTrue(!has(toggle), "typed kcal: hidden")
    }
}
