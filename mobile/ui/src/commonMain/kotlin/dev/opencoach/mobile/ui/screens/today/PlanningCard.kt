package dev.opencoach.mobile.ui.screens.today

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.planning
import dev.opencoach.mobile.state.FunctionsStore
import dev.opencoach.mobile.state.PlanningTap
import dev.opencoach.mobile.state.PlanningTapState
import dev.opencoach.mobile.text.PlanningRules
import dev.opencoach.mobile.text.PlanningSeen
import dev.opencoach.mobile.text.SeenParts
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalTextFocus
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.screens.strength.TextAction
import dev.opencoach.mobile.ui.theme.Gc
import kotlinx.coroutines.delay

/**
 * ADR 0051 step 1, look (b): the one question about help with planning on Vandaag, in the next-step place. What it decides lives in
 * [PlanningRules] (content tests); this file holds the state of one visit and draws it.
 *
 * Latched: the card is drawn from the moment it is wanted and nothing ranks above it (H10); once drawn it stays for the visit, a change proposal that
 * arrives meanwhile waits for the next visit. It is wanted only from a server answer read TODAY in this run (H11), never from a cached view. A card
 * state lives for one visit AND one local day: the app coming to the front on a later day starts a new one (never while it is in front: H8).
 */
internal class PlanningCardState(val tapAtStart: Long?, val madeOn: String) {
    var latched by mutableStateOf(false)
    /** The saved answer on show as the result line (null = the question is on show). */
    var said by mutableStateOf<PlanningTap?>(null)
    var editing by mutableStateOf(false)
    var first by mutableStateOf<Boolean?>(null)
    var swaps by mutableIntStateOf(0)
    /** The local day of the last tap of this card: a card tapped today is not started over by coming back to the front today (its result stays). */
    var tapDay: String? = null
    /** An answer given in Functies settled during this visit: what the card says (or asks) is no longer true, so it is not drawn for the rest of the visit. */
    var gone by mutableStateOf(false)
    /** False for [SWAP_REST_MS] after a control took another's place: a double tap never reaches the new one (M9). */
    var settled by mutableStateOf(true)
    var settledN = 0L
    var reported = false
    var resent = false
    /** The Friday of the weekend the card was drawn in: a card seen only after Sunday midnight still counts for that weekend (H8). */
    var drawnFriday: String? = null
    val seen = SeenParts(3)
    val inside = mutableStateListOf(false, false, false)

    // The focus: a late answer takes it only when it is still in the card or nowhere (never while the person works elsewhere).
    var focusIn = false
    var focusAway = false
    var inCard = false
    var swapPending = false

    fun swap() { swapPending = true; swaps += 1 }
}

/**
 * The card for this visit, or null when none is drawn. [higher]: a change proposal exists (it ranks above, also while the open check-in hides it).
 * [weekPending]: the first read of the week has not ended (a proposal may still come, H10: failed reads count as ended).
 */
