package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.SavedMealSaveInput
import dev.opencoach.mobile.text.SaveIssue
import dev.opencoach.mobile.text.SavedMealText
import dev.opencoach.mobile.text.TickRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// The save form of the day page (D97 2): "Bewaar maaltijd" under a slot opens it on the slot's saveable entries, all ticked, the name empty.
// The ask is bound to the exact name and ids it was asked for; a stale answer keeps the name and the ticks by entry id.

/** Where focus goes after a state change (the screen moves it when [seq] changes). */
enum class SaveFocusTarget { NAME, FIRST_CHECK, QUESTION, STALE_LINE, GENERAL }

data class SaveFocus(val target: SaveFocusTarget, val seq: Int)

/** The name and the ticked ids a "name taken" question was asked for. */
data class AskedFor(val name: String, val ids: List<Long>)

data class SaveFormState(
    val name: String = "",
    /** Only the ticks the person set (a tick back on is removed): an entry without one is ticked. */
    val ticks: Map<Long, Boolean> = emptyMap(),
    val saving: Boolean = false,
    /** The running save is the replace one (the spinner shows in "Vervangen"). */
    val replacing: Boolean = false,
    /** Word key under the name. */
    val nameError: String? = null,
    /** `food.meals.itemCount` under the list. */
    val itemsError: Boolean = false,
    /** Word key above the buttons (`food.saveFailed`, `error.SAVED_MEAL_LIMIT`). */
    val general: String? = null,
    /** `error.MEAL_STALE` above the buttons. */
    val stale: Boolean = false,
    val asked: AskedFor? = null,
    /** The app asks `form.discardTitle` before it drops a typed name or a changed tick. */
    val discardAsk: Boolean = false,
    val focus: SaveFocus? = null,
)

/** What the screen draws of the form now: the rows (by entry id), and whether the question still stands. */
data class SaveView(val rows: List<TickRow>, val askShown: Boolean, val nothingToSave: Boolean)

