package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.MealFocusTarget
import dev.opencoach.mobile.state.MealFrom
import dev.opencoach.mobile.state.MealNotice
import dev.opencoach.mobile.state.MealPage
import dev.opencoach.mobile.state.MealStack
import dev.opencoach.mobile.text.DoorView
import dev.opencoach.mobile.text.FixedMealItems
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.SavedMealText
import dev.opencoach.mobile.text.known
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcSearchField
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.probeLayout
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.theme.Gc

// "Mijn maaltijden" in the add flow (docs/design/v4/saved-meals.md D97 3-4): the door on the root, the list page, the group in Zoeken. Every decision (which
// rows, the filter, the order, the lines) is `SavedMealText` / `SavedMealFlow` in :shared; these composables only draw it. One composable per page
// (`SavedMealsList`, `SavedMealLogStep`, `SavedMealChangePage`) so that a native page can host it: `inline` draws the page's own heading and
// "‹" verb (the docked panel, the Compose chrome); a native page has the bar for both.

/** Test tags of the saved-meals pages. */
object MealTags {
    const val DOOR = "food.meals.door"
    const val LIST = "food.meals.list"
    const val HEADING = "food.meals.heading"
    const val FILTER = "food.meals.filter"
    const val NOTICE = "food.meals.notice"
    /** The result line of a saved meal that was just logged, at the root. */
    const val RESULT = "food.meals.result"
    /** The docked panel's root title (it takes focus when the list closed by itself). */
    const val ROOT_TITLE = "food.meals.rootTitle"
    const val LOAD_ERROR = "food.meals.loadError"
    const val RETRY = "food.meals.retry"
    const val NO_MATCH = "food.meals.noMatch"
    const val GROUP = "food.meals.group"
    const val GROUP_RULE = "food.meals.groupRule"
    const val BACK = "food.meals.back"
    fun row(id: Long) = "food.meals.row.$id"
    fun plus(id: Long) = "food.meals.plus.$id"
    fun found(id: Long) = "food.meals.found.$id"
}

/** The polite line at the top of the list or the root: `food.deleted` with a check mark, or an error line. It takes focus when it is new. */
@Composable
internal fun MealNoticeLine(notice: MealNotice, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(notice.seq) { runCatching { focus.requestFocus() } }
    val text = if (notice.error) lang.food[notice.key] else "✓ " + FoodText.w(lang, notice.key, "name" to (notice.name ?: ""))
    Polite(text, modifier.testTag(MealTags.NOTICE).focusRequester(focus).focusable())
}

/** At the root of the add flow, when the list page closed with no meal left: the notice stands here (D97 3 `LIST, 0 meals`). */
@Composable
internal fun MealsRootNotice(add: FoodAddStore) {
    val notice by add.meals.notice.collectAsState()
    notice?.let { MealNoticeLine(it) }
}

