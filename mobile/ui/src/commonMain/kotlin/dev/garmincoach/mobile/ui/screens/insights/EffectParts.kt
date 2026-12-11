package dev.garmincoach.mobile.ui.screens.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.EffectMetric
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.whatWorks
import dev.garmincoach.mobile.text.BodyRowModel
import dev.garmincoach.mobile.text.EffectModel
import dev.garmincoach.mobile.text.MetricLine
import dev.garmincoach.mobile.text.ProgressModel
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.Metric
import dev.garmincoach.mobile.ui.components.MetricMark
import dev.garmincoach.mobile.ui.components.WatZieJe
import dev.garmincoach.mobile.ui.components.drawMetricShape
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.theme.Gc

// The Wat werkt parts of design v2 §7: EffectCard (iPhone), EffectRow + compact gauge (iPad), the evidence detail,
// ProgressRow and the body-log row. Screen-specific; built on the shared EffectStrip, MetricMark and WatZieJe.

/** The metric's identity (colour + shape); DAY_STRESS has none of the five, so it gets no mark. */
internal fun EffectMetric.mark(): Metric? = when (this) {
    EffectMetric.HRV -> Metric.HRV
    EffectMetric.RESTING_HR -> Metric.RHR
    EffectMetric.SLEEP_SCORE, EffectMetric.SLEEP_DURATION -> Metric.SLEEP
    EffectMetric.BODY_BATTERY_AT_WAKE, EffectMetric.DAY_RECHARGE -> Metric.BB
    EffectMetric.DAY_STRESS, EffectMetric.UNKNOWN -> null
}

/** "● Rusthartslag 3,4 bpm hoger de ochtend erna": the mark before the metric name, the "when" in ink2. */
@Composable
internal fun EffectHeadline(e: EffectModel, withWhen: Boolean, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Row(modifier, verticalAlignment = Alignment.Top) {
        e.metric.mark()?.let { m ->
            Box(Modifier.heightIn(min = 22.dp).padding(end = 6.dp), contentAlignment = Alignment.Center) { MetricMark(m) }
        }
        Text(
            buildAnnotatedString {
                append(e.headline)
                if (withWhen) withStyle(SpanStyle(fontWeight = FontWeight.W400, color = c.ink2)) { append(" ${e.whenWords}") }
            },
            style = Gc.type.takeaway,
            color = c.ink,
        )
    }
}

/** "duidelijk · teken van belasting · 6 keer · 5 van 6 hoger": size word bold, the rest ink2. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EffectMeta(e: EffectModel, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val rest = listOfNotNull(e.valenceWord, e.countText, e.consistencyText)
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(e.sizeWord, style = Gc.type.footnoteStrong, color = c.ink)
        rest.forEach { Text("· $it", style = Gc.type.footnote, color = c.ink2) }
    }
}

/** The effect strip with the real mean and band; no per-session dots (the API sends aggregates only). */
@Composable
internal fun EffectStripFor(e: EffectModel, lang: Lang, modifier: Modifier = Modifier, dots: List<Double> = emptyList()) {
    val v2 = lang.dict.v2
    MeanStrip(
        mean = e.delta,
        halfBand = e.halfBand,
        meanPill = v2.meanPill(e.signedDelta),
        axisLower = v2.axisLower,
        axisNone = v2.axisNone,
        axisHigher = v2.axisHigher,
        a11y = e.a11y,
        modifier = modifier,
        dots = dots,
        dotColor = e.metric.mark()?.color(Gc.colors) ?: Gc.colors.ink,
    )
}

/** EffectCard (iPhone): kind line → headline → note → strip (clear only) → meta. The whole card opens the evidence. */
@Composable
internal fun EffectCard(e: EffectModel, lang: Lang, dots: List<Double> = emptyList(), inset: Dp? = null, onOpen: () -> Unit) {
    val c = Gc.colors
    Column(
        Modifier.fillMaxWidth().gcClickable(onClick = onOpen).semantics(mergeDescendants = true) { contentDescription = e.a11y }
            .padding(horizontal = inset ?: Gc.spacing.panel, vertical = if (inset != null) 12.dp else Gc.spacing.panel),
    ) {
        Text(e.kindLine, style = Gc.type.footnoteStrong, color = c.ink2)
        EffectHeadline(e, withWhen = true, modifier = Modifier.padding(top = 2.dp))
        e.note?.let { Text(it, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 2.dp)) }
        if (e.clear) EffectStripFor(e, lang, Modifier.padding(top = Gc.spacing.s8, start = 4.dp, end = 4.dp), dots)
        EffectMeta(e, Modifier.padding(top = Gc.spacing.s8))
    }
}

