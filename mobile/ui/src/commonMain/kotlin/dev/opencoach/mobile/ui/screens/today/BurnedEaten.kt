package dev.opencoach.mobile.ui.screens.today

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.Burned
import dev.opencoach.mobile.text.BurnedDay
import dev.opencoach.mobile.text.BurnedMean
import dev.opencoach.mobile.text.BurnedState
import dev.opencoach.mobile.text.BurnedLog
import dev.opencoach.mobile.text.DayLog
import dev.opencoach.mobile.text.HistoryPhase
import dev.opencoach.mobile.text.LogFocus
import dev.opencoach.mobile.text.LogSaving
import dev.opencoach.mobile.text.LogSend
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.LocalGcFocusRing
import dev.opencoach.mobile.ui.components.DisclosureArrowAtFirstLine
import dev.opencoach.mobile.ui.components.spokenAs
import dev.opencoach.mobile.ui.components.gcClickable
import androidx.compose.runtime.CompositionLocalProvider
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.screens.food.Band
import dev.opencoach.mobile.ui.screens.food.Foot
import dev.opencoach.mobile.ui.screens.food.HistoryPart
import dev.opencoach.mobile.ui.screens.food.Polite
import dev.opencoach.mobile.ui.screens.food.Verb
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.TextStyleKey
import dev.opencoach.mobile.ui.theme.tabular
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Test tags of "Gegeten en verbrand" (design D98). */
internal object BurnedTags {
    const val HEADING = "burned.heading"
    const val PREV = "burned.prev"
    const val NEXT = "burned.next"
    const val LABEL = "burned.label"
    const val MEAN = "burned.mean"
    const val MEAN_LEAD = "burned.mean.lead"
    const val MEAN_TAIL = "burned.mean.tail"
    const val KEY = "burned.key"
    const val LIST = "burned.list"
    const val FOOT = "burned.foot"
    const val RETRY = "burned.retry"
    const val LOADING_TITLE = "burned.loading.title"
    const val LOADING_BLOCK = "burned.loading.block"
    const val ERROR = "burned.error"
    fun row(date: String) = "burned.row.$date"
    fun open(date: String) = "burned.open.$date"
    fun bars(date: String) = "burned.bars.$date"
    fun word(date: String) = "burned.word.$date"
    /** The number after a bar ([eaten] = above, else burned). */
    fun number(date: String, eaten: Boolean) = "burned.number.${if (eaten) "eaten" else "burned"}.$date"
    /** The line of an open day without resting and active values. */
    fun noParts(date: String) = "burned.open.noParts.$date"
    /** The bar itself ([eaten] = above, else burned); absent for a null part. */
    fun bar(date: String, eaten: Boolean) = "burned.bar.${if (eaten) "eaten" else "burned"}.$date"
    /** The eaten or burned part of a stacked row. */
    fun part(date: String, eaten: Boolean) = "burned.part.${if (eaten) "eaten" else "burned"}.$date"
    /** The first line of an open day (only with a difference). */
    fun first(date: String) = "burned.open.first.$date"
    /** Design 8: the live region with the reason (and the failure), its [i]th line, and the one button of an open day. */
    fun log(date: String) = "burned.log.$date"
    fun logLine(date: String, i: Int) = "burned.log.line.$i.$date"
    fun logButton(date: String) = "burned.log.button.$date"
    fun toFood(date: String) = "burned.toFood.$date"
    /** Label or number of the [i]th pair (resting, active) of an open day. */
    fun pair(date: String, i: Int, label: Boolean) = "burned.open.${if (label) "label" else "number"}.$i.$date"
}

/** True on a bar that is drawn open (a border, no fill: the number is not the whole day); a picture or a test cannot tell it from the semantics otherwise. */
internal val BurnedBarOpen = SemanticsPropertyKey<Boolean>("burned.barOpen")
private var SemanticsPropertyReceiver.burnedBarOpen by BurnedBarOpen

/** What a section starts with: always empty in the app; a snapshot sets it (a picture cannot tap a week or a day), like [EntranceMemory.enabled]. */
internal object BurnedSeed {
    var start: BurnedState = BurnedState()
}

/** True on a control whose focus ring is drawn (keyboard focus only, D98 R2); a test reads it, a picture cannot show a focus. */
internal val BurnedFocusRing = SemanticsPropertyKey<Boolean>("burned.focusRing")
private var SemanticsPropertyReceiver.burnedFocusRing by BurnedFocusRing

private val StateSaver = listSaver<BurnedState, String>(
    save = { listOf(it.week.orEmpty()) + it.open.sorted() },
    restore = { BurnedState(it.first().ifEmpty { null }, it.drop(1).toSet()) },
)

