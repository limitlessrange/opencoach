package dev.opencoach.mobile.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcColors

// The chart grammar of design v2 §8: "your normal" band behind the data (band fill + edges: dashed 1 pt, solid 2 pt
// under Increase Contrast), today = the only big mark in the metric shape with an ink pill, earlier days small marks,
// labels in place. Text is always a composable over the canvas (Dynamic Type), never drawn at a fixed size.

/** The edge of a "je normaal" band (v5 §6.4): 1 pt dashed in the metric hue; solid 2 pt in Increase Contrast. A pure decision, tested. */
data class BandEdge(val color: Color, val widthDp: Float, val dashed: Boolean)

fun bandEdge(c: GcColors, hue: Color): BandEdge = if (c.highContrast) BandEdge(hue, 2f, false) else BandEdge(hue, 1f, true)

/** The band fill and its two edges between y(low) and y(high). */
fun DrawScope.drawNormalBand(c: GcColors, top: Float, bottom: Float, left: Float = 0f, right: Float = size.width, tint: Color = c.surface2, edgeColor: Color = c.edge) {
    // v5 §6.4: "je normaal" is the metric's own `<m>-tint` (callers pass it) with 1 pt dashed edges in the metric hue `<m>` ([edgeColor]);
    // solid 2 pt in Increase Contrast. Neutral `surface2` and `edge` when no metric owns the band.
    drawRect(tint, Offset(left, top), Size(right - left, bottom - top))
    val e = bandEdge(c, edgeColor)
    val effect = if (e.dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) else null
    drawLine(e.color, Offset(left, top), Offset(right, top), e.widthDp.dp.toPx(), pathEffect = effect)
    drawLine(e.color, Offset(left, bottom), Offset(right, bottom), e.widthDp.dp.toPx(), pathEffect = effect)
}

/** The y-domain that shows all values and the band with a little air. */
private fun domain(values: List<Double?>, low: Double?, high: Double?): Pair<Double, Double> {
    val all = values.filterNotNull() + listOfNotNull(low, high)
    if (all.isEmpty()) return 0.0 to 1.0
    val min = all.min()
    val max = all.max()
    val pad = ((max - min).takeIf { it > 0 } ?: 1.0) * 0.15
    return (min - pad) to (max + pad)
}

/**
 * The mini band chart in a readout quadrant: 7 nights as a line, the band behind, today's point in the metric shape.
 * Decorative for VoiceOver: the readout's text carries the meaning.
 */
@Composable
fun MiniBandChart(metric: Metric, values: List<Double?>, low: Double?, high: Double?, modifier: Modifier = Modifier, height: Dp = 34.dp) {
    val c = Gc.colors
    val color = metric.color(c)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val (dMin, dMax) = domain(values, low, high)
        fun y(v: Double) = (size.height - (v - dMin) / (dMax - dMin) * size.height).toFloat()
        val markSize = 7.dp.toPx()
        val inset = markSize
        val w = size.width - inset
        if (low != null && high != null) drawNormalBand(c, y(high), y(low), 0f, size.width, metric.tint(c), metric.color(c))
        val pts = values.mapIndexedNotNull { i, v -> v?.let { Offset(if (values.size <= 1) w else i * w / (values.size - 1), y(it)) } }
        if (pts.size >= 2) {
            val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
            drawPath(path, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
        }
        values.lastOrNull()?.let { drawMetricShape(metric, Offset(w, y(it)), markSize, color) }
    }
}

