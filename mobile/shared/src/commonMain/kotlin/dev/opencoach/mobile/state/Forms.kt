package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The settings forms of ADR 0021 R32 (design v4 D52, week-coach.md section 16). Each form is one object made by the page
 * that shows it (`remember`, never a store snapshot, never a route argument): it holds what was typed, runs one request
 * at a time and answers with a [FormOutcome]. Secret fields (the Garmin key, a calendar link, a Mealie token, a model
 * key, someone's start password) are set to "" after every request attempt, success or failure, and are never written
 * anywhere: no Keychain, no UserDefaults, no log, no `toString`.
 */

/** Where an error is shown: at the top of the form or under one field (the web's code to field mapping, section 16.1). */
enum class Slot { TOP, ADDRESS, LINK, TOKEN, KEY, MODEL, PRICE, USERNAME, PASSWORD, CURRENT, NEW, REPEAT }

/** What a form says about a failure; the page turns it into words ([dev.opencoach.mobile.text.FormText]). */
enum class Msg {
    NOT_SAVED, NETWORK, BACKEND_UNREACHABLE, SOMETHING_WRONG,
    INVALID_URL_FEED, INVALID_URL_MEALIE, INVALID_URL_MODEL, MEALIE_UNREACHABLE, MEALIE_TOKEN_REJECTED,
    COACH_UNREACHABLE, COACH_KEY_REJECTED, MODEL_URL_REQUIRED, MODEL_REQUIRED, PRICE_BOTH, PRICE_INVALID, KEY_REQUIRED, KEY_NEEDED, COACH_UNREACHABLE_PERPLEXITY, SECRETS_MISSING,
    GARMIN_INVALID_FORMAT, GARMIN_KEY_REJECTED, GARMIN_UNREACHABLE,
    WRONG_CURRENT, WRONG_INITIAL, TOO_SHORT, TOO_LONG, MISMATCH, UNCHANGED, TOO_MANY, REFUSED,
    INVALID_USERNAME, USERNAME_TAKEN, INVALID_USER,
    /** ADR 0023: the calendar checklist has nothing ticked / the server already has three device sources. */
    NONE_PICKED, TOO_MANY_DEVICES,
    /** ADR 0044 D12: a demo server refuses this action (`demo.readOnly`). */
    DEMO_READ_ONLY,
}

data class FormError(val slot: Slot, val msg: Msg, /** A 429's wait in whole minutes (0 = unknown). */ val minutes: Int = 0)

/** The end of one save: [Saved] and [Leave] both pop the page; [Leave] means the page's data is out of date (re-read). */
enum class FormOutcome { SAVED, LEAVE, STAY }

/** What the native bar (and the Compose form bar) needs of a form. */
interface SaveForm {
    val saving: StateFlow<Boolean>
    /** Opslaan is enabled apart from `saving`: false only for an empty required secret (section 16.1). */
    val canSave: StateFlow<Boolean>
    /** Any field differs from its opening value; a typed secret counts. A Boolean, never the value. */
    val dirty: StateFlow<Boolean>
    /** One request at a time: a second call while saving, or while [canSave] is false, does nothing. [onDone] runs after SAVED and LEAVE. */
    fun save(onDone: () -> Unit)
}

abstract class BaseForm(protected val scope: CoroutineScope) : SaveForm {
    private val _saving = MutableStateFlow(false)
    override val saving: StateFlow<Boolean> = _saving.asStateFlow()
    private val _canSave = MutableStateFlow(true)
    private val _dirty = MutableStateFlow(false)
    override val canSave: StateFlow<Boolean> = _canSave.asStateFlow()
    override val dirty: StateFlow<Boolean> = _dirty.asStateFlow()

    /** Called by a subclass after every edit with the two derived Booleans (never a value). */
    protected fun publish(canSave: Boolean, dirty: Boolean) {
        _canSave.value = canSave
        _dirty.value = dirty
    }

    private val _errors = MutableStateFlow<List<FormError>>(emptyList())
    val errors: StateFlow<List<FormError>> = _errors.asStateFlow()

    /** The error of one slot, if any. */
    fun errorAt(slot: Slot): FormError? = _errors.value.firstOrNull { it.slot == slot }

    protected fun fail(vararg e: FormError) {
        _errors.value = e.toList()
    }

    /** A field was edited: its error goes (section 16.1). */
    protected fun edited(vararg slots: Slot) {
        if (_errors.value.isNotEmpty()) _errors.value = _errors.value.filterNot { it.slot in slots }
    }

    /** Snapshots only: a form in a given state. */
    fun debugState(errors: List<FormError> = emptyList(), saving: Boolean = false) {
        _errors.value = errors
        _saving.value = saving
    }

    /** Checks that need no request; null = go on. A failure here sends nothing and keeps the fields. */
    protected open fun preflight(): List<FormError>? = null

    /** The request. Returns the outcome; sets errors through [fail]. Secrets are read here and nowhere else. */
    protected abstract suspend fun attempt(): FormOutcome

    /** Sets every secret field to "". Runs after every request attempt. */
    protected abstract fun clearSecrets()

    override fun save(onDone: () -> Unit) {
        if (_saving.value || !canSave.value) return
        _errors.value = emptyList()
        preflight()?.let { _errors.value = it; return }
        _saving.value = true
        scope.launch {
            var outcome = FormOutcome.STAY
            try {
                outcome = attempt()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                fail(FormError(Slot.TOP, Msg.NOT_SAVED))
            } finally {
                clearSecrets()
                // Before `saving` ends: a tap on a notification that waited for the save must not ask to throw away what was just saved (ADR 0050 A6).
                if (outcome != FormOutcome.STAY) _dirty.value = false
                _saving.value = false
            }
            if (outcome == FormOutcome.SAVED) whenSaved?.invoke()
            if (outcome != FormOutcome.STAY) onDone()
        }
    }

    /** #145: runs after a save that did save, before [save]'s `onDone`, whoever pressed Opslaan (the page or the native bar). */
    var whenSaved: (() -> Unit)? = null

    /** The common reading of a failed call: no answer, a server error, anything unknown. */
    protected fun other(e: ApiException, network: Msg = Msg.NOT_SAVED): FormOutcome {
        fail(FormError(Slot.TOP, if (e.isDemoReadOnly) Msg.DEMO_READ_ONLY else if (e.kind == ApiException.Kind.NETWORK) network else Msg.NOT_SAVED))
        return FormOutcome.STAY
    }
}

/**
 * The form the native toolbar acts on (Annuleren / Opslaan in the SwiftUI bar). A page registers its form while it is on
 * screen; the shell observes [dirty], [saving] and [canSave] and calls [save].
 */
class FormRegistry {
    private val _active = MutableStateFlow<SaveForm?>(null)
    val active: StateFlow<SaveForm?> = _active.asStateFlow()

    /** The forms on screen, the one on top last: a form pushed over another (ADR 0032 section 12: the feedback form over a sheet's form) gives the bar back when it goes. */
    private val stack = mutableListOf<SaveForm>()

    fun register(form: SaveForm) {
        stack.removeAll { it === form }
        stack.add(form)
        _active.value = form
    }

    fun unregister(form: SaveForm) {
        stack.removeAll { it === form }
        if (_active.value === form) _active.value = stack.lastOrNull()
    }

    fun save(onDone: () -> Unit) {
        _active.value?.save(onDone)
    }
}
