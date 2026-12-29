package dev.opencoach.mobile.ui.screens.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import dev.opencoach.mobile.ui.platform.withGcIme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ChatMessage
import dev.opencoach.mobile.api.ChatRole
import dev.opencoach.mobile.api.CoachStatus
import dev.opencoach.mobile.api.ProposalStatus
import dev.opencoach.mobile.api.ReplyKind
import dev.opencoach.mobile.i18n.photo
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.FunctionsText
import dev.opencoach.mobile.ui.components.PhotoAttach
import dev.opencoach.mobile.ui.components.PhotoMarker
import dev.opencoach.mobile.state.ChatProblem
import dev.opencoach.mobile.state.ChatStore
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.dismissKeyboardOnTapOrDrag
import dev.opencoach.mobile.ui.textFocus
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcBarRow
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.SpinnerLine
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.screens.settings.OptInPage
import dev.opencoach.mobile.ui.screens.settings.activeFunctions
import dev.opencoach.mobile.ui.theme.Gc

/**
 * The coach chat, a pushed screen (D41; docs/design/v4/week-coach.md section 8): a transcript, not an "AI chat". The
 * coach's words are flat text on `bg`, yours sit in a quiet panel on the right, a proposal card hangs under the message
 * that names it while it is open. A turn that fails stores nothing (R8), so your text waits under "De coach gaf geen
 * antwoord." with "Opnieuw". Under the Compose chrome the screen draws its own back bar.
 */
