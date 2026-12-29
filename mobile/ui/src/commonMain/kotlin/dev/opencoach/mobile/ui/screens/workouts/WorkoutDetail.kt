package dev.opencoach.mobile.ui.screens.workouts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ComparisonSession
import dev.opencoach.mobile.api.DataStatus
import dev.opencoach.mobile.api.WorkoutDetail
import dev.opencoach.mobile.format.formatDayHeading
import dev.opencoach.mobile.format.formatDayShort
import dev.opencoach.mobile.format.formatHoursMinutes
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.format.formatTypeKey
import dev.opencoach.mobile.format.formatWeekdayShort
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.WorkoutsScreenDict
import dev.opencoach.mobile.i18n.routes
import dev.opencoach.mobile.i18n.workoutsScreen
import dev.opencoach.mobile.text.MorningMetric
import dev.opencoach.mobile.text.RoutesText
import dev.opencoach.mobile.text.SlopeRow
import dev.opencoach.mobile.text.WorkoutText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Metric
import dev.opencoach.mobile.ui.components.MetricMark
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.markAlignment
import dev.opencoach.mobile.ui.components.Numeral
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SectionHeader
import dev.opencoach.mobile.ui.components.WatZieJe
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.components.DisclosureArrowAtFirstLine

/**
 * One workout (system.md §3 "Training"): recap sentence → stats (2 × 2; 4 across on iPad; 1 column at AX) + route or
 * "geen route" → HR + zones → De ochtenden erna (slope plot + "Toon als tabel") → comparison with the same type.
 * iPad: HR left; mornings and comparison right.
 */
object RouteTags {
    const val CUT = "workout.route.cut"
}

@Composable
fun WorkoutDetailContent(detail: WorkoutDetail, typeCount: Int?, onAllOfType: (() -> Unit)?, store: dev.opencoach.mobile.state.WorkoutsStore? = null) {
    val lang = LocalLang.current
    val regular = LocalRegular.current
    val w = detail.workout
    val type = formatTypeKey(w.typeKey, lang)
    val date = WorkoutText.localDate(w)?.toString()

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Box(Modifier.width(7.dp).height(24.dp).background(Gc.colors.load, RoundedCornerShape(1.dp)))
            Text(type, style = Gc.type.largeTitle, color = Gc.colors.ink, modifier = Modifier.padding(start = 10.dp).semantics { heading() })
        }
        val whenLine = dev.opencoach.mobile.ui.components.rememberDotParts(listOfNotNull(formatDayHeading(date, lang), WorkoutText.timeSpan(w)).joinToString(" · "))
        Text(
            whenLine.shown,
            style = Gc.type.subheadRegular,
            color = Gc.colors.ink2,
            modifier = Modifier.padding(top = 2.dp).then(whenLine.spoken),
        )
    }
    // ADR 0031 (design D79 section 3): "Hoe ging het?" under the title and date, above the recap.
    if (store != null) FeelBlock(detail, store)
    WorkoutText.recap(detail, lang)?.let { recap ->
        Panel { Text(recap, style = Gc.type.takeaway, color = Gc.colors.ink) }
    }
    Stats(detail, lang, regular)

    BoxWithConstraints(Modifier.padding(top = Gc.spacing.s8)) {
        val wide = regular && maxWidth >= 640.dp
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s20)) {
                Column(Modifier.weight(1f)) { HeartRateSection(detail) }
                Column(Modifier.weight(1f)) {
                    MorningsSection(detail)
                    CompareSection(detail, type, typeCount, onAllOfType)
                }
            }
        } else {
            Column {
                HeartRateSection(detail)
                MorningsSection(detail)
                CompareSection(detail, type, typeCount, onAllOfType)
            }
        }
    }
}

@Composable
private fun ColumnScope.Block(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(bottom = Gc.spacing.section), content = content)
}

// ------------------------------------------------------------------------------------------------ stats + route