private fun HistoryPhase.where(): HistoryPhase = if (this == HistoryPhase.FAILED_BUSY) HistoryPhase.FAILED else this

/**
 * What Gewicht keeps for the section for one visit (design 4 "State table", "Kept in the page, above the app's error page"): the week and the
 * open days ([BurnedState], `rememberSaveable`), the last answer of this visit, the failed flag, whether the page's own read has started and
 * where focus is. It lives in [WeightPage], above `Page`, so the weight error page that replaces the column does not drop it. Leaving the page
 * drops it: the next opening is a new visit.
 */
@Stable
internal class BurnedHolder(private val state: MutableState<BurnedState>, val headingFocus: FocusRequester, kept: TargetHistory?) {
    var st: BurnedState by state
    /** The last answer of this visit (or the one the store held when the page opened): drawn while the store is Error or Loading. */
    var kept: TargetHistory? by mutableStateOf(kept)
    /** Nothing known and a read of this visit failed: the next read is the verb's busy state. */
    var failed by mutableStateOf(false)
    /** The read that opening the page starts has begun; before that an old Error is not this visit's failure. */
    var readStarted by mutableStateOf(false)
    /** The device day of the failed read (nothing known): a return on a later day reads once. */
    var failedOn: String? = null
    /** This visit tapped ‹ ›, or a day. */
    var touched = false
    /** The phase the keyboard focus is inside (the verb, a row, a week button or the heading), null = outside. */
    var focusIn: HistoryPhase? by mutableStateOf(null)

    /** A tap of the person (‹ ›, a day). */
    fun user(next: BurnedState) { touched = true; st = next }

    /**
     * The page's read: only THIS read may set the week again when it lands (design 4 R3). [before] = what the store held when it started;
     * a failed read leaves the same instance, which is no landing.
     */
    fun openingRead(scope: CoroutineScope, food: FoodStore) {
        val before = (food.history.state.value as? LoadState.Data)?.value
        readStarted = true
        food.history.reload(keepOnError = true)
        scope.launch {
            if (!food.history.awaitRead()) return@launch
            val now = (food.history.state.value as? LoadState.Data)?.value ?: return@launch
            st = st.opened(now, before, touched, focusInside = focusIn != null)
        }
    }
}

/** The hoisted state of the section, with the effects that must outlive the section's own composition (weight error page): see [BurnedHolder]. */
@Composable
internal fun rememberBurned(food: FoodStore, noGarmin: Boolean?, foodOn: Boolean = true): BurnedHolder {
    // Keyed by the store: another login's store starts empty, never with the saved week of the one before.
    val state = rememberSaveable(food, stateSaver = StateSaver) { mutableStateOf(BurnedSeed.start) }
    // A holder that starts with a week in its state (restored after the system dropped the composition, or a picture's seed) counts as
    // touched: that week was chosen, the opening read must not move it. A new visit starts empty and gets the default week.
    val holder = remember(food) {
        BurnedHolder(state, FocusRequester(), (food.history.state.value as? LoadState.Data)?.value).also { it.touched = state.value.week != null }
    }
    val history by food.history.state.collectAsState()
    LaunchedEffect(history, foodOn) {
        when (val h = history) {
            is LoadState.Data -> { holder.kept = h.value; holder.failed = false; holder.st = holder.st.landed(h.value).pruned(h.value, foodOn) }
            // Only "nothing known" is a failure; with a kept answer the section keeps drawing it.
            is LoadState.Error -> if (holder.readStarted && holder.kept == null) { holder.failed = true; holder.failedOn = food.deviceToday() }
            is LoadState.Loading -> Unit
        }
    }
    // Design 4: the mode becomes "no Garmin": week and open days are cleared (the chart shows at once); so is what a save of design 8 shows.
    LaunchedEffect(noGarmin) { if (noGarmin == true) { holder.st = holder.st.cleared(); food.dropLog() } }
    // Leaving the page ends the visit: a failure of "Ik heb alles ingevuld" is dropped, a save under way goes on and shows nothing (design 8).
    DisposableEffect(food) { onDispose { food.dropLog() } }
    // Design 4 "day changed": one re-read per RETURN to the page on a later calendar day than the last day of the answer (or than the failed
    // read); never from the state. The first resume is the opening, whose read the page starts anyway.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, food, holder) {
        var first = true
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            if (first) { first = false; return@LifecycleEventObserver }
            val now = food.history.state.value
            val answer = (now as? LoadState.Data)?.value ?: holder.kept
            val failedOn = if (answer == null && now is LoadState.Error) holder.failedOn else null
            if (Burned.dayChanged(answer, food.deviceToday(), failedOn)) food.history.reload(keepOnError = true)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return holder
}

