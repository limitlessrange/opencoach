package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.inShape

/** Test tag of the toggle of ISO weekday [iso] (1 = Monday) in a [GcDayToggles]. */
fun dayToggleTag(iso: Int): String = "day-toggle-$iso"

/**
 * Seven independent day toggles (design D80 section 2): an equal-width grid, never a flowing row (a ✓ that widens one chip must not move the
 * next day under the thumb). Four cells then three on a phone (cells keep one width, the last row is left-aligned), one row of seven from a
 * field width of [wideFrom]; at an accessibility size seven checkbox rows with the long names (as "Maaltijden in je plan"). Selected = D72's
 * answer look (a knob one step lighter than its track, a 1 pt `edge` ring, an ink ✓ and weight 640), never an ink fill. Each cell is a
 * checkbox spoken with the long weekday ([spoken]) and its state. [cells] and [spoken] hold ISO weekdays 1..7 at index 0..6.
 */
@Composable
fun GcDayToggles(
    cells: List<String>,
    spoken: List<String>,
    selected: Set<Int>,
    onToggle: (Int) -> Unit,
    modifier: Modifier = Modifier,
    wideFrom: androidx.compose.ui.unit.Dp = 600.dp,
) {
    val c = Gc.colors
    if (Gc.a11y.accessibilitySize) {
        BoxWithConstraints(modifier.fillMaxWidth()) {
        // The seven names in one size, that of the longest.
        val name = fittedTogether(spoken, Gc.type.body, maxWidth - Gc.spacing.panel * 2 - rowTickRoom())
        Column(Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface)) {
            (1..7).forEach { iso ->
                if (iso > 1) Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                val on = iso in selected
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).testTag(dayToggleTag(iso))
                        .gcFocusRing(shape = Gc.shapes.panel)
                        .toggleable(value = on, role = Role.Checkbox) { Haptics.selection(); onToggle(iso) }
                        .clearAndSetSemantics { contentDescription = spoken[iso - 1]; role = Role.Checkbox; toggleableState = if (on) ToggleableState.On else ToggleableState.Off }
                        .padding(horizontal = Gc.spacing.panel),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(spoken[iso - 1], style = name, color = c.ink, modifier = Modifier.weight(1f).padding(end = ROW_TICK_GAP))
                    RowTick(on)
                }
            }
        }
        }
        return
    }
    val sel = switchSelection(c)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val perRow = if (maxWidth >= wideFrom) 7 else 4
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..7).chunked(perRow).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { iso ->
                        val on = iso in selected
                        Box(
                            Modifier.weight(1f).heightIn(min = 44.dp).testTag(dayToggleTag(iso))
                                .clip(KnobShape)
                                .background(if (on) sel.fill else sel.track)
                                .border(BorderStroke(1.dp, if (on) c.edge else c.hair), KnobShape)
                                .gcFocusRing(shape = KnobShape)
                                .toggleable(value = on, role = Role.Checkbox) { Haptics.selection(); onToggle(iso) }
                                .clearAndSetSemantics { contentDescription = spoken[iso - 1]; role = Role.Checkbox; toggleableState = if (on) ToggleableState.On else ToggleableState.Off },
                            contentAlignment = Alignment.Center,
                        ) {
                            TickedWord(cells[iso - 1], on, Gc.type.subhead.copy(fontWeight = FontWeight(if (on) 640 else 440)).inShape(), if (on) c.ink else c.ink2)
                        }
                    }
                    // A short last row keeps the cell width of the full ones (no stretch, nothing moves).
                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
