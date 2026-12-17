package dev.opencoach.mobile.ui.screens.journal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.Healing
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.BodyCoachStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.text.CheckinCard
import dev.opencoach.mobile.text.HealingText
import dev.opencoach.mobile.ui.Loaded
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.BackLink
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.SegmentStyle
import dev.opencoach.mobile.ui.components.GcLede
import dev.opencoach.mobile.ui.components.MarkGlyph
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.TwoColumns
import dev.opencoach.mobile.ui.components.WatZieJe
import dev.opencoach.mobile.ui.components.drawPendingCircle
import dev.opencoach.mobile.ui.components.drawSeverity
import dev.opencoach.mobile.ui.components.toSeverity
import dev.opencoach.mobile.ui.screens.coach.WhatHelpsSection
import dev.opencoach.mobile.ui.theme.Gc

/**
 * The spot page (design v3 §3 "Spot", mock `heal`; GET /api/healing/{part}): eyebrow (part · kind · since · word) →
 * "Dag N. Bij jou meestal …" → the curve + Wat zie je? → today's question (the same record as the strip's) → Wat bij
 * jou samenvalt + the physio line (always) → Wat je meldde → Eerdere keren. ≥ 900: curve + question left, the rest right.
 */
@Composable
fun SpotPage(
    store: TodayStore,
    part: String,
    onBack: () -> Unit,
    body: BodyCoachStore? = null,
    onOpenExercise: (String, String) -> Unit = { _, _ -> },
    onOpenStrength: () -> Unit = {},
    /** The back link's word: where Back goes. Null = Vandaag (the page's own place). */
    backLabel: String? = null,
) {
    val lang = LocalLang.current
    val loader = remember(store, part) { store.healing(part) }
    val state by loader.state.collectAsState()
    Loaded(state, lang.dict.v2.loading, lang.dict.v2.errorTitle, onRetry = loader::reload) { h ->
        SpotContent(store, h, onBack, body, onOpenExercise, onOpenStrength, backLabel)
    }
}

