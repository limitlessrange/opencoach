package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.SavedMeal
import dev.opencoach.mobile.api.SavedMealLogInput
import dev.opencoach.mobile.text.DoorView
import dev.opencoach.mobile.text.MealIssue
import dev.opencoach.mobile.text.MealListView
import dev.opencoach.mobile.text.MealsState
import dev.opencoach.mobile.text.SavedMealText
import dev.opencoach.mobile.text.known
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// "Mijn maaltijden" in the add flow (D97 3-5): the door on the root, the LIST page, the log step (MEAL) and the change page (CHANGE). A screen only
// reads these flows and calls these functions. The pages are separate from [AddStep]: a late estimate lands in AddStep (the draft) and waits there
// while a meal page is open; the screen shows the meal page first.
// "One answer, one effect": every write belongs to the page that sent it. Nothing leaves a page while its write runs; a late answer updates the store
// (and the day page's line and undo) but never moves the screen.

/** Where the log step was opened from: Back returns there. */
enum class MealFrom { LIST, SEARCH }

/** The pages of the flow (D97 3 `step`). Each page is a stack entry of the shell: LIST, MEAL and CHANGE are three pages, or back skips one. */
sealed interface MealPage {
    data object Root : MealPage
    data object Browse : MealPage
    data class Detail(val form: MealLogForm, val from: MealFrom) : MealPage
    data class Change(val form: MealChangeForm, val back: Detail) : MealPage
}

/**
 * The native stack of the add sheet for a page (the SwiftUI shell pushes one page per key: `food-meals`, `food-meal`, `food-meal-change`).
 * LIST and MEAL are two pages, so a back from the meal lands on the list; a meal opened from Zoeken has no list under it; CHANGE is on top of its log step.
 */
object MealStack {
    fun keys(page: MealPage): List<String> = when (page) {
        MealPage.Root -> emptyList()
        MealPage.Browse -> listOf("meals")
        is MealPage.Detail -> if (page.from == MealFrom.LIST) listOf("meals", "meal") else listOf("meal")
        is MealPage.Change -> keys(page.back) + "meal-change"
    }

    /** The log step a page stands on: its own, or the one under the change page. */
    fun detailOf(page: MealPage): MealPage.Detail? = when (page) {
        is MealPage.Detail -> page
        is MealPage.Change -> page.back
        else -> null
    }

    /**
     * Where focus goes when the flow moves from [from] to [to] (the docked panel has no native bar to do it; review S6): the heading of a page that opens, the
     * door or the row she came from on a back. Null = this move asks for nothing; a write's result line asks itself ([MealFocusTarget.RESULT], set by the flow
     * when the line shows in the docked panel).
     */
    fun focusOnMove(from: MealPage, to: MealPage): MealFocusAsk? = when {
        from == to -> null
        to is MealPage.Browse -> if (from is MealPage.Detail) MealFocusAsk(MealFocusTarget.LIST_ROW, from.form.mealId, 0) else MealFocusAsk(MealFocusTarget.HEADING, null, 0)
        to is MealPage.Detail -> MealFocusAsk(MealFocusTarget.HEADING, null, 0)
        to is MealPage.Change -> MealFocusAsk(MealFocusTarget.HEADING, null, 0)
        to == MealPage.Root -> when {
            from == MealPage.Browse -> MealFocusAsk(MealFocusTarget.DOOR, null, 0)
            from is MealPage.Detail && from.from == MealFrom.SEARCH -> MealFocusAsk(MealFocusTarget.FOUND_ROW, from.form.mealId, 0)
            else -> null
        }
        else -> null
    }

    /** The page the docked panel draws: its root while the "+" sheet is open (the sheet shows the flow's pages), else the flow's page. */
    fun panelPage(page: MealPage, sheetOpen: Boolean): MealPage = if (sheetOpen) MealPage.Root else page

    /** The root shows one line: the day's "✓ … verwijderd" only when neither a result nor a notice of the meals flow stands there (review S2). */
    fun deletedShown(result: AddedLine?, notice: MealNotice?): Boolean = result == null && notice == null

    /** The "removed" line of the root: [deletedShown], and only when it is of the day [date] the flow adds to (#236). */
    fun deletedLine(result: AddedLine?, notice: MealNotice?, deleted: AddedLine?, date: String): AddedLine? =
        if (deletedShown(result, notice)) deleted.onDay(date) else null