@Composable
private fun Stats(detail: WorkoutDetail, lang: Lang, regular: Boolean) {
    val t = lang.workoutsScreen
    val w = detail.workout
    val c = Gc.colors
    data class Stat(val label: String, val value: String, val unit: String?)
    val stats = listOf(
        Stat(t.statDuration, formatHoursMinutes(w.durationSeconds), null),
        Stat(t.statAvgHr, formatNumber(w.averageHeartRate, lang), "bpm"),
        Stat(t.statMax, formatNumber(w.maxHeartRate, lang), "bpm"),
        Stat(t.statEffect, formatNumber(w.aerobicTrainingEffect, lang, 1), w.aerobicTrainingEffect?.let { t.aerobic }),
    )
    val ax = Gc.a11y.accessibilitySize
    // 4 across only when the pane itself is wide: on an iPad in portrait the detail sits next to the rail and the
    // 320 pt list (~440 pt) and four quadrants broke the units mid-word ("bp m"). Same rule on iPhone and iPad.
    BoxWithConstraints {
    val perRow = when {
        ax -> 1
        maxWidth >= 600.dp -> 4
        else -> 2
    }
    Panel(padding = false) {
        // 1 px hair gaps between the quadrants (the panel's hair shows through).
        Column(Modifier.fillMaxWidth().background(c.hair), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            stats.chunked(perRow).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    row.forEach { s ->
                        Column(
                            Modifier.weight(1f).fillMaxHeight().background(c.surface).padding(Gc.spacing.s16)
                                .semantics(mergeDescendants = true) { },
                        ) {
                            Text(s.label, style = Gc.type.footnoteStrong, color = c.ink2)
                            Numeral(s.value, s.unit, Gc.type.stat, Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().background(c.surface).padding(Gc.spacing.s16)) {
                val route = detail.route
                if (route != null && RoutesText.routeDrawn(route.points.size)) {
                    Text(t.routeTitle, style = Gc.type.footnoteStrong, color = c.ink2, modifier = Modifier.padding(bottom = Gc.spacing.s8))
                    RouteLine(
                        route,
                        a11y = t.routeA11y(formatNumber(route.widthMeters, lang), formatNumber(route.heightMeters, lang)),
                        maxHeight = if (regular) 260.dp else 220.dp,
                    )
                    val distance = w.distanceMeters?.takeIf { it > 0 }?.let { "${formatNumber(it / 1000.0, lang, 1)} km" }
                    Text(t.routeCaption(distance), style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8))
                    // ADR 0046 section 2.4: the first and last 200 m are cut off every stored route; said once, under the map, only when a map is drawn.
                    Text(lang.routes["route.cut"], style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = if (Gc.a11y.accessibilitySize) Gc.spacing.s24 else Gc.spacing.s12).testTag(RouteTags.CUT))
                } else {
                    Text(t.noRoute, style = Gc.type.footnote, color = c.ink2)
                }
            }
        }
    }
    }
}

// ------------------------------------------------------------------------------------------------ heart rate

