package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.SavedMeal
import dev.opencoach.mobile.text.MealsState
import dev.opencoach.mobile.text.SavedMealText
import dev.opencoach.mobile.text.known
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// "Mijn maaltijden" (ADR 0022 F36, docs/design/v4/saved-meals.md D97): the list of saved meals, ONE per signed-in user. It lives in the
// [FoodStore] (the day page and the add flow share it) and so in the [AppStores] of one login: a sign-out or a user switch builds new stores,
// and nothing of the old list is left. The save form of the day page is here too (state/SavedMealSave.kt); the add flow's pages are in
// state/SavedMealFlow.kt.

/** A line under a slot's head on the day page after the save form closed: `food.meals.saved` or, when nothing was left to save, `error.MEAL_STALE`. */
data class SlotNotice(val slot: MealSlot, val key: String, val name: String?, val error: Boolean, val seq: Int)

/** The hooks into the day page the store needs (the [FoodStore] fills them). */
class DayHooks(
    /** The day the page shows, once it has arrived. */
    val loaded: () -> FoodDay?,
    /** The date the page shows. */
    val date: () -> String,
    /** Reads the day again and answers with it (data or the old one when the read failed). */
    val reread: suspend () -> FoodDay?,
    /** The entry editor closes when the save form opens (one open form per page). */
    val closeEditor: () -> Unit,
)

class SavedMealsStore(private val env: FoodEnv, private val hooks: DayHooks) {
    private val scope = env.scope
    private val api = env.api

    private val _state = MutableStateFlow<MealsState>(MealsState.Unknown)
    /** What the app knows of the list (D97 3 `savedMeals`); a screen only reads it. */
    val state: StateFlow<MealsState> = _state.asStateFlow()

    private val _loading = MutableStateFlow(false)
    /** A read runs (the spinner of "Probeer opnieuw"; focus stays). */
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private var everRead = false
    private var job: Job? = null
    private var listeners = emptyList<(MealsState) -> Unit>()
    private var ownSaveListeners = emptyList<() -> Unit>()

    /** [f] runs after every change of [state] (the add flow follows the list with its open pages). */
    fun observe(f: (MealsState) -> Unit) { listeners = listeners + f }

    /** [f] runs after the person's own save on the day page (not a late answer: the door's freeze ends). */
    fun observeOwnSave(f: () -> Unit) { ownSaveListeners = ownSaveListeners + f }

    private fun publish(next: MealsState) {
        if (next == _state.value) return
        _state.value = next
        listeners.forEach { it(next) }
    }

    fun meal(id: Long): SavedMeal? = state.value.known?.firstOrNull { it.id == id }

    /**
     * The hard read: with the day page (a visit, a pull), after every 2xx on the meal routes and after an undo. The newest read wins. A 404 with no list
     * read before is an older server ([MealsState.Unsupported]); with an earlier list it is a failed read (D97 3). [onAnswered] gets the state this read
     * ended in (not when a newer read replaced it).
     */
    fun reload(onAnswered: (MealsState) -> Unit = {}) {
        job?.cancel()
        _loading.value = true
        job = scope.launch {
            val next: MealsState = try {
                val meals = api.savedMeals().meals
                everRead = true
                MealsState.Loaded(meals)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                val now = _state.value
                when {
                    now is MealsState.Unsupported -> now
                    e.status == 404 && !everRead -> MealsState.Unsupported
                    else -> MealsState.Failed(now.known)
                }
            }
            _loading.value = false
            publish(next)
            onAnswered(next)
        }
    }

    /** The add flow opened with nothing read yet (a sheet from another tab): one read; a later answer may add the door only before its first interaction. */
    fun ensure() {
        if (_state.value is MealsState.Unknown && job?.isActive != true) reload()
    }

    /** A 201 of the save form: the meal comes first (saving counts as using); the list is read again. */
    fun saved(meal: SavedMeal) {
        val known = state.value.known
        if (known != null) publish(MealsState.Loaded(listOf(meal) + known.filter { it.id != meal.id }))
        ownSaveListeners.forEach { it() }
        reload()
    }

    /** A 200 of the change page: the meal keeps its place; the list is read again. */
    fun changed(meal: SavedMeal) {
        val known = state.value.known
        if (known != null) publish(MealsState.Loaded(known.map { if (it.id == meal.id) meal else it }))
        reload()
    }

    /** A delete or a "gone" answer acts at once: the meal leaves the store before any read answers (D97 3 rulings). */
    fun remove(id: Long) {
        val known = state.value.known ?: return
        if (known.none { it.id == id }) return
        publish(MealsState.Loaded(known.filter { it.id != id }))
    }

    // ---- the save form of the day page (D97 2) ----

    private val _saveForm = MutableStateFlow<MealSaveForm?>(null)
    /** The save form on screen, or null. One open form per page: opening it closes the entry editor, and the other way round. */
    val saveForm: StateFlow<MealSaveForm?> = _saveForm.asStateFlow()

    /** The open form's save runs now: a day change, another form and the entry editor wait for its answer. */
    val saveRunning: Boolean get() = _saveForm.value?.saving?.value == true

    private val _notice = MutableStateFlow<SlotNotice?>(null)
    /** The result line under a slot's head after a save (it takes focus when [SlotNotice.seq] changes). */
    val notice: StateFlow<SlotNotice?> = _notice.asStateFlow()
    private var noticeSeq = 0

    /** Whether the verb "Bewaar maaltijd" shows under [slot] of the loaded day (D97 2). */
    fun verbShown(slot: MealSlot): Boolean = SavedMealText.verbShown(state.value, SavedMealText.slotEntries(hooks.loaded(), slot))

    /** The verb was tapped: opens the form on the slot's saveable entries, all ticked, the name empty. False when the verb is not shown. */
    fun openSave(slot: MealSlot): Boolean {
        if (!verbShown(slot)) return false
        if (_saveForm.value?.slot == slot) return true
        // A save is on its way: another form (or the editor) must not replace it, its answer belongs to this one (review S2).
        if (saveRunning) return false
        hooks.closeEditor()
        _notice.value = null
        _saveForm.value = MealSaveForm(env, hooks.date(), slot, this, hooks)
        return true
    }

    /** Closes the form (or only [form] when it is still the open one: a late answer never closes another). */
    fun closeSave(form: MealSaveForm? = null) {
        if (form != null && _saveForm.value !== form) return
        _saveForm.value = null
    }

    internal fun slotLine(slot: MealSlot, key: String, name: String?, error: Boolean) {
        _notice.value = SlotNotice(slot, key, name, error, ++noticeSeq)
    }

    fun clearNotice() { _notice.value = null }
}