    /** The keys as the shell receives them: comma-joined, "" for the root. */
    fun join(keys: List<String>): String = keys.joinToString(",")

    fun parse(text: String): List<String> = if (text.isEmpty()) emptyList() else text.split(',')
}

/** The docked panel's root has two: RESULT, the line of a saved meal just logged, and ROOT_HEADING, its title after the list closed by itself. */
enum class MealFocusTarget { HEADING, DOOR, LIST_ROW, FOUND_ROW, RESULT, ROOT_HEADING }

/** Focus asked for by a move of the flow ([MealStack.focusOnMove]); [seq] makes a repeat a new ask. [mealId] names the row. */
data class MealFocusAsk(val target: MealFocusTarget, val mealId: Long?, val seq: Int)

/** A polite line at the top of the list or at the root: `food.deleted`, or an error (`error.SAVED_MEAL_NOT_FOUND`, no check mark). [seq] makes a repeat a new line. */
data class MealNotice(val key: String, val name: String?, val error: Boolean, val seq: Int)

/** What the flow needs of the add flow (the [FoodAddStore] fills it). */
interface MealHost {
    /** The meal of the day picked above the recent list, else the clock's default for today; null = none. */
    fun slot(): MealSlot?
    /** A "+" found no meal of the day: `food.slot.missing` under the picker, focus there. */
    fun slotMissing()
    /** After "+" or Toevoegen the chosen meal is cleared (F17.6): the next add starts from the default again. */
    fun slotUsed()
    /** F31.2 (b): the person has interacted (a late list answer then waits for the next return to the root). */
    fun interacted(): Boolean
    /** Snel is open for a kept estimate: the door is hidden. */
    fun ownPending(): Boolean
    fun date(): String
    /** The polite result line under the method switch (with the undo of the day page). */
    fun result(line: AddedLine)
    /** The root's result line goes (a notice of the meals flow took its place). */
    fun clearResult() {}
}

class SavedMealFlow(private val env: FoodEnv, private val food: FoodStore, private val host: MealHost) {
    private val scope = env.scope
    /** The one list of the signed-in user (shared with the day page). */
    val store: SavedMealsStore = food.meals

    private val _page = MutableStateFlow<MealPage>(MealPage.Root)
    val page: StateFlow<MealPage> = _page.asStateFlow()

    private val _busy = MutableStateFlow(false)
    /** A write of the page on show runs: back, the edge swipe, Annuleren, "Maaltijd aanpassen" and a row ignore taps. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private var writes = 0
    /** Counts the resets: a write that began before one is of a flow that is gone, so its busy changes (and its spinner) are not counted (review N1). */
    private var generation = 0
    /** The door was tapped in this flow (review N2: after Back the page is the root again, but the tap was an interaction: [touched]). */
    private var doorTapped = false

    /** The person has used "Mijn maaltijden" in this flow: a page is open, or the door was tapped (F31.2 b: then a late coach answer never switches the method). */
    fun touched(): Boolean = doorTapped || _page.value != MealPage.Root

    private val _filter = MutableStateFlow("")
    val filter: StateFlow<String> = _filter.asStateFlow()
    private var order: List<Long> = emptyList()
    private val _list = MutableStateFlow(SavedMealText.listView(emptyList(), emptyList(), ""))
    /** The list page: rows in the order on screen (new meals at the end), the filter (with more than 8 meals) and whether it matched nothing. */
    val list: StateFlow<MealListView> = _list.asStateFlow()

    private val _notice = MutableStateFlow<MealNotice?>(null)
    /** At the top of the list, or at the root when no meal is left. */
    val notice: StateFlow<MealNotice?> = _notice.asStateFlow()
    private var noticeSeq = 0

    private val _headingFocus = MutableStateFlow(0)
    /** Counts the times the page on show should put focus on its heading (a retry that found its list, or no meals). */
    val headingFocus: StateFlow<Int> = _headingFocus.asStateFlow()

    private val _focusAsk = MutableStateFlow<MealFocusAsk?>(null)
    /** The page that opened (or the root it came back to) asks for focus here: the docked panel moves it, a native page has the bar for that (review S6). */
    val focusAsk: StateFlow<MealFocusAsk?> = _focusAsk.asStateFlow()
    private var focusSeq = 0

