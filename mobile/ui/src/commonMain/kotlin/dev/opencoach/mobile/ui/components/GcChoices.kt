package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.text.SegmentLayout
import dev.opencoach.mobile.text.TextFit
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.theme.GcColors
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.screens.today.tickGap
import dev.opencoach.mobile.ui.screens.today.tickSize
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.TextStyleKey
import dev.opencoach.mobile.ui.theme.inShape

// Choosing and stepping (redesign R19): Material 3 SegmentedButton, FilterChip, Switch, Checkbox and OutlinedIconButton in the v4 skin.

/**
 * One selection grammar (D72): a knob one step lighter than its track, a 1 pt `edge` ring and an ink label at 640; never an ink fill.
 * [Answer]: one question, one tap saves (the same knob plus an ink ✓ before the label, 48 pt). [Switch]: a view or setting switch (44 pt).
 */
enum class SegmentStyle { Answer, Switch }

/** Track padding plus its 1 dp ring: the knob sits this far inside the track (D72). Pinned by `ColorSchemeContrastTest`. */
internal val TrackInset = 4.dp

/** The one knob shape of every selection control (D72). */
internal val KnobShape = RoundedCornerShape(7.dp)

/** The chosen segment's fill (the knob), its label and the track it sits on. */
internal data class SegmentSelection(val fill: Color, val label: Color, val track: Color)

/** V5-2 §15.2: the chosen knob's `accent-text` ring is 1.5 pt, and a segment's side padding is 12 pt. */
internal val SELECTED_RING = 1.5.dp

/** The drawn tick of the chosen answer in a segmented control (#81: 12 at normal sizes, 0.9 x the label's font size at an accessibility size). */
const val SEGMENT_TICK_TAG = "segment.tick"

/** The word of the chosen answer in an [Answer][SegmentStyle.Answer] control (the test reads its distance from the tick). */
const val SEGMENT_WORD_TAG = "segment.word"
internal val SEGMENT_PAD = 12.dp

/**
 * The chosen segment, both [SegmentStyle]s and both themes (V5-2 §15.2): a `surface` knob on a `surface2` track in BOTH modes (the app used
 * `bg` in dark). The cue is the 1.5 pt `accent-text` ring plus weight 640, never the fill alone (`ColorSchemeContrastTest`).
 */
internal fun switchSelection(c: GcColors): SegmentSelection =
    SegmentSelection(fill = c.surface, label = c.ink, track = c.surface2)

/** Material's segment colours in the v4 skin for [style]. */
@Composable
private fun segmentColors(c: GcColors, style: SegmentStyle, outlined: Boolean = false): androidx.compose.material3.SegmentedButtonColors {
    val on = switchSelection(c)
    // An outlined control has no track fill: the segments that are not chosen are the card's own surface.
    val track = if (outlined) Color.Transparent else on.track
    return when (style) {
        SegmentStyle.Answer -> SegmentedButtonDefaults.colors(
            activeContainerColor = on.fill, activeContentColor = c.ink, activeBorderColor = c.accentText,
            inactiveContainerColor = track, inactiveContentColor = c.ink2, inactiveBorderColor = track,
            disabledActiveContainerColor = c.surface2, disabledActiveContentColor = c.ink3, disabledActiveBorderColor = c.edge,
            disabledInactiveContainerColor = c.surface,disabledInactiveContentColor = c.ink3, disabledInactiveBorderColor = c.hair,
        )
        SegmentStyle.Switch -> SegmentedButtonDefaults.colors(
            activeContainerColor = on.fill, activeContentColor = c.ink, activeBorderColor = c.accentText,
            inactiveContainerColor = on.track, inactiveContentColor = c.ink2, inactiveBorderColor = on.track,
            disabledActiveContainerColor = c.surface, disabledActiveContentColor = c.ink3, disabledActiveBorderColor = c.edge,
            disabledInactiveContainerColor = c.surface2, disabledInactiveContentColor = c.ink3, disabledInactiveBorderColor = c.surface2,
        )
    }
}

/**
 * A single-choice control built on Material's `SegmentedButton`: each option is a radio button in one `selectableGroup`, re-tapping the
 * chosen one does nothing (D3), a change plays the selection haptic. The [question] is drawn above (a visible heading, so the group
 * needs no extra screen-reader stop); [a11yLabel] names the group only when there is no visible question. Each segment is as wide as
 * its one-line label (+ 2 x 12 pt) with the spare width shared equally; when the labels do not fit one row they wrap to the next row
 * ([SegmentLayout]), one option a row at accessibility sizes: a label never clips, never ellipsizes, never breaks inside a word.
 * [trailing] (a scan button) sits after the segments and moves below them at an accessibility size.
 * The default knob (segment) height is 48 pt for [SegmentStyle.Answer] and 44 pt for [SegmentStyle.Switch], so a tap target is never under 44;
 the track around it adds [TrackInset] on each side. Segments grow with the text.
 */
