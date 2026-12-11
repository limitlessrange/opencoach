package dev.garmincoach.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.ui.theme.Gc
import kotlin.math.min

/**
 * FrequencyStrip (§7, Dagboek "Hoe vaak"): one square per day across the full width, oldest left, today right;
 * ink = logged that day, `band` = not. The squares shrink with the width (never below 4 pt), gaps stay 2 pt.
 */
@Composable
fun FrequencyStrip(days: List<Boolean>, a11y: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Canvas(modifier.fillMaxWidth().height(10.dp).semantics { contentDescription = a11y }) {
        if (days.isEmpty()) return@Canvas
        val gap = 2.dp.toPx()
        val side = min(10.dp.toPx(), ((size.width - gap * (days.size - 1)) / days.size).coerceAtLeast(4.dp.toPx()))
        val step = (size.width - side) / (days.size - 1).coerceAtLeast(1)
        val top = (size.height - side) / 2
        days.forEachIndexed { i, on -> drawRect(if (on) c.ink else c.surface2, Offset(i * step, top), Size(side, side)) }
    }
}
