package dev.opencoach.mobile.ui.screens.days

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.dotsBound
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import dev.opencoach.mobile.ui.screens.food.hyphenated
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.HistoryRange
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.Loader
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.text.ThenNowRow
import dev.opencoach.mobile.text.VerloopModel
import dev.opencoach.mobile.text.VerloopText
import dev.opencoach.mobile.text.WordWeight
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.ui.Loaded
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNoGarmin
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.ListStyle
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.GcLede
import dev.opencoach.mobile.ui.components.MarkGlyph
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.RoundIconButton
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.TwoColumns
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.WatZieJe
import dev.opencoach.mobile.ui.components.drawMetricShape
import dev.opencoach.mobile.ui.components.drawSeverity
import dev.opencoach.mobile.ui.components.drawnOnly
import dev.opencoach.mobile.ui.components.Severity
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.components.metric
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.api.RecoveryMetric
import dev.opencoach.mobile.api.SlopeMetric
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.ui.components.CairnPullBox
import dev.opencoach.mobile.ui.components.UpdatedButton
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.heading

/**
 * Verloop root (design v3 §3, mock `verloop`; Dagen renamed): lede → "Jij nu, en 4 weken geleden" (SlopeTable) → Per
 * week (WeekRow, counts) → Per dag (sport + readiness, no past call: ADR 0014 S16a) → the v2 day detail. Reads
 * GET /api/status (shared with Vandaag) and GET /api/history?days=7 for the day rows' readiness.
 */
@Composable
fun VerloopScreen(
    today: TodayStore,
    api: OpenCoachApi,
    regular: Boolean,
    onSettings: () -> Unit,
    onOpenDay: (String) -> Unit,
    /** ADR 0021 D33: Wat werkt left the tab bar; this is its door at the end of Verloop. Null = no door. */
    onOpenInsights: (() -> Unit)? = null,
    /** ADR 0024 §4.2: the Overzicht segment's scroll position, held by the Verloop root so it survives a switch to Trainingen. Null = its own. */
    scroll: androidx.compose.foundation.ScrollState? = null,
) {
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val history = remember(api) { Loader(scope) { api.history(HistoryRange.WEEK) } }
    val state by today.status.state.collectAsState()
    val hist by history.state.collectAsState()
    LaunchedEffect(today) {
        if (today.status.state.value is LoadState.Loading) today.status.reload()
        history.reload()
    }
    // ADR 0033 E42 (B7): mode NONE shows the manual Verloop; not answered (yet), an error or no environment reads as CONNECTED.
    // The mode is read here too (Verloop can be the first page of a visit); while its first read runs the page holds, so a person without
    // a Garmin never sees the Garmin Verloop flash first.
    val env = LocalNoGarmin.current
    LaunchedEffect(env) { env?.functions?.view?.reloadIfStale() }
    val functions = env?.functions?.view?.state?.collectAsState()?.value
    val none = functions != null && NoGarminText.mode(functions) == GarminMode.NONE
    // o3-fixes-2 A9 (as the web): the page waits for the mode only when the status call is a CHECKIN one (the person may have no Garmin);
    // a GARMIN call means a Garmin, so its Verloop draws at once.
    val holding = functions is LoadState.Loading && (state as? LoadState.Data)?.value?.let(StatusText::isCheckin) == true
    Loaded(if (holding) LoadState.Loading else state, lang.dict.v2.loading, lang.dict.v2.errorTitle, onRetry = today.status::reload) { status ->
        val model = remember(status, hist, lang, none) {
            if (none) VerloopText.noGarminModel(status, lang) else VerloopText.model(status, (hist as? LoadState.Data)?.value, lang)
        }
        val syncing by today.syncing.collectAsState()
        CairnPullBox(refreshing = syncing, onRefresh = today::fetchNow, fetchingLabel = lang.v4.fetching) {
        Page(maxWidth = 1240.dp, scroll = scroll) {
            BoxWithConstraints {
                val wide = maxWidth >= 820.dp
                Column {
                    // v4: the top line is the sync control only ("Bijgewerkt 07:12 ↻"). Redesign R2 + design pass S10: Instellingen is the
                    // native toolbar's; the Compose chrome (the snapshot host) draws no settings circle.
                    // E32: mode NONE has no top line (nothing to sync, no date).
                    if (!none) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        // D16 (amended 2026-12-16): the same flag as Vandaag; a failed fetch is said in front of the age.
                        val failure by today.fetchFailure.collectAsState()
                        val shown = StatusText.readout(status, lang, failure)
                        Box(Modifier.weight(1f)) { UpdatedButton(shown, syncing, today::fetchNow, failed = failure?.shows(status.lastSyncedAt) == true) }
                    }
                    if (none) {
                        // E42, o3-fixes-2 A1: `nog.verloop` in the lede style of D92 (sub 15/21 ink2, as the Trainingen deck), an accessible
                        // heading but not the display headline (the page's h1 is the native title "Verloop"); then Per week.
                        Text(
                            model.ledeHead, style = Gc.type.subheadRegular, color = Gc.colors.ink2,
                            modifier = Modifier.padding(bottom = 18.dp).testTag(VerloopTags.LEDE).semantics { heading() },
                        )
                        Weeks(model)
                    } else TwoColumns(
                        wide,
                        left = {
                            GcLede(model.ledeHead, model.ledeTail, Modifier.padding(bottom = 18.dp).testTag(VerloopTags.LEDE))
                            Slope(model, status)
                        },
                        right = {
                            Weeks(model)
                            Days(model, onOpenDay)
                        },
                    )
                    // §5.1 (as A3 on Vandaag): Wat werkt reads the Garmin recovery, so mode NONE has no door to it.
                    if (onOpenInsights != null && !none) {
                        // VL3: the Wat werkt door at the end, a plain list row (§8.9).
                        GcListSection(Modifier.padding(top = 24.dp), style = ListStyle.Plain) {
                            GcListItem(lang.v4.whatWorksDoor, supporting = lang.v4.whatWorksPreview, onClick = onOpenInsights)
                        }
                    }
                }
            }
        }
        }
    }
}

