package dev.garmincoach.mobile.ui.screens.days

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.DashboardDay
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.RangeStatus
import dev.garmincoach.mobile.api.History
import dev.garmincoach.mobile.api.HistoryRange
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.format.formatHoursMinutes
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.format.formatTime
import dev.garmincoach.mobile.i18n.days
import dev.garmincoach.mobile.state.DaysBrowser
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.text.DaysText
import dev.garmincoach.mobile.ui.Loaded
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.LocalRegular
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.ChartPoint
import dev.garmincoach.mobile.ui.components.ExplainedChart
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.Metric
import dev.garmincoach.mobile.ui.components.MetricMark
import dev.garmincoach.mobile.ui.components.drawMetricShape
import dev.garmincoach.mobile.ui.components.drawNormalBand
import dev.garmincoach.mobile.ui.components.MiniBandChart
import dev.garmincoach.mobile.ui.components.Numeral
import dev.garmincoach.mobile.ui.components.Panel
import dev.garmincoach.mobile.ui.components.SectionHeader
import dev.garmincoach.mobile.ui.components.SkeletonPanels
import dev.garmincoach.mobile.ui.components.TwoColumns
import dev.garmincoach.mobile.ui.components.WatZieJe
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.icons.GcIcons
import dev.garmincoach.mobile.ui.theme.Gc

/**
 * Day details (mock `day`). iPhone order: date stepper → readiness receipt → explained chart → 14 nights → Jouw ochtend
 * → sleep → so far → trends in words. iPad (wide enough): left = receipt, Jouw ochtend, sleep; right = chart, 14 nights,
 * so far, trends (1 : 1).
 */
@Composable
fun DayDetail(browser: DaysBrowser, onBack: (() -> Unit)?) {
    val lang = LocalLang.current
    val state by browser.day.state.collectAsState()
    val series by browser.series.state.collectAsState()
    val today by browser.today.collectAsState()
    val selected by browser.selected.collectAsState()
    Loaded(state, lang.dict.v2.loading, lang.dict.v2.errorTitle, onRetry = browser.day::reload) { day ->
        val isToday = day.date == today
        // While another day loads, the old one stays visible (Loader keeps its data); the header shows the new date.
        val history = (series as? LoadState.Data)?.value
        // Redesign R3, R7: under the SwiftUI shell the bar names the shown day and owns the back (no duplicate "‹ Verloop").
        dev.garmincoach.mobile.ui.NativeTitle(DaysText.heading(selected ?: day.date, lang))
        Page {
            if (onBack != null && dev.garmincoach.mobile.ui.LocalNativeNav.current == null) BackLink(lang.dict.common.nav.days, onBack)
            Header(DaysText.heading(selected ?: day.date, lang), lang.days.detailSubtitle, canNext = browser.canGoNext, onPrev = browser::previous, onNext = browser::next)
            BoxWithConstraints {
                val wide = LocalRegular.current && maxWidth >= 700.dp
                TwoColumns(
                    wide,
                    left = {
                        Block { SectionHeader(lang.days.readinessHeader); ReadinessReceipt(day, isToday) }
                        if (!wide) Block { Chart(browser, day, history, isToday) }
                        if (!wide) Block { Nights(browser, day, history, isToday) }
                        Block { Morning(day) }
                        Block { SleepBlock(day) }
                    },
                    right = {
                        if (wide) Block { Chart(browser, day, history, isToday) }
                        if (wide) Block { Nights(browser, day, history, isToday) }
                        Block { SoFar(day, isToday) }
                        Block { Trends(day) }
                    },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.Block(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(bottom = Gc.spacing.section), content = content)
}

@Composable
private fun BackLink(to: String, onBack: () -> Unit) {
    Box(Modifier.heightIn(min = Gc.spacing.target).gcClickable(onClick = onBack).semantics { contentDescription = to }, contentAlignment = Alignment.CenterStart) {
        Text("‹ $to", style = Gc.type.body, color = Gc.colors.ink)
    }
}

@Composable
private fun Header(title: String, subtitle: String, canNext: Boolean, onPrev: () -> Unit, onNext: () -> Unit) {
    val d = LocalLang.current.days
    Row(Modifier.fillMaxWidth().padding(bottom = Gc.spacing.s8), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Gc.type.largeTitle, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
            Text(subtitle, style = Gc.type.subheadRegular, color = Gc.colors.ink2)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            StepButton(GcIcons.ChevronLeft, d.prevDay, true, onPrev)
            StepButton(GcIcons.ChevronRight, d.nextDay, canNext, onNext)
        }
    }
}

/** A 44 pt round step button on surface; disabled = 35 % (today has no next day). */
@Composable
private fun StepButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Gc.colors.surface).alpha(if (enabled) 1f else 0.35f)
            .gcClickable(enabled = enabled, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.size(22.dp)) }
}

