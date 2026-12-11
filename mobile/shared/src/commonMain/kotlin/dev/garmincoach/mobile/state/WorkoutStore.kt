package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.CoachFocus
import dev.garmincoach.mobile.api.CoachFocusList
import dev.garmincoach.mobile.api.FocusStatus
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.WorkoutStep
import dev.garmincoach.mobile.api.WorkoutTemplate
import dev.garmincoach.mobile.api.WorkoutTemplates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The dose fields a step can be edited in (ADR 0026 section 2: exactly one of them is set). */
enum class DoseField { REPS, HOLD, DURATION }

/** What a step is edited by in the workout editor: its dose field is the one it has. */
val WorkoutStep.doseField: DoseField get() = when {
    reps != null -> DoseField.REPS
    holdSeconds != null -> DoseField.HOLD
    else -> DoseField.DURATION
}

/** The value of the step's dose field (reps, hold seconds or duration seconds). */
val WorkoutStep.doseValue: Int? get() = reps ?: holdSeconds ?: durationSeconds

/** A copy of the step with [value] in its own dose field. */
fun WorkoutStep.withDose(value: Int): WorkoutStep = when (doseField) {
    DoseField.REPS -> copy(reps = value)
    DoseField.HOLD -> copy(holdSeconds = value)
    DoseField.DURATION -> copy(durationSeconds = value)
}

/** One edit of a workout, as the editor keeps it until "Opslaan": the name and the whole step list. */
data class WorkoutDraft(val name: String, val steps: List<WorkoutStep>) {
    /** The server's limits (ADR 0026 section 2) for what the editor can change: name 1..80, 1..30 steps, sets 1..10 and the dose range. */
    val valid: Boolean
        get() = name.trim().length in 1..80 && steps.size in 1..30 && steps.all { s ->
            s.sets in 1..10 && when (s.doseField) {
                DoseField.REPS -> s.reps in 1..100
                DoseField.HOLD -> s.holdSeconds in 5..600
                DoseField.DURATION -> s.durationSeconds in 10..3600
            }
        }

    fun withName(value: String) = copy(name = value)
    fun withStep(index: Int, step: WorkoutStep) = copy(steps = steps.mapIndexed { i, s -> if (i == index) step else s })
    fun withoutStep(index: Int) = if (steps.size <= 1) this else copy(steps = steps.filterIndexed { i, _ -> i != index })

    /** The step at [index] moved by [by] places, clamped to the list. */
    fun moved(index: Int, by: Int): WorkoutDraft {
        if (index !in steps.indices) return this
        val to = (index + by).coerceIn(0, steps.lastIndex)
        val next = steps.toMutableList()
        next.add(to, next.removeAt(index))
        return copy(steps = next)
    }

    companion object {
        fun of(w: WorkoutTemplate) = WorkoutDraft(w.name, w.steps)
    }
}

/**
 * The workout builder's state (ADR 0026 sections 4 and 5): the person's workouts and focuses, one page per workout, and the edits of
 * Settings > Coach. Writes answer with the new value, which is shown without another GET; a failed write keeps what was on screen and
 * puts the error in [action] (an `INVALID_WORKOUT` carries the `field`). [language] is sent as `?lang=` (ruling B1).
 */