/** D97 3: "Mijn maaltijden  4 ›", above the methods; none while the list is unknown, unsupported or empty. Spoken "Mijn maaltijden, 4", a button. */
@Composable
internal fun MealsDoor(add: FoodAddStore) {
    val lang = LocalLang.current
    val door by add.meals.door.collectAsState()
    val spoken = SavedMealText.doorSpoken(door, lang) ?: return
    val c = Gc.colors
    val tail = when (val d = door) {
        is DoorView.Count -> d.n.toString()
        DoorView.Unavailable -> lang.food["food.row.unavailable"]
        DoorView.None -> ""
    }
    // A back from the list lands here: the docked panel has no bar to move focus (review S6).
    val ask by add.meals.focusAsk.collectAsState()
    val doorFocus = remember { ClickFocus() }
    val behind = LocalBehindSheet.current
    LaunchedEffect(ask?.seq) {
        val a = ask
        if (!behind && a?.target == MealFocusTarget.DOOR) { withFrameNanos { }; runCatching { doorFocus.request() }; add.meals.focusTaken(a.seq) }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clickFocus(doorFocus).gcClickable(role = Role.Button) { add.meals.openList() }
            .clearAndSetSemantics { contentDescription = spoken; role = Role.Button; testTag = MealTags.DOOR },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // At an accessibility size the tail ("niet geladen") goes under the title, so it never squeezes the title to a few letters a line.
        if (Gc.a11y.accessibilitySize) Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(lang.food["food.meals.title"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink)
            if (tail.isNotEmpty()) Text(tail, style = entryNum(), color = c.ink2)
        } else {
            Text(lang.food["food.meals.title"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink, modifier = Modifier.weight(1f))
            Text(tail, style = entryNum(), color = c.ink2)
        }
        Text("›", style = Gc.type.takeaway, color = c.ink3)
    }
}

/** The pages of the flow that are not the root: the list, the log step and the change page. Nothing for the root. */
@Composable
internal fun MealPagesContent(add: FoodAddStore, food: FoodStore, page: MealPage, inline: Boolean, onDone: () -> Unit) {
    when (page) {
        MealPage.Root -> Unit
        MealPage.Browse -> SavedMealsList(add, food, inline)
        is MealPage.Detail -> SavedMealLogStep(add, page, inline, onDone)
        is MealPage.Change -> SavedMealChangePage(add, page, inline)
    }
}

/** What a stack page of the shell showed last: a page whose pop is still animating has left the store's state and keeps its content until it is gone. */
private class HeldMealPages {
    var detail: MealPage.Detail? = null
    var change: MealPage.Change? = null
}

/**
 * One page of the shell's native stack (`food-meals`, `food-meal`, `food-meal-change`; D97 3). Each page of the stack is its own composition, so each draws its OWN
 * page and not the store's current one: the list under the log step stays the list while the log step is on top (and while an edge swipe reveals it).
 * The log step and the change page register their form for the bar (title, commit) as long as they are composed.
 */
@Composable
fun MealPageRoute(add: FoodAddStore, food: FoodStore, key: String, onDone: () -> Unit = {}) {
    val page by add.meals.page.collectAsState()
    val held = remember { HeldMealPages() }
    MealStack.detailOf(page)?.let { held.detail = it }
    (page as? MealPage.Change)?.let { held.change = it }
    dev.opencoach.mobile.ui.Page(maxWidth = 580.dp) {
        when (key) {
            "food-meals" -> SavedMealsList(add, food, inline = false)
            "food-meal" -> held.detail?.let { SavedMealLogStep(add, it, inline = false, onDone = onDone) }
            "food-meal-change" -> held.change?.let { SavedMealChangePage(add, it, inline = false) }
        }
    }
}

/**
 * A nutrition line ("618 kcal · eiwit 21 g · …"): one line of text where it fits; at an accessibility size [head] (if any) over one part per line, so a number
 * never breaks over two lines ("koolhydraten 6 / 5 g" reads as 6). Spoken as the whole [line] either way; [live] announces it politely. [tag] is the one node's tag.
 */
@Composable
internal fun PartsText(
    line: String, parts: List<String>, head: String?, style: androidx.compose.ui.text.TextStyle, color: androidx.compose.ui.graphics.Color,
    tag: String, modifier: Modifier = Modifier, live: Boolean = false,
) {
    val spoken = FoodText.plain(line)
    if (Gc.a11y.accessibilitySize && parts.isNotEmpty()) {
        Column(modifier.clearAndSetSemantics { contentDescription = spoken; testTag = tag; if (live) liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }, verticalArrangement = PartGap) {
            head?.let { Text(it, style = style, color = color) }
            parts.forEach { Text(FixedMealItems.stacked(it), style = partStyle(style), color = color) }
        }
    } else Text(
        line, style = style, color = color,
        modifier = modifier.semantics { testTag = tag; contentDescription = spoken; if (live) liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
    )
}

/**
 * A line of parts for an accessibility size: every part of [parts] on its own line and no " · " (#312: next to "Zwaar" and "90 min" there is no
 * room for the dot, which then stood alone on a line or split a word). Spoken as the whole line, [spoken]. [name] is what a test's probe calls part `n`: "name:n".
 */
@Composable
internal fun StackedParts(
    parts: List<androidx.compose.ui.text.AnnotatedString>, spoken: String, name: String,
    style: androidx.compose.ui.text.TextStyle, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier,
) = Column(modifier.clearAndSetSemantics { contentDescription = spoken }) {
    parts.forEachIndexed { i, part -> Text(part, style = partStyle(style), color = color, onTextLayout = probeLayout("$name:$i")) }
}

/** Parts under each other: a part that wraps ("koolhydraten / 38 g") holds together, tighter inside than to the next part, so its number is not read with that one. */
internal fun partStyle(style: androidx.compose.ui.text.TextStyle): androidx.compose.ui.text.TextStyle = style.copy(lineHeight = 1.15.em)
internal val PartGap = Arrangement.spacedBy(8.dp)

/** Annuleren | the commit capsule on one row; at an accessibility size they stack, the commit on top, so no word breaks inside a button. */
@Composable
internal fun MealButtons(cancel: @Composable (Modifier) -> Unit, commit: @Composable (Modifier) -> Unit) {
    if (Gc.a11y.accessibilitySize) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        commit(Modifier.fillMaxWidth())
        cancel(Modifier.fillMaxWidth())
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        cancel(Modifier.weight(1f))
        commit(Modifier.weight(1f))
    }
}

/** The page's own heading and its "‹" verb: only where there is no native bar (the docked panel, the Compose chrome). */
@Composable
internal fun MealPageHead(back: String, title: String, onBack: () -> Unit, headingFocus: Int = 0) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(headingFocus) { if (headingFocus > 0) runCatching { focus.requestFocus() } }
    Verb("‹ $back", Modifier.testTag(MealTags.BACK), spoken = back, onClick = onBack)
    Text(title, style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.testTag(MealTags.HEADING).focusRequester(focus).focusable().semantics { heading() })
}

