package dev.opencoach.mobile.ui.screens.journal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusGroup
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
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.gcIconSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.opencoach.mobile.ui.components.ClickFocus
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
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
import dev.opencoach.mobile.state.SaverView
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.state.TrackState
import dev.opencoach.mobile.text.CheckinCard
import dev.opencoach.mobile.text.HealingText
import dev.opencoach.mobile.text.SpotAsked
import dev.opencoach.mobile.text.SpotLayout
import dev.opencoach.mobile.ui.Loaded
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.BackLink
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.SegmentStyle
import dev.opencoach.mobile.ui.components.GcLede
import dev.opencoach.mobile.ui.components.MarkGlyph
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.TwoColumns
import dev.opencoach.mobile.ui.components.WatZieJe
import dev.opencoach.mobile.ui.components.drawPendingCircle
import dev.opencoach.mobile.ui.components.drawSeverity
import dev.opencoach.mobile.ui.components.drawnOnly
import dev.opencoach.mobile.ui.components.toSeverity
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.screens.coach.WhatHelpsSection
import dev.opencoach.mobile.ui.screens.today.CheckinStatusRow
import dev.opencoach.mobile.ui.screens.today.NormalKey
import dev.opencoach.mobile.ui.screens.today.checkinLineText
import dev.opencoach.mobile.ui.screens.today.rememberRetryFocus
import dev.opencoach.mobile.ui.screens.today.tickTop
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
    // A visit of this page starts here: the refusal of the last visit is gone (v5 section 13.5, "Refused for good").
    remember(store, part) { store.endRefusals() }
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
    val served = (status as? LoadState.Data)?.value
    val today = served?.date ?: h.reports.lastOrNull()?.date ?: ""
    val m = remember(h, lang, today) { HealingText.model(h, today, lang) }
    // v5 section 13.5: the page keeps no copy of a tap; it draws the day's queue, which it serves the newest status as the card does. The queue
    // is there before the question is decided: a spot closed by "Weg" keeps its question for the rest of the day, from the queue or the status.
    served?.let { s -> remember(s) { store.checkinQueue(s) } }
    val view by store.checkinView.collectAsState()
    val asked = HealingText.asked(h, today, served?.verdict?.checkin?.spotAnswers?.firstOrNull { it.part == h.part }?.answer, view)
    // An open spot has its mark, kind, day and curve; one that is not open any more has none of them (its head says so).
    val open = h.open != null
    Page(maxWidth = 1240.dp) {
        BoxWithConstraints {
            val wide = maxWidth >= 860.dp
            Column {
                BackLink(t.back(backLabel ?: lang.dict.common.nav.today), onBack)
                // The mark stands beside the FIRST line of the eyebrow, however many lines it takes (it floated between lines 2 and 3 at AX5).
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(top = 4.dp)) {
                    val markSize = gcIconSize(13.dp)
                    val markTop = tickTop(Gc.type.subhead, markSize)
                    if (open) MarkGlyph(m.mark, Modifier.padding(top = markTop).size(markSize).testTag(SpotTags.EYEBROW_MARK))
                    Text(
                        buildAnnotatedString {
                            append(m.eyebrow)
                            m.healingWord?.let { append(" · "); withStyle(SpanStyle(fontWeight = FontWeight(700), color = c.ink)) { append(it) } }
                        },
                        style = Gc.type.subhead, color = c.ink2,
                        modifier = Modifier.weight(1f).padding(start = if (open) 7.dp else 0.dp).testTag(SpotTags.EYEBROW),
                    )
                }
                GcLede(m.ledeHead, m.ledeTail, Modifier.padding(top = 6.dp))
                m.reported?.let { Text(it, style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)) }
                TwoColumns(
                    wide,
                    left = {
                        if (open) Panel(Modifier.padding(top = 12.dp)) {
                            Text(m.curveTakeaway, style = Gc.type.takeaway, color = c.ink)
                            HealCurve(h, today, Modifier.padding(top = 12.dp))
                            // WatZieJe draws the one hairline above its title itself (a second one stood 12 pt above it).
                            WatZieJe(t.watZieJe, t.curveWhat, Modifier.padding(top = 12.dp))
                        }
                        asked?.let { a -> Question(store, h.part, m.question, a, view, served?.let { CheckinCard.provisional(it) } == true, Modifier.padding(top = if (open) 16.dp else 12.dp)) }
                        // ADR 0016 section 7: what helps this spot, under the check-in question it belongs with.
                        // A spot that is not open has no "Wat helpt" and no strength line (v5 section 13.5).
                        if (body != null && open) WhatHelpsSection(body, h.part, onOpenExercise, onOpenStrength, Modifier.padding(top = 12.dp))
                    },
                    right = {
                        if (m.showTogether) {
                            GcSectionHeader(t.together, aside = t.fromLog)
                            Panel {
                                m.patterns.forEach { p ->
                                    Text(p.line, style = Gc.type.takeaway, color = c.ink)
                                    Text(p.count, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(bottom = if (m.showPhysio) 10.dp else 0.dp))
                                }
                                if (m.patterns.isNotEmpty() && m.showPhysio) Hairline(Modifier.padding(bottom = 10.dp))
                                // BreakText: "fysio·therapeut" breaks at its point at an accessibility size instead of anywhere.
                                if (m.showPhysio) BreakText(t.physio, style = Gc.type.takeaway, color = c.ink2)
                            }
                        }
                        if (m.reports.isNotEmpty()) {
                            GcSectionHeader(t.reported, aside = t.withSession)
                            Panel(padding = false) {
                                m.reports.forEachIndexed { i, r ->
                                    if (i > 0) Hairline()
                                    // At an accessibility size the date is wider than its 84 pt column and ran into the mark: the date takes a line
                                    // of its own above the mark and the text then (one row of mark + text below it).
                                    val stacked = Gc.a11y.accessibilitySize
                                    val mark: @Composable () -> Unit = {
                                        val markSize = gcIconSize(13.dp)
                                        Box(Modifier.width(markSize + 11.dp).padding(top = if (markSize == 13.dp) 2.dp else tickTop(Gc.type.subhead, markSize)).testTag(SpotTags.LOG_MARK + i)) {
                                            val mk = r.mark
                                            if (mk != null) MarkGlyph(mk, Modifier.size(markSize))
                                            else Canvas(Modifier.size(markSize)) { drawPendingCircle(Offset(size.width / 2, size.height / 2), size.width / 2 - 1.dp.toPx(), c.ink2) }
                                        }
                                    }
                                    val text: @Composable (Modifier) -> Unit = { mod ->
                                        Column(mod) {
                                            Text(r.text, style = Gc.type.subhead, color = c.ink)
                                            r.sub?.let { Text(it, style = Gc.type.footnote, color = c.ink2) }
                                        }
                                    }
                                    if (stacked) Column(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) { }) {
                                        Text(r.date, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.fillMaxWidth().testTag(SpotTags.LOG_DATE + i))
                                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Top) { mark(); text(Modifier.weight(1f)) }
                                    } else Row(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.Top) {
                                        Text(r.date, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.width(84.dp).testTag(SpotTags.LOG_DATE + i))
                                        mark()
                                        text(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                        if (m.past.isNotEmpty()) {
                            GcSectionHeader(t.earlier, aside = m.pastCount)
                            Panel(padding = false) {
                                m.past.forEachIndexed { i, p ->
                                    if (i > 0) Hairline()
                                    // At an accessibility size the date (short month, as the reports' dates; a month never breaks inside its name)
                                    // takes a line of its own and the days stand under it, as the reports rows do.
                                    if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) { }) {
                                        Text(p.rangeShort, style = Gc.type.subhead, color = c.ink, modifier = Modifier.fillMaxWidth().testTag(SpotTags.PAST_DATE + i))
                                        Text(p.days, style = Gc.type.subhead.copy(fontWeight = FontWeight.Normal), color = c.ink2, modifier = Modifier.fillMaxWidth().testTag(SpotTags.PAST_DAYS + i))
                                    } else Row(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) { }) {
                                        Text(p.range, style = Gc.type.subhead, color = c.ink, modifier = Modifier.weight(1f).testTag(SpotTags.PAST_DATE + i))
                                        Text(p.days, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.testTag(SpotTags.PAST_DAYS + i))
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
 * Today's question (D81 B17; v5 section 13.5, BL-263): the Vandaag track itself, the same follow-up record (PUT
 * /api/body/today/{part}/follow-up through [TodayStore.answerSpot]). A tap saves, another tap changes it; no Opslaan. The question stays for
 * the rest of the day and today's answer stays selected, "Weg" too ([asked], decided in `shared`). Under the track stands the card's own line
 * ([CheckinStatusRow], its room reserved from the start, so nothing moves when it appears): "Opgeslagen · telt mee in je advies", the failed
 * answer with "Opnieuw", or the refusal; under that the closing sentence.
 */
@Composable
private fun Question(store: TodayStore, part: String, question: String, asked: SpotAsked, view: SaverView, provisional: Boolean, modifier: Modifier) {
    val lang = LocalLang.current
    val t = lang.v3
    val c = Gc.colors
    val order = SPOT_ANSWERS
    val selected = asked.answer?.let { order.indexOf(it) }?.takeIf { it >= 0 }
    val line = CheckinCard.pageSpotLine(view, part, provisional, hasAnswer = selected != null)
    val failed = CheckinCard.failedSpot(view, part)
    val track = remember { ClickFocus() }
    val onRetryFocus = rememberRetryFocus(view, part, track)
    Panel(modifier.testTag(SpotTags.QUESTION)) {
        // The question has the full width and its caption stands under it, a line of its own, at every text size (BL-260; as the card).
        Text(question, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.fillMaxWidth().testTag(SpotTags.QUESTION_TEXT))
        Text(lang.v4.comparedWithYesterday, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.fillMaxWidth().padding(top = 2.dp).testTag(SpotTags.CAPTION))
        // The compact control keeps the four words in one row on a phone (as the card's); at an accessibility size one answer a row.
        GcSegmented(
            t.answerWords,
            selected,
            { i -> store.answerSpot(part, order[i]) },
            modifier = Modifier.padding(top = 12.dp).testTag(SpotTags.ANSWERS).focusGroup(),
            a11yLabel = question,
            style = SegmentStyle.Answer,
            compact = !Gc.a11y.accessibilitySize,
            selectedFocus = track,
        )
        CheckinStatusRow(
            checkinLineText(line, lang, ""), retrying = failed?.retrying == true,
            onRetry = { store.retry(part) }, onRetryFocus = onRetryFocus, more = null, tag = SpotTags.LINE, done = false, reserve = CheckinCard.spotReserve(provisional),
        )
        // After a refusal there is no closing sentence: the refused sentence stands alone (v5 section 13.5).
        val closing = HealingText.closing(selected != null, refused = view.tracks[part] is TrackState.Refused)
        if (closing.isNotEmpty()) Text(
            closing.joinToString(" ") { lang.redesign[it] },
            style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 4.dp).testTag(SpotTags.CLOSING),
        )
    }
}

private val SPOT_ANSWERS = listOf(BodyAnswer.BETTER, BodyAnswer.SAME, BodyAnswer.WORSE, BodyAnswer.GONE)

/** Test tags of the spot page. */
object SpotTags {
    const val QUESTION = "spot-question"
    const val QUESTION_TEXT = "spot-question-text"
    const val CAPTION = "spot-question-caption"
    const val ANSWERS = "spot-answers"
    /** The line under the track (`CheckinStatusRow`'s text node; ".row" its row, ".retry" its button). */
    const val LINE = "spot-question-line"
    const val CLOSING = "spot-question-closing"
    const val EYEBROW_MARK = "spot-eyebrow-mark"
    const val EYEBROW = "spot-eyebrow"
    const val AXIS = "spot-axis-"
    const val CHART = "spot-chart"
    /** The healing curve's plot (its canvas): the numbers under it stand in its cells. */
    const val PLOT = "spot-plot"
    const val CURVE_KEY = "spot-curve-key"
    const val CURVE_AXIS = "spot-curve-axis"
    const val DAY = "spot-day-"
    const val LOG_DATE = "spot-log-date-"
    const val LOG_MARK = "spot-log-mark-"
    const val PAST_DATE = "spot-past-date-"
    const val PAST_DAYS = "spot-past-days-"
}

/**
 * The healing curve (§7 Spot page): severity (weg · licht · matig · ernstig) × days since onset; this episode 3 pt ink
 * with SeverityMarks, "meestal weg" as a band, today dashed hollow + "vandaag?". Earlier episodes are not drawn: the
 * API serves their dates and length, not their daily severity (ADR 0014 §3). Drawn only (#304): "Wat zie je?" under it says what the curve
 * is, and the reports below say each day.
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
    // The axis column is as wide as its widest label (at least 52 pt): "ernstig" broke inside the word at AX5 in a fixed 52 pt.
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val chartStyle = Gc.type.chart
    val axisW = remember(t.severityAxis, density, chartStyle) {
        SpotLayout.axisWidth(t.severityAxis.maxOf { with(density) { measurer.measure(it, chartStyle, softWrap = false).size.width.toDp().value } }).dp
    }
    Column(modifier.fillMaxWidth().testTag(SpotTags.CHART)) {
        Row {
            Column(Modifier.width(axisW).height(150.dp), verticalArrangement = Arrangement.SpaceBetween) {
                t.severityAxis.reversed().forEachIndexed { i, w -> Text(w, style = Gc.type.chart, color = c.ink2, modifier = Modifier.testTag(SpotTags.AXIS + i).drawnOnly()) }
            }
            Canvas(Modifier.weight(1f).height(150.dp).testTag(SpotTags.PLOT)) {
                val top = 8.dp.toPx()
                val bottom = size.height - 8.dp.toPx()
                fun x(day: Int) = SpotLayout.dayX(day, last, size.width)
                fun y(lv: Int) = bottom - lv * (bottom - top) / 3
                (0..3).forEach { lv -> drawLine(c.hair, Offset(0f, y(lv)), Offset(size.width, y(lv)), 1.dp.toPx()) }
                usual?.let { u ->
                    val (l, r) = SpotLayout.usualBand(u.low, u.high, last, size.width)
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
        Row(Modifier.fillMaxWidth().padding(start = axisW, top = 4.dp)) {
            (1..last).forEach { d ->
                // Today's number is the chart's own size in bold: the caption style grew past its neighbours at AX5.
                Text("$d", style = if (d == todayIndex) chartStyle.copy(fontWeight = FontWeight(700)) else chartStyle, color = if (d == todayIndex) c.ink else c.ink3, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).testTag(SpotTags.DAY + d).drawnOnly())
            }
        }
        // The key (the band's own swatch, `surface2` like the band) and the axis line: side by side, on two lines at accessibility sizes.
        if (Gc.a11y.accessibilitySize) {
            Column(Modifier.fillMaxWidth().padding(start = axisW)) {
                usual?.let { Box(Modifier.testTag(SpotTags.CURVE_KEY)) { NormalKey(null, t.usuallyGoneLabel) } }
                Text(t.curveAxis, style = Gc.type.chart, color = c.ink2, modifier = Modifier.testTag(SpotTags.CURVE_AXIS).drawnOnly())
            }
        } else {
            Row(Modifier.fillMaxWidth()) {
                if (usual != null) Box(Modifier.weight(1f).padding(start = axisW).testTag(SpotTags.CURVE_KEY)) { NormalKey(null, t.usuallyGoneLabel) } else Box(Modifier.weight(1f))
                Text(t.curveAxis, style = Gc.type.chart, color = c.ink2, modifier = Modifier.testTag(SpotTags.CURVE_AXIS).drawnOnly())
            }
        }
    }
}