/**
 * The compact gauge (iPad only, §7 EffectRow + Gauge): an SD scale ±1.6, the band ±0.5, a stem from 0 to the mean z and
 * the metric's shape at its end. Decorative: the row's text carries the meaning.
 */
@Composable
internal fun EffectGauge(metric: Metric?, effectSd: Double, modifier: Modifier = Modifier, width: Dp = 150.dp) {
    val c = Gc.colors
    val color = metric?.color(c) ?: c.ink
    Canvas(modifier.width(width).height(28.dp).clearAndSetSemantics { }) {
        val scale = 1.6
        fun x(sd: Double) = ((sd.coerceIn(-scale, scale) + scale) / (2 * scale)).toFloat() * size.width
        val mid = size.height / 2
        val bandTop = 5.dp.toPx()
        // v5 §6: the "geen verschil" zone is a neutral band, `surface2`.
        drawRect(c.surface2, Offset(x(-0.5), bandTop), Size(x(0.5) - x(-0.5), size.height - 2 * bandTop))
        val ew = if (c.highContrast) 2.dp.toPx() else 1.dp.toPx()
        drawLine(c.edge, Offset(x(-0.5), bandTop), Offset(x(-0.5), size.height - bandTop), ew)
        drawLine(c.edge, Offset(x(0.5), bandTop), Offset(x(0.5), size.height - bandTop), ew)
        drawLine(c.ink3, Offset(x(0.0), 2.dp.toPx()), Offset(x(0.0), size.height - 2.dp.toPx()), 1.dp.toPx())
        drawLine(color, Offset(x(0.0), mid), Offset(x(effectSd), mid), 2.dp.toPx())
        if (metric != null) drawMetricShape(metric, Offset(x(effectSd), mid), 10.dp.toPx(), color, ringColor = c.surface)
        else drawCircle(color, 4.dp.toPx(), Offset(x(effectSd), mid))
    }
}

/** EffectRow (iPad ranking): text left, the gauge right; the open row has surface2 and an ink rule on the left. */
@Composable
internal fun EffectRow(e: EffectModel, selected: Boolean, onSelect: () -> Unit) {
    val c = Gc.colors
    Row(
        Modifier.fillMaxWidth().background(if (selected) c.surface2 else c.surface)
            // The 3dp selected rule is drawn, not laid out, so the row's height follows the wrapped meta text.
            .drawBehind { if (selected) drawRect(c.ink, Offset.Zero, Size(3.dp.toPx(), size.height)) }
            .gcClickable(onClick = onSelect).semantics(mergeDescendants = true) { contentDescription = e.a11y; this.selected = selected },
    ) {
        Row(Modifier.weight(1f).padding(start = Gc.spacing.panel, end = Gc.spacing.panel, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = Gc.spacing.s12)) {
                Text(e.kindLine, style = Gc.type.footnoteStrong, color = c.ink2)
                Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    e.metric.mark()?.let { MetricMark(it, Modifier.padding(end = 6.dp)) }
                    Text(e.headline, style = Gc.type.bodyStrong, color = c.ink)
                }
                EffectMeta(e)
            }
            EffectGauge(e.metric.mark(), e.effectSd)
        }
    }
}

/** The evidence of one card (iPad right column; the pushed page on iPhone). */
@Composable
internal fun EffectDetail(e: EffectModel, lang: Lang, watZieJeTitle: String) {
    val c = Gc.colors
    val w = lang.whatWorks
    Column(Modifier.fillMaxWidth()) {
        Text(e.takeaway, style = Gc.type.takeaway, color = c.ink)
        e.note?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 4.dp)) }
        EffectStripFor(e, lang, Modifier.padding(top = Gc.spacing.s12, start = 4.dp, end = 4.dp))
        EffectMeta(e, Modifier.padding(top = Gc.spacing.s8))
        WatZieJe(watZieJeTitle, w.stripExplain(e.clear), Modifier.padding(top = Gc.spacing.s16))
        if (e.metrics.isNotEmpty()) {
            Text(w.tableTitle, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.padding(top = Gc.spacing.s16, bottom = 4.dp))
            e.metrics.forEachIndexed { i, m ->
                if (i > 0) Hairline()
                MetricTableRow(m, highlight = m.metric == e.metric)
            }
            Text(w.tableNote, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 6.dp))
        }
        Hairline(Modifier.padding(top = Gc.spacing.s12))
        e.leftOut?.let { Text(it, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8)) }
        Text(w.guardrail, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8))
    }
}

