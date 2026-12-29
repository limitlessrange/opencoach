package dev.opencoach.mobile.ui.screens.today

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.MessageKind
import dev.opencoach.mobile.format.formatWeekdayShort
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.text.PlanningRules
import dev.opencoach.mobile.ui.screens.settings.PROFILE_FOCUS_FIXED
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.weekMessage
import androidx.compose.runtime.collectAsState
import dev.opencoach.mobile.state.FunctionsStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.state.WeekSlot
import dev.opencoach.mobile.text.MessagePlace
import dev.opencoach.mobile.state.MessageFocus
import dev.opencoach.mobile.state.MessageStand
import dev.opencoach.mobile.state.WeekMessageFlow
import dev.opencoach.mobile.text.MessageFace
import dev.opencoach.mobile.text.MessageRow
import dev.opencoach.mobile.text.WeekMessageRules
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalTextFocus
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.screens.plan.IntensityLine
import dev.opencoach.mobile.ui.screens.plan.planTitleStyle
import dev.opencoach.mobile.ui.screens.strength.TextAction
import dev.opencoach.mobile.ui.theme.Gc
import kotlinx.coroutines.delay

/**
 * What the week message gives Vandaag: [sunday] the card for the place under the verdict, [monday] the card for the next-step place (a change
 * proposal that stands there keeps it out: the flow decides that), [stands] = a message is on show in either place (the fold ladder stays at step 0, M7;
 * the evening note gives way, H21).
 */
internal class WeekMessageSlots(
    val sunday: (@Composable () -> Unit)?, val monday: (@Composable () -> Unit)?, val stands: Boolean,
    /** Opens the front read of a refresh; `noteReadToo` = the refresh reads the coach's note itself (null = no flow stands). */
    val frontRead: ((noteReadToo: Boolean) -> Unit)? = null,
) {
    companion object { val NONE = WeekMessageSlots(null, null, false) }
}

/**
 * Whether anything on Vandaag holds the focus, for the cards whose answer lands later (this one and the question about planning). A tap by finger gives a
 * button no focus, so a card alone cannot tell that the person went elsewhere after it. The page's focus events also come without a move (a control that
 * was rebuilt), so only the state counts.
 *
 * A tap in a card takes the focus from where it stood outside it ([tapped]): what holds it there when the answer lands is then the person's later move.
 * When the tap fails and nothing has the focus any more (taken so, or lost because a button that rests holds none), the control that was tapped gets it
 * ([owed]), or a keyboard would start at the top of the page again.
 */
internal class PageFocus {
    var held = false
        private set
    private var heldAtTap = false
    fun changed(state: FocusState) { held = state.hasFocus }

    /** A tap in a card; [typing] in a text field keeps the focus there, and its keyboard. */
    fun tapped(inCard: Boolean, typing: Boolean, clear: () -> Unit) {
        heldAtTap = held
        if (held && !inCard && !typing) clear()
    }

    /** After a tap that failed: true, once, when something had the focus at the tap and nothing has it now. */
    fun owed(): Boolean = (heldAtTap && !held).also { heldAtTap = false }
}