/**
 * The history section of Gewicht (design D98 docs/design/v4/burned-eaten.md): "Gegeten en verbrand" or, when the design's section 1 says
 * so, the chart of Dagdoel unchanged. [noGarmin] = the mode is known to be without a Garmin (null: not known yet). Every decision is in
 * `dev.opencoach.mobile.text.Burned`; this draws it.
 */
@Composable
internal fun HistorySection(food: FoodStore, burned: BurnedHolder, noGarmin: Boolean?, onToFood: ((String) -> Unit)? = null) {
    val history by food.history.state.collectAsState()
    val saving by food.logSaving.collectAsState()
    val answer = (history as? LoadState.Data)?.value ?: burned.kept
    val phase = Burned.phase(history, burned.kept, burned.failed, noGarmin, burned.readStarted)
    val phaseNow by rememberUpdatedState(phase)
    // Focus that was in the section when it gave way to the chart or to the week (the verb, a row) goes to the section heading, never to the page top.
    LaunchedEffect(phase) {
        val was = burned.focusIn
        if ((phase == HistoryPhase.CHART || phase == HistoryPhase.WEEK) && was != null && was != phase) {
            burned.focusIn = null
            burned.headingFocus.requestFocus()
        }
    }
    Column(
        Modifier.fillMaxWidth().onFocusChanged { f ->
            // A focus lost because its control was removed (the phase already changed) is not the person moving on: the effect above takes it.
            val here = phaseNow.where()
            if (f.hasFocus) burned.focusIn = here else if (burned.focusIn == here) burned.focusIn = null
        },
    ) {
        when (phase) {
            HistoryPhase.LOADING -> LoadingBlocks()
            HistoryPhase.CHART_LOADING -> HistoryPart(null, false, food.today(), wide = false, headingFocus = burned.headingFocus)
            // The controls of the failed block and of the week draw their own rings (D98 R2): the shared one of `gcClickable` stays off, never two.
            HistoryPhase.FAILED, HistoryPhase.FAILED_BUSY -> CompositionLocalProvider(LocalGcFocusRing provides false) {
                FailedBlock(
                    busy = phase == HistoryPhase.FAILED_BUSY, headingFocus = burned.headingFocus, onRetry = { food.history.reload(keepOnError = true) },
                )
            }
            HistoryPhase.CHART -> HistoryPart(answer?.days, false, food.today(), wide = false, headingFocus = burned.headingFocus)
            HistoryPhase.WEEK -> if (answer != null) CompositionLocalProvider(LocalGcFocusRing provides false) {
                WeekBlock(answer, burned.st, burned::user, burned.headingFocus, food, saving, onToFood)
            }
        }
    }
}

@Composable
private fun LoadingBlocks() {
    // Nothing known and no Garmin mode known: no heading yet (it could be either), a block 23 high at 45 % width, 12, a block 336 high.
    Column(Modifier.fillMaxWidth().padding(top = 24.dp).testTag(BurnedTags.LOADING_BLOCK)) {
        Band(null, 23.dp, Modifier.fillMaxWidth(0.45f).testTag(BurnedTags.LOADING_TITLE))
        Spacer(Modifier.height(12.dp))
        Band(null, 336.dp)
    }
}

/** Keyboard focus only, never after a tap (D98 R2). */
@Composable
private fun keyboardFocus(focused: Boolean): Boolean = focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard

/** The ring of ‹ › and "Probeer opnieuw": 2 dp accent text, 2 dp from the control, radius 8; drawn here, not in the shared `Verb` or `gcClickable` (whose own ring is off in this section: `LocalGcFocusRing`). */
private fun Modifier.outerRing(show: Boolean, color: Color): Modifier =
    if (!show) this else drawWithContent {
        drawContent()
        val stroke = 2.dp.toPx()
        val edge = 2.dp.toPx() + stroke / 2
        drawRoundRect(color, Offset(-edge, -edge), Size(size.width + 2 * edge, size.height + 2 * edge), CornerRadius(8.dp.toPx()), style = Stroke(stroke))
    }

@Composable
private fun FailedBlock(busy: Boolean, headingFocus: FocusRequester, onRetry: () -> Unit) {
    val lang = LocalLang.current
    var focused by remember { mutableStateOf(false) }
    val ring = keyboardFocus(focused)
    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
        SectionHeading(lang.food["target.history"], headingFocus)
        Polite(lang.food["target.historyError"], Modifier.padding(top = 8.dp).testTag(BurnedTags.ERROR))
        // Verb busy (design 4 R4): while the read runs the verb is dimmed and disabled for speech, its click does nothing and its focus stays.
        Verb(
            lang.food["food.retry"],
            Modifier.testTag(BurnedTags.RETRY).onFocusChanged { focused = it.isFocused }.outerRing(ring, Gc.colors.accentText)
                .then(if (busy) Modifier.alpha(0.6f).semantics { disabled() } else Modifier)
                .semantics { if (ring) burnedFocusRing = true },
        ) { if (!busy) onRetry() }
    }
}