/** "Jij nu, en 4 weken geleden" with band tracks (v4 §6): name + mark … direction word / then · track · now. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Slope(m: VerloopModel, status: Status) {
    val t = LocalLang.current.v3
    val v4 = LocalLang.current.v4
    val c = Gc.colors
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight(600), color = c.ink)) { append(t.slopeTitle) }
            append(" · ${t.slopeSub}")
        },
        style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(bottom = 8.dp).semantics { heading() },
    )
    Panel(padding = false) {
        m.slope.forEachIndexed { i, r ->
            if (i > 0) Hairline(Modifier.padding(horizontal = 16.dp))
            SlopeRowView(r, bandFor(r, status))
        }
    }
    // The key line: hollow = then, filled = now, band = your normal.
    // The words are a key (24 at an accessibility size, owner 2026-12-25), the samples grow with them, and the key wraps BETWEEN its items.
    val k = gcIconSize(1.dp).value
    FlowRow(Modifier.padding(top = 8.dp, start = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(gcIconSize(10.dp))) { drawCircle(c.ink3, 4.dp.toPx() * k, style = Stroke(1.2.dp.toPx() * k)) }
            Text(" ${m.thenLabel}   ", style = Gc.type.chartKey, color = c.ink2, modifier = Modifier.drawnOnly().testTag(VerloopTags.KEY_THEN))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(gcIconSize(10.dp))) { drawCircle(c.ink, 4.dp.toPx() * k) }
            Text(" ${t.slopeNow}   ", style = Gc.type.chartKey, color = c.ink2, modifier = Modifier.drawnOnly().testTag(VerloopTags.KEY_NOW))
        }
        dev.opencoach.mobile.ui.screens.today.NormalKey(null, v4.yourNormal)
    }
}

/** The per-metric normal (v4 §6 "Verloop band tracks"): from today's ranges; VO2 = first ± 1; pain days have none. */
private fun bandFor(r: ThenNowRow, status: Status): Pair<Double, Double>? = when (r.metric) {
    SlopeMetric.RESTING_HR -> status.recovery.metrics.firstOrNull { it.metric == RecoveryMetric.RESTING_HR }?.range?.let { rr -> rr.low?.let { l -> rr.high?.let { h -> l to h } } }
    SlopeMetric.HRV -> status.recovery.metrics.firstOrNull { it.metric == RecoveryMetric.HRV }?.range?.let { rr -> rr.low?.let { l -> rr.high?.let { h -> l to h } } }
    SlopeMetric.VO2_MAX -> r.thenValue?.let { (it - 1) to (it + 1) }
    SlopeMetric.SLEEP_DURATION -> (status.sleepStress.night?.needMinutes ?: status.sleepStress.needTonightMinutes)?.toDouble()?.let { n ->
        // The values are minutes when they are near the need, hours otherwise.
        val scale = if ((r.nowValue ?: n) < 24) 1.0 / 60 else 1.0
        n * 0.9 * scale to n * scale
    }
    else -> null
}

