package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.BodyActivity
import dev.garmincoach.mobile.api.BodyData
import dev.garmincoach.mobile.api.BodySex
import dev.garmincoach.mobile.api.FunctionsView
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.GarminMode
import dev.garmincoach.mobile.api.ManualWorkout
import dev.garmincoach.mobile.api.ManualWorkoutInput
import dev.garmincoach.mobile.api.ManualWorkoutList
import dev.garmincoach.mobile.api.PlanIntensity
import dev.garmincoach.mobile.api.PlannedKind
import dev.garmincoach.mobile.text.NoGarminText
import kotlin.math.round
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// The no-Garmin v1 (ADR 0033 section 5.3 to 5.5, design D92): the mode, manual weight, manual workouts and the body data of the
// starting target. Values typed here (kg, workout title, height, birth year) are kept in the form that holds them only: no code
// logs or persists them (ADR 0033 section 7, ruling E28). The drafts are data classes, so their generated toString does show the
// values: never pass a draft to a log or an error message.

/** One error under one field: [field] is the input's name ("" = the form's top), [key] the word of ADR 0033 section 13 (null = "Niet opgeslagen"). */
data class FieldError(val field: String, val key: String?)

// The functions store (`FunctionsStore`, the switches, the mode) lives in FunctionsStore.kt: ONE store for the shell, Instellingen › Functies,
// Vandaag and the consent card (ADR 0033 O4).

/**
 * The manual entries and their deletes. The workouts list is read here (`GET /api/workouts/manual`); a write re-reads what it feeds
 * through [onWeightChanged] / [onWorkoutChanged] / [onBodyChanged] (set by [AppStores]). A `409 GARMIN_CONNECTED` re-reads the mode.
 */
