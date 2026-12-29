package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of the empty pages' band, its lede and its empty frame (the frame's caption is the text). */
const val DOMAIN_BAND_TAG = "domain.band"
const val DOMAIN_BAND_LEDE_TAG = "domain.band.lede"
const val EMPTY_FRAME_TAG = "domain.emptyFrame"

/**
 * V5-2 §15.6 (web `DomainBand`): the header band of an empty Eten or Gewicht page, on the domain's `<m>-tint`: an optional [eyebrow] (the
 * domain's drawn shape and word in its hue, only where the page has no title of its own), the [lede] that says what is missing, and the
 * band's [content] (a link, or the add Primary with its outline neighbour). No illustration, no tinted box inside the band.
 */
@Composable
fun DomainBand(domain: TileDomain, eyebrow: String?, lede: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit = {}) {
    val c = Gc.colors
    Column(
        modifier.fillMaxWidth().clip(Gc.shapes.panel).background(domain.tint(c)).padding(horizontal = Gc.spacing.panel, vertical = Gc.spacing.s16)
            .testTag(DOMAIN_BAND_TAG),
        verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8),
    ) {
        if (eyebrow != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TileMark(domain, domain.color(c), Modifier.padding(end = 6.dp))
                Text(eyebrow, style = Gc.type.subhead.copy(fontWeight = FontWeight(700)), color = domain.color(c))
            }
        }
        Text(lede, style = Gc.type.title3, color = c.ink, modifier = Modifier.semantics { heading() }.testTag(DOMAIN_BAND_LEDE_TAG))
        // #220: a verb on a domain's tint is `ink`.
        CompositionLocalProvider(LocalVerbColor provides c.ink) { content() }
    }
}

/**
 * The page's first card as an empty frame (web `EmptyFrame`): a chart's axes and dashed middle line, or the meter's empty track, with ONE
 * "Nog geen ..." caption. The drawing is hidden from assistive tech; the caption is the text.
 */
@Composable
fun EmptyFrame(bar: Boolean, caption: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Column(modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(Gc.spacing.panel).testTag(EMPTY_FRAME_TAG)) {
        val axis = c.edge
        val faint = c.hair
        if (bar) {
            Canvas(Modifier.fillMaxWidth().height(8.dp).clearAndSetSemantics { }) { drawRoundRect(c.surface2, Offset.Zero, size, CornerRadius(size.height / 2)) }
        } else {
            Canvas(Modifier.fillMaxWidth().height(96.dp).clearAndSetSemantics { }) {
                val left = 28.dp.toPx()
                val top = 6.dp.toPx()
                val bottom = size.height - 16.dp.toPx()
                drawLine(axis, Offset(left, top), Offset(left, bottom), 1.dp.toPx())
                drawLine(axis, Offset(left, bottom), Offset(size.width, bottom), 1.dp.toPx())
                drawLine(faint, Offset(left, (top + bottom) / 2), Offset(size.width, (top + bottom) / 2), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
            }
        }
        Text(caption, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8))
    }
}
