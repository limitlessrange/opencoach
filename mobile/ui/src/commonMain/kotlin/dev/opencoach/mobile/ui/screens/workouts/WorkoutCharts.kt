package dev.opencoach.mobile.ui.screens.workouts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.Route
import dev.opencoach.mobile.api.WorkoutHeartRate
import dev.opencoach.mobile.text.HrScale
import dev.opencoach.mobile.text.RouteBreaks
import dev.opencoach.mobile.text.WorkoutText
import dev.opencoach.mobile.ui.components.Metric
import dev.opencoach.mobile.ui.components.MetricMark
import dev.opencoach.mobile.ui.components.drawMetricShape
import dev.opencoach.mobile.ui.components.drawNormalBand
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.widthAt
import dev.opencoach.mobile.ui.components.fittedTogether
import dev.opencoach.mobile.ui.components.markAlignment
import dev.opencoach.mobile.ui.theme.Gc

// The Trainingen charts (system.md §8.5 HR chart, §8.7 slope plot, ADR 0009 route line). Text is always a composable
// over the canvas (Dynamic Type); the canvases only draw marks, bands and lines.

/**
 * Heart rate over the session: 90–195-ish bpm (never from zero), zone 4–5 shaded in `band`, Z1–Z5 on the trailing edge,
 * the line in the workout colour (rhr), the peak as the only big mark with an ink pill, minutes under the axis. Out of the spoken tree
 * (#304): the takeaway above it and "Wat zie je?" under it say the lines, the zones and the peak.
 */
@Composable
fun HeartRateChart(
    hr: WorkoutHeartRate,
    scale: HrScale,
    peakPill: String,
    tickLabel: (Int) -> String,
    modifier: Modifier = Modifier,
) {
    val c = Gc.colors
    val density = LocalDensity.current
    val chartStyle = Gc.type.chart
    val lineH = with(density) { chartStyle.lineHeight.toDp() }
    val labelW = if (Gc.a11y.accessibilitySize) 44.dp else 26.dp
    val pillRoom = lineH + 12.dp
    val plotH = 150.dp
    val floors = hr.zones?.floors.orEmpty()
    val peak = WorkoutText.peak(hr.points)
    Column(modifier.fillMaxWidth().clearAndSetSemantics { }) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(pillRoom + plotH)) {
            val w = maxWidth
            val plotW = w - labelW - 4.dp
            fun xDp(t: Double): Dp = plotW * (t / scale.totalSeconds).toFloat().coerceIn(0f, 1f)
            fun yDp(b: Double): Dp = pillRoom + plotH * ((scale.high - b) / (scale.high - scale.low)).toFloat().coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxSize()) {
                val right = plotW.toPx()
                fun x(t: Double) = xDp(t).toPx()
                fun y(b: Double) = yDp(b).toPx()
                val top = pillRoom.toPx()
                val bottom = size.height
                // Zone 4 and 5: the hard minutes, shaded.
                floors.getOrNull(3)?.let { z4 -> drawRect(c.surface2, Offset(0f, top), Size(right, y(z4) - top)) }
                floors.forEach { f -> if (f != null && f > scale.low && f < scale.high) drawLine(c.hair, Offset(0f, y(f)), Offset(right, y(f)), 1.dp.toPx()) }
                drawLine(c.hair, Offset(0f, bottom - 0.5f), Offset(right, bottom - 0.5f), 1.dp.toPx())
                // The line; a gap in the samples (empty downsampling buckets) stays a gap.
                val pts = hr.points
                val gap = if (pts.size > 1) 4 * scale.totalSeconds / pts.size else Double.MAX_VALUE
                val path = Path()
                pts.forEachIndexed { i, p ->
                    if (i == 0 || p.t - pts[i - 1].t > gap) path.moveTo(x(p.t), y(p.bpm)) else path.lineTo(x(p.t), y(p.bpm))
                }
                drawPath(path, c.rhr, style = Stroke(1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (peak != null) {
                    val p = Offset(x(peak.t), y(peak.bpm))
                    drawLine(c.ink, Offset(p.x, top - 4.dp.toPx()), p, 1.dp.toPx())
                    drawMetricShape(Metric.RHR, p, 11.dp.toPx(), c.rhr, ringColor = c.surface)
                }
            }
            // Z1–Z5 on the trailing edge, centred in each zone's band.
            for (i in 0 until 5) {
                val lo = floors.getOrNull(i) ?: continue
                val hi = floors.getOrNull(i + 1) ?: scale.high
                if (lo >= scale.high) continue
                val mid = (maxOf(lo, scale.low) + minOf(hi, scale.high)) / 2
                Text(
                    "Z${i + 1}", style = chartStyle, color = if (i >= 3) c.ink2 else c.ink3,
                    modifier = Modifier.offset(x = w - labelW, y = yDp(mid) - lineH / 2).width(labelW), textAlign = TextAlign.End,
                )
            }
            if (peak != null) {
                val pillW = if (Gc.a11y.accessibilitySize) 180.dp else 110.dp
                val px = (xDp(peak.t) - pillW / 2).coerceIn(0.dp, (plotW - pillW).coerceAtLeast(0.dp))
                Box(Modifier.offset(x = px).width(pillW), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.clip(Gc.shapes.capsule).background(c.ink).padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text(peakPill, style = Gc.type.caption.copy(fontSize = chartStyle.fontSize, lineHeight = chartStyle.lineHeight), color = c.surface, maxLines = 1)
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(lineH + 4.dp)) {
            val plotW = maxWidth - labelW - 4.dp
            val labelBox = 64.dp
            val measurer = androidx.compose.ui.text.rememberTextMeasurer()
            // A label closer than 8 pt to the one before it is left out (large text: "0 min" and "15 min" overlapped, #323 S5).
            fun boxLeft(m: Int, first: Boolean): Dp = if (first) 0.dp else (plotW * (m * 60 / scale.totalSeconds).toFloat().coerceIn(0f, 1f) - labelBox / 2).coerceAtMost(maxWidth - labelBox)
            val spans = scale.tickMinutes.mapIndexed { i, m ->
                val textW = with(density) { measurer.widthAt(tickLabel(m), chartStyle, 1f).toDp() }.coerceAtMost(labelBox)
                // The first label is left aligned, the others centred in their box of 64.
                val left = if (i == 0) 0.dp else boxLeft(m, false) + (labelBox - textW) / 2
                dev.opencoach.mobile.text.AxisLabels.Span(left.value, textW.value)
            }
            val shown = dev.opencoach.mobile.text.AxisLabels.shown(spans)
            scale.tickMinutes.forEachIndexed { i, m ->
                if (!shown[i]) return@forEachIndexed
                val x = plotW * (m * 60 / scale.totalSeconds).toFloat().coerceIn(0f, 1f)
                val first = i == 0
                Text(
                    tickLabel(m), style = chartStyle, color = c.ink3, maxLines = 1,
                    textAlign = if (first) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp).offset(x = if (first) 0.dp else (x - labelBox / 2).coerceAtMost(maxWidth - labelBox)).width(labelBox).testTag(HR_TICK_TAG),
                )
            }
        }
    }
}