class ManualStore(
    private val scope: CoroutineScope,
    private val api: GarminCoachApi,
    private val todayDate: () -> String,
    private val functions: FunctionsStore,
    private val onWeightChanged: () -> Unit,
    private val onWorkoutChanged: () -> Unit,
    private val onBodyChanged: () -> Unit,
    /** The Gewicht page's loader: the body form asks for a weight only when there is no weigh-in in the last 30 days. */
    val weight: Loader<dev.garmincoach.mobile.api.WeightResponse>,
) {
    val workouts: Loader<ManualWorkoutList> = Loader(scope) { api.manualWorkouts() }

    /** True when the weight window holds a weigh-in from the last 30 days (the Eten target needs one). */
    fun weighedRecently(): Boolean {
        val points = (weight.state.value as? LoadState.Data)?.value?.points ?: return false
        val from = dev.garmincoach.mobile.format.CalendarDate.parse(todayDate())?.plusDays(-30)?.toString() ?: return false
        return points.any { it.date >= from }
    }

    /** The kg field of the body form shows: without a Garmin and nothing weighed lately (ADR 0033 section 5.4). */
    fun askWeight(): Boolean = functions.mode() != GarminMode.CONNECTED && !weighedRecently()

    /** `GET /api/food/body` (the form's opening values and "is there a row"). */
    val body: Loader<dev.garmincoach.mobile.api.BodyResponse> = Loader(scope) { api.foodBody() }

    private val _weightResult = MutableStateFlow<String?>(null)
    /**
     * The word key of Gewicht's result line ("nog.weight.deleted", "action.notSaved", or [CONNECTED] after a 409 on the form, ADR 0033
     * E30); null = none. Read the words with [NoGarminText.resultWord].
     */
    val weightResult: StateFlow<String?> = _weightResult.asStateFlow()
    private val _workoutResult = MutableStateFlow<String?>(null)
    /** The word key of the line over the manual list ("nog.workout.error.MANUAL_WORKOUT_NOT_FOUND", [CONNECTED], "action.notSaved"); null = none. */
    val workoutResult: StateFlow<String?> = _workoutResult.asStateFlow()
    private val _bodyResult = MutableStateFlow<String?>(null)
    /** "nog.body.removed" or [CONNECTED] (a 409 on the body form's weight, E30) on the target page; null = none. */
    val bodyResult: StateFlow<String?> = _bodyResult.asStateFlow()

    fun clearResults() {
        _weightResult.value = null
        _workoutResult.value = null
        _bodyResult.value = null
    }

    /** The person left Gewicht: its line goes (E30: the 409 line stays until then). */
    fun clearWeightResult() {
        _weightResult.value = null
    }

    /** The person left Trainingen. */
    fun clearWorkoutResult() {
        _workoutResult.value = null
    }

    /** The person left the Dagdoel page. */
    fun clearBodyResult() {
        _bodyResult.value = null
    }

    /** The mode changed under the person (a 409): read it and what depends on it again, hard. */
    fun connectedMeanwhile() {
        functions.view.reload()
        workouts.reload()
        onWeightChanged()
    }

    /** The Gewicht form; a 409 leaves [CONNECTED] as the page's line (E30): the form gives way when the weight is read again. */
    fun weightEntry(): ManualWeightEntry = ManualWeightEntry(
        scope, api, todayDate, onChanged = { _weightResult.value = null; onWeightChanged() },
        onConnected = { _weightResult.value = CONNECTED; connectedMeanwhile() },
    )

    /** A plan item "Gedaan" was tapped (mode not CONNECTED): the sheet opens prefilled and posts with the item (ADR 0033 section 5.5). */
    class PlanEntry(val itemId: Long, val draft: ManualWorkoutDraft, val title: String, val justDone: () -> Unit)

    /**
     * The line under the item's track after the sheet opened from it closed (D92): "{title} staat op gedaan." after Opslaan, or the 409
     * line when a Garmin was connected meanwhile ([connected], E30; the item then stays as it was).
     */
    data class PlanDone(val itemId: Long, val title: String, val connected: Boolean = false)

    private var _planEntry: PlanEntry? = null
    /** The entry the next sheet opens from; read once by the sheet. */
    val planEntry: PlanEntry? get() = _planEntry
    private val _planDone = MutableStateFlow<PlanDone?>(null)
    val planDone: StateFlow<PlanDone?> = _planDone.asStateFlow()

    fun beginFromPlan(entry: PlanEntry) {
        _planEntry = entry
        _planDone.value = null
    }

    fun endPlanEntry() {
        _planEntry = null
    }

    fun workoutForm(
        edit: ManualWorkout? = null,
        prefill: ManualWorkoutDraft? = null,
        planItem: Long? = null,
        onSaved: (ManualWorkout) -> Unit = {},
    ): ManualWorkoutForm = ManualWorkoutForm(
        scope, api, todayDate(), edit, prefill, planItem,
        onSaved = { w ->
            if (planItem != null) _planEntry?.takeIf { it.itemId == planItem }?.let { _planDone.value = PlanDone(planItem, it.title) }
            workouts.reload(); onWorkoutChanged(); onSaved(w)
        },
        onConnected = {
            // E30: the sheet closes (D92), the line stays over the list (and under the plan item it was opened from).
            _workoutResult.value = CONNECTED
            if (planItem != null) _planEntry?.takeIf { it.itemId == planItem }?.let { _planDone.value = PlanDone(planItem, it.title, connected = true) }
            connectedMeanwhile()
        },
        onGone = { _workoutResult.value = "nog.workout.error.MANUAL_WORKOUT_NOT_FOUND"; workouts.reload(); onWorkoutChanged() },
    )

    /** The sheet was opened on a workout the list no longer holds: the 404 line over the list (D92), as a failed save says it. */
    fun workoutGone() {
        _workoutResult.value = "nog.workout.error.MANUAL_WORKOUT_NOT_FOUND"
    }

    /** The body form; a 409 on its weight leaves [CONNECTED] on the target page (E30) and the form goes on to save the body data. */
    fun bodyForm(existing: BodyData?, askWeight: Boolean): BodyForm = BodyForm(
        scope, api, todayDate(), existing, askWeight,
        onSaved = { body.reload(); onBodyChanged(); onWeightChanged() },
        onConnected = { _bodyResult.value = CONNECTED; functions.view.reload() },
    )

    /** DELETE /api/weight/manual/{date}: always allowed; the result line says so ("Niet opgeslagen." when it failed, A13). */
    fun deleteWeight(date: String) {
        scope.launch {
            try {
                api.deleteManualWeight(date)
                _weightResult.value = "nog.weight.deleted"
                onWeightChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _weightResult.value = NOT_SAVED
            }
        }
    }

    /** DELETE /api/workouts/manual/{id}: always allowed; a 404 says the training is gone already, another failure "Niet opgeslagen.". */
    fun deleteWorkout(id: Long) {
        scope.launch {
            try {
                api.deleteManualWorkout(id)
                _workoutResult.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _workoutResult.value = if (e.status == 404) "nog.workout.error.MANUAL_WORKOUT_NOT_FOUND" else NOT_SAVED
            }
            workouts.reload()
            onWorkoutChanged()
        }
    }

    /** DELETE /api/food/body: the result line sits on the target page. */
    fun removeBody(onDone: () -> Unit = {}) {
        scope.launch {
            try {
                api.deleteFoodBody()
                _bodyResult.value = "nog.body.removed"
                body.reload()
                onBodyChanged()
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _bodyResult.value = NOT_SAVED
            }
        }
    }

    fun today(): String = todayDate()

    companion object {
        /** `fn.error.GARMIN_CONNECTED` (ADR 0033 §12.2), the line of a 409 on a manual write (E10, E30). */
        const val CONNECTED = "fn.error.GARMIN_CONNECTED"
        /** "Niet opgeslagen." (ADR 0021 §10), a failed delete (A13). */
        const val NOT_SAVED = "action.notSaved"
    }
}

