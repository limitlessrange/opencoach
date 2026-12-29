package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.takeOrElse
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.text.FitRow
import dev.opencoach.mobile.text.HealCell
import dev.opencoach.mobile.text.LearningRow
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.text.Piece
import dev.opencoach.mobile.text.Rich
import dev.opencoach.mobile.text.TrendModel
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.DayTone
import dev.opencoach.mobile.ui.theme.GcColors

// Design v3 components (docs/design/v3/system.md §6, §7, §8): StairGlyph, rich text with inline marks, MiniTrend,
// HealMini, LearningRows, Note, Past/Liever niet, the door, pill buttons and the section label. Built on the v2
// tokens; all data marks are solid (§4: never opacity), "now" = an ink cap or a big shape, pending = dashed hollow.

// ---- Marks inside text ----

fun Mark.metric(): Metric? = when (this) {
    Mark.SLEEP -> Metric.SLEEP
    Mark.HRV -> Metric.HRV
    Mark.RHR -> Metric.RHR
    Mark.BB -> Metric.BB
    Mark.LOAD -> Metric.LOAD
    else -> null
}

fun Mark.severity(): Severity? = when (this) {
    Mark.MILD -> Severity.MILD
    Mark.MODERATE -> Severity.MODERATE
    Mark.BAD -> Severity.BAD
    else -> null
}

fun BodySeverity?.toSeverity(): Severity? = when (this) {
    BodySeverity.MILD -> Severity.MILD
    BodySeverity.MODERATE -> Severity.MODERATE
    BodySeverity.BAD -> Severity.BAD
    else -> null
}

/** A mark at the size of its box: metric shape, severity mark or a check in a ring. Decorative. */
@Composable
fun MarkGlyph(mark: Mark, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.clearAndSetSemantics { }) {
        drawMark(mark, Offset(size.width / 2, size.height / 2), size.minDimension, c)
    }
}

/** The drawing of a mark in a square of side [s] centred on [center]; shared by [MarkGlyph] and the slots of [RichText] (D89). */
fun DrawScope.drawMark(mark: Mark, center: Offset, s: Float, c: GcColors) {
    val metric = mark.metric()
    val sev = mark.severity()
    when {
        metric != null -> drawMetricShape(metric, center, s * 0.78f, metric.color(c))
        sev != null -> drawSeverity(sev, center, s / 2 - 1.dp.toPx(), c.ink)
        else -> {
            drawCircle(c.ink, s / 2, center)
            val p = Path().apply {
                moveTo(center.x - s * 0.22f, center.y); lineTo(center.x - s * 0.05f, center.y + s * 0.18f); lineTo(center.x + s * 0.24f, center.y - s * 0.16f)
            }
            drawPath(p, c.surface, style = Stroke(s * 0.11f, cap = StrokeCap.Round))
        }
    }
}

fun DrawScope.drawSeverity(sev: Severity, center: Offset, r: Float, ink: Color) {
    val stroke = 1.6.dp.toPx()
    when (sev) {
        Severity.MILD -> drawCircle(ink, r, center, style = Stroke(stroke))
        Severity.MODERATE -> {
            drawCircle(ink, r, center, style = Stroke(stroke))
            clipPath(Path().apply { addRect(Rect(center.x - r - stroke, center.y - r - stroke, center.x, center.y + r + stroke)) }) { drawCircle(ink, r, center) }
        }
        Severity.BAD -> drawCircle(ink, r + stroke / 2, center)
    }
}

fun DrawScope.drawPendingCircle(center: Offset, r: Float, color: Color) {
    drawCircle(color, r, center, style = Stroke(1.3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))))
}

