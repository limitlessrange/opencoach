package dev.opencoach.mobile.ui.screens.today

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import dev.opencoach.mobile.text.LoadChartScale
import dev.opencoach.mobile.text.SleepRows
import dev.opencoach.mobile.text.TodayLine
import dev.opencoach.mobile.ui.theme.tabular
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import dev.opencoach.mobile.ui.LocalBottomClearance
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.HistoryRange
import dev.opencoach.mobile.api.LoadDay
import dev.opencoach.mobile.api.RangeStatus
import dev.opencoach.mobile.api.RecoveryMetric
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.TrendDirection
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.i18n.week
import dev.opencoach.mobile.text.WeekText
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.ui.screens.plan.WeightRow
import dev.opencoach.mobile.text.Domain
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.SwitcherPlace
import dev.opencoach.mobile.ui.LocalDomainSwitcherInPage
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.DoorItem
import dev.opencoach.mobile.ui.components.bandEdge
import dev.opencoach.mobile.ui.components.drawNormalBand
import dev.opencoach.mobile.ui.components.DoorList
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.KvRow
import dev.opencoach.mobile.ui.components.MarkGlyph
import dev.opencoach.mobile.ui.components.Metric
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.PeriodAndKey
import dev.opencoach.mobile.ui.components.RichText
import dev.opencoach.mobile.ui.components.Segmented
import dev.opencoach.mobile.ui.components.drawMetricShape
import dev.opencoach.mobile.ui.components.drawnOnly
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.theme.Gc

// Design v4 detail pages (system.md §5 "Detail page", D23, D24, §6 chart grammar): pushed; the domain switcher sits in
// the navigation bar (SwiftUI principal slot under the shell, our segmented under the Compose chrome); lede; one range
// control under it (7 d · 4 w · 3 m · 1 j, 248 × 32) driving every chart; cards; the door group last.

private val ranges = listOf(HistoryRange.WEEK, HistoryRange.FOUR_WEEKS, HistoryRange.THREE_MONTHS, HistoryRange.YEAR)