@Composable
private fun ColumnScope.HeartRateSection(detail: WorkoutDetail) {
    val lang = LocalLang.current
    val t = lang.workoutsScreen
    val c = Gc.colors
    val hr = detail.heartRate
    Block {
        SectionHeader(t.hrSection)
        Panel {
            val takeaway = WorkoutText.hrTakeaway(detail, lang)
            if (hr.points.isEmpty() || takeaway == null) {
                Text(t.noHr, style = Gc.type.body, color = c.ink2)
            } else {
                Text(takeaway, style = Gc.type.takeaway, color = c.ink)
                val scale = WorkoutText.hrScale(hr, detail.workout.durationSeconds)
                HeartRateChart(
                    hr = hr,
                    scale = scale,
                    peakPill = t.maxPill(formatNumber(WorkoutText.peak(hr.points)?.bpm, lang)),
                    tickLabel = { t.minutes(it) },
                    modifier = Modifier.padding(top = Gc.spacing.s12),
                )
                WatZieJe(t.whatYouSee, WorkoutText.hrExplain(detail, lang), Modifier.padding(top = Gc.spacing.s16))
            }
            val zones = WorkoutText.zoneRows(hr)
            Text(t.zonesTitle, style = Gc.type.subhead, color = c.ink, modifier = Modifier.padding(top = Gc.spacing.s16, bottom = Gc.spacing.s8).semantics { heading() })
            if (zones.isEmpty() || zones.all { it.seconds == null }) {
                Text(t.noZones, style = Gc.type.footnote, color = c.ink2)
            } else {
                ZoneBars(zones, t)
                val foot = WorkoutText.zonesFoot(zones, detail.workout.durationSeconds, lang) ?: t.zonesNote
                Text(
                    foot,
                    style = Gc.type.footnote,
                    color = c.ink2,
                    modifier = Modifier.padding(top = Gc.spacing.s8),
                )
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ mornings after

private fun MorningMetric.ui(): Metric = when (this) {
    MorningMetric.HRV -> Metric.HRV
    MorningMetric.RHR -> Metric.RHR
    MorningMetric.SLEEP -> Metric.SLEEP
    MorningMetric.BB -> Metric.BB
}

private fun MorningMetric.label(t: WorkoutsScreenDict): String = when (this) {
    MorningMetric.HRV -> t.metricHrv
    MorningMetric.RHR -> t.metricRhr
    MorningMetric.SLEEP -> t.metricSleep
    MorningMetric.BB -> t.metricBb
}

@Composable
private fun ColumnScope.MorningsSection(detail: WorkoutDetail) {
    val lang = LocalLang.current
    val t = lang.workoutsScreen
    val c = Gc.colors
    val response = detail.response
    val before = response.before
    val startingPoint = t.startingPoint(
        before.readiness?.takeIf { it.status == DataStatus.OK }?.score?.let { formatNumber(it, lang) },
        before.readiness?.band?.let { lang.dict.day.band[it] },
    )
    val overlaps = response.mornings.flatMap { it.overlaps }.distinctBy { it.id }.map { o ->
        t.overlap(formatTypeKey(o.typeKey, lang).lowercase(), formatWeekdayShort((o.startTimeLocal ?: o.startTime).take(10), lang))
    }
    Block {
        SectionHeader(t.morningsSection)
        Panel {
            if (WorkoutText.bothPending(response)) {
                // W8/W8a: never an empty block; one line and the starting point.
                val m1 = response.mornings.minByOrNull { it.index }
                Text(t.bothPending("${formatWeekdayShort(m1?.date, lang)} ${formatDayShort(m1?.date, lang)}"), style = Gc.type.takeaway, color = c.ink)
                Text(startingPoint, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8))
                overlaps.forEach { Text(it, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8)) }
                return@Panel
            }
            Text(WorkoutText.morningsTakeaway(response, lang), style = Gc.type.takeaway, color = c.ink)
            val rows = WorkoutText.slopeRows(response)
            val m1 = response.mornings.firstOrNull { it.index == 1 }
            val pending = rows.any { it.morning2Pending }
            val a11yRows = rows.map { r -> "${r.metric.label(t)} ${WorkoutText.value(r.before, lang)} → ${WorkoutText.value(r.morning1, lang)}" }
            SlopePlot(
                rows = rows.map { r -> SlopePlotRow(r.metric.ui(), r.metric.label(t), r.before, r.morning1, r.morning2, r.morning2Pending, r.low, r.high) },
                colBefore = t.colBefore(formatWeekdayShort(before.date, lang)),
                colMorning1 = t.colMorning1(formatWeekdayShort(m1?.date, lang)),
                colMorning2 = t.colMorning2,
                format = { WorkoutText.value(it, lang) },
                a11y = t.slopeA11y(a11yRows, pending),
                modifier = Modifier.padding(top = Gc.spacing.s12),
            )
            Text(t.slopeKey, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s12))
            Text(startingPoint, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
            overlaps.forEach { Text(it, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 4.dp)) }
            MorningsTable(rows, lang)
        }
    }
}

/** "Toon als tabel" (§8.7): closed by default, open at accessibility sizes; a real table of Texts. */
@Composable
private fun MorningsTable(rows: List<SlopeRow>, lang: Lang) {
    val t = lang.workoutsScreen
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    var open by rememberSaveable(ax) { mutableStateOf(ax) }
    Hairline(Modifier.padding(top = Gc.spacing.s16))
    dev.opencoach.mobile.ui.components.DisclosureRow(
        Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).gcClickable(role = Role.Button) { open = !open }
            .semantics(mergeDescendants = true) { stateDescription = if (open) t.hideTable else t.showTable },
    ) {
        Text(t.showTable, style = Gc.type.subhead, color = c.ink, modifier = Modifier.weight(1f))
        DisclosureArrowAtFirstLine(open, Gc.type.subhead, size = 24.dp, tint = c.ink2)
    }
    if (!open) return
    fun m2(r: SlopeRow) = if (r.morning2Pending) t.pendingCell else WorkoutText.value(r.morning2, lang)
    DataTable(
        headers = listOf(t.tableMetric, t.tableBefore, t.tableMorning1, t.tableDiff, t.tableMorning2),
        weights = listOf(1.9f, 0.9f, 1.1f, 1f, 1.1f),
        rows = rows.map { r ->
            TableRow(
                cells = listOf(r.metric.label(t), WorkoutText.value(r.before, lang), WorkoutText.value(r.morning1, lang), WorkoutText.diff(r.diff, lang), m2(r)),
                mark = r.metric.ui(),
            )
        },
    )
}

