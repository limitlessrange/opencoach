package dev.opencoach.mobile.ui.screens.today

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.dotsBound
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.markAlignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.LoadDay
import dev.opencoach.mobile.api.PerformingState
import dev.opencoach.mobile.api.RangeStatus
import dev.opencoach.mobile.api.RecoveryMetric
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.TrendDirection
import dev.opencoach.mobile.format.formatDayHeading
import dev.opencoach.mobile.format.formatDayShort
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.hm
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.text.BodyParts
import dev.opencoach.mobile.text.CijfersText
import dev.opencoach.mobile.text.DaysText
import dev.opencoach.mobile.text.SleepRow
import dev.opencoach.mobile.text.SleepRows
import dev.opencoach.mobile.text.Domain
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.TrendModel
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.BackLink
import dev.opencoach.mobile.ui.components.BandStrip
import dev.opencoach.mobile.ui.components.Door
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.HealMini
import dev.opencoach.mobile.ui.components.KvRow
import dev.opencoach.mobile.ui.components.GcLede
import dev.opencoach.mobile.ui.components.MarkGlyph
import dev.opencoach.mobile.ui.components.Metric
import dev.opencoach.mobile.ui.components.MiniTrend
import dev.opencoach.mobile.ui.components.Numeral
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.RichText
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.SourcePill
import dev.opencoach.mobile.ui.components.TwoColumns
import dev.opencoach.mobile.ui.components.WatZieJe
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.screens.days.ReceiptSlots
import dev.opencoach.mobile.ui.theme.Gc

// The pages behind Vandaag (system.md §2, §3, §7): Alle cijfers (receipt without band words, Herstel / Slaap & stress
// rows with their source, Presteren with LoadTwoLines and VO2Trend, Methode) and the three domain pages (lede with the
// same words as Today, explained charts, the door). Two columns from 900 pt.

private fun cap(s: String) = if (s.isEmpty()) s else s[0].uppercaseChar() + s.substring(1)

@Composable
private fun WidePage(content: @Composable ColumnScope.(wide: Boolean) -> Unit) {
    Page(maxWidth = 1240.dp) {
        BoxWithConstraints {
            val wide = maxWidth >= 860.dp
            Column { content(wide) }
        }
    }
}

