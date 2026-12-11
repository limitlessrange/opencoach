package dev.garmincoach.mobile.ui.screens.days

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.DashboardDay
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.ReadinessBand
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.i18n.days
import dev.garmincoach.mobile.text.DaysText
import dev.garmincoach.mobile.text.FactorLine
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.components.BandRow
import dev.garmincoach.mobile.ui.components.BandStrip
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.Metric
import dev.garmincoach.mobile.ui.components.MetricMark
import dev.garmincoach.mobile.ui.components.Numeral
import dev.garmincoach.mobile.ui.components.Panel
import dev.garmincoach.mobile.ui.components.WarmingUp
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.theme.Gc

// The readiness receipt (§7 ReadinessReceipt, must-fix 7; mock `day`): takeaway → score + band word/range → written sum
// → threshold scale → slot bar (5 slots ∝ max, filled ∝ points, 2 pt gaps, shape + points under each) → band rows with
// "x van y punten" (tap = the arithmetic, ADR 0004) → "Samen 66 van 100" under a 2 pt ink rule → note.

/** The metric (colour + shape) of a factor. */
fun metricOf(key: FactorKey): Metric = when (key) {
    FactorKey.SLEEP -> Metric.SLEEP
    FactorKey.HRV -> Metric.HRV
    FactorKey.RESTING_HR -> Metric.RHR
    FactorKey.BODY_BATTERY -> Metric.BB
    else -> Metric.LOAD
}

/** A text role set in the numeral family (Archivo width 84, tabular) at the role's own (Dynamic Type) size. */
@Composable
fun numeralStyle(role: TextStyle): TextStyle = Gc.type.stat.copy(fontSize = role.fontSize, lineHeight = role.lineHeight, fontWeight = role.fontWeight)

@Composable
fun ReadinessReceipt(day: DashboardDay, today: Boolean) {
    val lang = LocalLang.current
    val d = lang.days
    val c = Gc.colors
    val r = day.readiness
    val lines = DaysText.factorLines(r, lang)
    val hasScore = DaysText.hasScore(r)
    val open = remember(day.date) { mutableStateMapOf<FactorKey, Boolean>() }
    Panel(padding = false) {
        Column(Modifier.padding(Gc.spacing.panel)) {
            Text(DaysText.receiptTakeaway(r, lang), style = Gc.type.takeaway, color = c.ink)
            if (hasScore) {
                val band = r.band ?: ReadinessBand.UNKNOWN
                Row(Modifier.fillMaxWidth().padding(top = Gc.spacing.s12), verticalAlignment = Alignment.Top) {
                    Numeral(formatNumber(r.score, lang), d.outOf100, Gc.type.score, Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(top = 6.dp)) {
                        Text(lang.dict.day.band[band] ?: "", style = Gc.type.title3, color = c.ink)
                        Text(d.bandRange[band] ?: "", style = Gc.type.subheadRegular, color = c.ink2)
                    }
                }
                DaysText.writtenSum(r, lang)?.let { sum ->
                    val score = sum.substringBefore(" ")
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight(700), color = c.ink)) { append(score) }
                            append(sum.removePrefix(score))
                        },
                        style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8),
                    )
                }
                ThresholdScale(r.score ?: 0.0, band, Modifier.padding(top = Gc.spacing.s16))
                ReceiptSlots(lines, DaysText.legend(r, lang), Modifier.padding(top = Gc.spacing.s16))
                Text(d.slotNote(today), style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8))
            }
            DaysText.warming(r, lang)?.let { w ->
                Column(Modifier.padding(top = Gc.spacing.s12)) {
                    val count = w.count
                    if (count != null) WarmingUp(w.sentence, count, w.have, w.of)
                    else Text(w.sentence, style = Gc.type.subheadRegular, color = c.ink2)
                }
            }
        }
        lines.forEach { line ->
            Hairline()
            FactorRow(line, open[line.key] == true) { open[line.key] = open[line.key] != true }
        }
        if (hasScore) {
            Canvas(Modifier.fillMaxWidth().height(2.dp)) { drawRect(c.ink) }
            Row(Modifier.fillMaxWidth().padding(Gc.spacing.panel), verticalAlignment = Alignment.CenterVertically) {
                Text(d.togetherLabel, style = Gc.type.bodyStrong, color = c.ink, modifier = Modifier.weight(1f))
                Numeral(formatNumber(r.score, lang), d.ofHundred, numeralStyle(Gc.type.title3))
            }
        }
        Hairline()
        val (low, high) = DaysText.loadRange(r, lang)
        Text(d.receiptFoot(low, high), style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(Gc.spacing.panel))
    }
}

@Composable
private fun FactorRow(line: FactorLine, open: Boolean, onToggle: () -> Unit) {
    val c = Gc.colors
    val range = line.range
    val low = range?.low?.takeIf { line.place != null }
    val high = range?.high?.takeIf { line.place != null }
    // A shared ±2.5 SD scale: the band (≈ ±1 SD) sits in the middle, wide enough to show the value.
    val center = if (low != null && high != null) (low + high) / 2 else line.value ?: 0.0
    val half = if (low != null && high != null) ((high - low) / 2).coerceAtLeast(0.01) * 2.5 else 1.0
    val v = line.value
    val ax = Gc.a11y.accessibilitySize
    val scaleMin = minOf(center - half, (v ?: center) - half * 0.1)
    val scaleMax = maxOf(center + half, (v ?: center) + half * 0.1)
    Column(Modifier.fillMaxWidth().gcClickable(role = Role.Button, enabled = line.arithmetic != null, onClick = onToggle).padding(horizontal = Gc.spacing.panel, vertical = 4.dp)) {
        BandRow(
            metric = metricOf(line.key),
            label = line.name,
            value = line.valueText,
            unit = line.unit,
            strip = { BandStrip(metricOf(line.key), v, low, high, scaleMin, scaleMax) },
            word = line.place?.word ?: line.missing ?: "",
            arrow = line.place?.direction ?: 0,
            // At accessibility sizes the points move under the word instead of sharing its line (nothing truncates).
            points = if (ax) null else line.pointsText,
        )
        if (ax) Text(line.pointsText, style = Gc.type.footnoteStrong, color = c.ink, modifier = Modifier.padding(bottom = Gc.spacing.s8))
        val arithmetic = line.arithmetic
        if (open && arithmetic != null) {
            Text(arithmetic, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(bottom = Gc.spacing.s8))
        }
    }
}

