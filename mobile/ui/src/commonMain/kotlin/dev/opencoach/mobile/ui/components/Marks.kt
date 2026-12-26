package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The five metrics: one colour and one shape each (§4). Colour is identity, never verdict. */
enum class Metric {
    SLEEP, HRV, RHR, BB, LOAD;

    fun color(c: GcColors): Color = when (this) {
        SLEEP -> c.sleep
        HRV -> c.hrv
        RHR -> c.rhr
        BB -> c.bb
        LOAD -> c.load
    }

    /** The metric's tint (v5 §2.4): its "je normaal" band, its tile and chip. */
    fun tint(c: GcColors): Color = when (this) {
        SLEEP -> c.sleepTint
        HRV -> c.hrvTint
        RHR -> c.rhrTint
        BB -> c.bbTint
        LOAD -> c.loadTint
    }
}

/** The two domains that are not Garmin metrics (v5 §5): Eten ⬣ and Gewicht ▼, each with a hue, a tint and a drawn shape. */
enum class TileDomain {
    FOOD, WEIGHT;

    fun color(c: GcColors): Color = if (this == FOOD) c.food else c.weight
    fun tint(c: GcColors): Color = if (this == FOOD) c.foodTint else c.weightTint
}

/** ⬣ (Eten, a pointy-top hexagon) or ▼ (Gewicht), [size] across, drawn as a path (never a typed character). */
fun DrawScope.drawTileShape(domain: TileDomain, center: Offset, size: Float, color: Color) {
    val path = Path()
    when (domain) {
        TileDomain.FOOD -> {
            val r = size / 2
            for (i in 0 until 6) {
                val a = (PI / 3.0 * i - PI / 2.0)
                val x = center.x + r * cos(a).toFloat()
                val y = center.y + r * sin(a).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
        }
        TileDomain.WEIGHT -> {
            val w = size * 1.2f / 2
            val h = size * 1.1f
            path.moveTo(center.x - w, center.y - h / 2); path.lineTo(center.x + w, center.y - h / 2); path.lineTo(center.x, center.y + h / 2)
        }
    }
    path.close()
    drawPath(path, color)
}

/** A 10 pt shape of Eten or Gewicht in its hue; decorative (the word next to it names the domain). */
@Composable
fun TileMark(domain: TileDomain, color: Color, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Canvas(modifier.size(size + 2.dp).clearAndSetSemantics { }) {
        drawTileShape(domain, Offset(this.size.width / 2, this.size.height / 2), size.toPx(), color)
    }
}

/** Draws a metric's shape centred on [center], [size] across: ■ square, ● circle, ◆ diamond, ▲ triangle, ▮ bar. */
fun DrawScope.drawMetricShape(metric: Metric, center: Offset, size: Float, color: Color, filled: Boolean = true, ringColor: Color? = null) {
    val half = size / 2
    val style = if (filled) androidx.compose.ui.graphics.drawscope.Fill else Stroke(width = size * 0.15f)
    if (ringColor != null) {
        // A surface ring makes the big "today" mark stand off the line behind it.
        drawCircle(ringColor, radius = half + size * 0.25f, center = center)
    }
    when (metric) {
        Metric.SLEEP -> drawRoundRect(color, Offset(center.x - half, center.y - half), Size(size, size), CornerRadius(size * 0.15f), style = style)
        Metric.HRV -> drawCircle(color, radius = half, center = center, style = style)
        Metric.LOAD -> drawRoundRect(color, Offset(center.x - size * 0.25f, center.y - size * 0.6f), Size(size * 0.5f, size * 1.2f), CornerRadius(size * 0.1f), style = style)
        Metric.RHR -> {
            val r = size * 0.84f * 0.7071f // a 45° square, 0.84 of the size
            val diamond = Path().apply {
                moveTo(center.x, center.y - r); lineTo(center.x + r, center.y); lineTo(center.x, center.y + r); lineTo(center.x - r, center.y); close()
            }
            drawPath(diamond, color, style = style)
        }
        Metric.BB -> {
            val w = size * 1.2f / 2
            val h = size * 1.1f
            val triangle = Path().apply {
                moveTo(center.x, center.y - h / 2); lineTo(center.x + w, center.y + h / 2); lineTo(center.x - w, center.y + h / 2); close()
            }
            drawPath(triangle, color, style = style)
        }
    }
}

/** The test tag of a [MetricMark] (a position test finds it by it; it is no spoken part). */
internal const val METRIC_MARK_TAG = "metric-mark"

/** MetricMark: a 10 pt shape in the metric's colour; decorative (the text next to it names the metric). */
@Composable
fun MetricMark(metric: Metric, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    val color = metric.color(Gc.colors)
    Canvas(modifier.size(size + 2.dp).clearAndSetSemantics { testTag = METRIC_MARK_TAG }) {
        drawMetricShape(metric, Offset(this.size.width / 2, this.size.height / 2), size.toPx(), color)
    }
}

enum class Severity { MILD, MODERATE, BAD }

/** SeverityMark (body only): ring = licht, half-filled = matig, full = ernstig. Always ink, never a metric colour. */
@Composable
fun SeverityMark(severity: Severity, modifier: Modifier = Modifier, size: Dp = 12.dp) {
    val ink = Gc.colors.ink
    Canvas(modifier.size(size).clearAndSetSemantics { }) {
        val r = this.size.minDimension / 2 - 1.dp.toPx()
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val stroke = 1.6.dp.toPx()
        when (severity) {
            Severity.MILD -> drawCircle(ink, r, c, style = Stroke(stroke))
            Severity.MODERATE -> {
                drawCircle(ink, r, c, style = Stroke(stroke))
                clipPath(Path().apply { addRect(androidx.compose.ui.geometry.Rect(0f, 0f, c.x, this@Canvas.size.height)) }) { drawCircle(ink, r, c) }
            }
            Severity.BAD -> drawCircle(ink, r + stroke / 2, c)
        }
    }
}