/** The inline form at the top of Gewicht (D92 option c): a kg field, a date, one Opslaan. Typed kg is never kept after a try. */
class ManualWeightEntry(
    private val scope: CoroutineScope,
    private val api: GarminCoachApi,
    private val todayDate: () -> String,
    private val onChanged: () -> Unit,
    private val onConnected: () -> Unit,
) {
    private val _kg = MutableStateFlow("")
    val kg: StateFlow<String> = _kg.asStateFlow()
    private val _date = MutableStateFlow(todayDate())
    val date: StateFlow<String> = _date.asStateFlow()
    private val _error = MutableStateFlow<FieldError?>(null)
    val error: StateFlow<FieldError?> = _error.asStateFlow()
    private val _saved = MutableStateFlow(false)
    /** "Opgeslagen." under the form after a success; the next edit clears it. */
    val saved: StateFlow<Boolean> = _saved.asStateFlow()
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    /** Today (the date picker's last day; the first is 31 days before, A10). */
    fun today(): String = todayDate()

    fun setKg(text: String) {
        _kg.value = text
        _saved.value = false
        if (_error.value?.field == "kg") _error.value = null
    }

    fun setDate(date: String) {
        _date.value = date
        _saved.value = false
        if (_error.value?.field == "date") _error.value = null
    }

    fun save() {
        if (_saving.value) return
        val kg = parseKg(_kg.value)
        if (kg == null) {
            _error.value = FieldError("kg", "nog.weight.error.kg")
            return
        }
        if (!dateInRange(_date.value, todayDate())) {
            _error.value = FieldError("date", "nog.error.date")
            return
        }
        _saving.value = true
        _saved.value = false
        _error.value = null
        val date = _date.value
        scope.launch {
            try {
                api.putManualWeight(date, kg)
                _kg.value = ""
                _date.value = todayDate()
                _saved.value = true
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                when {
                    NoGarminText.isConnected(e) -> onConnected()
                    e.status == 400 -> _error.value = NoGarminText.weightErrorKey(e.field)?.let { FieldError(e.field ?: "kg", it) } ?: FieldError("", null)
                    else -> _error.value = FieldError("", null)
                }
            } finally {
                _saving.value = false
            }
        }
    }
}