/** The tag of every minute label under the heart rate chart. */
const val HR_TICK_TAG = "workout.hr.tick"
fun slopeHeadTag(i: Int) = "workout.slope.head.$i"

/** The name of a slope row, at an accessibility size only. */
const val SLOPE_NAME_TAG = "workout.slope.name"

/** One measurement row of the slope plot. */
data class SlopePlotRow(
    val metric: Metric,
    val label: String,
    val before: Double?,
    val morning1: Double?,
    val morning2: Double?,
    val morning2Pending: Boolean,
    val low: Double?,
    val high: Double?,
)

/**
 * Slope plot (§8.7): one row per measurement with its own band; "voor" (small mark) → "ochtend 1" (dashed line, big
 * mark) → "ochtend 2" (hollow dashed circle until it exists). Values are labelled next to the marks; the row label
 * starts with the metric shape. At accessibility sizes the label moves above its plot.
 */
@Composable
fun SlopePlot(
    rows: List<SlopePlotRow>,
    colBefore: String,
    colMorning1: String,
    colMorning2: String,
    format: (Double?) -> String,
    a11y: String,
    modifier: Modifier = Modifier,
) {
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    val density = LocalDensity.current
    val chartStyle = Gc.type.chart
    val lineH = with(density) { chartStyle.lineHeight.toDp() }
    val xs = listOf(0.24f, 0.6f, 0.92f)
    val labelWeight = 0.32f
    val rowH = if (ax) lineH * 2.6f else 48.dp

    @Composable
    fun header(mod: Modifier) {
        // Each column header owns the room up to halfway to its neighbours, so they never run into each other: "voor"
        // and "ochtend 1" centred over their marks (wrapping to a second line when narrow, e.g. "(zo)"), "ochtend 2"
        // in the last stretch, flush with the plot's end.
        BoxWithConstraints(mod.padding(bottom = 4.dp)) {
            val w = maxWidth
            val labels = listOf(colBefore, colMorning1, colMorning2)
            val spans = labels.indices.map { i ->
                val left = if (i == 0) 0f else (xs[i - 1] + xs[i]) / 2
                val right = if (i == labels.lastIndex) 1f else (xs[i] + xs[i + 1]) / 2
                if (i == labels.lastIndex) left to right else minOf(xs[i] - left, right - xs[i]).let { half -> xs[i] - half to xs[i] + half }
            }
            // At an accessibility size a header keeps 4 pt off each neighbour: two headers of "ochtend" stood side by side with no gap and read as one word (C4).
            val gap = if (ax) 4.dp else 0.dp
            // The three headers have one size: the one at which their longest word fits the narrowest stretch.
            val headStyle = fittedTogether(labels.flatMap { it.split(' ') }, chartStyle, spans.minOf { (from, to) -> w * (to - from) } - gap * 2)
            labels.forEachIndexed { i, s ->
                val last = i == labels.lastIndex
                val (from, to) = spans[i]
                Text(
                    s, style = headStyle, color = if (last) c.ink3 else c.ink2, textAlign = if (last) TextAlign.End else TextAlign.Center,
                    modifier = Modifier.offset(x = w * from + gap).width((w * (to - from) - gap * 2).coerceAtLeast(0.dp)).testTag(slopeHeadTag(i)),
                )
            }
        }
    }

    @Composable
    fun plot(r: SlopePlotRow, mod: Modifier) {
        BoxWithConstraints(mod.height(rowH)) {
            val w = maxWidth
            val values = listOfNotNull(r.before, r.morning1, r.morning2, r.low, r.high)
            val lo = values.minOrNull() ?: 0.0
            val hi = values.maxOrNull() ?: 1.0
            val pad = ((hi - lo).takeIf { it > 0 } ?: 1.0) * 0.18
            val dMin = lo - pad
            val dMax = hi + pad
            val inset = 11.dp
            fun yDp(v: Double): Dp = inset + (rowH - inset * 2) * ((dMax - v) / (dMax - dMin)).toFloat()
            val color = r.metric.color(c)
            Canvas(Modifier.fillMaxSize()) {
                fun x(i: Int) = size.width * xs[i]
                fun y(v: Double) = yDp(v).toPx()
                val bandLeft = size.width * 0.02f
                if (r.low != null && r.high != null) drawNormalBand(c, y(r.high), y(r.low), bandLeft, size.width, r.metric.tint(c), color)
                val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                if (r.before != null && r.morning1 != null) {
                    drawLine(color, Offset(x(0), y(r.before)), Offset(x(1), y(r.morning1)), 1.5.dp.toPx(), pathEffect = dash)
                }
                if (r.morning1 != null && r.morning2 != null) {
                    drawLine(color, Offset(x(1), y(r.morning1)), Offset(x(2), y(r.morning2)), 1.5.dp.toPx(), pathEffect = dash)
                }
                r.before?.let { drawMetricShape(r.metric, Offset(x(0), y(it)), 8.dp.toPx(), color, ringColor = c.surface) }
                r.morning1?.let { drawMetricShape(r.metric, Offset(x(1), y(it)), 12.dp.toPx(), color, ringColor = c.surface) }
                val mid = if (r.low != null && r.high != null) (y(r.low) + y(r.high)) / 2 else size.height / 2
                when {
                    r.morning2 != null -> drawMetricShape(r.metric, Offset(x(2), y(r.morning2)), 10.dp.toPx(), color, ringColor = c.surface)
                    r.morning2Pending -> drawCircle(c.ink2, 6.dp.toPx(), Offset(x(2), mid), style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))))
                }
            }
            val labelW = 40.dp
            listOf(r.before to 0, r.morning1 to 1, r.morning2 to 2).forEach { (v, i) ->
                if (v == null) return@forEach
                val x = (w * xs[i] - labelW - (if (i == 1) 15.dp else 11.dp)).coerceAtLeast(0.dp)
                Text(
                    format(v), style = Gc.type.caption.copy(fontSize = chartStyle.fontSize, lineHeight = chartStyle.lineHeight), color = c.ink,
                    textAlign = TextAlign.End, maxLines = 1,
                    modifier = Modifier.offset(x = x, y = (yDp(v) - lineH / 2).coerceIn(0.dp, rowH - lineH)).width(labelW),
                )
            }
        }
    }

    Column(modifier.fillMaxWidth().semantics { contentDescription = a11y }) {
        Column(Modifier.clearAndSetSemantics { }) {
            if (ax) header(Modifier.fillMaxWidth()) else Row { Box(Modifier.weight(labelWeight)); header(Modifier.weight(1 - labelWeight)) }
            rows.forEach { r ->
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(1.dp)) { drawRect(c.hair) }
                val label = @Composable { m: Modifier ->
                    Row(m, verticalAlignment = markAlignment()) {
                        MetricMark(r.metric, Modifier.atFirstLine(Gc.type.footnoteStrong, 12.dp))
                        // The room after the mark is padding where the name may wrap: a typed space would stand on its first line only.
                        if (ax) Text(r.label, style = Gc.type.footnoteStrong, color = c.ink, maxLines = 2, modifier = Modifier.padding(start = 8.dp).testTag(SLOPE_NAME_TAG))
                        else Text(" ${r.label}", style = Gc.type.footnoteStrong, color = c.ink, maxLines = 1)
                    }
                }
                if (ax) {
                    label(Modifier.padding(top = 6.dp))
                    plot(r, Modifier.fillMaxWidth())
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        label(Modifier.weight(labelWeight))
                        plot(r, Modifier.weight(1 - labelWeight))
                    }
                }
            }
        }
    }
}

