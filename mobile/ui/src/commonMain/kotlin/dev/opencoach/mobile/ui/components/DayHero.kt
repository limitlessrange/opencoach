package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp

/** How far the phone hero reaches into the gutter on each side (v5 §4). */
private val HeroBleed = 8.dp

/**
 * The Today hero panel (v5 §4): a flat [fill] (the day colour), radius 24. Phone: bleeds 8 pt into the gutter on each side and pads
 * 6 / 14 / 16 (top / sides / bottom). [wide]: radius 26, padding 22 / 32 / 32, no bleed. [tight] = the fold's first trim step (§7): top 4, bottom 8 (§7 names 4 / 12; 4 more pt were needed in goal order, measured).
 * [lineLast]: the hero's last row is its own 44 pt reason-line target (S31), which brings its own air, so the bottom padding shrinks
 * (phone 16 to 2, tight 8 to 0, wide 32 to 22). No gradient, no glow: one fill.
 */
fun Modifier.dayHero(fill: Color, wide: Boolean, tight: Boolean = false, lineLast: Boolean = false): Modifier =
    if (wide) {
        this.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(fill)
            .padding(start = 32.dp, end = 32.dp, top = 22.dp, bottom = if (lineLast) 22.dp else 32.dp)
    } else {
        this
            .layout { measurable, constraints ->
                val bleed = HeroBleed.roundToPx()
                val wider = constraints.copy(
                    minWidth = (constraints.minWidth + 2 * bleed).coerceAtMost(Int.MAX_VALUE),
                    maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + 2 * bleed else constraints.maxWidth,
                )
                val placeable = measurable.measure(wider)
                layout((placeable.width - 2 * bleed).coerceAtLeast(0), placeable.height) { placeable.place(-bleed, 0) }
            }
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(fill)
            .padding(start = 14.dp, end = 14.dp, top = if (tight) 4.dp else 6.dp, bottom = if (lineLast) (if (tight) 0.dp else 2.dp) else if (tight) 8.dp else 16.dp)
    }