/** "Wat zie je?" (§7): hair rule, bold 13, at most three sentences in ink2, an optional key with real marks. */
@Composable
fun WatZieJe(title: String, text: String, modifier: Modifier = Modifier, key: List<Pair<Metric, String>> = emptyList()) {
    Column(modifier.fillMaxWidth()) {
        Hairline()
        Text(title, style = dev.opencoach.mobile.ui.theme.headingOverText(), color = Gc.colors.ink, modifier = Modifier.padding(top = Gc.spacing.s12))
        Text(text, style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.padding(top = 4.dp))
        if (key.isNotEmpty()) {
            // At an accessibility size the keys stand under each other and a mark at the first line of its label (C20); a label that wrapped had it in the middle.
            if (Gc.a11y.accessibilitySize) Column(Modifier.padding(top = Gc.spacing.s8), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                key.forEach { (m, label) ->
                    Row(Modifier.testTag(KEY_ROW_TAG), verticalAlignment = Alignment.Top) {
                        MetricMark(m, Modifier.atFirstLine(Gc.type.footnote, 12.dp))
                        Text(" $label", style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.weight(1f).testTag(KEY_LABEL_TAG))
                    }
                }
            } else Row(Modifier.padding(top = Gc.spacing.s8), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
                key.forEach { (m, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MetricMark(m); Text(" $label", style = Gc.type.footnote, color = Gc.colors.ink2)
                    }
                }
            }
        }
    }
}

/** Test tag of a [BandStrip] (V5-2 §15.3: the Herstel page has none; Alle cijfers keeps its rows). */
const val BAND_STRIP_TAG = "band.strip"
const val KEY_ROW_TAG = "watzie.key.row"
const val KEY_LABEL_TAG = "watzie.key.label"

/**
 * BandStrip (inside a BandRow): a shared scale, the band with solid edges, a marker in the metric shape at the value.
 */