@Composable
fun CoachChatScreen(
    chat: ChatStore,
    plan: PlanStore,
    coach: CoachStore,
    /** Null = the Coach tab's root under the Compose chrome (ADR 0024 §4.2): the title only, no "‹ Week". */
    onBack: (() -> Unit)?,
    onOpenSettings: (String) -> Unit,
    /** ADR 0024 §4.2: a door (the Vandaag line) sets this to true; the composer takes the request (focus + keyboard) and resets it. */
    focusRequest: MutableStateFlow<Boolean>? = null,
    /** ADR 0025 §3: a link button's shell route `(key, arg)` when there is no native shell (the Compose chrome); the native shell's own navigation wins. */
    onLink: ((String, String) -> Unit)? = null,
) {
    val nativeNav = LocalNativeNav.current
    val lang = LocalLang.current
    val c = Gc.colors
    val state by chat.state.collectAsState()
    val week = (plan.thisWeek.state.collectAsState().value as? LoadState.Data)?.value
    val status: CoachStatus? = (coach.integrations.state.collectAsState().value as? LoadState.Data)?.value?.coach ?: week?.coach?.let { CoachStatus(null, it.providerName, it.available, it.enabled) }
    val profile = (coach.profile.state.collectAsState().value as? LoadState.Data)?.value
    val results by plan.results.collectAsState()
    var showOptIn by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(chat) {
        chat.open()
        coach.reloadIfStale()
        plan.thisWeek.reloadIfStale()
    }
    // ADR 0024 §4.2: a focus request from a door is dropped when the composer is not shown (the opt-in page), never kept for later.
    if (showOptIn && status != null) LaunchedEffect(Unit) { focusRequest?.value = false }
    if (showOptIn && status != null) {
        OptInPage(status, onCancel = { showOptIn = false }, onConfirm = { coach.setEnabled(true); chat.clearDisabled(); showOptIn = false })
        return
    }
    val today = plan.todayDate()
    val list = rememberLazyListState()
    // Opening lands at the bottom, and the newest message stays in view (also when the keyboard shrinks the transcript, and when a proposal card
    // arrives after its message: the week is read apart from the chat, #209). A reply higher than the transcript starts at its first line. Whoever
    // scrolled up to read is left there, whatever comes in; what they ask the coach themselves takes them to the end.
    val ends = TranscriptEnds(state.messages.firstOrNull()?.id, state.messages.lastOrNull()?.id, state.typing, state.opening)
    // The ends as the list has laid them out: written in its layout pass, so a round below never sees new messages with an old place, or the reverse.
    val laidOut = remember { mutableStateOf(ends) }
    LaunchedEffect(list) {
        var last: TranscriptView? = null
        snapshotFlow { list.view(laidOut.value) }.collect { now ->
            val before = last
            val was = before?.ends
            val row = { id: Long? -> state.messages.indexOfFirst { it.id == id } + if (state.hasMore) 1 else 0 }
            list.scrollUnlessHeld {
                when {
                    // "Eerdere berichten" put a page on top: the message that was the first one stays in view, with the older ones above it.
                    was != null && now.ends.grewAtTheTop(was) && row(was.oldest) > 0 -> if (now.item == 0) scrollToItem(row(was.oldest))
                    before == null || now.openedAfter(before) || now.ends.askedAfter(before.ends) || now.leftTheEndOf(before) -> if (now.count > 0) {
                        scrollToItem(now.count - 1)
                        scrollBy(1_000_000f)
                        // in an empty chat too, but not the last message of a conversation that was only opened
                        val reply = state.messages.lastOrNull()?.takeIf { it.role == ChatRole.COACH && was != null && it.id != was.newest && (was.newest != null || now.ends.answeredAfter(was)) }
                        if (reply != null && layoutInfo.visibleItemsInfo.none { it.key == "m${reply.id}" && it.offset >= layoutInfo.viewportStartOffset }) scrollToItem(row(reply.id))
                    }
                }
            }
            // what came in while this scrolled is still news to the next round
            last = list.view(now.ends).copy(count = now.count, height = now.height)
        }
    }
    val functions = activeFunctions() // the empty chat names only parts that are on (ADR 0033 §12.5)
    // The day heading above a message, worked out once per transcript (not on every recomposition).
    val dayHeads = remember(state.messages, today, lang) {
        var lastDay: String? = null
        state.messages.map { m ->
            val day = PlanText.chatDay(m.createdAt, today, lang)
            if (day != null && day.first != lastDay) { lastDay = day.first; day.second } else null
        }
    }
    // Only the newest coach reply is a live region: announced once, the history is not read again (§8.3).
    val newestReply = remember(state.messages) { state.messages.lastOrNull { it.role == ChatRole.COACH }?.id }
    val off = status != null && status.available && !status.enabled || state.problem == ChatProblem.DISABLED
    val notConfigured = status != null && !status.available || state.problem == ChatProblem.UNAVAILABLE
    // The composer is shown only in the last branch below; in any other state a pending request is dropped (the Composer takes it otherwise).
    val composerShown = !off && !notConfigured && !chat.limitActive()
    if (focusRequest != null) {
        val asked by focusRequest.collectAsState()
        LaunchedEffect(asked, composerShown) { if (asked && !composerShown) focusRequest.value = false }
    }
    // ADR 0026 section 4: a prefilled text ("Vraag de coach om dit aan te passen") is dropped too when there is no composer to hold it.
    val pendingPrefill by chat.prefill.collectAsState()
    LaunchedEffect(composerShown, pendingPrefill) { if (!composerShown && pendingPrefill != null) chat.dropPrefill() }
    Column(Modifier.fillMaxSize().padding(bottom = LocalBottomClearance.current)) {
        if (LocalNativeNav.current == null) ChatBar(onBack)
        // Like Messages: a tap on the transcript and the start of a drag put the keyboard away; Return still inserts a new line.
        // A lazy list: only the messages on screen are composed, each under its id, so a new message does not walk the whole transcript.
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().dismissKeyboardOnTapOrDrag().layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                laidOut.value = ends
                layout(p.width, p.height) { p.place(0, 0) }
            },
            state = list,
            contentPadding = PaddingValues(horizontal = Gc.spacing.gutter, vertical = 8.dp),
        ) {
            if (state.hasMore) item(key = "earlier") { Readable { GcButton(lang.plan["chat.earlier"], { chat.loadEarlier() }) } }
            if (!state.loaded && state.loadError == null) item(key = "loading") {
                Readable {
                    // Loading: three static blocks shaped as messages (left, right, left); no shimmer (§8.2).
                    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.fillMaxWidth(0.6f).heightIn(min = 48.dp).background(c.surface2, Gc.shapes.control))
                        Box(Modifier.fillMaxWidth(0.5f).heightIn(min = 40.dp).align(Alignment.End).background(c.surface2, Gc.shapes.control))
                        Box(Modifier.fillMaxWidth(0.7f).heightIn(min = 64.dp).background(c.surface2, Gc.shapes.control))
                    }
                }
            }
            if (state.loadError != null && !state.loaded) item(key = "loadError") {
                Readable {
                    Text(lang.plan["chat.loadError"], style = Gc.type.body, color = c.ink, modifier = Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Assertive })
                    GcButton(lang.v4.retry, { chat.open() })
                }
            }
            if (state.loaded && state.messages.isEmpty() && state.pending == null) item(key = "empty") {
                Readable {
                    if (profile != null && !profile.intakeDone && !off && !notConfigured) {
                        Text(lang.plan["chat.intro.title"], style = Gc.type.takeaway, color = c.ink, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
                        Text(FunctionsText.chatIntro(functions, lang), style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
                    } else if (!off && !notConfigured) {
                        Text(FunctionsText.chatEmpty(functions, lang), style = Gc.type.body, color = c.ink2, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            itemsIndexed(state.messages, key = { _, m -> "m${m.id}" }) { i, m ->
                Readable {
                    dayHeads.getOrNull(i)?.let { head ->
                        Text(head, style = Gc.type.caption, color = c.ink3, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() })
                    }
                    Message(m, live = m.id == newestReply && state.loaded)
                    // ADR 0025 §7: the reply's link buttons, then its action cards (server-rendered words).
                    if (m.role == ChatRole.COACH) {
                        CoachLinkButtons(m.links) { key, arg -> (nativeNav?.navigate ?: onLink)?.invoke(key, arg) }
                        m.actions.forEach { a ->
                            CoachActionCard(
                                a, busy = a.id in state.actionBusy, failed = a.id in state.actionFailed,
                                onAccept = { chat.acceptAction(a.id) }, onDismiss = { chat.dismissAction(a.id) },
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                            )
                        }
                    }
                    m.proposalIds.forEach { id ->
                        val p = state.proposals[id] ?: week?.proposals?.firstOrNull { it.id == id }
                        // Only while it is open; a closed one leaves no card (its decision line stays for this visit).
                        if (p != null && (p.status == ProposalStatus.OPEN || id in results)) {
                            ProposalCard(p, PlanText.oldWorkout(p, week?.days.orEmpty()), showDay = true, plan = plan, onAsk = null, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp), fallbackPlan = week?.accepted?.source == dev.opencoach.mobile.api.PlanSource.FALLBACK)
                        }
                    }
                }
            }
            state.pending?.let { text ->
                item(key = "pending") {
                    Readable {
                        YourMessage(text, state.pendingPhoto)
                        when (state.problem) {
                            ChatProblem.FAILED, ChatProblem.BUSY -> {
                                LaunchedEffect(text) { Haptics.error() }
                                // D49: below your panel, right-aligned, outside it. R39.4: BUSY is the same place and retry, with its own words.
                                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                    Text(lang.plan[if (state.problem == ChatProblem.BUSY) "error.MODEL_BUSY" else "chat.failed"], style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite })
                                    Spacer(Modifier.width(12.dp))
                                    GcButton(lang.plan["chat.retry"], { chat.retry() })
                                }
                            }
                            // D49: the limit line appears once, in the composer's place below.
                            else -> Unit
                        }
                    }
                }
            }
            if (state.typing || state.opening) item(key = "typing") {
                Readable {
                    SpinnerLine(Gc.type.subheadRegular, Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, gap = 0.dp, spinnerColor = c.ink3) {
                        Text("  " + lang.plan["chat.typing"], style = Gc.type.subheadRegular, color = c.ink3)
                    }
                }
            }
            item(key = "end") { Spacer(Modifier.heightIn(min = 12.dp)) }
        }
        // The composer, or why there is none.
        Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.gutter, vertical = 10.dp)) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                when {
                    off -> {
                        Text(lang.plan["chat.off"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink)
                        // V5-2 §15.6 (the web's chat.off.*): the lead and what the coach does when it is on, as plain rows (the week row only with
                        // Weekplan on), then the screen's ONE Primary.
                        Text(lang.plan["chat.off.lead"], style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 2.dp).testTag(CoachOffTags.LEAD))
                        // The same bullet list as the chat bubble ("•", rows 2 dp apart); the bullet is drawn only, a screen reader reads the row.
                        BulletList(
                            dev.opencoach.mobile.text.CoachOffText.rows(dev.opencoach.mobile.ui.screens.settings.weekIsOn(), lang),
                            Modifier.padding(top = 2.dp), Gc.type.subheadRegular, CoachOffTags.ROW,
                        )
                        GcButton(lang.plan["optin.title"], { if (nativeNav != null) nativeNav.navigate("optin", "") else showOptIn = true }, Modifier.padding(top = 12.dp).testTag(CoachOffTags.ENABLE), kind = ActionKind.Primary)
                    }
                    notConfigured -> {
                        Text(lang.plan["chat.notConfigured"], style = Gc.type.subheadRegular, color = c.ink2)
                        // R16, R32: each user links their own model, in the app: the settings sheet opens on Coach > Taalmodel.
                        Row(Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button) { onOpenSettings("coach/coach-model") }.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
                            Text(lang.plan["chat.connect"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink, modifier = Modifier.padding(end = 6.dp))
                            Text("›", style = Gc.type.takeaway, color = c.ink3)
                        }
                    }
                    chat.limitActive() -> Text(lang.plan["chat.limit"], style = Gc.type.subheadRegular, color = c.ink)
                    else -> Composer(state.typing, focusRequest, chat, status?.providerName ?: lang.plan["provider.unknown"]) { chat.send(it) }
                }
            }
        }
    }
}

