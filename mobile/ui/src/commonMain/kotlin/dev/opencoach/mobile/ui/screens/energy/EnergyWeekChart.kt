package dev.opencoach.mobile.ui.screens.energy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.api.EnergyWeek
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.text.EnergyWeekShown
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.tabular

/** Test tags of "Terugkijken". */
internal object WeekTags {
    const val ROOT = "energy-week"
    const val PERIOD = "energy-week-period"
    const val ANNOUNCE = "energy-week-announce"
    const val EARLIER = "energy-week-earlier"
    const val LATER = "energy-week-later"
    const val STEP_ERROR = "energy-week-step-error"
    const val STEP_RETRY = "energy-week-step-retry"
    const val RETRY = "energy-week-retry"
    const val OLD = "energy-week-old"
    const val CONSENT = "energy-week-consent"
    const val DAYS = "energy-week-days"
    const val MEASURED = "energy-week-measured"
    const val KEY = "energy-week-key"
    const val LIMIT = "energy-week-limit"
    const val CHART = "energy-week-chart"
    const val DAY = "energy-week-day-"
    const val TIME = "energy-week-time-"
    const val NUMBER = "energy-week-number-"
    const val NONE_LIST = "energy-week-none-list"
    const val PART_LIST = "energy-week-part-list"
    const val OWN = "energy-week-own"
    const val OWN_DAY = "energy-week-own-day-"
    const val TABLE = "energy-week-table"
    const val SCORE = "energy-week-score-"
    const val NOTHING = "energy-week-nothing"
    const val EXPLAIN = "energy-week-explain"
    const val WEEKS = "energy-week-weeks"
    const val HOW = "energy-week-how"
    const val SEVEN = "energy-week-seven"
    const val TWELVE = "energy-week-twelve"
    const val SMALL = "energy-week-small"
    const val FEW = "energy-week-few"
    const val HALF_OWN = "energy-week-half-own"
    const val HALF_MEASURED = "energy-week-half-measured"
    const val PICTURE = "energy-week-picture-"
    const val LABEL_TOP = "energy-week-label-top"
    const val LABEL_ZERO = "energy-week-label-zero"
    const val WEEKDAY = "energy-week-weekday-"
    const val ROW = "energy-week-row-"
    const val PIC_TOP = "energy-week-pic-top-"
    const val PIC_ZERO = "energy-week-pic-zero-"
    const val PIC_PLOT = "energy-week-pic-plot-"
    const val PIC_AVG = "energy-week-pic-avg-"
    const val PIC_DATE = "energy-week-pic-date-"
    const val NAME = "energy-week-name-"
}

private val WIDE_LEFT = 88.dp

/** The room left of the plot in the wide form: the "100" and "0" of the scale, and the names of the rows of the table. */
internal fun weekLeft(wide: Boolean): Dp = if (wide) WIDE_LEFT else 0.dp

/**
 * The seven days as one chart (design 6b, 6c): borders, base line and limit, the plates of the numbers, the line, the dots, the numbers; under it the
 * weekdays with their time, or the seven sentences. The drawing is hidden from a screen reader, which hears one stop per day with its sentence
 * (design 9); in the sentence form the visible list is that stop.
 */
