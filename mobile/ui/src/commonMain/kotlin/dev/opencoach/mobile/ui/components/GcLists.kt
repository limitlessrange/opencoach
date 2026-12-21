package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc

// Lists (redesign R19): two styles by job. Plain = flat on `bg` with hairlines between rows, for content that grows (diary, days,
// workouts). Grouped = an inset `surface` section (radius 20), for setup and input (Settings, forms). Row heights are the iOS ones
// (44, 56 with a second line), not Material's 56/72/88, which would add about 190 pt to a food day.

/** Plain or grouped, see the file comment. */
enum class ListStyle { Plain, Grouped }

/** The start/end inset of a row inside its section: 16 in a grouped section, 0 in a plain one and standalone. */
internal val LocalListInset = compositionLocalOf { 0.dp }

/** True inside a [GcListSection]: a row draws the hairline above itself (the section hides the first). */
internal val LocalListDivider = compositionLocalOf { false }

/**
 * A section of [GcListItem]s with an optional [header] (a [GcSectionHeader], with an [aside] value or an [aside] link when [onAside]
 * is set) and a [footer] note. [tight] drops the header's 8 pt top padding (the fold's first step on Vandaag). Material's `Surface` carries the grouped container at zero elevation (no shadow, no tint).
 */
@Composable
fun GcListSection(
    modifier: Modifier = Modifier,
    style: ListStyle = ListStyle.Grouped,
    header: String? = null,
    aside: String? = null,
    onAside: (() -> Unit)? = null,
    footer: String? = null,
    tight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Design pass S1: at an accessibility size a grouped section draws flat (no inset box), so a row's text gets the column's full
    // width: a long Dutch word ("Pompoensoep", "Streefgewicht" at AX5) then fits on its line instead of breaking inside the word
    // (Skia, the text engine on iOS and the JVM, does not hyphenate: `Hyphens.Auto` has no effect there).
    val shown = if (Gc.a11y.accessibilitySize) ListStyle.Plain else style
    Column(modifier.fillMaxWidth()) {
        if (header != null) GcSectionHeader(header, aside = aside, onAside = onAside, tight = tight)
        val rows: @Composable () -> Unit = {
            CompositionLocalProvider(
                LocalListInset provides if (shown == ListStyle.Grouped) Gc.spacing.s16 else 0.dp,
                LocalListDivider provides true,
            ) {
                // The first row's hairline sits at y = 0: the column is shifted up by it and clipped, so only the ones between rows show.
                Column(
                    Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
                        val p = measurable.measure(constraints)
                        val hide = 1.dp.roundToPx()
                        layout(p.width, (p.height - hide).coerceAtLeast(0)) { p.place(0, -hide) }
                    },
                    content = content,
                )
            }
        }
        if (shown == ListStyle.Grouped) {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = Gc.colors.surface, tonalElevation = 0.dp, shadowElevation = 0.dp) { rows() }
        } else {
            rows()
        }
        if (footer != null) Text(footer, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(start = Gc.spacing.s16, end = Gc.spacing.s16, top = Gc.spacing.s8))
    }
}

/** The most of a row a [GcListItem] value may take beside the headline; a longer value wraps inside it. */
private const val VALUE_MAX_SHARE = 0.6f

/**
 * A footnote line inside a [GcListSection], right under a row: its left edge is the row's text edge ([LocalListInset]: 16 dp in a grouped
 * section, 0 when the section draws flat at an accessibility size), so it never sits deeper than the headline above it.
 */
@Composable
fun GcListNote(text: String, modifier: Modifier = Modifier, testTag: String? = null) {
    Text(
        text, style = Gc.type.footnote, color = Gc.colors.ink2,
        modifier = modifier.padding(horizontal = LocalListInset.current).padding(bottom = 8.dp).then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    )
}

/**
 * One row, with Material's slot names (headline, supporting, leading, trailing) at HIG metrics: 44 pt, 56 pt with a [supporting] line,
 * growing with the text. A [value] sits at the end ([valueNumeric] = tabular numerals, right aligned); at an accessibility text size it
 * drops under the headline; so does a [trailing] control. A row with [onClick] gets the fixed › column (20 pt, `ink3`) unless [chevron] is false;
 * [disclosure] draws ⌄ (false) or ⌃ (true) instead, for a row that expands in place. At an accessibility size the glyph follows the
 * headline's last word (design pass S1: the headline keeps the full width, so a long word is not broken inside).
 *
 * Semantics: a tappable row is one Button node spoken as [spoken] or "headline, value, supporting"; a row with a [trailing] control is NOT
 * merged (the control stays its own stop); any other row is one merged node.
 */
