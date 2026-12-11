package dev.garmincoach.mobile.ui.screens.today

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.i18n.coachNote
import dev.garmincoach.mobile.text.NoteEyebrow
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.Panel
import dev.garmincoach.mobile.ui.theme.Gc

/**
 * ADR 0027 §6 + V5-2 §13.1 row 5: the coach's note on Vandaag, only while it is READY, in the order's fifth place (after Even checken, no
 * longer above the verdict). A `surface` card: the eyebrow "Van je coach · 06:40" (`note.title` plus the local time of [writtenAt]; the title
 * alone without a time), the text in the body style at full width (no truncation) and a quiet text button `note.reply` ([onReply]: the Coach
 * tab with its composer focused). VoiceOver reads one element "{eyebrow}: {text}" with the reply as its action; the visible button is a
 * touch target only.
 */
@Composable
internal fun CoachNoteCard(text: String, writtenAt: String?, onReply: () -> Unit, modifier: Modifier = Modifier) {
    val words = LocalLang.current.coachNote
    val title = NoteEyebrow.text(words["note.title"], writtenAt)
    val reply = words["note.reply"]
    val c = Gc.colors
    Panel(
        modifier.testTag(TodayTags.NOTE).semantics(mergeDescendants = true) {
            contentDescription = "$title: $text"
            onClick(label = reply) { onReply(); true }
        },
        padding = false,
    ) {
        Text(title, style = Gc.type.footnoteStrong, color = c.ink2, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).testTag(TodayTags.NOTE_EYEBROW))
        Text(text, style = Gc.type.body, color = c.ink, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp))
        // flush = true: the label starts at the text column's edge (16 pt), the press shape reaches into the card's padding.
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp).clearAndSetSemantics { }) {
            // As the web: "Reageer ›" at every width; the spoken name (the card's onClick label above) stays "Reageer".
            GcButton("$reply ›", onReply, Modifier.testTag(TodayTags.NOTE_REPLY), kind = ActionKind.Plain, flush = true)
        }
    }
}