/** The message of this visit (one flow per visit); null stores or Weekplan off give [WeekMessageSlots.NONE]. [onNoteDue]: read the coach's note once (H21). */
@Composable
internal fun rememberWeekMessage(
    plan: PlanStore?, functions: FunctionsStore?, visit: Int, atTop: Boolean, quiet: Boolean, weekOn: Boolean, page: PageFocus, onOpen: (String) -> Unit, onNoteDue: () -> Unit,
    coach: dev.opencoach.mobile.state.CoachStore? = null,
): WeekMessageSlots {
    if (plan == null || !weekOn) return WeekMessageSlots.NONE
    val flow = remember(plan, visit) { plan.messageFlow { functions } }
    val today = plan.todayDate()
    val front: (Boolean) -> Unit = { noteReadToo -> flow.frontRead(hard = true, noteReadToo = noteReadToo) }
    // The page's top is the flow's: a card goes in or is replaced only there, at the moment a read lands. Reaching the top does nothing by itself.
    SideEffect { flow.atTop = atTop }
    // M10 and H22: the events that open a front read stand in WeekMessageFlow.frontRead; here the first opening, coming back to the tab (a new visit, so
    // a new flow) and the app coming to the front; the refreshes come through [WeekMessageSlots.frontRead]. Nothing else puts a card in.
    LaunchedEffect(flow) { flow.frontRead(hard = false) }
    rememberInFront { flow.comingToFront() }
    // Any other read or answer of the weeks may change a card that stands, never put one in.
    LaunchedEffect(flow) { flow.follow() }
    val noteDue by rememberUpdatedState(onNoteDue)
    LaunchedEffect(flow) { flow.noteAsks.collect { if (it > 0) noteDue() } }
    val stand by flow.stand.collectAsState()
    val s = stand ?: return WeekMessageSlots(null, null, false, front)
    val openWeek = {
        val next = s.served.week.week == dev.opencoach.mobile.text.PlanText.nextWeekId(today)
        plan.select(if (next) WeekSlot.NEXT else WeekSlot.THIS)
        onOpen(if (next) "week:next" else "week:this")
    }
    val card: @Composable () -> Unit = { WeekMessageCard(flow, s, today, plan.nowMinute(), quiet, openWeek, { coach?.clearNotice(); coach?.beginEdit(); onOpen("settings:coach/coach-edit:$PROFILE_FOCUS_FIXED") }, page = page) }
    return if (s.served.place == MessagePlace.SUNDAY) WeekMessageSlots(card, null, true, front) else WeekMessageSlots(null, card, true, front)
}

/**
 * ADR 0051 step 2, look (c): the one message about the week on Vandaag (Sunday under the verdict, Monday in the next-step place). What stands here and
 * when is decided in `WeekMessageRules` and `WeekMessageFlow` (content tests); this file draws one [MessageStand] and sends the taps to the flow.
 * [quiet]: the verdict shows "Nu ophalen", so "Neem dit plan" is the lighter button (M6). New controls take no tap for 400 ms (M9).
 */