@Composable
fun BandStrip(metric: Metric, value: Double?, low: Double?, high: Double?, scaleMin: Double, scaleMax: Double, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val color = metric.color(c)
    Canvas(modifier.fillMaxWidth().height(16.dp).testTag(BAND_STRIP_TAG)) {
        fun x(v: Double) = ((v - scaleMin) / (scaleMax - scaleMin)).coerceIn(0.0, 1.0).toFloat() * size.width
        val mid = size.height / 2
        drawLine(c.hair, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
        if (low != null && high != null) {
            drawRect(metric.tint(c), Offset(x(low), 2.dp.toPx()), Size(x(high) - x(low), size.height - 4.dp.toPx()))
            val ew = if (c.highContrast) 2.dp.toPx() else 1.dp.toPx()
            drawLine(c.edge, Offset(x(low), 2.dp.toPx()), Offset(x(low), size.height - 2.dp.toPx()), ew)
            drawLine(c.edge, Offset(x(high), 2.dp.toPx()), Offset(x(high), size.height - 2.dp.toPx()), ew)
        }
        if (value != null) drawMetricShape(metric, Offset(x(value), mid), 10.dp.toPx(), color, ringColor = c.surface)
    }
}

/**
 * BandRow (§7): label with mark and value + unit; the band strip; arrow + word; "19,2 van 30 punten" on the right.
 */
@Composable
fun BandRow(
    metric: Metric,
    label: String,
    value: String,
    unit: String?,
    strip: @Composable () -> Unit,
    word: String,
    arrow: Int,
    points: String?,
    modifier: Modifier = Modifier,
) {
    val c = Gc.colors
    // Not merged here: the receipt's button around it is, and a merged part inside a merged part is a second stop with the same words on iOS (#304).
    // At an accessibility size the value stands under the name, and the points under the word (#327): beside them the name and the word were a column of one word.
    val ax = Gc.a11y.accessibilitySize
    Column(modifier.fillMaxWidth().padding(vertical = Gc.spacing.s8)) {
        if (ax) {
            Row(verticalAlignment = Alignment.Top) {
                MetricMark(metric, Modifier.atFirstLine(Gc.type.subhead, 12.dp))
                // A gap, no typed space: a name of two lines keeps one left edge (#323).
                Text(label, style = Gc.type.subhead, color = c.ink, modifier = Modifier.padding(start = 8.dp).weight(1f))
            }
            Numeral(value, unit, Gc.type.bodyStrong)
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            MetricMark(metric)
            Text(" $label", style = Gc.type.subhead, color = c.ink, modifier = Modifier.weight(1f))
            Numeral(value, unit, Gc.type.bodyStrong)
        }
        Box(Modifier.padding(vertical = 6.dp)) { strip() }
        if (ax) Column {
            Text("${arrowGlyph(arrow)} $word", style = Gc.type.footnote, color = c.ink2)
            if (points != null) Text(points, style = Gc.type.footnoteStrong, color = c.ink)
        } else Row {
            Text("${arrowGlyph(arrow)} $word", style = Gc.type.footnote, color = c.ink2, modifier = Modifier.weight(1f))
            if (points != null) Text(points, style = Gc.type.footnoteStrong, color = c.ink)
        }
    }
}

fun arrowGlyph(direction: Int): String = when {
    direction > 0 -> "▲"
    direction < 0 -> "▼"
    else -> "–"
}

/**
 * The caption line under a chart: its period ("14 nov – 20 nov") and its key (the legend), both `chartKey`, so both 24 at an accessibility size
 * (#330 14a). Beside each other while the text is not large; at an accessibility size the period stands above the key, because they no longer fit one line
 * (owner, 2026-12-25). [periodModifier] carries what the caller gave the period (drawn only, a tag).
 */
@Composable
fun PeriodAndKey(period: String, modifier: Modifier = Modifier, periodModifier: Modifier = Modifier, key: @Composable () -> Unit) {
    val c = Gc.colors
    if (Gc.a11y.accessibilitySize) Column(modifier) {
        Text(period, style = Gc.type.chartKey, color = c.ink2, modifier = periodModifier)
        key()
    } else Row(modifier) {
        Text(period, style = Gc.type.chartKey, color = c.ink2, modifier = periodModifier.weight(1f))
        key()
    }
}

data class ChartPoint(val value: Double?)

/**
 * ExplainedChart (§7, §8): range control (7 d · 4 w · 3 m · 1 j) → takeaway → band line chart (nightly marks, a 2.5 pt
 * 7-day average line, today's big mark with an ink pill, "jouw normaal" labelled in place) → "Wat zie je?".
 * Draws in once, left to right (≤ 300 ms); not under Reduce Motion. [a11y] is all VoiceOver says of the chart: what neither the heading nor
 * the takeaway says, null = nothing.
 */
@Composable
fun ExplainedChart(
    metric: Metric,
    ranges: List<String>,
    selectedRange: Int,
    onRange: (Int) -> Unit,
    takeaway: String,
    points: List<ChartPoint>,
    low: Double?,
    high: Double?,
    normalLabel: String?,
    todayPill: String,
    a11y: String?,
    watZieJeTitle: String?,
    watZieJe: String?,
    modifier: Modifier = Modifier,
    height: Dp = 160.dp,
) {
    val c = Gc.colors
    val color = metric.color(c)
    val reduced = Gc.motion.reduced
    val progress = remember(points) { Animatable(if (reduced) 1f else 0f) }
    val drawIn = Gc.motion.drawIn
    LaunchedEffect(progress) { if (progress.value < 1f) progress.animateTo(1f, tween(drawIn)) }
    Column(modifier.fillMaxWidth()) {
        Segmented(ranges, selectedRange, onRange, minHeight = 36.dp)
        Text(takeaway, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.padding(top = Gc.spacing.s16, bottom = Gc.spacing.s12))
        BoxWithConstraints(Modifier.fillMaxWidth().height(height).clearAndSetSemantics { if (a11y != null) contentDescription = a11y }) {
            val widthPx = constraints.maxWidth.toFloat()
            val heightPx = constraints.maxHeight.toFloat()
            val values = points.map { it.value }
            val (dMin, dMax) = domain(values, low, high)
            val pillRoom = 28f * (heightPx / height.value).coerceAtLeast(1f)
            val plotTop = pillRoom
            fun y(v: Double) = (plotTop + (heightPx - plotTop) * (1 - (v - dMin) / (dMax - dMin))).toFloat()
            val right = widthPx - 12f
            fun x(i: Int) = if (points.size <= 1) right else i * right / (points.size - 1)
            Canvas(Modifier.fillMaxWidth().height(height)) {
                if (low != null && high != null) drawNormalBand(c, y(high), y(low), tint = metric.tint(c), edgeColor = metric.color(c))
                clipRect(right = size.width * progress.value) {
                    // Earlier nights: small marks at 50 %.
                    values.forEachIndexed { i, v -> if (v != null && i < values.lastIndex) drawMetricShape(metric, Offset(x(i), y(v)), 5.dp.toPx(), color.copy(alpha = 0.5f)) }
                    // 7-day average line (2.5 pt).
                    val avg = values.indices.map { i -> values.subList(maxOf(0, i - 6), i + 1).filterNotNull().takeIf { it.isNotEmpty() }?.average() }
                    val path = Path()
                    var started = false
                    avg.forEachIndexed { i, a -> if (a != null) { if (!started) path.moveTo(x(i), y(a)) else path.lineTo(x(i), y(a)); started = true } }
                    drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                }
                values.lastOrNull()?.let { v ->
                    val p = Offset(x(values.lastIndex), y(v))
                    drawLine(c.ink, Offset(p.x, plotTop - 4.dp.toPx()), p, 1.dp.toPx())
                    drawMetricShape(metric, p, 12.dp.toPx(), color, ringColor = c.surface)
                }
            }
            if (normalLabel != null && low != null && high != null) {
                Text(normalLabel, style = Gc.type.chart, color = c.ink3, modifier = Modifier.offset(x = 4.dp, y = with(androidx.compose.ui.platform.LocalDensity.current) { y(high).toDp() + 2.dp }))
            }
            Box(Modifier.align(Alignment.TopEnd).clip(dev.opencoach.mobile.ui.theme.lineCapsule(Gc.type.caption, 3.dp)).background(c.ink).padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text(todayPill, style = Gc.type.caption, color = c.surface)
            }
        }
        if (watZieJeTitle != null && watZieJe != null) WatZieJe(watZieJeTitle, watZieJe, Modifier.padding(top = Gc.spacing.s16))
    }
}

/** One part of the readiness receipt. */
data class SlotPart(val metric: Metric, val label: String, val points: Double?, val max: Double, val pointsText: String)

/**
 * SlotBar (§7 ReadinessReceipt, must-fix 7): the written sum, 5 slots (width ∝ max, filled ∝ points in the metric
 * colour, 2 pt gaps, empty = band + hair inset), shape + points under each slot, then "Samen 66 van 100" under a 2 pt
 * ink rule. VoiceOver reads the written sum.
 */
@Composable
fun SlotBar(parts: List<SlotPart>, writtenSum: String, together: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val total = parts.sumOf { it.max }
    Column(modifier.fillMaxWidth()) {
        Text(writtenSum, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(bottom = Gc.spacing.s12))
        Canvas(Modifier.fillMaxWidth().height(22.dp)) {
            val gap = 2.dp.toPx()
            val usable = size.width - gap * (parts.size - 1)
            var x = 0f
            parts.forEach { p ->
                val w = (p.max / total * usable).toFloat()
                drawRect(c.surface2, Offset(x, 0f), Size(w, size.height))
                drawRect(c.hair, Offset(x + 0.5f, 0.5f), Size(w - 1f, size.height - 1f), style = Stroke(1f))
                val filled = ((p.points ?: 0.0) / p.max).coerceIn(0.0, 1.0).toFloat() * w
                drawRect(p.metric.color(c), Offset(x, 0f), Size(filled, size.height))
                x += w + gap
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            parts.forEach { p ->
                Row(Modifier.weight((p.max / total).toFloat()), verticalAlignment = Alignment.CenterVertically) {
                    MetricMark(p.metric, size = 8.dp)
                    Text(p.pointsText, style = Gc.type.caption, color = c.ink, modifier = Modifier.padding(start = 2.dp))
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().padding(top = Gc.spacing.s12).height(2.dp)) { drawRect(c.ink) }
        Text(together, style = Gc.type.bodyStrong, color = c.ink, modifier = Modifier.padding(top = Gc.spacing.s8))
    }
}

/**
 * EffectStrip (§7, must-fix 1): full width, real units, symmetric axis; "je normaal" band ±0.5 SD around 0; one dot per
 * session in the metric shape (beeswarm, never stacked); the mean as a 3 pt ink rule with an ink pill; axis words under.
 */
@Composable
fun EffectStrip(
    metric: Metric,
    sessions: List<Double>,
    mean: Double,
    halfBand: Double,
    meanPill: String,
    normalLabel: String,
    axisLower: String,
    axisNone: String,
    axisHigher: String,
    a11y: String,
    modifier: Modifier = Modifier,
) {
    val c = Gc.colors
    val color = metric.color(c)
    // v5 §6 effect strip: the "geen verschil" zone is `surface2` on `bg` and `surface` alike; other sessions hollow, mean 2 pt ink + its label.
    val band = c.surface2
    val extent = (sessions.map { kotlin.math.abs(it) } + kotlin.math.abs(mean) + halfBand).max() * 1.15
    Column(modifier.fillMaxWidth().spokenOnce(a11y)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(76.dp)) {
            val widthPx = constraints.maxWidth.toFloat()
            fun x(v: Double) = ((v + extent) / (2 * extent)).toFloat() * widthPx
            val density = androidx.compose.ui.platform.LocalDensity.current
            Canvas(Modifier.fillMaxWidth().height(76.dp)) {
                val mid = size.height * 0.62f
                drawRect(band, Offset(x(-halfBand), 18.dp.toPx()), Size(x(halfBand) - x(-halfBand), size.height - 22.dp.toPx()))
                drawLine(c.hair, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
                // Beeswarm: dots that would overlap move up/down in alternating rows.
                val r = 4.dp.toPx()
                val placed = mutableListOf<Offset>()
                sessions.sorted().forEach { v ->
                    var row = 0
                    var p: Offset
                    do {
                        val dy = ((row + 1) / 2) * (2 * r + 1) * (if (row % 2 == 0) 1 else -1)
                        p = Offset(x(v), mid + dy)
                        row++
                    } while (placed.any { (it - p).getDistance() < 2 * r } && row < 12)
                    placed += p
                    drawMetricShape(metric, p, 2 * r, color)
                }
                drawLine(c.ink, Offset(x(mean), 16.dp.toPx()), Offset(x(mean), size.height - 2.dp.toPx()), 2.dp.toPx())
            }
            Text(normalLabel, style = Gc.type.chart, color = c.ink3, textAlign = TextAlign.Center,
                modifier = Modifier.width(with(density) { (x(halfBand) - x(-halfBand)).toDp() }.coerceAtLeast(60.dp)).offset(x = with(density) { x(-halfBand).toDp() }, y = 18.dp))
            Text(meanPill, style = Gc.type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(640)), color = c.ink,
                modifier = Modifier.offset(x = with(density) { x(mean).toDp() } + 4.dp, y = 0.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(axisLower, style = Gc.type.caption, color = c.ink2, modifier = Modifier.weight(1f))
            Text(axisNone, style = Gc.type.caption, color = c.ink2, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Text(axisHigher, style = Gc.type.caption, color = c.ink2, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        }
    }
}

enum class SquareState { MARKED, SAME, BETTER, NONE }

/** TrendSquares (§7): 7 days; ink = marked, ink3 = hetzelfde, hollow ink ring = beter, band = no answer. */
@Composable
fun TrendSquares(days: List<SquareState>, a11y: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.width((days.size * 14).dp).height(12.dp).semantics { contentDescription = a11y }) {
        val s = 10.dp.toPx()
        days.forEachIndexed { i, d ->
            val o = Offset(i * 14.dp.toPx(), 1.dp.toPx())
            when (d) {
                SquareState.MARKED -> drawRect(c.ink, o, Size(s, s))
                SquareState.SAME -> drawRect(c.ink3, o, Size(s, s))
                SquareState.BETTER -> drawCircle(c.ink, s / 2 - 1f, o + Offset(s / 2, s / 2), style = Stroke(1.6.dp.toPx()))
                SquareState.NONE -> drawRect(c.surface2, o, Size(s, s))
            }
        }
    }
}