@Composable
internal fun DomainPageV4(
    store: TodayStore, status: Status, domain: Domain, onBack: () -> Unit, open: (TodaySub) -> Unit, onOpen: (String) -> Unit,
    plan: PlanStore? = null,
    /** ADR 0014 S9a: a Herstel card (`hrv` | `rhr` | `bb`) to bring into view once, when the page is composed. */
    focus: String? = null,
) {
    val cardViews = remember { HERSTEL_FOCUS.associateWith { BringIntoViewRequester() } }
    // The floating tab bar covers the bottom of the scroll area: the rect brought into view reaches that far below the card, so the
    // card's bottom lands above the bar, not under it.
    val clearancePx = with(LocalDensity.current) { LocalBottomClearance.current.toPx() }
    val cardSizes = remember { mutableMapOf<String, IntSize>() }
    LaunchedEffect(focus) {
        val target = focus?.let { cardViews[it] } ?: return@LaunchedEffect
        // The cards are laid out in the page's first frames; ask once they have a place.
        withFrameNanos { }
        withFrameNanos { }
        val size = cardSizes[focus]
        target.bringIntoView(size?.let { Rect(0f, 0f, it.width.toFloat(), it.height + clearancePx) })
    }
    val lang = LocalLang.current
    val t = lang.v3
    val v4 = lang.v4
    val c = Gc.colors
    val answer = remember(status, lang, domain) {
        when (domain) {
            Domain.PERFORMING -> StatusText.performing(status, lang) { true }
            Domain.RECOVERY -> StatusText.recovery(status, lang) { true }
            Domain.SLEEP -> StatusText.sleep(status, lang) { true }
        }
    }
    val mark = when (domain) {
        Domain.PERFORMING -> Mark.LOAD
        Domain.RECOVERY -> Mark.HRV
        Domain.SLEEP -> Mark.SLEEP
    }
    var rangeIndex by rememberSaveable { mutableStateOf(1) }
    val range = ranges[rangeIndex]
    Page(maxWidth = 1240.dp) {
        BoxWithConstraints {
            val wide = maxWidth >= 820.dp
            Column {
                // #90: exactly one switcher. Compose chrome: back + switcher as one bar. Under the shell: the native bar's picker (iPad, normal text) or,
                // when the shell says so (a phone, large text), the segmented alone at the top of the page; the bar then has the title and back.
                when (SwitcherPlace.of(LocalNativeNav.current != null, LocalDomainSwitcherInPage.current)) {
                    SwitcherPlace.OWN_BAR -> DomainBar(domain, onBack, withBack = true) { open(TodaySub.DomainPage(it)) }
                    SwitcherPlace.IN_PAGE -> DomainBar(domain, onBack, withBack = false) { open(TodaySub.DomainPage(it)) }
                    SwitcherPlace.NATIVE_BAR -> Unit
                }
                MarkedHead(mark, answer.label, Gc.type.subhead, c.ink2, Modifier.padding(top = 12.dp).testTag(TodayTags.MARKED_HEAD))
                Text(
                    buildAnnotatedString {
                        withStyle(Gc.type.lede.toSpanStyle()) { append("${answer.word}. ") }
                        withStyle(Gc.type.ledeTail.toSpanStyle()) { append(cap(plainLine(answer.line))) }
                    },
                    style = Gc.type.lede,
                    color = c.ink,
                    modifier = Modifier.padding(top = 4.dp, end = if (wide) 240.dp else 0.dp),
                )
                // D24: under the lede, left, ≤ 248 × 32, 13 pt labels, visibly smaller than the switcher.
                Box(Modifier.padding(top = 24.dp, bottom = 16.dp).widthIn(max = 248.dp)) {
                    Segmented(v4.ranges, rangeIndex, { rangeIndex = it }, minHeight = 26.dp, a11yLabel = v4.rangeNames[rangeIndex])
                }
                val history by store.history(range).state.collectAsState()
                val days = (history as? LoadState.Data)?.value?.days.orEmpty()
                val cards: List<@Composable () -> Unit> = when (domain) {
                    Domain.RECOVERY -> status.recovery.metrics.map { m ->
                        {
                            val metric = when (m.metric) {
                                RecoveryMetric.HRV -> Metric.HRV
                                RecoveryMetric.RESTING_HR -> Metric.RHR
                                else -> Metric.BB
                            }
                            val values = days.map {
                                when (m.metric) {
                                    RecoveryMetric.HRV -> it.hrv
                                    RecoveryMetric.RESTING_HR -> it.restingHr
                                    else -> it.bodyBatteryAtWake
                                }
                            }.ifEmpty { m.last7.map { it.value } }
                            val name = when (m.metric) {
                                RecoveryMetric.HRV -> t.hrvName
                                RecoveryMetric.RESTING_HR -> t.rhrName
                                else -> "${t.bbName} ${lang.dict.v2.unitAtWake}"
                            }
                            val unit = m.unit?.takeIf { it == "ms" }
                            val when_ = if (m.metric == RecoveryMetric.BODY_BATTERY_AT_WAKE) v4.thisMorning else v4.tonight
                            val below = when (m.range?.status) {
                                RangeStatus.BELOW -> true
                                RangeStatus.ABOVE -> false
                                else -> null
                            }
                            val low = m.range?.low
                            val high = m.range?.high
                            val takeaway = buildString {
                                append(formatNumber(m.value, lang)); if (unit != null) append(" $unit")
                                append(" $when_")
                                if (low != null && high != null) append(", ${t.placeWord(below, formatNumber(low, lang), formatNumber(high, lang)).replace(" · ", " (")})")
                                // S32: a value IN_RANGE but worse than the last 7 days says so.
                                TodayLine.lastSevenDaysClause(m, lang)?.let { append(it) }
                                append(".")
                            }
                            val key = when (m.metric) {
                                RecoveryMetric.HRV -> "hrv"
                                RecoveryMetric.RESTING_HR -> "rhr"
                                RecoveryMetric.BODY_BATTERY_AT_WAKE -> "bb"
                                else -> "other" // UNKNOWN: its own key, never the body-battery card's
                            }
                            Box(Modifier.testTag(TodayTags.HERSTEL_CARD + key).onSizeChanged { cardSizes[key] = it }.then(cardViews[key]?.let { Modifier.bringIntoViewRequester(it) } ?: Modifier)) {
                            MetricCard(
                                metric, name, takeaway, values, low, high,
                                endLabel = formatNumber(m.value, lang) + (unit?.let { " $it" } ?: ""),
                                spanLabel = v4.rangeNames[rangeIndex],
                                kv = listOfNotNull(
                                    if (low != null && high != null) v4.yourNormalFor to "${formatNumber(low, lang)}–${formatNumber(high, lang)}${unit?.let { " $it" } ?: ""}" else null,
                                    values.filterNotNull().takeIf { it.isNotEmpty() }?.let { v4.averageOver(v4.rangeNames[rangeIndex]) to formatNumber(it.average(), lang) + (unit?.let { u -> " $u" } ?: "") },
                                ),
                            )
                            }
                        }
                    }
                    // V5-2 §15.1: the Slaap page's second card holds the three rows with their source chips (the web's Slaap page has both cards).
                    Domain.SLEEP -> listOf<@Composable () -> Unit> {
                        val needs = status.sleepStress.last7.associate { it.date to it.needMinutes?.toDouble() }
                        val need = (status.sleepStress.night?.needMinutes ?: status.sleepStress.needTonightMinutes)?.toDouble()
                        val slept = days.map { it.sleepSeconds?.div(60.0) }.ifEmpty { status.sleepStress.last7.map { it.sleepMinutes?.toDouble() } }
                        val dates = days.map { it.date }.ifEmpty { status.sleepStress.last7.map { it.date } }
                        SleepCard(slept, dates.map { needs[it] ?: need }, v4.rangeNames[rangeIndex], answer.line.let(::plainLine))
                    } + listOf<@Composable () -> Unit>({ SleepRowsCard(status) })
                    // ADR 0021 D46: the weight row is the last card before the doors; it does not follow the range control (its window is 90 days).
                    Domain.PERFORMING -> buildList<@Composable () -> Unit> {
                        add { LoadSmallMultiples(status.performing.days.takeLast(if (range == HistoryRange.WEEK) 7 else 28), status) }
                        add { Vo2Card(status) }
                        if (plan != null) add { WeightRow(plan.weight, card = true, wide = wide) }
                    }
                }
                if (domain == Domain.PERFORMING && plan != null) LaunchedEffect(plan) { plan.weight.reload() }
                if (wide) {
                    cards.chunked(2).forEach { pair ->
                        Row(Modifier.padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            pair.forEach { card -> Box(Modifier.weight(1f)) { card() } }
                            if (pair.size == 1) Box(Modifier.weight(1f))
                        }
                    }
                } else {
                    cards.forEach { card -> Box(Modifier.padding(bottom = 16.dp)) { card() } }
                }
                // D23: the doors at the end of every domain page, one grouped list.
                // ADR 0020 D28: the Presteren page gets a lead door with the effective sentence as its small line.
                val weekDoor = if (domain == Domain.PERFORMING && status.performing.week != null) {
                    listOf(DoorItem(lang.week.door, WeekText.doorPreview(status, lang)) { open(TodaySub.Week) })
                } else emptyList()
                DoorList(
                    weekDoor + listOf(
                        DoorItem(t.door, v4.methodPreview) { open(TodaySub.Numbers) },
                        DoorItem(v4.inVerloop, v4.inVerloopPreview) { onOpen("days") },
                    ),
                    Modifier.padding(top = 8.dp).then(if (wide) Modifier.widthIn(max = 560.dp) else Modifier),
                    onSurface = true,
                )
            }
        }
    }
}

private fun cap(s: String) = if (s.isEmpty()) s else s[0].uppercaseChar() + s.substring(1)
private fun plainLine(r: dev.opencoach.mobile.text.Rich) = r.joinToString("") { it.text }

/** Compose chrome: ‹ + the domain switcher (our segmented, D23). */
@Composable
private fun DomainBar(domain: Domain, onBack: () -> Unit, withBack: Boolean, onSwitch: (Domain) -> Unit) {
    val t = LocalLang.current.v3
    val domains = listOf(Domain.PERFORMING, Domain.RECOVERY, Domain.SLEEP)
    val backLabel = t.back(LocalLang.current.dict.common.nav.today)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (withBack) Box(Modifier.size(44.dp).gcClickable(role = Role.Button, onClick = onBack).spokenOnce(backLabel), contentAlignment = Alignment.CenterStart) {
            dev.opencoach.mobile.ui.components.BackText("‹", style = Gc.type.title3)
        }
        Box(Modifier.weight(1f).testTag(TodayTags.DOMAIN_SWITCHER)) {
            Segmented(listOf(t.domainPerforming, t.domainRecovery, t.domainSleep), domains.indexOf(domain), { onSwitch(domains[it]) }, minHeight = 32.dp, hug = true, startWhenStacked = true)
        }
    }
}

