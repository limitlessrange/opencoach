package dev.opencoach.mobile.ui.screens.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.whatWorks
import dev.opencoach.mobile.text.BodyRowModel
import dev.opencoach.mobile.text.EffectModel
import dev.opencoach.mobile.text.evidenceExplain
import dev.opencoach.mobile.text.MetricLine
import dev.opencoach.mobile.text.ProgressModel
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.markAlignment
import dev.opencoach.mobile.ui.components.Metric
import dev.opencoach.mobile.ui.components.MetricMark
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.screens.today.tickTop
import dev.opencoach.mobile.ui.components.WatZieJe
import dev.opencoach.mobile.ui.components.drawMetricShape
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.theme.Gc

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

/** The shape of a Wat werkt sign: it grows with the text ([gcIconSize]; its box is 12 at the usual size, 14e). */
@Composable
private fun signSize(): Dp = gcIconSize(12.dp) - 2.dp

/** "● Rusthartslag 3,4 bpm hoger de ochtend erna": the mark before the metric name, the "when" in ink2. */
@Composable
internal fun EffectHeadline(e: EffectModel, withWhen: Boolean, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Row(modifier, verticalAlignment = Alignment.Top) {
        e.metric.mark()?.let { m ->
            // At an accessibility size the headline wraps and the mark stands at its FIRST line, not at the top of a box of one usual line (#323, review 5).
            val sign = signSize()
            if (Gc.a11y.accessibilitySize) Box(Modifier.padding(end = 6.dp).atFirstLine(Gc.type.takeaway, sign + 2.dp)) { MetricMark(m, size = sign) }
            else Box(Modifier.heightIn(min = 22.dp).padding(end = 6.dp), contentAlignment = Alignment.Center) { MetricMark(m, size = sign) }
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

internal const val EFFECT_META_TAG = "effect.meta"
internal const val EFFECT_FIXED_TAG = "effect.fixedDays"
internal const val EFFECT_GAUGE_TAG = "effect.gauge"
internal const val EFFECT_STRIP_TAG = "effect.strip"
internal const val EFFECT_STRIP_EXPLAIN_TAG = "effect.stripExplain"

/**
 * The sentence under the finding of a clear card on fixed days of the week (ADR 0008 amendment 2026-12-28 point 5): drawn on every form of the card, visible
 * without a tap. It is a statement of its own, so it stands further from the finding and from the note than the lines inside one do: 8 dp above
 * it, 16 dp at an accessibility size (4 dp is no more than the line spacing). [style] is the size of the note above it (the evidence sets the
 * note in `subheadRegular`, so the sentence matches). The card, row and evidence clear their children and speak it themselves, right after the finding.
 */
@Composable
internal fun FixedDaysNote(e: EffectModel, modifier: Modifier = Modifier, style: TextStyle = Gc.type.footnote) {
    val note = e.fixedNote ?: return
    Text(
        note, style = style, color = Gc.colors.ink2,
        modifier = modifier.fillMaxWidth().padding(top = if (Gc.a11y.accessibilitySize) Gc.spacing.s16 else Gc.spacing.s8).testTag(EFFECT_FIXED_TAG),
    )
}
internal const val PROGRESS_NAME_TAG = "effect.progress.name"
internal const val PROGRESS_TALLY_TAG = "effect.progress.tally"
internal const val BODY_TEXT_TAG = "effect.body.text"
internal const val BODY_TALLY_TAG = "effect.body.tally"

/** "duidelijk · teken van belasting · 6 keer · 5 van 6 hoger": size word bold, the rest ink2. */
@Composable
internal fun EffectMeta(e: EffectModel, modifier: Modifier = Modifier) {
    val c = Gc.colors
    val rest = listOfNotNull(e.valenceWord, e.countText, e.consistencyText)
    // At an accessibility size the parts stand under each other with no dot between them (a dot at the end of a line or the start of the next stood
    // alone); spoken as the one line it is (C14).
    if (Gc.a11y.accessibilitySize) {
        val spoken = (listOf(e.sizeWord) + rest).joinToString(" · ")
        Column(modifier.fillMaxWidth().testTag(EFFECT_META_TAG).clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(e.sizeWord, style = if (e.sizeWordBold) Gc.type.footnoteStrong else Gc.type.footnote, color = if (e.sizeWordBold) c.ink else c.ink2)
            rest.forEach { Text(it, style = Gc.type.footnote, color = c.ink2) }
        }
        return
    }
    // Below the accessibility sizes the parts are ONE text: a dot stands only between two parts that exist, with one space on each side, and a
    // no-break space before it, so a wrapped line never starts with "·" (separate texts in a FlowRow did, 14f).
    val spoken = (listOf(e.sizeWord) + rest).joinToString(" · ")
    val strong = Gc.type.footnoteStrong.toSpanStyle()
    Text(
        buildAnnotatedString {
            // a not clear card says "nog geen duidelijk effect" under a bold line that says the same: that line stays plain
            if (e.sizeWordBold) withStyle(strong.copy(color = c.ink)) { append(e.sizeWord) } else append(e.sizeWord)
            rest.forEach { append("${Char(0xA0)}· $it") }
        },
        modifier.fillMaxWidth().testTag(EFFECT_META_TAG).clearAndSetSemantics { contentDescription = spoken },
        style = Gc.type.footnote, color = c.ink2, onTextLayout = dev.opencoach.mobile.ui.components.probeLayout(spoken),
    )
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
        modifier = modifier.testTag(EFFECT_STRIP_TAG),
        dots = dots,
        dotColor = e.metric.mark()?.color(Gc.colors) ?: Gc.colors.ink,
    )
}

/** EffectCard (iPhone): kind line → headline → note → strip (clear only) → meta. The whole card opens the evidence. */
@Composable
internal fun EffectCard(e: EffectModel, lang: Lang, dots: List<Double> = emptyList(), inset: Dp? = null, onOpen: () -> Unit) {
    val c = Gc.colors
    Column(
        Modifier.fillMaxWidth().gcClickable(role = Role.Button, onClick = onOpen).clearAndSetSemantics { contentDescription = e.cardSpoken; role = Role.Button }
            .padding(horizontal = inset ?: Gc.spacing.panel, vertical = if (inset != null) 12.dp else Gc.spacing.panel),
    ) {
        Text(e.kindLine, style = Gc.type.footnoteStrong, color = c.ink2)
        EffectHeadline(e, withWhen = true, modifier = Modifier.padding(top = 2.dp))
        e.note?.let { Text(it, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 2.dp)) }
        FixedDaysNote(e)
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
    Canvas(modifier.width(width).height(28.dp).testTag(EFFECT_GAUGE_TAG).clearAndSetSemantics { }) {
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
            .gcClickable(role = Role.Button, onClick = onSelect).clearAndSetSemantics { contentDescription = e.rowSpoken; role = Role.Button; this.selected = selected },
    ) {
        Column(Modifier.weight(1f).padding(start = Gc.spacing.panel, end = Gc.spacing.panel, top = 12.dp, bottom = 12.dp)) {
            // the kind line and the headline stand in the left column, the gauge on the right; the sentence and the meta line stand under both, at the full width of the row
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = Gc.spacing.s12)) {
                    Text(e.kindLine, style = Gc.type.footnoteStrong, color = c.ink2)
                    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = markAlignment()) {
                        e.metric.mark()?.let { MetricMark(it, Modifier.padding(end = 6.dp).atFirstLine(Gc.type.bodyStrong, signSize() + 2.dp), size = signSize()) }
                        Text(e.headline, style = Gc.type.bodyStrong, color = c.ink)
                    }
                }
                // the size mark of a row: only a clear card has a size to show (a not clear one would put its difference outside the band beside "niet duidelijk")
                if (e.clear) EffectGauge(e.metric.mark(), e.effectSd)
            }
            FixedDaysNote(e)
            EffectMeta(e, Modifier.padding(top = if (e.fixedNote != null) 4.dp else 0.dp))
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
        FixedDaysNote(e, style = Gc.type.subheadRegular)
        if (e.showStrip) EffectStripFor(e, lang, Modifier.padding(top = Gc.spacing.s12, start = 4.dp, end = 4.dp))
        EffectMeta(e, Modifier.padding(top = Gc.spacing.s8))
        // without a strip there is nothing to explain by "de dikke streep": one sentence instead (ADR 0008 amendment #337 point 6)
        WatZieJe(
            watZieJeTitle, w.evidenceExplain(e),
            Modifier.padding(top = Gc.spacing.s16).testTag(EFFECT_STRIP_EXPLAIN_TAG),
        )
        if (e.metrics.isNotEmpty()) {
            Text(w.tableTitle, style = dev.opencoach.mobile.ui.theme.headingOverText(), color = c.ink, modifier = Modifier.padding(top = Gc.spacing.s16, bottom = 4.dp))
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

/** The name of a metric row of the evidence table at an accessibility size (its mark stands at its first line). */
internal const val METRIC_ROW_LABEL_TAG = "effect.metric.label"

@Composable
internal fun MetricTableRow(m: MetricLine, highlight: Boolean) {
    val c = Gc.colors
    if (Gc.a11y.accessibilitySize) {
        // The change stands under the name, its count under that, on one left edge (#327): beside the name the three were a column of one word each.
        val markSize = gcIconSize(10.dp)
        val style = if (highlight) Gc.type.subhead else Gc.type.subheadRegular
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) { }) {
            Box(Modifier.width(markSize + 2.dp + 8.dp).padding(top = tickTop(style, markSize + 2.dp))) { m.metric.mark()?.let { MetricMark(it, size = markSize) } }
            Column(Modifier.weight(1f)) {
                Text(m.label, style = style, color = c.ink, modifier = Modifier.testTag(METRIC_ROW_LABEL_TAG))
                m.change?.let { Text(it, style = style, color = c.ink) }
                Text(m.count, style = Gc.type.footnote, color = c.ink2)
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(signSize() + 8.dp)) { m.metric.mark()?.let { MetricMark(it, size = signSize()) } }
        Text(m.label, style = if (highlight) Gc.type.subhead else Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f))
        Text(m.change ?: "", style = if (highlight) Gc.type.subhead else Gc.type.subheadRegular, color = c.ink, textAlign = TextAlign.End, modifier = Modifier.padding(horizontal = Gc.spacing.s8))
        Text(m.count, style = Gc.type.footnote, color = c.ink2, textAlign = TextAlign.End, modifier = Modifier.width(64.dp))
    }
}

