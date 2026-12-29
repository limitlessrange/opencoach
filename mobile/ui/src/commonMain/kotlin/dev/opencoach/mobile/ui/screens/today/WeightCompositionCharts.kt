package dev.opencoach.mobile.ui.screens.today

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.text.ChartKey
import dev.opencoach.mobile.text.CompChart
import dev.opencoach.mobile.text.CompositionChart
import dev.opencoach.mobile.text.CompositionKind
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcColors

internal object CompositionChartTags {
    const val CHARTS = "weight.composition.charts"
    const val FAT = "weight.composition.chart.fat"
    const val MUSCLE = "weight.composition.chart.muscle"
    const val WATER = "weight.composition.chart.water"
    const val DATES = "weight.composition.chart.dates"
    const val LEGEND = "weight.composition.chart.legend"
    const val LEGEND_GAP = "weight.composition.chart.legend.gap"

    fun of(kind: CompositionKind): String = when (kind) {
        CompositionKind.FAT -> FAT
        CompositionKind.MUSCLE -> MUSCLE
        CompositionKind.WATER -> WATER
    }

    fun change(kind: CompositionKind): String = of(kind) + ".change"
    fun plot(kind: CompositionKind): String = of(kind) + ".plot"
}

/** ADR 0038 E4: the strokes of the plot, shared with the legend swatches so the key matches what it names. */
internal object CompositionPlotStyle {
    fun lineColor(c: GcColors): Color = c.weight
    fun startColor(c: GcColors): Color = c.edge
    fun dotColor(c: GcColors): Color = c.ink3
    val lineCap: StrokeCap = StrokeCap.Round
    val gapCap: StrokeCap = StrokeCap.Butt // F1: round caps would add 2 pt to every dash and close the gaps
    const val LINE_DP = 2f
    const val START_DP = 1f
    const val DOT_R_DP = 1.5f
    const val NOW_R_DP = 5f
    const val NOW_RING_DP = 1.5f
    const val DASH_ON_DP = 4f
    const val DASH_OFF_DP = 3f
}