@Composable
internal fun WeekChart(week: EnergyWeek, seven: EnergyWeekShown.Seven, wide: Boolean) {
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val leftW = weekLeft(wide)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val plotW = maxWidth - leftW
        val plotWd = plotW.value.toDouble()
        val colW = plotW / 7
        val h = EnergyWeekShown.chartHeight(wide, ax)
        val numSize = EnergyWeekShown.numberSize(ET.text.fontSize.value.toDouble(), plotWd)
        val numStyle = ET.textStrong.tabular().copy(fontSize = numSize.sp, fontWeight = FontWeight(680))
        val timeStyle = ET.small.tabular()
        // the scale's labels and the weekdays never exceed the number beside the chart
        val labelSize = minOf(ET.small.fontSize.value, numSize.toFloat())
        val labelStyle = ET.small.copy(fontSize = labelSize.sp, lineHeight = (ET.small.lineHeight.value * labelSize / ET.small.fontSize.value).sp)
        fun widthOf(text: String, style: androidx.compose.ui.text.TextStyle): Double = with(density) { measurer.measure(AnnotatedString(text), style, maxLines = 1, softWrap = false).size.width.toDp().value.toDouble() }
        val timeW = widthOf("00:00", timeStyle)
        val sentences = EnergyWeekShown.sentencesInstead(ax, colW.value.toDouble(), timeW)
        // the digits' box is as high as the digits are large; the plate adds its own air
        val numH = numSize * 1.0
        val reserve = EnergyWeekShown.belowBase(numSize).dp
        val TOP = if (wide) 20.dp else EnergyWeekShown.chartTop(labelSize.toDouble()).dp
        val runs = remember(week.days) { EnergyWeekShown.runs(week.days) }
        val dots = remember(week.days) { EnergyWeekShown.dots(week.days) }
        val boxes = dots.map { d ->
            val w = widthOf(d.level.toString(), numStyle)
            val top = EnergyWeekShown.numberTop(d.level, h)
            EnergyWeekShown.NumBox(d.x / 7 * plotWd - w / 2, w, top, top + numH)
        }
        val dx = EnergyWeekShown.pushApart(boxes, plotWd)
        val placed = boxes.mapIndexed { i, b -> b.copy(l = b.l + dx[i]) }
        val labelW = widthOf("100", labelStyle)
        val zero = EnergyWeekShown.zeroShown(placed, h, if (wide) 0.0 else labelW)
        val total = TOP + h.dp + reserve
        Column {
            Box(Modifier.fillMaxWidth()) {
                Column {
                    Box(Modifier.fillMaxWidth().height(total).testTag(WeekTags.CHART).clearAndSetSemantics {}) {
                        Canvas(Modifier.padding(start = leftW).width(plotW).height(total)) {
                            val topPx = TOP.toPx()
                            val hPx = h.toFloat().dp.toPx()
                            val wPx = size.width
                            val colPx = wPx / 7
                            fun y(level: Double): Float = topPx + ((100 - level) / 100.0).toFloat() * hPx
                            val hair = 1.dp.toPx()
                            drawLine(c.hair, Offset(0f, topPx), Offset(wPx, topPx), hair)
                            for (k in 1..6) drawLine(c.hair, Offset(k * colPx, topPx), Offset(k * colPx, topPx + hPx), hair)
                            drawLine(c.edge, Offset(0f, topPx + hPx), Offset(wPx, topPx + hPx), hair)
                            val limit = y(week.threshold.toDouble())
                            drawLine(c.ink2, Offset(0f, limit), Offset(wPx, limit), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
                            placed.forEach { n ->
                                val b = EnergyWeekShown.plate(n, h, plotWd)
                                drawRect(c.surface, Offset(b.l.toFloat().dp.toPx(), topPx + b.t.toFloat().dp.toPx()), androidx.compose.ui.geometry.Size((b.w).toFloat().dp.toPx(), (b.b - b.t).toFloat().dp.toPx()))
                            }
                            val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            runs.forEach { run ->
                                val first = run.first()
                                if (run.size == 1) {
                                    val x = (first.x / 7).toFloat() * wPx
                                    drawLine(c.bb, Offset(x - 2.dp.toPx(), y(first.level.toDouble())), Offset(x + 2.dp.toPx(), y(first.level.toDouble())), 2.dp.toPx(), cap = StrokeCap.Round)
                                } else {
                                    val path = Path()
                                    run.forEachIndexed { i, p ->
                                        val x = (p.x / 7).toFloat() * wPx
                                        if (i == 0) path.moveTo(x, y(p.level.toDouble())) else path.lineTo(x, y(p.level.toDouble()))
                                    }
                                    drawPath(path, c.bb, style = stroke)
                                }
                            }
                            dots.forEach { d -> drawCircle(c.bb, 5.5.dp.toPx(), Offset((d.x / 7).toFloat() * wPx, y(d.level.toDouble()))) }
                        }
                        // the scale: "100" above the top line and "0" under the base line on a phone, left of them in the wide form
                        if (wide) {
                            Text("100", Modifier.offset(0.dp, TOP - 8.dp).width(leftW - 8.dp), color = c.ink2, style = labelStyle, textAlign = TextAlign.End, maxLines = 1)
                            if (zero) Text("0", Modifier.offset(0.dp, TOP + h.dp - 8.dp).width(leftW - 8.dp), color = c.ink2, style = labelStyle, textAlign = TextAlign.End, maxLines = 1)
                        } else {
                            Text("100", Modifier.offset(0.dp, 0.dp).testTag(WeekTags.LABEL_TOP), color = c.ink2, style = labelStyle, maxLines = 1)
                            if (zero) Text("0", Modifier.offset(0.dp, TOP + h.dp + 2.dp).testTag(WeekTags.LABEL_ZERO), color = c.ink2, style = labelStyle, maxLines = 1)
                        }
                        dots.forEachIndexed { i, d ->
                            Text(
                                d.level.toString(),
                                Modifier.offset(leftW + placed[i].l.toFloat().dp, TOP + placed[i].t.toFloat().dp).testTag(WeekTags.NUMBER + d.day),
                                color = c.ink, style = numStyle, maxLines = 1, softWrap = false,
                            )
                        }
                    }
                    Row(Modifier.padding(start = leftW).fillMaxWidth().clearAndSetSemantics {}, verticalAlignment = Alignment.Top) {
                        seven.days.forEach { d ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                // the weekday has the number's limit too, so that it is never larger than the number beside the chart
                                Text(
                                    if (wide) "${d.weekday} ${d.dayNumber}" else d.weekday, Modifier.testTag(WeekTags.WEEKDAY + d.index), color = c.ink,
                                    style = labelStyle.copy(fontWeight = FontWeight(640)), maxLines = 1, softWrap = false,
                                )
                                if (!sentences) {
                                    val under = when {
                                        d.lowestTime != null -> d.lowestTime
                                        wide && d.kind == EnergyWeekShown.Kind.NONE && seven.noneInColumn -> seven.noneWord
                                        wide && d.kind == EnergyWeekShown.Kind.PART -> seven.partWord
                                        else -> null
                                    }
                                    if (under != null) Text(under, Modifier.testTag(WeekTags.TIME + d.index), color = c.ink2, style = timeStyle, textAlign = TextAlign.Center, softWrap = under != d.lowestTime)
                                }
                            }
                        }
                    }
                }
                if (!sentences) Row(Modifier.padding(start = leftW).fillMaxWidth().matchParentSize()) {
                    seven.days.forEach { d ->
                        val s = d.sentence
                        if (s == null) Spacer(Modifier.weight(1f)) else Box(Modifier.weight(1f).fillMaxHeight().testTag(WeekTags.DAY + d.index).spokenOnce(s))
                    }
                }
            }
            // seven separate statements stand further apart than the lines inside one
            if (sentences) Column(Modifier.padding(top = Gc.spacing.s12), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s24)) {
                // drawn with no-break spaces ("punt 31,"), spoken with plain ones
                seven.days.forEach { d -> d.sentence?.let { Text(EnergyWeekShown.glueDay(it), Modifier.fillMaxWidth().testTag(WeekTags.DAY + d.index).spokenOnce(it), color = c.ink, style = ET.text) } }
            } else if (!wide) {
                // the two small sentences are drawn on a phone only (the wide form says it in the column) and are not read: each day's own stop says it
                seven.noneList?.let { Text(it, Modifier.fillMaxWidth().padding(top = Gc.spacing.s8).testTag(WeekTags.NONE_LIST).clearAndSetSemantics {}, color = c.ink2, style = ET.small) }
                seven.partList?.let { Text(it, Modifier.fillMaxWidth().padding(top = Gc.spacing.s4).testTag(WeekTags.PART_LIST).clearAndSetSemantics {}, color = c.ink2, style = ET.small) }
            }
        }
    }
}

