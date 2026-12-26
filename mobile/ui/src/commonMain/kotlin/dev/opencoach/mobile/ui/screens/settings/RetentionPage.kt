package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ChatsPreview
import dev.opencoach.mobile.api.HistoryPreview
import dev.opencoach.mobile.api.Retention
import dev.opencoach.mobile.api.RetentionPreview
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.retention
import dev.opencoach.mobile.i18n.routes
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.RetentionNote
import dev.opencoach.mobile.state.RetentionPending
import dev.opencoach.mobile.state.RetentionStore
import dev.opencoach.mobile.state.RoutesStore
import dev.opencoach.mobile.text.AccountError
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.AccountText
import dev.opencoach.mobile.text.RetentionGroup
import dev.opencoach.mobile.text.RetentionText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.LocalListDivider
import dev.opencoach.mobile.ui.components.LocalListInset
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.components.ROW_TICK
import dev.opencoach.mobile.ui.components.ROW_TICK_GAP
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.theme.Gc

// ADR 0049 section 2.6 (#46): Instellingen > Gegevens > "Hoe lang bewaren". Two groups of choice rows (one tap each); a shorter period opens a
// card under its own group with what it would delete. Every decision is in RetentionStore and RetentionText (shared); this file only draws them.

/** Test tags of the page and its row. */
object RetentionTags {
    const val ROW = "settings-retention-row"
    const val INTRO = "keep-intro"
    /** The box of a row's mark: this prefix and the row's tag. */
    const val MARK_PREFIX = "keep-mark-"
    /** The drawn check inside it (only on the stored choice). */
    const val ICON_PREFIX = "keep-tick-"
    const val NEVER = "keep-never"
    const val READ_ERROR = "keep-read-error"
    const val ROUTES = "keep-routes"
    const val ROUTES_SWITCH = "keep-routes-switch"
    const val ROUTES_CARD = "keep-routes-card"
    const val ROUTES_LINE = "keep-routes-line"
    const val ROUTES_READ_ERROR = "keep-routes-read-error"
    const val ROUTES_HEADER = "keep-routes-header"
    fun group(g: RetentionGroup) = "keep-group-${g.name.lowercase()}"
    fun choice(g: RetentionGroup, v: Int?) = "keep-choice-${g.name.lowercase()}-${v ?: "all"}"
    fun note(g: RetentionGroup) = "keep-note-${g.name.lowercase()}"
    fun card(g: RetentionGroup) = "keep-card-${g.name.lowercase()}"
    fun cardText(g: RetentionGroup) = "keep-card-text-${g.name.lowercase()}"
    fun cardError(g: RetentionGroup) = "keep-card-error-${g.name.lowercase()}"
}

/** `settings-retention`. */
@Composable
internal fun RetentionPage(store: RetentionStore, onBack: () -> Unit, debug: String? = null, routes: RoutesStore? = null) {
    val lang = LocalLang.current
    val w = lang.retention
    LaunchedEffect(debug) { debugRetention(store, debug); routes?.let { debugRoutes(it, debug) } }
    LaunchedEffect(store) { store.read() }
    DisposableEffect(store) { onDispose { store.leave() } }
    if (routes != null) {
        LaunchedEffect(routes) { routes.read() }
        DisposableEffect(routes) { onDispose { routes.leave() } }
    }
    val stored by store.stored.collectAsState()
    val readError by store.readError.collectAsState()
    val pending by store.pending.collectAsState()
    val saving by store.saving.collectAsState()
    val note by store.note.collectAsState()
    Column(Modifier.fillMaxSize()) {
        SubBar(w["keep.title"], onBack)
        Page(maxWidth = 580.dp) {
            BreakText(w["keep.intro"], style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.testTag(RetentionTags.INTRO))
            val now = stored
            if (now == null) {
                readError?.let {
                    ResultLine(AccountText.message(it, lang), Modifier.lineTag(RetentionTags.READ_ERROR), action = lang.v4.retry, onAction = { store.retry() })
                    // ADR 0046 section 2.3: the switch reads on its own; it is the only way to turn routes off, so a failed read of the periods does not hide it.
                    if (routes != null) RoutesSwitch(routes, lang)
                }
            } else {
                RetentionGroup.entries.forEach { g -> Group(store, g, now, pending, saving, note, lang) }
                if (routes != null) RoutesSwitch(routes, lang)
                BreakText(w["keep.never"], style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(top = 8.dp).testTag(RetentionTags.NEVER))
            }
        }
    }
}

/**
 * ADR 0046 section 2.3 (#41): the switch "Routes bewaren", one element for VoiceOver (title and note, state On or Off), under the two groups and above the
 * sentence about what always stays. Turning off opens the question under it (the card takes the focus); the switch moves only when the server answered.
 * No row while the read runs or when the server is older; one line with "Opnieuw" when the read failed.
 */
