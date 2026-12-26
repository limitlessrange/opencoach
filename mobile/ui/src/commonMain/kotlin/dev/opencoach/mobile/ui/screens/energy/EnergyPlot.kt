package dev.opencoach.mobile.ui.screens.energy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.text.EnergyGlyph
import dev.opencoach.mobile.text.MarkerSpot
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc

/**
 * The day's line on 0-100 over 00:00-24:00 (ADR 0034 section 6; design 3.3; port of `EnergyPlot.tsx`). The drawing holds only lines and dots;
 * the markers are real buttons laid over it, and the text alternative is the figure's one spoken node (the drawing is hidden from VoiceOver).
 */
@Composable
internal fun EnergyPlot(
    day: EnergyDay,
    yesterday: Boolean,
    nameOf: (EnergyMoment) -> String,
    glyphOf: (EnergyMoment) -> EnergyGlyph,
    onOpen: (EnergyMoment) -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    val density = LocalDensity.current
    val runs = remember(day) { EnergyChart.runsOf(day) }
    val lines = runs.filter { it.size > 1 }
    val dots = runs.filter { it.size == 1 }.map { it.first() }
    val names = day.moments.sortedBy { it.at }.map(nameOf)
    val alt = EnergyChart.chartAlt(lang, day, yesterday, names)
    val stale = day.now?.stale == true
    val nowReading = day.now
    val nowPoint = if (nowReading != null && !yesterday && runs.isNotEmpty()) {
        EnergyChart.minutesOfDay(nowReading.at, day.date) to nowReading.level.toDouble()
    } else null

    Column(modifier.fillMaxWidth()) {
        // the key above the plot: a dashed rule and "Jouw grens 25" (D17: named in a key, never inside the plot)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = Gc.spacing.s8).clearAndSetSemantics { }) {
            Canvas(Modifier.size(width = 30.dp, height = 4.dp)) {
                drawLine(c.ink2, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 1.5f * density.density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * density.density, 4f * density.density)))
            }
            Text(words.fill("energy.threshold.label", "n" to day.threshold.toString()), style = ET.small, color = c.ink2, modifier = Modifier.padding(start = Gc.spacing.s8))
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(PLOT_HEIGHT).semantics(mergeDescendants = false) { contentDescription = alt }.testTag(DayTags.CHART),
        ) {
            val w = maxWidth.value.toDouble()
            val h = PLOT_HEIGHT.value.toDouble()
            val spots = remember(day, w) { EnergyChart.markerSpots(day.moments, runs, day.date, w, h) }
            Canvas(Modifier.fillMaxWidth().height(PLOT_HEIGHT).clearAndSetSemantics { }) {
                val pw = size.width
                val ph = size.height
                fun x(minute: Double) = (minute / 1440.0 * pw).toFloat()
                fun y(level: Double) = ((100 - level) / 100.0 * ph).toFloat()
                drawLine(c.hair, Offset(0f, ph), Offset(pw, ph), strokeWidth = 1f * density.density)
                // the limit: dashed, thin (the key above names it)
                drawLine(c.ink2, Offset(0f, y(day.threshold.toDouble())), Offset(pw, y(day.threshold.toDouble())), strokeWidth = 1.25f * density.density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * density.density, 4f * density.density)))
                for (run in lines) {
                    val p = androidx.compose.ui.graphics.Path()
                    run.forEachIndexed { i, pt -> if (i == 0) p.moveTo(x(pt.x), y(pt.level)) else p.lineTo(x(pt.x), y(pt.level)) }
                    drawPath(p, c.bb, style = Stroke(width = 3f * density.density, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                for (d in dots) drawCircle(c.ink, radius = 3f * density.density, center = Offset(x(d.x), y(d.level)))
                if (nowPoint != null) {
                    val centre = Offset(x(nowPoint.first), y(nowPoint.second))
                    // a hollow dot when the reading is stale: the line stops where the watch stopped
                    if (stale) {
                        drawCircle(c.surface, radius = 5f * density.density, center = centre)
                        drawCircle(c.ink, radius = 5f * density.density, center = centre, style = Stroke(width = 2f * density.density))
                    } else {
                        drawCircle(c.ink, radius = 5.5f * density.density, center = centre)
                    }
                }
                // one stem per stack: from the line to the lane-1 marker; none for a gap marker
                for (s in spots) {
                    if (s.lane == 1 && !s.gap) {
                        val top = s.top / 100.0 * ph
                        val yy = top.toFloat()
                        val end = (top + s.dy).toFloat()
                        drawLine(c.ink3, Offset(x(minuteOf(s)), yy), Offset(x(minuteOf(s)), end), strokeWidth = 1.25f * density.density)
                    }
                }
            }
            for (s in spots) MarkerButton(s, w, h, nameOf, glyphOf, onOpen, onMore)
        }
        Box(Modifier.fillMaxWidth().padding(top = Gc.spacing.s4).heightIn(min = 18.dp).clearAndSetSemantics { }) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // At an accessibility size three hours do not fit beside each other (they almost touched, #283): the noon between the two goes.
                val hours = listOf(0.25f to "06:00", 0.5f to "12:00", 0.75f to "18:00").filter { !Gc.a11y.accessibilitySize || it.first != 0.5f }
                for ((frac, label) in hours) {
                    Text(label, style = ET.smallStrong, color = c.ink2, textAlign = TextAlign.Center, softWrap = false, modifier = Modifier.width(88.dp).offset(x = maxWidth * frac - 44.dp))
                }
            }
        }
    }
}