@Composable
internal fun rememberPlanningCard(
    functions: FunctionsStore?, visit: Int, higher: Boolean, weekPending: Boolean, atTop: Boolean, onScreen: Boolean, page: PageFocus, onOpenWeek: () -> Unit,
): (@Composable () -> Unit)? {
    if (functions == null) return null
    val live by functions.live.collectAsState()
    val tap by functions.planningTap.collectAsState()
    val today = functions.today()
    val friday = PlanningRules.weekendFriday(today)
    val isLive = PlanningRules.isLive(live?.day, today)
    val view = live?.view
    val kept = functions.keptFriday()
    val wanted = PlanningRules.wanted(view, isLive, friday, kept)
    // A new state per visit and per later local day: the app coming to the front on a day after the one the state was made on starts over.
    var epoch by remember(functions, visit) { mutableIntStateOf(0) }
    val st = remember(functions, visit, epoch) { PlanningCardState(functions.planningTap.value?.n, functions.today()) }
    val current by rememberUpdatedState(st)
    val front = rememberInFront { val d = functions.today(); if (d != current.madeOn && d != current.tapDay) epoch += 1 }
    // A tap of this card; one given in Functies (the switch) is not the card's (it never takes the focus from there, nor swaps the card).
    val tapped = tap?.let { it.n != st.tapAtStart && !it.viaSwitch } == true
    // Nothing is drawn while a tap of an earlier visit is still saving: its answer decides whether the question is asked at all.
    val waiting = weekPending || (tap?.state == PlanningTapState.SAVING && !tapped)
    // An answer from the switch in Functies that settled in this visit makes the card untrue (it asked, or said what the other answer meant): gone for the visit.
    val switched = tap?.let { it.n != st.tapAtStart && it.viaSwitch && it.state == PlanningTapState.DONE } == true
    LaunchedEffect(st, switched) { if (switched) st.gone = true }
    val drawn = !(st.gone || switched) &&
        (if (st.latched) PlanningRules.stays(true, wanted, tapped, atTop) else PlanningRules.latch(false, wanted, higher, waiting))
    // The latch follows what is drawn, per state: a card that has gone does not come back with a scroll, and a new visit's card starts latched.
    LaunchedEffect(st, drawn) {
        st.latched = drawn
        if (drawn && st.drawnFriday == null) st.drawnFriday = friday
    }
    // H9: a report of an earlier weekend was lost and the server still says "never answered": the same Friday again, once per visit, on any day.
    val never = PlanningRules.neverAnswered(view, isLive)
    LaunchedEffect(st, never, friday, live?.seq) {
        PlanningRules.resend(kept, friday, never, st.resent)?.let { st.resent = true; functions.sendAsked(it) }
    }
    // The newest tap settled: its answer is the result line, in place of the question.
    LaunchedEffect(tap) {
        val t = tap ?: return@LaunchedEffect
        if (tapped && t.state == PlanningTapState.DONE && t.n != st.settledN) {
            st.settledN = t.n
            st.said = t
            st.editing = false
            st.swap()
        }
    }
    LaunchedEffect(st.swaps) {
        if (st.swaps > 0) {
            st.settled = false
            delay(SWAP_REST_MS)
            st.settled = true
        }
    }
    if (!drawn) return null
    return { PlanningCard(functions, st, tap.takeIf { tapped }, st.drawnFriday ?: friday, front && onScreen, page, onOpenWeek) }
}

/** True while the app is in front; [onResume] runs when it comes to the front (the card starts over on a later local day). */
@Composable
internal fun rememberInFront(onResume: () -> Unit): Boolean {
    val owner = LocalLifecycleOwner.current
    val resumed by rememberUpdatedState(onResume)
    var front by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) { front = true; resumed() } else if (event == Lifecycle.Event.ON_PAUSE) front = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return front
}

/**
 * The two answers: side by side at their own width while both fit on one line; otherwise (or [stacked]) under each other, both the full width
 * (system.md: two buttons of a bar under each other stand at the same width; a wrapped row would give the longer one more).
 */
@Composable
internal fun AnswerButtons(modifier: Modifier, stacked: Boolean, content: @Composable () -> Unit) {
    val gap = Gc.spacing.s8
    Layout(content, modifier.fillMaxWidth()) { measurables, c ->
        val gapPx = gap.roundToPx()
        val natural = measurables.map { it.maxIntrinsicWidth(c.maxHeight) }
        val side = !stacked && natural.sum() + gapPx * (measurables.size - 1) <= c.maxWidth
        if (side) {
            val placeables = measurables.mapIndexed { i, m -> m.measure(Constraints(minWidth = natural[i], maxWidth = natural[i])) }
            val h = placeables.maxOf { it.height }
            layout(c.maxWidth, h) {
                var x = 0
                placeables.forEach { p -> p.placeRelative(x, (h - p.height) / 2); x += p.width + gapPx }
            }
        } else {
            val placeables = measurables.map { it.measure(Constraints(minWidth = c.maxWidth, maxWidth = c.maxWidth)) }
            layout(c.maxWidth, placeables.sumOf { it.height } + gapPx * (placeables.size - 1)) {
                var y = 0
                placeables.forEach { p -> p.placeRelative(0, y); y += p.height + gapPx }
            }
        }
    }
}

/**
 * A button of the question. [marked]: one of the two answers is on show as the stored or the tapped one (while saving, and after "Wijzig" until a new tap);
 * [chosen] is then this button: its own 2 dp ink edge (`GcButton(chosen)`, the keyboard ring stands inside it, both show) and "selected" for VoiceOver, as
 * the web card. The edge takes no room, and there is no tick: a tick would widen the button, and the choice between beside and under each other must not
 * depend on the mark.
 */
@Composable
private fun AnswerButton(text: String, chosen: Boolean, marked: Boolean, onClick: () -> Unit, modifier: Modifier) {
    GcButton(text, onClick, modifier.then(if (marked) Modifier.semantics { selected = chosen } else Modifier), kind = ActionKind.Secondary, chosen = chosen)
}