/** The vertical scale of the VO2 max chart: the series and the normal band (first ± 1), 12 % of air above and below. */
internal class Vo2Scale(values: List<Double?>, first: Double) {
    private val all = values.filterNotNull() + listOf(first - 1, first + 1)
    private val pad = (all.max() - all.min()) * 0.12
    private val lo = all.min() - pad
    private val hi = all.max() + pad

    /** How far down from the top of the plot [v] stands, 0 (top) to 1 (bottom). */
    fun fracFromTop(v: Double): Float = (1 - (v - lo) / (hi - lo)).toFloat()
}

/** Where the value at a chart's end stands: the [gutter] it has to the right of the plot, and its [height]. */
internal class EndLabel(val gutter: Dp, private val height: Dp) {
    /** Its top in a chart of [chart] high, level with the value at [frac] from the top and always inside the chart. */
    fun top(chart: Dp, frac: Float): Dp = (chart * frac - height / 2).coerceIn(0.dp, chart - height)
}

/**
 * The room of a chart's end label: [gutter] and 18 high as drawn for the usual size; at large text the label is wider and taller than that, and it
 * lay over the line and over the key under the chart (#283), so there both follow the label.
 */
@Composable
internal fun rememberEndLabel(label: String, style: androidx.compose.ui.text.TextStyle, gutter: Dp = 46.dp): EndLabel {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // 12 clears the now mark (radius 7) and the cap of the last bar, which else read as a minus before the value. The usual size keeps its gutter.
    val air = if (gcIconSize(12.dp) > 12.dp) 12.dp else 0.dp
    return remember(label, style, density, gutter, air) {
        with(density) {
            val size = measurer.measure(label, style, softWrap = false).size
            EndLabel(maxOf(gutter, size.width.toDp() + air), maxOf(18.dp, size.height.toDp()))
        }
    }
}

