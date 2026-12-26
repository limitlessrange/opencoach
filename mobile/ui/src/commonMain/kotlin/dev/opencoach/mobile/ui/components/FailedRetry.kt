package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import dev.opencoach.mobile.ui.theme.Gc

/**
 * The one line under a failed save: "Niet opgeslagen · Opnieuw" (#323, code review 4). At the usual size the words and the verb stand on one line with
 * the dot between them. At an accessibility size the words take the whole line, wrapped, and the verb stands under them at the left edge with no dot:
 * beside each other the words took their room first and left the verb almost none, and it is the only way to try again. [retry] draws the verb; its
 * `flush` is true when it stands under the words (a [dev.opencoach.mobile.ui.screens.strength.TextAction] starts at the edge then). [polite] keeps the
 * announcement of the words; a place that was silent before passes false. At the usual size the text is [failed] and the dot, as it always was.
 */
@Composable
internal fun FailedRetry(
    failed: String, modifier: Modifier = Modifier, style: TextStyle = Gc.type.footnote, polite: Boolean = true, retry: @Composable (flush: Boolean) -> Unit,
) {
    val color = Gc.colors.ink
    val announce = if (polite) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
    if (Gc.a11y.accessibilitySize) Column(modifier) {
        Text(failed, style = style, color = color, modifier = announce)
        retry(true)
    } else Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("$failed · ", style = style, color = color, modifier = announce)
        retry(false)
    }
}