/** What the transcript shows: its [ends], the place of its top edge ([item], [offset]) and whether there is [more] below. */
private data class TranscriptView(val ends: TranscriptEnds, val count: Int, val height: Int, val item: Int, val offset: Int, val more: Boolean) {
    /** The messages came in, or the loading rows gave way to an empty chat's words. */
    fun openedAfter(before: TranscriptView) = before.ends.newest == null && (ends.newest != null || count != before.count)

    /** It stood at its end and now there is more below, while nobody scrolled: the keyboard took room, a message came in, or one grew. */
    fun leftTheEndOf(before: TranscriptView) =
        more && !before.more && (height != before.height || ends.newest != before.ends.newest || item == before.item && offset == before.offset)
}

/** The conversation's [oldest] and [newest] message, and what the coach is busy with: [typing] an answer to you, [opening] the talk itself. */
private data class TranscriptEnds(val oldest: Long?, val newest: Long?, val typing: Boolean, val opening: Boolean) {
    fun grewAtTheTop(before: TranscriptEnds) = before.oldest != null && oldest != before.oldest && newest == before.newest

    /** You sent something, or the coach began to open: each on its own, as you can send while the coach opens. */
    fun askedAfter(before: TranscriptEnds) = typing && !before.typing || opening && !before.opening