@Composable
fun GcSegmented(
    options: List<String>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    question: String? = null,
    a11yLabel: String? = null,
    style: SegmentStyle = SegmentStyle.Switch,
    height: Dp = if (style == SegmentStyle.Answer) 48.dp else 44.dp,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    /**
     * Design pass S7: short labels in one row, each segment as wide as its label (subheadline size, 4 pt side padding) instead of equal
     * thirds or quarters; only when they cannot fit (an accessibility size, a narrow window) do they wrap like the default.
     */
    compact: Boolean = false,
    /** What a screen reader says for each option when it needs more than the label ("0,25 kg per week" for the visible "0,25"); null = the labels. */
    spoken: List<String>? = null,
    /** An explicit grid: this many options a row in equal columns (the nine workout kinds, two a row); null = rows by the labels' own widths. */
    columns: Int? = null,
    /** The [question] looks like a Weergave section heading (ink, the strong small weight), not the 560 ink2 subhead of a form question. */
    headingLook: Boolean = false,
    /** The chosen segment's own focus target (not the group's: a request on a group goes to its first child). Null = none. */
    selectedFocus: ClickFocus? = null,
    /**
     * v5 section 13.5 (the all-spots row): the control has no track fill and a 1 pt `edge` ring (2 pt at high contrast), the knob, its ring
     * and the tick as everywhere. [Answer] style only; the default look is unchanged.
     */
    outlined: Boolean = false,
    /** The FIRST option's own focus target (the link's focus goes to the first answer when nothing is chosen). Null = none. */
    firstFocus: ClickFocus? = null,
    /** What describes the whole group to a screen reader (the all-spots row's line), on the group's own node; null = nothing. */
    groupDescription: String? = null,
    /**
     * What does not fit beside each other goes one a row, on the leading edge, at every text size, never two and one (owner, 2026-12-24 and
     * 2026-12-25; D92, #320): with [columns] too (while every word has room in its column they stay two a row) and for [SegmentStyle.Switch]
     * too. Only "Hoe zwaar was het?", "Soort", the Verloop switch and the week switch (#330 14b) pass it; false = centred as before.
     */
    startWhenStacked: Boolean = false,
) {
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    // The compact control's word is a `subhead`, but inside its shape never larger than `button` (#327: else it outgrew the normal control's 40).
    val baseStyle = MaterialTheme.typography.labelLarge.let { l -> if (compact) Gc.type.subhead.inShape().let { s -> l.copy(fontSize = s.fontSize, lineHeight = s.lineHeight) } else l }
    // V5-2 §15.2: each segment is as wide as its one-line label plus 2 x 12 padding.
    // The compact control (the Eten add sheet's four methods beside the scan button, pinned to ONE row at 393 pt: FoodRedesignTest) keeps 4.
    val sidePad = if (compact) 4.dp else SEGMENT_PAD
    // Measured, not estimated: each whole label at the chosen weight (640, the wider one), one line.
    val widths = remember(options, baseStyle, density) {
        val bold = baseStyle.copy(fontWeight = FontWeight(640))
        options.map { o -> with(density) { measurer.measure(o, bold, softWrap = false).size.width.toDp().value } }
    }
    // The ✓ of a chosen answer takes room beside a long word (Material's 18 pt icon and its gap).
    val longestChars = options.maxOfOrNull { o -> o.split(' ').maxOfOrNull { it.length } ?: 0 } ?: 0
    // A7 (D-A S7): from six characters on ("Gewoon", "Rustig") the word and the ✓ need the room together.
    // The compact answer control (the check-in card's five words in ONE row) draws its own 12 pt tick in the label: 12 + 3 gap, reserved in
    // every segment, so a word never touches its ring when it is chosen and the other segments do not change width.
    // #81 review: at large text the tick also stands in the label, never in Material's icon slot (which puts the label at a fixed offset
    // after an 18 dp icon, so a grown tick touched the word).
    val inLabel = style == SegmentStyle.Answer && (compact || ax)
    // #81: at large text the tick is 0.9 x the label's font size with 8 before the word, reserved in every segment (chosen or not: a tap moves nothing).
    val tick = tickSize(baseStyle)
    val tickGap = tickGap(3)
    val check = if (inLabel) tick.value + tickGap.value else if (style == SegmentStyle.Answer && longestChars >= 6) (if (ax) tick.value + 8f else 26f) else 0f
    // + 2: the segment's 1 pt borders, so a label that measures just under its segment never breaks.
    val allNeeds = widths.map { it + 2 * sidePad.value + 2f + check }
    // An explicit grid ([columns]) holds when each cell fits the longest WORD (a label may wrap between words, never inside one).
    val wordNeed = remember(options, baseStyle, density) {
        val bold = baseStyle.copy(fontWeight = FontWeight(640))
        val word = options.maxOfOrNull { o -> o.split(' ').maxOfOrNull { w -> with(density) { measurer.measure(w, bold, softWrap = false).size.width.toDp().value } } ?: 0f } ?: 0f
        word + 2 * sidePad.value + 2f + check
    }
    val colors = segmentColors(c, style, outlined)
    val trackColor = if (outlined) Color.Transparent else switchSelection(c).track
    val ring = if (outlined) BorderStroke(if (c.highContrast) 2.dp else 1.dp, c.edge) else BorderStroke(1.dp, c.hair)
    val segments: @Composable (Modifier) -> Unit = { m ->
        BoxWithConstraints(m) {
            // The track's own padding and ring (D72) take TrackInset on each side of the row.
            val room = maxWidth.value - 2 * TrackInset.value
            // One row while the labels fit it, else the next row (SegmentLayout, V5-2 §15.2); at an accessibility size one option a row.
            // The in-label tick is reserved in every segment while that fits; on a narrow phone with long words (English at 375) only the chosen
            // segment keeps its room, so the five words stay one row (BL-206 A-M1).
            val needs = if (inLabel && compact && allNeeds.sum() > room) allNeeds.mapIndexed { i, n -> if (i == selected) n else n - check } else allNeeds
            val fitted = SegmentLayout.rows(needs, room, 0f)
            // An explicit grid ([columns], e.g. the nine workout kinds, two a row): equal columns, rows in contract order, a lone last option
            // as wide as the others (#320), no hairs; only while every cell holds its longest label (else the labels' own rows below). Never at an
            // accessibility size (one option a row there).
            val perRow = columns ?: 0
            val grid = perRow > 0 && !ax && options.size > perRow && wordNeed * perRow <= room
            // [startWhenStacked]: what does not fit beside each other goes one a row at every size, never two and one (owner, 2026-12-24 and
            // 2026-12-25), also with [columns] (the grid is the "fits" case: while every word has room in its column the choices stay two a row).
            val oneByOne = fitted.size > 1 && (ax || (startWhenStacked && !grid))
            val rows = if (grid) options.indices.chunked(perRow) else if (oneByOne) options.indices.map { listOf(it) } else fitted
            // One option a row (and every wrap at an accessibility size) stacks inside ONE track with hair dividers between the rows (a
            // vertical list of choices, the knob marks the chosen one: D72), not as separate pills that read as buttons.
            val oneTrack = rows.size > 1 && (ax || grid || rows.all { it.size == 1 })
            val start = startWhenStacked && oneByOne
            // On the leading edge the tick stands in the label (Material's icon slot centres the pair); below the accessibility sizes in the slot's own size.
            val tickInLabel = inLabel || (start && style == SegmentStyle.Answer)
            val labelTick = if (inLabel) tick else SegmentedButtonDefaults.IconSize
            val labelGap = if (inLabel) tickGap else 8.dp
            val track = Modifier.fillMaxWidth().clip(Gc.shapes.control).background(trackColor).border(ring, Gc.shapes.control).padding(TrackInset)
            Column(
                (if (oneTrack) track else Modifier.fillMaxWidth()).selectableGroup().semantics {
                    if (question == null && a11yLabel != null) contentDescription = a11yLabel
                    if (groupDescription != null) stateDescription = groupDescription
                },
                verticalArrangement = Arrangement.spacedBy(if (oneTrack) 0.dp else Gc.spacing.s4),
            ) {
            rows.forEachIndexed { r, row ->
                // A10: no hair touches the chosen knob (its own edge already parts it from the rows around it); the gap keeps its height.
                val beside = selected != null && (selected in row || (r > 0 && selected in rows[r - 1]))
                if (oneTrack && r > 0) Box(Modifier.fillMaxWidth().padding(vertical = 1.dp).height(1.dp).background(if (grid || beside) Color.Transparent else c.hair))
                // The track (D72): a rounded container with a 1 dp `hair` ring in both themes, the knob inset inside it.
                SingleChoiceSegmentedButtonRow(
                    if (oneTrack) Modifier.fillMaxWidth() else track,
                    space = 0.dp,
                ) {
                    val rowWeights = if (grid) row.map { 1f } else SegmentLayout.weights(row.map { needs[it] }, room, 0f)
                    row.forEachIndexed { k, i ->
                        val on = i == selected
                        // The chosen segment has an accent edge of its own (1.5 pt): the focus ring is in the label's colour, clear of that edge, so
                        // "in focus" and "chosen" are never the same picture.
                        val part = Modifier.weight(rowWeights[k]).defaultMinSize(minHeight = height)
                            .then(if (on && selectedFocus != null) Modifier.clickFocus(selectedFocus) else Modifier)
                            .then(if (i == 0 && firstFocus != null) Modifier.clickFocus(firstFocus) else Modifier)
                            .gcFocusRing(enabled, KnobShape, ring = if (on) c.ink else c.ink2, material = true)
                        WithoutMaterialTarget { SegmentedButton(
                            selected = on,
                            onClick = { if (enabled && !on) { Haptics.selection(); onSelect(i) } },
                            // One knob shape for every style: fully rounded (inner radius), not Material's outer-corners-only item shape.
                            shape = KnobShape,
                            // Each segment gets its label's width plus an equal share of the spare room (this weight is outside Material's own
                            // weight(1f), so it wins); the cell is at least [height] (44) tall, the hit area.
                            modifier = part,
                            enabled = enabled,
                            colors = colors,
                            contentPadding = PaddingValues(horizontal = sidePad, vertical = 4.dp),
                            border = SegmentedButtonDefaults.borderStroke(if (on) colors.activeBorderColor else colors.inactiveBorderColor, if (on) SELECTED_RING else 1.dp),
                            // A ✓ on the chosen answer (selection is never colour alone); the switch style carries no icon.
                            // Fixed at Material's 18 dp: the segment reserves exactly that much room for it (a scaled glyph would overlap the label).
                            icon = { if (!tickInLabel && style == SegmentStyle.Answer && on) Icon(GcIcons.Check, contentDescription = null, modifier = Modifier.size(SegmentedButtonDefaults.IconSize).testTag(SEGMENT_TICK_TAG)) },
                            label = {
                                val word: @Composable () -> Unit = {
                                    BreakText(
                                        options[i],
                                        style = baseStyle.copy(fontWeight = FontWeight(if (on) 640 else 440)),
                                        textAlign = if (start) TextAlign.Start else TextAlign.Center,
                                        modifier = (spoken?.getOrNull(i)?.let { s -> Modifier.semantics { contentDescription = s } } ?: Modifier)
                                            .then(if (on && style == SegmentStyle.Answer) Modifier.testTag(SEGMENT_WORD_TAG) else Modifier),
                                    )
                                }
                                // Choices that stand under each other, on the leading edge: every word starts at the edge and the tick stands at the END of
                                // its row (`RowTick`, ruling 3), its room kept in every row, so a tap moves no word and changes no row's height. At the first
                                // line of a word that wraps.
                                if (start) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(labelGap), verticalAlignment = markAlignment()) {
                                    Box(Modifier.weight(1f)) { word() }
                                    if (style == SegmentStyle.Answer) {
                                        val room = Modifier.atFirstLine(baseStyle, labelTick).size(labelTick)
                                        if (on) Icon(GcIcons.Check, contentDescription = null, modifier = room.testTag(SEGMENT_TICK_TAG)) else Spacer(room)
                                    }
                                }
                                // The tick (12 x 12) stands directly before its word, 3 pt apart (v5 section 13.5), inside the label so the pair is centred.
                                else if (tickInLabel) Row(horizontalArrangement = Arrangement.spacedBy(labelGap), verticalAlignment = Alignment.CenterVertically) {
                                    if (on && style == SegmentStyle.Answer) Icon(GcIcons.Check, contentDescription = null, modifier = Modifier.size(labelTick).testTag(SEGMENT_TICK_TAG))
                                    word()
                                } else word()
                            },
                        ) }
                    }
                    if (grid && row.size < perRow) Spacer(Modifier.weight((perRow - row.size).toFloat()))
                }
            }
            }
        }
    }
    Column(modifier.fillMaxWidth()) {
        if (question != null) Text(question, style = if (headingLook) dev.opencoach.mobile.ui.theme.ET.smallStrong else Gc.type.subhead, color = if (headingLook) c.ink else c.ink2, modifier = Modifier.padding(bottom = Gc.spacing.s8).semantics { heading() })
        if (trailing == null) segments(Modifier.fillMaxWidth()) else if (ax) {
            segments(Modifier.fillMaxWidth())
            Spacer(Modifier.size(Gc.spacing.s8))
            trailing()
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalAlignment = Alignment.CenterVertically) {
                segments(Modifier.weight(1f))
                trailing()
            }
        }
    }
}