/** Text from [Piece]s: bold runs in 650 + ink, marks drawn inline before their run. */
@Composable
fun RichText(
    pieces: Rich, style: TextStyle, color: Color = Gc.colors.ink2, boldColor: Color = Gc.colors.ink, modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
    /** A trailing run in ink3 (the " ›" of a link line); the caller writes its own non-breaking space. */
    suffix: String? = null,
    /** The laid-out text as drawn (a caller that stands something beside its first line: the tick of the answered sentence). */
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val c = Gc.colors
    val hasMarks = pieces.any { it.mark != null }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val metrics = remember(style, density, hasMarks) { if (hasMarks) slotMetrics(measurer, style, density) else null }
    val (text, slots) = remember(pieces, suffix, boldColor, c.ink3, metrics) {
        buildMarkedText(pieces, boldColor, suffix, c.ink3) { bold -> metrics?.spacing(bold) ?: TextUnit.Unspecified }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val draw = if (slots.isEmpty() || metrics == null) modifier else modifier.drawBehind {
        val l = layout ?: return@drawBehind
        // #317: the marks are read from the text as DRAWN, not from the text as given: at a large size the text layer adds drawn
        // hyphens and may shrink the text, and the slots move and shrink with it.
        val drawn = l.layoutInput.text
        val size = l.layoutInput.style.fontSize
        val scale = if (size.isSpecified && size.toPx() > 0f) size.toPx() / metrics.emPx else 1f
        drawn.getStringAnnotations(MARK_TAG, 0, drawn.length).forEach { a ->
            val box = l.getBoundingBox(a.start)
            val side = metrics.emPx * scale * 0.9f - SLOT_GAP.toPx()
            val center = Offset(box.left + side / 2, l.getLineBaseline(l.getLineForOffset(a.start)) + metrics.centreDy * scale)
            drawMark(Mark.valueOf(a.item), center, side, c)
        }
    }
    Text(text, style = style, color = color, modifier = draw, textAlign = textAlign, onTextLayout = { layout = it; onTextLayout(it) })
}

/** D89: a mark's slot is one no-break space whose advance `letterSpacing` widens to 0.9 em (the old placeholder's box, its last 2 dp the gap). */
internal val MarkSlotChar: Char = Char(0xA0)
private val SLOT_GAP = 2.dp
/** The string annotation of a mark's slot: its value is the [Mark]'s name, and it travels with the slot through the text layer. */
private const val MARK_TAG = "gc-mark"

/** Where a mark is drawn: the offset of its slot character in the laid-out text. */
internal data class MarkSlot(val offset: Int, val mark: Mark)

internal class SlotMetrics(val emPx: Float, private val plain: TextUnit, private val bold: TextUnit, val centreDy: Float) {
    fun spacing(isBold: Boolean): TextUnit = if (isBold) bold else plain
}

/** Slot spacing per style (0.9 em minus the MEASURED advance of the slot character) and the text centre around the baseline. */
internal fun slotMetrics(measurer: TextMeasurer, style: TextStyle, density: Density): SlotMetrics {
    val fontSizePx = with(density) { style.fontSize.takeOrElse { 14.sp }.toPx() }
    fun width(s: String, st: TextStyle): Float = measurer.measure(AnnotatedString(s), st, softWrap = false).let { it.getLineRight(0) - it.getLineLeft(0) }
    fun spacing(st: TextStyle): TextUnit {
        val advance = width("|" + MarkSlotChar + "|", st) - width("||", st)
        return ((0.9f * fontSizePx - advance) / fontSizePx).em
    }
    val bare = measurer.measure(AnnotatedString("H"), style.copy(lineHeight = TextUnit.Unspecified, lineHeightStyle = null), softWrap = false)
    val ascent = bare.getLineBaseline(0) - bare.getLineTop(0)
    val descent = bare.getLineBottom(0) - bare.getLineBaseline(0)
    return SlotMetrics(fontSizePx, spacing(style), spacing(style.copy(fontWeight = FontWeight(650))), (descent - ascent) / 2)
}

/** The rich text as one string: a marked piece starts with its slot character; the slot is in neither [Piece.text] nor `plain()`. */
internal fun buildMarkedText(
    pieces: Rich, boldColor: Color, suffix: String?, ink3: Color, spacing: (bold: Boolean) -> TextUnit,
): Pair<AnnotatedString, List<MarkSlot>> {
    val slots = mutableListOf<MarkSlot>()
    val text = buildAnnotatedString {
        pieces.forEach { p ->
            val run: AnnotatedString.Builder.() -> Unit = {
                p.mark?.let {
                    slots += MarkSlot(length, it)
                    addStringAnnotation(MARK_TAG, it.name, length, length + 1)
                    withStyle(SpanStyle(letterSpacing = spacing(p.bold))) { append(MarkSlotChar) }
                }
                append(p.text)
            }
            if (p.bold) withStyle(SpanStyle(fontWeight = FontWeight(650), color = boldColor)) { run() } else run()
        }
        if (suffix != null) withStyle(SpanStyle(color = ink3)) { append(suffix) }
    }
    return text to slots
}

// ---- StairGlyph (§6, must-fix 4) ----

/**
 * One connected staircase of 4 steps on a 1.5 pt ink baseline: outline in `edge` on `band`, filled `ink` up to
 * [step] (0 = outline only, "Advies volgt"). Never alone: the call word sits beside it (the caller's text).
 */
@Composable
fun StairGlyph(
    step: Int, modifier: Modifier = Modifier, width: Dp = 34.dp, height: Dp = 18.dp,
    /** The filled steps (default `ink`; the Today hero passes the day's `sig`, v5 §4). */
    fill: Color = Gc.colors.ink,
    /** The outline and the baseline (default `edge` / `ink`; the hero passes `ink2` for both). */
    outlineColor: Color = Gc.colors.edge,
    baseColor: Color = Gc.colors.ink,
    /** The unfilled steps (default `surface2`; the hero passes a transparent track so its panel shows). */
    track: Color = Gc.colors.surface2,
    outlineWidth: Dp = 1.dp,
) {
    Canvas(modifier.size(width, height).clearAndSetSemantics { }) {
        val base = 1.5.dp.toPx()
        val w = size.width / 4
        val h = (size.height - base) / 4
        fun stepRect(i: Int) = Rect(i * w, size.height - base - (i + 1) * h, (i + 1) * w, size.height - base)
        val outline = Path().apply {
            moveTo(0f, size.height - base)
            for (i in 0 until 4) {
                lineTo(i * w, size.height - base - (i + 1) * h)
                lineTo((i + 1) * w, size.height - base - (i + 1) * h)
            }
            lineTo(size.width, size.height - base)
            close()
        }
        drawPath(outline, track)
        for (i in 0 until step.coerceIn(0, 4)) {
            val r = stepRect(i)
            drawRect(fill, Offset(r.left, r.top), Size(r.width, r.height))
        }
        drawPath(outline, outlineColor, style = Stroke(outlineWidth.toPx()))
        drawLine(baseColor, Offset(0f, size.height - base / 2), Offset(size.width, size.height - base / 2), base)
    }
}

// ---- MiniTrend (v3 §7, v4 §6 chart grammar) ----

/**
 * One mini visual per answer: no axes, no numbers (the line beside it carries the number). v4 §6: y-domain =
 * union(band, data) ± 12 %; bars ≤ 8 pt (phone) / ≤ 14 pt (wide) with gap ≥ bar; lines 2 pt; now = ink. The band is the metric's `<m>-tint`
 * with dashed `<m>` edges (v5 §6.4).
 */
@Composable
fun MiniTrend(trend: TrendModel, modifier: Modifier = Modifier, maxBar: Dp = 8.dp) {
    val c = Gc.colors
    Canvas(modifier.clearAndSetSemantics { }) {
        val k = Mini(c, maxBar.toPx())
        when (trend) {
            is TrendModel.LoadBars -> drawLoadBars(trend, k)
            is TrendModel.HrvLine -> drawHrvLine(trend, k)
            is TrendModel.SleepBars -> drawSleepBars(trend, k)
            is TrendModel.BodyBatteryDay -> drawBodyBattery(trend, c)
            TrendModel.None -> Unit
        }
    }
}

/** The colours of a mini on its ground. */
private class Mini(val c: GcColors, val maxBar: Float) {
    val edge = c.edge
    val ground = c.surface
}

/** union(band, data) ± 12 % (§6.5): an outlier sits visibly outside the band, never clipped. */
private fun span(values: List<Double>, low: Double?, high: Double?, zero: Boolean): Pair<Double, Double> {
    val all = values + listOfNotNull(low, high)
    if (all.isEmpty()) return 0.0 to 1.0
    var lo = all.min()
    var hi = all.max()
    val pad = ((hi - lo).takeIf { it > 0 } ?: (hi.coerceAtLeast(1.0))) * 0.12
    lo = if (zero) 0.0 else lo - pad
    hi += pad
    return lo to hi
}

/** "Je normaal" of one metric: its own `<m>-tint` with 1 pt dashed edges in the hue [edge] (v5 §6.4); solid 2 pt in Increase Contrast. */
private fun DrawScope.bandEdges(k: Mini, top: Float, bottom: Float, tint: Color, edge: Color) {
    drawRect(tint, Offset(0f, top), Size(size.width, bottom - top))
    val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
    val e = bandEdge(k.c, edge)
    drawLine(e.color, Offset(0f, top), Offset(size.width, top), e.widthDp.dp.toPx(), pathEffect = if (e.dashed) dash else null)
    drawLine(e.color, Offset(0f, bottom), Offset(size.width, bottom), e.widthDp.dp.toPx(), pathEffect = if (e.dashed) dash else null)
}

/** Slots with bars ≤ maxBar and a gap ≥ the bar (§6.2). */
private fun DrawScope.barGeometry(n: Int, maxBar: Float): Pair<Float, Float> {
    val slot = size.width / n.coerceAtLeast(1)
    return slot to minOf(slot / 2f, maxBar)
}

private fun DrawScope.drawLoadBars(t: TrendModel.LoadBars, k: Mini) {
    val c = k.c
    val (lo, hi) = span(t.values, t.low, t.high, zero = true)
    fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
    val low = t.low
    val high = t.high
    if (low != null && high != null) bandEdges(k, y(high), y(low), c.loadTint, c.load)
    drawLine(k.edge, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
    val (slot, bw) = barGeometry(t.values.size, k.maxBar)
    t.values.forEachIndexed { i, v ->
        val x = i * slot + (slot - bw) / 2
        val top = y(v)
        if (v > 0) drawRect(c.load, Offset(x, top), Size(bw, size.height - top))
        // Now = a 2.5 pt ink cap (§6.6).
        if (i == t.values.lastIndex) drawRect(c.ink, Offset(x - 1.dp.toPx(), top - 2.5.dp.toPx()), Size(bw + 2.dp.toPx(), 2.5.dp.toPx()))
    }
}

private fun DrawScope.drawHrvLine(t: TrendModel.HrvLine, k: Mini) {
    val c = k.c
    val vals = t.values
    val known = vals.filterNotNull()
    if (known.isEmpty() && t.low == null) return
    val pad = 6.dp.toPx()
    val (minV, maxV) = span(known, t.low, t.high, zero = false)
    fun y(v: Double) = (pad + (size.height - 2 * pad) * (1 - (v - minV) / (maxV - minV))).toFloat()
    fun x(i: Int) = pad + i * (size.width - 2 * pad) / (vals.size - 1).coerceAtLeast(1)
    val low = t.low
    val high = t.high
    if (low != null && high != null) bandEdges(k, y(high), y(low), c.hrvTint, c.hrv)
    val path = Path()
    var started = false
    vals.forEachIndexed { i, v ->
        if (v == null) return@forEachIndexed
        if (!started) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v))
        started = true
    }
    // Herstel mini: the HRV line only, no per-night dots (§6).
    drawPath(path, c.hrv, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    val last = vals.lastOrNull()
    if (t.pending || last == null) {
        val mid = if (low != null && high != null) (low + high) / 2 else known.lastOrNull() ?: ((minV + maxV) / 2)
        drawPendingCircle(Offset(x(vals.lastIndex), y(mid)), 4.5.dp.toPx(), c.ink)
    } else {
        // Now: shape r 5, a 2 pt ground ring, 1.5 pt ink outline (§6.6).
        val p = Offset(x(vals.lastIndex), y(last))
        drawCircle(k.ground, 7.dp.toPx(), p)
        drawCircle(c.hrv, 5.dp.toPx(), p)
        drawCircle(c.ink, 5.dp.toPx(), p, style = Stroke(1.5.dp.toPx()))
    }
}

/**
 * Slaap mini (§6.7): bars diverge from each night's need: a 1.5 pt ink "nodig" rule, bars down = short. Span ≥ 120
 * min down / 30 up. Pending = a dashed hollow ink ring on the rule.
 */
private fun DrawScope.drawSleepBars(t: TrendModel.SleepBars, k: Mini) {
    val c = k.c
    val needs = t.values.indices.map { i -> t.needs.getOrNull(i) ?: t.need }
    val diffs = t.values.mapIndexed { i, v -> needs[i]?.let { need -> v?.minus(need) } }
    val down = maxOf(120.0, -(diffs.filterNotNull().minOrNull() ?: 0.0) * 1.12)
    val up = maxOf(30.0, (diffs.filterNotNull().maxOrNull() ?: 0.0) * 1.12)
    val zero = (size.height * up / (up + down)).toFloat()
    fun y(d: Double) = (zero - d / (up + down) * size.height).toFloat()
    val (slot, bw) = barGeometry(t.values.size, k.maxBar)
    diffs.forEachIndexed { i, d ->
        val x = i * slot + (slot - bw) / 2
        val last = i == diffs.lastIndex
        if (last && t.pending) {
            drawPendingCircle(Offset(x + bw / 2, zero), 4.5.dp.toPx(), c.ink)
        } else if (d != null) {
            val top = minOf(y(d), zero)
            val h = kotlin.math.abs(y(d) - zero).coerceAtLeast(1.dp.toPx())
            drawRect(c.sleep, Offset(x, top), Size(bw, h))
            if (last) {
                val capY = if (d < 0) top + h else top - 2.5.dp.toPx()
                drawRect(c.ink, Offset(x - 1.dp.toPx(), capY), Size(bw + 2.dp.toPx(), 2.5.dp.toPx()))
            }
        }
    }
    drawLine(c.ink, Offset(0f, zero), Offset(size.width, zero), 1.5.dp.toPx())
}

private fun DrawScope.drawBodyBattery(t: TrendModel.BodyBatteryDay, c: GcColors) {
    if (t.points.isEmpty()) return
    val start = 5f / 24f
    val end = 24f / 24f
    fun x(f: Float) = ((f - start) / (end - start)).coerceIn(0f, 1f) * size.width
    fun y(v: Double) = (4.dp.toPx() + (size.height - 8.dp.toPx()) * (1 - v / 100.0)).toFloat()
    drawLine(c.edge, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
    t.blocks.forEach { (a, b) -> drawRect(c.bbTint, Offset(x(a), 0f), Size((x(b) - x(a)).coerceAtLeast(3.dp.toPx()), size.height)) }
    val path = Path()
    t.points.forEachIndexed { i, (f, v) -> if (i == 0) path.moveTo(x(f), y(v)) else path.lineTo(x(f), y(v)) }
    drawPath(path, c.bb, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    val (lf, lv) = t.points.last()
    drawMetricShape(Metric.BB, Offset(x(lf), y(lv)), 9.dp.toPx(), c.bb, ringColor = c.surface)
}

// ---- HealMini (§7, wide only) ----

/** One cell per day since onset with that day's SeverityMark; today dashed hollow until answered; "meestal weg" = band. */
@Composable
fun HealMini(cells: List<HealCell>, usualLabel: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Column(modifier.clearAndSetSemantics { }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            cells.forEachIndexed { i, cell ->
                Box(
                    Modifier.width(28.dp).height(20.dp).then(if (cell.usual) Modifier.background(c.surface2) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(12.dp)) {
                        val center = Offset(size.width / 2, size.height / 2)
                        val r = size.minDimension / 2 - 1.dp.toPx()
                        val sev = cell.severity.toSeverity()
                        when {
                            cell.pending -> drawPendingCircle(center, r, c.ink2)
                            sev != null -> drawSeverity(sev, center, r, c.ink)
                            else -> drawLine(c.hair, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
                        }
                    }
                    if (cell.usual && i == cells.indexOfFirst { it.usual }) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(c.edge, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())))
                        }
                    }
                }
            }
        }
        Row {
            cells.forEach { cell ->
                Text(cell.label, style = Gc.type.chart, color = if (cell.today) c.ink else c.ink3, textAlign = TextAlign.Center, modifier = Modifier.width(28.dp))
            }
        }
        // The "meestal weg" key under the cells, starting at the first usual day (never clipped by a narrow column).
        val firstUsual = cells.indexOfFirst { it.usual }
        if (firstUsual >= 0) Text(usualLabel, style = Gc.type.chart, color = c.ink2, modifier = Modifier.padding(start = (28 * firstUsual).dp))
    }
}