/** The list page (D97 3): the filter above 8 meals, the meal of the day, every meal as a recent row with its "+". */
@Composable
fun SavedMealsList(add: FoodAddStore, food: FoodStore, inline: Boolean) {
    val lang = LocalLang.current
    val flow = add.meals
    val state by flow.store.state.collectAsState()
    val loading by flow.store.loading.collectAsState()
    val view by flow.list.collectAsState()
    val filter by flow.filter.collectAsState()
    val notice by flow.notice.collectAsState()
    val headingFocus by flow.headingFocus.collectAsState()
    val slot by add.recentSlot.collectAsState()
    val missing by add.recentSlotMissing.collectAsState()
    val asks by add.recentSlotAsks.collectAsState()
    val plusBusy by flow.plusBusy.collectAsState()
    val failed by flow.plusFailed.collectAsState()
    // Docked: the page's heading takes focus when it opens, the row she came from when she comes back (review S6; a native page has the bar for it).
    val ask by flow.focusAsk.collectAsState()
    val headingAsk = ask?.takeIf { it.target == MealFocusTarget.HEADING }?.seq ?: 0
    Column(Modifier.fillMaxWidth().testTag(MealTags.LIST), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (inline) MealPageHead(lang.food["food.add.title"], lang.food["food.meals.title"], { flow.back() }, headingFocus + headingAsk)
        notice?.let { MealNoticeLine(it) }
        if (state.known == null) {
            // FAILED with nothing known: the load error and the retry (a spinner in it, focus stays).
            Polite(lang.food["food.meals.loadError"], Modifier.testTag(MealTags.LOAD_ERROR))
            GcButton(lang.food["food.retry"], { flow.retryList() }, Modifier.testTag(MealTags.RETRY), busy = loading)
            return@Column
        }
        if (view.filterShown) GcSearchField(flow.filter, flow::setFilter, {}, lang.food["food.meals.filter"], Modifier.testTag(MealTags.FILTER), glyph = false)
        RecentSlotMenu(slot, missing, asks, add::pickRecentSlot)
        if (view.noMatch) Polite(FoodText.w(lang, "food.search.none", "q" to filter), Modifier.testTag(MealTags.NO_MATCH))
        Column {
            view.rows.forEach { meal ->
                val rowFocus = remember(meal.id) { ClickFocus() }
                LaunchedEffect(ask?.seq) {
                    // One frame later: the page that just left (its focused node is removed in this frame) must not take the focus back.
                    val a = ask
                    if (inline && a?.target == MealFocusTarget.LIST_ROW && a.mealId == meal.id) { withFrameNanos { }; runCatching { rowFocus.request() }; flow.focusTaken(a.seq) }
                }
                RecentRow(
                    meal.name, SavedMealText.rowLine(meal, lang), SavedMealText.rowSpoken(meal, lang),
                    RecentPlus(SavedMealText.plusSpoken(meal, lang), plusBusy == meal.id, meal.id in failed, { flow.plus(meal.id) }, MealTags.plus(meal.id)),
                    bodyTag = MealTags.row(meal.id), tabular = true, focus = rowFocus,
                ) { flow.openMeal(meal.id, MealFrom.LIST) }
            }
        }
    }
}

