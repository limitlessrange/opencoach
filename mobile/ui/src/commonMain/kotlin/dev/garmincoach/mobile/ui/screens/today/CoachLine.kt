package dev.garmincoach.mobile.ui.screens.today

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.icons.GcIcons
import dev.garmincoach.mobile.ui.theme.Gc

/**
 * ADR 0024 §4.2 item 5: the coach's door on Vandaag, directly under the prompt slot: one row "Vraag je coach"
 * (`chat.placeholderShort`) drawn as a quiet field, the chat composer's own box (1 pt edge on `surface`), never a button capsule
 * (D6: one ink action). A tap asks for the Coach tab with its composer focused (`coach:focus`). It sits below the prompt, so the
 * fold does not move.
 */
@Composable
internal fun CoachLine(onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val c = Gc.colors
    val label = lang.plan["chat.placeholderShort"]
    // V5-2 §13.1 row 4: the LAST ROW of the Even checken card (a hairline above it comes from the card), coach glyph, then the words.
    Row(
        modifier.fillMaxWidth().testTag(TodayTags.COACH_LINE).heightIn(min = 44.dp)
            .gcClickable { onOpen("coach:focus") }
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(GcIcons.Coach, contentDescription = null, tint = c.ink2, modifier = Modifier.size(20.dp))
        Text(label, style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(start = 10.dp).weight(1f))
        Icon(GcIcons.ChevronRight, contentDescription = null, tint = c.ink3, modifier = Modifier.size(16.dp))
    }
}