private val RANGES = listOf(HistoryRange.WEEK, HistoryRange.FOUR_WEEKS, HistoryRange.THREE_MONTHS, HistoryRange.YEAR)

@Composable
private fun Chart(browser: DaysBrowser, day: DashboardDay, history: History?, isToday: Boolean) {
    val lang = LocalLang.current
    val d = lang.days
    val c = Gc.colors
    val range by browser.chartRange.collectAsState()
    val key by browser.chartMetric.collectAsState()
    val name = d.nightsName[key] ?: ""
    SectionHeader(d.chartHeader(if (key == FactorKey.HRV) name else lang.dict.day.factorShort[key] ?: name, range))
    Panel {
        if (history == null) {
            SkeletonPanels(lang.dict.v2.loading, listOf(240))
            return@Panel
        }
        val window = DaysText.window(history.days, day.date, range.days)
        val values = window.map { DaysText.value(it, key) }
        val band = history.bands[key]
        val bandOk = band?.status != RangeStatus.WARMING_UP && band?.status != RangeStatus.UNKNOWN
        val low = band?.low?.takeIf { bandOk }
        val high = band?.high?.takeIf { bandOk }
        val metric = metricOf(key)
        val last = values.lastOrNull()
        ExplainedChart(
            metric = metric,
            ranges = lang.dict.v2.rangeLabels,
            selectedRange = RANGES.indexOf(range),
            onRange = { browser.setChartRange(RANGES[it]) },
            takeaway = DaysText.chartTakeaway(key, values, band, range, isToday, lang),
            points = values.map { ChartPoint(it) },
            low = low,
            high = high,
            normalLabel = if (low != null && high != null) lang.dict.v2.yourNormal(formatNumber(low, lang), formatNumber(high, lang)) else null,
            todayPill = d.pill(isToday, formatDayShort(day.date, lang), if (last == null) "—" else DaysText.valueWithUnit(key, last, lang)),
            a11y = DaysText.chartA11y(key, values, band, range, isToday, lang),
            watZieJeTitle = null,
            watZieJe = null,
            height = if (Gc.a11y.accessibilitySize) 240.dp else 170.dp,
        )
        AxisRow(window.firstOrNull()?.date, window.getOrNull(window.size / 2)?.date, if (isToday) d.axisToday else formatDayShort(day.date, lang))
        WatZieJe(
            lang.dict.v2.watZieJe,
            DaysText.chartWatZieJe(values, band, isToday, lang),
            Modifier.padding(top = Gc.spacing.s12),
        )
        ChartKey(metric, showBand = low != null, Modifier.padding(top = Gc.spacing.s8))
    }
}