// ------------------------------------------------------------------------------------------------ comparison

@Composable
private fun ColumnScope.CompareSection(detail: WorkoutDetail, type: String, typeCount: Int?, onAllOfType: (() -> Unit)?) {
    val lang = LocalLang.current
    val t = lang.workoutsScreen
    val c = Gc.colors
    val shown = WorkoutText.comparisonRows(detail.comparison)
    val showLink = typeCount != null && onAllOfType != null && typeCount > shown.size
    Block {
        SectionHeader(t.compareSection(type.lowercase()), if (showLink) t.allOfType(typeCount) else null, if (showLink) onAllOfType else null)
        Panel {
            Text(WorkoutText.comparisonTakeaway(detail.comparison, detail.workout.typeKey, lang), style = Gc.type.takeaway, color = c.ink)
            if (shown.size > 1) {
                DataTable(
                    headers = listOf(t.colSession, t.colDuration, t.colAvg, t.colZ45, t.colReadinessAfter),
                    weights = listOf(1.35f, 0.9f, 0.8f, 1f, 1.15f),
                    rows = shown.map { s -> TableRow(compareCells(s, lang, t), strong = s.current) },
                    modifier = Modifier.padding(top = Gc.spacing.s12),
                )
            }
        }
    }
}

private fun compareCells(s: ComparisonSession, lang: Lang, t: WorkoutsScreenDict): List<String> {
    val date = s.startTimeLocal?.take(10)
    val readiness = s.nextMorning?.let { n -> if (n.status == DataStatus.NOT_YET) t.pendingCell else formatNumber(n.readinessScore, lang) }
    return listOf(
        "${formatWeekdayShort(date, lang)} ${formatDayShort(date, lang)}",
        formatHoursMinutes(s.durationSeconds),
        formatNumber(s.averageHeartRate, lang),
        WorkoutText.zone45Minutes(s.timeInZoneSeconds)?.let { t.zoneMinutesShort(it) } ?: formatNumber(null, lang),
        readiness ?: formatNumber(null, lang),
    )
}

// ------------------------------------------------------------------------------------------------ table

/** A part of a table row at an accessibility size (the row's cells under its name); the mark's tag is the name's row. */
const val TABLE_PART_TAG = "workout.table.part"
const val TABLE_NAME_TAG = "workout.table.name"

/** The name and the value of a zone at an accessibility size, where the value stands under the name. */
const val ZONE_NAME_TAG = "workout.zone.name"
const val ZONE_VALUE_TAG = "workout.zone.value"

data class TableRow(val cells: List<String>, val mark: Metric? = null, val strong: Boolean = false)

/**
 * A plain table of Texts (§11 "Toon als tabel as a real table"): a header row in ink2, hairlines between rows, the first
 * column at the start, numbers at the end. At accessibility sizes each row becomes "label" + "Header value · …" lines.
 */