/**
 * Multi-select chips on Material's `FilterChip`: capsule, 44 pt, `edge` border (3:1), the selected chip is an ink fill with a leading ✓
 * (never colour alone). Chips flow onto several lines. [a11yLabel] names the group for a screen reader.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GcFilterChips(options: List<String>, selected: Set<Int>, onToggle: (Int) -> Unit, a11yLabel: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    FlowRow(
        modifier.fillMaxWidth().semantics { contentDescription = a11yLabel },
        horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8),
    ) {
        options.forEachIndexed { i, label ->
            val on = i in selected
            val shape = dev.opencoach.mobile.ui.theme.lineCapsule(MaterialTheme.typography.labelLarge, 0.dp, 44.dp)
            val part = Modifier.heightIn(min = 44.dp).gcFocusRing(shape = shape, ring = if (on) c.surface else null, material = true)
            WithoutMaterialTarget { FilterChip(
                selected = on,
                onClick = { Haptics.selection(); onToggle(i) },
                label = { Text(label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight(if (on) 640 else 440))) },
                modifier = part,
                shape = shape,
                leadingIcon = if (on) { { Icon(GcIcons.Check, contentDescription = null, modifier = Modifier.size(gcIconSize(18.dp))) } } else null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.Transparent, labelColor = c.ink,
                    selectedContainerColor = c.ink, selectedLabelColor = c.surface, selectedLeadingIconColor = c.surface,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true, selected = on, borderColor = c.edge, selectedBorderColor = c.ink, borderWidth = 1.dp, selectedBorderWidth = 1.dp,
                ),
            ) }
        }
    }
}

/** The tag of the checkbox's box in a [GcToggleRow] at an accessibility size (a position test finds it by it). */
internal const val TOGGLE_BOX_TAG = "toggle-box"

