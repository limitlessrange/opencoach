package dev.garmincoach.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.ui.theme.Gc

/** Where [GcBarRow] puts the title: centred in the row when it fits between the items, else on its own line under the row. */
enum class BarTitlePlace { IN_ROW, UNDER }

/**
 * The one measurement rule of a bar's title (retro 032 addendum: at large text the cancel label, the title and the action were drawn on
 * top of each other). [leading] and [trailing] keep their own width and are never truncated. When the title at its natural width does not
 * fit centred between them (with a gap of [Gc.spacing] s8 on each side), it moves to its own full-width line directly under the row (it
 * wraps, never ellipsised, same style); when it fits the layout is the plain centred bar. When even the two items do not fit side by side
 * (both labels long at the largest size) the trailing item takes its own end-aligned row under the leading one, the title under both.
 */
@Composable
fun GcBarRow(
    title: String,
    modifier: Modifier = Modifier,
    minHeight: Dp = 52.dp,
    titleStyle: TextStyle = Gc.type.takeaway,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val color = Gc.colors.ink
    val gap = Gc.spacing.s8
    val below = Gc.spacing.s8
    // Stacked items: space between the two opposite actions (their tap areas never touch) and before the title (design review S1).
    val stackGap = Gc.spacing.s8
    val stackTitleGap = Gc.spacing.s12
    Layout(
        // Reading order leading, title (the heading), trailing, as in the old bars and the web's DOM (the placement below keeps it).
        // The layout finds each part by its layoutId, so this order does not move anything.
        content = {
            Box(Modifier.layoutId(LEAD)) { leading?.invoke() }
            Text(title, style = titleStyle, color = color, modifier = Modifier.layoutId(TITLE).semantics { heading() })
            Box(Modifier.layoutId(TRAIL)) { trailing?.invoke() }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val loose = Constraints(maxWidth = width)
        val lead = measurables.first { it.layoutId == LEAD }.measure(loose)
        val trail = measurables.first { it.layoutId == TRAIL }.measure(loose)
        val titleM = measurables.first { it.layoutId == TITLE }
        val gapPx = gap.roundToPx()
        // Both items together wider than the bar (a long label and a long action at the largest size): the action takes its own row under the label.
        val stacked = BarTitle.sidesStack(lead.width, trail.width, gapPx, width)
        val side = maxOf(lead.width, trail.width)
        val room = (width - 2 * (side + if (side > 0) gapPx else 0)).coerceAtLeast(0)
        val place = if (stacked) BarTitlePlace.UNDER else BarTitle.place(titleM.maxIntrinsicWidth(Constraints.Infinity), room)
        val rowHeight = maxOf(minHeight.roundToPx(), lead.height, if (stacked) 0 else trail.height)
        val titleP = titleM.measure(Constraints(maxWidth = if (place == BarTitlePlace.IN_ROW) room else width))
        val trailTop = rowHeight + stackGap.roundToPx()
        val itemsHeight = if (stacked) trailTop + trail.height + stackTitleGap.roundToPx() else rowHeight
        val height = if (place == BarTitlePlace.IN_ROW) rowHeight else itemsHeight + titleP.height + below.roundToPx()
        layout(width, height) {
            // The same rounding as Alignment.Center / CenterStart / CenterEnd in a Box, so the plain bar is pixel-identical to the old Box bar.
            val at = { p: Placeable, a: Alignment, h: Int -> a.align(IntSize(p.width, p.height), IntSize(width, h), layoutDirection) }
            // Placement order is the semantics order (what VoiceOver reads): leading, title, trailing.
            lead.placeRelative(at(lead, Alignment.CenterStart, rowHeight))
            if (place == BarTitlePlace.IN_ROW) titleP.placeRelative(at(titleP, Alignment.Center, rowHeight)) else titleP.placeRelative(0, itemsHeight)
            if (stacked) trail.placeRelative(width - trail.width, trailTop) else trail.placeRelative(at(trail, Alignment.CenterEnd, rowHeight))
        }
    }
}

/** The decision of [GcBarRow], a pure function: the title stays in the row only when its natural width is at most the [room] between the items. */
object BarTitle {
    fun place(naturalWidth: Int, room: Int): BarTitlePlace = if (naturalWidth <= room) BarTitlePlace.IN_ROW else BarTitlePlace.UNDER

    /** The leading item and the trailing item share a row only when both fit in [width] with [gap] between them; both present, else never. */
    fun sidesStack(leadWidth: Int, trailWidth: Int, gap: Int, width: Int): Boolean = leadWidth > 0 && trailWidth > 0 && leadWidth + gap + trailWidth > width
}

private const val LEAD = "bar-lead"
private const val TRAIL = "bar-trail"
private const val TITLE = "bar-title"
