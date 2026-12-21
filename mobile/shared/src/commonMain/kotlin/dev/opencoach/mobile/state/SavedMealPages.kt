package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.FoodPortion
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.PortionWords
import dev.opencoach.mobile.api.SavedMeal
import dev.opencoach.mobile.api.SavedMealLogInput
import dev.opencoach.mobile.api.SavedMealPutInput
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.EditRow
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.ItemKind
import dev.opencoach.mobile.text.LoggedItem
import dev.opencoach.mobile.text.MealIssue
import dev.opencoach.mobile.text.MealsState
import dev.opencoach.mobile.text.Portions
import dev.opencoach.mobile.text.SavedMealText
import dev.opencoach.mobile.text.known
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// The pages of a saved meal in the add flow (D97 3-5): the log step ([MealLogForm]) and the change page ([MealChangeForm]). Each holds what was
// typed and runs ONE write at a time; the meal itself is always read from the [SavedMealsStore], so an open page shows the meal as it is now.
// A late answer changes data, never the screen: the page that asked decides whether it is still the one on show.

// ---- the log step ----

data class LogState(
    /** The portions as typed or stepped. */
    val portions: String = "1",
    /** The last good number of portions: the preview keeps it while the text is bad. */
    val good: Double = 1.0,
    val slot: MealSlot? = null,
    val busy: Boolean = false,
    /** `error.INVALID_NUTRITION.amountServing` under Porties (the preview keeps its last good value). */
    val portionsError: Boolean = false,
    /** `food.meals.tooMuch` under Porties. */
    val tooMuch: Boolean = false,
    /** `food.saveFailed` + `food.saveRetry`; the day was read again behind it. */
    val failed: Boolean = false,
    /** `food.slot.missing` under the picker. */
    val slotMissing: Boolean = false,
    /** Counts every Toevoegen that found no meal of the day: the picker takes focus on each. */
    val slotAsks: Int = 0,
    /** Counts every Toevoegen that found Porties bad (text, or "te groot" from the server): focus goes into the field on each. */
    val portionsAsks: Int = 0,
    /** `food.meals.changed` under the title after the change page saved; takes focus when its seq changes. */
    val changed: MealNotice? = null,
)

/** The log step as it is drawn: the meal now, the live preview and the contents times the portions. */
data class MealDetailView(val meal: SavedMeal, val previewLine: String, val items: List<LoggedItem>, val portionsSpoken: String, val previewParts: List<String> = emptyList())

class MealLogForm(
    private val env: FoodEnv,
    private val store: SavedMealsStore,
    val mealId: Long,
    private val date: String,
    initialSlot: MealSlot?,
    /** A write starts or ends: the flow's busy guard (back, a row and "Maaltijd aanpassen" ignore taps while it runs). */
    private val onBusy: (Boolean) -> Unit,
    /** 201: true when the page moved on (a late answer on a page that was left moves nothing). */
    private val onLogged: (SavedMeal, MealSlot, List<Long>) -> Boolean,
    /** 404 SAVED_MEAL_NOT_FOUND. */
    private val onGone: () -> Unit,
    /** No answer: the day is read again behind the failure line. */
    private val onDayRead: () -> Unit,
) : SaveForm, CommitLabel {
    private val scope = env.scope
    private val _state = MutableStateFlow(LogState(slot = initialSlot))
    val state: StateFlow<LogState> = _state.asStateFlow()
    private val _saving = MutableStateFlow(false)
    override val saving: StateFlow<Boolean> = _saving.asStateFlow()
    override val canSave: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()
    private val _dirty = MutableStateFlow(false)
    override val dirty: StateFlow<Boolean> = _dirty.asStateFlow()
    override val commitKey: StateFlow<String> = MutableStateFlow("food.amount.add").asStateFlow()
    override val commitCount: StateFlow<Int> = MutableStateFlow(1).asStateFlow()

    private fun set(f: (LogState) -> LogState) {
        val next = f(_state.value)
        _state.value = next
        _saving.value = next.busy
        _dirty.value = next.portions != "1"
    }

    val busy: Boolean get() = _state.value.busy

    fun setPortions(text: String) {
        if (busy) return
        set { s ->
            val good = SavedMealText.parsePortions(text)
            s.copy(portions = text, good = good ?: s.good, portionsError = false, tooMuch = false, failed = false)
        }
    }

    /** The half steps of D97 4 (not the shared whole-number steps). */
    fun step(dir: Int) = setPortions(SavedMealText.steppedPortionsText(_state.value.portions, dir, env.lang()))

    fun pickSlot(slot: MealSlot) {
        if (busy) return
        set { it.copy(slot = slot, slotMissing = false) }
    }

    /** The change page saved: `food.meals.changed` under the title; portions and meal of the day keep what she chose. */
    fun noteChanged(notice: MealNotice) = set { it.copy(changed = notice) }

    /** What the screen draws: null while the meal is not in the store (the flow leaves the page then). */
    fun view(meals: MealsState, lang: Lang, portions: List<PortionWords> = Portions.FALLBACK): MealDetailView? {
        val meal = meals.known?.firstOrNull { it.id == mealId } ?: return null
        val p = _state.value.good
        return MealDetailView(
            meal, SavedMealText.previewLine(meal, p, lang), meal.items.map { SavedMealText.loggedItem(it, p, lang, portions) },
            FoodText.amountText(p, FoodUnit.SERVING, lang), SavedMealText.previewParts(meal, p, lang),
        )
    }

    /** Toevoegen. Bad text: the line under Porties and nothing is sent; no meal of the day: `food.slot.missing`; else one POST. */
    override fun save(onDone: () -> Unit) = commit(onDone)

    fun commit(onDone: () -> Unit = {}) {
        val s = _state.value
        if (s.busy) return
        val p = SavedMealText.parsePortions(s.portions)
        if (p == null) {
            set { it.copy(portionsError = true, tooMuch = false, failed = false, portionsAsks = it.portionsAsks + 1) }
            return
        }
        val slot = s.slot
        if (slot == null) {
            set { it.copy(slotMissing = true, slotAsks = it.slotAsks + 1) }
            return
        }
        val meal = store.meal(mealId) ?: return
        set { it.copy(busy = true, failed = false, tooMuch = false, portionsError = false, changed = null) }
        onBusy(true)
        scope.launch {
            try {
                val entries = env.api.logSavedMeal(date, SavedMealLogInput(mealId, slot, p))
                set { it.copy(busy = false) }
                onBusy(false)
                if (onLogged(meal, slot, entries.map { it.id })) onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                set { it.copy(busy = false) }
                onBusy(false)
                when (SavedMealText.logIssue(e)) {
                    MealIssue.Gone -> onGone()
                    MealIssue.TooMuch -> set { it.copy(tooMuch = true, portionsAsks = it.portionsAsks + 1) }
                    else -> { set { it.copy(failed = true) }; onDayRead() }
                }
            }
        }
    }
}

