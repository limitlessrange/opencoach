package dev.opencoach.mobile.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.FactorKey
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.getOrNull
import dev.opencoach.mobile.api.HeartRatePoint
import dev.opencoach.mobile.api.StrengthExerciseDetail
import dev.opencoach.mobile.api.WorkoutHeartRate
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.WorkoutText
import dev.opencoach.mobile.ui.screens.workouts.HR_TICK_TAG
import dev.opencoach.mobile.ui.screens.workouts.HeartRateChart
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.state.DaysBrowser
import dev.opencoach.mobile.text.StrengthText
import dev.opencoach.mobile.ui.screens.days.DayDetail
import dev.opencoach.mobile.ui.screens.days.nightTag
import dev.opencoach.mobile.ui.screens.strength.STRENGTH_BAR_CHART_TAG
import dev.opencoach.mobile.ui.screens.strength.STRENGTH_BAR_END_TAG
import dev.opencoach.mobile.ui.screens.strength.STRENGTH_LINE_CHART_TAG
import dev.opencoach.mobile.ui.screens.strength.STRENGTH_LINE_END_TAG
import dev.opencoach.mobile.ui.screens.strength.StrengthExerciseScreen
import dev.opencoach.mobile.ui.screens.strength.TopScale
import dev.opencoach.mobile.ui.screens.strength.volumeEndFrac
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Fix round C of #327 / #323, the charts (C1 Nights, C2 the end labels of the strength charts): measured boxes at the largest text size on the narrowest
 * phone (320) and on 393, and at the default size where the picture must stay as it was. The fixtures are the ADR's (`adr-strength-exercise`, the morning
 * status with its history).
 */
@OptIn(ExperimentalTestApi::class)
class LargeTextChartsUiTest {
    private val ax5 = PlatformA11y.Ax5
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val out = File(System.getProperty("gc.out") ?: "build/snapshots", "large-text-charts")

