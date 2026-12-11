package dev.garmincoach.mobile.ui.screens.energy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.ui.components.switchSelection
import dev.garmincoach.mobile.ui.theme.ET
import dev.garmincoach.mobile.ui.theme.Gc

/**
 * The D72 answer look on the Energie screens (design review E11b M2): the chosen answer is a `surface` knob with a 2.5 pt ink ring, weight 680 and
 * a check; an answer not chosen has an `edge` ring and weight 400. Never an ink fill, and no `hair` outline on a control (1.3 : 1 is not a boundary).
 */
@Composable
internal fun Modifier.answerLook(on: Boolean, shape: Shape): Modifier {
    val c = Gc.colors
    val fill = if (on) switchSelection(c).fill else c.surface
    return clip(shape).background(fill).border(if (on) 2.5.dp else 1.dp, if (on) c.ink else c.edge, shape)
}

/** The label of an answer: 680 when chosen, 400 when not. */
@Composable
internal fun answerText(on: Boolean, small: Boolean = false): TextStyle =
    (if (small) ET.small else ET.text).copy(fontWeight = FontWeight(if (on) 680 else 400))

internal val CHIP_SHAPE = RoundedCornerShape(28.dp)

internal const val CHECK_PATH = "M5 12.5l4.5 4.5L19 7"