@Composable
internal fun AllNumbersPage(store: TodayStore, status: Status, onBack: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.v3
    WidePage { wide ->
        BackLink(t.back(lang.dict.common.nav.today), onBack)
        GcLede(t.cijfersTitle, t.cijfersTail, Modifier.padding(top = 4.dp))
        Text(t.cijfersSub(cap(formatDayHeading(status.date, lang))), style = Gc.type.body, color = Gc.colors.ink2, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
        TwoColumns(
            wide,
            left = {
                ReceiptSection(store, status)
                RecoverySection(status)
                SleepSection(status)
            },
            right = {
                PerformingSection(status)
                MethodSection()
            },
        )
    }
}

@Composable
private fun ReceiptSection(store: TodayStore, status: Status) {
    val lang = LocalLang.current
    val t = lang.v3
    val c = Gc.colors
    val r = CijfersText.receipt(status, lang) ?: return
    val day by store.day.state.collectAsState()
    GcSectionHeader(t.readiness, aside = t.ourScore)
    Panel {
        // "van 100" under the score at an accessibility size (#323), as on the day page: beside it the line broke before "100".
        if (Gc.a11y.accessibilitySize) Column {
            Numeral(r.score, null, Gc.type.score)
            Text(t.outOf100, style = Gc.type.body, color = c.ink2)
        } else Row(verticalAlignment = Alignment.Bottom) {
            Numeral(r.score, null, Gc.type.score)
            Text("  ${t.outOf100}", style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(bottom = 10.dp))
        }
        // Threshold strip: the three call words with their ranges, an ink dot at the score (no band words).
        val score = status.verdict.readiness?.score ?: 0.0
        Canvas(Modifier.fillMaxWidth().padding(top = 8.dp).height(12.dp)) {
            val spans = listOf(0.5f, 0.25f, 0.25f)
            val gap = 4.dp.toPx()
            val usable = size.width - 2 * gap
            var x = 0f
            spans.forEachIndexed { i, s ->
                val w = usable * s
                drawLine(if (i == r.thresholdIndex) c.ink else c.hair, Offset(x, size.height / 2), Offset(x + w, size.height / 2), if (i == r.thresholdIndex) 3.dp.toPx() else 2.dp.toPx())
                x += w + gap
            }
            val sx = (score.coerceIn(0.0, 100.0) / 100.0).toFloat() * usable + gap * r.thresholdIndex
            drawCircle(c.ink, 5.dp.toPx(), Offset(sx, size.height / 2))
        }
        val stacked = Gc.a11y.accessibilitySize
        val thresholds: @Composable ((Int) -> Modifier) -> Unit = { place ->
            t.thresholds.forEachIndexed { i, label ->
                Text(
                    label, style = if (i == r.thresholdIndex) Gc.type.footnoteStrong else Gc.type.footnote, color = if (i == r.thresholdIndex) c.ink else c.ink3,
                    modifier = place(i), textAlign = if (i == 0 || stacked) TextAlign.Start else TextAlign.Center,
                )
            }
        }
        // Under each other at an accessibility size (#323), as the scale of the day page: beside each other a quarter of the line cut the words.
        if (stacked) Column(Modifier.fillMaxWidth().padding(top = 4.dp)) { thresholds { Modifier } }
        else Row(Modifier.fillMaxWidth().padding(top = 4.dp)) { thresholds { i -> Modifier.weight(if (i == 0) 2f else 1f) } }
        if (r.cap.isNotEmpty()) {
            Text(
                buildAnnotatedString {
                    var rest = r.cap
                    val bold = listOfNotNull(r.baseWord, r.finalWord.takeIf { it != r.baseWord })
                    while (rest.isNotEmpty()) {
                        val hit = bold.map { it to rest.indexOf(it) }.filter { it.second >= 0 }.minByOrNull { it.second }
                        if (hit == null) { append(rest); break }
                        append(rest.substring(0, hit.second))
                        withStyle(SpanStyle(fontWeight = FontWeight(650), color = c.ink)) { append(hit.first) }
                        rest = rest.substring(hit.second + hit.first.length)
                    }
                },
                style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(top = 12.dp),
            )
        }
        (day as? LoadState.Data)?.value?.readiness?.takeIf { DaysText.hasScore(it) }?.let { readiness ->
            val sum = DaysText.writtenSum(readiness, lang) ?: ""
            ReceiptSlots(DaysText.factorLines(readiness, lang), DaysText.legend(readiness, lang), Modifier.padding(top = 14.dp))
            Text(sum, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun NumberRow(mark: Mark, name: String, value: String, unit: String?, strip: (@Composable () -> Unit)?, foot: String, source: String) {
    val c = Gc.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) { }) {
        if (Gc.a11y.accessibilitySize) {
            // The value under the name: beside it "Slaap" ran into "6 u 21" and "Slaapscore" into "64" on 320 pt (#283).
            MarkedHead(mark, name, Gc.type.subhead, c.ink)
            Numeral(value, unit, Gc.type.bodyStrong)
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            MarkGlyph(mark, Modifier.size(gcIconSize(12.dp)))
            Text("  $name", style = Gc.type.subhead, color = c.ink, modifier = Modifier.weight(1f))
            Numeral(value, unit, Gc.type.bodyStrong)
        }
        if (strip != null) Box(Modifier.padding(vertical = 6.dp)) { strip() }
        RowFoot(foot, source, Modifier.padding(top = if (strip == null) 4.dp else 0.dp))
    }
}

/** The small line of a number row with its source pill beside it; at an accessibility size the pill stands under the words, which need the width ("Op schem-/a"). */
@Composable
private fun RowFoot(foot: String, source: String, modifier: Modifier = Modifier) {
    // Drawn with the dot at the word before it, so no line starts with it (#312); spoken and searched as the plain text.
    val text: @Composable (Modifier) -> Unit = { m ->
        Text(dotsBound(foot), style = Gc.type.footnote, color = Gc.colors.ink2, modifier = m.semantics { this.text = androidx.compose.ui.text.AnnotatedString(foot) })
    }
    if (Gc.a11y.accessibilitySize) Column(modifier) {
        text(Modifier)
        SourcePill(source)
    } else Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        text(Modifier.weight(1f))
        SourcePill(source)
    }
}

private fun stripScale(value: Double?, low: Double?, high: Double?): Pair<Double, Double> {
    val center = if (low != null && high != null) (low + high) / 2 else value ?: 0.0
    val half = if (low != null && high != null) ((high - low) / 2).coerceAtLeast(0.5) * 2.5 else (value ?: 1.0) * 0.3 + 1
    return minOf(center - half, (value ?: center) - half * 0.1) to maxOf(center + half, (value ?: center) + half * 0.1)
}

@Composable
private fun RecoverySection(status: Status) {
    val lang = LocalLang.current
    val t = lang.v3
    val r = status.recovery
    val word = r.state?.let { t.recovery[it] }
    GcSectionHeader(listOfNotNull(t.domainRecovery, word).joinToString(" · "), aside = t.againstNormal, mark = Mark.HRV)
    Panel(padding = false) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            r.metrics.forEachIndexed { i, m ->
                if (i > 0) Hairline()
                val metric = when (m.metric) {
                    RecoveryMetric.HRV -> Metric.HRV
                    RecoveryMetric.RESTING_HR -> Metric.RHR
                    else -> Metric.BB
                }
                val mark = when (metric) {
                    Metric.HRV -> Mark.HRV
                    Metric.RHR -> Mark.RHR
                    else -> Mark.BB
                }
                val name = when (m.metric) {
                    RecoveryMetric.HRV -> t.hrvName
                    RecoveryMetric.RESTING_HR -> t.rhrName
                    else -> t.bbName
                }
                val low = m.range?.low
                val high = m.range?.high
                val (smin, smax) = stripScale(m.value, low, high)
                val below = when (m.range?.status) {
                    RangeStatus.BELOW -> true
                    RangeStatus.ABOVE -> false
                    else -> null
                }
                val foot = if (low != null && high != null) t.placeWord(below, formatNumber(low, lang), formatNumber(high, lang)) else t.noNormalYet
                NumberRow(mark, name, formatNumber(m.value, lang), m.unit?.takeIf { it == "ms" || it == "bpm" },
                    { BandStrip(metric, m.value, low, high, smin, smax) }, foot, t.sourceGarmin)
            }
            r.spots.filter { it.kind != BodyKind.UNKNOWN }.forEach { s ->
                Hairline()
                val name = listOfNotNull(BodyParts.label(s.part, lang), lang.dict.home.kind[s.kind], t.severity[s.severity]).joinToString(", ")
                NumberRow(StatusText.severityMark(s.severity), name, t.dayN(s.day), null, null,
                    t.spotRowDetail(t.healing[s.healingState] ?: "", s.usual?.let(StatusText::usualRange), s.earlierEpisodes), t.sourceLog)
            }
        }
    }
}