/** ProgressRow (§7): "Koude douche of ijsbad · Dagboek — 3 van 5" and a segment bar (ink = done). */
@Composable
internal fun ProgressRow(p: ProgressModel) {
    val c = Gc.colors
    Column(Modifier.fillMaxWidth().spokenOnce(p.a11y).padding(horizontal = Gc.spacing.panel, vertical = 12.dp)) {
        // At an accessibility size the tally stands under the name, on its left (a column beside it had a word's width left; C15).
        val ax = Gc.a11y.accessibilitySize
        val name = @Composable { m: Modifier ->
            Text(
                buildAnnotatedString {
                    append(p.name)
                    withStyle(SpanStyle(fontSize = Gc.type.footnote.fontSize, color = c.ink2)) { append(" · ${p.kindWord}") }
                },
                style = Gc.type.body,
                color = c.ink,
                modifier = m.testTag(PROGRESS_NAME_TAG),
            )
        }
        val tally = @Composable { m: Modifier ->
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.W700, color = c.ink)) { append(p.countText.substringBefore(' ')) }
                    append(" " + p.countText.substringAfter(' '))
                },
                style = Gc.type.footnote,
                color = c.ink2,
                modifier = m.testTag(PROGRESS_TALLY_TAG),
            )
        }
        if (ax) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            name(Modifier.fillMaxWidth())
            tally(Modifier)
        } else Row(verticalAlignment = Alignment.Top) {
            name(Modifier.weight(1f).padding(end = Gc.spacing.s8))
            tally(Modifier)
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
    // The tally under the text at an accessibility size (C15).
    if (Gc.a11y.accessibilitySize) Column(
        Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).semantics(mergeDescendants = true) { }
            .padding(horizontal = Gc.spacing.panel, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(r.text, style = Gc.type.body, color = c.ink, modifier = Modifier.fillMaxWidth().testTag(BODY_TEXT_TAG))
        Text(r.tally, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.testTag(BODY_TALLY_TAG))
    } else Row(
        Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).semantics(mergeDescendants = true) { }
            .padding(horizontal = Gc.spacing.panel, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(r.text, style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f).padding(end = Gc.spacing.s8).testTag(BODY_TEXT_TAG))
        Text(r.tally, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.testTag(BODY_TALLY_TAG))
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