/**
 * The wide form of what was filled in (design 6c): a table that hangs under the chart, each day under its own piece of the line. Five rows, always all
 * five; an empty cell stays empty. Each day is one stop, which says the day's own sentence.
 */
@Composable
internal fun WeekTable(seven: EnergyWeekShown.Seven) {
    val c = Gc.colors
    val lang = LocalLang.current
    val words = lang.energy
    val names = listOf(words["energy.week.did"], lang.batteries["battery.name.BODY"], lang.batteries["battery.name.FEELING"], lang.batteries["battery.name.MIND"], words["energy.week.over"])
    Box(Modifier.fillMaxWidth().testTag(WeekTags.TABLE)) {
        Column(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            if (!seven.chart) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Spacer(Modifier.width(WIDE_LEFT))
                seven.days.forEach { d -> Text("${d.weekday} ${d.dayNumber}", Modifier.weight(1f), color = c.ink, style = ET.small.copy(fontWeight = FontWeight(640)), textAlign = TextAlign.Center, maxLines = 1) }
            }
            names.forEachIndexed { r, name ->
                // a line above each row, and 8 dp of air above and below inside it
                Hairline()
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag(WeekTags.ROW + r), verticalAlignment = if (r == 0) Alignment.Top else Alignment.CenterVertically) {
                    Text(name, Modifier.width(WIDE_LEFT), color = c.ink, style = ET.small)
                    seven.days.forEach { d ->
                        val own = d.own
                        Column(Modifier.weight(1f).padding(horizontal = 1.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (own != null) when (r) {
                                0 -> own.moments.forEach { m -> TableMoment(m) }
                                1, 2, 3 -> own.scores.firstOrNull { it.part.ordinal == r - 1 }?.let { Text(it.value.toString(), color = c.ink, style = ET.textStrong.tabular(), textAlign = TextAlign.Center) }
                                else -> own.over?.let { Text(words[if (it) "energy.week.yes" else "energy.week.no"], color = c.ink, style = ET.text, textAlign = TextAlign.Center) }
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(start = WIDE_LEFT).fillMaxWidth().matchParentSize()) {
            seven.days.forEach { d ->
                val own = d.own
                if (own == null) Spacer(Modifier.weight(1f)) else Box(Modifier.weight(1f).fillMaxHeight().testTag(WeekTags.OWN_DAY + d.index).spokenOnce("${d.weekdayLong} ${d.dayNumber}. " + own.spoken) { heading() })
            }
        }
    }
}

/** One activity in the table: its name (broken with a hyphen when it is wider than its place), then its time and its length, which never break inside. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TableMoment(m: EnergyWeekShown.MomentLine) {
    val c = Gc.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FitName(m.name, ET.smallStrong, c.ink, TextAlign.Center)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            Text(m.time, color = c.ink, style = ET.small.tabular(), maxLines = 1, softWrap = false)
            m.duration?.let { Text(it, color = c.ink2, style = ET.small, maxLines = 1, softWrap = false) }
        }
    }
}

/** A name in the room it is given: whole where it fits, else broken with a drawn hyphen ([EnergyWeekShown.breakName]), never anywhere. */
@Composable
internal fun FitName(name: String, style: androidx.compose.ui.text.TextStyle, color: androidx.compose.ui.graphics.Color, align: TextAlign? = null, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val room = maxWidth
        val shown = remember(name, style, room, density) {
            EnergyWeekShown.breakName(name) { s -> with(density) { measurer.measure(AnnotatedString(s), style, maxLines = 1, softWrap = false).size.width.toDp() } <= room }
        }
        Text(shown, color = color, style = style, textAlign = align)
    }
}