@Composable
private fun SleepSection(status: Status) {
    val lang = LocalLang.current
    val t = lang.v3
    val s = status.sleepStress
    val word = s.state?.let { t.sleep[it] }
    GcSectionHeader(listOfNotNull(t.domainSleep, word).joinToString(" · "), mark = Mark.SLEEP)
    SleepRowsCard(status)
}

/**
 * The Slaap rows in one card (V5-2 §15.1, the web's second card on the Slaap page): Slaap, Slaapscore and Stress tot nu toe, each with its
 * source chip; which rows exist is [SleepRows.shown] (a pure function, so a test pins it).
 */
@Composable
internal fun SleepRowsCard(status: Status, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val t = lang.v3
    val s = status.sleepStress
    Panel(modifier.testTag(TodayTags.SLEEP_ROWS), padding = false) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            val night = s.night
            SleepRows.shown(s).forEachIndexed { i, row ->
                if (i > 0) Hairline()
                when (row) {
                    SleepRow.SLEEP -> {
                        val slept = night?.sleepMinutes
                        val need = night?.needMinutes ?: s.needTonightMinutes
                        NumberRow(
                            Mark.SLEEP, t.sleepName, SleepRows.duration(slept, lang), null,
                            if (slept != null && need != null) ({ BandStrip(Metric.SLEEP, slept.toDouble(), need * 0.9, need.toDouble(), need * 0.6, need * 1.2) }) else null,
                            need?.let { t.sleepNeedLine(SleepRows.duration(it, lang),night?.percentOfNeed?.toString(), s.debt7dMinutes?.takeIf { d -> d > 0 }?.let(lang::hm)) }
                                // ADR 0048 R36: before the first fetch it does not come with the sleep, but with the fetch
                                ?: if (StatusText.nothingFetched(status)) lang.onboarding["night.first.word"] else t.notInYet,
                            t.sourceGarmin,
                        )
                    }
                    SleepRow.SCORE -> night?.score?.let { score ->
                        val range = night.scoreRange
                        val (smin, smax) = stripScale(score, range?.low, range?.high)
                        val below = when (range?.status) {
                            RangeStatus.BELOW -> true
                            RangeStatus.ABOVE -> false
                            else -> null
                        }
                        NumberRow(Mark.SLEEP, t.sleepScoreName, formatNumber(score, lang), null, { BandStrip(Metric.SLEEP, score, range?.low, range?.high, smin, smax) },
                            if (range?.low != null && range.high != null) t.placeWord(below, formatNumber(range.low, lang), formatNumber(range.high, lang)) else t.noNormalYet, t.sourceGarmin)
                    }
                    SleepRow.STRESS -> s.stress?.let { stress ->
                        stress.avgSoFar?.let { avg ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) { }) {
                                val value: @Composable () -> Unit = { Numeral(formatNumber(avg, lang), stress.level?.let { t.stressLevel[it] }, Gc.type.bodyStrong, unitIsWord = true) }
                                if (Gc.a11y.accessibilitySize) {
                                    Text(t.stressName, style = Gc.type.subhead, color = Gc.colors.ink)
                                    value()
                                } else Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(t.stressName, style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.weight(1f))
                                    value()
                                }
                                // The web's measurement note: today's average so far, over the earlier days at this time.
                                RowFoot(t.stressNote(stress.n), t.sourceGarmin, Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * LoadTwoLines (§7): daily load bars, the rolling 7-day sum (2.25 pt ink) and the 28-day average week (1.75 pt dashed). Out of the spoken
 * tree (#304): the rows under it say both numbers and "Wat zie je?" says what the lines are.
 */
@Composable
internal fun LoadTwoLines(days: List<LoadDay>, label7: String, labelAvg: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val lang = LocalLang.current
    Column(modifier.fillMaxWidth().clearAndSetSemantics { }) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(label7, style = Gc.type.chartKey, color = c.ink)
                Text(labelAvg, style = Gc.type.chartKey, color = c.ink2)
            }
        }
        Canvas(Modifier.fillMaxWidth().height(150.dp)) {
            if (days.isEmpty()) return@Canvas
            val lineMax = (days.mapNotNull { it.acute7d } + days.mapNotNull { it.chronic28dWeekly }).maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
            val barMax = days.mapNotNull { it.load }.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
            val lineH = size.height * 0.55f
            val barTop = size.height * 0.6f
            fun x(i: Int) = i * size.width / (days.size - 1).coerceAtLeast(1)
            fun yl(v: Double) = (lineH * (1 - v / (lineMax * 1.1))).toFloat() + 4.dp.toPx()
            val bw = (size.width / days.size * 0.55f).coerceAtLeast(1.5f)
            days.forEachIndexed { i, d ->
                val v = d.load ?: 0.0
                if (v > 0) {
                    val h = ((size.height - barTop) * v / barMax).toFloat()
                    drawRect(c.load, Offset(x(i) - bw / 2, size.height - h), Size(bw, h))
                }
            }
            drawLine(c.edge, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
            fun line(values: List<Double?>, color: androidx.compose.ui.graphics.Color, w: Float, dash: Boolean) {
                val p = Path()
                var started = false
                values.forEachIndexed { i, v -> if (v != null) { if (!started) p.moveTo(x(i), yl(v)) else p.lineTo(x(i), yl(v)); started = true } }
                drawPath(p, color, style = Stroke(w, cap = StrokeCap.Round, pathEffect = if (dash) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null))
            }
            line(days.map { it.chronic28dWeekly }, c.ink2, 1.75.dp.toPx(), true)
            line(days.map { it.acute7d }, c.ink, 2.25.dp.toPx(), false)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(formatDayShort(days.firstOrNull()?.date, lang), style = Gc.type.chart, color = c.ink3, modifier = Modifier.weight(1f))
            Text(formatDayShort(days.lastOrNull()?.date, lang), style = Gc.type.chart, color = c.ink3)
        }
    }
}

@Composable
internal fun PerformingSection(status: Status) {
    val lang = LocalLang.current
    val t = lang.v3
    val p = status.performing
    val c = Gc.colors
    GcSectionHeader(listOfNotNull(t.domainPerforming, p.state?.let { t.performing[it] }).joinToString(" · "), mark = Mark.LOAD)
    Panel {
        Text(t.loadTakeaway(p.state), style = Gc.type.takeaway, color = c.ink)
        LoadTwoLines(p.days, t.loadLegend7(formatNumber(p.load7d, lang)), t.loadLegendAvg(formatNumber(p.loadWeekAvg28d, lang)), Modifier.padding(top = 10.dp))
        Column(Modifier.padding(top = 10.dp)) {
            KvRow(t.load7, formatNumber(p.load7d, lang))
            KvRow(t.loadAvgWeek, formatNumber(p.loadWeekAvg28d, lang))
            p.normalWeek?.let { KvRow(t.loadNormalWeek(it.weeks), "${formatNumber(it.low, lang)}–${formatNumber(it.high, lang)}") }
            if (p.sessionsWithoutLoad7d > 0) KvRow(t.loadUnmeasured, p.sessionsWithoutLoad7d.toString())
            p.intensityMinutes7d?.let { im -> im.total?.let { KvRow(t.intensityMinutes, t.intensityOf(formatNumber(it, lang), im.goal?.let { g -> formatNumber(g, lang) })) } }
        }
        WatZieJe(t.watZieJe, t.loadWhat, Modifier.padding(top = 12.dp))
    }
    val vo2 = p.fitness.vo2max
    if (vo2?.value != null) {
        Panel(Modifier.padding(top = 12.dp)) {
            val steady = vo2.direction != TrendDirection.UP && vo2.direction != TrendDirection.DOWN
            Text(t.vo2Takeaway(formatNumber(vo2.value, lang), steady, vo2.direction == TrendDirection.UP), style = Gc.type.takeaway, color = c.ink)
            Text(t.vo2Text, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
            Vo2Trend(vo2.series.map { it.value }, Modifier.padding(top = 12.dp))
            p.fitness.fitnessAge?.let { fa ->
                fa.value?.let { age -> KvRow(t.fitnessAge, t.fitnessAgeValue(formatNumber(age, lang), fa.chronologicalAge?.let { formatNumber(it, lang) }), Modifier.padding(top = 8.dp)) }
            }
        }
    }
}

/** VO2Trend (§7): weekly points, an ink line, today big. */
@Composable
private fun Vo2Trend(values: List<Double?>, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.fillMaxWidth().height(60.dp)) {
        val known = values.filterNotNull()
        if (known.isEmpty()) return@Canvas
        val lo = known.min() - 2
        val hi = known.max() + 2
        fun x(i: Int) = 6.dp.toPx() + i * (size.width - 12.dp.toPx()) / (values.size - 1).coerceAtLeast(1)
        fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
        val p = Path()
        var started = false
        values.forEachIndexed { i, v -> if (v != null) { if (!started) p.moveTo(x(i), y(v)) else p.lineTo(x(i), y(v)); started = true; drawCircle(c.ink, 2.dp.toPx(), Offset(x(i), y(v))) } }
        drawPath(p, c.ink, style = Stroke(1.5.dp.toPx()))
        values.indexOfLast { it != null }.takeIf { it >= 0 }?.let { i -> values[i]?.let { v -> drawCircle(c.ink, 5.dp.toPx(), Offset(x(i), y(v))) } }
    }
}

@Composable
private fun MethodSection() {
    val t = LocalLang.current.v3
    GcSectionHeader(t.methodTitle)
    Panel {
        t.method.forEachIndexed { i, (term, text) ->
            if (i > 0) Hairline(Modifier.padding(vertical = 10.dp))
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight(650), color = Gc.colors.ink)) { append(term) }
                    append(text)
                },
                style = Gc.type.subheadRegular, color = Gc.colors.ink2,
            )
        }
        Hairline(Modifier.padding(vertical = 10.dp))
        Text(t.methodFoot, style = Gc.type.subheadRegular, color = Gc.colors.ink2)
    }
}

