package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc

/** Loading: static band blocks in the final layout (no shimmer), announced as "Laden". */
@Composable
fun SkeletonPanels(label: String, heights: List<Int> = listOf(260, 300, 220)) {
    Column(Modifier.fillMaxWidth().semantics { contentDescription = label }, verticalArrangement = Arrangement.spacedBy(Gc.spacing.section)) {
        heights.forEach { h -> Box(Modifier.fillMaxWidth().height(h.dp).background(Gc.colors.surface2, Gc.shapes.panel)) }
    }
}

/** Error: title, cause in plain words, ink "Probeer opnieuw" + ghost "Serveradres aanpassen". */
@Composable
fun ErrorState(title: String, cause: String, retry: String, onRetry: () -> Unit, secondary: String?, onSecondary: (() -> Unit)?) {
    Panel {
        Text(title, style = Gc.type.title3, color = Gc.colors.ink)
        Text(cause, style = Gc.type.body, color = Gc.colors.ink2, modifier = Modifier.padding(top = Gc.spacing.s8, bottom = Gc.spacing.s16))
        GcButton(retry, onRetry, kind = ActionKind.Primary, fill = true)
        if (secondary != null && onSecondary != null) GcButton(secondary, onSecondary, Modifier.padding(top = Gc.spacing.s8), kind = ActionKind.Secondary, fill = true)
    }
}

/** Empty: a title and one explaining sentence, no illustration. */
@Composable
fun EmptyState(title: String, sentence: String) {
    Panel {
        Text(title, style = Gc.type.takeaway, color = Gc.colors.ink)
        Text(sentence, style = Gc.type.body, color = Gc.colors.ink2, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Warming up: no band, no band word; a 28-step progress with its sentence. */
@Composable
fun WarmingUp(sentence: String, count: String, have: Int, of: Int) {
    val c = Gc.colors
    Column(Modifier.fillMaxWidth()) {
        Text(sentence, style = Gc.type.subheadRegular, color = c.ink2)
        Canvas(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(6.dp)) {
            val gap = 2.dp.toPx()
            val w = (size.width - gap * (of - 1)) / of
            repeat(of) { i -> drawRect(if (i < have) c.ink else c.surface2, androidx.compose.ui.geometry.Offset(i * (w + gap), 0f), androidx.compose.ui.geometry.Size(w, size.height)) }
        }
        Text(count, style = Gc.type.footnote, color = c.ink2)
    }
}

/** A line with a 3 pt ink rule at its start (the error-line look, not a tinted box). [strong] = weight 640, for a line that must not be missed. */
@Composable
internal fun RuledText(text: String, modifier: Modifier = Modifier, strong: Boolean = false, hidden: Boolean = false) {
    val c = Gc.colors
    Row(modifier.height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(c.ink))
        // [hidden]: laid out (it reserves the height) but not announced: the text node itself carries no semantics.
        Text(text, style = if (strong) ET.textStrong else ET.text, color = c.ink, modifier = Modifier.padding(start = Gc.spacing.s12).then(if (hidden) Modifier.clearAndSetSemantics { } else Modifier))
    }
}

/** Stale / offline: an ink left-rule banner on top. */
@Composable
fun StaleBanner(text: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).height(IntrinsicSize.Min).background(Gc.colors.surface, Gc.shapes.control)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(Gc.colors.ink))
        Text(text, style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.padding(Gc.spacing.s12))
    }
}