@Composable
private fun SectionHeading(text: String, focus: FocusRequester) {
    Text(
        text, style = Gc.type.takeaway, color = Gc.colors.ink,
        modifier = Modifier.testTag(BurnedTags.HEADING).focusRequester(focus).focusable().semantics { heading() },
    )
}

@Composable
private fun WeekBlock(h: TargetHistory, st: BurnedState, onUser: (BurnedState) -> Unit, headingFocus: FocusRequester, food: FoodStore, saving: LogSaving?, onToFood: ((String) -> Unit)?) {
    val lang = LocalLang.current
    val c = Gc.colors
    val stacked = Gc.a11y.accessibilitySize
    val ownLine = Burned.partsOwnLine(Gc.a11y.scale(TextStyleKey.Body))
    val monday = Burned.resolveMonday(st.week, h)
    val (prev, next) = Burned.neighbours(h, monday)
    val last = Burned.lastDate(h)
    val max = Burned.barMax(h)
    val views = Burned.weekDays(h, monday).map { Burned.dayView(lang, it, it.date == last, max, saving, foodOn = onToFood != null) }
    val mean = Burned.mean(lang, Burned.weekOf(h, monday))
    // A day that lost its burned value cannot open (it is closed here at once; the hoisted state drops it when the answer lands).
    val openNow = st.open.filter { date -> views.any { it.date == date && it.canOpen } }.toSet()

    val prevFocus = remember { ClickFocus() }
    val nextFocus = remember { ClickFocus() }
    var focusTo by remember { mutableStateOf<ClickFocus?>(null) }
    LaunchedEffect(focusTo) { focusTo?.let { it.request(); focusTo = null } }
    var focusedDay by remember { mutableStateOf<String?>(null) }
    val viewsNow by rememberUpdatedState(views)
    // Focus that was on a row that is no button any more goes to the heading, never to the page top.
    LaunchedEffect(views) {
        val date = focusedDay
        if (date != null && views.none { it.date == date && it.canOpen }) {
            focusedDay = null
            headingFocus.requestFocus()
        }
    }
    // Design 8: the button of a day's log. Focus on it stays while it is there; when a re-read took the line from the day, focus goes to the day's row
    // (the day still opens), else to the section heading.
    val rowFocus = remember { mutableMapOf<String, ClickFocus>() }
    var focusedLog by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(views) {
        val date = focusedLog ?: return@LaunchedEffect
        when (BurnedLog.focusAfter(views.firstOrNull { it.date == date })) {
            LogFocus.BUTTON -> Unit
            LogFocus.ROW -> { focusedLog = null; rowFocus[date]?.request() }
            LogFocus.HEADING -> { focusedLog = null; headingFocus.requestFocus() }
        }
    }
    val hooks = LogHooks(
        onTap = { date, sends -> food.tapLog(date, sends) },
        onFocusButton = { date, on ->
            if (on) focusedLog = date else if (focusedLog == date && viewsNow.any { it.date == date && it.log != null }) focusedLog = null
        },
        rowFocus = { date -> rowFocus.getOrPut(date) { ClickFocus() } },
        onToFood = onToFood,
    )

    fun go(target: String?, other: ClickFocus) {
        if (target == null) return
        val around = Burned.neighbours(h, target)
        focusedDay = null
        food.logWeekMoved()
        onUser(st.go(target))
        // At an end that button is gone: the focus goes to the other one.
        if ((target == prev && around.first == null) || (target == next && around.second == null)) focusTo = other
    }

    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
        SectionHeading(lang.food["burned.title"], headingFocus)
        Pager(
            // From the second largest normal text size on, the name and the dates do not fit one line of a phone: each its own line (#303).
            label = Burned.weekLabel(lang, h, monday, stacked || Gc.a11y.scale(TextStyleKey.Subheadline) >= 1.2f), spoken = FoodText.plain(Burned.weekLabel(lang, h, monday)),
            onPrev = prev?.let { { go(it, nextFocus) } }, onNext = next?.let { { go(it, prevFocus) } },
            prevLabel = lang.food["burned.prevWeek"], nextLabel = lang.food["burned.nextWeek"], prevFocus = prevFocus, nextFocus = nextFocus,
        )
        when (mean) {
            // One speech stop; the lead has its own line (22/26), the tail starts on the next one (15/21).
            is BurnedMean.Lead -> Column(
                Modifier.padding(top = 8.dp).testTag(BurnedTags.MEAN).clearAndSetSemantics { contentDescription = FoodText.plain("${mean.lead} ${mean.tail}") },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(mean.lead, style = Gc.type.title3.copy(fontWeight = FontWeight(640)), color = c.ink, modifier = Modifier.testTag(BurnedTags.MEAN_LEAD))
                Text(mean.tail, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.testTag(BurnedTags.MEAN_TAIL))
            }
            is BurnedMean.Few -> Text(mean.text, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 8.dp).testTag(BurnedTags.MEAN))
            null -> Unit
        }
        if (!stacked) Key(Modifier.padding(top = 12.dp))
        val dateTexts = remember(h, lang) { Burned.dateTexts(h, lang) }
        DayList(views, dateTexts, openNow, stacked, ownLine, hooks, onToggle = { date ->
            if (date in openNow) food.logDayClosed(date)
            onUser(st.toggle(date))
        }, onFocusDay = { date, on ->
            // A row that stopped being a button loses its focus because of that, not because the person moved on: the effect above moves it to the heading.
            if (on) focusedDay = date else if (focusedDay == date && viewsNow.any { it.date == date && it.canOpen }) focusedDay = null
        })
        Foot(lang.food["burned.foot"], Modifier.padding(top = 12.dp).testTag(BurnedTags.FOOT), soft = true)
    }
}