/** The drawn box of Material's [Checkbox] (its own size; the touch room around it is 48). */
internal val CHECKBOX_BOX = 20.dp

/** What the toggle looks like: Material's [Switch] (a setting that takes effect now) or [Checkbox] (a yes/no in a form or a diary). */
enum class ToggleKind { Switch, Checkbox }

/**
 * A row that toggles: the whole row is one `toggleable` (role Switch or Checkbox, state On/Off) and is spoken once as "headline. supporting".
 * The Material control inside is only the picture (no second tap target). At least 44 pt; the box aligns with the first line of a long note.
 */
@Composable
fun GcToggleRow(
    headline: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    kind: ToggleKind = ToggleKind.Switch,
    enabled: Boolean = true,
    /**
     * ADR 0033 D93 (Functies): the consequence line of the OFF state. With it, [supporting] is the ON line (ink2) and this one is shown while
     * off in ink (an off row is never dimmer than an on row); the line sits in the height of the longer of the two and crossfades in 150 ms
     * (cut under Reduce Motion), so nothing below moves. Null = the one [supporting] line, as before.
     */
    supportingOff: String? = null,
    /** D93: a third line, ink3 (the `why` of a Functies row); absent when null. */
    reason: String? = null,
) {
    val c = Gc.colors
    val role = if (kind == ToggleKind.Switch) Role.Switch else Role.Checkbox
    val shown = if (supportingOff != null && !checked) supportingOff else supporting
    // D93 (Functies rows, `supportingOff != null`): the name leads (body 17, 600) and the price lines are `sub` 15/21; every other row keeps
    // the regular name and the 13/18 line.
    val functionsRow = supportingOff != null
    val headStyle = if (functionsRow) Gc.type.bodyStrong else MaterialTheme.typography.bodyLarge
    val lineStyle = if (functionsRow) Gc.type.subheadRegular else MaterialTheme.typography.bodySmall
    // Spoken once: "{name}. {consequence}. {reason}" (the switch state is the node's own).
    val spoken = listOfNotNull(headline, shown, reason).filter { it.isNotBlank() }.joinToString(". ")
    val whole = modifier.fillMaxWidth().heightIn(min = 44.dp).gcFocusRing(enabled)
        .toggleable(value = checked, enabled = enabled, role = role, onValueChange = onCheckedChange)
        .clearAndSetSemantics {
            contentDescription = spoken
            this.role = role
            toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
        }.padding(vertical = Gc.spacing.s4)
    // ADR 0031 ruling 5 (D79): at an accessibility text size the switch drops under the text, as a GcListItem's trailing does; beside it the
    // text column is a few characters wide and "binnengekomen" breaks inside the word.
    if (kind == ToggleKind.Switch && Gc.a11y.accessibilitySize) {
        Column(whole) {
            BreakText(headline, style = headStyle, color = if (enabled) c.ink else c.ink3)
            ToggleLines(supporting, supportingOff, reason, checked, lineStyle)
            ToggleSwitch(checked, enabled, Modifier.padding(top = Gc.spacing.s8))
        }
        return
    }
    Row(
        whole,
        verticalAlignment = if (kind == ToggleKind.Checkbox) Alignment.Top else Alignment.CenterVertically,
    ) {
        val checkColors = CheckboxDefaults.colors(checkedColor = c.ink, uncheckedColor = c.edge, checkmarkColor = c.surface, disabledCheckedColor = c.ink3, disabledUncheckedColor = c.hair)
        if (kind == ToggleKind.Checkbox && !Gc.a11y.accessibilitySize) {
            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, colors = checkColors)
        } else if (kind == ToggleKind.Checkbox) {
            // N2 (#323): at an accessibility size the box grows with the words (`gcIconSize`) and is centred on the headline's FIRST line, not above it
            // (the 48 pt touch room of Material's box stood it above the line). The whole row is the target, so the box needs no room of its own.
            val box = gcIconSize(CHECKBOX_BOX)
            Box(Modifier.padding(top = Gc.spacing.s8).atFirstLine(headStyle, box).size(box).testTag(TOGGLE_BOX_TAG), contentAlignment = Alignment.Center) {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 0.dp) {
                    Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, colors = checkColors, modifier = Modifier.scale(box / CHECKBOX_BOX))
                }
            }
        }
        val checkboxGap = if (kind == ToggleKind.Checkbox) (if (Gc.a11y.accessibilitySize) Gc.spacing.s12 else Gc.spacing.s4) else 0.dp
        Column(Modifier.weight(1f).padding(start = checkboxGap, top = if (kind == ToggleKind.Checkbox) Gc.spacing.s8 else 0.dp)) {
            BreakText(headline, style = headStyle, color = if (enabled) c.ink else c.ink3)
            ToggleLines(supporting, supportingOff, reason, checked, lineStyle)
        }
        if (kind == ToggleKind.Switch) ToggleSwitch(checked, enabled, Modifier.padding(start = Gc.spacing.s12))
    }
}