    /** Moves to [to] and asks for the focus [MealStack.focusOnMove] names. */
    private fun go(to: MealPage) {
        MealStack.focusOnMove(_page.value, to)?.let { _focusAsk.value = it.copy(seq = ++focusSeq) }
        _page.value = to
    }

    private val _plusBusy = MutableStateFlow<Long?>(null)
    /** The meal whose "+" posts now (the spinner is on that row only). */
    val plusBusy: StateFlow<Long?> = _plusBusy.asStateFlow()
    private val _plusFailed = MutableStateFlow<Set<Long>>(emptySet())
    /** Meals whose "+" failed: `food.saveFailed` + `food.saveRetry` under the row. */
    val plusFailed: StateFlow<Set<Long>> = _plusFailed.asStateFlow()

    private val doorOn = MutableStateFlow(false)
    private val _door = MutableStateFlow<DoorView>(DoorView.None)
    /** The door on the root. Its PRESENCE only changes before the first interaction (or at a return to the root); its count is always live. */
    val door: StateFlow<DoorView> = _door.asStateFlow()

    init {
        store.observe { onStore(it) }
        store.observeOwnSave { presence() }
    }

    // ---- the door ----

    private fun presence() {
        doorOn.value = SavedMealText.door(store.state.value) != DoorView.None
        refreshDoor()
    }

    /** The door's view now: hidden while a kept estimate waits behind Snel (F17.6) and while its presence is off. */
    fun refreshDoor() {
        _door.value = if (!doorOn.value || host.ownPending()) DoorView.None else SavedMealText.door(store.state.value)
    }

    /** The meals that match [query] for the group in Zoeken (from 2 characters, at most 5); none from an older server or an unread list. */
    fun searchRows(query: String): List<SavedMeal> = SavedMealText.searchMeals(store.state.value.known.orEmpty(), query)

    // ---- the store changed ----

    private fun onStore(state: MealsState) {
        // The door's presence follows a late answer only before the first interaction (F31.2 b); after it, it waits for the next return to the root.
        if (!host.interacted()) doorOn.value = SavedMealText.door(state) != DoorView.None
        refreshDoor()
        state.known?.let { meals -> order = SavedMealText.follow(order, meals) }
        publishList()
        when (val p = _page.value) {
            is MealPage.Detail -> {
                // The meal is gone from a good list: as a 404 (D97 3 rulings). The log step shows the meal as it is now, by id, from the store.
                if (state is MealsState.Loaded && state.meals.none { it.id == p.form.mealId } && !p.form.busy) gone(p)
            }
            is MealPage.Change -> p.form.follow(state)
            // A list left open while a re-read finds no meal at all: its page would show only the heading and the picker, so it closes to the root (review N2).
            MealPage.Browse -> if (state is MealsState.Loaded && state.meals.isEmpty()) { toRoot(); rootHeadingFocus() }
            else -> Unit
        }
    }

    private fun publishList() {
        _list.value = SavedMealText.listView(store.state.value.known.orEmpty(), order, _filter.value)
    }

    // ---- opening and leaving ----

    /** The flow opened (or reopened): everything starts clean at the root. */
    fun reset() {
        _page.value = MealPage.Root
        _filter.value = ""
        order = emptyList()
        _notice.value = null
        _plusFailed.value = emptySet()
        _plusBusy.value = null
        writes = 0
        generation += 1
        doorTapped = false
        _focusAsk.value = null
        _busy.value = false
        presence()
        publishList()
    }

    private fun toRoot() {
        _page.value = MealPage.Root
        // The root shows at most ONE result line, the newest: a delete or "gone" that ends here replaces an older "✓ … toegevoegd" (and its undo).
        // A result that came after the notice (a late add answer while the list was on show) is the newer of the two (#236).
        if (_notice.value != null) { if (resultNewer) clearNotice() else host.clearResult() }
        // A return to the root is when a door may appear or go (D97 3).
        presence()
    }

    /** Also called by the add flow when a result line takes the notice's place at the root (review S2). */
    fun clearNotice() { _notice.value = null }