/** The tag of the mark of a spot row on a domain page, followed by the part (a position test finds it by it). */
internal const val DOMAIN_SPOT_MARK_TAG = "domain.spot.mark."

/** A domain page (§3 "Domain pages"): lede with Today's words → explained charts → the door. */
@Composable
internal fun DomainPage(store: TodayStore, status: Status, domain: Domain, onBack: () -> Unit, open: (TodaySub) -> Unit) {
    val lang = LocalLang.current
    val t = lang.v3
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
    WidePage { wide ->
        BackLink(t.back(lang.dict.common.nav.today), onBack)
        // At an accessibility size the label may wrap: the mark stands at its first line ([MarkedHead], #323 review 5).
        if (Gc.a11y.accessibilitySize) MarkedHead(mark, answer.label, Gc.type.subhead, c.ink2, Modifier.padding(top = 4.dp))
        else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            MarkGlyph(mark, Modifier.size(gcIconSize(12.dp)))
            Text("  ${answer.label}", style = Gc.type.subhead, color = c.ink2)
        }
        GcLede(answer.word, "", Modifier.padding(top = 2.dp))
        RichText(answer.line, Gc.type.body, modifier = Modifier.padding(top = 6.dp))
        answer.wideExtra?.let { RichText(it, Gc.type.body, modifier = Modifier.padding(top = 4.dp)) }
        Text(t.domainLede, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
        when (domain) {
            Domain.PERFORMING -> TwoColumns(wide, left = { PerformingSection(status) }, right = { WeeksPanel(status) })
            Domain.RECOVERY -> TwoColumns(
                wide,
                left = {
                    GcSectionHeader(t.nights7)
                    Panel {
                        MiniTrend(answer.trend, Modifier.fillMaxWidth().height(120.dp))
                        WatZieJe(t.watZieJe, t.recoveryWhat, Modifier.padding(top = 12.dp))
                    }
                    RecoverySection(status)
                },
                right = {
                    if (status.recovery.spots.isNotEmpty()) {
                        GcSectionHeader(lang.dict.v2.body)
                        Panel {
                            status.recovery.spots.forEachIndexed { i, s ->
                                val l = StatusText.healLine(s, lang)
                                if (i > 0) Hairline(Modifier.padding(vertical = 8.dp))
                                Column(Modifier.fillMaxWidth().gcClickable(role = Role.Button) { open(TodaySub.Spot(s.part)) }) {
                                    // The mark stands at the FIRST line of a name that wraps at an accessibility size (#323, review 5).
                                    Row(verticalAlignment = markAlignment()) {
                                        MarkGlyph(l.mark, Modifier.atFirstLine(Gc.type.subheadRegular, gcIconSize(13.dp)).size(gcIconSize(13.dp)).testTag(DOMAIN_SPOT_MARK_TAG + s.part))
                                        // The room after the mark: two typed spaces at the usual size, a gap where the text wraps, so its lines have one left edge.
                                        val wraps = Gc.a11y.accessibilitySize
                                        Text(
                                            modifier = if (wraps) Modifier.padding(start = 9.dp) else Modifier,
                                            text = buildAnnotatedString {
                                                withStyle(SpanStyle(fontWeight = FontWeight(650), color = c.ink)) { append(if (wraps) l.name else "  ${l.name}") }
                                                append(dotsBound(" ${l.kind} · ${l.day}"))
                                                l.word?.let { w -> append(dotsBound(" · ")); withStyle(SpanStyle(fontWeight = FontWeight(650), color = c.ink)) { append(w) } }
                                                append("  ›")
                                            },
                                            style = Gc.type.subheadRegular, color = c.ink2,
                                        )
                                    }
                                    val under = gcIconSize(13.dp) + 9.dp
                                    l.sentence?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(start = under, top = 2.dp)) }
                                    if (l.cells.isNotEmpty()) HealMini(l.cells, t.usuallyGoneLabel, Modifier.padding(start = under, top = 8.dp))
                                }
                            }
                        }
                    }
                },
            )
            Domain.SLEEP -> TwoColumns(
                wide,
                left = {
                    GcSectionHeader(t.nights7)
                    Panel {
                        val trend = if (answer.trend is TrendModel.BodyBatteryDay) TrendModel.SleepBars(status.sleepStress.last7.map { it.sleepMinutes?.toDouble() }, status.sleepStress.last7.lastOrNull()?.needMinutes?.toDouble(), false) else answer.trend
                        MiniTrend(trend, Modifier.fillMaxWidth().height(120.dp))
                        WatZieJe(t.watZieJe, t.sleepWhat, Modifier.padding(top = 12.dp))
                    }
                    if (answer.trend is TrendModel.BodyBatteryDay) {
                        GcSectionHeader(t.bbName, aside = "▲ ${t.today}")
                        Panel { MiniTrend(answer.trend, Modifier.fillMaxWidth().height(120.dp)) }
                    }
                },
                right = { SleepSection(status) },
            )
        }
        Door(t.door, t.doorPreview(null), onOpen = { open(TodaySub.Numbers) }, modifier = Modifier.padding(top = 22.dp))
    }
}

@Composable
private fun WeeksPanel(status: Status) {
    val lang = LocalLang.current
    val t = lang.v3
    val weeks = status.performing.weeks.takeLast(6)
    if (weeks.isEmpty()) return
    GcSectionHeader(t.sixWeeks)
    Panel {
        MiniTrend(TrendModel.LoadBars(weeks.map { it.load ?: 0.0 }, status.performing.normalWeek?.low, status.performing.normalWeek?.high), Modifier.fillMaxWidth().height(120.dp))
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            weeks.reversed().forEach { w -> KvRow(formatDayShort(w.end, lang), "${t.workouts(w.sessions)} · ${formatNumber(w.load, lang)}") }
        }
        if (status.performing.state == PerformingState.NO_TRAINING) Text(t.noWorkoutsLine, style = Gc.type.footnote, color = Gc.colors.ink2)
    }
}