/**
 * The lines under a toggle's headline: the supporting line (with [off] the two-state consequence of D93: ink2 on, ink off, both laid out
 * so the height is the longer one, a 150 ms crossfade, a cut under Reduce Motion) and the reason line (ink3).
 */
@Composable
private fun ToggleLines(on: String?, off: String?, reason: String?, checked: Boolean, style: androidx.compose.ui.text.TextStyle) {
    val c = Gc.colors
    // At an accessibility size the switch stands under the lines: room kept for the longer line would be an empty line above it, so only the line
    // that holds is laid out where no reason line follows (14f, #330). So the row's height may change on a tap there.
    if (on != null && off != null && reason == null && Gc.a11y.accessibilitySize) {
        BreakText(if (checked) on else off, style = style, color = if (checked) c.ink2 else c.ink)
    } else if (on != null && off != null) {
        val spec: androidx.compose.animation.core.AnimationSpec<Float> = if (Gc.motion.reduced) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(150)
        val onAlpha by androidx.compose.animation.core.animateFloatAsState(if (checked) 1f else 0f, spec, label = "toggle-on-line")
        val offAlpha by androidx.compose.animation.core.animateFloatAsState(if (checked) 0f else 1f, spec, label = "toggle-off-line")
        Box {
            // The line that is not the target is laid out (the height stays the longer one) but carries no semantics: VoiceOver reads one.
            BreakText(on, style = style, color = c.ink2, modifier = Modifier.graphicsLayer { alpha = onAlpha }.then(if (checked) Modifier else Modifier.clearAndSetSemantics { }))
            BreakText(off, style = style, color = c.ink, modifier = Modifier.graphicsLayer { alpha = offAlpha }.then(if (!checked) Modifier else Modifier.clearAndSetSemantics { }))
        }
    } else if (on != null) {
        BreakText(on, style = style, color = c.ink2)
    }
    if (reason != null) BreakText(reason, style = style, color = c.ink3)
}