// ---- the change page ----

enum class ChangeFocusTarget { NAME, ROW, STALE_LINE, GENERAL, DELETE_VERB, ITEMS_HEADING }

data class ChangeFocus(val target: ChangeFocusTarget, val itemId: Long?, val seq: Int)

data class ChangeState(
    val name: String,
    /** The name as the store had it when the page opened (or last followed it): an untouched name follows the store. */
    val openedName: String,
    val rows: List<EditRow>,
    /** The item ids of the meal when the page opened (or last followed it): the PUT is not sent when the meal's ids are no longer these. */
    val baseIds: List<Long>,
    val itemErrors: Map<Long, String> = emptyMap(),
    val nameError: String? = null,
    val general: String? = null,
    /** `food.meals.stale` above the buttons. */
    val stale: Boolean = false,
    val busy: Boolean = false,
    /** The delete confirm is open (web: the well, app: the native sheet). */
    val confirming: Boolean = false,
    val discardAsk: Boolean = false,
    val focus: ChangeFocus? = null,
)

/** One item of the change page as it is drawn. [line] is the live kcal and macros; [text] the size as typed (QUICK: no field). */
data class ChangeRowView(
    val id: Long,
    val name: String,
    val kind: ItemKind,
    val text: String,
    val unit: FoodUnit,
    val portion: FoodPortion?,
    /** The largest count of a portion item. */
    val maxCount: Double,
    val line: String,
    val error: String?,
    /** "Weghalen": not on the last item left. */
    val canRemove: Boolean,
    /** The parts of [line], for one part per line at an accessibility size. */
    val parts: List<String> = emptyList(),
)

data class ChangeView(val rows: List<ChangeRowView>, val totalLine: String, val totalParts: List<String> = emptyList())

