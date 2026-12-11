package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.FOOD_DAY_MACROS
import dev.garmincoach.mobile.ui.screens.food.FoodDayScreen
import dev.garmincoach.mobile.ui.screens.food.FoodNav
import dev.garmincoach.mobile.ui.screens.food.slotMacrosTag
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0022 F19: the slot's macro line under its head, its spoken form, and its one-part-per-line shape at accessibility sizes. */
@OptIn(ExperimentalTestApi::class)
class FoodMacrosUiTest {
    private val nb = FoodText.NBSP

    @Composable
    private fun Day(a11y: PlatformA11y?) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                FoodDayScreen(host.stores.food, host.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null)
            }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.texts(tag: String): List<String> =
        onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().map { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty() }

    @Test
    fun `each slot shows its macro line under the head and says it as a sentence`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Day(null) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(slotMacrosTag(MealSlot.BREAKFAST), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val line = onAllNodesWithTag(slotMacrosTag(MealSlot.BREAKFAST), useUnmergedTree = true).fetchSemanticsNodes().single()
        assertEquals("Eiwit 16${nb}g · koolhydraten 72${nb}g · vet 7${nb}g", line.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text })
        assertEquals(listOf("Eiwit 16 g, koolhydraten 72 g, vet 7 g"), line.config.getOrNull(SemanticsProperties.ContentDescription))
        // Ontbijt, Lunch and Tussendoor have entries, Avondeten only a planned meal: no line there.
        assertEquals(3, onAllNodes(hasTestTag(slotMacrosTag(MealSlot.LUNCH)) or hasTestTag(slotMacrosTag(MealSlot.SNACK)) or hasTestTag(slotMacrosTag(MealSlot.BREAKFAST)), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue(onAllNodesWithTag(slotMacrosTag(MealSlot.DINNER), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "a slot with only a planned meal has no line")
    }

    @Test
    fun `at an accessibility size the macro line is one part per line`() = runDesktopComposeUiTest(393, 4200) {
        setContent { Day(PlatformA11y.Ax3) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(slotMacrosTag(MealSlot.BREAKFAST), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val line = onAllNodesWithTag(slotMacrosTag(MealSlot.BREAKFAST), useUnmergedTree = true).fetchSemanticsNodes().single()
        assertEquals(listOf("Eiwit 16 g, koolhydraten 72 g, vet 7 g"), line.config.getOrNull(SemanticsProperties.ContentDescription))
        // Three parts of one line each: the block is at least three footnote lines (AX3: 33 pt) tall, not one wrapped line.
        assertTrue(line.size.height / density.density >= 3 * 33f, "three lines: ${line.size.height / density.density} dp")
        val day = onAllNodesWithTag(FOOD_DAY_MACROS, useUnmergedTree = true).fetchSemanticsNodes().single()
        assertEquals(listOf("Eiwit 96 van 144 g, koolhydraten 150 g, vet 48 g"), day.config.getOrNull(SemanticsProperties.ContentDescription))
        assertTrue(day.size.height / density.density >= 3 * 37f, "the day line also has one part per line: ${day.size.height / density.density} dp")
    }
}