/** Rustig aan < 50 · Matig 50–74 · Gereed ≥ 75 on a 2 pt hair rule, the current band bold with an ink dot at the score. */
@Composable
private fun ThresholdScale(score: Double, current: ReadinessBand, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val c = Gc.colors
    val bands = listOf(ReadinessBand.TAKE_IT_EASY to 50f, ReadinessBand.MODERATE to 25f, ReadinessBand.READY to 25f)
    Column(modifier.fillMaxWidth().semantics { hideFromAccessibility() }) {
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val gap = 4.dp.toPx()
            val usable = size.width - gap * 2
            var x = 0f
            val mid = size.height / 2
            bands.forEach { (b, span) ->
                val w = usable * span / 100f
                drawLine(if (b == current) c.ink else c.hair, Offset(x, mid), Offset(x + w, mid), if (b == current) 3.dp.toPx() else 2.dp.toPx())
                x += w + gap
            }
            val sx = (score.coerceIn(0.0, 100.0) / 100.0).toFloat() * usable + gap * (if (score >= 75) 2 else if (score >= 50) 1 else 0)
            drawCircle(c.ink, 5.dp.toPx(), Offset(sx, mid))
            drawCircle(c.surface, 5.dp.toPx(), Offset(sx, mid), style = Stroke(1.5.dp.toPx()))
        }
        @Composable
        fun label(b: ReadinessBand, modifier: Modifier, align: TextAlign) {
            val on = b == current
            Text(
                "${lang.dict.day.band[b]} ${lang.days.bandRange[b]}",
                style = if (on) Gc.type.footnoteStrong else Gc.type.footnote,
                color = if (on) c.ink else c.ink3,
                textAlign = align,
                modifier = modifier,
            )
        }
        if (Gc.a11y.accessibilitySize) {
            // Large text: the three labels stack instead of breaking mid-word under their segments.
            Column(Modifier.padding(top = 4.dp)) { bands.forEach { (b, _) -> label(b, Modifier, TextAlign.Start) } }
        } else {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                bands.forEach { (b, span) -> label(b, Modifier.weight(span), TextAlign.Center) }
            }
        }
    }
}

/**
 * The slot bar: one slot per counted factor, as wide as its maximum that day (effective weight, ADR 0004), filled with its points in the metric colour; 2 pt gaps;
 * empty = band + a hair inset; under each slot its shape and points. VoiceOver reads the written sum.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReceiptSlots(all: List<FactorLine>, legend: List<DaysText.LegendItem>, modifier: Modifier) {
    val c = Gc.colors
    // Slots = the day's effective maxima (they add up to 100); a MISSING factor (max 0) gets no slot.
    val lines = all.filter { it.max > 0 }
    lines.sumOf { it.max }.takeIf { it > 0 } ?: return
    val total = lines.sumOf { it.max }
    Column(modifier.fillMaxWidth()) {
        // The bar is decorative: the legend under it carries each slot's shape, name and value (V5-2 §15.4).
        Canvas(Modifier.fillMaxWidth().height(20.dp).clearAndSetSemantics { }) {
            val gap = 2.dp.toPx()
            val usable = size.width - gap * (lines.size - 1)
            var x = 0f
            lines.forEach { p ->
                val w = (p.max / total * usable).toFloat()
                drawRect(c.surface2, Offset(x, 0f), Size(w, size.height))
                drawRect(c.hair, Offset(x + 0.5f, 0.5f), Size(w - 1f, size.height - 1f), style = Stroke(1f))
                val filled = ((p.points ?: 0.0) / p.max).coerceIn(0.0, 1.0).toFloat() * w
                drawRect(metricOf(p.key).color(c), Offset(x, 0f), Size(filled, size.height))
                x += w + gap
            }
        }
        // V5-2 §15.4: the legend, one wrapping row of shape + name + value per slot, in bar order; each item is one spoken sentence.
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 8.dp).testTag(ReceiptTags.LEGEND),
            horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s16), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            legend.forEach { item ->
                Row(Modifier.semantics(mergeDescendants = true) { contentDescription = item.spoken }.testTag(ReceiptTags.LEGEND_ITEM), verticalAlignment = Alignment.CenterVertically) {
                    MetricMark(metricOf(item.key), size = 10.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(item.name + " ", style = Gc.type.footnote, color = c.ink2)
                    Text(item.valueText, style = numeralStyle(Gc.type.footnoteStrong), color = c.ink)
                }
            }
        }
    }
}

/** Test tags of the Cijfers receipt (V5-2 §15.4). */
internal object ReceiptTags {
    const val LEGEND = "receipt.legend"
    const val LEGEND_ITEM = "receipt.legend.item"
}
