package dev.garmincoach.mobile.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.components.Readout
import dev.garmincoach.mobile.ui.components.Segmented
import dev.garmincoach.mobile.ui.components.GcSegmented
import dev.garmincoach.mobile.ui.components.TileDomain
import dev.garmincoach.mobile.ui.screens.today.TodayScreen
import dev.garmincoach.mobile.ui.screens.today.TodayTags
import dev.garmincoach.mobile.ui.snapshot.BehindNormal
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import dev.garmincoach.mobile.ui.theme.tabular
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * V5-2 §15 in the app (task M2b): the segmented controls (44 pt hit cells, a width from the label, one-line labels that wrap to a second row),
 * the tiles' shared numeral scale, the Herstel page without a range-bar card, the Presteren load chart's one caption row and placed "Per dag"
 * label, and tabular numerals. Synthetic data only.
 */
@OptIn(ExperimentalTestApi::class)
class V52ControlsUiTest {
    private val radio = SemanticsMatcher("is a radio button") { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }

    private fun ComposeUiTest.radios() = onAllNodes(radio).fetchSemanticsNodes()

    private fun ComposeUiTest.lineCountOf(text: String): Int {
        val results = mutableListOf<TextLayoutResult>()
        val node = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.first().lineCount
    }

    // ---- segmented controls ----

    @Test
    fun `every segment of the own control and the domain switcher is a 44 pt hit cell`() = runDesktopComposeUiTest(393, 600) {
        setContent {
            GcTheme(darkOverride = false) {
                androidx.compose.foundation.layout.Column {
                    Segmented(listOf("Presteren", "Herstel", "Slaap & stress"), 0, {}, minHeight = 32.dp)
                    Segmented(listOf("7 d", "4 w", "3 m", "1 j"), 1, {}, minHeight = 26.dp)
                }
            }
        }
        waitForIdle()
        val nodes = radios()
        assertEquals(7, nodes.size)
        nodes.forEach { assertTrue(it.size.height / density.density >= 43.9f, "a segment is ${it.size.height / density.density} pt high") }
    }

    @Test
    fun `every segment of GcSegmented is a 44 pt hit cell`() = runDesktopComposeUiTest(393, 600) {
        setContent { GcTheme(darkOverride = false) { GcSegmented(listOf("Presteren", "Herstel", "Slaap & stress"), 0, {}) } }
        waitForIdle()
        val nodes = radios()
        assertEquals(3, nodes.size)
        nodes.forEach { assertTrue(it.size.height / density.density >= 43.9f, "a segment is ${it.size.height / density.density} pt high") }
    }

    /** The width of the segment that holds [label]. */
    private fun ComposeUiTest.widthOf(label: String) =
        onAllNodes(radio and hasAnyDescendant(hasText(label)), useUnmergedTree = true).fetchSemanticsNodes().single().size.width

    @Test
    fun `a segment is as wide as its label and Slaap en stress stays on one line`() = runDesktopComposeUiTest(393, 600) {
        setContent { GcTheme(darkOverride = false) { Segmented(listOf("HRV", "Presteren", "Slaap & stress"), 0, {}, minHeight = 32.dp) } }
        waitForIdle()
        val w = listOf("HRV", "Presteren", "Slaap & stress").map { widthOf(it) }
        assertTrue(w[2] > w[1] && w[1] > w[0], "widths follow the labels: $w")
        assertEquals(1, lineCountOf("Slaap & stress"))
    }

    @Test
    fun `GcSegmented gives a segment the width of its label`() = runDesktopComposeUiTest(393, 600) {
        setContent { GcTheme(darkOverride = false) { GcSegmented(listOf("HRV", "Presteren", "Slaap & stress"), 0, {}) } }
        waitForIdle()
        val w = listOf("HRV", "Presteren", "Slaap & stress").map { widthOf(it) }
        assertTrue(w[2] > w[1] && w[1] > w[0], "widths follow the labels: $w")
        assertEquals(1, lineCountOf("Slaap & stress"))
    }

