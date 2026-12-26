package dev.opencoach.mobile.ui.screens.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.Feel
import dev.opencoach.mobile.i18n.coachNote
import dev.opencoach.mobile.i18n.notify
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.NoteAnswer
import dev.opencoach.mobile.text.NoteEyebrow
import dev.opencoach.mobile.text.NotifyText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.screens.workouts.FeelChoices
import dev.opencoach.mobile.ui.theme.Gc
import kotlinx.coroutines.delay

/**
 * ADR 0027 §6 + V5-2 §13.1 row 5: the coach's note on Vandaag, only while it is READY, in the order's fifth place (after Even checken, no
 * longer above the verdict). A `surface` card: the eyebrow "Van je coach · 06:40" (`note.title` plus the local time of [writtenAt]; the title
 * alone without a time), the text in the body style at full width (no truncation) and a quiet text button `note.reply` ([onReply]: the Coach
 * tab with its composer focused). VoiceOver reads one element "{eyebrow}: {text}" with the reply as its action; the visible button is a
 * touch target only.
 *
 * N8: a note that asks how a workout went has [answer] (null = it asks nothing) and gets the two answers under its text ([onFeel]). They are
 * elements of their own, so the spoken note is then the text only and no longer the whole card.
 */
@Composable
internal fun CoachNoteCard(
    text: String, writtenAt: String?, onReply: () -> Unit, modifier: Modifier = Modifier,
    answer: NoteAnswer? = null, onFeel: (Feel) -> Unit = {}, onChange: () -> Unit = {},
) {
    val words = LocalLang.current.coachNote
    val title = NoteEyebrow.text(words["note.title"], writtenAt)
    val reply = words["note.reply"]
    val c = Gc.colors
    val asks = answer != null && !answer.closed
    val spoken = Modifier.testTag(TodayTags.NOTE).spokenOnce("$title: $text") { onClick(label = reply) { onReply(); true } }
    Panel(if (asks) modifier else modifier.then(spoken), padding = false) {
        Column(if (asks) spoken else Modifier) {
            Text(title, style = Gc.type.footnoteStrong, color = c.ink2, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).testTag(TodayTags.NOTE_EYEBROW))
            Text(text, style = Gc.type.body, color = c.ink, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp))
        }
        if (answer != null && asks) NoteFeel(answer, onFeel, onChange)
        // flush = true: the label starts at the text column's edge (16 pt), the press shape reaches into the card's padding.
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp).clearAndSetSemantics { }) {
            // As the web: "Reageer ›" at every width; the spoken name (the card's onClick label above) stays "Reageer".
            GcButton("$reply ›", onReply, Modifier.testTag(TodayTags.NOTE_REPLY), kind = ActionKind.Plain, flush = true)
        }
    }
}

/** How long the control that just took another's place takes no tap (N8.2; the web's `SWAP_REST_MS`). */
internal const val SWAP_REST_MS = 400L

/** N8: the two answers, or the line that says the tap was saved, at least as high as the buttons were, with "Wijzig" for a slip ([onChange]). */
@Composable
private fun NoteFeel(answer: NoteAnswer, onFeel: (Feel) -> Unit, onChange: () -> Unit) {
    val lang = LocalLang.current
    val density = LocalDensity.current
    var buttons by remember { mutableStateOf(44.dp) }
    val saved = answer.saved
    // "Wijzig" comes where an answer was, and the other way round: the second tap of a double tap must not land on the new one.
    var settled by remember { mutableStateOf(true) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(saved == null) {
        if (!first) {
            settled = false
            delay(SWAP_REST_MS)
            settled = true
        }
        first = false
    }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
        if (saved == null) {
            FeelChoices(answer.saving, { if (settled) onFeel(it) },Modifier.onSizeChanged { buttons = with(density) { it.height.toDp() } })
        } else {
            val line: @Composable (Modifier) -> Unit = { m ->
                Text(
                    lang.notify.w("feel.saved", "feel" to NotifyText.feelWord(saved, lang)), style = Gc.type.subhead, color = Gc.colors.ink2,
                    modifier = m.testTag(TodayTags.NOTE_SAVED).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            val change = lang.v4.change
            val reopen = { if (settled) onChange() }
            if (Gc.a11y.accessibilitySize) {
                Column(Modifier.heightIn(min = buttons)) {
                    line(Modifier)
                    GcButton(change, reopen, Modifier.testTag(TodayTags.NOTE_CHANGE), flush = true)
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = buttons), verticalAlignment = Alignment.CenterVertically) {
                    line(Modifier.weight(1f))
                    // 8 pt into the card's inset, where the check-in's "Wijzig" ends too.
                    GcButton(change, reopen, Modifier.padding(start = 4.dp).offset(x = 8.dp).testTag(TodayTags.NOTE_CHANGE), flush = false)
                }
            }
        }
        if (answer.failed) {
            Text(
                lang.plan["action.notSaved"], style = Gc.type.subhead, color = Gc.colors.ink,
                modifier = Modifier.testTag(TodayTags.NOTE_NOT_SAVED).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