/**
 * A detail metric card (v4 §6): title with its mark, the takeaway, a chart that fills the card (band, 2 pt line, end
 * label in a 46 pt right gutter, now = shape r 5 with a ring and ink outline), span · "▭ je normaal" captions, then
 * key values. Scrub: a dashed ink rule follows the finger with the value; selection haptic per day.
 * The chart and what is written in and under it are drawn only (#304): the takeaway and the key values say all of it.
 */
@Composable
private fun MetricCard(
    metric: Metric,
    title: String,
    takeaway: String,
    values: List<Double?>,
    low: Double?,
    high: Double?,
    endLabel: String,
    spanLabel: String,
    kv: List<Pair<String, String>>,
) {
    val c = Gc.colors
    val v4 = LocalLang.current.v4
    val lang = LocalLang.current
    Panel {
        MarkedHead(metric.mark(), title, Gc.type.takeaway, c.ink, Modifier.testTag(TodayTags.MARKED_HEAD))
        Text(takeaway, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        val known = values.filterNotNull()
        if (known.size < 3) {
            // §6.11: no chart below 3 points.
            Text(LocalLang.current.v3.noNormalYet, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 12.dp))
        } else {
            var scrub by remember(values) { mutableStateOf<Int?>(null) }
            val ink = c.ink
            val endStyle = Gc.type.chartEnd.copy(fontWeight = FontWeight(640)).tabular()
            val end = rememberEndLabel(endLabel, endStyle)
            val gutterWidth = end.gutter
            Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(110.dp).testTag(TodayTags.METRIC_CHART)) {
                Canvas(
                    Modifier.fillMaxWidth().height(110.dp)
                        .pointerInput(values, gutterWidth) {
                            detectHorizontalDragGestures(onDragEnd = { scrub = null }, onDragCancel = { scrub = null }) { change, _ ->
                                val plotW = size.width - gutterWidth.toPx()
                                val i = ((change.position.x / plotW) * (values.size - 1)).toInt().coerceIn(0, values.lastIndex)
                                if (i != scrub) Haptics.selection()
                                scrub = i
                            }
                        },
                ) {
                    val gutter = gutterWidth.toPx()
                    val plotW = size.width - gutter
                    val all = known + listOfNotNull(low, high)
                    val pad = ((all.max() - all.min()).takeIf { it > 0 } ?: 1.0) * 0.12
                    val lo = all.min() - pad
                    val hi = all.max() + pad
                    fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
                    fun x(i: Int) = i * plotW / (values.size - 1).coerceAtLeast(1)
                    if (low != null && high != null) {
                        drawRect(metric.tint(c), Offset(0f, y(high)), Size(plotW, y(low) - y(high)))
                        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
                        val e = bandEdge(c, metric.color(c))
                        drawLine(e.color, Offset(0f, y(high)), Offset(plotW, y(high)), e.widthDp.dp.toPx(), pathEffect = if (e.dashed) dash else null)
                        drawLine(e.color, Offset(0f, y(low)), Offset(plotW, y(low)), e.widthDp.dp.toPx(), pathEffect = if (e.dashed) dash else null)
                    }
                    val path = Path()
                    var started = false
                    values.forEachIndexed { i, v -> if (v != null) { if (!started) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)); started = true } }
                    drawPath(path, metric.color(c), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                    val lastI = values.indexOfLast { it != null }
                    val lastV = values.getOrNull(lastI)
                    if (lastV != null) {
                        val p = Offset(x(lastI), y(lastV))
                        drawCircle(c.surface, 7.dp.toPx(), p)
                        drawMetricShape(metric, p, 10.dp.toPx(), metric.color(c))
                        drawCircle(ink, 5.dp.toPx(), p, style = Stroke(1.5.dp.toPx()))
                    }
                    scrub?.let { i ->
                        drawLine(ink, Offset(x(i), 0f), Offset(x(i), size.height), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
                    }
                }
                // End label (§6.9): ink on the card, in the 46 pt right gutter, at the last value's height.
                val lastV = values.lastOrNull { it != null }
                val allV = known + listOfNotNull(low, high)
                val padV = ((allV.max() - allV.min()).takeIf { it > 0 } ?: 1.0) * 0.12
                val frac = if (lastV == null) 0.5f else (1 - (lastV - (allV.min() - padV)) / ((allV.max() + padV) - (allV.min() - padV))).toFloat()
                Text(
                    endLabel,
                    style = endStyle,
                    color = c.ink,
                    modifier = Modifier.align(Alignment.TopEnd).offset(y = end.top(110.dp, frac)).drawnOnly().testTag(TodayTags.METRIC_END),
                )
                scrub?.let { i -> values.getOrNull(i)?.let { v -> Text(formatNumber(v, lang), style = Gc.type.caption, color = c.ink, modifier = Modifier.align(Alignment.TopStart).drawnOnly()) } }
            }
            PeriodAndKey(spanLabel, Modifier.fillMaxWidth().padding(top = 6.dp), Modifier.drawnOnly()) { NormalKey(metric) }
        }
        if (kv.isNotEmpty()) {
            Hairline(Modifier.padding(top = 12.dp))
            kv.forEachIndexed { i, (k, v) ->
                if (i > 0) Hairline()
                KvRow(k, v, Modifier.padding(vertical = 6.dp))
            }
        }
    }
}