    fun answeredAfter(before: TranscriptEnds) = !typing && before.typing || !opening && before.opening
}

private fun LazyListState.view(ends: TranscriptEnds) =
    TranscriptView(ends, layoutInfo.totalItemsCount, layoutInfo.viewportSize.height, firstVisibleItemIndex, firstVisibleItemScrollOffset, canScrollForward)

/** Scrolls, or lets go when a finger holds the list (a drag goes before ours); the transcript is followed again after it. */
private suspend fun LazyListState.scrollUnlessHeld(scroll: suspend LazyListState.() -> Unit) = try {
    scroll()
} catch (_: CancellationException) {
    currentCoroutineContext().ensureActive()
}

/** Test tags of the coach-off state (V5-2 §15.6). */
internal object CoachOffTags {
    const val LEAD = "coach.off.lead"
    const val ROW = "coach.off.row"
    const val ENABLE = "coach.off.enable"
}

/** One transcript row at the readable width (720 pt), left-aligned like the old single column. */
@Composable
private fun Readable(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), content = content)
}

/** The Compose chrome's bar: "‹ Week" and the title. */
@Composable
private fun ChatBar(onBack: (() -> Unit)?) {
    val lang = LocalLang.current
    GcBarRow(lang.plan["chat.title"], Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.gutter), minHeight = 56.dp, leading = onBack?.let { back ->
        {
            dev.opencoach.mobile.ui.components.BackLabel(lang.plan["nav.week"], back)
        }
    })
}