@Composable
private fun MetricTableRow(m: MetricLine, highlight: Boolean) {
    val c = Gc.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(18.dp)) { m.metric.mark()?.let { MetricMark(it) } }
        Text(m.label, style = if (highlight) Gc.type.subhead else Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f))
        Text(m.change ?: "", style = if (highlight) Gc.type.subhead else Gc.type.subheadRegular, color = c.ink, textAlign = TextAlign.End, modifier = Modifier.padding(horizontal = Gc.spacing.s8))
        Text(m.count, style = Gc.type.footnote, color = c.ink2, textAlign = TextAlign.End, modifier = Modifier.width(64.dp))
    }
}

/** ProgressRow (§7): "Koude douche of ijsbad · Dagboek — 3 van 5" and a segment bar (ink = done). */
@Composable
internal fun ProgressRow(p: ProgressModel) {
    val c = Gc.colors
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = p.a11y }.padding(horizontal = Gc.spacing.panel, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                buildAnnotatedString {
                    append(p.name)
                    withStyle(SpanStyle(fontSize = Gc.type.footnote.fontSize, color = c.ink2)) { append(" · ${p.kindWord}") }
                },
                style = Gc.type.body,
                color = c.ink,
                modifier = Modifier.weight(1f).padding(end = Gc.spacing.s8),
            )
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.W700, color = c.ink)) { append(p.countText.substringBefore(' ')) }
                    append(" " + p.countText.substringAfter(' '))
                },
                style = Gc.type.footnote,
                color = c.ink2,
            )
        }
        SegmentBar(p.have, p.of, Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun SegmentBar(have: Int, of: Int, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.fillMaxWidth().height(4.dp).clearAndSetSemantics { }) {
        val n = of.coerceAtLeast(1)
        val gap = 3.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        repeat(n) { i -> drawRect(if (i < have) c.ink else c.surface2, Offset(i * (w + gap), 0f), Size(w, size.height)) }
    }
}

/** A body-log pattern with a direction: the sentence and its tally ("4 van 5"). */
@Composable
internal fun BodyRow(r: BodyRowModel) {
    val c = Gc.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).semantics(mergeDescendants = true) { }
            .padding(horizontal = Gc.spacing.panel, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(r.text, style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f).padding(end = Gc.spacing.s8))
        Text(r.tally, style = Gc.type.footnoteStrong, color = c.ink)
    }
}

/** HowToRead legend glyphs: the mean rule, the band, and the consistency ticks. */
internal enum class LegendGlyph { MEAN, BAND, COUNT }

@Composable
internal fun Legend(glyph: LegendGlyph, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.size(width = 24.dp, height = 18.dp).clearAndSetSemantics { }) {
        val cx = size.width / 2
        when (glyph) {
            LegendGlyph.MEAN -> drawLine(c.ink, Offset(cx, 1.dp.toPx()), Offset(cx, size.height - 1.dp.toPx()), 3.dp.toPx())
            LegendGlyph.BAND -> {
                drawRect(c.surface2, Offset(2.dp.toPx(), 4.dp.toPx()), Size(size.width - 4.dp.toPx(), size.height - 8.dp.toPx()))
                drawLine(c.edge, Offset(2.dp.toPx(), 4.dp.toPx()), Offset(2.dp.toPx(), size.height - 4.dp.toPx()), 1.dp.toPx())
                drawLine(c.edge, Offset(size.width - 2.dp.toPx(), 4.dp.toPx()), Offset(size.width - 2.dp.toPx(), size.height - 4.dp.toPx()), 1.dp.toPx())
            }
            LegendGlyph.COUNT -> {
                val segW = 4.dp.toPx()
                val gap = 1.5.dp.toPx()
                repeat(4) { i -> drawRect(if (i < 3) c.ink else c.surface2, Offset(i * (segW + gap) + 1.dp.toPx(), size.height / 2 - 2.dp.toPx()), Size(segW, 4.dp.toPx())) }
            }
        }
    }
}