    /** The list closed to the root by itself (no meal left): the docked panel's root title takes focus, a sheet has its own bar (review S3). */
    private fun rootHeadingFocus() {
        _headingFocus.value += 1
        // A notice at the root (the last meal was deleted or is gone) takes the focus itself (D97 6), see [notice].
        if (!_sheetOpen.value && _notice.value == null) _focusAsk.value = MealFocusAsk(MealFocusTarget.ROOT_HEADING, null, ++focusSeq)
    }

    /** She types (the search field or the list filter): an ask still open is dropped, so a row that comes back later does not take focus from the field (review S2).
     *  Not the ask for a page's heading: that one was answered when the page opened, and the heading would take focus again when it goes. */
    fun dropFocusAsk() { if (_focusAsk.value?.target != MealFocusTarget.HEADING) _focusAsk.value = null }

    /** The view put the focus the ask named: the ask is spent, so a row or door that comes back into composition does not take focus again (review S1). */
    fun focusTaken(seq: Int) { if (_focusAsk.value?.seq == seq) _focusAsk.value = null }

    /** True while the add flow's result line is newer than [notice]. */
    private var resultNewer = false

    /** The add flow drew a result line. */
    fun resultShown() { resultNewer = true }

    private fun notice(key: String, name: String?, error: Boolean) {
        resultNewer = false
        _notice.value = MealNotice(key, name, error, ++noticeSeq)
        // The list may have closed to the root just before: the line takes the focus, not the root's title.
        if (_focusAsk.value?.target == MealFocusTarget.ROOT_HEADING) _focusAsk.value = null
    }

    private fun busy(on: Boolean) {
        writes = (writes + if (on) 1 else -1).coerceAtLeast(0)
        _busy.value = writes > 0
    }

    /** The busy callback of a write started now: changes from an older generation (before a [reset]) are ignored. */
    private fun busyOf(gen: Int): (Boolean) -> Unit = { on -> if (gen == generation) busy(on) }

    /** The door was tapped: the list opens in the order of the store (it follows later answers in place). A tap on the door counts as interaction. */
    fun openList() {
        if (_page.value != MealPage.Root || _busy.value) return
        val known = store.state.value.known
        if (known == null && store.state.value !is MealsState.Failed) return
        clearNotice()
        doorTapped = true
        _filter.value = ""
        order = known.orEmpty().map { it.id }
        _plusFailed.value = emptySet()
        go(MealPage.Browse)
        publishList()
    }

    fun setFilter(text: String) {
        dropFocusAsk()
        _filter.value = SavedMealText.capName(text)
        publishList()
    }

    /** A row of the list, or a row of the group in Zoeken (then Back returns to Zoeken). Ignored while a write of the page runs. */
    fun openMeal(id: Long, from: MealFrom = MealFrom.LIST) {
        val p = _page.value
        if (_busy.value || (p != MealPage.Browse && p != MealPage.Root)) return
        if (store.meal(id) == null) return
        clearNotice()
        go(MealPage.Detail(newLog(id), from))
    }

    /** The log step of meal [id]. An answer belongs to THIS form: the same meal opened again later is another form (review S1). */
    private fun newLog(id: Long): MealLogForm {
        val date = host.date()
        val gen = generation
        var self: MealLogForm? = null
        val setBusy = busyOf(gen)
        // The day on show when Toevoegen is sent (the form calls busy(true) right before its POST), not the day the entries are for (review M1).
        var shown = food.date.value
        val form = MealLogForm(
            env, store, id, date, host.slot(),
            onBusy = { on -> if (on) shown = food.date.value; setBusy(on) },
            onLogged = { meal, slot, ids -> logged(meal, slot, ids, shown, date) { (_page.value as? MealPage.Detail)?.form === self } },
            onGone = { (_page.value as? MealPage.Detail)?.takeIf { it.form === self }?.let { gone(it) } ?: goneData(id) },
            // The write failed: the day is read again behind the line (it stays on show if that fails too). The store may have lost this meal while the
            // write ran (onStore skips a busy form): look again now that the form is idle, else the page would stay blank (review N3).
            onDayRead = { food.reloadAll(keepOnError = true); onStore(store.state.value) },
        )
        self = form
        return form
    }