/** The key of the explained chart with the real marks: the 7-day line, a night's dot, the band (§8.4). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartKey(metric: Metric, showBand: Boolean, modifier: Modifier = Modifier) {
    val d = LocalLang.current.days
    val c = Gc.colors
    val color = metric.color(c)
    FlowRow(modifier.fillMaxWidth().semantics { hideFromAccessibility() }, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s16), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(16.dp, 10.dp)) { drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.5.dp.toPx()) }
            Text(" ${d.keyAverage}", style = Gc.type.footnote, color = c.ink2)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(10.dp)) { drawMetricShape(metric, Offset(size.width / 2, size.height / 2), 6.dp.toPx(), color.copy(alpha = 0.5f)) }
            Text(" ${d.keyNight}", style = Gc.type.footnote, color = c.ink2)
        }
        if (showBand) Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(18.dp, 10.dp)) { drawNormalBand(c, 1.dp.toPx(), size.height - 1.dp.toPx(), tint = metric.tint(c), edgeColor = color) }
            Text(" ${d.keyNormal}", style = Gc.type.footnote, color = c.ink2)
        }
    }
}

/** Three date labels under a chart: the first day, the middle, and "vandaag" (or the shown date). */
@Composable
private fun AxisRow(first: String?, middle: String?, end: String) {
    val lang = LocalLang.current
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(first?.let { formatDayShort(it, lang) } ?: "", style = Gc.type.chart, color = Gc.colors.ink3, modifier = Modifier.weight(1f))
        Text(middle?.let { formatDayShort(it, lang) } ?: "", style = Gc.type.chart, color = Gc.colors.ink3, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        Text(end, style = Gc.type.chart, color = Gc.colors.ink3, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
}

@Composable
private fun Nights(browser: DaysBrowser, day: DashboardDay, history: History?, isToday: Boolean) {
    val lang = LocalLang.current
    val d = lang.days
    val c = Gc.colors
    val charted by browser.chartMetric.collectAsState()
    SectionHeader(d.nightsHeader)
    Panel {
        if (history == null) {
            SkeletonPanels(lang.dict.v2.loading, listOf(260))
            return@Panel
        }
        val window = DaysText.window(history.days, day.date, 14)
        val rows = DaysText.nightsRows(window, history.bands, lang, DaysText.nightsKeys(charted))
        DaysText.nightsTakeaway(rows, isToday, lang)?.let {
            Text(it, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.padding(bottom = Gc.spacing.s12))
        }
        rows.forEach { row ->
            val bandOk = row.place != null
            Column(
                Modifier.fillMaxWidth().gcClickable(role = Role.Button) { browser.setChartMetric(row.key) }
                    .semantics(mergeDescendants = true) {
                        contentDescription = listOfNotNull(row.name, row.valueText?.let { v -> "$v${row.unit?.let { " $it" } ?: ""}" }, row.place?.let { d.placeShort(it) }).joinToString(", ")
                    }
                    .padding(vertical = Gc.spacing.s8),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MetricMark(metricOf(row.key))
                    Text(" ${row.name}", style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.weight(1f))
                    if (row.valueText != null) Numeral(row.valueText ?: "", row.unit, numeralStyle(Gc.type.bodyStrong))
                    row.place?.let { Text(" ${d.placeShort(it)}", style = Gc.type.footnote, color = c.ink2) }
                }
                MiniBandChart(
                    metricOf(row.key), row.values, row.range?.low?.takeIf { bandOk }, row.range?.high?.takeIf { bandOk },
                    Modifier.padding(top = 6.dp), height = 40.dp,
                )
            }
        }
        AxisRow(window.firstOrNull()?.date, window.getOrNull(window.size / 2)?.date, if (isToday) d.axisToday else formatDayShort(day.date, lang))
        Text(d.nightsHint, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8))
    }
}

/**
 * A label + value row inside a grouped panel (≥ 48 pt), with an optional quiet note after the value. At accessibility
 * sizes the value drops under its label (§5: wrap, never truncate).
 */
@Composable
private fun ValueRow(label: String, value: String, note: String? = null, numeral: Boolean = false, strong: Boolean = true) {
    val c = Gc.colors
    val valueStyle = when {
        !strong -> Gc.type.subheadRegular
        numeral -> numeralStyle(Gc.type.bodyStrong)
        else -> Gc.type.bodyStrong
    }
    val pad = Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).padding(horizontal = Gc.spacing.panel, vertical = 10.dp)
    if (Gc.a11y.accessibilitySize) {
        Column(pad) {
            Text(label, style = Gc.type.body, color = c.ink)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = valueStyle, color = c.ink)
                if (note != null) Text("  $note", style = Gc.type.subheadRegular, color = c.ink2)
            }
        }
        return
    }
    Row(pad, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f))
        Text(value, style = valueStyle, color = if (strong) c.ink else c.ink2, textAlign = TextAlign.End)
        if (note != null) Text("  $note", style = Gc.type.subheadRegular, color = c.ink2)
    }
}