@Composable
private fun SlopeRowView(r: ThenNowRow, band: Pair<Double, Double>?) {
    val c = Gc.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).spokenOnce("${r.name}: ${r.then}, ${r.now}, ${r.word}"),
    ) {
        val mk = r.mark?.takeIf { r.metric != SlopeMetric.PAIN_DAYS }
        // At an accessibility size the name may take two lines ("Rust-/hartslag"): the mark stands beside the first.
        if (mk != null && Gc.a11y.accessibilitySize) dev.opencoach.mobile.ui.screens.today.MarkedHead(mk, r.name, strong(FontWeight(600)), c.ink)
        else Row(verticalAlignment = Alignment.CenterVertically) {
            if (mk != null) MarkGlyph(mk, Modifier.padding(end = 8.dp).size(gcIconSize(11.dp)))
            BreakText(r.name, style = strong(FontWeight(600)), color = c.ink, modifier = Modifier.weight(1f))
            // D81 §4: at an accessibility size the word goes under the name; beside it "Rusthartslag" had a column too narrow for its parts.
            if (!Gc.a11y.accessibilitySize) BreakText(r.word, style = Gc.type.footnote, color = c.ink2)
        }
        if (Gc.a11y.accessibilitySize) BreakText(r.word, style = Gc.type.footnote, color = c.ink2)
        // UX7: the track is drawn once and placed by the layout below (one line at the default size, two at an accessibility size).
        val track: @Composable (Modifier) -> Unit = { mod ->
            Canvas(mod.height(20.dp).padding(horizontal = 8.dp)) {
                val y = size.height / 2
                val a = r.thenValue
                val b = r.nowValue
                val pain = r.metric == SlopeMetric.PAIN_DAYS
                val known = listOfNotNull(a, b) + (band?.toList() ?: emptyList())
                if (known.isEmpty()) return@Canvas
                var lo = if (pain) 0.0 else known.min()
                var hi = if (pain) maxOf(known.max(), 28.0) else known.max()
                if (!pain) {
                    val pad = ((hi - lo).takeIf { it > 0 } ?: 1.0) * 0.12
                    lo -= pad
                    hi += pad
                }
                fun x(v: Double) = ((v - lo) / (hi - lo)).toFloat() * size.width
                drawLine(c.hair, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                if (band != null) {
                    drawRect(r.mark?.metric()?.tint(c) ?: c.surface2, Offset(x(band.first), 2.dp.toPx()), Size(x(band.second) - x(band.first), size.height - 4.dp.toPx()))
                    val dash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))
                    drawLine(c.edge, Offset(x(band.first), 2.dp.toPx()), Offset(x(band.first), size.height - 2.dp.toPx()), 1.dp.toPx(), pathEffect = dash)
                    drawLine(c.edge, Offset(x(band.second), 2.dp.toPx()), Offset(x(band.second), size.height - 2.dp.toPx()), 1.dp.toPx(), pathEffect = dash)
                }
                val metric = r.mark?.metric()
                fun nowMark(at: Offset) = when {
                    metric != null -> drawMetricShape(metric, at, 10.dp.toPx(), metric.color(c), ringColor = c.surface)
                    r.mark == Mark.MODERATE -> drawSeverity(Severity.MODERATE, at, 5.dp.toPx(), c.ink)
                    else -> drawCircle(c.ink, 5.dp.toPx(), at)
                }
                if (a != null && b != null && a != b) {
                    val pa = Offset(x(a), y)
                    val pb = Offset(x(b), y)
                    // 1.5 pt ink arrow from then to now.
                    drawLine(c.ink, pa, pb, 1.5.dp.toPx())
                    val dir = if (b > a) -1f else 1f
                    val head = 5.dp.toPx()
                    drawLine(c.ink, pb, Offset(pb.x + dir * head, y - head * 0.7f), 1.5.dp.toPx())
                    drawLine(c.ink, pb, Offset(pb.x + dir * head, y + head * 0.7f), 1.5.dp.toPx())
                    drawCircle(c.surface, 4.5.dp.toPx(), pa)
                    drawCircle(c.ink3, 4.5.dp.toPx(), pa, style = Stroke(1.2.dp.toPx()))
                    nowMark(pb)
                } else {
                    // Equal: one mark.
                    (b ?: a)?.let { nowMark(Offset(x(it), y)) }
                }
            }
        }
        val thenText: @Composable () -> Unit = {
            Text(r.then, style = Gc.type.subheadRegular, color = c.ink2, softWrap = false, maxLines = 1, modifier = Modifier.widthIn(min = 52.dp).testTag(VerloopTags.THEN))
        }
        val nowText: @Composable () -> Unit = {
            Text(r.now, style = strong(FontWeight(640)), color = c.ink, softWrap = false, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 52.dp).testTag(VerloopTags.NOW))
        }
        if (Gc.a11y.accessibilitySize) {
            // The values on one line (never split), the slope under them on its own.
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                thenText()
                Box(Modifier.weight(1f))
                nowText()
            }
            track(Modifier.fillMaxWidth())
        } else Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            thenText()
            track(Modifier.weight(1f))
            nowText()
        }
    }
}