@Composable
fun GcListItem(
    headline: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    leading: (@Composable () -> Unit)? = null,
    value: String? = null,
    valueNumeric: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    chevron: Boolean = onClick != null,
    disclosure: Boolean? = null,
    spoken: String? = null,
    /** The spoken state of a disclosure ("ingeklapt" / "uitgeklapt"): Compose on iOS does not speak an expanded state on its own. */
    stateDescription: String? = null,
) {
    val c = Gc.colors
    val inset = LocalListInset.current
    val divider = LocalListDivider.current
    val ax = Gc.a11y.accessibilitySize
    val hair = c.hair
    val label = spoken ?: listOfNotNull(headline, value?.takeIf { it.isNotBlank() }, supporting?.takeIf { it.isNotBlank() }).joinToString(", ")
    val base = modifier.fillMaxWidth().then(
        if (onClick != null) Modifier.gcClickable(role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = label; stateDescription?.let { this.stateDescription = it } }
        else if (trailing == null) Modifier.semantics(mergeDescendants = true) { if (spoken != null) contentDescription = spoken }
        else Modifier,
    )
    Row(
        base.drawBehind { if (divider) drawLine(hair, Offset(inset.toPx(), 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .heightIn(min = if (supporting != null) 56.dp else 44.dp).padding(horizontal = inset, vertical = Gc.spacing.s8),
        verticalAlignment = if (ax) Alignment.Top else Alignment.CenterVertically,
    ) {
        if (leading != null) Box(Modifier.padding(end = Gc.spacing.s12), contentAlignment = Alignment.Center) { leading() }
        val glyph = when {
            disclosure != null -> if (disclosure) GcIcons.ChevronUp else GcIcons.ChevronDown
            chevron -> GcIcons.ChevronRight
            else -> null
        }
        Column(Modifier.weight(1f)) {
            // Design pass S1: at an accessibility size the › follows the headline's last word instead of keeping its own column, so the
            // headline gets the row's full width.
            if (ax && glyph != null) TextWithGlyph(headline, glyph, MaterialTheme.typography.bodyLarge, c.ink)
            else BreakText(headline, style = MaterialTheme.typography.bodyLarge, color = c.ink, onTextLayout = probeLayout(headline))
            if (supporting != null) BreakText(supporting, style = MaterialTheme.typography.bodyMedium, color = c.ink2, onTextLayout = probeLayout(supporting))
            if (ax && value != null) BreakText(value, style = if (valueNumeric) Gc.type.num else MaterialTheme.typography.bodyMedium, color = c.ink2, onTextLayout = probeLayout(value))
            // At an accessibility size a trailing control drops under the text (like the value): beside it, it would squeeze the
            // headline into a column a few characters wide that breaks inside the words (step-A review).
            if (ax && trailing != null) Box(Modifier.padding(top = Gc.spacing.s8)) { trailing() }
        }
        if (!ax && value != null) {
            // The value gets at most 60 % of the row and wraps inside it; uncapped, a long value ("op basis van wat je verbrandt
            // volgens Garmin") left the headline a column one letter wide (2026-12-02, Eten › Je dagdoel).
            Text(
                value, style = if (valueNumeric) Gc.type.num else MaterialTheme.typography.bodyMedium, color = c.ink2,
                textAlign = TextAlign.End,
                modifier = Modifier.padding(start = Gc.spacing.s8).layout { measurable, constraints ->
                    val capped = if (!constraints.hasBoundedWidth) constraints
                    else constraints.copy(maxWidth = (constraints.maxWidth * VALUE_MAX_SHARE).toInt().coerceAtLeast(constraints.minWidth))
                    val placeable = measurable.measure(capped)
                    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
                },
            )
        }
        // Beside the text a Plain trailing verb keeps its padding (it is not in the text column).
        if (!ax && trailing != null) Box(Modifier.padding(start = Gc.spacing.s8), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalPlainFlush provides false) { trailing() }
        }
        if (!ax && glyph != null) {
            Box(Modifier.padding(start = Gc.spacing.s8).width(gcIconSize(20.dp)), contentAlignment = Alignment.TopEnd) {
                Icon(glyph, contentDescription = null, tint = c.ink3, modifier = Modifier.size(gcIconSize(20.dp)))
            }
        }
    }
}

/**
 * A section label outside a box: [title] in subheadline 560 `ink2` (sentence case, a heading for screen readers), an optional [mark]
 * before it, and an [aside]: a quiet value joined after the title ("Eten · 3 gerechten"), or, with [onAside], a link "aside ›" (44 pt).
 */
@Composable
fun GcSectionHeader(title: String, modifier: Modifier = Modifier, mark: Mark? = null, aside: String? = null, onAside: (() -> Unit)? = null, tight: Boolean = false) {
    val c = Gc.colors
    val text = if (aside != null && onAside == null) "$title · $aside" else title
    val label = if (mark != null) " $text" else text
    val link = aside != null && onAside != null
    if (link && Gc.a11y.accessibilitySize) {
        // At an accessibility size the link drops under the title instead of squeezing it into a narrow column.
        Column(modifier.fillMaxWidth().padding(top = Gc.spacing.s8)) {
            BreakText(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.semantics { heading() }, onTextLayout = probeLayout(label))
            GcButton(aside, onAside, chevron = true)
        }
        return
    }
    Row(
        modifier.fillMaxWidth().padding(top = if (tight) 0.dp else Gc.spacing.s8, bottom = if (link) 0.dp else Gc.spacing.s8),
        verticalAlignment = if (link) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (mark != null) MarkGlyph(mark, Modifier.padding(top = 5.dp).size(12.dp).padding(end = 2.dp))
        BreakText(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.weight(1f).semantics { heading() }, onTextLayout = probeLayout(label))
        if (link) GcButton(aside, onAside, chevron = true, flush = false)
    }
}