/**
 * A head with its mark in front: the mark (11 dp, growing with the words as every drawn sign beside a word) stands level with the FIRST line, 8 dp
 * before the words, which keep one left edge when they wrap (two typed spaces indented only the first line at AX3/AX5).
 */
@Composable
internal fun MarkedHead(mark: Mark, text: String, style: androidx.compose.ui.text.TextStyle, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    val size = gcIconSize(11.dp)
    Row(modifier) {
        MarkGlyph(mark, Modifier.padding(top = tickTop(style, size)).size(size).testTag(TodayTags.MARKED_HEAD_MARK))
        Spacer(Modifier.width(8.dp))
        Text(text, style = style, color = color, modifier = Modifier.weight(1f).testTag(TodayTags.MARKED_HEAD_TEXT))
    }
}

/**
 * The "je normaal" legend key (V5-2 §15.4): a swatch that looks like the band it explains, the metric's `<m>-tint` fill and the same
 * 1 dp dashed `<m>` border as the chart's band edges (solid 2 dp in Increase Contrast), then the word. A key to a drawing: drawn only (#304).
 */
@Composable
internal fun NormalKey(metric: Metric?, word: String = LocalLang.current.v4.yourNormal, modifier: Modifier = Modifier) {
    val c = Gc.colors
    // No metric owns the band (the Verloop rows, each in its own tint with grey edges): the neutral `surface2` and `edge`, like the band.
    val tint = metric?.tint(c) ?: c.surface2
    val hue = metric?.color(c) ?: c.edge
    val e = bandEdge(c, hue)
    Row(modifier.testTag(TodayTags.NORMAL_KEY), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(width = gcIconSize(14.dp), height = gcIconSize(10.dp))) {
            drawRect(tint)
            val w = e.widthDp.dp.toPx()
            drawRect(
                e.color, Offset(w / 2, w / 2), Size(size.width - w, size.height - w),
                style = Stroke(w, pathEffect = if (e.dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())) else null),
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(word, style = Gc.type.chartKey, color = c.ink2, modifier = Modifier.drawnOnly())
    }
}