@Composable
private fun RoutesSwitch(store: RoutesStore, lang: Lang) {
    val w = lang.routes
    val on by store.on.collectAsState()
    val readError by store.readError.collectAsState()
    val asking by store.asking.collectAsState()
    val busy by store.busy.collectAsState()
    val line by store.line.collectAsState()
    val now = on
    if (now == null) {
        readError?.let {
            // The line alone would not say what is missing: it gets the title of the switch above it, with the same 12 extra as the switch.
            Column(Modifier.padding(top = Gc.spacing.s12)) {
                GcSectionHeader(w["routes.title"], Modifier.testTag(RetentionTags.ROUTES_HEADER))
                ResultLine(AccountText.message(it, lang), Modifier.lineTag(RetentionTags.ROUTES_READ_ERROR), action = lang.v4.retry, onAction = { store.retry() })
            }
        }
        return
    }
    Column(Modifier.padding(top = Gc.spacing.s12).testTag(RetentionTags.ROUTES), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GcListSection {
            Box(Modifier.padding(horizontal = LocalListInset.current, vertical = 8.dp).testTag(RetentionTags.ROUTES_SWITCH)) {
                GcToggleRow(w["routes.title"], now, { store.change(it) }, supporting = w["routes.note"], enabled = !busy)
            }
        }
        line?.let { ResultLine(AccountText.message(it, lang), Modifier.lineTag(RetentionTags.ROUTES_LINE)) }
        if (asking) RoutesCard(store, busy, lang)
    }
}

/** The question before routes are deleted: Annuleren first, then the verb; it takes the focus when it opens. */
@Composable
private fun RoutesCard(store: RoutesStore, busy: Boolean, lang: Lang) {
    val w = lang.routes
    val c = Gc.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(Gc.spacing.panel)
            .focusRequester(focus).focusable().testTag(RetentionTags.ROUTES_CARD),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(w["routes.confirm"], style = Gc.type.subhead, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        ConfirmActions(w["routes.confirmVerb"], onCancel = { store.cancel() }, onVerb = { store.confirm() }, enabled = !busy)
    }
}