@Composable
private fun SpotContent(
    store: TodayStore,
    h: Healing,
    onBack: () -> Unit,
    body: BodyCoachStore?,
    onOpenExercise: (String, String) -> Unit,
    onOpenStrength: () -> Unit,
    backLabel: String?,
) {
    val lang = LocalLang.current
    val t = lang.v3
    val c = Gc.colors
    val status by store.status.state.collectAsState()
    val today = (status as? dev.opencoach.mobile.state.LoadState.Data)?.value?.date ?: h.reports.lastOrNull()?.date ?: ""
    val m = remember(h, lang, today) { HealingText.model(h, today, lang) }
    Page(maxWidth = 1240.dp) {
        BoxWithConstraints {
            val wide = maxWidth >= 860.dp
            Column {
                BackLink(t.back(backLabel ?: lang.dict.common.nav.today), onBack)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    MarkGlyph(m.mark, Modifier.size(13.dp))
                    Text(
                        buildAnnotatedString {
                            append("  ${m.eyebrow}")
                            m.healingWord?.let { append(" · "); withStyle(SpanStyle(fontWeight = FontWeight(700), color = c.ink)) { append(it) } }
                        },
                        style = Gc.type.subhead, color = c.ink2,
                    )
                }
                GcLede(m.ledeHead, m.ledeTail, Modifier.padding(top = 6.dp))
                m.reported?.let { Text(it, style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)) }
                TwoColumns(
                    wide,
                    left = {
                        Panel(Modifier.padding(top = 12.dp)) {
                            Text(m.curveTakeaway, style = Gc.type.takeaway, color = c.ink)
                            HealCurve(h, today, Modifier.padding(top = 12.dp))
                            Hairline(Modifier.padding(top = 12.dp))
                            WatZieJe(t.watZieJe, t.curveWhat, Modifier.padding(top = 12.dp))
                        }
                        m.question?.let { q -> Question(store, h.part, q, m.todayAnswer, Modifier.padding(top = 16.dp)) }
                        // ADR 0016 section 7: what helps this spot, under the check-in question it belongs with.
                        if (body != null) WhatHelpsSection(body, h.part, onOpenExercise, onOpenStrength, Modifier.padding(top = 12.dp))
                    },
                    right = {
                        GcSectionHeader(t.together, aside = t.fromLog)
                        Panel {
                            m.patterns.forEach { p ->
                                Text(p.line, style = Gc.type.takeaway, color = c.ink)
                                Text(p.count, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(bottom = 10.dp))
                            }
                            if (m.patterns.isNotEmpty()) Hairline(Modifier.padding(bottom = 10.dp))
                            Text(t.physio, style = Gc.type.takeaway, color = c.ink2)
                        }
                        if (m.reports.isNotEmpty()) {
                            GcSectionHeader(t.reported, aside = t.withSession)
                            Panel(padding = false) {
                                m.reports.forEachIndexed { i, r ->
                                    if (i > 0) Hairline()
                                    Row(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.Top) {
                                        Text(r.date, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.width(84.dp))
                                        Box(Modifier.width(24.dp).padding(top = 2.dp)) {
                                            val mk = r.mark
                                            if (mk != null) MarkGlyph(mk, Modifier.size(13.dp))
                                            else Canvas(Modifier.size(13.dp)) { drawPendingCircle(Offset(size.width / 2, size.height / 2), size.width / 2 - 1.dp.toPx(), c.ink2) }
                                        }
                                        Column {
                                            Text(r.text, style = Gc.type.subhead, color = c.ink)
                                            r.sub?.let { Text(it, style = Gc.type.footnote, color = c.ink2) }
                                        }
                                    }
                                }
                            }
                        }
                        if (m.past.isNotEmpty()) {
                            GcSectionHeader(t.earlier, aside = m.pastCount)
                            Panel(padding = false) {
                                m.past.forEachIndexed { i, p ->
                                    if (i > 0) Hairline()
                                    Row(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) { }) {
                                        Text(p.range, style = Gc.type.subhead, color = c.ink, modifier = Modifier.weight(1f))
                                        Text(p.days, style = Gc.type.subheadRegular, color = c.ink2)
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

/**
 * Today's question (D81 B17): the Vandaag track itself, the same follow-up record (PUT /api/body/today/{part}/follow-up through
 * [TodayStore.answerSpot]). A tap saves, another tap changes it; no Opslaan. Today's answer stays selected after the re-read. A
 * failed save puts the segment back and says "Niet opgeslagen · Opnieuw" (D3); otherwise P3's line says the answer is shared.
 */
@Composable
private fun Question(store: TodayStore, part: String, question: String, todayAnswer: BodyAnswer?, modifier: Modifier) {
    val lang = LocalLang.current
    val t = lang.v3
    val v4 = lang.v4
    val c = Gc.colors
    val order = SPOT_ANSWERS
    val status by store.status.state.collectAsState()
    // v5 section 13.5: the page keeps no copy of a tap; it draws the day's queue, which it serves the newest status as the card does.
    (status as? LoadState.Data)?.value?.let { s -> remember(s) { store.checkinQueue(s) } }
    val view by store.checkinView.collectAsState()
    // The same record as Vandaag's: the check-in's answer for this part, else the spot's own entry of today.
    val fromCheckin = (status as? LoadState.Data)?.value?.verdict?.checkin?.spotAnswers?.firstOrNull { it.part == part }?.answer
    val selected = CheckinCard.pickedSpot(view, part, fromCheckin ?: todayAnswer)?.let { order.indexOf(it) }?.takeIf { it >= 0 }
    val failed = CheckinCard.failedSpot(view, part)
    Panel(modifier.testTag(SpotTags.QUESTION)) {
        Row(verticalAlignment = Alignment.Top) {
            Text(question, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.weight(1f))
            Text(t.comparedWithYesterday, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(start = 8.dp))
        }
        GcSegmented(
            t.answerWords,
            selected,
            { i -> store.answerSpot(part, order[i]) },
            modifier = Modifier.padding(top = 12.dp),
            a11yLabel = question,
            style = SegmentStyle.Answer,
        )
        if (failed != null) {
            ResultLine(v4.notSaved, action = v4.retry, onAction = { store.retry(part) }, rule = false)
        } else {
            Text(t.sameQuestion, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

private val SPOT_ANSWERS = listOf(BodyAnswer.BETTER, BodyAnswer.SAME, BodyAnswer.WORSE, BodyAnswer.GONE)

/** Test tags of the spot page. */
object SpotTags {
    const val QUESTION = "spot-question"
}

/**
 * The healing curve (§7 Spot page): severity (weg · licht · matig · ernstig) × days since onset; this episode 3 pt ink
 * with SeverityMarks, "meestal weg" as a band, today dashed hollow + "vandaag?". Earlier episodes are not drawn: the
 * API serves their dates and length, not their daily severity (ADR 0014 §3).
 */
@Composable
private fun HealCurve(h: Healing, today: String, modifier: Modifier = Modifier) {
    val t = LocalLang.current.v3
    val c = Gc.colors
    val s = h.open
    val since = CalendarDate.parse(s?.since)
    val usual = s?.usual ?: h.usual
    val dayCount = s?.day ?: 0
    val last = maxOf(dayCount + 2, (usual?.high ?: 0) + 2, 7)
    fun level(sev: BodySeverity?): Int? = when (sev) {
        BodySeverity.MILD -> 1
        BodySeverity.MODERATE -> 2
        BodySeverity.BAD -> 3
        else -> null
    }
    val points: List<Pair<Int, BodySeverity>> = if (since == null) emptyList() else h.reports.mapNotNull { r ->
        val d = CalendarDate.parse(r.date) ?: return@mapNotNull null
        val sev = r.severity ?: return@mapNotNull null
        (d.epochDay - since.epochDay + 1).toInt() to sev
    }
    val todayIndex = since?.let { CalendarDate.parse(today)?.let { d -> (d.epochDay - it.epochDay + 1).toInt() } }
    Column(modifier.fillMaxWidth().semantics { contentDescription = t.curveWhat }) {
        Row {
            Column(Modifier.width(52.dp).height(150.dp), verticalArrangement = Arrangement.SpaceBetween) {
                t.severityAxis.reversed().forEach { Text(it, style = Gc.type.chart, color = c.ink2) }
            }
            Canvas(Modifier.weight(1f).height(150.dp)) {
                val top = 8.dp.toPx()
                val bottom = size.height - 8.dp.toPx()
                fun x(day: Int) = (day - 1) * size.width / (last - 1)
                fun y(lv: Int) = bottom - lv * (bottom - top) / 3
                (0..3).forEach { lv -> drawLine(c.hair, Offset(0f, y(lv)), Offset(size.width, y(lv)), 1.dp.toPx()) }
                usual?.let { u ->
                    val l = x(u.low) - size.width / (last - 1) / 2
                    val r = x(u.high) + size.width / (last - 1) / 2
                    drawRect(c.surface2, Offset(l, top - 4.dp.toPx()), Size(r - l, bottom - top + 8.dp.toPx()))
                    drawLine(c.edge, Offset(l, top - 4.dp.toPx()), Offset(l, bottom + 4.dp.toPx()), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())))
                }
                if (points.isNotEmpty()) {
                    val p = Path()
                    points.forEachIndexed { i, (d, sev) -> val pt = Offset(x(d), y(level(sev) ?: 0)); if (i == 0) p.moveTo(pt.x, pt.y) else p.lineTo(pt.x, pt.y) }
                    drawPath(p, c.ink, style = Stroke(3.dp.toPx()))
                    points.forEach { (d, sev) ->
                        val center = Offset(x(d), y(level(sev) ?: 0))
                        drawCircle(c.surface, 7.dp.toPx(), center)
                        sev.toSeverity()?.let { drawSeverity(it, center, 6.dp.toPx(), c.ink) }
                    }
                }
                val ti = todayIndex
                if (s != null && !s.answeredToday && ti != null && points.none { it.first == ti }) {
                    val lv = level(points.lastOrNull()?.second) ?: 1
                    drawPendingCircle(Offset(x(ti), y(lv)), 6.dp.toPx(), c.ink2)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 52.dp, top = 4.dp)) {
            (1..last).forEach { d ->
                Text("$d", style = if (d == todayIndex) Gc.type.caption else Gc.type.chart, color = if (d == todayIndex) c.ink else c.ink3, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            usual?.let { Text("▭ ${t.usuallyGoneLabel}", style = Gc.type.chart, color = c.ink2, modifier = Modifier.weight(1f).padding(start = 52.dp)) } ?: Box(Modifier.weight(1f))
            Text(t.curveAxis, style = Gc.type.chart, color = c.ink2)
        }
    }
}