private fun Metric.mark(): Mark = when (this) {
    Metric.SLEEP -> Mark.SLEEP
    Metric.HRV -> Mark.HRV
    Metric.RHR -> Mark.RHR
    Metric.BB -> Mark.BB
    Metric.LOAD -> Mark.LOAD
}

/** Slaap page (§6.7): absolute bars + a per-day need tick; drawn only (#304), the takeaway and the rows of the next card say the numbers. */
@Composable
private fun SleepCard(slept: List<Double?>, needs: List<Double?>, spanLabel: String, takeaway: String) {
    val c = Gc.colors
    val t = LocalLang.current.v3
    val v4 = LocalLang.current.v4
    Panel {
        MarkedHead(Mark.SLEEP, t.sleepName, Gc.type.takeaway, c.ink, Modifier.testTag(TodayTags.MARKED_HEAD))
        Text(cap(takeaway), style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        if (slept.count { it != null } >= 3) {
            val max = ((slept.filterNotNull() + needs.filterNotNull()).maxOrNull() ?: 480.0) * 1.12
            val endStyle = Gc.type.chartEnd.copy(fontWeight = FontWeight(640)).tabular()
            val lastWords = slept.lastOrNull()?.let { SleepRows.duration(it.toInt(), LocalLang.current) }
            val end = rememberEndLabel(lastWords.orEmpty(), endStyle, LoadChartScale.GUTTER.dp)
            Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(110.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                fun y(v: Double) = (size.height * (1 - v / max)).toFloat()
                // The web's end label: the last night's duration in ink, in a right gutter, at the bar's height.
                val slot = (size.width - end.gutter.toPx()) / slept.size
                val bw = minOf(slot / 2f, 14.dp.toPx())
                drawLine(c.edge, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
                slept.forEachIndexed { i, v ->
                    val x = i * slot + (slot - bw) / 2
                    if (v != null) drawRect(c.sleep, Offset(x, y(v)), Size(bw, size.height - y(v)))
                    needs.getOrNull(i)?.let { n -> drawLine(c.ink, Offset(x - 2.dp.toPx(), y(n)), Offset(x + bw + 2.dp.toPx(), y(n)), 1.5.dp.toPx()) }
                    if (i == slept.lastIndex && v != null) drawRect(c.ink, Offset(x - 1.dp.toPx(), y(v) - 2.5.dp.toPx()), Size(bw + 2.dp.toPx(), 2.5.dp.toPx()))
                }
            }
            slept.lastOrNull()?.let { last ->
                val frac = (1 - last / max).toFloat()
                Text(
                    lastWords.orEmpty(), style = endStyle, color = c.ink,
                    modifier = Modifier.align(Alignment.TopEnd).offset(y = end.top(110.dp, frac)).testTag(TodayTags.SLEEP_END).drawnOnly(),
                )
            }
            }
            PeriodAndKey(spanLabel, Modifier.fillMaxWidth().padding(top = 6.dp), Modifier.drawnOnly()) {
                Text("— ${v4.need}", style = Gc.type.chartKey, color = c.ink2, modifier = Modifier.drawnOnly())
            }
        }
    }
}

/**
 * LoadTwoLines as small multiples (§6.12, no dual axis): the 7-day sum on the normal-week band, then the daily bars
 * below on their own scale. Drawn only (#304): the takeaway and the rows under it say the numbers.
 */
@Composable
private fun LoadSmallMultiples(days: List<LoadDay>, status: Status) {
    val c = Gc.colors
    val lang = LocalLang.current
    val t = lang.v3
    val v4 = lang.v4
    val p = status.performing
    Panel {
        MarkedHead(Mark.LOAD, v4.load7Title, Gc.type.takeaway, c.ink, Modifier.testTag(TodayTags.MARKED_HEAD))
        Text(t.loadTakeaway(p.state), style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        if (days.size >= 3) {
            val sums = days.map { it.acute7d }
            val nw = p.normalWeek
            val all = sums.filterNotNull() + listOfNotNull(nw?.low, nw?.high)
            val spread = ((all.maxOrNull() ?: 0.0) - (all.minOrNull() ?: 0.0)).takeIf { it > 0 } ?: 1.0
            val lo = ((all.minOrNull() ?: 0.0) - spread * 0.12).coerceAtLeast(0.0)
            val hi = (all.maxOrNull() ?: 0.0) + spread * 0.12
            val lastI = sums.indexOfLast { it != null }
            val endStyle = Gc.type.chartEnd.tabular()
            val endWords = sums.getOrNull(lastI)?.let { formatNumber(it, lang) }.orEmpty()
            // The bars under the line take the same gutter: one x scale for both.
            val end = rememberEndLabel(endWords, endStyle, LoadChartScale.GUTTER.dp)
            // V5-2 §15.6: the line, the bars and the now mark share ONE x scale (LoadChartScale) over the same plot, with the end value
            // written in the right gutter.
            Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(90.dp).testTag(TodayTags.LOAD_LINE)) {
                Canvas(Modifier.fillMaxSize()) {
                    if (all.isEmpty()) return@Canvas
                    val plot = size.width / density - end.gutter.value
                    fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
                    fun x(i: Int) = LoadChartScale.x(i, days.size, plot) * density
                    // The 7-day band: `load-tint` with the same dashed `load` top and bottom edges as the Herstel bands.
                    if (nw != null) drawNormalBand(c, y(nw.high), y(nw.low), right = plot * density, tint = c.loadTint, edgeColor = c.load)
                    val path = Path()
                    var started = false
                    sums.forEachIndexed { i, v -> if (v != null) { if (!started) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)); started = true } }
                    drawPath(path, c.load, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                    sums.getOrNull(lastI)?.let { last ->
                        val pt = Offset(x(lastI), y(last))
                        drawCircle(c.surface, 7.dp.toPx(), pt)
                        drawMetricShape(Metric.LOAD, pt, 10.dp.toPx(), c.load)
                    }
                }
                sums.getOrNull(lastI)?.let { last ->
                    val frac = (1 - (last - lo) / (hi - lo)).toFloat()
                    Text(
                        endWords, style = endStyle, color = c.ink,
                        modifier = Modifier.align(Alignment.TopEnd).offset(y = end.top(90.dp, frac)).drawnOnly(),
                    )
                }
            }
            // The gap between the plots holds the bars' label, placed explicitly on its bottom edge: it sits right above the bars and
            // clear of the line plot above and of the caption row under the bars.
            Box(Modifier.fillMaxWidth().heightIn(min = 24.dp)) {
                Text(v4.loadDailyTitle, style = Gc.type.chartEnd, color = c.ink2, modifier = Modifier.align(Alignment.BottomStart).testTag(TodayTags.LOAD_PER_DAY).drawnOnly())
            }
            Canvas(Modifier.fillMaxWidth().height(48.dp).testTag(TodayTags.LOAD_BARS)) {
                val max = (days.mapNotNull { it.load }.maxOrNull() ?: 1.0).coerceAtLeast(1.0) * 1.12
                val plot = size.width / density - end.gutter.value
                val bw = LoadChartScale.barWidth(plot, days.size) * density
                days.forEachIndexed { i, d ->
                    val v = d.load ?: 0.0
                    if (v > 0) {
                        val h = (size.height * v / max).toFloat()
                        drawRect(c.load, Offset(LoadChartScale.x(i, days.size, plot) * density - bw / 2, size.height - h), Size(bw, h))
                    }
                }
                // The now mark: an ink cap on the last day's bar, at the same x as the line's end dot.
                // §15.6: always on the last day (even a still-empty bar: the cap then sits on the axis), as the Today mini does.
                LoadChartScale.nowCapDay(days.size)?.let { i ->
                    val h = (size.height * (days[i].load ?: 0.0) / max).toFloat()
                    drawRect(c.ink, Offset(LoadChartScale.x(i, days.size, plot) * density - bw / 2 - 1.dp.toPx(), size.height - h - 3.dp.toPx()), Size(bw + 2.dp.toPx(), 2.5.dp.toPx()))
                }
                drawLine(c.edge, Offset(0f, size.height - 0.5f), Offset(plot * density, size.height - 0.5f), 1.dp.toPx())
            }
            // ONE caption row, under the bars: the span left, the "je normaal" key right.
            PeriodAndKey(v4.rangeNames[if (days.size <= 7) 0 else 1], Modifier.fillMaxWidth().padding(top = 6.dp).testTag(TodayTags.LOAD_CAPTION), Modifier.drawnOnly()) { NormalKey(Metric.LOAD) }
        }
        Hairline(Modifier.padding(top = 12.dp))
        KvRow(t.load7, formatNumber(p.load7d, lang), Modifier.padding(vertical = 6.dp))
        p.normalWeek?.let { KvRow(t.loadNormalWeek(it.weeks), "${formatNumber(it.low, lang)}–${formatNumber(it.high, lang)}", Modifier.padding(vertical = 6.dp)) }
    }
}