    private fun ComposeUiTest.node(tag: String): SemanticsNode = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().single()
    private fun ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.shoot(name: String) {
        waitForIdle()
        val png = org.jetbrains.skia.Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)
        val file = File(out, "$name.png")
        file.parentFile.mkdirs()
        file.writeBytes(requireNotNull(png) { "png of $name" }.bytes)
        assertTrue(file.length() > 5_000, "$name has content")
    }

    // ---- C1: Nights of a day (review 3) ----

    private fun nights(width: Int, a11y: PlatformA11y?, then: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 9000) {
        setContent {
            PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}, a11y = a11y) { h ->
                val scope = rememberCoroutineScope()
                val browser = remember { DaysBrowser(scope, h.stores.api) }
                LaunchedEffect(browser) { browser.start() }
                DayDetail(browser, null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { has(nightTag("name", FactorKey.BODY_BATTERY)) }
        waitForIdle()
        then()
    }

    @Test
    fun `a night of the day detail at AX5 has its number and its place under its name, and the name has the line's width`() {
        for (w in listOf(320, 393)) nights(w, ax5) {
            // Laid-out boxes, not the part of them the scroll window shows (the page is longer than the window).
            fun box(part: String) = node(nightTag(part, FactorKey.BODY_BATTERY)).let { n -> androidx.compose.ui.geometry.Rect(n.positionInRoot, androidx.compose.ui.geometry.Size(n.size.width.toFloat(), n.size.height.toFloat())) }
            val name = box("name")
            val value = box("value")
            val place = box("place")
            assertTrue(value.top >= name.bottom - 1f, "$w: the number ($value) stands under the name ($name)")
            assertTrue(place.top >= value.bottom - 1f, "$w: the place ($place) stands under the number ($value)")
            // The line is the width less the page's 16 and the panel's 16 on both sides; the name has all of it but its mark and the 8 before the name.
            assertTrue(name.width >= (w - 64f) * 0.7f, "$w: the name is as wide as the line: ${name.width} of ${w - 64f}")
            shoot("nights-ax5-$w")
        }
    }

    // ---- C4: axis labels (design review S5) ----

    private fun hrChart(width: Int, a11y: PlatformA11y?, then: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 1200) {
        val hr = WorkoutHeartRate(points = (0..40).map { HeartRatePoint(it * 30.0, 110.0 + (it % 7) * 4) }, sampleCount = 41)
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { HeartRateChart(hr, WorkoutText.hrScale(hr, 1200.0), "Piek 142", { "$it min" }) }
            }
        }
        waitForIdle()
        then()
    }

    /** The drawn text of each minute label, from its left to its right, in px (density 1). */
    private fun ComposeUiTest.tickSpans(): List<Pair<Float, Float>> = onAllNodesWithTag(HR_TICK_TAG, useUnmergedTree = true).fetchSemanticsNodes().map { n ->
        val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        val l = out.first()
        n.positionInRoot.x + l.getLineLeft(0) to n.positionInRoot.x + l.getLineRight(0)
    }.sortedBy { it.first }

    @Test
    fun `the minute labels under the heart rate chart keep 8 points between them at AX5 and all five stand at the default size`() {
        hrChart(393, null) { assertEquals(5, tickSpans().size, "default: 0, 5, 10, 15, 20 min all drawn") }
        for (w in listOf(320, 393)) hrChart(w, ax5) {
            val spans = tickSpans()
            assertTrue(spans.size in 2..5 && spans.first().first < 1f, "$w AX5: the first stays, the crowded ones may be left out: $spans")
            spans.zipWithNext().forEach { (a, b) -> assertTrue(b.first - a.second >= 8f - 0.5f, "$w AX5: $a and $b are less than 8 apart") }
        }
    }

    // ---- C5: weight composition, name and change (design review S11) ----

    private fun composition(width: Int, a11y: PlatformA11y?, then: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 4000) {
        val w: dev.opencoach.mobile.api.WeightResponse = ApiJson.decodeFromString(File(fixtures, "adr36-weight-composition-gain-mixed.json").readText())
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { dev.opencoach.mobile.ui.screens.today.WeightCompositionBlock(w, null) }
            }
        }
        waitUntil(timeoutMillis = 10_000) { has(dev.opencoach.mobile.ui.screens.today.CompositionChartTags.FAT) }
        waitForIdle()
        then()
    }

    @Test
    fun `the change of a weight composition chart stands under its name at AX5 on the left, and beside it at the default size`() {
        val tags = dev.opencoach.mobile.ui.screens.today.CompositionChartTags
        composition(393, null) {
            val col = node(tags.FAT).positionInRoot
            val change = node(tags.change(dev.opencoach.mobile.text.CompositionKind.FAT))
            assertEquals(col.y, change.positionInRoot.y, 1f, "default: the change is on the name's line")
        }
        for (w in listOf(320, 393)) composition(w, ax5) {
            val col = node(tags.FAT).positionInRoot
            val change = node(tags.change(dev.opencoach.mobile.text.CompositionKind.FAT))
            assertTrue(change.positionInRoot.y >= col.y + change.size.height * 0.9f, "$w AX5: the change (${change.positionInRoot}) is under the name (column at $col)")
            assertEquals(col.x, change.positionInRoot.x, 1f, "$w AX5: the change starts at the name's left edge")
            val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>().also { change.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }
            // The key's size at AX5 is 24 (owner 2026-12-25), the legend under the charts; `chart` stays 17 there.
            assertEquals(24f, out.first().layoutInput.style.fontSize.value, 0.01f, "$w AX5: the change is in the key's size, as the legend under the charts")
        }
    }

    // ---- C2: the end label of the strength charts (review 4) ----

    private val detail: StrengthExerciseDetail get() = ApiJson.decodeFromString(File(fixtures, "adr-strength-exercise.json").readText())

    private fun exercise(width: Int, a11y: PlatformA11y?, body: String? = null, then: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 4000) {
        setContent {
            PageHost(if (body == null) mutableMapOf() else mutableMapOf("/api/strength/exercises/BENCH_PRESS.DUMBBELL_BENCH_PRESS" to body), mutableListOf(), emptyMap(), {}, a11y = a11y) { h -> StrengthExerciseScreen(h.stores.strength, "BENCH_PRESS.DUMBBELL_BENCH_PRESS", {}) }
        }
        waitUntil(timeoutMillis = 10_000) { has(STRENGTH_LINE_END_TAG) && has(STRENGTH_BAR_END_TAG) }
        waitForIdle()
        then()
    }

    @Test
    fun `the end labels of the two strength charts are level with their last value and inside the chart at the default size, at xxxl and at AX5`() {
        val top = StrengthText.topChart(detail) ?: error("a top chart in the fixture")
        val volume = StrengthText.volumeChart(detail) ?: error("a volume chart in the fixture")
        val topFrac = TopScale(top).frac(top.last)
        val volumeFrac = volumeEndFrac(volume)
        for (w in listOf(320, 393)) for (a in listOf(null, dev.opencoach.mobile.ui.snapshot.XxxLarge, ax5)) exercise(w, a) {
            for ((chartTag, endTag, frac) in listOf(Triple(STRENGTH_LINE_CHART_TAG, STRENGTH_LINE_END_TAG, topFrac), Triple(STRENGTH_BAR_CHART_TAG, STRENGTH_BAR_END_TAG, volumeFrac))) {
                val chart = node(chartTag).boundsInRoot
                val label = node(endTag).boundsInRoot
                // The room of a label is 18 high at least (the usual size's own rule: its text is a little less high, so it stands a hair above its dot there).
                val room = maxOf(18f, label.height)
                val want = chart.top + (frac * chart.height - room / 2).coerceIn(0f, chart.height - room) + label.height / 2
                assertEquals(want, label.center.y, 0.5f, "$w $a $endTag: level with its value ($want), inside $chart")
                assertTrue(label.top >= chart.top - 0.5f && label.bottom <= chart.bottom + 0.5f, "$w $a $endTag: $label inside $chart")
                assertEquals(chart.right, label.right, 1f, "$w $a $endTag: at the chart's right edge")
                // Beside the data, not over it: the plot ends where the label's room begins, and at AX5 there are 12 between them (the now mark, the cap of a bar).
                val plot = node("$chartTag.plot").boundsInRoot
                assertTrue(label.left >= plot.right - 0.5f + (if (a == ax5) 12f else 0f), "$w $a $endTag: the label ($label) stands right of the plot ($plot)")
            }
            if (a == ax5) shoot("strength-end-labels-ax5-$w")
        }
    }

    /** D4: the ADR fixture's last volume is its highest, so its label stands at the top and an offset of 0 passes; with the last session at half, the label stands level with its bar. */
    @Test
    fun `the end label of the volume bars is level with its bar when the last session is half the highest, at the default size and at AX5`() {
        val raw = File(fixtures, "adr-strength-exercise.json").readText()
        assertTrue(raw.contains("\"volumeKg\": 648.0"), "the fixture's last volume")
        val half = raw.replace("\"volumeKg\": 648.0", "\"volumeKg\": 324.0")
        val volume = StrengthText.volumeChart(ApiJson.decodeFromString<StrengthExerciseDetail>(half)) ?: error("a volume chart")
        val frac = volumeEndFrac(volume)
        assertTrue(frac > 0.4f, "the last bar is low: $frac")
        for (w in listOf(320, 393)) for (a in listOf(null, ax5)) exercise(w, a, half) {
            val chart = node(STRENGTH_BAR_CHART_TAG).boundsInRoot
            val label = node(STRENGTH_BAR_END_TAG).boundsInRoot
            val room = maxOf(18f, label.height)
            val want = chart.top + (frac * chart.height - room / 2).coerceIn(0f, chart.height - room) + label.height / 2
            assertEquals(want, label.center.y, 0.5f, "$w $a: level with the low last bar ($want), inside $chart")
            assertTrue(label.center.y > chart.top + chart.height * 0.3f, "$w $a: not at the top of the chart")
        }
    }

    /**
     * E11 (re-check 2c): the gutter of the strength charts is `max(46, label)`. With the fixture's "648 kg" it stays the 46 of the drawing, with a volume of
     * "1.260 kg" the label and the plot do not overlap and the plot gives the label exactly what it needs, no more (the plot is no narrower than that).
     */
    @Test
    fun `the gutter of the volume chart is 46 for 648 kg and follows the label of 1260 kg without overlap, at the default size`() {
        val raw = File(fixtures, "adr-strength-exercise.json").readText()
        assertTrue(raw.contains("\"volumeKg\": 648.0"), "the fixture's last volume")
        val big = raw.replace("\"volumeKg\": 648.0", "\"volumeKg\": 1260.0")
        for (w in listOf(320, 393)) {
            exercise(w, null) {
                val chart = node(STRENGTH_BAR_CHART_TAG)
                val d = chart.layoutInfo.density.density
                val plot = node("$STRENGTH_BAR_CHART_TAG.plot").boundsInRoot
                val label = node(STRENGTH_BAR_END_TAG).boundsInRoot
                assertTrue(label.width <= 46f * d, "$w: '648 kg' fits the 46 gutter (${label.width})")
                assertEquals(46f * d, chart.boundsInRoot.right - plot.right, 0.5f, "$w: 648 kg: the gutter is 46")
            }
            exercise(w, null, big) {
                val chart = node(STRENGTH_BAR_CHART_TAG)
                val d = chart.layoutInfo.density.density
                val plot = node("$STRENGTH_BAR_CHART_TAG.plot").boundsInRoot
                val label = node(STRENGTH_BAR_END_TAG).boundsInRoot
                assertTrue(label.left >= plot.right - 0.5f, "$w: the label ($label) does not overlap the plot ($plot)")
                assertEquals(maxOf(46f * d, label.width), chart.boundsInRoot.right - plot.right, 1f, "$w: 1.260 kg: the gutter is the label's width (at least 46), not more")
            }
        }
    }

    // ---- C4: the headings of the slope chart ("ochtend 1" and "ochtend 2" touched at 320 AX5) ----

    @Test
    fun `at AX5 the headings of the slope chart keep 8 apart and each word stays whole`() {
        for (w in listOf(320, 393)) runDesktopComposeUiTest(w, 1600) {
            val row = dev.opencoach.mobile.ui.screens.workouts.SlopePlotRow(dev.opencoach.mobile.ui.components.Metric.RHR, "Rusthartslag", 58.0, 60.0, 59.0, false, 55.0, 65.0)
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = ax5) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) {
                        dev.opencoach.mobile.ui.screens.workouts.SlopePlot(listOf(row), "voor", "ochtend 1", "ochtend 2", { it?.toString() ?: "-" }, "x")
                    }
                }
            }
            waitForIdle()
            val heads = (0..2).map { onAllNodesWithTag(dev.opencoach.mobile.ui.screens.workouts.slopeHeadTag(it), useUnmergedTree = true).fetchSemanticsNodes().single() }
            heads.zipWithNext().forEach { (a, b) ->
                val gap = b.positionInRoot.x - (a.positionInRoot.x + a.size.width)
                assertTrue(gap >= 8f - 0.5f, "$w: two headings keep 8 apart (${gap})")
            }
            heads.forEach { n ->
                val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
                val l = checkNotNull(out.firstOrNull())
                assertTrue(!l.didOverflowWidth, "$w: a heading is not wider than its room")
                // A word is never split: each line is a whole word of the text.
                val words = l.layoutInput.text.text.split(' ')
                val lines = (0 until l.lineCount).map { l.layoutInput.text.text.substring(l.getLineStart(it), l.getLineEnd(it)).trim() }
                assertTrue(lines.all { ln -> ln.split(' ').all { it in words } }, "$w: lines $lines are whole words of $words")
            }
        }
    }
}