/** A manual entry's date: today or one of the 31 days before (ADR 0033 section 5.3 and 5.5); the server says the same. */
fun dateInRange(date: String, today: String): Boolean {
    val d = dev.garmincoach.mobile.format.CalendarDate.parse(date) ?: return false
    val t = dev.garmincoach.mobile.format.CalendarDate.parse(today) ?: return false
    return d <= t && d >= t.plusDays(-31)
}

/** "81,4" or "81.4" to a kg of one decimal inside 30..300; null = not a weight (the same range as the server, `nog.weight.error.kg`). */
fun parseKg(text: String): Double? = tenthsHalfUp(text)?.let { it / 10.0 }?.takeIf { it in 30.0..300.0 }

/**
 * A typed decimal ("81,45", "5.2", "81") to whole tenths, rounded half up on the typed digits (A13: "81,45" is 81,5, never the
 * half-even 81,4 a double would give); null = not a plain decimal number.
 */
internal fun tenthsHalfUp(text: String): Long? {
    val match = Regex("""^(\d{0,6})(?:[.,](\d*))?$""").matchEntire(text.trim()) ?: return null
    val whole = match.groupValues[1]
    val fraction = match.groupValues[2]
    if (whole.isEmpty() && fraction.isEmpty()) return null
    val tenth = fraction.getOrNull(0)?.digitToInt() ?: 0
    val up = if ((fraction.getOrNull(1)?.digitToInt() ?: 0) >= 5) 1 else 0
    return (whole.ifEmpty { "0" }.toLong() * 10) + tenth + up
}

/** A form with errors under named fields (ADR 0033 ruling E10), next to the base form's top error. */
abstract class FieldForm(scope: CoroutineScope) : BaseForm(scope) {
    private val _fields = MutableStateFlow<Map<String, String?>>(emptyMap())
    /** field to word key (null key = "Niet opgeslagen" under the field). */
    val fieldErrors: StateFlow<Map<String, String?>> = _fields.asStateFlow()

    protected fun failFields(errors: Map<String, String?>) {
        _fields.value = errors
    }

    protected fun editedField(vararg names: String) {
        if (_fields.value.isNotEmpty()) _fields.value = _fields.value - names.toSet()
        edited(Slot.TOP)
    }

    /** Snapshots only. */
    fun debugFields(errors: Map<String, String?>) {
        _fields.value = errors
    }

    override fun clearSecrets() = Unit
}

/** What the workout sheet holds (D92 "The workout sheet"). Minutes and distance are typed text. */
data class ManualWorkoutDraft(
    val kind: PlannedKind? = null,
    val date: String,
    val minutes: String = "",
    val intensity: PlanIntensity? = null,
    val distance: String = "",
    val title: String = "",
)

/**
 * The one workout sheet (Trainingen, a manual row, Week's "Gedaan"): create (POST, with the plan item when entered from one) or edit
 * (PUT). Kind and intensity start unchosen; an empty or out-of-range value is told under its field without a request.
 */
