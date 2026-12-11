package dev.garmincoach.mobile.ui.screens.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.Status
import dev.garmincoach.mobile.i18n.v3
import dev.garmincoach.mobile.i18n.v4
import dev.garmincoach.mobile.i18n.week
import dev.garmincoach.mobile.text.Mark
import dev.garmincoach.mobile.text.WeekEvidenceRow
import dev.garmincoach.mobile.text.WeekListRow
import dev.garmincoach.mobile.text.WeekPageModel
import dev.garmincoach.mobile.text.WeekText
import dev.garmincoach.mobile.text.WordWeight
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.BackLink
import dev.garmincoach.mobile.ui.components.DoorItem
import dev.garmincoach.mobile.ui.components.DoorList
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.GcLede
import dev.garmincoach.mobile.ui.components.MarkGlyph
import dev.garmincoach.mobile.ui.components.Panel
import dev.garmincoach.mobile.ui.components.GcSectionHeader
import dev.garmincoach.mobile.ui.theme.Gc

// "Fitter of voorzichtig" (ADR 0020, design v4 D28): the effective sentence and its tail, the range, what counts (6 rows,
// + / - by valence in ink, no colour), the foot lines, the last 8 weeks, the doors. Two columns 7 : 4 from 820 pt.

@Composable
private fun Eyebrow(title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
        MarkGlyph(Mark.LOAD, Modifier.size(11.dp))
        Text("  $title", style = Gc.type.subhead, color = Gc.colors.ink2)
    }
}

