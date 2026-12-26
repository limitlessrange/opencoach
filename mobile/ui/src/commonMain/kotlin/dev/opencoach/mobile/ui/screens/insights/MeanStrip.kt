package dev.opencoach.mobile.ui.screens.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.theme.Gc
import kotlin.math.abs

/**
 * The effect strip of §7 as the API can fill it: real units on a symmetric axis, the "je normaal" band (±0.5 × the
 * margin) around 0, the mean as a 3 pt ink rule with its ink pill, and the axis words under it. The API sends one
 * aggregate per metric, not per-session values, so there are no dots; without them the axis is sized so the mean
 * sits well inside and the pill is kept within the strip (the shared EffectStrip sizes its axis by the dots). Out of the spoken tree (#304):
 * the sentence above it and the meta line under it say the difference.
 */
@Composable
internal fun MeanStrip(
    mean: Double,
    halfBand: Double,
    meanPill: String,
    axisLower: String,
    axisNone: String,
    axisHigher: String,
    modifier: Modifier = Modifier,
    /** One value per session behind the mean (ADR 0014 S12a), drawn as solid metric dots on the strip; may be empty. */
    dots: List<Double> = emptyList(),
    dotColor: androidx.compose.ui.graphics.Color = Gc.colors.ink,
) {
    val c = Gc.colors
    val extent = maxOf(abs(mean) * 1.6, halfBand * 2.2, (dots.maxOfOrNull { abs(it) } ?: 0.0) * 1.1, 1e-6)
    var pillWidth by remember { mutableStateOf(0) }
    var pillHeight by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    // The plot sits under the pill, whatever size Dynamic Type gives it; the band area stays 40 pt.
    val pillRoom = with(density) { pillHeight.toDp() }.coerceAtLeast(20.dp) + 4.dp
    val stripHeight = pillRoom + 26.dp
    Column(modifier.fillMaxWidth().clearAndSetSemantics { }) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(stripHeight)) {
            val widthPx = constraints.maxWidth.toFloat()
            fun x(v: Double) = ((v + extent) / (2 * extent)).toFloat() * widthPx
            Canvas(Modifier.fillMaxWidth().height(stripHeight)) {
                val top = pillRoom.toPx()
                val mid = top + 13.dp.toPx()
                val bottom = size.height
                // v5 §6 effect strip: the "geen verschil" zone is `surface2` with `edge` edges, on `bg` and on `surface` alike.
                drawRect(c.surface2, Offset(x(-halfBand), top), Size(x(halfBand) - x(-halfBand), bottom - top))
                val ew = if (c.highContrast) 2.dp.toPx() else 1.dp.toPx()
                val edge = c.edge
                drawLine(edge, Offset(x(-halfBand), top), Offset(x(-halfBand), bottom), ew)
                drawLine(edge, Offset(x(halfBand), top), Offset(x(halfBand), bottom), ew)
                drawLine(c.hair, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
                drawLine(c.ink3, Offset(x(0.0), top + 4.dp.toPx()), Offset(x(0.0), mid + 6.dp.toPx()), 1.dp.toPx())
                dots.forEachIndexed { i, d ->
                    // A small vertical jitter by index keeps equal values apart; solid marks only (v3 §4).
                    val dy = ((i % 3) - 1) * 5.dp.toPx()
                    drawCircle(dotColor, 3.dp.toPx(), Offset(x(d), mid + dy))
                }
                // The mean: a 2 pt ink rule with its label as text on the same baseline (v4 §6), no pill.
                drawLine(c.ink, Offset(x(mean), top - 4.dp.toPx()), Offset(x(mean), bottom), 2.dp.toPx())
            }
            // V5-2 F3 re-check S-C: one caption per band, so no separate "je normaal" label; the axis word "geen verschil" under the band names it.
            val pillX = (x(mean) - pillWidth / 2f).coerceIn(0f, (widthPx - pillWidth).coerceAtLeast(0f))
            Box(
                Modifier.offset(x = with(density) { pillX.toDp() }).onSizeChanged { pillWidth = it.width; pillHeight = it.height }
                    .padding(horizontal = 2.dp, vertical = 2.dp),
            ) { Text(meanPill, style = Gc.type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(640)), color = c.ink, softWrap = false) }
        }
        // Axis words: one row; at accessibility sizes "geen verschil" drops under the two ends instead of breaking.
        if (Gc.a11y.accessibilitySize) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(axisLower, style = Gc.type.caption, color = c.ink2, modifier = Modifier.weight(1f))
                Text(axisHigher, style = Gc.type.caption, color = c.ink2, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
            }
            Text(axisNone, style = Gc.type.caption, color = c.ink2, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        } else {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(axisLower, style = Gc.type.caption, color = c.ink2, modifier = Modifier.weight(1f))
                Text(axisNone, style = Gc.type.caption, color = c.ink2, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                Text(axisHigher, style = Gc.type.caption, color = c.ink2, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
            }
        }
    }
}