    /** "Maaltijd aanpassen" in the log step. */
    fun openChange() {
        val p = _page.value as? MealPage.Detail ?: return
        if (_busy.value || p.form.busy) return
        val meal = store.meal(p.form.mealId) ?: return
        clearNotice()
        val change = MealChangeForm(
            env, store, meal.id, meal,
            onBusy = busyOf(generation),
            onChanged = { saved -> changed(p, saved) },
            onDeleted = { name -> deleted(p.form.mealId, name) },
            onGone = { (_page.value as? MealPage.Change)?.takeIf { it.form.mealId == meal.id }?.let { gone(it) } ?: goneData(meal.id) },
        )
        go(MealPage.Change(change, p))
    }

    /**
     * Back (the native bar, the edge swipe, Annuleren): true when the flow took it (it moved a page, or ignored it because a write runs); false at the
     * root, where the flow itself closes. A dirty change page asks first (the screen reads [MealChangeForm.state] `discardAsk`).
     */
    fun back(): Boolean {
        if (_busy.value) return _page.value != MealPage.Root
        return when (val p = _page.value) {
            MealPage.Root -> false
            // The list's own line ("✓ … verwijderd") goes when she leaves the list (D97 6): the root shows only what ended there itself.
            MealPage.Browse -> { clearNotice(); MealStack.focusOnMove(p, MealPage.Root)?.let { _focusAsk.value = it.copy(seq = ++focusSeq) }; toRoot(); true }
            is MealPage.Detail -> { go(if (p.from == MealFrom.LIST) MealPage.Browse else { presenceOnReturn(); MealPage.Root }); true }
            is MealPage.Change -> { if (p.form.requestLeave()) go(p.back); true }
        }
    }

    private fun presenceOnReturn() = presence()

    /**
     * The native stack was popped (the bar's back or the edge swipe) down to [target], the keys of the pages that remain: the flow goes back until it
     * shows exactly those pages. It stops when a write runs, when the change page asks first, and never goes below [target]. Returns the keys now, so
     * the shell can put a page back that did not leave.
     */
    fun backTo(target: List<String>): List<String> {
        while (true) {
            val now = MealStack.keys(_page.value)
            if (now == target || now.size <= target.size || now.take(target.size) != target) return now
            val before = _page.value
            back()
            if (_page.value === before) return now
        }
    }

    private val _docked = MutableStateFlow(false)
    /**
     * The day page draws the add flow docked (content width from 940 pt): the save form is drawn in place and nothing native opens for it; the pages go
     * native whenever the "+" sheet is the active sheet. A rotation or a resize flips this; what was typed lives in the pages, so nothing is lost.
     */
    val docked: StateFlow<Boolean> = _docked.asStateFlow()
    fun setDocked(on: Boolean) { _docked.value = on }

    private val _sheetOpen = MutableStateFlow(false)
    /**
     * The "+" sheet of the shell is the active sheet. The docked panel and the sheet share this one flow: the sheet pushes the meal pages natively, so the
     * panel behind it stays at its root ([MealStack.panelPage]) instead of drawing the same page twice (review M1).
     */
    val sheetOpen: StateFlow<Boolean> = _sheetOpen.asStateFlow()
    fun setSheetOpen(on: Boolean) { _sheetOpen.value = on }

    /** "Weggooien" on the change page's question: the typed changes go and the log step is back. */
    fun discardChange() {
        val p = _page.value as? MealPage.Change ?: return
        if (p.form.isBusy) return
        go(p.back)
    }

    // ---- a write answered ----

    /**
     * 201 of a "+" or Toevoegen: the list and the day are read again, the day page gets `food.added` with the undo of ALL returned ids, the chosen meal of
     * the day is cleared and the flow returns to its root. [stillHere] says whether the page that sent the request is still on show: a late answer
     * changes data and the day page's line, never the screen. True when the page moved.
     */
    private fun logged(meal: SavedMeal, slot: MealSlot, ids: List<Long>, shown: String, date: String, stillHere: () -> Boolean): Boolean {
        // [date] is the day the entries are on: the day page draws the line only there (review M1).
        val line = AddedLine(meal.name, slot, meal = true, date = date)
        // The day's line and undo only when the day on show is still the one that was on show when the POST was sent (she may have paged on while it ran).
        food.added(line, ids, shown)
        store.reload()
        if (!stillHere()) return false
        host.slotUsed()
        val lineShown = shown == food.date.value
        if (lineShown) host.result(line)
        clearNotice()
        toRoot()
        // The docked panel (no sheet open) has no bar to move focus: the line takes it (review S4). A sheet shows the page natively.
        if (lineShown && !_sheetOpen.value) _focusAsk.value = MealFocusAsk(MealFocusTarget.RESULT, null, ++focusSeq)
        return true
    }

