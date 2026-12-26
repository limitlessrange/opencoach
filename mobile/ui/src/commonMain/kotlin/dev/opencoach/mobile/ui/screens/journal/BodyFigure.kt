package dev.opencoach.mobile.ui.screens.journal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.body.BodyBox
import dev.opencoach.mobile.body.BodyMap
import dev.opencoach.mobile.body.BodyShape
import dev.opencoach.mobile.body.BodyView
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcColors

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
        paintMarked(BodyPaths.shapes.getValue(s), s.box, marks.getValue(s.id), ::w, c)
    }
    shapes.filter { it.id == selected }.forEach { s ->
        val path = BodyPaths.shapes.getValue(s)
        if (s.id !in marks) drawPath(path, c.ink3.copy(alpha = 0.35f))
        drawPath(path, c.ink, style = Stroke(w(2.4f)))
    }
}

/**
 * What the map paints for a marked part, and what the key and the list of Lichaam paint in [MapSwatch] (design v5 p1-app-rulings #79: one
 * painting, so the two cannot differ again). licht = outline, no fill; matig = `surface` with 45 degree stripes and an outline; ernstig = full ink.
 * [w] turns a width in points into drawing units (the figure's zoom; the swatch's own is 1 to 1).
 */
internal fun DrawScope.paintMarked(path: Path, box: BodyBox, severity: BodySeverity, w: (Float) -> Float, c: GcColors) {
    when (severity) {
        BodySeverity.BAD -> {
            drawPath(path, c.ink)
            drawPath(path, c.ink, style = Stroke(w(1.5f)))
        }
        BodySeverity.MODERATE -> {
            drawPath(path, c.surface)
            hatch(path, box, w(3.6f), w(1.6f), c.ink)
            drawPath(path, c.ink, style = Stroke(w(1.8f)))
        }
        else -> drawPath(path, c.ink, style = Stroke(w(1.8f)))
    }
}

/**
 * The key's and the list's sign of a severity: a rounded square (radius 4) painted as the figure paints a marked part. [size] is 16 at the
 * default size and 0.9 x the font size of its word at large text (`MapSwatchSize`); the circles stay the sign of a spot elsewhere.
 */
@Composable
internal fun MapSwatch(severity: BodySeverity, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.size(size).clearAndSetSemantics { }) {
        // The outline is stroked on the path: inset by half its widest stroke so it stays inside the box.
        val inset = 0.9.dp.toPx()
        val side = this.size.minDimension - 2 * inset
        val radius = 4.dp.toPx()
        val path = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(inset, inset, inset + side, inset + side, androidx.compose.ui.geometry.CornerRadius(radius))) }
        paintMarked(path, BodyBox(inset, inset, side, side), severity, { it.dp.toPx() }, c)
    }
}

/** Diagonal hatch (45°) inside [path]: the "matig" fill. */
private fun DrawScope.hatch(path: Path, b: BodyBox, spacing: Float, width: Float, color: Color) {
    clipPath(path) {
        var t = -b.h
        while (t < b.w + b.h) {
            drawLine(color, Offset(b.x + t, b.y), Offset(b.x + t - b.h, b.bottom), strokeWidth = width)
            t += spacing
        }
    }
}