// ---- Small parts ----

/** The small stair beside a word ("Zwaar", "Rust"), 22 x 12: a drawn sign, so it grows with the text as the arrows do (#283, #320). */
@Composable
internal fun MiniStair(step: Int, fill: Color = Gc.colors.ink) = StairGlyph(step, width = gcIconSize(22.dp), height = gcIconSize(12.dp), fill = fill)

/** "Rustige dag" with its stair: never one without the other (§6). Drawn only (#304): the verdict under it begins with "Advies: Rustige dag, stap 2 van 4". */
@Composable
fun StairWord(step: Int, word: String, modifier: Modifier = Modifier, scale: Float = 1f, tone: DayTone? = null) {
    Row(modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
        if (tone == null) {
            StairGlyph(step, width = (34 * scale).dp, height = (18 * scale).dp)
            Text(" $word", style = Gc.type.subhead, color = Gc.colors.ink)
        } else {
            // v5 §4: the stair 52 x 26 filled in `sig` with a 1.2 pt `ink2` outline; the day word 20 pt in `sig`. Three carriers: colour, word, step.
            StairGlyph(
                step, width = (52 * scale).dp, height = (26 * scale).dp, fill = tone.sig, outlineColor = tone.ink2, baseColor = tone.ink2,
                track = Color.Transparent, outlineWidth = 1.2.dp,
            )
            Text(" $word", style = Gc.type.dayWord, color = tone.sig, softWrap = false, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** A 2 pt ink left rule with text (disagreement, rest; §7 VerdictHeader `Note`). */
@Composable
fun Note(text: Rich, modifier: Modifier = Modifier) {
    val ink = Gc.colors.ink
    Box(modifier.fillMaxWidth().drawBehind { drawLine(ink, Offset(1.dp.toPx(), 0f), Offset(1.dp.toPx(), size.height), 2.dp.toPx()) }.padding(start = 12.dp, top = 2.dp, bottom = 2.dp)) {
        RichText(text, Gc.type.subheadRegular, color = Gc.colors.ink2)
    }
}

/**
 * "Past / Liever niet" (or "Slaap / Morgen"): a label column and the text. At an accessibility size the label sits above its text
 * (design pass S1: an 86 pt label column broke "Liever niet" inside the word at AX5).
 */
@Composable
fun FitsList(rows: List<FitRow>, modifier: Modifier = Modifier, labelColor: Color = Gc.colors.ink2, textColor: Color = Gc.colors.ink, column: Dp? = null) {
    if (rows.isEmpty()) return
    val ax = Gc.a11y.accessibilitySize
    // The column of labels is as wide as its longest label plus 12, never under 86: at the largest usual size "Liever niet" was cut in the 86 (#323).
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val labelStyle = Gc.type.subhead
    val labels = rows.map { it.label }
    val own = remember(labels, labelStyle, density) {
        with(density) { maxOf(86.dp, (labels.maxOfOrNull { measurer.measure(it, labelStyle, softWrap = false).size.width } ?: 0).toDp() + 12.dp) }
    }
    // [column]: the group's column (a label above the list counts too), set only once text is larger than the default (system.md 15.2).
    val labelWidth = column ?: own
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (ax) 8.dp else 4.dp)) {
        rows.forEach { r ->
            if (ax) {
                Column {
                    Text(r.label, style = Gc.type.subhead, color = labelColor)
                    RichText(r.text, Gc.type.subheadRegular, color = textColor)
                }
            } else {
                Row {
                    Text(r.label, style = Gc.type.subhead, color = labelColor, modifier = Modifier.width(labelWidth))
                    RichText(r.text, Gc.type.subheadRegular, color = textColor, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** LearningRows (§7, must-fix 8): mark + name, a progress bar, the count. */
@Composable
fun LearningRows(rows: List<LearningRow>, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (ax) 12.dp else 6.dp)) {
        rows.forEach { r ->
            val bar: @Composable (Modifier) -> Unit = { m ->
                Canvas(m) {
                    drawRoundRect(c.surface2, cornerRadius = CornerRadius(3.dp.toPx()))
                    drawRoundRect(c.ink, size = Size(size.width * r.progress, size.height), cornerRadius = CornerRadius(3.dp.toPx()))
                }
            }
            // At an accessibility size the name, the bar and the count stand under each other: a 110 pt name column broke the name per letter (#327).
            if (ax) {
                Column(Modifier.semantics(mergeDescendants = true) { }) {
                    dev.opencoach.mobile.ui.screens.today.MarkedHead(r.mark, r.name, Gc.type.subhead, c.ink)
                    bar(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(6.dp))
                    Text(r.text, style = Gc.type.footnote, color = c.ink2)
                }
                return@forEach
            }
            Row(Modifier.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
                MarkGlyph(r.mark, Modifier.size(gcIconSize(12.dp)))
                Text(" ${r.name}", style = Gc.type.subhead, color = c.ink, modifier = Modifier.width(110.dp))
                bar(Modifier.weight(1f).height(6.dp))
                Text("  ${r.text}", style = Gc.type.footnote, color = c.ink2)
            }
        }
    }
}

/** "Alle cijfers en de methode ›" with a preview of what is behind it (§3.1 item 5). */
@Composable
fun Door(title: String, preview: String, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Panel(modifier.gcClickable(role = Role.Button, shape = Gc.shapes.panel, onClick = onOpen).semantics(mergeDescendants = true) { }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Gc.type.takeaway, color = Gc.colors.ink2)
                Text(preview, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(top = 2.dp))
            }
            Icon(GcIcons.ChevronRight, contentDescription = null, tint = Gc.colors.ink2, modifier = Modifier.size(gcIconSize(18.dp)))
        }
    }
}

/**
 * "‹ Instellingen" in a bar of the Compose chrome (#323 part B): the back arrow and the label of a page's bar. At the usual size the arrow is a larger
 * "‹" beside the label, centred (as it was). At an accessibility size the label may break at a hyphen point ("Instel-lingen") and the centred arrow stood
 * beside its SECOND line: the arrow is then the first character of the label's own text, so it stands at the first line.
 */
@Composable
fun BackLabel(label: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, onClick = onBack), verticalAlignment = Alignment.CenterVertically) {
        // What is read stays what the two texts of the default size say together ("‹ " and the label), not the no-break space.
        if (Gc.a11y.accessibilitySize) BackText("‹ $label", style = Gc.type.body, color = Gc.colors.ink)
        else {
            Text("‹ ", style = Gc.type.title3, color = Gc.colors.ink)
            Text(label, style = Gc.type.body, color = Gc.colors.ink)
        }
    }
}

/**
 * The ONE part for every back link written as text ("‹ Vandaag", #323 code review 7): as soon as text is larger than the default the arrow and the word
 * are one text joined with a no-break space, so the arrow never stands alone on a line above its word and the word is fitted by the text layer (it breaks
 * at its own hyphen point with a drawn "-", never inside a letter group that has none). The plain "‹ x" at the default size is untouched. What is read
 * stays the plain text ([text]). [text] starts with "‹ "; any other text is drawn as it is.
 */
@Composable
internal fun BackText(text: String, modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = Gc.type.body, color: Color = Gc.colors.ink) {
    val joined = if (Gc.a11y.scale(dev.opencoach.mobile.ui.theme.TextStyleKey.Body) > 1f && text.startsWith("‹ ")) "‹${Char(0xA0)}${text.removePrefix("‹ ")}" else text
    Text(joined, modifier.spokenAs(text, joined), style = style, color = color)
}

/** "‹ Vandaag": the back link of a pushed page. */
@Composable
fun BackLink(text: String, onBack: () -> Unit) {
    // Under the native shell the NavigationStack owns back (v4 §9, LocalUseNativeNavigation).
    if (dev.opencoach.mobile.ui.LocalNativeNav.current != null) return
    Box(Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, onClick = onBack), contentAlignment = Alignment.CenterStart) {
        BackText(text)
    }
}