/** The switch of a [GcToggleRow]: only the picture (the row is the one tap target). */
@Composable
private fun ToggleSwitch(checked: Boolean, enabled: Boolean, modifier: Modifier) {
    val c = Gc.colors
    Switch(
        checked = checked, onCheckedChange = null, enabled = enabled, modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedTrackColor = c.ink, checkedThumbColor = c.surface, checkedBorderColor = c.ink,
            uncheckedTrackColor = c.surface2, uncheckedThumbColor = c.ink3, uncheckedBorderColor = c.edge,
            disabledCheckedTrackColor = c.surface2, disabledCheckedThumbColor = c.ink3, disabledCheckedBorderColor = c.edge,
            disabledUncheckedTrackColor = c.surface2, disabledUncheckedThumbColor = c.ink3, disabledUncheckedBorderColor = c.hair,
        ),
    )
}

/**
 * A labelled stepper: [label], the value between a − and a + button (outlined, 44 pt). A null callback is the bound: that button keeps
 * its space but is invisible and unfocusable, so the value never jumps (v4: disabled = hidden). The buttons name the field with the
 * ADR 0024 §6 words `stepper.decrease` / `stepper.increase` ("Minuten verlagen"), because a bare "−" says nothing.
 *
 * The value is read ONCE (step-A review): the label node is spoken as "label, value" ([spokenValue] when the value needs a unit,
 * "19:30" → "19 uur 30") and is the polite live region that announces a change; the drawn value is hidden from the tree.
 */
