package dev.opencoach.mobile.ui.screens.today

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
import dev.opencoach.mobile.text.SoftHyphens
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.dotsBound
import dev.opencoach.mobile.ui.components.fittedTogether
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.probeLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.i18n.week
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.text.WeekEvidenceRow
import dev.opencoach.mobile.text.WeekListRow
import dev.opencoach.mobile.text.WeekPageModel
import dev.opencoach.mobile.text.WeekText
import dev.opencoach.mobile.text.WordWeight
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.BackLink
import dev.opencoach.mobile.ui.components.DoorItem
import dev.opencoach.mobile.ui.components.DoorList
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.GcLede
import dev.opencoach.mobile.ui.components.MarkGlyph
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.theme.Gc

// "Fitter of voorzichtig" (ADR 0020, design v4 D28): the effective sentence and its tail, the range, what counts (6 rows,
// + / - by valence in ink, no colour), the foot lines, the last 8 weeks, the doors. Two columns 7 : 4 from 820 pt.

/** Test tag of the key line under the week page's evidence ("+ in je voordeel ..."). */
const val WEEK_KEY_TAG = "week.key"

@Composable
private fun Eyebrow(title: String) {
    // At an accessibility size the words wrap: the mark beside the first line, one left edge for all of them.
    if (Gc.a11y.accessibilitySize) MarkedHead(Mark.LOAD, title, Gc.type.subhead, Gc.colors.ink2, Modifier.padding(top = 12.dp))
    else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
        MarkGlyph(Mark.LOAD, Modifier.size(gcIconSize(11.dp)))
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
    // "Vorige week · 16 – 22 nov": the text layer keeps the dot with its word as soon as the text is larger than the default (the usual size stays as it was).
    if (m.range.isNotEmpty()) Text(m.range, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Evidence(m: WeekPageModel) {
    // 32 pt between the range line and the section (D28 rhythm).
    Box(Modifier.padding(top = 32.dp)) { GcSectionHeader(m.evidenceTitle, aside = m.evidenceSub) }
    // One-line rows whenever the evidence column itself is >= 640 dp, whatever the page's column count; not at an accessibility size, where a
    // name has no room in its column of 160.
    BoxWithConstraints {
        val oneLine = maxWidth >= 640.dp && !Gc.a11y.accessibilitySize
        // At an accessibility size ONE size for every name and every word of the list (ruling 2): the one at which the widest piece of any of them fits
        // (a whole word, or its longest part where it has a hyphen point). A name breaks at its points and never shrinks alone.
        val one = fittedTogether(
            m.evidence.flatMap { SoftHyphens.pieces(it.name) + SoftHyphens.pieces(it.push.orEmpty()) },
            Gc.type.subhead.copy(fontWeight = FontWeight(640)), maxWidth - 32.dp - gcIconSize(16.dp) - 8.dp,
        )
        Panel(padding = false) {
            m.evidence.forEachIndexed { i, row ->
                if (i > 0) Hairline()
                if (oneLine) EvidenceRowWide(row) else EvidenceRow(row, one)
            }
        }
    }
}

@Composable
private fun Feet(m: WeekPageModel) {
    val c = Gc.colors
    // ADR 0048 R23: the key of the marks only when a row has one.
    m.key?.let { Text(it, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 8.dp).testTag(WEEK_KEY_TAG)) }
    Text(m.lede, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 12.dp))
    Text(m.cadence, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Weeks(m: WeekPageModel, gap: Boolean) {
    Box(Modifier.padding(top = if (gap) 32.dp else 0.dp)) { GcSectionHeader(m.weeksTitle) }
    Panel(padding = false) {
        m.weeks.forEachIndexed { i, w ->
            if (i > 0) Hairline()
            WeekRow(w, m.weeks)
        }
    }
}

private fun weightOf(w: WordWeight): FontWeight = if (w == WordWeight.STRONG) FontWeight(640) else FontWeight(400)

/** A word of the week (a verdict, a push): the bold role at 640 when it is strong, else the plain role at 400; the two are the same size at every text size. */
@Composable
private fun weekWordStyle(w: WordWeight): androidx.compose.ui.text.TextStyle =
    if (w == WordWeight.STRONG) Gc.type.subhead.copy(fontWeight = weightOf(w)) else Gc.type.subheadRegular.copy(fontWeight = weightOf(w))

/** The push word of an evidence row beside its name (the stacked rows at an accessibility size set their own style): a footnote. */
@Composable
private fun pushStyle(w: WordWeight): androidx.compose.ui.text.TextStyle =
    if (w == WordWeight.STRONG) Gc.type.footnoteStrong.copy(fontWeight = weightOf(w)) else Gc.type.footnote.copy(fontWeight = weightOf(w))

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
private fun EvidenceRow(r: WeekEvidenceRow, one: androidx.compose.ui.text.TextStyle) {
    val c = Gc.colors
    // The mark column grows with the text: in 16 the "+" was cut at the largest sizes.
    val mark = gcIconSize(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).clearAndSetSemantics { contentDescription = r.spoken },
    ) {
        // Line 1: mark column 16 + 8 gap, the name, the push word right-aligned; it wraps under the name when it does not fit.
        val ax = Gc.a11y.accessibilitySize
        val line1: @Composable (androidx.compose.ui.text.TextStyle) -> Unit = { one ->
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row {
                    Box(Modifier.width(mark)) {
                        r.mark?.let { Text(it, style = Gc.type.subhead.copy(fontWeight = FontWeight(720)), color = c.ink, onTextLayout = probeLayout("mark:${r.name}")) }
                    }
                    Text(r.name, style = one.copy(fontWeight = FontWeight(600)), color = if (r.muted) c.ink3 else c.ink, onTextLayout = probeLayout("name:${r.name}"), modifier = Modifier.padding(start = 8.dp))
                }
                // At an accessibility size it is as large as the name, and under it when it wraps, at the name's edge.
                r.push?.let {
                    Text(
                        it, style = if (ax) one.copy(fontWeight = weightOf(r.pushWeight)) else pushStyle(r.pushWeight), color = colorOf(r.pushWeight),
                        modifier = if (ax) Modifier.padding(start = mark + 8.dp) else Modifier, onTextLayout = probeLayout("push:${r.name}"),
                    )
                }
            }
        }
        // At an accessibility size every name and word of the list is the one size [one] (`fittedTogether` over the list, set by `Evidence`): the push
        // word is never larger than its name, no row is larger than another, and the name breaks at its points and never shrinks alone.
        line1(if (ax) one else Gc.type.subhead)
        // Line 2 (and the LOAD detail as a third foot line, ink3): the row text, not larger than that size.
        val text = if (r.muted) AnnotatedString(r.text) else numbersBold(r.text, c.ink2, c.ink)
        val body = Gc.type.subheadRegular.let { b -> if (ax && one.fontSize < b.fontSize) b.copy(fontSize = one.fontSize, lineHeight = one.lineHeight) else b }
        Text(text, style = body, color = if (r.muted) c.ink3 else c.ink2, onTextLayout = probeLayout("text:${r.name}"), modifier = Modifier.padding(start = mark + 8.dp, top = 2.dp))
        // The detail is not larger than the names either (it stood at 44 under words of about 41).
        val foot = Gc.type.footnote.let { b -> if (ax && one.fontSize < b.fontSize) b.copy(fontSize = one.fontSize, lineHeight = one.lineHeight) else b }
        r.detail?.let { Text(it, style = foot, color = c.ink3, onTextLayout = probeLayout("detail:${r.name}"), modifier = Modifier.padding(start = mark + 8.dp, top = 2.dp)) }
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
        r.push?.let { Text(it, style = pushStyle(r.pushWeight), color = colorOf(r.pushWeight), modifier = Modifier.padding(top = 2.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekRow(w: WeekListRow, all: List<WeekListRow>) {
    val c = Gc.colors
    val row = Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 8.dp).clearAndSetSemantics { contentDescription = w.spoken }
    if (Gc.a11y.accessibilitySize) {
        // At an accessibility size the three parts stand under each other (name, range, word), no dot, equally far apart; every row of the list is at
        // the one size at which the widest name, range and word fit the line (`fittedTogether`), so "voorzichtig" is not broken and no row is larger.
        BoxWithConstraints(row) {
            val measured = Gc.type.subhead.copy(fontWeight = FontWeight(640))
            val one = fittedTogether(all.flatMap { listOf(it.label, it.range, it.word) }, measured, maxWidth)
            Column(verticalArrangement = Arrangement.spacedBy(WEEK_PART_GAP)) {
                Text(w.label, style = one.copy(fontWeight = FontWeight(600)), color = c.ink, onTextLayout = probeLayout("week:${w.label}"))
                Text(w.range, style = one.copy(fontWeight = FontWeight(400)), color = c.ink2, onTextLayout = probeLayout("range:${w.label}"))
                Text(w.word, style = one.copy(fontWeight = weightOf(w.weight)), color = colorOf(w.weight), onTextLayout = probeLayout("word:${w.label}"))
            }
        }
        return
    }
    val week = @Composable { modifier: Modifier ->
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight(600), color = c.ink)) { append(w.label) }
                append(dotsBound(" · ${w.range}"))
            },
            style = Gc.type.subheadRegular, color = c.ink2, onTextLayout = probeLayout("week:${w.label}"), modifier = modifier,
        )
    }
    val word = @Composable { Text(w.word, style = weekWordStyle(w.weight), color = colorOf(w.weight)) }
    Row(row, verticalAlignment = Alignment.CenterVertically) { week(Modifier.weight(1f).padding(end = 12.dp)); word() }
}

/** The distance between the name, the range and the word of a week of the list at an accessibility size: the same between each two. */
private val WEEK_PART_GAP = 4.dp