@Composable
internal fun WeekMessageCard(
    flow: WeekMessageFlow, stand: MessageStand, today: String, nowMinute: Int, quiet: Boolean,
    onOpenWeek: () -> Unit, onOpenDays: () -> Unit, modifier: Modifier = Modifier, page: PageFocus = remember { PageFocus() },
) {
    val lang = LocalLang.current
    val served = stand.served
    val week = served.week
    val message = served.message
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    val textFocus = LocalTextFocus.current

    // M9: a control that took another's place takes no tap for 400 ms.
    var settled by remember { mutableStateOf(true) }
    LaunchedEffect(stand.swaps) {
        if (stand.swaps > 0) { settled = false; delay(SWAP_REST_MS); settled = true }
    }
    val acceptFocus = remember { ClickFocus() }
    val skipFocus = remember { ClickFocus() }
    val undoFocus = remember { ClickFocus() }
    val stopFocus = remember { ClickFocus() }
    val backFocus = remember { ClickFocus() }
    val resumeFocus = remember { ClickFocus() }
    val lineFocus = remember { FocusRequester() }
    var focusIn by remember { mutableStateOf(false) }
    var focusAway by remember { mutableStateOf(false) }
    // A tap in the card takes the focus from where it stood ([tap]), so what holds it outside the card when the answer lands is the person's later move.
    val inCard = remember { booleanArrayOf(false) }
    fun elsewhere() = page.held && !inCard[0]
    // The control that held the focus goes with a swap: that loss is the card's own change, never the person moving elsewhere (as PlanningCard's swapPending).
    val rested = remember { intArrayOf(stand.swaps) }
    LaunchedEffect(stand.swaps) {
        withFrameNanos { }
        withFrameNanos { }
        rested[0] = stand.swaps
    }
    // The same for the call: "Opnieuw" goes when it is tapped (the failed line gives way to the running call), and that loss is the card's own too.
    val restedCall = remember { arrayOf(stand.call) }
    LaunchedEffect(stand.call) {
        withFrameNanos { }
        withFrameNanos { }
        restedCall[0] = stand.call
    }
    fun focusOn(target: MessageFocus) {
        try {
            when (target) {
                MessageFocus.LINE -> lineFocus.requestFocus()
                MessageFocus.ACCEPT -> acceptFocus.request()
                MessageFocus.SKIP -> skipFocus.request()
                MessageFocus.UNDO -> undoFocus.request()
                MessageFocus.STOP -> stopFocus.request()
                MessageFocus.BACK -> backFocus.request()
                MessageFocus.RESUME -> resumeFocus.request()
            }
        } catch (_: IllegalStateException) {
            // not on screen (yet)
        }
    }
    // The focus goes where the person's own tap leads; an answer that lands while they work elsewhere takes none.
    LaunchedEffect(stand.focusN) {
        val target = stand.focus
        if (stand.focusN == 0 || target == null) return@LaunchedEffect
        withFrameNanos { }
        if (!focusAway && !elsewhere() && textFocus?.typing != true) focusOn(target)
    }
    // A failed tap that cost the focus gives it to its own button, which can be tapped again, with "Opnieuw" beside it ([PageFocus]).
    LaunchedEffect(stand.call) {
        val call = stand.call?.takeIf { it.failed } ?: return@LaunchedEffect
        withFrameNanos { }
        if (page.owed()) focusOn(call.ask.control)
    }
    // A tap in the card says the person is here, wherever the focus was before it.
    val focusManager = LocalFocusManager.current
    fun tap(action: () -> Unit) {
        if (!settled || stand.running) return
        page.tapped(inCard[0], textFocus?.typing == true) { focusManager.clearFocus() }
        focusAway = false
        action()
    }
    // The links work while a call runs (they leave the card), but not in the 400 ms after a swap (M9).
    fun link(action: () -> Unit) { if (settled) action() }

    Panel(
        modifier.testTag(TodayTags.MESSAGE).onFocusChanged { f ->
            inCard[0] = f.hasFocus
            if (f.hasFocus) { focusIn = true; focusAway = false } else if (focusIn && flow.stand.value?.swaps == rested[0] && flow.stand.value?.call == restedCall[0]) focusAway = true
        },
        padding = false,
    ) {
        val edge = Gc.spacing.panel
        // The bottom is the link's own padding (s4) when the link is last; 16 when words are: "Gemaakt zonder coach" under the link, or the line after "Weer sturen".
        val rulesLast = message.kind == MessageKind.PROPOSAL && stand.face == MessageFace.OPEN && WeekMessageRules.rulesNote(week, lang) != null
        Column(Modifier.padding(start = edge, top = edge, end = edge, bottom = if (rulesLast || stand.resumed) edge else Gc.spacing.s4)) {
            val failed = stand.call?.takeIf { it.failed }
            val failedLine: @Composable (Modifier, () -> Unit) -> Unit = { m, again ->
                if (failed?.demo == true) {
                    // A demo server refuses every write: the same line as the question's, nothing to repeat.
                    Text(lang.forms["err.DEMO_READ_ONLY"], style = Gc.type.subhead, color = c.ink, modifier = m.testTag(TodayTags.MESSAGE_FAILED).semantics { liveRegion = LiveRegionMode.Polite })
                } else {
                    FailedRetry(lang.onboarding["fn.saveFailed"], m.testTag(TodayTags.MESSAGE_FAILED), style = Gc.type.subhead) { flush ->
                        TextAction(lang.onboarding["fn.retry"], { tap(again) }, style = Gc.type.subhead, flush = flush, modifier = Modifier.testTag(TodayTags.MESSAGE_RETRY))
                    }
                }
            }
            when {
                stand.resumed -> MessageResultLine(PlanningRules.switchLine(stand.resumeLine, lang, plain = ax), lineFocus)
                message.kind == MessageKind.PROPOSAL -> when (stand.face) {
                    MessageFace.OPEN -> {
                        Eyebrow(stand, today, lang)
                        Text(
                            WeekMessageRules.title(week, lang), style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = c.ink,
                            modifier = Modifier.padding(top = 2.dp).testTag(TodayTags.MESSAGE_TITLE).semantics { heading() },
                        )
                        WeekMessageRules.coachText(week)?.let { text ->
                            Text(text, style = Gc.type.body, color = c.ink, modifier = Modifier.padding(top = 4.dp).testTag(TodayTags.MESSAGE_TEXT))
                        }
                        if (WeekMessageRules.eased(week)) {
                            Text(lang.weekMessage["week.msg.eased"], style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 8.dp).testTag(TodayTags.MESSAGE_NOTE))
                        }
                        val rows = WeekMessageRules.rows(week, today, nowMinute)
                        val meals = WeekMessageRules.mealsLine(WeekMessageRules.mealCount(week), lang)
                        if (rows.isNotEmpty()) Rows(rows, WeekMessageRules.fromRules(week), Modifier.padding(top = 8.dp), closed = meals != null)
                        meals?.let {
                            Text(it, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 8.dp).testTag(TodayTags.MESSAGE_NOTE + ".meals"))
                        }
                        AnswerButtons(Modifier.padding(top = 12.dp), stacked = ax) {
                            GcButton(
                                lang.plan["draft.accept"], { tap(flow::accept) },
                                Modifier.clickFocus(acceptFocus).testTag(TodayTags.MESSAGE_ACCEPT),
                                kind = if (WeekMessageRules.takeIsSecondary(quiet)) ActionKind.Secondary else ActionKind.Primary, enabled = !stand.running,
                            )
                            GcButton(lang.weekMessage["week.msg.skip"], { tap(flow::skip) }, Modifier.clickFocus(skipFocus).testTag(TodayTags.MESSAGE_SKIP), kind = ActionKind.Secondary, enabled = !stand.running)
                        }
                        failed?.let { failedLine(Modifier.padding(top = 8.dp), flow::retry) }
                        GcButton(
                            lang.weekMessage["week.msg.look"], { link { onOpenWeek(); flow.looked() } }, Modifier.testTag(TodayTags.MESSAGE_LOOK),
                            kind = ActionKind.Plain, flush = true, chevron = true,
                        )
                        // The last line: "Gemaakt zonder coach", right under the link, whose own 44 pt brings the air.
                        WeekMessageRules.rulesNote(week, lang)?.let {
                            Text(it, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.testTag(TodayTags.MESSAGE_NOTE + ".rules"))
                        }
                    }
                    MessageFace.TAKEN -> {
                        MessageResultLine(WeekMessageRules.takenLine(week, today, nowMinute, lang), lineFocus)
                        if (stand.undoOver) UndoOverNote(Modifier.padding(top = 8.dp))
                        failed?.let { failedLine(Modifier.padding(top = 4.dp), flow::retry) }
                        Links(
                            left = { GcButton(lang.weekMessage["week.msg.week"], { link(onOpenWeek) }, Modifier.testTag(TodayTags.MESSAGE_LINK), kind = ActionKind.Plain, flush = true, chevron = true) },
                            right = if (stand.undoOver) null else ({ modifier ->
                                GcButton(lang.weekMessage["week.msg.taken.undo"], { tap(flow::undo) }, modifier.clickFocus(undoFocus).testTag(TodayTags.MESSAGE_UNDO), kind = ActionKind.Plain, flush = ax)
                            }),
                        )
                    }
                    MessageFace.SKIPPED -> {
                        MessageResultLine(lang.weekMessage[if (stand.stopped) "week.msg.stopped" else "week.msg.skipped"], lineFocus)
                        // Only on the taken or skipped line: not beside "Hulp bij plannen staat uit. Zet terug" (after "Zet terug" it is back, the link still gone).
                        if (stand.undoOver && !stand.stopped) UndoOverNote(Modifier.padding(top = 8.dp))
                        failed?.let { failedLine(Modifier.padding(top = 4.dp), flow::retry) }
                        if (stand.stopped) {
                            Links(
                                left = { GcButton(lang.weekMessage["week.msg.stopped.undo"], { tap(flow::back) }, Modifier.clickFocus(backFocus).testTag(TodayTags.MESSAGE_STOP), kind = ActionKind.Plain, flush = true) },
                                right = null,
                            )
                        } else {
                            Links(
                                left = {
                                    if (!stand.undoOver) GcButton(lang.weekMessage["week.msg.skipped.undo"], { tap(flow::undo) }, Modifier.clickFocus(undoFocus).testTag(TodayTags.MESSAGE_UNDO), kind = ActionKind.Plain, flush = true)
                                    // After a refused undo "Je week ›" takes the place of the gone link (web: the same), under the 400 ms rest like every link.
                                    else GcButton(lang.weekMessage["week.msg.week"], { link(onOpenWeek) }, Modifier.testTag(TodayTags.MESSAGE_LINK), kind = ActionKind.Plain, flush = true, chevron = true)
                                },
                                right = { modifier ->
                                    GcButton(lang.weekMessage["week.msg.stop"], { tap(flow::stop) }, modifier.clickFocus(stopFocus).testTag(TodayTags.MESSAGE_STOP), kind = ActionKind.Plain, flush = ax, destructive = true)
                                },
                            )
                        }
                    }
                }
                message.kind == MessageKind.PAUSE -> {
                    Eyebrow(stand, today, lang)
                    Text(WeekMessageRules.plainText(served, today, lang), style = Gc.type.body, color = c.ink, modifier = Modifier.padding(top = 4.dp).testTag(TodayTags.MESSAGE_TEXT))
                    failed?.let { failedLine(Modifier.padding(top = 4.dp), flow::retry) }
                    Links(
                        left = { GcButton(lang.weekMessage["planning.resume"], { tap(flow::resume) }, Modifier.clickFocus(resumeFocus).testTag(TodayTags.MESSAGE_LINK), kind = ActionKind.Plain, flush = true) },
                        right = null,
                    )
                }
                else -> {
                    Eyebrow(stand, today, lang)
                    Text(
                        WeekMessageRules.title(week, lang), style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = c.ink,
                        modifier = Modifier.padding(top = 2.dp).testTag(TodayTags.MESSAGE_TITLE).semantics { heading() },
                    )
                    Text(WeekMessageRules.plainText(served, today, lang), style = Gc.type.body, color = c.ink, modifier = Modifier.padding(top = 4.dp).testTag(TodayTags.MESSAGE_TEXT))
                    val empty = message.kind == MessageKind.EMPTY
                    Links(
                        left = {
                            GcButton(
                                lang.weekMessage[if (empty) "week.msg.empty.link" else "week.msg.week"], { link { if (empty) onOpenDays() else onOpenWeek() } },
                                Modifier.testTag(TodayTags.MESSAGE_LINK), kind = ActionKind.Plain, flush = true, chevron = true,
                            )
                        },
                        right = null,
                    )
                }
            }
        }
    }
}