@Composable
fun DataTable(headers: List<String>, weights: List<Float>, rows: List<TableRow>, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    Column(modifier.fillMaxWidth()) {
        if (!ax) {
            Row(Modifier.fillMaxWidth().padding(vertical = Gc.spacing.s8), verticalAlignment = Alignment.Bottom) {
                headers.forEachIndexed { i, h ->
                    Text(
                        h, style = Gc.type.footnoteStrong, color = c.ink2, modifier = Modifier.weight(weights[i]),
                        textAlign = if (i == 0) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.End,
                    )
                }
            }
        }
        rows.forEach { r ->
            Hairline()
            val style = if (r.strong) Gc.type.footnoteStrong else Gc.type.footnote
            if (ax) {
                Column(
                    Modifier.fillMaxWidth().background(if (r.strong) c.surface2 else c.surface).padding(vertical = Gc.spacing.s8)
                        .semantics(mergeDescendants = true) { },
                ) {
                    Row(verticalAlignment = markAlignment()) {
                        r.mark?.let { MetricMark(it, Modifier.padding(end = 6.dp).atFirstLine(Gc.type.subhead, gcIconSize(10.dp) + 2.dp), size = gcIconSize(10.dp)) }
                        Text(r.cells.first(), style = Gc.type.subhead, color = c.ink, modifier = Modifier.testTag(TABLE_NAME_TAG))
                    }
                    // One part under the other, no dot between them: a "·" at a line's end or start stood alone (C14, "Voor 58 ·").
                    r.cells.drop(1).forEachIndexed { i, v ->
                        Text(
                            buildAnnotatedString {
                                append("${headers[i + 1]} ")
                                withStyle(SpanStyle(fontWeight = FontWeight(650), color = c.ink)) { append(v) }
                            },
                            style = style,
                            color = c.ink2,
                            modifier = Modifier.testTag(TABLE_PART_TAG),
                        )
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp).background(if (r.strong) c.surface2 else c.surface).padding(vertical = 6.dp)
                        .spokenOnce(r.cells.mapIndexed { i, v -> if (i == 0) v else "${headers[i]} $v" }.joinToString(", ")),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    r.cells.forEachIndexed { i, v ->
                        if (i == 0) {
                            Row(Modifier.weight(weights[0]).padding(start = if (r.strong) 6.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                                r.mark?.let { MetricMark(it, Modifier.padding(end = 6.dp), size = gcIconSize(10.dp)) }
                                Text(v, style = style, color = c.ink)
                            }
                        } else {
                            Text(
                                v, style = style, color = c.ink, modifier = Modifier.weight(weights[i]).padding(end = if (r.strong && i == r.cells.lastIndex) 6.dp else 0.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ zone bars

@Composable
internal fun ZoneBars(rows: List<dev.opencoach.mobile.text.ZoneRow>, t: WorkoutsScreenDict) {
    val c = Gc.colors
    val lang = LocalLang.current
    val max = rows.mapNotNull { it.seconds }.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    val ax = Gc.a11y.accessibilitySize
    Column(verticalArrangement = Arrangement.spacedBy(if (ax) 10.dp else 6.dp)) {
        rows.forEach { z ->
            val hot = z.zone >= 4
            val value = dev.opencoach.mobile.format.formatZoneTime(z.seconds, lang)
            val label = buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight(650), color = c.ink)) { append(t.zone(z.zone)) }
                if (z.range.isNotEmpty()) withStyle(SpanStyle(color = c.ink2)) { append(" ${z.range}") }
            }
            val bar: @Composable (Modifier) -> Unit = { m ->
                BoxWithConstraints(m.height(12.dp)) {
                    val frac = ((z.seconds ?: 0.0) / max).toFloat().coerceIn(0f, 1f)
                    androidx.compose.foundation.layout.Box(
                        Modifier.width(maxWidth * frac).height(12.dp).background(if (hot) c.rhr else c.ink3, RoundedCornerShape(2.dp)),
                    )
                }
            }
            if (ax) {
                Column(Modifier.semantics(mergeDescendants = true) { }) {
                    // The value under the zone's name (#327): beside it the bold value was as large as the name and squeezed it.
                    Text(label, style = Gc.type.footnote, modifier = Modifier.testTag(ZONE_NAME_TAG))
                    Text(value, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.testTag(ZONE_VALUE_TAG))
                    bar(Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            } else {
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = Gc.type.footnote, modifier = Modifier.weight(0.42f))
                    bar(Modifier.weight(0.4f))
                    Text(value, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.weight(0.18f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
        }
    }
}