class MealChangeForm(
    private val env: FoodEnv,
    private val store: SavedMealsStore,
    val mealId: Long,
    meal: SavedMeal,
    private val onBusy: (Boolean) -> Unit,
    /** 200: true when the page moved on (back to the log step). */
    private val onChanged: (SavedMeal) -> Boolean,
    /** A delete (or a 404 on it) done: true when the page moved on. */
    private val onDeleted: (String) -> Boolean,
    /** A 404 SAVED_MEAL_NOT_FOUND, or the store no longer holds the meal. */
    private val onGone: () -> Unit,
) : SaveForm {
    private val scope = env.scope
    private val lang get() = env.lang()
    private val _state = MutableStateFlow(open(meal))
    val state: StateFlow<ChangeState> = _state.asStateFlow()
    private val _saving = MutableStateFlow(false)
    override val saving: StateFlow<Boolean> = _saving.asStateFlow()
    override val canSave: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()
    private val _dirty = MutableStateFlow(false)
    override val dirty: StateFlow<Boolean> = _dirty.asStateFlow()
    private var focusSeq = 0
    /** Set once a write succeeded: the store's answer must not read as a change under the page. */
    private var finished = false

    private fun open(meal: SavedMeal): ChangeState {
        val rows = meal.items.map { val t = SavedMealText.sizeText(it, env.lang()); EditRow(it, t, t) }
        return ChangeState(meal.name, meal.name, rows, SavedMealText.itemIds(meal))
    }

    private fun set(f: (ChangeState) -> ChangeState) {
        val next = f(_state.value)
        _state.value = next
        _saving.value = next.busy
        _dirty.value = next.name != next.openedName || next.rows.any { it.text != it.opened } || next.rows.map { it.item.id } != next.baseIds
    }

    private fun focus(target: ChangeFocusTarget, id: Long? = null) = ChangeFocus(target, id, ++focusSeq)

    val isBusy: Boolean get() = _state.value.busy

    fun setName(text: String) {
        if (isBusy) return
        set { it.copy(name = SavedMealText.capName(text), nameError = null) }
    }

    fun setSize(id: Long, text: String) {
        if (isBusy) return
        set { s -> s.copy(rows = s.rows.map { if (it.item.id == id) it.copy(text = text) else it }, itemErrors = s.itemErrors - id) }
    }

    /** The stepper of an item that counts a portion: the shared steps ([Portions.stepped]); the stepper stays still while a write runs. */
    fun step(id: Long, dir: Int) {
        val row = _state.value.rows.firstOrNull { it.item.id == id } ?: return
        if (SavedMealText.itemKind(row.item) != ItemKind.COUNT) return
        val size = row.item.portion?.size ?: return
        setSize(id, Portions.stepped(row.text, dir, size, env.lang()))
    }

    /** "weghalen": the item leaves at once (nothing is stored before Opslaan); focus goes to the next item's first control, else the previous one's. */
    fun remove(id: Long) {
        val s = _state.value
        if (s.busy || s.rows.size <= 1) return
        val ids = s.rows.map { it.item.id }
        val target = SavedMealText.focusAfterRemove(ids, id)
        val rows = s.rows.filter { it.item.id != id }
        val rest = rows.firstOrNull { it.item.id == target }
        // A lone QUICK item has neither a field nor a verb: the heading takes focus (no step may drop focus to the top of the page).
        val next = if (rest == null || (rows.size == 1 && SavedMealText.itemKind(rest.item) == ItemKind.QUICK)) focus(ChangeFocusTarget.ITEMS_HEADING) else focus(ChangeFocusTarget.ROW, target)
        set { it.copy(rows = rows, itemErrors = it.itemErrors - id, focus = next) }
    }

    /** What the screen draws now; the lines follow the typed sizes, an untouched item is the stored one. */
    fun view(): ChangeView {
        val s = _state.value
        val items = s.rows.map(SavedMealText::rowItem)
        return ChangeView(
            s.rows.mapIndexed { i, row ->
                val item = row.item
                ChangeRowView(
                    item.id, SavedMealText.itemName(item, lang), SavedMealText.itemKind(item), row.text, item.unit, item.portion, SavedMealText.itemMaxCount(item),
                    SavedMealText.itemLine(items[i], lang), s.itemErrors[item.id], s.rows.size > 1, SavedMealText.itemParts(items[i], lang),
                )
            },
            SavedMealText.itemsTotalLine(items, lang), SavedMealText.itemsTotalParts(items, lang),
        )
    }

    /** Opslaan: the name and every changed size are checked first (the line sits under that item, focus on the first wrong field); else one PUT. */
    override fun save(onDone: () -> Unit) {
        val s = _state.value
        if (s.busy) return
        val name = s.name.trim()
        val errors = buildMap {
            s.rows.forEach { row ->
                if (SavedMealText.itemKind(row.item) != ItemKind.QUICK && SavedMealText.rowSize(row) == null) {
                    put(row.item.id, if (SavedMealText.itemKind(row.item) == ItemKind.AMOUNT && row.item.unit == FoodUnit.SERVING) "error.INVALID_NUTRITION.amountServing" else "error.INVALID_NUTRITION.amount")
                }
            }
        }
        if (name.isEmpty() || errors.isNotEmpty()) {
            set {
                it.copy(
                    nameError = "food.meals.nameMissing".takeIf { name.isEmpty() }, itemErrors = errors, general = null, stale = false,
                    focus = if (name.isEmpty()) focus(ChangeFocusTarget.NAME) else focus(ChangeFocusTarget.ROW, s.rows.first { r -> r.item.id in errors }.item.id),
                )
            }
            return
        }
        val body = SavedMealPutInput(name, SavedMealText.putItems(s.rows))
        // A delete question that was cancelled left `confirming` on: the spinner of this write belongs in Opslaan, not at Verwijderen.
        set { it.copy(busy = true, confirming = false, nameError = null, itemErrors = emptyMap(), general = null, stale = false) }
        onBusy(true)
        scope.launch {
            try {
                val meal = env.api.putSavedMeal(mealId, body)
                finished = true
                set { it.copy(busy = false) }
                onBusy(false)
                // The list is read again whether or not the page is still on show.
                store.changed(meal)
                if (onChanged(meal)) onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                set { it.copy(busy = false) }
                onBusy(false)
                when (val issue = SavedMealText.changeIssue(e, name)) {
                    MealIssue.Gone -> onGone()
                    is MealIssue.NameLine -> set { it.copy(nameError = issue.key, focus = focus(ChangeFocusTarget.NAME)) }
                    // The meal changed under the page (a 400 INVALID_PARAMETER): nothing was saved, the list is read again and the page follows it.
                    MealIssue.Stale -> { set { it.copy(stale = true, focus = focus(ChangeFocusTarget.STALE_LINE)) }; store.reload() }
                    is MealIssue.General -> set { it.copy(general = issue.key, focus = focus(ChangeFocusTarget.GENERAL)) }
                    MealIssue.TooMuch -> set { it.copy(general = "error.INVALID_NUTRITION", focus = focus(ChangeFocusTarget.GENERAL)) }
                }
            }
        }
    }

    // ---- delete ----

    fun requestDelete() {
        if (isBusy) return
        set { it.copy(confirming = true, general = null) }
    }

    /** Annuleren on the confirm: back to the verb, which takes focus. */
    fun cancelDelete() {
        if (isBusy) return
        set { it.copy(confirming = false, focus = focus(ChangeFocusTarget.DELETE_VERB)) }
    }

    /** "Verwijderen" on the confirm: 204, or 404 SAVED_MEAL_NOT_FOUND (already gone), leaves at once; a failure keeps the confirm open (its button is the retry). */
    fun confirmDelete() {
        val s = _state.value
        if (s.busy || !s.confirming) return
        val name = store.meal(mealId)?.name ?: s.openedName
        set { it.copy(busy = true, general = null) }
        onBusy(true)
        scope.launch {
            try {
                env.api.deleteSavedMeal(mealId)
                done(name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.status == 404 && e.code == "SAVED_MEAL_NOT_FOUND") done(name)
                else {
                    set { it.copy(busy = false, general = "food.saveFailed", focus = focus(ChangeFocusTarget.GENERAL)) }
                    onBusy(false)
                }
            }
        }
    }

    private fun done(name: String) {
        finished = true
        set { it.copy(busy = false, confirming = false) }
        onBusy(false)
        store.remove(mealId)
        onDeleted(name)
        store.reload()
    }

    // ---- leaving ----

    /**
     * Annuleren or ‹: leaves at once when nothing changed, else the app asks `form.discardTitle` (no edge swipe). A running write ignores it.
     * True when the page may close now.
     */
    fun requestLeave(): Boolean {
        val s = _state.value
        if (s.busy) return false
        if (_dirty.value) {
            set { it.copy(discardAsk = true) }
            return false
        }
        return true
    }

    fun keepEditing() = set { it.copy(discardAsk = false) }

    // ---- following the store ----

    /**
     * The list landed (a save beside the page, another device): an untouched name and untouched sizes follow the meal; when the item ids are no
     * longer those the page was opened on, it fills in the meal as it is now, keeps a typed name and says `food.meals.stale` (it is never sent with
     * the old ids). A meal that is no longer in a good list is gone, as a 404.
     */
    fun follow(state: MealsState) {
        if (finished || isBusy || state !is MealsState.Loaded) return
        val meal = state.meals.firstOrNull { it.id == mealId }
        if (meal == null) {
            onGone()
            return
        }
        val s = _state.value
        val ids = SavedMealText.itemIds(meal)
        val name = if (s.name == s.openedName) meal.name else s.name
        if (ids != s.baseIds) {
            val rows = meal.items.map { val t = SavedMealText.sizeText(it, env.lang()); EditRow(it, t, t) }
            set { it.copy(name = name, openedName = meal.name, rows = rows, baseIds = ids, itemErrors = emptyMap(), stale = true, focus = focus(ChangeFocusTarget.STALE_LINE)) }
        } else {
            val rows = s.rows.map { row ->
                val item = meal.items.first { it.id == row.item.id }
                if (row.text == row.opened) { val t = SavedMealText.sizeText(item, env.lang()); EditRow(item, t, t) } else row.copy(item = item)
            }
            set { it.copy(name = name, openedName = meal.name, rows = rows) }
        }
    }
}