class ManualWorkoutForm(
    scope: CoroutineScope,
    private val api: GarminCoachApi,
    private val today: String,
    val edit: ManualWorkout?,
    prefill: ManualWorkoutDraft?,
    private val planItem: Long?,
    private val onSaved: (ManualWorkout) -> Unit,
    private val onConnected: () -> Unit,
    private val onGone: () -> Unit,
) : FieldForm(scope) {
    private val opening: ManualWorkoutDraft = when {
        edit != null -> ManualWorkoutDraft(
            kind = edit.kind.takeIf { it != PlannedKind.UNKNOWN } ?: PlannedKind.OTHER,
            date = edit.date,
            minutes = edit.minutes.toString(),
            intensity = edit.intensity.takeIf { it in NoGarminText.intensities } ?: PlanIntensity.NORMAL,
            distance = edit.distanceKm?.let(::distanceText) ?: "",
            title = edit.title ?: "",
        )
        prefill != null -> prefill
        else -> ManualWorkoutDraft(date = today)
    }
    private val _draft = MutableStateFlow(opening)
    val draft: StateFlow<ManualWorkoutDraft> = _draft.asStateFlow()

    init {
        publish(canSave = true, dirty = prefill != null && edit == null)
    }

    /** True when the sheet was opened from a plan item (the "Alleen afvinken" door is shown). */
    val fromPlanItem: Boolean get() = planItem != null

    fun set(next: ManualWorkoutDraft) {
        val old = _draft.value
        // A kind without a distance hides and clears it (D92).
        val fixed = if (!NoGarminText.hasDistance(next.kind)) next.copy(distance = "") else next
        _draft.value = fixed
        editedField(*changed(old, fixed))
        publish(canSave = true, dirty = fixed != opening)
    }

    private fun changed(a: ManualWorkoutDraft, b: ManualWorkoutDraft): Array<String> = buildList {
        if (a.kind != b.kind) add("kind")
        if (a.date != b.date) add("date")
        if (a.minutes != b.minutes) add("minutes")
        if (a.intensity != b.intensity) add("intensity")
        if (a.distance != b.distance) add("distanceKm")
        if (a.title != b.title) add("title")
    }.toTypedArray()

    private fun validate(d: ManualWorkoutDraft): Map<String, String?> {
        val errors = linkedMapOf<String, String?>()
        if (!dateInRange(d.date, today)) errors["date"] = "nog.error.date"
        if (d.kind == null) errors["kind"] = "nog.workout.error.kind"
        val minutes = d.minutes.trim().toIntOrNull()
        if (minutes == null || minutes !in 1..600) errors["minutes"] = "nog.workout.error.minutes"
        if (d.intensity == null) errors["intensity"] = "nog.workout.error.intensity"
        if (NoGarminText.hasDistance(d.kind) && d.distance.isNotBlank() && parseDistance(d.distance) == null) errors["distanceKm"] = "nog.workout.error.distance"
        if (d.title.trim().length > 60) errors["title"] = "nog.workout.error.title"
        return errors
    }

    override suspend fun attempt(): FormOutcome {
        val d = _draft.value
        val errors = validate(d)
        if (errors.isNotEmpty()) {
            failFields(errors)
            return FormOutcome.STAY
        }
        val kind = d.kind ?: return FormOutcome.STAY
        val intensity = d.intensity ?: return FormOutcome.STAY
        val minutes = d.minutes.trim().toIntOrNull() ?: return FormOutcome.STAY
        val input = ManualWorkoutInput(
            date = d.date,
            kind = kind,
            title = d.title.trim().ifEmpty { null },
            minutes = minutes,
            intensity = intensity,
            distanceKm = if (NoGarminText.hasDistance(kind)) parseDistance(d.distance) else null,
            planItem = if (edit == null) planItem else null,
        )
        return try {
            val saved = if (edit == null) api.postManualWorkout(input) else api.putManualWorkout(edit.id, input)
            onSaved(saved)
            FormOutcome.SAVED
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            when {
                NoGarminText.isConnected(e) -> { onConnected(); FormOutcome.LEAVE }
                e.status == 404 && e.code == "MANUAL_WORKOUT_NOT_FOUND" -> { onGone(); FormOutcome.LEAVE }
                e.status == 400 -> {
                    val field = e.field
                    val key = NoGarminText.workoutErrorKey(field)
                    if (field != null && key != null) { failFields(mapOf(field to key)); FormOutcome.STAY } else other(e)
                }
                else -> other(e)
            }
        }
    }
}

/** "5,2" or "5.2" to a distance in km (0.1 to 300, one decimal); null = not one. */
fun parseDistance(text: String): Double? = tenthsHalfUp(text)?.let { it / 10.0 }?.takeIf { it in 0.1..300.0 }

private fun distanceText(km: Double): String {
    val tenths = round(km * 10.0).toLong()
    return if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10},${tenths % 10}"
}

/** What the body form holds ("Je startdoel", D92): all typed text or a choice; nothing is preselected. */
data class BodyDraft(
    val heightCm: String = "",
    val birthYear: String = "",
    val sex: BodySex? = null,
    val activity: BodyActivity? = null,
    val kg: String = "",
)