@Composable
private fun Morning(day: DashboardDay) {
    val lang = LocalLang.current
    val d = lang.days
    val c = Gc.colors
    SectionHeader(lang.dict.v2.yourMorning)
    Panel(padding = false) {
        val energy = DaysText.energyWord(DaysText.energy(day), lang)
        ValueRow(d.energyLabel, energy ?: "—")
        Hairline()
        val band = day.readiness.band?.takeIf { DaysText.hasScore(day.readiness) }?.let { lang.dict.day.band[it] }
        ValueRow(d.measuresLabel, band ?: "—")
        Hairline()
        val sentence = if (energy == null) d.noCheckin else DaysText.agreementSentence(day, lang)
        if (sentence != null) Text(sentence, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(Gc.spacing.panel))
    }
}

@Composable
private fun SleepBlock(day: DashboardDay) {
    val lang = LocalLang.current
    val d = lang.days
    val c = Gc.colors
    val s = day.sleep
    val st = s.stages
    val hasStages = listOf(st.deepSeconds, st.lightSeconds, st.remSeconds, st.awakeSeconds).any { it != null }
    val feedback = DaysText.sleepFeedback(s.feedback, lang)
    if (s.duration.value == null && !hasStages && feedback == null) return
    SectionHeader(d.sleepHeader)
    Panel(padding = false) {
        ValueRow(d.sleepDuration, formatHoursMinutes(s.duration.value), s.needMinutes.baseline?.let { d.sleepNeed(formatHoursMinutes(it * 60)) }, numeral = true)
        if (hasStages) {
            Hairline()
            Text(
                d.sleepStages(formatHoursMinutes(st.deepSeconds), formatHoursMinutes(st.lightSeconds), formatHoursMinutes(st.remSeconds), formatHoursMinutes(st.awakeSeconds)),
                style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.padding(Gc.spacing.panel),
            )
        }
        if (feedback != null) {
            Hairline()
            Text(feedback, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(Gc.spacing.panel))
        }
    }
}

@Composable
private fun SoFar(day: DashboardDay, isToday: Boolean) {
    val lang = LocalLang.current
    val d = lang.days
    val synced = day.lastSyncedAt?.let { formatTime(it) }
    SectionHeader(if (isToday && synced != null) d.soFarHeader(synced) else d.wholeDayHeader)
    Panel(padding = false) {
        val a = day.activity
        ValueRow(d.steps, formatNumber(a.steps.value, lang), a.stepGoal?.let { d.stepGoal(formatNumber(it, lang)) }, numeral = true)
        Hairline()
        ValueRow(d.stress, formatNumber(day.stress.average.value, lang), DaysText.usualPlace(day.stress.average, lang)?.word, numeral = true)
        Hairline()
        ValueRow(d.intensity, formatNumber(a.intensityMinutes.value, lang), a.intensityMinutesBreakdown.goal?.let { d.intensityGoal(formatNumber(it, lang)) }, numeral = true)
        val bb = day.bodyBattery
        if (bb.charged != null || bb.drained != null) {
            Hairline()
            ValueRow(d.bodyBattery, d.chargedDrained(bb.charged?.let { formatNumber(it, lang) }, bb.drained?.let { formatNumber(it, lang) }), strong = false)
        }
    }
}

@Composable
private fun Trends(day: DashboardDay) {
    val lang = LocalLang.current
    val d = lang.days
    val c = Gc.colors
    val lines = day.trends.mapNotNull { DaysText.trendSentence(it, lang) }
    if (lines.isEmpty()) return
    SectionHeader(d.trendsHeader)
    Panel(padding = false) {
        lines.forEachIndexed { i, line ->
            if (i > 0) Hairline()
            Text(line, style = Gc.type.body, color = c.ink, modifier = Modifier.padding(Gc.spacing.panel))
        }
        Hairline()
        Text(lang.dict.day.trends.note, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(Gc.spacing.panel))
    }
}