/** Test tags of Verloop (UX7). */
internal object VerloopTags {
    const val THEN = "verloop.then"
    const val NOW = "verloop.now"
    const val WEEK_VERDICT = "verloop.weekVerdict"
    const val DAY_SPORT = "verloop.daySport"
    /** The readiness of a day row, under the sport at an accessibility size. */
    const val DAY_READINESS = "verloop.dayReadiness"
    /** D84: the sport lines of one week row. */
    const val SPORTS = "verloop.sports"
    /** One sport of a week row at an accessibility size (its parts stand under each other), and its name. */
    const val SPORT = "verloop.sport"
    const val SPORT_NAME = "verloop.sportName"
    const val LEDE = "verloop.lede"
    /** The words of the key under "Jij nu, en 4 weken geleden": then, now (the third item is the normal key, [dev.opencoach.mobile.ui.screens.today.TodayTags.NORMAL_KEY]). */
    const val KEY_THEN = "verloop.keyThen"
    const val KEY_NOW = "verloop.keyNow"
    /** One week row of Per week. */
    const val WEEK = "verloop.week"
    /** ADR 0033 E45: `nog.week.empty` under a NONE week without a manual session. */
    const val WEEK_EMPTY = "verloop.weekEmpty"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Weeks(m: VerloopModel) {
    val t = LocalLang.current.v3
    val c = Gc.colors
    if (m.weeks.isEmpty()) return
    // E42: the aside ("dezelfde drie antwoorden en je weekoordeel") names what a NONE row does not have.
    GcSectionHeader(t.perWeek, aside = if (m.weeks.first().garmin) t.perWeekSub else null)
    Panel(padding = false) {
        m.weeks.forEachIndexed { i, w ->
            if (i > 0) Hairline()
            Column(Modifier.fillMaxWidth().padding(16.dp).testTag(VerloopTags.WEEK).clearAndSetSemantics { contentDescription = w.spoken }) {
                // ADR 0020 D29: the weekly verdict's word at the right end of the week line.
                // UX7: at an accessibility size the verdict word goes under the title, not squeezed beside it.
                val stacked = Gc.a11y.accessibilitySize
                val title: @Composable (Modifier) -> Unit = { mod ->
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight(650), color = c.ink)) { append(w.title) }
                            append(dotsBound(" · ${w.range}")) // no line starts with the dot (#312)
                        },
                        style = Gc.type.subheadRegular, color = c.ink2, modifier = mod,
                    )
                }
                val verdict: @Composable (Modifier) -> Unit = { mod ->
                    BreakText(
                        w.word.text,
                        style = if (w.word.weight == WordWeight.STRONG) strong(FontWeight(640)) else Gc.type.subheadRegular.copy(fontWeight = FontWeight(400)),
                        color = if (w.word.weight == WordWeight.MUTED) c.ink3 else c.ink,
                        modifier = mod.testTag(VerloopTags.WEEK_VERDICT),
                    )
                }
                // E42 (mode NONE): no week word and no Garmin counts, the sport lines only.
                val counts = w.garmin
                if (!counts) title(Modifier)
                else if (stacked) Column {
                    title(Modifier)
                    verdict(Modifier.padding(top = 2.dp))
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    // Larger than the default the title may wrap: its word stands at the first line, not between the two.
                    val first = if (Gc.a11y.scale(dev.opencoach.mobile.ui.theme.TextStyleKey.Body) > 1f) Modifier.alignByBaseline() else Modifier
                    title(Modifier.weight(1f).padding(end = 12.dp).then(first))
                    verdict(first)
                }
                if (counts) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        w.performing?.let { Item(Mark.LOAD, it, bold = true) }
                    }
                    FlowRow(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        w.recovered?.let { Item(Mark.HRV, it) }
                        w.shortNights?.let { Item(Mark.SLEEP, it) }
                    }
                }
                // ADR 0033 E45: a NONE week without a manual session says so under its heading, in ink3.
                w.empty?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink3, modifier = Modifier.padding(top = 4.dp).testTag(VerloopTags.WEEK_EMPTY)) }
                // D84 (S16c): one line per sport under the counts; never a fixed width, so it wraps (C8). A separator never starts a
                // line (non-breaking space before the dot); at an accessibility size every part gets its own line.
                // Stacked (S12): 12 between two sports and 2 between the parts of one, the sport's name in `subhead`; they ran together at 4 under each part.
                if (w.sports.isNotEmpty()) Column(Modifier.padding(top = 8.dp).testTag(VerloopTags.SPORTS), verticalArrangement = Arrangement.spacedBy(if (stacked) 12.dp else 2.dp)) {
                    w.sports.forEach { s ->
                        // R2: one regular style for the whole line (ink2, no bold); the counts above carry the weight.
                        if (stacked) Column(Modifier.testTag(VerloopTags.SPORT), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            s.parts.forEachIndexed { i, p ->
                                if (i == 0) Text(p, style = Gc.type.subhead, color = c.ink, modifier = Modifier.testTag(VerloopTags.SPORT_NAME))
                                else Text(p, style = Gc.type.subheadRegular, color = c.ink2)
                            }
                        } else Text(
                            buildAnnotatedString {
                                append(s.parts.first())
                                s.parts.drop(1).forEach { append("${Char(0xA0)}· $it") }
                            },
                            style = Gc.type.subheadRegular, color = c.ink2,
                        )
                    }
                    w.moreSports?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink3) }
                }
            }
        }
    }
}