/** "Terugdraaien kan niet meer.": a refused undo says so politely (a live region, as the failed line is), the link has gone. */
@Composable
private fun UndoOverNote(modifier: Modifier) {
    Text(
        LocalLang.current.weekMessage["week.msg.undo.over"], style = Gc.type.subhead, color = Gc.colors.ink,
        modifier = modifier.testTag(TodayTags.MESSAGE_NOTE).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun Eyebrow(stand: MessageStand, today: String, lang: Lang) {
    val served = stand.served
    val text = WeekMessageRules.eyebrow(served.week, served.message, today, lang)
    val rules = WeekMessageRules.eyebrowIsRules(served.week, served.message)
    Row(verticalAlignment = Alignment.Top) {
        if (rules) {
            val size = 16.dp
            Icon(GcIcons.Days, contentDescription = null, tint = Gc.colors.ink2, modifier = Modifier.padding(top = tickTop(Gc.type.footnoteStrong, size)).size(size).testTag(TodayTags.MESSAGE_EYEBROW + ".icon"))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = Gc.type.footnoteStrong, color = Gc.colors.ink2, modifier = Modifier.weight(1f).testTag(TodayTags.MESSAGE_EYEBROW))
    }
}

/** The result line: a tick drawn beside the words (never typed in them), the focus and a polite live region (look 2, "Result line"). */
@Composable
private fun MessageResultLine(text: String, focus: FocusRequester) {
    val style = Gc.type.body.copy(fontWeight = FontWeight(560))
    Row(verticalAlignment = Alignment.Top) {
        val tick = tickSize(style)
        Icon(GcIcons.Check, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.padding(top = tickTop(style, tick)).size(tick).testTag(TodayTags.MESSAGE_LINE + ".tick"))
        Spacer(Modifier.width(tickGap(6)))
        Text(
            text, style = style, color = Gc.colors.ink,
            modifier = Modifier.weight(1f).testTag(TodayTags.MESSAGE_LINE).focusRequester(focus).focusable().semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** One link left and one right (stacked at the left edge at large text); a `null` side leaves its place free. */
@Composable
private fun Links(left: @Composable () -> Unit, right: (@Composable (Modifier) -> Unit)?) {
    if (Gc.a11y.accessibilitySize) {
        Column(Modifier.fillMaxWidth()) { left(); right?.invoke(Modifier) }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            left()
            // The right link ends at the card's text edge (its own padding stands beyond it).
            right?.invoke(Modifier.offset(x = 10.dp))
        }
    }
}

/** The rows of the week, not buttons: a list with hairlines between and none after the last; each is one spoken element. */
@Composable
private fun Rows(rows: List<MessageRow>, fromRules: Boolean, modifier: Modifier, closed: Boolean) {
    val lang = LocalLang.current
    val fixed = lang.plan["workout.fixed"]
    Column(modifier.fillMaxWidth()) {
        // A hairline above the first row; one below the last only when the meals line follows.
        rows.forEachIndexed { i, row ->
            Box1dp()
            val spoken = WeekMessageRules.rowSpoken(row, fromRules, lang) + if (row.workout.fixed) ", $fixed" else ""
            Column(Modifier.fillMaxWidth().padding(vertical = 9.dp).testTag(TodayTags.MESSAGE_ROW).clearAndSetSemantics { contentDescription = spoken }) { MessageRowView(row, fromRules, lang) }
        }
        if (closed) Box1dp()
    }
}

@Composable
private fun Box1dp() {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(Gc.colors.hair))
}

@Composable
private fun MessageRowView(row: MessageRow, fromRules: Boolean, lang: Lang) {
    val title = planTitleStyle()
    val day = formatWeekdayShort(row.date, lang).replaceFirstChar(Char::uppercaseChar)
    val name = dev.opencoach.mobile.text.PlanText.workoutTitle(row.workout, lang, fromRules)
    if (Gc.a11y.accessibilitySize) {
        // Day and time on one line, the name and the intensity each on a line of their own, all at the left edge.
        Text("$day ${row.workout.start}", style = title, color = Gc.colors.ink)
        Text(name, style = title, color = Gc.colors.ink)
        IntensityLine(row.workout)
    } else {
        val density = LocalDensity.current
        // "Mon" and "Wed" are a letter longer than "Ma".
        val dayWidth = with(density) { (title.fontSize * if (lang == Lang.EN) 2.75f else 2f).toDp() }
        val timeWidth = with(density) { (title.fontSize * 3.05f).toDp() }
        Row(verticalAlignment = Alignment.Top) {
            Text(day, style = title, color = Gc.colors.ink, modifier = Modifier.widthIn(min = dayWidth))
            Text(row.workout.start, style = Gc.type.num, color = Gc.colors.ink, modifier = Modifier.widthIn(min = timeWidth))
            Text(name, style = title, color = Gc.colors.ink, modifier = Modifier.weight(1f))
        }
        // The intensity line has its own line under the row and starts at the time column, not under the name.
        IntensityLine(row.workout, Modifier.padding(start = dayWidth))
    }
}