/** The source of a number (§7 AllNumbersRow): Garmin · onze berekening · jouw log. */
@Composable
fun SourcePill(text: String) {
    val shape = dev.opencoach.mobile.ui.theme.lineCapsule(Gc.type.caption, 2.dp)
    Box(Modifier.clip(shape).border(BorderStroke(1.dp, Gc.colors.hair), shape).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, style = Gc.type.caption, color = Gc.colors.ink2)
    }
}

/** A thin rule between rows inside a panel, dashed for the healing line (§7). */
@Composable
fun DashedRule(modifier: Modifier = Modifier) {
    val hair = Gc.colors.hair
    Canvas(modifier.fillMaxWidth().height(1.dp)) {
        drawLine(hair, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
    }
}

/** A key-value row: label left, value right in bold. */
@Composable
fun KvRow(label: String, value: String, modifier: Modifier = Modifier) {
    // #77 review: at an accessibility size the value stands under its label (the two side by side leave the label a few letters a line).
    if (Gc.a11y.accessibilitySize) {
        Column(modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { }) {
            Text(label, style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.fillMaxWidth())
            Text(value, style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.fillMaxWidth())
        }
        return
    }
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { }) {
        Text(label, style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.weight(1f))
        Text(value, style = Gc.type.subhead, color = Gc.colors.ink)
    }
}