/** VO2 (§6): a band "gelijk" = first value ± 1, plot 96 high, the end labelled. */
@Composable
private fun Vo2Card(status: Status) {
    val c = Gc.colors
    val lang = LocalLang.current
    val t = lang.v3
    val v4 = lang.v4
    val vo2 = status.performing.fitness.vo2max ?: return
    val value = vo2.value ?: return
    Panel {
        val steady = vo2.direction != TrendDirection.UP && vo2.direction != TrendDirection.DOWN
        Text(t.vo2Takeaway(formatNumber(value, lang), steady, vo2.direction == TrendDirection.UP), style = Gc.type.takeaway, color = c.ink)
        Text(t.vo2Text, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        val values = vo2.series.map { it.value }
        val first = values.firstOrNull { it != null }
        if (values.count { it != null } >= 3 && first != null) {
            val end = rememberEndLabel(formatNumber(value, lang), Gc.type.chartEnd.tabular())
            // The scale is computed once: the plot and the end label both read it, so the label cannot drift from its dot.
            val scale = Vo2Scale(values, first)
            Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(96.dp).testTag(TodayTags.VO2_CHART)) {
                Canvas(Modifier.fillMaxWidth().height(96.dp)) {
                    val gutter = end.gutter.toPx()
                    val plotW = size.width - gutter
                    fun y(v: Double) = size.height * scale.fracFromTop(v)
                    fun x(i: Int) = i * plotW / (values.size - 1).coerceAtLeast(1)
                    drawNormalBand(c, y(first + 1), y(first - 1), right = plotW, tint = c.loadTint, edgeColor = c.load)
                    val path = Path()
                    var started = false
                    values.forEachIndexed { i, v -> if (v != null) { if (!started) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)); started = true } }
                    drawPath(path, c.ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                    values.indexOfLast { it != null }.takeIf { it >= 0 }?.let { i ->
                        val last = values[i] ?: return@let
                        drawCircle(c.surface, 7.dp.toPx(), Offset(x(i), y(last)))
                        drawCircle(c.ink, 5.dp.toPx(), Offset(x(i), y(last)))
                    }
                }
                // The end label stands level with its dot, as in the other cards (it stood in the middle of the plot whatever the last value was).
                val frac = scale.fracFromTop(values.lastOrNull { it != null } ?: first)
                Text(
                    formatNumber(value, lang), style = Gc.type.chartEnd.tabular(), color = c.ink,
                    modifier = Modifier.align(Alignment.TopEnd).offset(y = end.top(96.dp, frac)).drawnOnly().testTag(TodayTags.VO2_END),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                // At the usual size the key stands right (as the other keys, beside a period); at an accessibility size those keys stand left under their
                // period (`PeriodAndKey`), and this one has no period: left too (N4).
                if (!Gc.a11y.accessibilitySize) Box(Modifier.weight(1f))
                NormalKey(Metric.LOAD, v4.vo2Steady)
            }
        }
    }
}