@Composable
private fun PlanningCard(
    functions: FunctionsStore, st: PlanningCardState, tap: PlanningTap?, friday: String?, inFront: Boolean, page: PageFocus, onOpenWeek: () -> Unit,
) {
    val lang = LocalLang.current
    val w = lang.planning
    val o = lang.onboarding
    val c = Gc.colors
    val said = st.said
    val showQuestion = said == null || st.editing
    val failed = tap?.state == PlanningTapState.FAILED
    val saving = tap?.state == PlanningTapState.SAVING
    val yesFocus = remember { ClickFocus() }
    val noFocus = remember { ClickFocus() }
    val changeFocus = remember { ClickFocus() }
    val lineFocus = remember { FocusRequester() }
    val textFocus = LocalTextFocus.current

    // H8: each part (the question line, both buttons) completely inside the visible page for one second, with the app in front.
    val density = LocalDensity.current
    val coveredPx = with(density) { (LocalBottomClearance.current - 16.dp).coerceAtLeast(0.dp).toPx() }
    for (i in 0..2) {
        val running = PlanningSeen.running(showQuestion && !saving && st.inside[i], inFront)
        LaunchedEffect(i, running) {
            if (running && !st.seen.isDone(i)) {
                delay(PlanningSeen.SEEN_MS)
                if (st.seen.complete(i) && !st.reported && friday != null) {
                    st.reported = true
                    functions.reportAsked(friday)
                }
            }
        }
    }
    fun part(i: Int): Modifier = Modifier.onGloballyPositioned {
        val root = it.findRootCoordinates()
        // boundsInRoot is CLIPPED by the page's scroll area: a part cut at an edge is shorter than itself, so it is not completely inside.
        val b = it.boundsInRoot()
        st.inside[i] = it.isAttached && PlanningSeen.inside(b.top, b.bottom, 0f, root.size.height.toFloat(), coveredPx, it.size.height.toFloat())
    }

    // The line has replaced the question and takes the focus; "Wijzig" brings it back to the button tapped first. An answer that lands late moves
    // nothing when the person has gone to work elsewhere (the focus left the card for something else).
    LaunchedEffect(st.swaps, st.editing) {
        if (st.swaps == 0) return@LaunchedEffect
        withFrameNanos { }
        // Elsewhere: the focus left the card, or something else on the page has it (a tap by finger gives a button no focus: the card never had it).
        val away = !st.editing && (st.focusAway || (page.held && !st.inCard) || textFocus?.typing == true)
        st.swapPending = false
        if (away) return@LaunchedEffect
        try {
            if (st.editing) (if (st.first == false) noFocus else yesFocus).request() else lineFocus.requestFocus()
        } catch (_: IllegalStateException) {
            // not on screen (yet): VoiceOver stays where it was
        }
    }

    // A failed tap that cost the focus gives it to its own button ([PageFocus]).
    LaunchedEffect(tap?.n, failed) {
        if (!failed) return@LaunchedEffect
        withFrameNanos { }
        if (!page.owed()) return@LaunchedEffect
        try {
            (if (!showQuestion) changeFocus else if (tap.on) yesFocus else noFocus).request()
        } catch (_: IllegalStateException) {
            // not on screen (yet)
        }
    }

    val focusManager = LocalFocusManager.current
    val choose: (Boolean) -> Unit = { on ->
        // Both answers are out of reach while one is being saved (the tapped one shows chosen); a failed save gives them back.
        if (st.settled && !saving) {
            page.tapped(st.inCard, textFocus?.typing == true) { focusManager.clearFocus() }
            st.focusAway = false
            if (st.first == null) st.first = on
            st.tapDay = functions.today()
            functions.savePlanning(on)
        }
    }
    val ax = Gc.a11y.accessibilitySize
    Panel(
        Modifier.testTag(TodayTags.PLANNING).onFocusChanged { f ->
            st.inCard = f.hasFocus
            if (f.hasFocus) { st.focusIn = true; st.focusAway = false } else if (st.focusIn && !st.swapPending) st.focusAway = true
        },
        padding = false,
    ) {
        // The panel's padding, but less below the links of the result line: their own 8 dp stand there as well (designer B1).
        val edge = Gc.spacing.panel
        Column(Modifier.padding(start = edge, top = edge, end = edge, bottom = if (showQuestion) edge else Gc.spacing.s4)) {
        if (showQuestion) {
            Text(
                w["planning.question"], style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = c.ink,
                modifier = part(0).testTag(TodayTags.PLANNING_QUESTION).semantics { heading() },
            )
            Text(w["planning.once.body"], style = Gc.type.body, color = c.ink, modifier = Modifier.padding(top = 4.dp).testTag(TodayTags.PLANNING_BODY))
            // The marked answer: the tapped one while it is saved; the stored one after "Wijzig" until a new tap (a failed save marks nothing).
            val mark: Boolean? = if (saving) tap.on else if (st.editing && !failed) said?.on else null
            AnswerButtons(Modifier.padding(top = 12.dp), stacked = ax) {
                AnswerButton(w["planning.yes"], mark == true, mark != null, { choose(true) }, Modifier.then(part(1)).clickFocus(yesFocus).testTag(TodayTags.PLANNING_YES))
                AnswerButton(w["planning.no"], mark == false, mark != null, { choose(false) }, Modifier.then(part(2)).clickFocus(noFocus).testTag(TodayTags.PLANNING_NO))
            }
            if (failed) FailedLine(tap, functions, st, Modifier.padding(top = 8.dp)) { (if (tap.on) yesFocus else noFocus).request() }
            // After a failed save the failed line stands above: the foot comes straight under it (designer B2).
            Text(w["planning.once.foot"], style = Gc.type.footnote, color = c.ink3, modifier = Modifier.padding(top = if (failed) 0.dp else 8.dp).testTag(TodayTags.PLANNING_FOOT))
        } else {
            // At an accessibility size the plain space stands (a no-break one broke inside the time at 320 wide); TextFit binds "rond 18:00" where it fits.
            val line = PlanningRules.cardLine(said.line ?: dev.opencoach.mobile.text.PlanningLine.OFF, lang, plain = ax)
            // The look draws a tick before the line (M5), as the check-in's own lines do: drawn beside the text, never typed in it, so the words hang beside
            // the tick and VoiceOver reads them as they are (#293). The line keeps the focus and the live region.
            val style = Gc.type.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(560))
            Row(verticalAlignment = Alignment.Top) {
                val tick = tickSize(style)
                Icon(GcIcons.Check, contentDescription = null, tint = c.ink, modifier = Modifier.padding(top = tickTop(style, tick)).size(tick).testTag(TodayTags.PLANNING_LINE + ".tick"))
                Spacer(Modifier.width(tickGap(6)))
                Text(
                    line, style = style, color = c.ink,
                    modifier = Modifier.weight(1f).testTag(TodayTags.PLANNING_LINE).focusRequester(lineFocus).focusable().semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (failed) FailedLine(tap, functions, st, Modifier.padding(top = 4.dp)) { changeFocus.request() }
            val now: @Composable () -> Unit = {
                // The "›" is the button's own chevron, not a character of the words VoiceOver reads.
                GcButton(w["planning.once.now"], { if (st.settled) onOpenWeek() }, Modifier.testTag(TodayTags.PLANNING_NOW), kind = ActionKind.Plain, flush = true, chevron = true)
            }
            val change: @Composable () -> Unit = {
                GcButton(
                    if (said.on) w["planning.once.undo"] else w["planning.once.change"],
                    {
                        if (st.settled && !saving) {
                            if (said.on) choose(false) else { st.editing = true; st.swap() }
                        }
                    },
                    // "Toch niet" ends at the card's text edge (its own 10 dp padding stands beyond it); "Wijzig" alone starts on it (designer A4, B3).
                    Modifier.then(if (said.on && !ax) Modifier.offset(x = 10.dp) else Modifier).testTag(TodayTags.PLANNING_CHANGE).clickFocus(changeFocus),
                    kind = ActionKind.Plain, flush = ax || !said.on,
                )
            }
            if (ax) {
                Column(Modifier.fillMaxWidth()) { if (said.on) now(); change() }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (said.on) Arrangement.SpaceBetween else Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
                    if (said.on) now()
                    change()
                }
            }
        }
        }
    }
}

/** "Niet opgeslagen. Opnieuw": [focus] runs first, as the retry starts, because the button goes with it (the focus stays in the card). */
@Composable
private fun FailedLine(tap: PlanningTap, functions: FunctionsStore, st: PlanningCardState, modifier: Modifier, focus: () -> Unit) {
    val lang = LocalLang.current
    val o = lang.onboarding
    if (tap.demo) {
        Text(lang.forms["err.DEMO_READ_ONLY"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = modifier.testTag(TodayTags.PLANNING_FAILED).semantics { liveRegion = LiveRegionMode.Polite })
    } else {
        dev.opencoach.mobile.ui.components.FailedRetry(o["fn.saveFailed"], modifier.testTag(TodayTags.PLANNING_FAILED), style = Gc.type.subhead) { flush ->
            TextAction(o["fn.retry"], { if (st.settled) { st.tapDay = functions.today(); focus(); functions.retryPlanning() } }, style = Gc.type.subhead, flush = flush, modifier = Modifier.testTag(TodayTags.PLANNING_RETRY))
        }
    }
}