/** A failed load (D28 states): the eyebrow and one polite line, nothing else invented. */
@Composable
internal fun WeekErrorPage(onBack: () -> Unit) {
    val lang = LocalLang.current
    Page(maxWidth = 1240.dp) {
        BackLink(lang.v3.back(lang.dict.common.nav.today), onBack)
        Eyebrow(lang.week.pageTitle)
        Text(
            WeekText.error(lang), style = Gc.type.body, color = Gc.colors.ink2,
            modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
internal fun WeekPage(status: Status, onBack: () -> Unit, open: (TodaySub) -> Unit, onOpen: (String) -> Unit) {
    val lang = LocalLang.current
    val model = remember(status, lang) { WeekText.page(status, lang) }
    if (model == null) {
        WeekErrorPage(onBack)
        return
    }
    val v4 = lang.v4
    val doors = @Composable {
        DoorList(
            listOf(
                DoorItem(lang.v3.door, v4.methodPreview) { open(TodaySub.Numbers) },
                DoorItem(v4.inVerloop, v4.inVerloopPreview) { onOpen("days") },
            ),
            Modifier.padding(top = 8.dp).widthIn(max = 560.dp),
            onSurface = true,
        )
    }
    Page(maxWidth = 1240.dp) {
        BoxWithConstraints {
            // D28 note: two columns 7:4 from 940 dp of the page's own content width; the rows decide for themselves (below).
            val wide = maxWidth >= 940.dp
            Column {
                BackLink(lang.v3.back(lang.dict.common.nav.today), onBack)
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                        Column(Modifier.weight(7f)) {
                            Head(model, wide = true)
                            Evidence(model)
                            Feet(model)
                        }
                        Column(Modifier.weight(4f)) {
                            Weeks(model, gap = false)
                            doors()
                        }
                    }
                } else {
                    Head(model, wide = false)
                    Evidence(model)
                    Feet(model)
                    Weeks(model, gap = true)
                    doors()
                }
            }
        }
    }
}

@Composable
private fun Head(m: WeekPageModel, wide: Boolean) {
    val c = Gc.colors
    Eyebrow(m.title)
    // The sentence is the page's h1; its tail is 440 in the same ink (lede).
    // W16: an unknown verdict shows no sentence and no tail (range, evidence and weeks stay).
    if (m.head.isNotEmpty()) {
        GcLede(m.head, if (m.tail.isEmpty()) "" else " ${m.tail}", Modifier.padding(top = 4.dp, end = if (wide) 40.dp else 0.dp).semantics { heading() })
    }
    if (m.range.isNotEmpty()) Text(m.range, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Evidence(m: WeekPageModel) {
    // 32 pt between the range line and the section (D28 rhythm).
    Box(Modifier.padding(top = 32.dp)) { GcSectionHeader(m.evidenceTitle, aside = m.evidenceSub) }
    // One-line rows whenever the evidence column itself is >= 640 dp, whatever the page's column count.
    BoxWithConstraints {
        val oneLine = maxWidth >= 640.dp
        Panel(padding = false) {
            m.evidence.forEachIndexed { i, row ->
                if (i > 0) Hairline()
                if (oneLine) EvidenceRowWide(row) else EvidenceRow(row)
            }
        }
    }
}

@Composable
private fun Feet(m: WeekPageModel) {
    val c = Gc.colors
    Text(m.key, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 8.dp))
    Text(m.lede, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 12.dp))
    Text(m.cadence, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Weeks(m: WeekPageModel, gap: Boolean) {
    Box(Modifier.padding(top = if (gap) 32.dp else 0.dp)) { GcSectionHeader(m.weeksTitle) }
    Panel(padding = false) {
        m.weeks.forEachIndexed { i, w ->
            if (i > 0) Hairline()
            WeekRow(w)
        }
    }
}

private fun weightOf(w: WordWeight): FontWeight = if (w == WordWeight.STRONG) FontWeight(640) else FontWeight(400)

@Composable
private fun colorOf(w: WordWeight): Color = when (w) {
    WordWeight.STRONG, WordWeight.REGULAR -> Gc.colors.ink
    WordWeight.MUTED -> Gc.colors.ink3
}

/** Numbers of the row text in 640 ink, except the fixed windows ("4 weken") and thresholds ("boven 1,3×"). */
private fun numbersBold(text: String, base: Color, strong: Color): AnnotatedString = buildAnnotatedString {
    val re = Regex("""\d+(?:[.,]\d+)?""")
    var at = 0
    for (hit in re.findAll(text)) {
        val before = text.substring(0, hit.range.first)
        val after = text.substring(hit.range.last + 1)
        val fixed = after.startsWith(" weken") || after.startsWith(" weeks") ||
            before.endsWith("boven ") || before.endsWith("above ")
        withStyle(SpanStyle(color = base)) { append(text.substring(at, hit.range.first)) }
        if (fixed) withStyle(SpanStyle(color = base)) { append(hit.value) } else withStyle(SpanStyle(color = strong, fontWeight = FontWeight(640))) { append(hit.value) }
        at = hit.range.last + 1
    }
    withStyle(SpanStyle(color = base)) { append(text.substring(at)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EvidenceRow(r: WeekEvidenceRow) {
    val c = Gc.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).clearAndSetSemantics { contentDescription = r.spoken },
    ) {
        // Line 1: mark column 16 + 8 gap, the name, the push word right-aligned; it wraps under the name when it does not fit.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(16.dp)) {
                    r.mark?.let { Text(it, style = Gc.type.subhead.copy(fontWeight = FontWeight(720)), color = c.ink) }
                }
                Text(r.name, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = if (r.muted) c.ink3 else c.ink, modifier = Modifier.padding(start = 8.dp))
            }
            r.push?.let { Text(it, style = Gc.type.footnote.copy(fontWeight = weightOf(r.pushWeight)), color = colorOf(r.pushWeight)) }
        }
        // Line 2 (and the LOAD detail as a third foot line, ink3): the row text.
        val text = if (r.muted) AnnotatedString(r.text) else numbersBold(r.text, c.ink2, c.ink)
        Text(text, style = Gc.type.subheadRegular, color = if (r.muted) c.ink3 else c.ink2, modifier = Modifier.padding(start = 24.dp, top = 2.dp))
        r.detail?.let { Text(it, style = Gc.type.footnote, color = c.ink3, modifier = Modifier.padding(start = 24.dp, top = 2.dp)) }
    }
}

/** Wide (D28: the evidence column >= 640 dp): one grid line per row, columns 16 | 168 name | 1fr text | push word; the detail sits under the text. */
@Composable
private fun EvidenceRowWide(r: WeekEvidenceRow) {
    val c = Gc.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).clearAndSetSemantics { contentDescription = r.spoken },
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(16.dp)) {
            r.mark?.let { Text(it, style = Gc.type.subhead.copy(fontWeight = FontWeight(720)), color = c.ink) }
        }
        Text(r.name, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = if (r.muted) c.ink3 else c.ink, modifier = Modifier.padding(start = 8.dp).width(160.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            val text = if (r.muted) AnnotatedString(r.text) else numbersBold(r.text, c.ink2, c.ink)
            Text(text, style = Gc.type.subheadRegular, color = if (r.muted) c.ink3 else c.ink2)
            r.detail?.let { Text(it, style = Gc.type.footnote, color = c.ink3, modifier = Modifier.padding(top = 2.dp)) }
        }
        r.push?.let { Text(it, style = Gc.type.footnote.copy(fontWeight = weightOf(r.pushWeight)), color = colorOf(r.pushWeight), modifier = Modifier.padding(top = 2.dp)) }
    }
}

@Composable
private fun WeekRow(w: WeekListRow) {
    val c = Gc.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 8.dp).clearAndSetSemantics { contentDescription = w.spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight(600), color = c.ink)) { append(w.label) }
                append(" · ${w.range}")
            },
            style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Text(w.word, style = Gc.type.subheadRegular.copy(fontWeight = weightOf(w.weight)), color = colorOf(w.weight))
    }
}