/**
 * The body data form of the starting target (ADR 0033 section 5.4, D92). [askWeight] = mode is not CONNECTED and there is no weigh-in in
 * the last 30 days: the kg field shows, empty, and is written as today's manual weight before the body PUT. An unanswered sex saves UNSAID
 * (ruling E15).
 */
class BodyForm(
    scope: CoroutineScope,
    private val api: GarminCoachApi,
    private val today: String,
    private val existing: BodyData?,
    val askWeight: Boolean,
    private val onSaved: () -> Unit,
    private val onConnected: () -> Unit,
) : FieldForm(scope) {
    private val opening = BodyDraft(
        heightCm = existing?.heightCm?.toString() ?: "",
        birthYear = existing?.birthYear?.toString() ?: "",
        sex = existing?.sex?.takeIf { it != BodySex.UNKNOWN },
        activity = existing?.activity?.takeIf { it != BodyActivity.UNKNOWN },
    )
    private val _draft = MutableStateFlow(opening)
    val draft: StateFlow<BodyDraft> = _draft.asStateFlow()

    /** An existing row ends with "Gegevens verwijderen". */
    val hasRow: Boolean get() = existing != null

    init {
        publish(canSave = true, dirty = false)
    }

    fun set(next: BodyDraft) {
        val old = _draft.value
        _draft.value = next
        editedField(
            *buildList {
                if (old.heightCm != next.heightCm) add("heightCm")
                if (old.birthYear != next.birthYear) add("birthYear")
                if (old.activity != next.activity) add("activity")
                if (old.kg != next.kg) add("kg")
            }.toTypedArray(),
        )
        publish(canSave = true, dirty = next != opening)
    }

    private fun validate(d: BodyDraft): Map<String, String?> {
        val errors = linkedMapOf<String, String?>()
        val height = d.heightCm.trim().toIntOrNull()
        if (height == null || height !in 120..230) errors["heightCm"] = "nog.body.error.height"
        val year = d.birthYear.trim().toIntOrNull()
        val thisYear = today.take(4).toIntOrNull()
        if (year == null || thisYear == null || thisYear - year !in 18..100) {
            errors["birthYear"] = if (year != null && thisYear != null && thisYear - year in 0..17) "nog.body.error.BODY_UNDER_18" else "nog.body.error.birthYear"
        }
        if (d.activity == null) errors["activity"] = "nog.body.error.activity"
        if (askWeight && d.kg.isNotBlank() && parseKg(d.kg) == null) errors["kg"] = "nog.weight.error.kg"
        return errors
    }

    override suspend fun attempt(): FormOutcome {
        val d = _draft.value
        val errors = validate(d)
        if (errors.isNotEmpty()) {
            failFields(errors)
            return FormOutcome.STAY
        }
        val height = d.heightCm.trim().toIntOrNull() ?: return FormOutcome.STAY
        val year = d.birthYear.trim().toIntOrNull() ?: return FormOutcome.STAY
        val activity = d.activity ?: return FormOutcome.STAY
        try {
            val kg = if (askWeight) parseKg(d.kg) else null
            if (kg != null) {
                try {
                    api.putManualWeight(today, kg)
                } catch (e: ApiException) {
                    if (NoGarminText.isConnected(e)) onConnected()
                    else if (e.status == 400) {
                        failFields(mapOf("kg" to (NoGarminText.weightErrorKey(e.field) ?: "nog.weight.error.kg")))
                        return FormOutcome.STAY
                    } else throw e
                }
            }
            api.putFoodBody(BodyData(height, year, d.sex ?: BodySex.UNSAID, activity))
            onSaved()
            return FormOutcome.SAVED
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.status == 400) {
                val key = NoGarminText.bodyErrorKey(e.code, e.field)
                val field = NoGarminText.bodyField(e.code, e.field)
                if (key != null && field != null) {
                    failFields(mapOf(field to key))
                    return FormOutcome.STAY
                }
            }
            return other(e)
        }
    }
}