/** "30 nov" in a week label, and "7 – 13 dec" (one month): the parts that stay on one line. */
private val DayAndMonth = Regex("""\d+( – \d+)? \p{L}+""")

@Composable
private fun Pager(
    label: String, spoken: String, onPrev: (() -> Unit)?, onNext: (() -> Unit)?, prevLabel: String, nextLabel: String,
    prevFocus: ClickFocus, nextFocus: ClickFocus,
) {
    // At accessibility sizes the heading's two lines stand closer to each other than to the label: 8 above and below the pager keeps the
    // heading, the week label and the lead from reading as one bold block.
    val air = if (Gc.a11y.accessibilitySize) 8.dp else 0.dp
    Row(Modifier.fillMaxWidth().padding(vertical = air).heightIn(min = Gc.spacing.target), verticalAlignment = Alignment.CenterVertically) {
        PagerButton(GcIcons.ChevronLeft, prevLabel, onPrev, prevFocus, BurnedTags.PREV)
        // Drawn with its dates whole: a day never parts from its month (#303). At a large normal text size the label's two lines are higher than the
        // buttons: 6 above and below keep them off the heading (one line is lower than the buttons: nothing moves).
        val pad = if (Gc.a11y.accessibilitySize) 0.dp else 6.dp
        val ax = Gc.a11y.accessibilitySize
        val shown = remember(label, ax) { if (ax) dev.opencoach.mobile.text.TextFit.dayLabel(label) else DayAndMonth.replace(label) { it.value.replace(' ', Char(0xA0)) } }
        Text(
            shown, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink, textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).padding(vertical = pad).testTag(BurnedTags.LABEL).spokenAs(label, shown)
                .semantics { liveRegion = LiveRegionMode.Polite; contentDescription = spoken },
        )
        PagerButton(GcIcons.ChevronRight, nextLabel, onNext, nextFocus, BurnedTags.NEXT)
    }
}

/** A 44 x 44 (56 with large text) button; no callback = the end: the button is hidden and keeps its width. */
@Composable
private fun PagerButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: (() -> Unit)?, focus: ClickFocus, tag: String) {
    val size = Gc.spacing.target
    if (onClick == null) {
        Box(Modifier.size(size).testTag("$tag.gap"))
    } else {
        var focused by remember { mutableStateOf(false) }
        val ring = keyboardFocus(focused)
        Box(
            Modifier.size(size).testTag(tag).clickFocus(focus).onFocusChanged { focused = it.isFocused }.outerRing(ring, Gc.colors.accentText)
                .gcClickable(role = Role.Button, onClick = onClick)
                .clearAndSetSemantics { contentDescription = description; role = Role.Button; if (ring) burnedFocusRing = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.size(dev.opencoach.mobile.ui.components.gcIconSize(22.dp)))
        }
    }
}

/** The key: eaten above, burned below, always in this order; hidden from speech (the rows say both). */
@Composable
private fun Key(modifier: Modifier) {
    val lang = LocalLang.current
    val c = Gc.colors
    val style = Gc.type.caption.copy(fontWeight = FontWeight(400))
    Row(modifier.fillMaxWidth().testTag(BurnedTags.KEY).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 14.dp, height = 8.dp).background(c.food, RoundedCornerShape(2.dp)))
            Text(lang.food["burned.key.eaten"], style = style, color = c.ink2)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 14.dp, height = 8.dp).background(c.ink3, RoundedCornerShape(2.dp)))
            Text(lang.food["burned.key.burned"], style = style, color = c.ink2)
        }
        Text(lang.food["burned.key.unit"], style = style, color = c.ink2)
    }
}