@Composable
private fun Group(store: RetentionStore, g: RetentionGroup, stored: Retention, pending: RetentionPending, saving: Boolean, note: RetentionNote?, lang: Lang) {
    val w = lang.retention
    val label = if (g == RetentionGroup.HISTORY) w["keep.history"] else w["keep.chats"]
    Column(Modifier.testTag(RetentionTags.group(g)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GcListSection(header = label) {
            RetentionText.choices(g).forEach { v ->
                val busy = pending is RetentionPending.Preview && pending.group == g && pending.value == v
                ChoiceRow(
                    RetentionText.choiceLabel(v, lang), RetentionText.valueOf(stored, g) == v, busy, !saving, RetentionTags.choice(g, v),
                    asked = isAsked(pending, g, v),
                ) { store.choose(g, v) }
            }
        }
        note?.takeIf { it.group == g }?.let { n ->
            val text = n.error?.let { AccountText.message(it, lang) } ?: if (n.saved == RetentionNote.Saved.AFTER_CONFIRM) w["keep.saved"] else w["keep.savedLonger"]
            // A saved line is no error: it wears the rule only when it is one.
            ResultLine(text, Modifier.lineTag(RetentionTags.note(g)), rule = noteWearsRule(n))
        }
        (pending as? RetentionPending.Card)?.takeIf { it.group == g }?.let { card -> Card(store, card, saving, lang) }
    }
}

/** The row a card is open for (design review: the asked period stays visible, weight 640, as on the web). */
internal fun isAsked(pending: RetentionPending, g: RetentionGroup, value: Int?): Boolean = (pending as? RetentionPending.Card)?.let { it.group == g && it.value == value } == true

/** Only an error line wears the rule; a saved line is plain. */
internal fun noteWearsRule(n: RetentionNote): Boolean = n.error != null

/** One choice: the mark in front (never colour alone; a busy row shows "..."), the words on as many lines as they need; one radio node. */
@Composable
private fun ChoiceRow(label: String, chosen: Boolean, busy: Boolean, enabled: Boolean, tag: String, asked: Boolean = false, onClick: () -> Unit) {
    val c = Gc.colors
    val inset = LocalListInset.current
    val divider = LocalListDivider.current
    val hair = c.hair
    Row(
        Modifier.fillMaxWidth().testTag(tag)
            .gcClickable(role = Role.RadioButton, enabled = enabled, onClick = onClick)
            .clearAndSetSemantics { contentDescription = label; role = Role.RadioButton; selected = chosen }
            .drawBehind { if (divider) drawLine(hair, Offset(inset.toPx(), 0f), Offset(size.width - inset.toPx(), 0f), 1.dp.toPx()) }
            .heightIn(min = 44.dp).padding(horizontal = inset, vertical = Gc.spacing.s8),
        // One line stands in the middle of the 44; at large text the tick stays level with the first of the lines.
        verticalAlignment = if (Gc.a11y.accessibilitySize) Alignment.Top else Alignment.CenterVertically,
    ) {
        // The words start at the edge and the tick stands at the END of the row, as in every list of choices under each other (`RowTick`, ruling 3): its room is
        // kept in every row, so a tap moves no word and no row. A busy row shows "..." in that room.
        BreakText(label, style = if (asked) Gc.type.body.copy(fontWeight = FontWeight(640)) else Gc.type.body, color = c.ink, modifier = Modifier.weight(1f).padding(end = ROW_TICK_GAP))
        val box = gcIconSize(ROW_TICK)
        Box(Modifier.atFirstLine(Gc.type.body, box).size(box).testTag(RetentionTags.MARK_PREFIX + tag)) {
            if (chosen) Icon(GcIcons.Check, contentDescription = null, tint = c.ink, modifier = Modifier.size(box).testTag(RetentionTags.ICON_PREFIX + tag))
            else if (busy) Text("…", style = Gc.type.body, color = c.ink2)
        }
    }
}

/** The card under its group: what it would delete, that deleted is gone, its own error line, Annuleren and the verb. It takes the focus when it opens. */
@Composable
private fun Card(store: RetentionStore, card: RetentionPending.Card, saving: Boolean, lang: Lang) {
    val w = lang.retention
    val c = Gc.colors
    val focus = remember { FocusRequester() }
    val text = when (card.group) {
        RetentionGroup.HISTORY -> card.preview.history?.let { RetentionText.historyConsequence(it, lang) }
        RetentionGroup.CHATS -> card.preview.chats?.let { RetentionText.chatsConsequence(it, lang) }
    } ?: return
    LaunchedEffect(card.group, card.value) { focus.requestFocus() }
    Column(
        Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(Gc.spacing.panel)
            .focusRequester(focus).focusable().testTag(RetentionTags.card(card.group)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, style = Gc.type.subhead, color = c.ink, modifier = Modifier.testTag(RetentionTags.cardText(card.group)).semantics { liveRegion = LiveRegionMode.Polite })
        BreakText(w["keep.confirm.final"], style = Gc.type.footnote, color = c.ink2)
        card.error?.let { ResultLine(AccountText.message(it, lang), Modifier.lineTag(RetentionTags.cardError(card.group))) }
        ConfirmActions(w["keep.confirm.verb"], onCancel = { store.cancel() }, onVerb = { store.confirm() }, enabled = !saving)
    }
}

/** Snapshots only: the routes switch in a given state (`routes-on`, `routes-off`, `routes-ask`, `routes-failed`, `routes-readerror`). */
private fun debugRoutes(routes: RoutesStore, debug: String?) {
    when (debug) {
        "routes-on" -> routes.debugState(true)
        "routes-off" -> routes.debugState(false)
        "routes-ask" -> routes.debugState(true, asking = true)
        "routes-busy" -> routes.debugState(true, asking = true, busy = true)
        "routes-failed" -> routes.debugState(true, line = AccountError(AccountProblem.FAILED))
        "routes-readerror" -> routes.debugState(null, readError = AccountError(AccountProblem.UNREACHABLE))
        "routes-retentionfail" -> routes.debugState(true)
        else -> Unit
    }
}

/** Snapshots only: the page in a given state (`token!<state>`). */
private fun debugRetention(store: RetentionStore, debug: String?) {
    val stored = Retention(24, 3)
    val history = RetentionPreview(history = HistoryPreview("2025-12-22", 412, 130))
    val chats = RetentionPreview(chats = ChatsPreview("2026-09-22", 210))
    when (debug) {
        null -> Unit
        "all" -> store.debugState(Retention(null, null))
        "preview" -> store.debugState(stored, RetentionPending.Preview(RetentionGroup.HISTORY, 12))
        "card" -> store.debugState(stored, RetentionPending.Card(RetentionGroup.HISTORY, 12, history, stored, null))
        "cardchats" -> store.debugState(Retention(null, 12), RetentionPending.Card(RetentionGroup.CHATS, 3, chats, Retention(null, 12), null))
        "cardnone" -> store.debugState(stored, RetentionPending.Card(RetentionGroup.HISTORY, 12, RetentionPreview(history = HistoryPreview("2025-12-22", 0, 0)), stored, null))
        "cardone" -> store.debugState(stored, RetentionPending.Card(RetentionGroup.HISTORY, 12, RetentionPreview(history = HistoryPreview("2025-12-22", 1, 1)), stored, null))
        "cardsaving" -> store.debugState(stored, RetentionPending.Card(RetentionGroup.HISTORY, 12, history, stored, null), saving = true)
        "carderror" -> store.debugState(stored, RetentionPending.Card(RetentionGroup.HISTORY, 12, history, stored, AccountError(AccountProblem.FAILED)))
        "saved" -> store.debugState(Retention(12, 3), note = RetentionNote(RetentionGroup.HISTORY, RetentionNote.Saved.AFTER_CONFIRM, null))
        "savedlonger" -> store.debugState(Retention(60, 3), note = RetentionNote(RetentionGroup.HISTORY, RetentionNote.Saved.LONGER, null))
        "failed" -> store.debugState(stored, note = RetentionNote(RetentionGroup.CHATS, null, AccountError(AccountProblem.FAILED)))
        "readerror", "routes-retentionfail" -> store.debugState(null, readError = AccountError(AccountProblem.UNREACHABLE))
        else -> store.debugState(stored)
    }
}