    /** A change saved: back to the log step with the new values (`food.meals.changed` under its title; portions and meal of the day kept). */
    private fun changed(back: MealPage.Detail, meal: SavedMeal): Boolean {
        val here = (_page.value as? MealPage.Change)?.back === back
        if (!here) return false
        back.form.noteChanged(MealNotice("food.meals.changed", meal.name, error = false, seq = ++noticeSeq))
        _page.value = back
        return true
    }

    /** A delete done: the meal is out of the store already; the list (or, with none left, the root) shows `food.deleted` and the page closes at once. */
    private fun deleted(id: Long, name: String): Boolean {
        val here = (_page.value as? MealPage.Change)?.form?.mealId == id
        if (!here) return false
        leaveToList("food.deleted", name, error = false)
        return true
    }

    /** The meal is gone (404, or the store no longer holds it): the list with `error.SAVED_MEAL_NOT_FOUND` at its top, or the root when none is left. */
    private fun gone(page: MealPage) {
        val id = when (page) {
            is MealPage.Detail -> page.form.mealId
            is MealPage.Change -> page.form.mealId
            else -> return
        }
        if (_page.value !== page) return
        goneData(id)
        leaveToList("error.SAVED_MEAL_NOT_FOUND", null, error = true)
    }

    private fun goneData(id: Long) {
        store.remove(id)
        store.reload()
    }

    private fun leaveToList(key: String, name: String?, error: Boolean) {
        val left = store.state.value.known.orEmpty()
        notice(key, name, error)
        if (left.isEmpty()) toRoot() else { order = SavedMealText.follow(order, left); _page.value = MealPage.Browse; publishList() }
    }

    // ---- "+" on a row of the list ----

    /**
     * The round "+" of a row: logs ONE portion at once (one tap, one POST). No meal of the day: nothing is sent and the picker is asked for it. A page
     * with a write running ignores it.
     */
    fun plus(id: Long) {
        if (_page.value != MealPage.Browse || _busy.value) return
        val meal = store.meal(id) ?: return
        val slot = host.slot()
        if (slot == null) { host.slotMissing(); return }
        val date = host.date()
        val shown = food.date.value
        val gen = generation
        val setBusy = busyOf(gen)
        _plusFailed.value -= id
        _plusBusy.value = id
        clearNotice()
        busy(true)
        scope.launch {
            try {
                val entries = env.api.logSavedMeal(date, SavedMealLogInput(id, slot, 1.0))
                // An answer from before a reset must not clear the spinner of a newer "+" (review N1).
                if (gen == generation) _plusBusy.value = null
                setBusy(false)
                logged(meal, slot, entries.map { it.id }, shown, date) { gen == generation && _page.value == MealPage.Browse }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (gen == generation) _plusBusy.value = null
                setBusy(false)
                when (SavedMealText.logIssue(e)) {
                    MealIssue.Gone -> if (gen == generation && _page.value == MealPage.Browse) {
                        goneData(id)
                        notice("error.SAVED_MEAL_NOT_FOUND", null, error = true)
                        if (store.state.value.known.orEmpty().isEmpty()) toRoot() else publishList()
                    } else goneData(id)
                    // After a "+" a 400 says `food.saveFailed` too (only the log step has the "te groot" line); the day is read again behind it.
                    else -> { if (gen == generation) _plusFailed.value += id; food.reloadAll(keepOnError = true) }
                }
            }
        }
    }

    /** "Probeer opnieuw" on the list's load error: a retry that finds no meals goes to the root (focus on its heading), one that finds some focuses the heading. */
    fun retryList() {
        if (_page.value != MealPage.Browse || store.loading.value) return
        store.reload { state ->
            if (_page.value == MealPage.Browse && state is MealsState.Loaded) {
                if (state.meals.isEmpty()) { toRoot(); rootHeadingFocus() } else { order = state.meals.map { it.id }; publishList(); _headingFocus.value += 1 }
            }
        }
    }
}