class WorkoutStore(
    private val scope: CoroutineScope,
    private val api: GarminCoachApi,
    private val language: () -> String = { "nl" },
    /** A deleted workout leaves the person's fixed sessions and planned workouts (ruling B9): the coach profile and the week are read again. */
    private val onRemoved: () -> Unit = {},
) {
    val list: Loader<WorkoutTemplates> = Loader(scope) { api.workoutTemplates(language()) }
    val focus: Loader<CoachFocusList> = Loader(scope) { api.coachFocus() }
    /** The last failed save or delete of a workout (its own status: a failed focus close never shows on the editor). */
    val action = ActionStatus()
    /** The last failed close of a focus. */
    val focusAction = ActionStatus()

    private val pages = mutableMapOf<Long, Loader<WorkoutTemplate>>()

    /** GET /api/workouts/templates/{id}, one loader per workout; the first call starts the read. A 404 is the loader's error (`WORKOUT_NOT_FOUND`). */
    fun page(id: Long): Loader<WorkoutTemplate> = pages.getOrPut(id) { Loader(scope) { api.workoutTemplate(id, language()) }.also { it.reload() } }

    /** A visit to the page: what is cached shows at once and is read again (the coach may have changed it). */
    fun openPage(id: Long): Loader<WorkoutTemplate> {
        val existing = pages[id] ?: return page(id)
        existing.reload()
        return existing
    }

    /** A coach card was tapped (`workouts` / `focus`, ADR 0026 B2): everything is read again, hard. */
    fun reloadAll() {
        list.reload()
        focus.reload()
        pages.values.forEach { it.reload() }
    }

    /** Settings > Coach appeared: both lists, softly. */
    fun reloadIfStale() {
        list.reloadIfStale()
        focus.reloadIfStale()
    }

    private val _conflict = MutableStateFlow(false)
    /** The last save found the workout changed on the server (the coach's card) since the editor opened: nothing was written; the new copy is shown. */
    val conflict: StateFlow<Boolean> = _conflict.asStateFlow()

    /**
     * PATCH: the name (null = unchanged) and the whole step list (null = unchanged). Nothing changed = no request. With [base] (the
     * `updatedAt` the editor was opened on) the workout is read first; when it changed on the server meanwhile nothing is written, the new
     * copy replaces what is shown and [conflict] says so (the person looks again; the coach's change is never overwritten silently).
     * [onDone] runs with the saved workout.
     */
    fun save(id: Long, name: String?, steps: List<WorkoutStep>?, base: String? = null, onDone: (WorkoutTemplate) -> Unit = {}) {
        if (name == null && steps == null) {
            (pages[id]?.state?.value as? LoadState.Data)?.value?.let(onDone)
            return
        }
        scope.launch {
            _conflict.value = false
            if (base != null) {
                val fresh = action.run { api.workoutTemplate(id, language()) } ?: return@launch
                if (fresh.updatedAt != base) {
                    replace(fresh)
                    _conflict.value = true
                    return@launch
                }
            }
            val answer = action.run { api.patchWorkoutTemplate(id, name = name, steps = steps) } ?: return@launch
            replace(answer)
            onDone(answer)
        }
    }

    /** DELETE; the workout leaves the list and its page cache. [onDone] runs after the 204. */
    fun remove(id: Long, onDone: () -> Unit = {}) {
        scope.launch {
            action.run { api.deleteWorkoutTemplate(id) } ?: return@launch
            val current = (list.state.value as? LoadState.Data)?.value
            if (current != null) list.set(current.copy(workouts = current.workouts.filter { it.id != id }))
            pages.remove(id)
            onRemoved()
            onDone()
        }
    }

    /** POST close; the answer replaces the focus in the list. */
    fun closeFocus(id: Long) {
        scope.launch {
            val answer = focusAction.run { api.closeFocus(id) } ?: return@launch
            val current = (focus.state.value as? LoadState.Data)?.value ?: return@launch
            focus.set(current.copy(focus = current.focus.map { if (it.id == answer.id) answer else it }))
        }
    }

    private fun replace(w: WorkoutTemplate) {
        pages[w.id]?.set(w)
        val current = (list.state.value as? LoadState.Data)?.value ?: return
        list.set(current.copy(workouts = current.workouts.map { if (it.id == w.id) w else it }))
    }

    /** The topic of the focus a workout serves: the answer's own `focus` (ruling B1), else the focus list's entry. */
    fun topicOf(w: WorkoutTemplate): String? =
        w.focus?.topic ?: w.focusId?.let { id -> (focus.state.value as? LoadState.Data)?.value?.focus?.firstOrNull { it.id == id }?.topic }
}

/** A failed write's `field` ("steps[0].sets") when the server refused the workout. */
val ApiException.invalidWorkoutField: String? get() = if (code == "INVALID_WORKOUT") field else null

fun CoachFocusList.active(): List<CoachFocus> = focus.filter { it.status == FocusStatus.ACTIVE }
fun CoachFocusList.closed(): List<CoachFocus> = focus.filter { it.status == FocusStatus.CLOSED }