class MealSaveForm(
    private val env: FoodEnv,
    /** The date of the day the form was opened on: a late answer sets no line on another day. */
    val date: String,
    val slot: MealSlot,
    private val store: SavedMealsStore,
    private val hooks: DayHooks,
) : SaveForm {
    private val scope = env.scope
    private val _state = MutableStateFlow(SaveFormState())
    val state: StateFlow<SaveFormState> = _state.asStateFlow()
    private val _saving = MutableStateFlow(false)
    override val saving: StateFlow<Boolean> = _saving.asStateFlow()
    /** Opslaan is always enabled; it checks first and says why not (D97 2). */
    override val canSave: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()
    private val _dirty = MutableStateFlow(false)
    override val dirty: StateFlow<Boolean> = _dirty.asStateFlow()
    private var focusSeq = 0

    private fun set(f: (SaveFormState) -> SaveFormState) {
        val next = f(_state.value)
        _state.value = next
        _saving.value = next.saving
        _dirty.value = next.name.trim().isNotEmpty() || next.ticks.isNotEmpty()
    }

    private fun focus(target: SaveFocusTarget) = SaveFocus(target, ++focusSeq)

    /** The rows now: the slot's saveable entries of [day], the ticks by entry id (a new entry comes in ticked, a gone one drops out). */
    fun rows(day: FoodDay?): List<TickRow> = SavedMealText.ticksFor(SavedMealText.slotEntries(day, slot), _state.value.ticks)

    /** The question stands only for exactly the name and the ticked ids it was asked for (D97 2); anything else removes it. */
    fun askShown(day: FoodDay?): Boolean {
        val asked = _state.value.asked ?: return false
        return asked.name == _state.value.name.trim() && asked.ids == SavedMealText.tickedIds(rows(day))
    }

    fun view(day: FoodDay?): SaveView = SaveView(rows(day), askShown(day), SavedMealText.saveableOf(SavedMealText.slotEntries(day, slot)).isEmpty())

    /** The fields are read-only while a save runs. */
    fun setName(text: String) {
        if (_state.value.saving) return
        set { it.copy(name = SavedMealText.capName(text), nameError = null) }
    }

    /** A tick changes; the question is not touched here (it goes away by itself: [askShown] compares the ids). */
    fun toggle(id: Long) {
        val rows = rows(hooks.loaded())
        val row = rows.firstOrNull { it.entry.id == id } ?: return
        if (_state.value.saving) return
        set {
            val ticks = if (row.ticked) it.ticks + (id to false) else it.ticks - id
            it.copy(ticks = ticks, itemsError = false)
        }
    }

    /** Opslaan: checks the name and the ticks first; sends `replace: false` (a question asks again, a replaced meal has no undo). */
    override fun save(onDone: () -> Unit) = submit(replace = false, onDone = onDone)

    /** "Vervangen": the same body with `replace: true`, only while the question stands for the exact name and ids. */
    fun replace(onDone: () -> Unit = {}) {
        if (!askShown(hooks.loaded())) return
        submit(replace = true, onDone = onDone)
    }

    private fun submit(replace: Boolean, onDone: () -> Unit) {
        val s = _state.value
        if (s.saving) return
        val ids = SavedMealText.tickedIds(rows(hooks.loaded()))
        val name = s.name.trim()
        if (name.isEmpty()) {
            set { it.copy(nameError = "food.meals.nameMissing", focus = focus(SaveFocusTarget.NAME)) }
            return
        }
        if (ids.isEmpty() || ids.size > SavedMealText.ITEMS_MAX) {
            set { it.copy(itemsError = true, focus = focus(SaveFocusTarget.FIRST_CHECK)) }
            return
        }
        set { it.copy(saving = true, replacing = replace, nameError = null, itemsError = false, general = null, stale = false) }
        scope.launch {
            try {
                val meal = env.api.saveMeal(SavedMealSaveInput(name, ids, replace))
                // The list is read again whether or not the form is still there (D97 3: after every 2xx).
                store.saved(meal)
                set { it.copy(saving = false, replacing = false, asked = null) }
                if (store.saveForm.value === this@MealSaveForm) {
                    store.closeSave(this@MealSaveForm)
                    // A late answer on another day sets no line there.
                    if (hooks.date() == date) store.slotLine(slot, "food.meals.saved", meal.name, error = false)
                    onDone()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                answerFailed(e, name, ids)
            }
        }
    }

    private fun answerFailed(e: ApiException, name: String, ids: List<Long>) {
        when (val issue = SavedMealText.saveIssue(e, name)) {
            is SaveIssue.NameLine -> set { it.copy(saving = false, replacing = false, asked = null, nameError = issue.key, focus = focus(SaveFocusTarget.NAME)) }
            SaveIssue.Taken -> set { it.copy(saving = false, replacing = false, asked = AskedFor(name, ids), focus = focus(SaveFocusTarget.QUESTION)) }
            SaveIssue.Stale -> {
                set { it.copy(saving = false, replacing = false, asked = null, stale = true, focus = focus(SaveFocusTarget.STALE_LINE)) }
                scope.launch {
                    val day = hooks.reread()
                    if (store.saveForm.value !== this@MealSaveForm) return@launch
                    // The day could not be read (an error, no day): nothing is known about what is left, so the form and the typed name stay (review S4).
                    if (day == null) return@launch
                    // Nothing left to save: the form closes and the line moves to the slot head.
                    if (SavedMealText.saveableOf(SavedMealText.slotEntries(day, slot)).isEmpty()) {
                        store.closeSave(this@MealSaveForm)
                        if (hooks.date() == date) store.slotLine(slot, "error.MEAL_STALE", null, error = true)
                    }
                }
            }
            is SaveIssue.General -> set { it.copy(saving = false, replacing = false, asked = null, general = issue.key, focus = focus(SaveFocusTarget.GENERAL)) }
        }
    }

    /**
     * Annuleren: closes at once when nothing was typed or changed, else the app asks `form.discardTitle` (the sheet cannot be swiped away). A running
     * save ignores it. True when the form closed.
     */
    fun requestCancel(): Boolean {
        val s = _state.value
        if (s.saving) return false
        if (_dirty.value) {
            set { it.copy(discardAsk = true) }
            return false
        }
        store.closeSave(this)
        return true
    }

    fun confirmDiscard() {
        if (_state.value.saving) return
        store.closeSave(this)
    }

    fun keepEditing() = set { it.copy(discardAsk = false) }
}