@Composable
fun GcStepper(
    label: String,
    value: String,
    onDecrement: (() -> Unit)?,
    onIncrement: (() -> Unit)?,
    modifier: Modifier = Modifier,
    spokenValue: String = value,
) {
    val c = Gc.colors
    val words = LocalLang.current.redesign
    // #89: one adjustable control. Its bounds are known only as "a callback is null": 0 at the lower end, 2 at the upper, else 1 (no fixed range).
    val current = if (onDecrement == null) 0f else if (onIncrement == null) 2f else 1f
    val box = modifier.fillMaxWidth().heightIn(min = Gc.spacing.row)
        .stepper(label, spokenValue, current, 0f..2f, 1f, onStep = { dir -> if (dir < 0) onDecrement?.let { Haptics.selection(); it() } else onIncrement?.let { Haptics.selection(); it() } })
    val labelText: @Composable (Modifier) -> Unit = { m -> Text(label, style = MaterialTheme.typography.bodyLarge, color = c.ink, modifier = m) }
    val controls: @Composable () -> Unit = {
        StepButton(GcIcons.Minus, words.w("stepper.decrease", "label" to label), onDecrement)
        Text(
            value, style = Gc.type.num, color = c.ink, textAlign = TextAlign.Center,
            modifier = Modifier.defaultMinSize(minWidth = 56.dp).padding(horizontal = if (Gc.a11y.accessibilitySize) Gc.spacing.s8 else Gc.spacing.s4).clearAndSetSemantics { },
        )
        StepButton(GcIcons.Plus, words.w("stepper.increase", "label" to label), onIncrement)
    }
    // At an accessibility size the label has the whole line and the controls stand under it, on the leading edge (#330 14d; beside three buttons "Van"
    // had one letter left at 320 pt).
    if (Gc.a11y.accessibilitySize) Column(box) {
        labelText(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { controls() }
    } else Row(box, verticalAlignment = Alignment.CenterVertically) {
        labelText(Modifier.weight(1f))
        controls()
    }
}

/**
 * The line of a labelled stepper: label, then the controls (− value +) beside it; at an accessibility size the label has the whole line and the
 * controls stand under it, on the leading edge (#330 14d; [GcStepper]'s layout, for the Coach, Strength and Servings steppers: #89 review).
 * [signInset]: how far the drawn sign of a bare (unbordered) button stands inside its box; the controls move that much out at an
 * accessibility size, so the − starts where the label does.
 */
@Composable
internal fun StepperLine(modifier: Modifier, label: @Composable (Modifier) -> Unit, signInset: androidx.compose.ui.unit.Dp = 0.dp, controls: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    if (Gc.a11y.accessibilitySize) Column(modifier) {
        label(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().offset(x = -signInset), verticalAlignment = Alignment.CenterVertically) { controls() }
    } else Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        label(Modifier.weight(1f))
        controls()
    }
}