/**
 * What stands out in a row of plain words: `subhead` in [weight] (by itself the role's own); the weights 600 and 640 stand in several places of this
 * page, named here once.
 */
@Composable
private fun strong(weight: FontWeight? = null): androidx.compose.ui.text.TextStyle =
    if (weight == null) Gc.type.subhead else Gc.type.subhead.copy(fontWeight = weight)

@Composable
private fun Item(mark: Mark, text: String, bold: Boolean = false) {
    val style = if (bold) strong() else Gc.type.subheadRegular
    // At an accessibility size the words wrap: the mark beside the first line and one left edge for all of them (the typed space indented only the first).
    if (Gc.a11y.accessibilitySize) dev.opencoach.mobile.ui.screens.today.MarkedHead(mark, text, style, Gc.colors.ink)
    else Row(verticalAlignment = Alignment.CenterVertically) {
        MarkGlyph(mark, Modifier.size(gcIconSize(11.dp)))
        BreakText(" $text", style = style, color = Gc.colors.ink)
    }
}

@Composable
private fun Days(m: VerloopModel, onOpenDay: (String) -> Unit) {
    val t = LocalLang.current.v3
    val c = Gc.colors
    GcSectionHeader(t.perDay, aside = t.perDaySub)
    Panel(padding = false) {
        m.days.forEachIndexed { i, d ->
            if (i > 0) Hairline()
            val sport: @Composable (Modifier) -> Unit = { mod ->
                Column(mod) {
                    BreakText(d.sport, style = Gc.type.subheadRegular.hyphenated(), color = c.ink, modifier = Modifier.testTag(VerloopTags.DAY_SPORT))
                    d.sub?.let { BreakText(it, style = Gc.type.footnote.hyphenated(), color = c.ink2) }
                }
            }
            val rowModifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button) { onOpenDay(d.date) }.padding(horizontal = 16.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) { }
            if (Gc.a11y.accessibilitySize) {
                // UX7: the date, the sport and the readiness under each other, so every word has the row to itself; only the arrow stands beside them.
                Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(d.label, style = strong(), color = c.ink)
                        sport(Modifier.padding(top = 2.dp))
                        Text(d.readiness, style = strong(), color = c.ink, modifier = Modifier.padding(top = 2.dp).testTag(VerloopTags.DAY_READINESS))
                    }
                    Icon(GcIcons.ChevronRight, contentDescription = null, tint = c.ink2, modifier = Modifier.size(gcIconSize(18.dp)))
                }
            } else Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
                Text(d.label, style = Gc.type.subhead, color = c.ink, modifier = Modifier.width(72.dp))
                sport(Modifier.weight(1f))
                Text(d.readiness, style = Gc.type.subhead, color = c.ink)
                Icon(GcIcons.ChevronRight, contentDescription = null, tint = c.ink2, modifier = Modifier.size(gcIconSize(18.dp)))
            }
        }
    }
}