@Composable
private fun DayList(
    views: List<BurnedDay>, dateTexts: List<String>, open: Set<String>, stacked: Boolean, ownLine: Boolean, hooks: LogHooks, onToggle: (String) -> Unit, onFocusDay: (String, Boolean) -> Unit,
) {
    val c = Gc.colors
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val dateStyle = Gc.type.subheadRegular
    // The date column is measured over ALL days of the answer and the word column is 96 (144 from 480 dp): the bars' column is as wide in every
    // week, so one length is one number (R1; acceptance 9).
    val dateW = remember(dateTexts, dateStyle, density) {
        with(density) { (dateTexts.maxOfOrNull { measurer.measure(it, dateStyle, softWrap = false, maxLines = 1).size.width } ?: 0).toDp() }
    }
    // The word column is never narrower than the widest single word of the row words in this language at this text size (R1): measured once,
    // over every word the language has, never over the words of the week on screen.
    val lang = LocalLang.current
    val strongStyle = wordStyle(true)
    val softStyle = wordStyle(false)
    val widestWord = remember(lang, strongStyle, softStyle, density) {
        with(density) {
            (Burned.wordTokens(lang).maxOfOrNull { measurer.measure(it.text, if (it.strong) strongStyle else softStyle, softWrap = false, maxLines = 1).size.width } ?: 0).toDp()
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp).testTag(BurnedTags.LIST)) {
        val wordW = Burned.wordColumn(maxWidth.value, widestWord.value).dp
        Column(Modifier.fillMaxWidth()) {
            views.forEach { v ->
                // Keyed by date: a row never inherits the open block of the row that stood there in the other week.
                key(v.date) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
                    DayRow(v, v.date in open, stacked, ownLine, dateW, wordW, hooks, { onToggle(v.date) }, { onFocusDay(v.date, it) })
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
        }
    }
}

@Composable
private fun DayRow(v: BurnedDay, open: Boolean, stacked: Boolean, ownLine: Boolean, dateW: Dp, wordW: Dp, hooks: LogHooks, onToggle: () -> Unit, onFocus: (Boolean) -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill by animateColorAsState(if (pressed && v.canOpen) c.surface else Color.Transparent, tween(if (Gc.motion.reduced) 0 else 100))
    var focused by remember { mutableStateOf(false) }
    val ring = keyboardFocus(focused)
    val state = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"]
    val rowModifier = Modifier.fillMaxWidth().testTag(BurnedTags.row(v.date))
        .background(fill)
        .then(if (v.canOpen) Modifier.clickFocus(hooks.rowFocus(v.date)).onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }.gcClickable(role = Role.Button, interactionSource = source, onClick = onToggle) else Modifier)
        .then(if (ring) Modifier.border(2.dp, c.accentText) else Modifier)
        .then(
            if (v.canOpen) Modifier.clearAndSetSemantics { contentDescription = v.spoken; role = Role.Button; stateDescription = state; if (ring) burnedFocusRing = true }
            else Modifier.clearAndSetSemantics { contentDescription = v.spoken },
        )
    Column {
        Box(rowModifier) {
            if (stacked) StackedRow(v, open, ownLine) else WideRow(v, open, dateW, wordW)
        }
        val reduced = Gc.motion.reduced
        AnimatedVisibility(
            visible = open && v.canOpen,
            enter = if (reduced) EnterTransition.None else expandVertically(tween(200, easing = LinearOutSlowInEasing)),
            exit = if (reduced) ExitTransition.None else shrinkVertically(tween(200, easing = LinearOutSlowInEasing)),
        ) {
            OpenBlock(v, if (stacked) 0.dp else dateW + 12.dp, stacked, ownLine, hooks)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Chevron(open: Boolean, canOpen: Boolean, atFirstLine: Boolean = false) {
    if (!canOpen) Spacer(Modifier.width(dev.opencoach.mobile.ui.components.gcIconSize(18.dp)))
    else if (atFirstLine) DisclosureArrowAtFirstLine(open, Gc.type.subheadRegular)
    else dev.opencoach.mobile.ui.components.DisclosureArrow(open)
}

@Composable
private fun WideRow(v: BurnedDay, open: Boolean, dateW: Dp, wordW: Dp) {
    val c = Gc.colors
    Row(Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(v.shortDate, style = Gc.type.subheadRegular, color = c.ink, softWrap = false, modifier = Modifier.width(dateW))
        Bars(v, Modifier.weight(1f))
        Text(
            v.word, textAlign = TextAlign.End, modifier = Modifier.width(wordW).testTag(BurnedTags.word(v.date)),
            style = wordStyle(v.strong),
            color = if (v.strong) c.ink else c.ink2,
        )
        Chevron(open, v.canOpen)
    }
}

/** Two lines of 16: eaten above, burned below (gap 2); a bar 9 high with the number 6 after it, 44 kept free for the number. */
@Composable
private fun Bars(v: BurnedDay, modifier: Modifier) {
    val c = Gc.colors
    BoxWithConstraints(modifier.testTag(BurnedTags.bars(v.date))) {
        val room = (maxWidth - 50.dp).coerceAtLeast(0.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BarLine(room, v.eatenPct, v.eaten, c.food, v.eatenOpen, BurnedTags.bar(v.date, true), BurnedTags.number(v.date, true))
            BarLine(room, v.burnedPct, v.burned, c.ink3, v.burnedOpen, BurnedTags.bar(v.date, false), BurnedTags.number(v.date, false))
        }
    }
}

/** A line is 16 high and grows with its number: at the largest normal text size the two numbers must not overlap. */
@Composable
private fun BarLine(room: Dp, pct: Float?, number: String, color: Color, open: Boolean, tag: String, numberTag: String) {
    Row(Modifier.heightIn(min = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (pct != null) {
            val shape = RoundedCornerShape(2.dp)
            Box(Modifier.testTag(tag).semantics { burnedBarOpen = open }.width(room * (pct / 100f)).height(9.dp).then(if (open) Modifier.border(1.5.dp, color, shape) else Modifier.background(color, shape)))
            Spacer(Modifier.width(6.dp))
        }
        Text(number, style = Gc.type.chart, color = Gc.colors.ink, softWrap = false, modifier = Modifier.testTag(numberTag))
    }
}

/** The word of a day: the two words with a difference are 15/21 640 ink, the rest 13/18 400 (footnote), tabular. */
@Composable
private fun wordStyle(strong: Boolean): TextStyle =
    if (strong) Gc.type.subhead.copy(fontWeight = FontWeight(640)).tabular() else Gc.type.footnote.tabular()

/** At AX5 a part (label and number) is two lines: inside it the line height is 1.15 x the size (design 5 R10). */
private fun TextStyle.inPart(ownLine: Boolean): TextStyle = Burned.stackGaps(ownLine).partLineHeight?.let { copy(lineHeight = fontSize * it) } ?: this

/** Stacked rows (accessibility text size): date and word, then eaten and burned; no bars; the chevron stays top right. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StackedRow(v: BurnedDay, open: Boolean, ownLine: Boolean) {
    val c = Gc.colors
    val gaps = Burned.stackGaps(ownLine)
    val part = Gc.type.subheadRegular.inPart(ownLine)
    Row(Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (ownLine) gaps.betweenParts.dp else 2.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), maxItemsInEachRow = if (ownLine) 1 else Int.MAX_VALUE) {
                Text(v.shortDate, style = Gc.type.subheadRegular, color = c.ink)
                Text(
                    v.word,
                    style = wordStyle(v.strong).inPart(ownLine),
                    color = if (v.strong) c.ink else c.ink2,
                    modifier = Modifier.testTag(BurnedTags.word(v.date)),
                )
            }
            FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(gaps.betweenParts.dp),
                maxItemsInEachRow = if (ownLine) 1 else Int.MAX_VALUE,
            ) {
                v.eatenText?.let { Text(it, style = part, color = c.ink2, modifier = Modifier.testTag(BurnedTags.part(v.date, true))) }
                v.burnedText?.let { Text(it, style = part, color = c.ink2, modifier = Modifier.testTag(BurnedTags.part(v.date, false))) }
            }
        }
        Chevron(open, v.canOpen, atFirstLine = true)
    }
}

/** An open day, from the bars' left edge: the first line (only with a difference), then resting and active, or the noParts line. */
@Composable
private fun OpenBlock(v: BurnedDay, start: Dp, stacked: Boolean, ownLine: Boolean, hooks: LogHooks) {
    val lang = LocalLang.current
    val c = Gc.colors
    val gaps = Burned.stackGaps(ownLine)
    val between = if (stacked) gaps.betweenPairs.dp else 8.dp
    Column(
        Modifier.fillMaxWidth().padding(start = start, top = if (stacked) gaps.openTop.dp else 0.dp, bottom = 12.dp).testTag(BurnedTags.open(v.date)).semantics(mergeDescendants = true) { },
        verticalArrangement = Arrangement.spacedBy(between),
    ) {
        // The day's own figures are one speech stop (merged here); the log below is its own (a live region, merging itself) and the button is a third.
        if (v.hasBurned) {
            v.first?.let { Text(it, style = Gc.type.subheadRegular.inPart(ownLine), color = c.ink, modifier = Modifier.testTag(BurnedTags.first(v.date))) }
            val parts = v.parts
            if (parts == null) {
                Text(lang.food["burned.day.noParts"], style = Gc.type.subheadRegular.inPart(ownLine), color = c.ink2, modifier = Modifier.testTag(BurnedTags.noParts(v.date)))
            } else {
                PartLine(v.date, 0, lang.food["burned.resting"], parts.first, stacked, ownLine)
                PartLine(v.date, 1, lang.food["burned.active"], parts.second, stacked, ownLine)
            }
        }
        v.log?.let { log ->
            // Not stacked: 16 under the lines above (8 of the block and 8 here), 4 between the reason and the button; a day without lines starts with
            // the reason. Stacked: the block's own gaps. The button is not in the live region's node.
            LogBlock(
                v.date, log, hooks.onTap, hooks.onFocusButton, Modifier.padding(top = if (v.hasBurned && !stacked) 8.dp else 0.dp),
                between = between, gap = if (stacked) between else 4.dp, ownLine = ownLine,
            )
        }
        // ADR 0022 F40.3: the door to that day's page in Eten, last in the open day.
        if (v.door) hooks.onToFood?.let { open ->
            GcButton(lang.food["burned.day.toFood"], { open(v.date) }, Modifier.testTag(BurnedTags.toFood(v.date)), kind = ActionKind.Plain, chevron = true)
        }
    }
}

/** What the day rows need of the log of design 8: a tap, where focus is, and the row's focus target (for focus that must leave a vanished button). */
private class LogHooks(
    val onTap: (String, LogSend) -> Unit, val onFocusButton: (String, Boolean) -> Unit, val rowFocus: (String) -> ClickFocus,
    val onToFood: ((String) -> Unit)? = null,
)

/**
 * The one button of a day's log (design 8): the same node whatever its words (confirm, missing, "Opnieuw"), so focus stays. Busy as design 4 R4: 0.6,
 * `disabled()` for speech, the click stays and does nothing. Its ring is drawn here (R2), keyboard focus only.
 */
@Composable
private fun LogButton(date: String, log: DayLog, onTap: (String, LogSend) -> Unit, onFocusButton: (String, Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val ring = keyboardFocus(focused)
    Verb(
        log.button,
        Modifier.testTag(BurnedTags.logButton(date)).onFocusChanged { focused = it.isFocused; onFocusButton(date, it.isFocused) }.outerRing(ring, Gc.colors.accentText)
            .then(if (log.busy) Modifier.alpha(0.6f).semantics { disabled() } else Modifier)
            .semantics { if (ring) burnedFocusRing = true },
        color = Gc.colors.accentText,
    ) { if (!log.busy) onTap(date, log.sends) }
}

/**
 * The reason a day gives and its one button (design 8), in "Gegeten en verbrand" and on that day's page in Eten (ADR 0022 F40). The lines
 * are a polite live region; the button is not in that node.
 */
@Composable
internal fun LogBlock(
    date: String, log: DayLog, onTap: (String, LogSend) -> Unit, onFocusButton: (String, Boolean) -> Unit, modifier: Modifier = Modifier,
    between: Dp = 4.dp, gap: Dp = 4.dp, ownLine: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        Column(Modifier.testTag(BurnedTags.log(date)).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(between)) {
            log.lines.forEachIndexed { i, line ->
                // The failure of a save is a line of its own in the reason's style at weight 560.
                val style = if (i == 1) Gc.type.subhead.inPart(ownLine).copy(fontWeight = FontWeight(560)) else Gc.type.subheadRegular.inPart(ownLine)
                Text(line, style = style, color = Gc.colors.ink, modifier = Modifier.testTag(BurnedTags.logLine(date, i)))
            }
        }
        LogButton(date, log, onTap, onFocusButton)
    }
}

@Composable
private fun PartLine(date: String, i: Int, label: String, number: String, stacked: Boolean, ownLine: Boolean) {
    val c = Gc.colors
    val numberStyle = Gc.type.subhead.copy(fontWeight = FontWeight(640)).tabular()
    val labelTag = Modifier.testTag(BurnedTags.pair(date, i, true))
    val numberTag = Modifier.testTag(BurnedTags.pair(date, i, false))
    if (stacked) {
        // Label and number stand together (gap 0); the pairs stand apart (the gap of the block).
        Column {
            Text(label, style = Gc.type.subheadRegular.inPart(ownLine), color = c.ink2, modifier = labelTag)
            Text(number, style = numberStyle.inPart(ownLine), color = c.ink, modifier = numberTag)
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Text(label, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.weight(1f).then(labelTag))
            Text(number, style = numberStyle, color = c.ink, textAlign = TextAlign.End, modifier = numberTag)
        }
    }
}