    @Test
    fun `labels that do not fit one row wrap to a second row without breaking a word`() = runDesktopComposeUiTest(300, 600) {
        setContent { GcTheme(darkOverride = false) { Segmented(listOf("Gepland", "Zoeken", "Beschrijven", "Snel"), 0, {}, minHeight = 32.dp) } }
        waitForIdle()
        val tops = radios().map { it.positionInRoot.y }.distinct()
        assertEquals(2, tops.size, "two rows: $tops")
        listOf("Gepland", "Zoeken", "Beschrijven", "Snel").forEach { assertEquals(1, lineCountOf(it), "$it is on one line") }
    }

    @Test
    fun `GcSegmented wraps to a second row when its labels do not fit one`() = runDesktopComposeUiTest(300, 600) {
        setContent { GcTheme(darkOverride = false) { GcSegmented(listOf("Gepland", "Zoeken", "Beschrijven", "Snel"), 0, {}) } }
        waitForIdle()
        val tops = radios().map { it.positionInRoot.y }.distinct()
        assertEquals(2, tops.size, "two rows: $tops")
        listOf("Gepland", "Zoeken", "Beschrijven", "Snel").forEach { assertEquals(1, lineCountOf(it), "$it is on one line") }
    }

    // ---- tiles ----

    private fun ComposeUiTest.valueHeight(a11y: PlatformA11y? = null, sideBySide: Boolean, neighbour: Float?): Int {
        setContent {
            GcTheme(darkOverride = false, a11yOverride = a11y) {
                Row(Modifier.width(180.dp)) {
                    Readout("Eten", "1.250 kcal", null, "eiwit 80 g", {}, Modifier.width(180.dp), tile = TileDomain.FOOD, neighbourScale = neighbour, sideBySide = sideBySide)
                }
            }
        }
        waitForIdle()
        return onAllNodesWithText("1.250", substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().size.height
    }

    @Test
    fun `side by side a tile draws the smaller scale of the pair`() {
        var alone = 0
        var paired = 0
        runDesktopComposeUiTest(393, 600) { alone = valueHeight(sideBySide = true, neighbour = null) }
        runDesktopComposeUiTest(393, 600) { paired = valueHeight(sideBySide = true, neighbour = 0.7f) }
        assertTrue(paired < alone * 0.8, "the pair's 70 % neighbour shrinks this value: $paired against $alone")
    }

    @Test
    fun `a stacked tile stays at 100 percent whatever the neighbour`() {
        var alone = 0
        var stacked = 0
        runDesktopComposeUiTest(393, 600) { alone = valueHeight(sideBySide = false, neighbour = null) }
        runDesktopComposeUiTest(393, 600) { stacked = valueHeight(sideBySide = false, neighbour = 0.7f) }
        assertEquals(alone, stacked)
    }

    @Test
    fun `at AX5 a tile is at 100 percent even when it is told it sits beside a small one`() {
        var alone = 0
        var told = 0
        runDesktopComposeUiTest(393, 900) { alone = valueHeight(PlatformA11y.Ax5, sideBySide = false, neighbour = null) }
        runDesktopComposeUiTest(393, 900) { told = valueHeight(PlatformA11y.Ax5, sideBySide = true, neighbour = 0.7f) }
        assertEquals(alone, told)
    }

    @Test
    fun `side by side both tiles return to 100 percent when the value that forced the step shortens`() = runDesktopComposeUiTest(393, 600) {
        var weight by mutableStateOf("8.888.888")
        setContent {
            GcTheme(darkOverride = false) {
                var foodScale by remember { mutableStateOf(1f) }
                var weightScale by remember { mutableStateOf(1f) }
                Row(Modifier.width(300.dp)) {
                    Readout("Eten", "12", "kcal", "eiwit 80 g", {}, Modifier.width(150.dp), tile = TileDomain.FOOD, neighbourScale = weightScale, sideBySide = true, onScale = { foodScale = it })
                    Readout("Gewicht", weight, "kg", "doel 80", {}, Modifier.width(150.dp), tile = TileDomain.WEIGHT, neighbourScale = foodScale, sideBySide = true, onScale = { weightScale = it })
                }
            }
        }
        waitForIdle()
        fun eten() = onAllNodesWithText("12", substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().size.height
        val small = eten()
        weight = "84"
        waitForIdle()
        val back = eten()
        assertTrue(back > small, "Eten was pulled down by the long Gewicht value and is back at 100 % after it shortened: $small then $back")
        weight = "8.888.888"
        waitForIdle()
        assertEquals(small, eten(), "the long value pulls the pair down again")
    }

    // ---- Herstel and Presteren ----

    private fun page(detail: String, height: Int = 2600, a11y: PlatformA11y? = null, body: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, height) {
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("status", routes = mapOf("/api/status" to BehindNormal.json())))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalInitialDetail provides detail) {
                    val s = h.stores
                    TodayScreen(
                        s.today, h.settings.jargon, {}, {}, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food,
                        foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach,
                    )
                }
            }
        }
        body()
    }

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    @Test
    fun `Herstel is the header three metric cards and the doors with no range bar card`() = page("herstel") {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.HERSTEL_CARD + "hrv").isNotEmpty() }
        waitForIdle()
        assertEquals(3, listOf("hrv", "rhr", "bb").count { tagged(TodayTags.HERSTEL_CARD + it).isNotEmpty() }, "the three metric cards")
        assertTrue(tagged(dev.garmincoach.mobile.ui.components.BAND_STRIP_TAG).isEmpty(), "no range-bar strip on the page")
    }

    @Test
    fun `Alle cijfers keeps its range rows so the Herstel check means something`() = page("cijfers") {
        waitUntil(timeoutMillis = 10_000) { tagged(dev.garmincoach.mobile.ui.components.BAND_STRIP_TAG).isNotEmpty() }
    }

    private fun ComposeUiTest.loadChart() {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.LOAD_BARS).isNotEmpty() }
        waitForIdle()
        val line = tagged(TodayTags.LOAD_LINE).single().boundsInRoot
        val label = tagged(TodayTags.LOAD_PER_DAY).single().boundsInRoot
        val bars = tagged(TodayTags.LOAD_BARS).single().boundsInRoot
        val caption = tagged(TodayTags.LOAD_CAPTION).single().boundsInRoot
        assertTrue(label.top >= line.bottom - 0.5f, "the label clears the line plot: label ${label.top}, line bottom ${line.bottom}")
        assertEquals(bars.top, label.bottom, 1f, "the label sits on the bars' top edge")
        assertTrue(caption.top >= bars.bottom - 0.5f, "the one caption row is under the bars: caption ${caption.top}, bars bottom ${bars.bottom}")
        assertEquals(line.left, bars.left, 0.5f)
        assertEquals(line.width, bars.width, 0.5f)
    }

    @Test
    fun `the load chart has one caption row and a Per dag label placed above the bars`() = page("presteren") { loadChart() }

    @Test
    fun `the load chart keeps its Per dag label above the bars at AX5`() = page("presteren", height = 5000, a11y = PlatformA11y.Ax5) { loadChart() }

    // ---- tabular numerals ----

    @Test
    fun `the figure styles of tiles and charts are tabular`() = runDesktopComposeUiTest(393, 400) {
        var stat = ""
        var num = ""
        var chart = ""
        var end = ""
        setContent {
            GcTheme(darkOverride = false) {
                stat = Gc.type.stat.fontFeatureSettings.orEmpty()
                num = Gc.type.num.fontFeatureSettings.orEmpty()
                chart = Gc.type.chart.fontFeatureSettings.orEmpty()
                end = Gc.type.footnoteStrong.tabular().fontFeatureSettings.orEmpty()
            }
        }
        waitForIdle()
        listOf(stat, num, chart, end).forEach { assertTrue("tnum" in it, "tabular numerals: '$it'") }
    }
}