private fun minuteOf(s: MarkerSpot): Double = s.left / 100.0 * 1440.0

@Composable
private fun MarkerButton(
    s: MarkerSpot,
    w: Double,
    h: Double,
    nameOf: (EnergyMoment) -> String,
    glyphOf: (EnergyMoment) -> EnergyGlyph,
    onOpen: (EnergyMoment) -> Unit,
    onMore: () -> Unit,
) {
    val words = LocalLang.current.energy
    val c = Gc.colors
    val count = s.more > 1
    val cx = (s.left / 100.0 * w).coerceIn(EnergyChart.MARKER_PX / 2, w - EnergyChart.MARKER_PX / 2)
    // a marker in a data gap rests on the base line (its bottom edge on it); the others sit on the line, lane 1 a hit area away
    val cy = if (s.gap) h - EnergyChart.MARKER_PX / 2 else s.top / 100.0 * h + s.dy
    val label = if (count) words.fill("energy.moments.more", "n" to s.more.toString())
    else words.fill("energy.marker.label", "category" to nameOf(s.moment), "time" to EnergyChart.hhmm(s.moment.at))
    Box(
        Modifier.offset(x = (cx - 28).dp, y = (cy - 28).dp).size(56.dp)
            .gcClickable(role = Role.Button, shape = CircleShape) { if (count) onMore() else onOpen(s.moment) }
            .clearAndSetSemantics { contentDescription = label; role = Role.Button; testTag = DayTags.MARKER },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(EnergyChart.MARKER_PX.dp).clip(CircleShape).background(c.surface).border(1.5.dp, c.ink, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            // The circle keeps its size (it is data on the plot), so its count does too: at large text "+2" filled it to the edge (#283).
            if (count) Text("+${s.more}", style = ET.smallStrong.let { if (it.fontSize.value > MARKER_COUNT_MAX) it.copy(fontSize = MARKER_COUNT_MAX.sp) else it }, color = c.ink, maxLines = 1)
            else EnergyGlyphIcon(glyphOf(s.moment), c.ink, 20.dp)
        }
    }
}

/** The largest count in a marker of 36: "+2" with 6 pt of air on both sides. */
private const val MARKER_COUNT_MAX = 18f

internal val PLOT_HEIGHT = 168.dp
