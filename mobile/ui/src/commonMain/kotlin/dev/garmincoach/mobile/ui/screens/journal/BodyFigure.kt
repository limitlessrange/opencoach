package dev.garmincoach.mobile.ui.screens.journal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.BodySeverity
import dev.garmincoach.mobile.body.BodyBox
import dev.garmincoach.mobile.body.BodyMap
import dev.garmincoach.mobile.body.BodyShape
import dev.garmincoach.mobile.body.BodyView
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.GcColors

/** The outlines as Compose paths, parsed once. */
private object BodyPaths {
    private fun parse(d: String): Path = PathParser().parsePathString(d).toPath()
    val silhouette: List<Path> by lazy { (listOf(BodyMap.silhouette, BodyMap.head) + BodyMap.hands).map(::parse) }
    val shapes: Map<BodyShape, Path> by lazy { BodyMap.shapes.associateWith { parse(it.d) } }
    val fibres: Map<BodyShape, List<Path>> by lazy { BodyMap.shapes.associateWith { s -> s.fibres.map(::parse) } }
}

/** The whole figure in its viewBox. */
val WholeBody = BodyBox(BodyMap.VIEW_X, 0f, BodyMap.VIEW_W, BodyMap.VIEW_H)

/** How [box] sits in a canvas of [w] × [h]: scale and offset, centred. */
private class Fit(box: BodyBox, w: Float, h: Float) {
    val scale = BodyMap.fit(box, w, h)
    val dx = (w - box.w * scale) / 2 - box.x * scale
    val dy = (h - box.h * scale) / 2 - box.y * scale
    fun toUnits(o: Offset): Offset = Offset((o.x - dx) / scale, (o.y - dy) / scale)
}

/**
 * BodyMap (§7): our own 70-part figure (front or back), parts `band` with an `edge` outline, fibre hints, marked parts
 * per SeverityMark (outline 2.4 = licht, diagonal hatch = matig, solid = ernstig), the selected part ringed. Shows
 * [box] (the whole figure or one zoom window); a tap reports the point in drawing units.
 */
@Composable
fun BodyFigure(
    view: BodyView,
    box: BodyBox,
    marks: Map<String, BodySeverity>,
    selected: String?,
    a11y: String,
    modifier: Modifier = Modifier,
    onTap: (Float, Float) -> Unit,
) {
    val c = Gc.colors
    val tap = rememberUpdatedState(onTap)
    Canvas(
        modifier
            .semantics { contentDescription = a11y }
            .pointerInput(view, box) {
                detectTapGestures { o ->
                    val p = Fit(box, size.width.toFloat(), size.height.toFloat()).toUnits(o)
                    tap.value(p.x, p.y)
                }
            },
    ) {
        val fit = Fit(box, size.width, size.height)
        clipRect {
            withTransform({
                translate(fit.dx, fit.dy)
                scale(fit.scale, fit.scale, Offset.Zero)
            }) { drawFigure(view, fit.scale, marks, selected, c) }
        }
    }
}

private fun DrawScope.drawFigure(view: BodyView, scale: Float, marks: Map<String, BodySeverity>, selected: String?, c: GcColors) {
    // Stroke widths are screen points, whatever the zoom.
    fun w(dp: Float) = dp.dp.toPx() / scale
    BodyPaths.silhouette.forEach { p ->
        drawPath(p, c.surface2)
        drawPath(p, c.edge, style = Stroke(w(0.6f)))
    }
    val shapes = BodyMap.shapes(view)
    shapes.forEach { s ->
        val path = BodyPaths.shapes.getValue(s)
        drawPath(path, c.surface2)
        drawPath(path, c.edge, style = Stroke(w(0.45f)))
        if (s.id !in marks) BodyPaths.fibres.getValue(s).forEach { drawPath(it, c.edge.copy(alpha = 0.3f), style = Stroke(w(0.25f))) }
    }
    // Marks on top, so a neighbour's outline never covers them.
    shapes.filter { it.id in marks }.forEach { s ->
        val path = BodyPaths.shapes.getValue(s)
        when (marks.getValue(s.id)) {
            BodySeverity.BAD -> {
                drawPath(path, c.ink)
                drawPath(path, c.ink, style = Stroke(w(1.5f)))
            }
            BodySeverity.MODERATE -> {
                drawPath(path, c.surface)
                hatch(path, s, w(3.6f), w(1.6f), c.ink)
                drawPath(path, c.ink, style = Stroke(w(1.8f)))
            }
            else -> drawPath(path, c.ink, style = Stroke(w(1.8f)))
        }
    }
    shapes.filter { it.id == selected }.forEach { s ->
        val path = BodyPaths.shapes.getValue(s)
        if (s.id !in marks) drawPath(path, c.ink3.copy(alpha = 0.35f))
        drawPath(path, c.ink, style = Stroke(w(2.4f)))
    }
}

/** Diagonal hatch (45°) inside [path]: the "matig" fill. */
private fun DrawScope.hatch(path: Path, s: BodyShape, spacing: Float, width: Float, color: Color) {
    clipPath(path) {
        val b = s.box
        var t = -b.h
        while (t < b.w + b.h) {
            drawLine(color, Offset(b.x + t, b.y), Offset(b.x + t - b.h, b.bottom), strokeWidth = width)
            t += spacing
        }
    }
}