/**
 * #89: a stepper is ONE adjustable control for VoiceOver: name = [label], value = [value] (with its unit), swipe up or down = one step
 * ([onStep] gets +1 or -1), and its children (the − and + buttons, the drawn value) leave the spoken tree while they stay tap targets.
 * [current] in [range] and [step] give iOS its adjustment ([ProgressBarRangeInfo] `steps` = range / step, at least 1); `setProgress` reads only
 * the DIRECTION of the target (above the current value = up, below = down) and never stores it. The two custom actions stay for Switch Control
 * and Voice Control. At a limit [onStep] does nothing (the caller's callback is null there). [enabled] false (a save runs) is `disabled()`.
 */
@Composable
fun Modifier.stepper(
    label: String,
    value: String,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onStep: (Int) -> Unit,
    enabled: Boolean = true,
    /** A double tap (VoiceOver's activate) does this, e.g. puts the cursor in the stepper's own field; null = no click action. */
    onActivate: (() -> Unit)? = null,
    /** What VoiceOver says for that double tap ("Aantal typen"): without a label it reads a bare "activate". */
    activateLabel: String? = null,
): Modifier {
    val words = LocalLang.current.redesign
    val decrease = words.w("stepper.decrease", "label" to label)
    val increase = words.w("stepper.increase", "label" to label)
    val steps = ((range.endInclusive - range.start) / step).roundToInt().coerceAtLeast(1)
    val body: androidx.compose.ui.semantics.SemanticsPropertyReceiver.() -> Unit = {
        contentDescription = label
        stateDescription = value
        // The range info says the clamped value; the direction is read against that same value (a typed 150 in a 0.5..100 range is 100).
        val now = current.coerceIn(range)
        progressBarRangeInfo = ProgressBarRangeInfo(now, range, steps)
        setProgress { target ->
            if (enabled && target > now) onStep(1) else if (enabled && target < now) onStep(-1)
            true
        }
        if (onActivate != null) onClick(activateLabel) { if (enabled) onActivate(); true }
        customActions = listOf(
            CustomAccessibilityAction(decrease) { if (enabled) onStep(-1); true },
            CustomAccessibilityAction(increase) { if (enabled) onStep(1); true },
        )
        if (!enabled) disabled()
    }
    return clearAndSetSemantics(body)
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: (() -> Unit)?) {
    if (onClick == null) {
        Spacer(Modifier.size(44.dp))
    } else {
        val part = Modifier.size(44.dp).semantics { contentDescription = description }.gcFocusRing(shape = CircleShape, material = true)
        WithoutMaterialTarget {
            OutlinedIconButton(
                onClick = { Haptics.selection(); onClick() }, modifier = part, shape = CircleShape,
                colors = IconButtonDefaults.outlinedIconButtonColors(contentColor = Gc.colors.ink),
            ) { Icon(icon, contentDescription = null, modifier = Modifier.size(gcIconSize(18.dp))) }
        }
    }
}

/**
 * "‹  vandaag · di 1 dec  ›": steps a day (or any ordered page) back and forward. A null callback is the end: the button is hidden and
 * keeps its 44 pt of space, so the label never shifts. The label is a polite live region (the new day is announced); [previousLabel]
 * and [nextLabel] name the buttons for a screen reader.
 */
@Composable
fun GcDayPager(
    label: String,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    previousLabel: String,
    nextLabel: String,
    modifier: Modifier = Modifier,
) {
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        PagerButton(GcIcons.ChevronLeft, previousLabel, onPrevious)
        // What is drawn has no-break spaces at an accessibility size; what a screen reader and a test find is the plain label.
        val shown = if (ax) TextFit.dayLabel(label) else label
        Text(
            shown, style = Gc.type.subhead, color = c.ink, textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).spokenAs(label, shown).semantics { liveRegion = LiveRegionMode.Polite },
        )
        PagerButton(GcIcons.ChevronRight, nextLabel, onNext)
    }
}

@Composable
private fun PagerButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: (() -> Unit)?) {
    if (onClick == null) {
        Box(Modifier.size(44.dp))
    } else {
        val part = Modifier.size(44.dp).semantics { contentDescription = description }.gcFocusRing(shape = CircleShape, material = true)
        WithoutMaterialTarget {
            IconButton(onClick = onClick, modifier = part) {
                Icon(icon, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.size(gcIconSize(22.dp)))
            }
        }
    }
}