/**
 * D97 3 "In Zoeken": from 2 typed characters the matching saved meals (at most 5) above "Eigen producten": heading `food.meals.title`, a row with › to the
 * log step and no "+" (no picker in sight), then a hairline that sets them apart from what comes under them. Back returns to Zoeken with the text.
 */
@Composable
internal fun MealsSearchGroup(add: FoodAddStore, query: String) {
    val lang = LocalLang.current
    val state by add.meals.store.state.collectAsState()
    val rows = remember(state, query) { add.meals.searchRows(query) }
    if (rows.isEmpty()) return
    // A back from a meal opened here returns to this row (docked: no bar moves focus; review S6).
    val ask by add.meals.focusAsk.collectAsState()
    val behind = LocalBehindSheet.current
    Column(Modifier.fillMaxWidth().testTag(MealTags.GROUP)) {
        Text(lang.food["food.meals.title"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp).semantics { heading() })
        rows.forEach { m ->
            val rowFocus = remember(m.id) { ClickFocus() }
            LaunchedEffect(ask?.seq) {
                val a = ask
                if (!behind && a?.target == MealFocusTarget.FOUND_ROW && a.mealId == m.id) { withFrameNanos { }; runCatching { rowFocus.request() }; add.meals.focusTaken(a.seq) }
            }
            PickRow(m.name, SavedMealText.rowLine(m, lang), SavedMealText.rowSpoken(m, lang), MealTags.found(m.id), rowFocus) { add.meals.openMeal(m.id, MealFrom.SEARCH) }
        }
    }
    // A clear break between her meals and what Open Food Facts (or her own products) answers under them.
    Hairline(Modifier.testTag(MealTags.GROUP_RULE))
}

// ---- the log step (D97 4) ----

object MealLogTags {
    const val STEP = "food.meals.log"
    const val TITLE = "food.meals.log.title"
    const val STEPPER = "food.meals.log.portions"
    const val PREVIEW = "food.meals.log.preview"
    const val CHANGED = "food.meals.log.changed"
    const val FAILED = "food.meals.log.failed"
    const val ADD = "food.meals.log.add"
    const val CANCEL = "food.meals.log.cancel"
    const val ITEMS = "food.meals.log.items"
    const val CHANGE = "food.meals.log.change"
    fun item(id: Long) = "food.meals.log.item.$id"
}

private val ITEM_AMOUNT_COLUMN = 84.dp
private val ITEM_KCAL_COLUMN = 80.dp