/**
 * The route (ADR 0009 §6/§7) from relative metres only: x east, y north (flipped here), its own aspect, no tiles. Each
 * segment takes its start point's zone: the harder, the thicker; zones 4–5 in the workout colour, so the order never
 * relies on colour alone. Start = hollow ink ring, finish = ink dot.
 */
@Composable
fun RouteLine(route: Route, a11y: String, maxHeight: Dp, modifier: Modifier = Modifier) {
    val c = Gc.colors
    BoxWithConstraints(modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally)) {
        val wM = maxOf(route.widthMeters, 1.0)
        val hM = maxOf(route.heightMeters, 1.0)
        val pad = 12.dp
        val boxW = maxWidth
        val natural = (boxW - pad * 2) * (hM / wM).toFloat() + pad * 2
        val boxH = natural.coerceIn(120.dp, maxHeight)
        // ADR 0046 section 2.4: no line across a hole the server cut out of the middle of the route.
        val breaks = remember(route) { RouteBreaks.breaks(route.points.map { it.t }) }
        Canvas(
            Modifier.width(boxW).height(boxH).clip(Gc.shapes.control).background(c.surface2)
                .semantics { contentDescription = a11y },
        ) {
            val p = pad.toPx()
            val s = minOf((size.width - 2 * p) / wM.toFloat(), (size.height - 2 * p) / hM.toFloat())
            val ox = (size.width - wM.toFloat() * s) / 2
            val oy = (size.height - hM.toFloat() * s) / 2
            fun at(i: Int) = route.points[i].let { Offset(ox + it.x.toFloat() * s, oy + (hM - it.y).toFloat() * s) }
            for (i in 0 until route.points.size - 1) {
                if (i in breaks) continue
                val zone = route.points[i].zone ?: route.points[i + 1].zone
                val (color, width) = when {
                    zone == null -> c.ink2 to 2.dp
                    zone >= 5 -> c.rhr to 4.5.dp
                    zone == 4 -> c.rhr to 3.5.dp
                    zone == 3 -> c.ink2 to 3.dp
                    zone == 2 -> c.ink3 to 2.5.dp
                    else -> c.ink3 to 2.dp
                }
                drawLine(color, at(i), at(i + 1), width.toPx(), cap = StrokeCap.Round)
            }
            val r = 5.dp.toPx()
            // Finish first, then the start ring around it, so a loop that ends where it began shows both.
            drawCircle(c.surface, r + 1.dp.toPx(), at(route.points.lastIndex))
            drawCircle(c.ink, r, at(route.points.lastIndex))
            drawCircle(c.ink, r + 3.dp.toPx(), at(0), style = Stroke(2.dp.toPx()))
        }
    }
}