/**
 * ADR 0038 E4-E8: the Vet, Spieren and Vocht charts under the readout lines. They have no semantics at all (the group clears them; the screen reader
 * has the merged TEXT node, which speaks the changes). Per chart a header row (title left, change right) and the plot; once under the last chart the
 * dates and the legend. All numbers and words come from [CompositionChart]; this only paints them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeightCompositionCharts(charts: List<CompChart>, key: ChartKey?, modifier: Modifier = Modifier) {
    if (charts.isEmpty()) return
    // 360 on a wide window, as the mini above them and as on the web (#182.3).
    val width = (if (LocalRegular.current) CompositionChart.WIDTH_WIDE else CompositionChart.WIDTH).dp
    Column(modifier.testTag(CompositionChartTags.CHARTS).clearAndSetSemantics { }) {
        charts.forEachIndexed { i, chart ->
            // D14: 12 between charts, so a header reads as its own chart's and not the previous plot's.
            Column(Modifier.padding(top = if (i == 0) 0.dp else 12.dp).width(width).testTag(CompositionChartTags.of(chart.kind))) {
                // E5: the title left (never wraps), the change takes the rest of the row, right-aligned, and wraps inside its own column.
                // Name and change are in the key's role (the same 12 as `chart` up to the accessibility sizes, 24 from there, like the legend under them), and at
                // an accessibility size the change stands under its name, left (side by side the two shared 320 pt and the change was at 17 above a legend at 24; S11).
                val changeStyle = Gc.type.chartKey.copy(fontWeight = FontWeight.SemiBold)
                if (Gc.a11y.accessibilitySize) Column {
                    Text(chart.title, style = Gc.type.chartKey, color = Gc.colors.ink2)
                    Text(chart.change, style = changeStyle, color = Gc.colors.ink, modifier = Modifier.testTag(CompositionChartTags.change(chart.kind)))
                } else Row(verticalAlignment = Alignment.Top) {
                    Text(chart.title, style = Gc.type.chartKey, color = Gc.colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        chart.change,
                        style = changeStyle,
                        color = Gc.colors.ink,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f).testTag(CompositionChartTags.change(chart.kind)),
                    )
                }
                Spacer(Modifier.height(4.dp))
                ChartPlot(chart, width, Modifier.testTag(CompositionChartTags.plot(chart.kind)))
            }
        }
        if (key != null) {
            val dates400 = Gc.type.chart.copy(fontWeight = FontWeight.Normal)
            // The legend's words are a key (24 at an accessibility size, owner 2026-12-25); the two dates are the plot's axis and stay `chart`.
            val key400 = Gc.type.chartKey.copy(fontWeight = FontWeight.Normal)
            // E7: the shared x-axis, written once, in a row as wide as the plot, one line each.
            Row(Modifier.padding(top = 4.dp).width(width).testTag(CompositionChartTags.DATES), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(key.dateFrom, style = dates400, color = Gc.colors.ink3, maxLines = 1, softWrap = false)
                Text(key.dateTo, style = dates400, color = Gc.colors.ink3, maxLines = 1, softWrap = false)
            }
            // E8: the legend; items wrap between items only; the swatches are the plot's own strokes.
            FlowRow(
                Modifier.padding(top = 8.dp).width(width).testTag(CompositionChartTags.LEGEND),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                LegendItem(key.line, key400, Modifier) { Swatch(SwatchKind.LINE) }
                LegendItem(key.dot, key400, Modifier) { Swatch(SwatchKind.DOT) }
                key.gap?.let { LegendItem(it, key400, Modifier.testTag(CompositionChartTags.LEGEND_GAP)) { Swatch(SwatchKind.GAP) } }
            }
        }
    }
}

@Composable
private fun LegendItem(text: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier, swatch: @Composable () -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        swatch()
        // At an accessibility size the words wrap inside the 280 of the plot (one line each below it).
        if (Gc.a11y.accessibilitySize) Text(text, style = style, color = Gc.colors.ink3) else Text(text, style = style, color = Gc.colors.ink3, maxLines = 1, softWrap = false)
    }
}

private enum class SwatchKind { LINE, DOT, GAP }

@Composable
private fun Swatch(kind: SwatchKind) {
    val c = Gc.colors
    // The sample grows with the legend's words at an accessibility size (gcIconSize, owner 2026-12-25): its box and its strokes; 1 at the usual size.
    val k = gcIconSize(1.dp).value
    when (kind) {
        SwatchKind.DOT -> Canvas(Modifier.width(gcIconSize(3.dp)).height(gcIconSize(3.dp))) { drawCircle(CompositionPlotStyle.dotColor(c), CompositionPlotStyle.DOT_R_DP.dp.toPx() * k, center) }
        SwatchKind.LINE -> Canvas(Modifier.width(gcIconSize(16.dp)).height(gcIconSize(2.dp))) {
            // Round caps reach 1 beyond the ends: the 16-wide swatch is the line from 1 to 15.
            drawLine(CompositionPlotStyle.lineColor(c), Offset(1.dp.toPx() * k, size.height / 2), Offset(size.width - 1.dp.toPx() * k, size.height / 2), CompositionPlotStyle.LINE_DP.dp.toPx() * k, cap = CompositionPlotStyle.lineCap)
        }
        SwatchKind.GAP -> Canvas(Modifier.width(gcIconSize(16.dp)).height(gcIconSize(2.dp))) {
            drawLine(
                CompositionPlotStyle.lineColor(c), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), CompositionPlotStyle.LINE_DP.dp.toPx() * k,
                cap = CompositionPlotStyle.gapCap, pathEffect = gapDash(k),
            )
        }
    }
}

private fun DrawScope.gapDash(k: Float) = PathEffect.dashPathEffect(floatArrayOf(CompositionPlotStyle.DASH_ON_DP.dp.toPx() * k, CompositionPlotStyle.DASH_OFF_DP.dp.toPx() * k))

@Composable
private fun ChartPlot(chart: CompChart, width: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.width(width).height(CompositionChart.HEIGHT.dp)) {
        val w = size.width.toDouble() / density
        val h = size.height.toDouble() / density
        fun at(day: Long, v: Double) = Offset((chart.x(day, w) * density).toFloat(), (chart.y(v, h) * density).toFloat())
        val lineColor = CompositionPlotStyle.lineColor(c)
        // 1. the start level, solid, across the plot.
        val startY = (chart.y(chart.start, h) * density).toFloat()
        drawLine(CompositionPlotStyle.startColor(c), Offset(0f, startY), Offset(size.width, startY), CompositionPlotStyle.START_DP.dp.toPx())
        // 2. the values.
        chart.thinned(w).forEach { drawCircle(CompositionPlotStyle.dotColor(c), CompositionPlotStyle.DOT_R_DP.dp.toPx(), at(it.day, it.value)) }
        // 3. the running average: solid runs as one path, gap segments dashed with butt caps.
        val solid = Path()
        var open = false
        chart.segments.forEach { s ->
            val a = at(s.from.day, s.from.value)
            val b = at(s.to.day, s.to.value)
            if (s.dashed) {
                open = false
                drawLine(lineColor, a, b, CompositionPlotStyle.LINE_DP.dp.toPx(), cap = CompositionPlotStyle.gapCap, pathEffect = gapDash(1f))
            } else {
                if (!open) solid.moveTo(a.x, a.y)
                solid.lineTo(b.x, b.y)
                open = true
            }
        }
        drawPath(solid, lineColor, style = Stroke(CompositionPlotStyle.LINE_DP.dp.toPx(), cap = CompositionPlotStyle.lineCap, join = StrokeJoin.Round))
        // 4. the now mark: r 5 in the line's colour with the ink ring, as WeightMini.
        val now = at(chart.now.day, chart.now.value)
        drawCircle(lineColor, CompositionPlotStyle.NOW_R_DP.dp.toPx(), now)
        drawCircle(c.ink, CompositionPlotStyle.NOW_R_DP.dp.toPx(), now, style = Stroke(CompositionPlotStyle.NOW_RING_DP.dp.toPx()))
    }
}