/**
 * The log step (D97 4): the meal's name, Porties (half steps), the meal of the day, the live preview, Toevoegen, and under them the items as they will land
 * (plain rows, one stop each) with the quiet verb "Maaltijd aanpassen". [inline] adds the "‹" verb and Annuleren | Toevoegen; a native page has the bar's.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SavedMealLogStep(add: FoodAddStore, page: MealPage.Detail, inline: Boolean, onDone: () -> Unit) {
    val lang = LocalLang.current
    val form = page.form
    val native = dev.opencoach.mobile.ui.LocalNativeNav.current
    if (!inline) androidx.compose.runtime.DisposableEffect(form, native) {
        native?.forms?.register(form)
        onDispose { native?.forms?.unregister(form) }
    }
    val st by form.state.collectAsState()
    val meals by add.meals.store.state.collectAsState()
    val words by add.portions.list.collectAsState()
    val view = form.view(meals, lang, words) ?: return
    val stepError = when {
        st.portionsError -> lang.food["error.INVALID_NUTRITION.amountServing"]
        st.tooMuch -> lang.food["food.meals.tooMuch"]
        else -> null
    }
    val changedFocus = remember { FocusRequester() }
    LaunchedEffect(st.changed?.seq) { if (st.changed != null) runCatching { changedFocus.requestFocus() } }
    // Docked: the title takes focus when the log step opens (a native page has the bar; review S6). The key is the form: a notice of a change keeps its own focus.
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(form) { if (inline && st.changed == null) runCatching { titleFocus.requestFocus() } }
    Column(Modifier.fillMaxWidth().testTag(MealLogTags.STEP), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (inline) {
            val back = if (page.from == MealFrom.LIST) lang.food["food.meals.title"] else lang.food["food.method.SEARCH"]
            Verb("‹ $back", Modifier.testTag(MealTags.BACK), spoken = back) { add.meals.back() }
        }
        dev.opencoach.mobile.ui.components.BreakText(
            view.meal.name, style = Gc.type.takeaway.hyphenated(), color = Gc.colors.ink,
            modifier = Modifier.testTag(MealLogTags.TITLE).focusRequester(titleFocus).focusable().semantics { heading() },
        )
        st.changed?.let { n ->
            Polite(FoodText.w(lang, n.key, "name" to (n.name ?: "")), Modifier.testTag(MealLogTags.CHANGED).focusRequester(changedFocus).focusable())
        }
        CountStepper(
            lang.food["food.edit.servings"], st.portions, SavedMealText.servingsWord(st.good, lang), enabled = !st.busy,
            onText = form::setPortions, onStep = form::step, modifier = Modifier.testTag(MealLogTags.STEPPER),
            invalid = st.portionsError || st.tooMuch, error = stepError, focusKey = st.portionsAsks,
        )
        RecentSlotMenu(st.slot, st.slotMissing, st.slotAsks, form::pickSlot)
        PartsText(view.previewLine, view.previewParts, null, Gc.type.num, Gc.colors.ink, MealLogTags.PREVIEW, live = true)
        if (st.failed) FailedRetry(lang.food["food.saveFailed"], Modifier.testTag(MealLogTags.FAILED)) { Verb(lang.food["food.saveRetry"]) { form.commit(onDone) } }
        if (inline) MealButtons(
            { m -> GcButton(lang.v4.cancel, { add.meals.back() }, m.testTag(MealLogTags.CANCEL), kind = dev.opencoach.mobile.ui.components.ActionKind.Secondary, enabled = !st.busy) },
            { m -> Box(m.testTag(MealLogTags.ADD)) { CommitCapsule(lang.food["food.amount.add"], busy = st.busy, onClick = { form.commit(onDone) }) } },
        )
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(lang.food["food.fixedItems.title"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.testTag(MealLogTags.ITEMS).semantics { heading() })
            Verb(lang.food["food.meals.edit"], Modifier.testTag(MealLogTags.CHANGE), enabled = !st.busy) { add.meals.openChange() }
        }
        Column {
            view.items.forEach { item ->
                val stacked = Gc.a11y.accessibilitySize
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clearAndSetSemantics { contentDescription = item.spoken; testTag = MealLogTags.item(item.id) }.padding(vertical = 11.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        dev.opencoach.mobile.ui.components.BreakText(item.name, style = Gc.type.subheadRegular.hyphenated(), color = Gc.colors.ink)
                        if (stacked) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            item.amount?.let { Text(it, style = Gc.type.subheadRegular, color = Gc.colors.ink2) }
                            Text(item.kcal, style = entryNum(), color = Gc.colors.ink)
                        }
                    }
                    if (!stacked) {
                        Text(item.amount.orEmpty(), style = Gc.type.subheadRegular, color = Gc.colors.ink2, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.widthIn(min = ITEM_AMOUNT_COLUMN))
                        Text(item.kcal, style = entryNum(), color = Gc.colors.ink, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.widthIn(min = ITEM_KCAL_COLUMN))
                    }
                }
                Hairline()
            }
        }
    }
}
