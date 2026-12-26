package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CompositionVerdict
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.composition
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.text.CompositionChart
import dev.opencoach.mobile.text.CompositionKind
import dev.opencoach.mobile.text.CompositionText
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import dev.opencoach.mobile.ui.screens.today.CompositionPlotStyle
import dev.opencoach.mobile.ui.screens.food.WeightPlotStyle
import dev.opencoach.mobile.ui.screens.plan.WeightMiniStyle
import dev.opencoach.mobile.ui.theme.GcColors
import kotlin.test.assertNotEquals
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.screens.today.CompositionTags
import dev.opencoach.mobile.ui.screens.today.WeightCompositionBlock
import dev.opencoach.mobile.ui.screens.today.WeightPage
import dev.opencoach.mobile.ui.screens.today.WeightTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.screens.today.CompositionChartTags
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** ADR 0036 section 7: the "Vet en spieren" block on the page and as the screen reader gets it (heading node, one merged node with the spoken text, the foot apart). */
@OptIn(ExperimentalTestApi::class)
class WeightCompositionUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private fun weight(name: String): WeightResponse = ApiJson.decodeFromString(WeightResponse.serializer(), read(name))

    private fun androidx.compose.ui.test.ComposeUiTest.block(w: WeightResponse, direction: WeightDirection?) = setContent {
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL) { WeightCompositionBlock(w, direction) }
        }
    }

    /** The whole Gewicht page on a contract fixture, once the page's pace door is drawn (the profile and weight have answered). */
    private fun androidx.compose.ui.test.ComposeUiTest.page(fixture: String) {
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val routes = mapOf("/api/weight" to read(fixture), "/api/coach/profile" to read("adr36-food-capped-coach-profile"))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-07" }, minuteOfDay = { 12 * 60 })
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    WeightPage(host.stores.plan, host.stores.food, host.stores.coach) { }
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WeightTags.PACE, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun `the page draws the block above the doors for a composition`() = runDesktopComposeUiTest(393, 2800) {
        page("adr36-weight-composition-gain-mixed")
        waitUntil(timeoutMillis = 10_000) { count(CompositionTags.BLOCK) == 1 }
        val block = onNodeWithTag(CompositionTags.BLOCK, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        val pace = onNodeWithTag(WeightTags.PACE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue(block < pace, "the block ($block) sits above the pace door ($pace)")
    }

    @Test
    fun `the page draws no block without a composition and keeps its doors`() = runDesktopComposeUiTest(393, 2800) {
        page("adr36-weight-composition-none")
        assertEquals(0, count(CompositionTags.BLOCK))
        assertEquals(0, count(CompositionTags.HEAD))
        assertEquals(1, count(WeightTags.PACE))
    }

    @Test
    fun `the heading is its own node and the sentence and lines are one node with the spoken text`() = runDesktopComposeUiTest(393, 900) {
        val w = weight("adr36-weight-composition-gain-mixed")
        val view = assertNotNull(CompositionText.view(w, WeightDirection.LOSE, Lang.NL))
        block(w, WeightDirection.LOSE)
        onNodeWithTag(CompositionTags.HEAD, useUnmergedTree = true).assertIsDisplayed().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        onNodeWithTag(CompositionTags.TEXT, useUnmergedTree = true).assertContentDescriptionEquals(view.spoken)
        // The lines are not separate nodes for the screen reader, and the foot is neither inside the merged node nor spoken.
        // (The merged tree is what a screen reader walks: clearAndSetSemantics drops the children there; the unmerged tree keeps them.)
        onNodeWithText(view.fat).assertDoesNotExist()
        onNodeWithText(view.muscle).assertDoesNotExist()
        onNodeWithText(view.sentence).assertDoesNotExist()
        val spoken = onNodeWithTag(CompositionTags.TEXT, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        assertFalse(spoken.contains(Lang.NL.composition["composition.note"]), "the foot is not in the merged node's description")
        onNodeWithTag(CompositionTags.FOOT, useUnmergedTree = true).assertIsDisplayed().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
    }

    private fun androidx.compose.ui.test.ComposeUiTest.ax5Block(w: WeightResponse, direction: WeightDirection?) = setContent {
        GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
            CompositionLocalProvider(LocalLang provides Lang.NL) { WeightCompositionBlock(w, direction) }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun androidx.compose.ui.test.ComposeUiTest.bottom(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom

    @Test
    fun `charts exist per fixture and only for a series with two values`() = runDesktopComposeUiTest(393, 1400) {
        block(weight("adr37-weight-charts-dense"), WeightDirection.LOSE)
        assertEquals(1, count(CompositionChartTags.CHARTS))
        assertEquals(listOf(1, 1, 1), listOf(CompositionChartTags.FAT, CompositionChartTags.MUSCLE, CompositionChartTags.WATER).map { count(it) })
    }

    @Test
    fun `no water gives Vet and Spieren and no Vocht chart`() = runDesktopComposeUiTest(393, 1400) {
        block(weight("adr37-weight-charts-no-water"), WeightDirection.HOLD)
        assertEquals(1, count(CompositionChartTags.FAT))
        assertEquals(1, count(CompositionChartTags.MUSCLE))
        assertEquals(0, count(CompositionChartTags.WATER))
    }

    @Test
    fun `one composition day draws the block without charts`() = runDesktopComposeUiTest(393, 1400) {
        block(weight("adr37-weight-charts-one-day"), WeightDirection.LOSE)
        assertEquals(1, count(CompositionTags.BLOCK))
        assertEquals(0, count(CompositionChartTags.CHARTS))
        assertEquals(0, count(CompositionChartTags.FAT))
    }

    @Test
    fun `no composition draws no charts`() = runDesktopComposeUiTest(393, 900) {
        block(weight("adr37-weight-charts-none"), WeightDirection.LOSE)
        assertEquals(0, count(CompositionChartTags.CHARTS))
    }

    @Test
    fun `the charts are one silent node with no description and no children for a screen reader`() = runDesktopComposeUiTest(393, 1400) {
        block(weight("adr37-weight-charts-dense"), WeightDirection.LOSE)
        // The merged tree is what a screen reader walks: the group is there, without words; the charts, their titles, changes, dates and legend are not.
        val node = onNodeWithTag(CompositionChartTags.CHARTS).fetchSemanticsNode()
        assertEquals(null, node.config.getOrNull(SemanticsProperties.ContentDescription))
        assertEquals(null, node.config.getOrNull(SemanticsProperties.Text))
        listOf(CompositionChartTags.FAT, CompositionChartTags.WATER, CompositionChartTags.change(CompositionKind.FAT), CompositionChartTags.DATES, CompositionChartTags.LEGEND)
            .forEach { assertEquals(0, onAllNodesWithTag(it).fetchSemanticsNodes().size, it) }
        onNodeWithText("Vet").assertDoesNotExist()
        onNodeWithText("weegmoment").assertDoesNotExist()
        onNodeWithText("9 sep").assertDoesNotExist()
        // ... while they are drawn (the unmerged tree keeps them).
        assertEquals(1, count(CompositionChartTags.FAT))
        onNodeWithText("−2,5${Char(0xA0)}kg sinds 9${Char(0xA0)}sep", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `the spoken text includes the water and the water line is drawn after the muscle line`() = runDesktopComposeUiTest(393, 1400) {
        val w = weight("adr37-weight-charts-dense")
        val view = assertNotNull(CompositionText.view(w, WeightDirection.LOSE, Lang.NL))
        block(w, WeightDirection.LOSE)
        assertTrue(view.spoken.contains(" Vocht 56,8%. Vet "), view.spoken)
        onNodeWithTag(CompositionTags.TEXT, useUnmergedTree = true).assertContentDescriptionEquals(view.spoken)
        val muscleTop = onNodeWithText(view.muscle, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        val waterTop = onNodeWithText("Vocht 56,8%", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue(muscleTop < waterTop, "water line ($waterTop) under the muscle line ($muscleTop)")
        assertTrue(waterTop < top(CompositionChartTags.CHARTS), "water line above the charts")
    }

    @Test
    fun `no water reading draws no water line`() = runDesktopComposeUiTest(393, 1400) {
        block(weight("adr37-weight-charts-no-water"), WeightDirection.HOLD)
        onAllNodesWithText("Vocht", substring = true, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `the charts sit below the TEXT node and above the FOOT in order Vet Spieren Vocht`() = runDesktopComposeUiTest(393, 1400) {
        block(weight("adr37-weight-charts-dense"), WeightDirection.LOSE)
        assertTrue(bottom(CompositionTags.TEXT) <= top(CompositionChartTags.CHARTS), "charts below TEXT")
        assertTrue(bottom(CompositionChartTags.CHARTS) <= top(CompositionTags.FOOT), "charts above FOOT")
        assertTrue(top(CompositionChartTags.FAT) < top(CompositionChartTags.MUSCLE))
        assertTrue(top(CompositionChartTags.MUSCLE) < top(CompositionChartTags.WATER))
        // 320 dp wide: a chart is its header row, 4 dp and the 48 dp plot.
        val fat = onNodeWithTag(CompositionChartTags.FAT, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(320f * density.density, fat.width, 1f)
        assertTrue(fat.height >= 52f * density.density)
        val plot = onNodeWithTag(CompositionChartTags.plot(CompositionKind.FAT), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(48f * density.density, plot.height, 1f)
    }

    @Test
    fun `D14 the gap between one chart's plot and the next chart is 12 dp`() = runDesktopComposeUiTest(393, 1400) {
        block(weight("adr37-weight-charts-dense"), WeightDirection.LOSE)
        val px = density.density
        assertEquals(12f * px, top(CompositionChartTags.MUSCLE) - bottom(CompositionChartTags.FAT), 1f)
        assertEquals(12f * px, top(CompositionChartTags.WATER) - bottom(CompositionChartTags.MUSCLE), 1f)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.left(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
    private fun androidx.compose.ui.test.ComposeUiTest.right(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.right

    /** E5: the change sits in the title's row, right of the title, ending at the plot's right edge; at AX5 it may wrap but never leaves its column. */
    private fun androidx.compose.ui.test.ComposeUiTest.assertHeaderRows(expected: List<CompositionKind>, ax5: Boolean) {
        val px = density.density
        expected.forEach { kind ->
            val title = onNodeWithText(listOf("Vet", "Spieren", "Vocht")[kind.ordinal], useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val change = onNodeWithTag(CompositionChartTags.change(kind), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val chart = onNodeWithTag(CompositionChartTags.of(kind), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            if (ax5) {
                // At the accessibility sizes the change stands under its name, on its left edge (design review S11).
                assertTrue(change.top >= title.bottom - 1f, "$kind: change (${change.top}) under the title (${title.bottom})")
                assertEquals(title.left, change.left, 1f)
            } else {
                assertTrue(change.left >= title.right, "$kind: change (${change.left}) right of the title (${title.right})")
                assertEquals(chart.right, change.right, 1f)
                assertTrue(change.top <= title.bottom && title.top <= change.bottom, "$kind: same row")
            }
            assertEquals(chart.top, title.top, 1f)
            // The plot starts right under the header row: 4 dp under whichever of the two is taller.
            val plot = onNodeWithTag(CompositionChartTags.plot(kind), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertEquals(maxOf(title.bottom, change.bottom) + 4f * px, plot.top, 1f)
            assertTrue(chart.width >= 320f * px - 1f)
            if (!ax5) assertEquals(title.height, change.height, 1f) // one line each at the default size
        }
    }

    @Test
    fun `the change text is in the header row right of the title for every fixture`() = runDesktopComposeUiTest(393, 1800) {
        val w = weight("adr37-weight-charts-owner-sparse")
        block(w, WeightDirection.LOSE)
        assertHeaderRows(listOf(CompositionKind.FAT, CompositionKind.MUSCLE, CompositionKind.WATER), ax5 = false)
        onNodeWithTag(CompositionChartTags.change(CompositionKind.WATER), useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("−0,5 procentpunt sinds 14${Char(0xA0)}sep",useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `the change text keeps its row for dense and no water`() = runDesktopComposeUiTest(393, 1800) {
        val w = weight("adr37-weight-charts-no-water")
        block(w, WeightDirection.HOLD)
        assertHeaderRows(listOf(CompositionKind.FAT, CompositionKind.MUSCLE), ax5 = false)
        assertEquals(2, onAllNodesWithText("even hoog als op 20${Char(0xA0)}okt", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `the charts keep their rows under the TEXT node at the largest text size`() = runDesktopComposeUiTest(393, 4400) {
        val w = weight("adr37-weight-charts-owner-sparse")
        ax5Block(w, WeightDirection.LOSE)
        assertTrue(bottom(CompositionTags.TEXT) <= top(CompositionChartTags.CHARTS), "charts below TEXT at AX5")
        assertTrue(bottom(CompositionChartTags.CHARTS) <= top(CompositionTags.FOOT), "charts above FOOT at AX5")
        assertHeaderRows(listOf(CompositionKind.FAT, CompositionKind.MUSCLE, CompositionKind.WATER), ax5 = true)
        assertEquals(16f * density.density, top(CompositionTags.FOOT) - bottom(CompositionChartTags.LEGEND), 1f)
    }

    @Test
    fun `the dates and the legend are once under the last plot and 16 dp above the foot`() = runDesktopComposeUiTest(393, 1800) {
        block(weight("adr37-weight-charts-dense"), WeightDirection.LOSE)
        val px = density.density
        assertEquals(1, count(CompositionChartTags.DATES))
        assertEquals(1, count(CompositionChartTags.LEGEND))
        // Once: the two ends are each written one time on the page block, as exact texts (the headers say "sinds 9 sep", not "9 sep").
        assertEquals(1, onAllNodesWithText("9 sep", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, onAllNodesWithText("5 dec", useUnmergedTree = true).fetchSemanticsNodes().size)
        val water = onNodeWithTag(CompositionChartTags.plot(CompositionKind.WATER), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(4f * px, top(CompositionChartTags.DATES) - water.bottom, 1f)
        assertEquals(8f * px, top(CompositionChartTags.LEGEND) - bottom(CompositionChartTags.DATES), 1f)
        assertEquals(16f * px, top(CompositionTags.FOOT) - bottom(CompositionChartTags.LEGEND), 1f)
        // The dates row is as wide as the plot: the first date at its left, the last under the now mark's side.
        assertEquals(left(CompositionChartTags.FAT), left(CompositionChartTags.DATES), 1f)
        assertEquals(right(CompositionChartTags.FAT), right(CompositionChartTags.DATES), 1f)
        assertEquals(left(CompositionChartTags.DATES), onNodeWithText("9 sep", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left, 1f)
        assertEquals(right(CompositionChartTags.DATES), onNodeWithText("5 dec", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.right, 1f)
        // Charts keep their 12 dp rhythm: the dates are not inside any chart.
        assertTrue(top(CompositionChartTags.DATES) >= bottom(CompositionChartTags.WATER))
    }

    @Test
    fun `the legend gap item is there for owner sparse and absent for dense and no water`() = runDesktopComposeUiTest(393, 1800) {
        block(weight("adr37-weight-charts-owner-sparse"), WeightDirection.LOSE)
        assertEquals(1, count(CompositionChartTags.LEGEND_GAP))
        onNodeWithText("niet gemeten", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("lopend gemiddelde", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("weegmoment", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `the legend has no gap item for dense`() = runDesktopComposeUiTest(393, 1800) {
        block(weight("adr37-weight-charts-dense"), WeightDirection.LOSE)
        assertEquals(0, count(CompositionChartTags.LEGEND_GAP))
        onNodeWithText("niet gemeten", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithText("weegmoment", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `the legend has no gap item for no water`() = runDesktopComposeUiTest(393, 1800) {
        block(weight("adr37-weight-charts-no-water"), WeightDirection.HOLD)
        assertEquals(0, count(CompositionChartTags.LEGEND_GAP))
        onNodeWithText("niet gemeten", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `the plot strokes are the weight colour with butt caps on the dashes`() {
        assertEquals(StrokeCap.Butt, CompositionPlotStyle.gapCap)
        assertEquals(StrokeCap.Round, CompositionPlotStyle.lineCap)
        assertEquals(listOf(2f, 4f, 3f, 5f, 1.5f), listOf(CompositionPlotStyle.LINE_DP, CompositionPlotStyle.DASH_ON_DP, CompositionPlotStyle.DASH_OFF_DP, CompositionPlotStyle.NOW_R_DP, CompositionPlotStyle.DOT_R_DP))
    }

    private class Drawn(val pixels: androidx.compose.ui.graphics.PixelMap, val chart: dev.opencoach.mobile.text.CompChart, val px: Float, val weight: Color, val ink3: Color, val edge: Color) {
        fun at(day: Long, v: Double) = (chart.x(day, 320.0) * px) to (chart.y(v, 48.0) * px)
    }

    /** The Vet plot of a fixture as drawn, with the geometry the drawing was given and the theme's colours. */
    private fun androidx.compose.ui.test.ComposeUiTest.drawnVet(fixture: String): Drawn {
        var weightColor = Color.Unspecified
        var ink3 = Color.Unspecified
        var edge = Color.Unspecified
        val w = weight(fixture)
        setContent {
            GcTheme(regular = false, darkOverride = false) {
                weightColor = Gc.colors.weight
                ink3 = Gc.colors.ink3
                edge = Gc.colors.edge
                CompositionLocalProvider(LocalLang provides Lang.NL) { WeightCompositionBlock(w, WeightDirection.LOSE) }
            }
        }
        val pixels = onNodeWithTag(CompositionChartTags.plot(CompositionKind.FAT), useUnmergedTree = true).captureToImage().toPixelMap()
        return Drawn(pixels, assertNotNull(CompositionChart.charts(w, Lang.NL).firstOrNull()), density.density, weightColor, ink3, edge)
    }

    /** SF2: the plot as drawn (owner-sparse Vet, the first segment 14 sep to 29 sep is a gap): the dashes are 4 on and 3 off with butt caps. */
    @Test
    fun `the drawn gap segment is dashed with butt caps`() = runDesktopComposeUiTest(393, 1800) {
        val d = drawnVet("adr37-weight-charts-owner-sparse")
        val seg = d.chart.segments.first()
        assertTrue(seg.dashed, "the first segment (14 sep to 29 sep) is a gap")
        val (ax, ay) = d.at(seg.from.day, seg.from.value)
        val (bx, by) = d.at(seg.to.day, seg.to.value)
        val len = kotlin.math.hypot(bx - ax, by - ay)
        fun onSegment(sDp: Double): Color {
            val s = sDp * d.px
            return d.pixels[(ax + (bx - ax) / len * s).toInt(), (ay + (by - ay) / len * s).toInt()]
        }
        // The dash pattern runs 4 on, 3 off from the segment's start: 2 and 9 are inside a dash, 4.5 and 6.5 are inside the gap that round caps would close.
        // A round cap would still cover most of the pixel 0.5 into the gap, so "not equal to weight" would pass by anti-aliasing alone: the gap pixel
        // must be far from the weight colour, relative to the distance of what lies under it (the background and the grey start level, which the
        // line starts on).
        fun dist(a: Color, b: Color) = kotlin.math.sqrt(((a.red - b.red) * (a.red - b.red) + (a.green - b.green) * (a.green - b.green) + (a.blue - b.blue) * (a.blue - b.blue)).toDouble())
        val under = minOf(dist(d.edge, d.weight), dist(d.pixels[d.pixels.width - 1, 0], d.weight))
        assertEquals(d.weight, onSegment(2.0), "inside the first dash")
        assertEquals(d.weight, onSegment(9.0), "inside the second dash")
        assertTrue(dist(onSegment(4.5), d.weight) > 0.5 * under, "inside the first gap (4.5): ${dist(onSegment(4.5), d.weight)} of $under")
        assertTrue(dist(onSegment(6.5), d.weight) > 0.5 * under, "inside the first gap (6.5): ${dist(onSegment(6.5), d.weight)} of $under")
    }

    /** SF2: a weigh-in dot off the line (dense Vet; the running average lags the dots) is filled: its centre pixel is `ink3`. */
    @Test
    fun `an off line dot is drawn filled in ink3`() = runDesktopComposeUiTest(393, 1800) {
        val d = drawnVet("adr37-weight-charts-dense")
        val chart = d.chart
        fun distToSegment(x: Double, y: Double, x1: Double, y1: Double, x2: Double, y2: Double): Double {
            val dx = x2 - x1
            val dy = y2 - y1
            val t = (((x - x1) * dx + (y - y1) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            return kotlin.math.hypot(x - (x1 + t * dx), y - (y1 + t * dy))
        }
        val startY = chart.y(chart.start, 48.0) * d.px
        val nowAt = d.at(chart.now.day, chart.now.value)
        val dot = chart.thinned(320.0).map { d.at(it.day, it.value) }.firstOrNull { (x, y) ->
            chart.segments.all { s ->
                val (x1, y1) = d.at(s.from.day, s.from.value)
                val (x2, y2) = d.at(s.to.day, s.to.value)
                distToSegment(x, y, x1, y1, x2, y2) >= 2.0 * d.px // the 2 dp line reaches 1 dp from its centre
            } && kotlin.math.abs(y - startY) >= 2.0 * d.px && kotlin.math.hypot(x - nowAt.first, y - nowAt.second) >= 8.0 * d.px
        }
        val (dx, dy) = assertNotNull(dot, "a dot off the line exists in dense Vet")
        assertEquals(d.ink3, d.pixels[dx.toInt(), dy.toInt()], "the dot's centre")
    }

    @Test
    fun `the weight mini dots are filled r 1 5 and the 8 week weight line is the weight hue with the r 5 mark`() {
        assertEquals(androidx.compose.ui.graphics.drawscope.Fill, WeightMiniStyle.dotStyle)
        assertEquals(1.5f, WeightMiniStyle.DOT_R_DP)
        val c = GcColors.Light
        assertEquals(c.weight, WeightPlotStyle.lineColor(c))
        assertEquals(listOf(2f, 5f, 1.5f), listOf(WeightPlotStyle.LINE_DP, WeightPlotStyle.NOW_R_DP, WeightPlotStyle.NOW_RING_DP))
    }

    @Test
    fun `the now mark is drawn in the weight colour`()= runDesktopComposeUiTest(393, 1800) {
        var weightColor = Color.Unspecified
        val w = weight("adr37-weight-charts-dense")
        setContent {
            GcTheme(regular = false, darkOverride = false) {
                weightColor = Gc.colors.weight
                CompositionLocalProvider(LocalLang provides Lang.NL) { WeightCompositionBlock(w, WeightDirection.LOSE) }
            }
        }
        val image = onNodeWithTag(CompositionChartTags.plot(CompositionKind.FAT), useUnmergedTree = true).captureToImage()
        val chart = assertNotNull(CompositionChart.charts(w, Lang.NL).firstOrNull())
        val px = density.density
        // The now mark's centre (x 314 dp, y from the chart's own numbers) is the fill: the weight colour, the ink ring is at r 5 only.
        val pixel = image.toPixelMap()[(314f * px).toInt(), (chart.y(chart.now.value, 48.0) * px).toInt()]
        assertEquals(weightColor, pixel)
    }

    @Test
    fun `no composition draws no block`() = runDesktopComposeUiTest(393, 900) {
        block(weight("adr36-weight-composition-none"), WeightDirection.LOSE)
        onNodeWithTag(CompositionTags.BLOCK, useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(CompositionTags.HEAD, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `an unknown verdict draws no block`() = runDesktopComposeUiTest(393, 900) {
        val w = weight("adr36-weight-composition-gain-mixed")
        val unknown = ApiJson.decodeFromString(WeightResponse.serializer(), read("adr36-weight-composition-gain-mixed").replace("GAIN_MIXED", "SOMETHING_NEW"))
        assertEquals(CompositionVerdict.UNKNOWN, unknown.composition?.verdict)
        assertNotNull(w.composition)
        block(unknown, WeightDirection.LOSE)
        onNodeWithTag(CompositionTags.BLOCK, useUnmergedTree = true).assertDoesNotExist()
    }
}