/** One message: the coach's words flat on `bg` (max 60 characters wide), yours in a panel; each spoken with its prefix. */
@Composable
private fun Message(m: ChatMessage, live: Boolean = false) {
    val lang = LocalLang.current
    if (m.role == ChatRole.USER) {
        YourMessage(m.text, m.photo)
        return
    }
    // A tool-limit reply is rendered as words, never the server's text (R5).
    val blocks = if (m.kind == ReplyKind.TOOL_LIMIT) listOf(PlanText.ChatBlock.Paragraph(lang.plan["chat.toolLimit"])) else PlanText.chatBlocks(m.text)
    val spoken = "${lang.plan["chat.title"]}: " + blocks.joinToString(" ") { b -> when (b) { is PlanText.ChatBlock.Paragraph -> b.text; is PlanText.ChatBlock.Bullets -> b.items.joinToString(", ") } }
    Column(Modifier.padding(top = 12.dp).widthIn(max = 520.dp).spokenOnce(spoken) { if (live) liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { b ->
            when (b) {
                is PlanText.ChatBlock.Paragraph -> Text(b.text, style = Gc.type.body, color = Gc.colors.ink)
                is PlanText.ChatBlock.Bullets -> BulletList(b.items)
            }
        }
    }
}

/** The bullet glyph of every plain list here (the chat bubble's lists and the coach-off rows). It is drawn, never read out. */
internal const val BULLET = "•  "

/** Test tag of a list row's bullet. */
internal const val BULLET_TAG = "list.bullet"

/** The one bullet list: a "•" per row, rows 2 dp apart; each row is one node for a screen reader, with the bullet hidden from it. */
@Composable
internal fun BulletList(items: List<String>, modifier: Modifier = Modifier, style: TextStyle = Gc.type.body, rowTag: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items.forEach { item ->
            Row(Modifier.then(if (rowTag != null) Modifier.testTag(rowTag) else Modifier).semantics(mergeDescendants = true) { }) {
                Text(BULLET, style = style, color = Gc.colors.ink2, modifier = Modifier.testTag(BULLET_TAG).clearAndSetSemantics { })
                Text(item, style = style, color = Gc.colors.ink, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun YourMessage(raw: String, photo: Boolean = false) {
    val lang = LocalLang.current
    // ADR 0029 section 4/5: the stored text of a photo turn starts with "[foto] "; the panel shows the person's own words and a small marker.
    val text = if (photo) FoodText.withoutPhotoMarker(raw) else raw
    val spoken = listOfNotNull(lang.plan["chat.you"] + ":", if (photo) lang.photo["photo.marker"] + "." else null, text.takeIf { it.isNotEmpty() }).joinToString(" ")
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.widthIn(max = maxWidth * 0.85f).clip(Gc.shapes.control).background(Gc.colors.surface).padding(horizontal = 14.dp, vertical = 10.dp)
                .spokenOnce(spoken),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (photo) PhotoMarker()
            if (text.isNotEmpty()) Text(text, style = Gc.type.body, color = Gc.colors.ink)
        }
    }
}

/** The field (1 to 6 lines, 1 pt edge outline on `surface`), "Stuur" only while there is text, the counter from 1800. */
@Composable
private fun Composer(typing: Boolean, focusRequest: MutableStateFlow<Boolean>?, chat: ChatStore, provider: String, onSend: (String) -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    var text by rememberSaveable { mutableStateOf("") }
    // ADR 0029 section 6: the photo button, or the attached photo's thumbnail (removable) and the privacy line.
    val photo by chat.photo.collectAsState()
    val photoProblem = chat.state.collectAsState().value.problem
    val preparing by chat.photoPreparing.collectAsState()
    PhotoAttach(photo, chat.canTakePhoto(), onPick = chat::attachPhoto, onRemove = chat::removePhoto, modifier = Modifier.padding(bottom = 8.dp), enabled = !typing, preparing = preparing)
    if (photo != null) Text(lang.photo.w("photo.privacy", "provider" to provider), style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(bottom = 8.dp))
    if (photoProblem == ChatProblem.PHOTO_INVALID || photoProblem == ChatProblem.PHOTO_UNSUPPORTED) {
        Text(
            lang.photo[if (photoProblem == ChatProblem.PHOTO_INVALID) "photo.invalid" else "photo.unsupported"], style = Gc.type.subheadRegular, color = c.ink,
            modifier = Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    // ADR 0026 section 4: a door handed over a text for the composer (nothing is sent); it replaces what was typed.
    val prefill by chat.prefill.collectAsState()
    LaunchedEffect(prefill) { chat.takePrefill()?.let { text = it } }
    // ADR 0024 §4.2: a door asked for the composer (the Vandaag line): focus it (the keyboard follows) and take the request.
    val focus = remember { FocusRequester() }
    if (focusRequest != null) {
        val asked by focusRequest.collectAsState()
        LaunchedEffect(asked) {
            if (asked) {
                focus.requestFocus()
                focusRequest.value = false
            }
        }
    }
    // ADR 0029: a photo alone is a turn too.
    val canSend = (text.isNotBlank() || photo != null) && !typing && !preparing
    // D49: one outlined box (1 pt edge, radius 16, surface) holds the field and the reserved "Stuur" slot.
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.edge, shape).padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(ChatStore.MAX_CHARS) },
            textStyle = Gc.type.body.copy(color = c.ink),
            cursorBrush = SolidColor(c.ink),
            maxLines = 6,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences).withGcIme(),
            modifier = Modifier.weight(1f).focusRequester(focus).textFocus().semantics { contentDescription = lang.plan["chat.placeholder"] },
            decorationBox = { field ->
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                    // Below 480 pt the Stuur slot leaves little room: the short placeholder (one line).
                    if (text.isEmpty()) Text(lang.plan[if (maxWidth + 100.dp < 480.dp) "chat.placeholderShort" else "chat.placeholder"], style = Gc.type.body, color = c.ink3)
                    field()
                }
            },
        )
        // Hidden, not disabled; its width is reserved so the box does not change.
        Box(Modifier.width(88.dp).padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
            if (canSend) GcButton(lang.plan["chat.send"], { val t = text; text = ""; onSend(t) }, kind = ActionKind.Primary)
        }
    }
    if (text.length >= 1800) Text(PlanText.w(lang, "chat.count", "n" to text.length.toString()), style = Gc.type.footnote, color = c.ink3, modifier = Modifier.padding(top = 2.dp))
}
